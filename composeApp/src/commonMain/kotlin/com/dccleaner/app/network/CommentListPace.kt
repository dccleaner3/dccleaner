package com.dccleaner.app.network

import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.runtime.ResultFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile

/**
 * 원글 댓글 목록(`gall.dcinside.com/board/comment/`) 요청이 앱 전체에서 함께 지키는 속도. 갤창랭킹·댓글 자동 정리·디시콘 고르기가
 * 모두 여기를 거치고, 따로 쉬지 않는다.
 * 디시의 한도는 공개되지 않고 바뀐다(2026-12-13엔 1초 9개, 12-22엔 1초 75개에서 막힘. IP마다 센다). 그래서 맞히지 않고 겪은 대로 맞춘다:
 * 가장 빠른 간격(러너가 매일 재서 알려 준 값 [limitTo], 없으면 [GAP_MILLIS])으로 시작해, 막히면(HTTP 200·빈 본문, 약 10분) 간격을 두 배로 늘려 하루 동안 지킨다([file]).
 * 막히면 [blocked]로 모두 멈춘다 — 막힌 동안 계속 보내면 막힘이 길어진다(1시간까지 본 적 있음).
 */
internal class CommentListPace(
    private var gapMillis: Long = GAP_MILLIS,
    private val pauseMillis: Long = BLOCK_PAUSE_MILLIS,
    private val now: () -> Long = { com.dccleaner.app.ranking.crawlNanos() / 1_000_000 },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val wallClock: () -> Long = ::currentTimeMillis,
    /** 늦춘 간격을 앱이 꺼져도 남게 적어 두는 [ResultFiles] 이름. null이면 적지 않는다. */
    private val file: String? = null,
    /** [whenOpen]이 막힘을 기다리는 최대 시간. */
    private val giveUpMillis: Long = GIVE_UP_MILLIS,
    /** 막혀서 늦추는 한계 간격. */
    private val slowestMillis: Long = SLOWEST_GAP_MILLIS,
    /** 이만큼 제대로 받아야 앞 막힘이 풀린 것으로 본다. */
    private val recoveredCount: Int = RECOVERED_COUNT
) {
    private val mutex = Mutex()
    private var next: Long? = null
    @Volatile private var pausedUntil: Long? = null
    /** 막힘이 이어진 처음 시각(제대로 받으면 지운다). 화면이 잠금 없이 읽는다. */
    @Volatile private var blockedSince: Long? = null
    /** 막혀서 간격을 몇 배로 늘렸는지와 그때 시각([wallClock]). 막힌 적 없으면 null. 배수라서 러너가 잰 값이 바뀌어도 맞는다. */
    private var slowed: Pair<Double, Long>? = null
    private var loaded = false
    /** 마지막 막힘 뒤로 제대로 받은 수. 앱을 다시 켜면 0부터라, 막힌 동안 껐다 켜도 같은 막힘으로 본다. */
    private var goodSinceBlock = 0
    /** 막힌 동안 풀렸는지 물으러 나간 하나가 답을 가져올 때까지 나머지가 기다리는 시각. */
    private var probeUntil = 0L

    /**
     * 차례가 올 때까지 기다린다. 기다리는 사이 막힘이 알려지면 다시 줄을 선다. 늦게 깬 일꾼은 바로 보낸다(다음 차례는 밀리지 않는다):
     * 디시는 분 단위로 많이 보내야 막으므로 몇 개가 붙어 나가는 건 괜찮고, 다시 줄을 세우면 빠른 간격에서 제 속도가 나지 않는다.
     * [maxAheadMillis]: 줄이 이보다 길면 자리를 잡지 않고 기다린다 — 갤창랭킹이 몇 초치 자리를 미리 잡아 화면에서 부른 요청이 밀리지 않게.
     * [giveUpMillis]: 막힘이 이보다 오래 이어지면 기다리던 사람도 모두 바로 false를 받는다(보내지 않는다).
     */
    suspend fun await(maxAheadMillis: Long = Long.MAX_VALUE, giveUpMillis: Long = Long.MAX_VALUE): Boolean {
        while (true) {
            var slot = false
            val wait = mutex.withLock {
                val t = now()
                if (blockedSince.let { it != null && t - it > giveUpMillis }) return false
                pausedUntil?.let { if (t < it) return@withLock it - t }
                // 막힌 동안은 하나만 물어본다. 답이 오면 바로 이어 가게 1초마다 다시 본다.
                if (blockedSince != null) {
                    if (t < probeUntil) return@withLock minOf(probeUntil - t, 1_000L)
                    probeUntil = t + pauseMillis
                }
                val start = maxOf(t, next ?: t)
                if (start - t > maxAheadMillis) return@withLock start - t - maxAheadMillis
                slot = true
                next = start + currentGap()
                start - t
            }
            if (wait > 0) sleep(wait)
            if (slot && mutex.withLock { pausedUntil.let { it == null || now() >= it } }) return true
        }
    }

    /** 막힘(200·빈 본문)을 받았다: [pauseMillis] 동안 아무도 보내지 않고, 새로 막힌 것이면 간격을 두 배로 늘린다. */
    suspend fun blocked() = mutex.withLock {
        val t = now()
        val known = blockedMillis() != null
        pausedUntil = maxOf(pausedUntil ?: t, t + pauseMillis)
        val gap = currentGap()
        // 한 막힘을 두 번 세지 않는다: 막히는 순간엔 이미 보낸 요청(동시 50개까지)이 제대로 돌아와 풀린 듯 보인다.
        if (slowed == null || goodSinceBlock >= recoveredCount)
            slowDown((gap * 2).coerceAtMost(slowestGap()).toDouble() / gapMillis.coerceAtLeast(1))
        goodSinceBlock = 0
        if (!known) blockedSince = t
    }

    /** 가장 빠른 속도를 러너가 잰 값으로 바꾼다. */
    suspend fun limitTo(perSecond: Int) = mutex.withLock { gapMillis = (1_000L + perSecond - 1) / perSecond }

    private fun slowDown(times: Double) {
        val at = wallClock()
        slowed = times to at
        file?.let { ResultFiles.write(it, "$times $at") }
    }

    /** 지금 간격: 막혀서 늦췄으면 하루 동안 늦춘 간격, 그 뒤엔 다시 [gapMillis]. */
    private fun currentGap(): Long {
        if (!loaded) {
            loaded = true
            slowed = file?.let(ResultFiles::read)?.split(' ')?.takeIf { it.size == 2 }
                ?.let { (times, at) -> (times.toDoubleOrNull() ?: return@let null) to (at.toLongOrNull() ?: return@let null) }
        }
        // 시계가 앞서 있을 때 적힌 미래 시각이면 지금부터 하루를 센다(그 날이 올 때까지 느린 채로 남지 않게).
        slowed?.let { (times, at) -> if (at > wallClock()) slowDown(times) }
        val (times, at) = slowed ?: return gapMillis
        if (wallClock() - at >= DAY_MILLIS) { slowed = null; return gapMillis }
        return (gapMillis * times).toLong().coerceIn(gapMillis, slowestGap())
    }

    private fun slowestGap() = maxOf(gapMillis * 2, slowestMillis)

    /** 제대로 받았다. 쉬는 중에 온 것은 막히기 전에 보낸 요청의 답이라 풀린 것으로 보지 않는다. */
    suspend fun cleared() = mutex.withLock {
        goodSinceBlock++
        if (pausedUntil.let { it == null || now() >= it }) blockedSince = null
    }

    /** 물어봤지만 막힘인지 알 수 없는 실패(서버 오류·통신 실패)였다: 다음 사람이 1분을 기다리지 않고 바로 묻게 한다. */
    suspend fun unknown() = mutex.withLock { probeUntil = 0 }

    /** 갤창랭킹을 새로 시작한다: 지난번에 오래 막혀 그만둔 기록으로 바로 그만두지 않게 막힌 시간만 다시 센다. */
    suspend fun restartBlockClock() = mutex.withLock {
        val t = now()
        // 막힌 동안엔 1분마다 물어보니, 그보다 오래 소식이 없으면 지난 기록이다.
        val stillBlocked = blockedSince != null && pausedUntil.let { it != null && t < it + pauseMillis }
        blockedSince = if (stillBlocked) t else null
    }

    /**
     * 차례가 오면 [ask]를 보내고, 막혔으면 풀릴 때까지 쉬었다가 다시 보낸다. 막힘을 본 뒤 [giveUpMillis]가 넘으면 null.
     * [blank]: 막힘이면 true, 제대로 받았으면 false, 모르면(통신 실패·서버 오류) null. 막힘을 기다리다 만난 '모름'은 답으로 치지 않고 다시 묻는다.
     */
    suspend fun <T : Any> whenOpen(giveUpMillis: Long = this.giveUpMillis, blank: (T) -> Boolean?, ask: suspend () -> T): T? {
        var since: Long? = null
        var troubles = 0
        while (true) {
            await()
            val reply = try { ask() } catch (e: CancellationException) { throw e } catch (e: Exception) {
                unknown()
                if (since == null) throw e
                null
            }
            when (reply?.let(blank)) {
                false -> return reply.also { cleared() }
                true -> {
                    blocked()
                    if (since == null) since = now()
                }
                null -> {
                    unknown()
                    if (since == null) return reply
                    sleep(minOf(1_500L * ++troubles, 60_000L))
                }
            }
            if (since != null && now() - since >= giveUpMillis) return null
        }
    }

    /** 지금 막혀 쉬는 중이거나, 풀렸는지 다른 요청이 물으러 나가 있는지. */
    suspend fun paused(): Boolean = mutex.withLock {
        val t = now()
        pausedUntil.let { it != null && t < it } || blockedSince != null && t < probeUntil
    }

    /** 막힘이 이어진 시간. 막혀 있지 않으면 null(화면 안내용). 막힌 채 아무도 다시 묻지 않은 지 오래면(하던 일을 그만둠) 지난 기록이라 null. */
    fun blockedMillis(): Long? = blockedSince?.let { since ->
        val t = now()
        (t - since).takeIf { pausedUntil.let { until -> until != null && t <= until + STALE_MILLIS } }
    }

    companion object {
        /** 가장 빠른 속도. 실측(2026-12-22, 집 IP): 1초 70개 30분 버팀, 75개는 3분 만에 막힘 → 버틴 값의 80%(러너가 알려 주는 값과 같은 기준). */
        const val PER_SECOND = 56
        const val GAP_MILLIS = (1_000L + PER_SECOND - 1) / PER_SECOND
        /** 막혔을 때 늦추는 한계 1초 7개(러너가 잰 값이 14개보다 느리면 그 절반): 한도가 가장 낮던 2026-12-13에도 1시간 버틴 값(8개)보다 조금 느리게. */
        const val SLOWEST_GAP_MILLIS = 143L
        /** 이만큼 제대로 받아야 앞 막힘이 풀린 것으로 본다(막히는 순간 돌아오는 응답은 많아야 50개). */
        internal const val RECOVERED_COUNT = 100
        /** 쉬는 시간이 끝나고도 이만큼 아무도 묻지 않았으면 지난 막힘으로 본다. */
        private const val STALE_MILLIS = 2 * 60_000L
        private const val DAY_MILLIS = 24 * 60 * 60_000L
        private const val FILE = "comment-pace.txt"
        const val BLOCK_PAUSE_MILLIS = 60_000L

        /** 막힘(보통 8~11분)을 기다리는 최대 시간. */
        internal const val GIVE_UP_MILLIS = 20 * 60_000L

        /** 갤러리 쪽 답이 막힘(200·빈 본문)인지. 통신 실패(0)·429·5xx는 모름. */
        fun blankPage(code: Int, body: String?): Boolean? = when {
            code == 0 || code == 429 || code >= 500 -> null
            else -> code == 200 && body.isNullOrBlank()
        }

        /** 디시 방어망(Cloudflare)이 이 접속을 막은 403인지(2026-12-30 확인). 기다려 풀리는 [blankPage]와 다르고, 디시가 스스로 주는 403(폐쇄 갤러리 등)은 아니다. */
        fun walled(code: Int, body: String?): Boolean = code == 403 && body != null &&
            ("cf_chl_opt" in body || "cf-error-details" in body || body.startsWith("error code: 1")) // 확인 화면·차단 화면·글자만 온 차단. "/cdn-cgi/"는 보통 화면에도 끼어든다.

        /** 글 목록·글쓴이 검색·글 보기가 함께 쓰는 문. 댓글 목록과 한도가 달라 따로 둔다. 1초 6쪽에서 시작해 막히면 3 → 1.5 → 0.75쪽.
         * 실측(2026-12-22 저녁, 집 IP, 한 쪽 100줄): 8쪽 10분 버팀(4,799쪽), 10쪽 5분·12쪽 25초·30쪽 12초에 막힘 → 버틴 값의 80%.
         * 동시에 나가는 쪽이 몇 개뿐이라 10쪽만 받아도 풀린 것으로 본다. */
        @Volatile internal var boardPages = CommentListPace(gapMillis = 167L, slowestMillis = 167L * 8, recoveredCount = 10)

        /** 앱 하나가 같이 쓰는 문. 시험은 간격 없는 것으로 바꿔 끼운다. */
        @Volatile internal var shared = CommentListPace(file = FILE)
    }
}

/** [CommentListPace.walled]일 때 갤창랭킹·글 찾기가 멈추며 보이는 말. */
internal const val DC_WALL_MESSAGE = "디시인사이드가 이 접속을 막았어요. 인터넷 문제가 아니니 나중에 다시 시도해 주세요"

/** 게시판이 막혀 [CommentListPace.whenOpen]이 기다리다 포기했다. 글 하나를 못 읽은 것(null)과 다르게 다룬다. */
class BoardBlockedException : Exception("board blocked")

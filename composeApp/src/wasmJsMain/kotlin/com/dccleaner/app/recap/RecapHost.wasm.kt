package com.dccleaner.app.recap

import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.network.GallogCalendarReply
import com.dccleaner.app.network.GallogHomeReply
import com.dccleaner.app.network.GallogListRead
import com.dccleaner.app.network.parseGallogListPage
import com.dccleaner.app.network.parseGuestHomePage
import kotlinx.browser.document
import kotlinx.browser.localStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import com.dccleaner.app.runtime.webRecapReading
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate
import com.dccleaner.app.web.WebReply
import com.dccleaner.app.web.webEncodeUri
import com.dccleaner.app.web.webGet
import com.dccleaner.app.web.webCrossBytes
import com.dccleaner.app.web.webPost
import com.dccleaner.app.web.webHoldAwake
import com.dccleaner.app.web.webReserveStart
import com.dccleaner.app.web.webMonotonic
import com.dccleaner.app.web.webNow
import com.dccleaner.app.web.webSeoulDate

// 아이폰 사파리(유저스크립트): 디시 페이지 위에서 같은 사이트로 요청한다. 쿠키(로그인)는 브라우저가 붙인다.
// 앱의 갤로그 문(GallogWork)과 같은 간격·막힘 규칙을 사파리 탭 전체에서 지킨다(탭이 여럿이어도 앱 한 대처럼).

/** 갤로그가 막혀 보내지 않았거나 방금 막혔다(앱의 GallogBlockedException). */
private class WebGallogBlocked : Exception("갤로그 막힘")

/**
 * 다음 요청을 보낼 시각: 지난 시작([lastStart], 다른 탭이 미리 잡은 앞날 시각일 수 있음)부터 [gap] 뒤, 이미 지났으면 지금.
 * 지난 시작이 1분 넘게 앞날이면 시계가 뒤로 간 것으로 보고 지금부터 [gap] 뒤로 잡는다(오래 멈추지 않게).
 * 탭 사이 예약은 webReserveStart가 같은 식을 잠금 안에서 쓴다.
 */
internal fun reserveStart(lastStart: Double?, now: Double, gap: Long): Double = when {
    lastStart == null -> now
    lastStart - now > 60_000 -> now + gap
    else -> maxOf(now, lastStart + gap)
}

/**
 * 예약한 시작([at])보다 0.2초 넘게 늦게 깼고, 그 뒤 자리를 잡은 다른 탭([later] > [at])의 시작과 지금이 [gap]보다 가까우면 다시 잡는다
 * (멀면 그대로 보내 자리를 버리지 않는다).
 */
internal fun retakeSlot(at: Double, now: Double, later: Double, gap: Long): Boolean =
    now - at > 200 && later > at && kotlin.math.abs(later - now) < gap

/**
 * 갤로그 문(탭 전체): 시작 사이 1.3초(막힌 적 있으면 2초), 200 + 빈 본문이면 첫 화면으로 확인해 20분 쉰다.
 * 탭끼리는 잠금을 "시작 시각 예약"에만 잠깐 쓰고 요청하는 동안은 쥐지 않는다(가려져 멈춘 탭이 다른 탭을 막지 않게).
 */
internal object WebGallogGate {
    private const val START_GAP = 1_300L
    private const val SLOW_START_GAP = 2_000L
    private const val BLOCK_MILLIS = 20 * 60_000L
    /** 쓰기(삭제 POST): 앞 응답 뒤 이만큼도 지킨다(앱 GallogWork.GAP_MILLIS와 같음). */
    private const val DONE_GAP = 900L
    private const val STORE = "dcc-gallog-gate"
    private const val LAST_START = "dcc-gallog-last"
    private val mutex = Mutex()
    // 저장소에 못 적어도(가득 참 등) 이 탭의 간격은 지킨다.
    private var lastStart: Double? = null
    /** 이 탭의 앞 요청이 끝난 시각(벽시계). */
    private var lastDone: Double? = null

    // 막힌 적 있으면 저장해 탭 전체가 느리게, 한 쪽만 빈 응답이면 이 탭의 이번 실행만 느리게(앱 GallogWork와 같음).
    private var savedSlow = false
    private var runSlow = false
    val slowed: Boolean get() = savedSlow || runSlow
    private var blockedUntil: Double? = null

    /** 다른 탭이 막힘·느림을 적었을 수 있어 쓸 때마다 다시 읽는다. */
    private fun load() {
        // 사이트 데이터가 막혀 있으면(개인 정보 보호 등) 던진다: 이 탭의 값만 쓴다.
        val saved = runCatching { localStorage.getItem(STORE) }.getOrNull() ?: return
        savedSlow = saved.startsWith("slow")
        blockedUntil = saved.substringAfter('\n', "").toDoubleOrNull()
    }

    init { load() }

    fun blockedLeftMillis(): Long? {
        load()
        return blockedUntil?.let { (minOf(it, webNow() + BLOCK_MILLIS) - webNow()).toLong() }?.takeIf { it > 0 }
    }

    private fun save() = runCatching { localStorage.setItem(STORE, "${if (savedSlow) "slow" else "fast"}\n${blockedUntil ?: ""}") }

    // 시작 시각은 탭끼리 나누므로 벽시계(Date.now)로 적는다. 예약은 잠금 안에서 읽고 바로 적어 두 탭이 같은 자리를 잡지 않는다.
    private suspend fun spaced(gap: Long) {
        while (true) {
            val at = webReserveStart(LAST_START, gap, lastStart) ?: reserveStart(lastStart, webNow(), gap)
            lastStart = at
            // 다른 탭들이 앞자리를 잡았으면 간격 여러 개만큼 기다린다(reserveStart가 1분 넘게는 잡지 않는다).
            delay((at - webNow()).toLong().coerceIn(0, 60_000 + gap))
            // 가려진 탭은 타이머가 늦게 깨어, 그사이 뒷자리를 잡은 다른 탭과 간격이 좁아질 수 있다: 0.2초 넘게 늦었고 뒤에 잡은 탭이 있으면 다시 잡는다.
            val later = runCatching { localStorage.getItem(LAST_START)?.toDoubleOrNull() }.getOrNull() ?: at
            if (!retakeSlot(at, webNow(), later, gap)) return
        }
    }

    private suspend fun raw(url: String, xhr: Boolean): WebReply = webGet(url, xhr)

    suspend fun get(url: String, xhr: Boolean = false): WebReply = mutex.withLock {
        try { send(url, xhr) } finally { lastDone = webNow() }
    }

    /**
     * 갤로그 쓰기(삭제). 앱 GallogWork.send의 POST와 같다: 앞 요청 시작 뒤 1.3초(막힌 적 있으면 2초)와 앞 응답 뒤 0.9초를 지키고,
     * 막힘(200 + 빈 본문)은 보지 않는다(삭제는 빈 응답을 그 글만 "제외"로 다룬다). 막힌 동안에도 거절하지 않는다(앱과 같음).
     */
    suspend fun post(url: String, form: String, referrer: String? = null): WebReply = mutex.withLock {
        load()
        // 앞 응답 뒤 0.9초를 먼저 기다리고 시작 자리를 잡는다: 잡은 시각이 실제 시작이라야 다음 요청의 1.3초가 맞다(앱은 둘의 최댓값 뒤 시작을 적는다).
        lastDone?.let { (it + DONE_GAP - webNow()).toLong().takeIf { w -> w > 0 }?.let { w -> delay(w) } }
        spaced(if (slowed) SLOW_START_GAP else START_GAP)
        try { webPost(url, form, referrer) } finally { lastDone = webNow() }
    }

    private suspend fun send(url: String, xhr: Boolean): WebReply {
        load()
        spaced(if (slowed) SLOW_START_GAP else START_GAP)
        if (blockedLeftMillis() != null) throw WebGallogBlocked()
        val reply = raw(url, xhr)
        if (reply.status == 0) throw Exception("통신 오류 ${reply.text}")
        if (reply.status == 200 && reply.text.isBlank()) {
            // 한 쪽만 빈 응답일 때가 있어 첫 화면까지 비어야 막힘으로 본다(앱과 같음).
            spaced(SLOW_START_GAP)
            val home = runCatching { raw("/", false) }.getOrNull()
            if (home?.status == 200 && home.text.isBlank()) {
                savedSlow = true
                blockedUntil = webNow() + BLOCK_MILLIS
                save()
                throw WebGallogBlocked()
            }
            runSlow = true
            throw Exception("갤로그 빈 응답")
        }
        if (reply.status == 200 && blockedUntil != null) { blockedUntil = null; save() }
        return reply
    }

    suspend fun awaitOpen(onMinutes: (Int) -> Unit) {
        while (true) {
            val left = blockedLeftMillis() ?: return
            onMinutes(((left + 59_999) / 60_000).toInt().coerceAtLeast(1))
            delay(minOf(left, 30_000L))
        }
    }
}

private fun cookie(name: String): String? =
    document.cookie.split("; ").firstOrNull { it.startsWith("$name=") }?.substringAfter('=')


/** 갤로그 [uid]를 이 탭에서 읽는다. [guest]면 로그인 없이(남의 공개 갤로그). */
internal class WebGallog(private val uid: String, private val guest: Boolean) : RecapGallog {
    override fun getUserId(): String = uid

    override suspend fun appLog(tag: String, message: String) = println("[$tag] $message")

    private inline fun <T> guarded(blocked: () -> T, failed: (String) -> T, block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: WebGallogBlocked) {
        blocked()
    } catch (e: Exception) {
        failed(e.message ?: "통신 오류")
    }

    override suspend fun gallogHome(): GallogHomeReply = guarded({ GallogHomeReply(null, failure = "갤로그 막힘", gallogBlocked = true) }, { GallogHomeReply(null, failure = it) }) {
        val r = WebGallogGate.get("/$uid")
        when {
            r.status == 404 -> GallogHomeReply(null, notFound = true, failure = "404")
            r.status == 403 -> GallogHomeReply(null, blocked = true, failure = "403")
            r.status !in 200..299 -> GallogHomeReply(null, failure = "HTTP ${r.status}")
            else -> GallogHomeReply(r.text)
        }
    }

    override suspend fun gallogCalendar(year: Int, month: Int): GallogCalendarReply =
        guarded({ GallogCalendarReply(null, failure = "갤로그 막힘", gallogBlocked = true) }, { GallogCalendarReply(null, failure = it) }) {
            if (cookie("ci_c") == null) {
                val code = WebGallogGate.get("/$uid").status
                if (code == 403) return GallogCalendarReply(null, blocked = true, failure = "갤로그 첫 화면 403")
                if (code !in 200..299) return GallogCalendarReply(null, failure = "갤로그 첫 화면 HTTP $code")
                delay(RecapHost.pageDelayMillis)
            }
            val token = cookie("ci_c") ?: return GallogCalendarReply(null, failure = "ci_c 없음")
            val r = WebGallogGate.get("/$uid/ajax/calendar_ajax/get_history?ci_t=${webEncodeUri(token)}&y=$year&m=$month&o=0", xhr = true)
            when {
                r.status == 403 -> GallogCalendarReply(null, blocked = true, failure = "403")
                r.status !in 200..299 -> GallogCalendarReply(null, failure = "HTTP ${r.status}")
                else -> GallogCalendarReply(r.text)
            }
        }

    override suspend fun readRecapList(type: String, page: Int): GallogListRead =
        guarded({ GallogListRead(PostListResult.Blocked, "갤로그 막힘", gallogBlocked = true) }, { GallogListRead(PostListResult.Failed, it) }) {
            val r = WebGallogGate.get("/$uid/$type/index?p=$page")
            when {
                r.status == 403 -> GallogListRead(PostListResult.Blocked, "403")
                r.status !in 200..299 -> GallogListRead(PostListResult.Failed, "HTTP ${r.status}")
                else -> parseGallogListPage(r.text, type, guest, RecapHost.today())
            }
        }

    // shortcut: 사파리에서는 로그인 확인 요청을 따로 보내지 않는다(모름), 로그인 풀림은 목록 화면의 로그인 버튼으로만 안다.
    override suspend fun checkLoginSession(): Boolean? = null

    // 디시콘 그림은 디시 주소의 Referer가 있어야 주는데, 사파리 fetch는 다른 사이트라 막히고 Userscripts 요청은 Referer를 빼서 늘 403이다
    // (2026-12-15 시뮬레이터, Referer를 넣어도 같음). 헛요청 없이 바이트는 비워 두고, 카드는 페이지 그림(<img>, web/WebDccon.kt)으로 보인다.
    override suspend fun dcconImage(path: String): ByteArray? = null
}

/** 앱 Cleaner.DCCON_IMAGE_MAX_BYTES와 같다(큰 움직이는 디시콘은 1~2MB). */
internal const val DCCON_IMAGE_MAX_BYTES = 4 * 1024 * 1024

/** GIF·PNG·JPEG·WebP 머리로 시작하는지(오류 페이지 글자를 그림으로 넘기지 않게). */
internal fun looksLikeImage(b: ByteArray): Boolean {
    fun at(i: Int, vararg v: Int) = b.size >= i + v.size && v.indices.all { b[i + it].toInt() and 0xFF == v[it] }
    return at(0, 0x47, 0x49, 0x46, 0x38) || at(0, 0x89, 0x50, 0x4E, 0x47) || at(0, 0xFF, 0xD8, 0xFF) ||
        at(0, 0x52, 0x49, 0x46, 0x46) && at(8, 0x57, 0x45, 0x42, 0x50)
}

/**
 * 로그인한 채 받은 갤로그 첫 주소(/)에서 내 식별코드: 옮겨 간 주소([url]), 아니면 본문의 location.replace("…/아이디")
 * (2026-12-14 시뮬레이터에서 실제 응답 확인: 200 + 이 스크립트 한 줄), 아니면 프로필 그림 주소(gid=). 모르면 null.
 */
internal fun loggedInUidFrom(url: String, text: String): String? =
    normalizeGallogUid(url)
        ?: Regex("""location\.replace\(\s*["']([^"']+)["']""").find(text)?.groupValues?.get(1)?.let(::normalizeGallogUid)
        ?: Regex("""gallog_upimg\.php\?mode=profile&(?:amp;)?gid=([A-Za-z0-9_]+)""").find(text)?.groupValues?.get(1)?.lowercase()

/** 이 탭에서 로그인한 사람의 식별코드(로그인 안 했으면 null). [RecapHost.currentGallog]가 쓴다. 웹 화면이 시작할 때 정한다. */
internal var webLoggedInUid: String? = null

internal actual object RecapHost {
    actual fun currentGallog(): RecapGallog? = webLoggedInUid?.let { WebGallog(it, guest = false) }
    actual fun guestGallog(uid: String): RecapGallog = WebGallog(uid, guest = true)
    // 삭제가 도는 동안 리캡은 쉰다(앱 GallogWork.busy와 같음).
    actual val busy: Flow<Boolean> = com.dccleaner.app.runtime.webDeleteRunning.map { it > 0 }
    actual val slowed: Boolean get() = WebGallogGate.slowed
    actual suspend fun awaitGallogOpen(onMinutes: (Int) -> Unit) = WebGallogGate.awaitOpen(onMinutes)
    actual suspend fun <T> reading(block: suspend () -> T): T {
        webRecapReading.update { it + 1 }
        try { return block() } finally { webRecapReading.update { it - 1 } }
    }
    actual suspend fun <T> notReading(block: suspend () -> T): T {
        webRecapReading.update { it - 1 }
        try { return block() } finally { webRecapReading.update { it + 1 } }
    }
    actual fun keepAwake(): AutoCloseable = webHoldAwake()
    actual val blockedTip: String get() = "읽는 동안 다른 탭에서 갤로그를 열지 마세요"
    actual val dispatcher: CoroutineDispatcher get() = Dispatchers.Default
    actual val pageDelayMillis: Long get() = 900L
    actual fun today(): LocalDate = LocalDate.parse(webSeoulDate())
    actual fun nanoTime(): Long = (webMonotonic() * 1_000_000).toLong()
}

internal actual fun parseRecapGuestHome(html: String): RecapGuestHome? = parseGuestHomePage(html)

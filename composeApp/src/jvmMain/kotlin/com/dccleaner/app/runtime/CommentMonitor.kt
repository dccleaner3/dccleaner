package com.dccleaner.app.runtime

import com.dccleaner.app.network.CommentListPace
import com.dccleaner.app.network.COMMENT_CLEANER_DCCON_PREFIX
import com.dccleaner.app.network.COMMENT_CLEANER_IP_PREFIX
import com.dccleaner.app.network.COMMENT_CLEANER_NICK_PREFIX
import com.dccleaner.app.network.COMMENT_CLEANER_USER_PREFIX
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.CommentMonitorPort
import com.dccleaner.app.network.MonitoredPostComment
import com.dccleaner.app.network.MonitoredWrittenPost
import com.dccleaner.app.network.CommentRules
import com.dccleaner.app.ui.screen.KeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** 댓글 자동 정리 설정. 내 새 글에 달린 댓글 중 차단 규칙([CommentRules]: 낱말·패턴·사람·디시콘)에 걸리는 것을 지운다. */
data class CommentMonitorConfig(
    val cleaner: CommentMonitorPort,
    val keywords: List<String>,
    val intervalSeconds: Int,
    val monitorMinutes: Int,
    /** 로그인한 식별코드. 이 사람이 단 댓글은 단어·사람 규칙으로 지우지 않는다. 비면 구분하지 않는다. */
    val myUserId: String = "",
    /** 로그인 때 읽은 내 글 수가 0이다. 그러면 켠 직후 빈 목록을 바로 기준으로 믿는다(모르거나 글이 있으면 한 번 기다린다). */
    val noPosts: Boolean = false
) {
    val hasWork: Boolean get() = keywords.isNotEmpty()

    companion object {
        fun of(
            cleaner: Cleaner,
            keywords: List<String>,
            intervalSeconds: Int,
            monitorMinutes: Int
        ) = CommentMonitorConfig(
            cleaner,
            keywords.filter(String::isNotBlank).distinct(),
            intervalSeconds.coerceAtLeast(5),
            monitorMinutes.coerceAtLeast(1),
            cleaner.getUserId(),
            noPosts = cleaner.knownPostCount() == 0
        )
    }
}

/** 지운 댓글이 무엇에 걸렸는지. */
enum class CommentMatch(val label: String) { WORD("단어"), PERSON("사람"), DCCON("디시콘") }

/** 최근 지운 댓글 한 줄. [text]는 앞 30자. */
data class DeletedCommentNote(val text: String, val match: CommentMatch, val atMillis: Long)

/**
 * 댓글 자동 정리가 한 일(메모리에만, 저장·전송 안 함). 오늘 지운 수·마지막 시각·최근 5개, 확인이 연달아 실패한 횟수, 멈춘 까닭.
 * [hasRules]는 차단할 것이 저장돼 있는지(감시가 멈췄을 때 더보기 줄에 "멈춤"을 띄울지).
 */
data class CommentCleanerActivity(
    val day: LocalDate? = null,
    val deletedOnDay: Int = 0,
    val lastDeletedAt: Long? = null,
    val recent: List<DeletedCommentNote> = emptyList(),
    val failStreak: Int = 0,
    val stopReason: String? = null,
    val hasRules: Boolean = false,
    /** 마지막으로 제대로 확인한 시각([CheckTally.reallyChecked]). 지운 게 없어도 돌고 있는지 알게 보인다. */
    val lastCheckedAt: Long? = null
) {
    fun deleted(content: String, match: CommentMatch, now: Long, zone: ZoneId = ZoneId.systemDefault()): CommentCleanerActivity {
        val today = dayOf(now, zone)
        val note = DeletedCommentNote(content.replace(Regex("\\s+"), " ").trim().let { if (it.length > 30) it.take(30) + "…" else it }, match, now)
        return copy(day = today, deletedOnDay = (if (day == today) deletedOnDay else 0) + 1, lastDeletedAt = now,
            recent = (listOf(note) + recent).take(RECENT_DELETED))
    }

    /** 확인 한 번이 끝났다. 목록·댓글·삭제 요청 중 하나라도 실패했으면 [ok]가 false. */
    fun checked(ok: Boolean) = copy(failStreak = if (ok) 0 else failStreak + 1)

    fun started() = copy(failStreak = 0, stopReason = null, hasRules = true, lastCheckedAt = null)

    fun stopped(reason: String) = copy(stopReason = reason)

    /** 날이 바뀌면 0. */
    fun deletedToday(now: Long, zone: ZoneId = ZoneId.systemDefault()) = if (day == dayOf(now, zone)) deletedOnDay else 0

    /** 연달아 [FAILING_CHECKS]번 넘게 확인하지 못하면 화면에 주황으로 알린다(로그인 풀림이 가장 흔하다). */
    val failing: Boolean get() = failStreak >= FAILING_CHECKS

    companion object {
        const val RECENT_DELETED = 5
        const val FAILING_CHECKS = 3
        private fun dayOf(millis: Long, zone: ZoneId) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    }
}

/** 화면·알림이 같이 보는 댓글 자동 정리 기록. PC 앱과 안드로이드 서비스는 화면과 같은 프로세스라 하나로 충분하다. */

object CommentCleanerLog {
    val state = MutableStateFlow(CommentCleanerActivity())
    private var account: String? = null

    /**
     * 로그인한 계정을 알린다(로그아웃이면 null). 로그아웃하거나 다른 계정으로 바꾸면 지난 계정의 기록을 지운다.
     * 앱을 켠 뒤 처음 로그인할 때는 이미 돌던 서비스의 기록을 지우지 않는다.
     */
    @Synchronized
    fun useAccount(id: String?) {
        if (id == null || (account != null && !id.equals(account, ignoreCase = true))) state.value = CommentCleanerActivity()
        account = id
    }
}

/**
 * 마지막 확인 때 본 것. [latestNo]는 그때까지 본 가장 새 내 글 번호, [atMillis]는 확인한 시각,
 * [watched]는 지켜보던 글 번호 → 지켜보기 시작한 시각. 시각은 모두 벽시계.
 */
data class SeenPost(val latestNo: Long, val atMillis: Long, val watched: Map<Long, Long> = emptyMap())

/** 앱을 껐다 켠 사이에 쓴 글도 지켜보려고 [SeenPost]를 기기에 남긴다(계정별, 서버로 보내지 않음). */
interface CommentMonitorCheckpoint {
    fun load(account: String): SeenPost?
    fun save(account: String, seen: SeenPost)
}

/** 설정 저장소에 한 줄("계정\t가장 새 글 번호\t시각\t글번호:시각,…")로 둔다. 다른 계정으로 돌면 덮어쓴다. */
fun storedCommentCheckpoint(store: KeyValueStore): CommentMonitorCheckpoint = object : CommentMonitorCheckpoint {
    private val key = "last_seen_post"
    override fun load(account: String): SeenPost? {
        val parts = store.getString(key, "").split('\t')
        if (parts.size != 4 || !parts[0].equals(account, ignoreCase = true)) return null
        val watched = parts[3].split(',').filter(String::isNotEmpty).associate { pair ->
            val (no, since) = pair.split(':').takeIf { it.size == 2 } ?: return null
            (no.toLongOrNull() ?: return null) to (since.toLongOrNull() ?: return null)
        }
        return SeenPost(parts[1].toLongOrNull() ?: return null, parts[2].toLongOrNull() ?: return null, watched)
    }
    override fun save(account: String, seen: SeenPost) = store.putString(key,
        "$account\t${seen.latestNo}\t${seen.atMillis}\t" + seen.watched.entries.joinToString(",") { "${it.key}:${it.value}" })
}

/**
 * 다시 켰을 때 이어 볼 기록. 마지막 확인이 감시 시간([windowMillis]) 안이고 기준 글 번호가 있으면 그 기록, 아니면 null(지금부터 새로).
 * 글 목록 날짜는 날짜 단위라 그 사이에 쓴 글이 언제 쓴 것인지는 모른다. 그래서 껐던 시간으로 가린다.
 */
internal fun resumable(seen: SeenPost?, wallNow: Long, windowMillis: Long): SeenPost? =
    seen?.takeIf { it.latestNo > 0 && wallNow - it.atMillis in 0 until windowMillis }

/**
 * 이어 볼 때 찾은 글을 언제부터 지켜본 것으로 칠지(벽시계). 꺼진 사이에 쓴 글(기록의 가장 새 글보다 새 글)은 지금부터,
 * 지켜보던 글은 원래 시작 시각부터(껐다 켜도 감시 시간이 늘지 않게), 그 밖(이미 다 지켜본 글)은 null로 다시 보지 않는다.
 */
internal fun resumedSince(gallogNo: Long, seen: SeenPost, wallNow: Long): Long? =
    // 뒤쪽 목록을 못 받아 기준을 못 올렸으면 지켜보던 글도 기준보다 새 글이다.
    seen.watched[gallogNo] ?: wallNow.takeIf { gallogNo > seen.latestNo }

/** 규칙을 단어·사람·디시콘으로 나눠 무엇에 걸렸는지 알려 준다. 틀린 패턴은 빼고 나머지로 지킨다. */
internal class SplitRules(rules: List<String>) {
    private val people = listOf(COMMENT_CLEANER_USER_PREFIX, COMMENT_CLEANER_IP_PREFIX, COMMENT_CLEANER_NICK_PREFIX)
    private val dccon = CommentRules(rules.filter { it.startsWith(COMMENT_CLEANER_DCCON_PREFIX) })
    private val person = CommentRules(rules.filter { rule -> people.any(rule::startsWith) })
    private val word = CommentRules(rules.filterNot { rule -> rule.startsWith(COMMENT_CLEANER_DCCON_PREFIX) || people.any(rule::startsWith) })

    /**
     * 내가 단 댓글([myUserId]와 같은 식별코드)은 디시콘 규칙으로만 지운다(사용자 2026-11-23). 디시 앱 차단 목록을 가져오면
     * 한 글자 단어도 들어와 내 답글까지 지워지기 쉬워서다. 디시콘은 차단할 콘을 직접 달아 고르는 용도라 그대로 지운다.
     * 유동으로 쓴 내 댓글은 구분할 수 없어 남의 댓글처럼 본다.
     */
    fun match(comment: MonitoredPostComment, myUserId: String = ""): CommentMatch? {
        val mine = myUserId.isNotEmpty() && comment.userId.equals(myUserId, ignoreCase = true)
        return when {
            !mine && word.matches(comment) -> CommentMatch.WORD
            !mine && person.matches(comment) -> CommentMatch.PERSON
            dccon.matches(comment) -> CommentMatch.DCCON
            else -> null
        }
    }
}

private class WatchedPost(
    val post: MonitoredWrittenPost,
    val detectedAt: Long,
    /** 지켜보기 시작한 벽시계 시각(다시 켰을 때 이어 보려고 남긴다). */
    val sinceWall: Long,
    val deletedCommentIds: MutableSet<String> = mutableSetOf()
)

/**
 * 확인 한 번에서 센 요청. 글 목록을 받은 확인은 센 댓글 확인이 모두 실패했거나 센 삭제가 모두 실패했을 때만 실패다
 * (로그인이 풀리면 새로 지울 댓글이 모두 실패한다). 센 것이 없으면 성공이다.
 * 세지 않는 것: 목록에서 사라진 글(내가 지운 글)의 댓글 확인 실패.
 * 같은 댓글을 또 못 지운 것은 센다(2026-11-22 재검증: 세지 않으면 로그인이 풀려도 안내가 안 뜬다). 늘 거절되는 댓글 하나로도
 * "지우지 못하고 있어요"가 뜨지만, 실제로 못 지우고 있는 것이라 맞는 안내다.
 */
internal class CheckTally {
    /** 화면에 "마지막 확인"으로 보일 만한 확인인지. 디시가 막은 동안은 실패로 세지 않지만 확인한 것도 아니다. */
    fun reallyChecked(listed: Boolean, commentsPaused: Boolean) = fetchesOk > 0 || listed && fetches == 0 && !commentsPaused

    var fetches = 0
    var fetchesOk = 0
    var deletes = 0
    var deletesOk = 0
    val failed: Boolean get() = (fetches > 0 && fetchesOk == 0) || (deletes > 0 && deletesOk == 0)
}

/**
 * 취소될 때까지 내 새 글을 감시한다. 켠 시점 이후에 쓴 글만 [CommentMonitorConfig.monitorMinutes] 동안 본다.
 * 글마다 차단 단어가 든 댓글을 지운다.
 * [nowMillis]는 단조 시계여야 한다 (Android는 잠자는 동안에도 흐르는 elapsedRealtime).
 * [onWatching]은 지켜본 지 [COMMENT_WAKE_MILLIS] 안인 새 글이 생기거나(true) 없어지면(false) 불린다. Android는 이때만 폰을 깨워 둔다.
 */
suspend fun runCommentMonitor(config: CommentMonitorConfig, nowMillis: () -> Long, onWatching: (Boolean) -> Unit = {}) =
    runCommentMonitor({ config }, nowMillis, onWatching = onWatching)

/**
 * 도는 중에 설정이 바뀌어도 멈추지 않고 확인할 때마다 [latest]를 다시 읽는다(사용자 2026-11-12: 실행 중에도 넣고 빼기).
 * 지켜보던 글·기준 글 번호는 그대로 이어서 다시 켜는 사이에 쓴 글을 놓치지 않는다.
 * [checkpoint]가 있으면 앱을 껐다 켜도 지켜볼 시간 안이면 이어서 본다([wallMillis]는 벽시계).
 * [onFailing]은 확인이 연달아 실패하기 시작할 때 한 번 불린다(댓글 자동 정리 화면을 보고 있으면 화면에 이미 나와 부르지 않는다).
 * [onRecovered]는 그 알림을 띄운 뒤 확인이 다시 될 때 불린다.
 */
suspend fun runCommentMonitor(
    latest: () -> CommentMonitorConfig,
    nowMillis: () -> Long,
    checkpoint: CommentMonitorCheckpoint? = null,
    onFailing: () -> Unit = {},
    wallMillis: () -> Long = System::currentTimeMillis,
    onRecovered: () -> Unit = {},
    onWatching: (Boolean) -> Unit = {}
) {
    CommentCleanerLog.state.update { it.started() }
    try {
        watchComments(latest, nowMillis, checkpoint, onFailing, onRecovered, wallMillis, onWatching)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // 취소된 뒤 난 오류는 멈춤으로 남기지 않고 취소로 끝낸다.
        currentCoroutineContext().ensureActive()
        // 자동 정리만 멈추고 화면에 까닭을 한 줄로 보인다. 다시 던지면 안드로이드는 같이 돌던 삭제·방명록까지 앱째 꺼진다.
        CommentCleanerLog.state.update { it.stopped("예상 못 한 오류로 멈췄어요") }
    }
}

/** 확인 한 번에 새 글을 찾으려고 넘기는 글 목록 쪽 수의 끝. */
private const val MAX_NEW_POST_PAGES = 5

internal enum class FailingNotice { SHOW, CLEAR }

/**
 * 확인 한 번 전후로 "지우지 못하고 있어요" 알림을 어떻게 할지. 처음 못 하게 됐고 그 화면을 보고 있지 않으면 띄운다.
 * 지우는 것은 성공한 확인이 [proved]일 때만: 댓글을 실제로 지웠거나, 감시를 새로 켠 뒤 첫 확인(다시 로그인·앱 재시작),
 * 또는 마지막으로 지운 뒤 삭제를 거절당한 적이 없을 때(통신이 끊겼다 돌아옴). 삭제를 거절당했으면 센 요청이 없어 성공인
 * 확인(지켜볼 글이 끝남)으로는 지우지 않는다 — 로그인이 풀린 채여도 그렇게 되기 때문이다.
 * 띄운 적이 없어도 CLEAR일 수 있다(없는 알림을 지워도 괜찮고, 프로세스가 죽었다 살아난 뒤에도 남은 알림을 지운다).
 */
internal fun failingNotice(before: CommentCleanerActivity, after: CommentCleanerActivity, screenShown: Boolean, proved: Boolean): FailingNotice? = when {
    after.failing && !before.failing && !screenShown -> FailingNotice.SHOW
    after.failStreak == 0 && proved -> FailingNotice.CLEAR
    else -> null
}

/** 확인 한 번의 결과를 남기고 [failingNotice]에 따라 알린다. */
private fun recordCheck(ok: Boolean, proved: Boolean, onFailing: () -> Unit, onRecovered: () -> Unit) {
    var notice: FailingNotice? = null
    val screenShown = ScreenInView.showing(NoticeScreen.COMMENT_CLEANER)
    CommentCleanerLog.state.update { before ->
        before.checked(ok).also { notice = failingNotice(before, it, screenShown, proved) }
    }
    when (notice) {
        FailingNotice.SHOW -> runCatching(onFailing)
        FailingNotice.CLEAR -> runCatching(onRecovered)
        null -> Unit
    }
}

/** 지켜보는 글마다 폰을 깨워 두는 시간(사용자 2026-11-23). 그 뒤 남은 지켜볼 시간은 폰이 깨어 있을 때만 확인한다. */
const val COMMENT_WAKE_MILLIS = 10 * 60_000L

/** 처음 [COMMENT_WAKE_MILLIS] 안인 지켜보는 글이 있으면 폰을 깨워 둔다. [detectedAts]는 글마다 지켜보기 시작한 단조 시각. */
internal fun commentWatchNeedsWake(detectedAts: Collection<Long>, now: Long): Boolean =
    detectedAts.any { now - it < COMMENT_WAKE_MILLIS }

private suspend fun watchComments(
    latest: () -> CommentMonitorConfig,
    nowMillis: () -> Long,
    checkpoint: CommentMonitorCheckpoint?,
    onFailing: () -> Unit,
    onRecovered: () -> Unit,
    wallMillis: () -> Long,
    onWatching: (Boolean) -> Unit
) {
    var rulesFor: List<String>? = null
    var rules = SplitRules(emptyList())
    val watchedPosts = linkedMapOf<String, WatchedPost>()
    var latestGallogNo: Long? = null
    var lastSaved: SeenPost? = null
    var watching = false
    var firstCheck = true
    // 기준 글 번호를 정하기 전에 빈 목록을 받은 횟수.
    var emptyFirstChecks = 0
    // 뒤쪽을 못 받아 기준을 못 올린 동안 이미 넣은 글. 지켜볼 시간이 끝난 글을 다시 넣지 않는다.
    val addedSinceBaseline = HashSet<Long>()
    // 마지막으로 지운 뒤 삭제를 거절당했는지. 그랬으면(로그인 풀림) 다시 지워질 때까지 알림을 남긴다.
    var deleteRefused = false
    // 지켜볼 시간이 끝난 글을 빼고, 폰을 깨워 둘 글([commentWatchNeedsWake])이 생기거나 없어졌으면 알린다.
    // 글 목록 요청이 실패해도 끝난 글은 뺀다(폰을 계속 깨우지 않게).
    fun expireAndSignal(expiresAfter: Long) {
        val now = nowMillis()
        watchedPosts.entries.removeAll { now - it.value.detectedAt >= expiresAfter }
        val wake = commentWatchNeedsWake(watchedPosts.values.map { it.detectedAt }, now)
        if (wake != watching) {
            watching = wake
            onWatching(watching)
        }
    }
    while (currentCoroutineContext().isActive) {
        val config = latest()
        if (config.keywords != rulesFor) {
            rulesFor = config.keywords
            // 틀린 패턴이 섞여 들어와도 패턴만 빼고 나머지는 지킨다.
            rules = SplitRules(config.keywords)
        }
        val expiresAfter = config.monitorMinutes * 60_000L
        val firstPage = config.cleaner.getRecentWrittenPosts()
        // 막히지 않았는데 못 받았으면(로그인 풀림·연결 오류) 실패로 세고 다음 확인까지 기다린다.
        if (firstPage == null && !GallogWork.isBlocked) {
            recordCheck(ok = false, proved = false, onFailing, onRecovered)
            expireAndSignal(expiresAfter)
            awaitInterval(latest) { expireAndSignal(latest().monitorMinutes * 60_000L) }
            continue
        }
        // 갤로그가 막혔으면 새 글 찾기만 건너뛴다. 댓글은 갤러리에서 읽고 지워 이미 지켜보던 글은 계속 본다.
        if (firstPage == null) {
            expireAndSignal(expiresAfter)
        } else {
            val account = config.myUserId
            val newest = firstPage.maxOfOrNull(MonitoredWrittenPost::gallogNo)
            val now = nowMillis()
            val wallNow = wallMillis()
            val resumed = if (latestGallogNo == null && account.isNotEmpty()) resumable(checkpoint?.load(account), wallNow, expiresAfter) else null
            // 이어 볼 때는 지켜보던 글 중 가장 오래된 글 앞부터 훑는다.
            val baseline = latestGallogNo ?: resumed?.let { seen -> minOf(seen.latestNo, (seen.watched.keys.minOrNull() ?: Long.MAX_VALUE) - 1) }
            if (baseline == null) {
                // 글이 있는(또는 모르는) 계정의 빈 목록은 한 번 기다린다(디시가 잠깐 빈 목록을 주면 켜기 전 글까지 새 글로 본다).
                // 글이 없는 계정(로그인 때 글 0개)이나 연달아 빈 목록이면 기준 0으로 첫 글부터 지켜본다. 0은 기기에 남기지 않는다.
                // 넘기는 쪽 수도 아래에서 묶는다.
                if (newest != null || config.noPosts || ++emptyFirstChecks >= 2) latestGallogNo = newest ?: 0L
            } else {
                var page = 1
                var posts: List<MonitoredWrittenPost> = firstPage
                var readAll = true
                while (posts.isNotEmpty()) {
                    val reachedKnownPost = posts.any { it.gallogNo <= baseline }
                    posts.filter { it.gallogNo > baseline && it.key !in watchedPosts && it.gallogNo !in addedSinceBaseline }.forEach { post ->
                        val since = if (resumed == null) wallNow else resumedSince(post.gallogNo, resumed, wallNow) ?: return@forEach
                        addedSinceBaseline += post.gallogNo
                        watchedPosts[post.key] = WatchedPost(post, now - (wallNow - since).coerceAtLeast(0L), since)
                    }
                    // ponytail: 꺼진 사이·확인 사이에 쓴 글이 [MAX_NEW_POST_PAGES]쪽을 넘으면 그 뒤는 못 본다(요청이 끝없이 늘지 않게).
                    if (reachedKnownPost || page >= MAX_NEW_POST_PAGES) break
                    delay(Cleaner.POST_REQUEST_DELAY)
                    posts = config.cleaner.getRecentWrittenPosts(++page) ?: run { readAll = false; emptyList() }
                }
                // 뒤쪽을 못 받았으면 기준을 올리지 않고 다음에 다시 훑는다(올리면 그 쪽의 새 글을 영영 안 지켜본다).
                if (readAll) {
                    latestGallogNo = maxOf(resumed?.latestNo ?: baseline, newest ?: baseline)
                    addedSinceBaseline.clear()
                }
            }

            expireAndSignal(expiresAfter)
            // 다시 켰을 때 이어 보려고 남긴다. 바뀐 것이 없으면 1분에 한 번만 쓴다.
            val seenNo = latestGallogNo
            if (account.isNotEmpty() && checkpoint != null && seenNo != null && seenNo > 0) {
                val seen = SeenPost(seenNo, wallNow, watchedPosts.values.associate { it.post.gallogNo to it.sinceWall })
                val last = lastSaved
                if (last == null || last.copy(atMillis = 0) != seen.copy(atMillis = 0) || wallNow - last.atMillis >= 60_000L) {
                    runCatching { checkpoint.save(account, seen) }
                    lastSaved = seen
                }
            }
        }
        val tally = CheckTally()
        val listed = firstPage.orEmpty().mapTo(HashSet()) { it.key }
        // 글 사이 간격은 댓글 목록 요청이 앱 전체에서 같이 지킨다(CommentListPace).
        var lastDeleteAt: Long? = null
        for (watched in watchedPosts.values.toList()) {
            // 디시가 댓글 목록을 막았으면(앱 전체가 쉬는 중) 이번 회차는 여기서 멈춘다: 풀릴 때까지 기다리지 않고, 실패로도 세지 않는다.
            if (CommentListPace.shared.paused()) break
            val comments = config.cleaner.getMonitoredPostComments(watched.post)
            if (comments == null) {
                if (CommentListPace.shared.paused()) break
                if (watched.post.key in listed) tally.fetches++
                continue
            }
            tally.fetches++
            tally.fetchesOk++
            comments.filter { it.id !in watched.deletedCommentIds }
                .mapNotNull { comment -> rules.match(comment, config.myUserId)?.let { comment to it } }
                .forEach { (comment, _) ->
                    // 삭제 요청 사이는 다른 글끼리도 1초 띄운다(사용자 2026-11-12: 1초).
                    lastDeleteAt?.let { (it + 1_000L - System.nanoTime() / 1_000_000).takeIf { w -> w > 0 }?.let { w -> delay(w) } }
                    // 지우는 사이 사용자가 규칙을 빼거나 바꿨을 수 있다. 지우기 직전 규칙으로 다시 보고, 이제 안 맞으면 남긴다.
                    val current = latest()
                    if (current.keywords != rulesFor) {
                        rulesFor = current.keywords
                        rules = SplitRules(current.keywords)
                    }
                    val match = rules.match(comment, current.myUserId) ?: return@forEach
                    lastDeleteAt = System.nanoTime() / 1_000_000
                    tally.deletes++
                    if (config.cleaner.deleteMonitoredPostComment(watched.post, comment.id)) {
                        watched.deletedCommentIds += comment.id
                        tally.deletesOk++
                        CommentCleanerLog.state.update { it.deleted(comment.content, match, System.currentTimeMillis()) }
                    }
                }
        }
        if (tally.reallyChecked(listed = firstPage != null, commentsPaused = watchedPosts.isNotEmpty() && CommentListPace.shared.paused()))
            CommentCleanerLog.state.update { it.copy(lastCheckedAt = System.currentTimeMillis()) }
        if (tally.deletesOk > 0) deleteRefused = false else if (tally.deletes > 0) deleteRefused = true
        // 갤로그가 막힌 확인은 지우기를 해 봤을 때만 센다(안 했으면 로그인이 살아 있는지 모른다).
        if (firstPage != null || tally.deletes > 0) {
            recordCheck(!tally.failed, proved = tally.deletesOk > 0 || firstCheck || !deleteRefused, onFailing, onRecovered)
            firstCheck = false
        }
        // 확인 간격이 길어도 깨우기는 글마다 10분에서 끝나게 기다리는 동안에도 다시 본다.
        awaitInterval(latest) { expireAndSignal(latest().monitorMinutes * 60_000L) }
    }
}

/** 다음 확인까지 기다린다. 기다리는 중에 간격을 바꾸면 바로 새 간격을 따른다(1초 단위로 다시 보고 [onTick]을 부른다). */
private suspend fun awaitInterval(latest: () -> CommentMonitorConfig, onTick: () -> Unit = {}) {
    var waited = 0L
    while (waited < latest().intervalSeconds * 1_000L) {
        delay(1_000L)
        waited += 1_000L
        onTick()
    }
}

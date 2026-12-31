package com.dccleaner.app.ranking

import com.dccleaner.app.userposts.isPersonGalleryAddress
import com.dccleaner.app.network.CommentListPace
import com.dccleaner.app.network.DC_WALL_MESSAGE
import com.dccleaner.app.util.JvmSync
import com.dccleaner.app.runtime.deleteEngineDispatcher
import androidx.collection.MutableIntList
import androidx.collection.MutableLongList
import androidx.collection.MutableLongSet
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sign
import kotlin.time.TimeSource

/** [badInput]이면 주소·ID가 틀린 것이라 다시 시도해도 같다. 화면은 주소 칸 아래에 빨갛게 보인다. */
class GalleryRankingException(message: String, val badInput: Boolean = false) : Exception(message)

/**
 * 댓글을 받아야 할 글의 번호·댓글 수. 글 원본 대신 이것만 숫자 목록 두 개로 남겨 메모리를 아낀다.
 * 글 목록을 읽는 동안 늘어나고, 댓글 일꾼들이 앞에서부터 한 쪽(100개)씩 가져간다. 목록을 다 읽으면 [close]로 닫는다.
 */
class CommentTargets {
    /** 받을 댓글 한 쪽. [target]은 대상 글 순번(목록 순서). */
    class Page(val target: Int, val no: Long, val page: Int)

    private val nos = MutableLongList()
    private val counts = MutableIntList()
    private var nextTarget = 0
    private var nextPage = 1
    @Volatile private var done = 0
    /**
     * 가져갈 수 있는 쪽 수(+ 닫힘 1). 쪽이 생길 때마다 기다리던 일꾼을 하나씩만 깨운다(50명이 한꺼번에 깨지 않게).
     * 쪽마다 하나씩 쌓아 두는 줄이 아니라 숫자 하나라 대상이 몇백만 쪽이어도 가볍다.
     */
    private val ready = Semaphore(Int.MAX_VALUE, Int.MAX_VALUE)
    /** 받을 쪽 수 합. 목록을 읽는 동안 늘어난다. */
    @Volatile var pages = 0
        private set
    /** 목록에서 모은 글 수. 목록을 다 읽기 전에는 -1. */
    @Volatile var posts = -1
        private set
    val closed get() = posts >= 0

    @JvmSync fun add(no: Long, commentCount: Int) {
        nos.add(no)
        counts.add(commentCount)
        val added = (commentCount + 99) / 100
        pages += added
        repeat(added) { ready.release() }
    }

    /** 글 목록을 다 읽었다. 남은 쪽을 다 가져가면 일꾼들이 끝난다. */
    @JvmSync fun close(postCount: Int) {
        posts = postCount
        ready.release()
    }

    @JvmSync private fun poll(): Page? {
        if (nextTarget >= nos.size) return null
        val page = Page(nextTarget, nos[nextTarget], nextPage)
        if (nextPage * 100 >= counts[nextTarget]) { nextTarget++; nextPage = 1 } else nextPage++
        return page
    }

    /**
     * 다음에 받을 쪽. 아직 없으면 목록이 더 넘겨줄 때까지 기다리고, 닫혔는데 남은 게 없으면 null.
     * 닫히기 전에는 받은 몫마다 쪽이 하나씩 있다. 닫힌 뒤 빈손이면 닫힘 몫을 다음 일꾼에게 넘겨 차례로 끝낸다.
     */
    suspend fun next(): Page? {
        ready.acquire()
        poll()?.let { return it }
        ready.release()
        return null
    }

    @JvmSync fun finished() = ++done

    /** 끝내 받지 못하고 뺀 댓글 쪽 수(오래 막힘·끊김·이상한 응답). 0보다 크면 결과에 댓글이 모자랄 수 있다고 알린다. */
    @Volatile var missedPages = 0
        private set
    @JvmSync fun missed() { missedPages++ }

    /** 받은 쪽 수. 목록을 읽는 동안에도 남은 시간 어림에 쓴다. */
    val finishedPages get() = done

    /** 목록을 다 읽은 뒤의 댓글 진행. */
    @JvmSync fun progress() = CrawlProgress(CrawlProgress.Stage.COMMENTS, posts.coerceAtLeast(0), 1f, done, pages)
}

data class CrawlProgress(
    val stage: Stage,
    val posts: Int = 0,
    /** 글 목록에서 기간 시작까지 얼마나 내려왔는지 0~1. */
    val listFraction: Float = 0f,
    val commentRequestsDone: Int = 0,
    val commentRequestsTotal: Int = 0,
    /** 글 목록에서 어느 날짜까지 내려왔는지. */
    val reachedDate: LocalDate? = null,
    /** 기간 끝이 있는 페이지를 찾아 건너뛰는 중. */
    val seeking: Boolean = false,
    /** 글·댓글을 다 모을 때까지 남은 시간(초) 어림([TotalEtaClock]). 아직 어림할 수 없으면 null. */
    val etaSeconds: Long? = null,
    /** 댓글을 건너뛰기로 해 글로만 마무리하는 중. 화면을 다시 열어도 그대로 보이게 상태에 둔다. */
    val skipping: Boolean = false,
    /** 지금까지 읽은 글 목록 쪽 수. 글 단계에서 앞으로 생길 댓글 쪽을 어림하는 데 쓴다. */
    val listPages: Int = 0
) {
    enum class Stage { RESOLVING, POSTS, COMMENTS }
}

/** 시작 페이지 탐색에서 본 목록 한 장. 빈 페이지(마지막 페이지 너머)는 시각이 모두 null. */
internal class SeekPage(val page: Int, val median: LocalDateTime?, val oldest: LocalDateTime?, val minutesPerPage: Double) {
    /** 이 페이지에서 기간 끝(end)보다 옛 글이 보이면, 기간이 여기나 앞쪽에서 끝난다. */
    fun reaches(end: LocalDateTime) = oldest?.isBefore(end) ?: true

    companion object {
        /** 끌올·공지가 섞여도 흔들리지 않게 가운데 시각과 사분위 간격(×2 = 한 장 분량)을 쓴다. */
        fun of(page: Int, times: List<LocalDateTime>): SeekPage {
            if (times.isEmpty()) return SeekPage(page, null, null, 0.0)
            val sorted = times.sorted()
            return SeekPage(page, sorted[sorted.size / 2], sorted.first(),
                minutesBetween(sorted[sorted.size / 4], sorted[sorted.size * 3 / 4]) * 2)
        }
    }
}

/**
 * 갤창랭킹이 디시에 보내는 요청. 앱은 OkHttp, 아이폰 사파리는 Userscripts 요청으로 잇는다(로그인 없이, PC 화면으로).
 * 연결이 안 됐거나 본문을 다 받지 못했으면 null. [Reply.url]은 옮겨 간 뒤 주소.
 * 취소되면 보내던 요청을 끊고 바로 끝나야 한다(목록이 실패하거나 만들기를 멈추면 받던 댓글을 기다리지 않게).
 */
internal interface RankingHttp {
    class Reply(val code: Int, val body: String, val url: String) {
        val ok get() = code in 200..299
    }
    suspend fun get(url: String): Reply?
    /** 폼 POST. [headers]는 이 요청에만 더할 머리. */
    suspend fun post(url: String, form: List<Pair<String, String>>, headers: Map<String, String>): Reply?
    /** 그림 받기. 못 받으면 null. */
    suspend fun bytes(url: String): ByteArray?
}

/** 앱은 OkHttp, 아이폰 사파리는 Userscripts 요청. */
internal expect fun defaultRankingHttp(): RankingHttp

private val GALLERY_INFO = Regex(""""gallery":\{([^{}]*)\}""")
private val GALLERY_INFO_ID = Regex(""""id":"([^"]*)"""")
private val GALLERY_INFO_NICK = Regex(""""nick":"((?:[^"\\]|\\.)*)"""")

/**
 * 글쓰기 페이지에 기본 닉 칸이 없을 때(로그인한 채 받으면 고닉 칸만 나온다 — 아이폰 사파리판은 Userscripts 요청에 사파리 로그인 쿠키가 붙는다)
 * 페이지 안 갤 정보(`"gallery":{"id":…,"nick":"야갤러"}`)에서 기본 닉을 읽는다. 다른 갤 정보면 쓰지 않는다.
 */
internal fun galleryInfoNick(html: String, galleryId: String): String? = GALLERY_INFO.findAll(html).firstNotNullOfOrNull { m ->
    val body = m.groupValues[1]
    if (GALLERY_INFO_ID.find(body)?.groupValues?.get(1) != galleryId) return@firstNotNullOfOrNull null
    GALLERY_INFO_NICK.find(body)?.groupValues?.get(1)?.let(::unescapeJsonText)?.trim()?.takeIf(String::isNotEmpty)
}

private fun unescapeJsonText(s: String): String = buildString {
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '\\' && i + 1 < s.length) {
            val n = s[i + 1]
            if (n == 'u' && i + 5 < s.length) { s.substring(i + 2, i + 6).toIntOrNull(16)?.let { append(it.toChar()); i += 6; continue } }
            append(when (n) { 'n' -> '\n'; 't' -> '\t'; else -> n }); i += 2; continue
        }
        append(c); i++
    }
}

/** 갤창랭킹이 쓰는 HTML·주소 풀기. 앱은 Jsoup·java.net, 아이폰 사파리는 브라우저 DOMParser·URL로 같은 칸을 읽는다. */
internal expect object RankingHtml {
    fun listPage(html: String): List<RankingPost>
    fun coverUrl(html: String): String?
    fun titleName(html: String): String?
    /** 글쓰기 페이지의 기본 닉(#gall_nick_name). 없으면 null. */
    fun defaultNick(html: String): String?
    /** img 태그나 주소에서 디시 도메인 아이콘 주소만. 아니면 빈 칸. */
    fun iconUrl(raw: String): String
    /** 주소를 (호스트 소문자, 경로, 날 쿼리)로. 주소가 아니면 null. */
    fun splitUrl(text: String): Triple<String, String, String?>?
    /** 쿼리 값 하나를 푼다(+는 띄어쓰기). */
    fun decodeQueryValue(text: String): String
}

/** 흐른 시간(나노초). 앱의 System.nanoTime처럼 차이만 쓴다. */
private val CRAWL_CLOCK = TimeSource.Monotonic.markNow()
internal fun crawlNanos(): Long = CRAWL_CLOCK.elapsedNow().inWholeNanoseconds

/**
 * 갤러리 목록(PC, 100개씩)과 댓글 API로 기간 안의 글·댓글을 모은다. 로그인은 필요 없다.
 * 오래전 기간이면 기간 끝이 있는 페이지를 먼저 찾아 그 사이 글을 건너뛴다.
 * 디시가 막지 않도록 동시 요청은 합쳐 [REQUEST_LIMIT]개까지다: 목록을 읽는 동안 목록 3장 + 댓글 47개, 다 읽으면 댓글 50개.
 * 댓글·글 목록 요청은 거기에 더해 앱 전체 속도 [CommentListPace]를 지킨다.
 */
internal class GalleryRankingCrawler(
    private val http: RankingHttp,
    private val ownPace: CommentListPace? = null,
    /** 글 목록 한 쪽을 계속 못 받을 때 랭킹 전체를 그만두기까지 기다리는 시간. 디시가 막았으면(200·빈 본문) [pages]가 따로 기다린다. */
    private val listGiveUpMillis: Long = MAX_BLOCK_MILLIS,
    private val ownPages: CommentListPace? = null,
    /** 댓글 한 쪽이 통신 실패·서버 오류로 이만큼 계속 못 받으면 그 쪽만 빼고 간다. */
    private val commentOutageGiveUpMillis: Long = MAX_BLOCK_MILLIS,
    /** 서버가 재 둔 댓글 목록 속도. 없으면 null. */
    private val fetchPace: suspend () -> Int? = { null }
) {
    private val pace get() = ownPace ?: CommentListPace.shared
    private val pages get() = ownPages ?: CommentListPace.boardPages

    suspend fun updatePace() { fetchPace()?.let { pace.limitTo(it) } }

    suspend fun resolve(input: String): RankingGallery = withContext(deleteEngineDispatcher) {
        val (id, kind) = parseGalleryInput(input)
            ?: throw GalleryRankingException("갤러리 주소나 ID를 확인해 주세요", badInput = true)
        val candidates = kind?.let(::listOf) ?: listOf(GalleryKind.MAJOR, GalleryKind.MINOR, GalleryKind.MINI)
        for (candidate in candidates) {
            val html = get(listUrl(id, candidate, page = 1, listNum = 1)) ?: continue
            // 정식 주소로 마이너 갤러리를 열면 마이너 주소로 보내는 짧은 페이지가 온다.
            if (candidate == GalleryKind.MAJOR && "mgallery/board/lists" in html && "us-post" !in html) {
                if (kind == null) return@withContext minorGallery(id)
                continue
            }
            if ("us-post" in html) return@withContext RankingGallery(id, candidate, titleName(html) ?: id, coverUrl(html).orEmpty())
        }
        throw GalleryRankingException("갤러리를 찾지 못했어요. 주소나 ID를 확인해 주세요", badInput = true)
    }

    /** 갤러리마다 정한 기본 닉(유동 기본값)도 '아무나'로 보고 순위에서 뺀다. */
    suspend fun defaultNick(gallery: RankingGallery): String? = withContext(deleteEngineDispatcher) {
        // 디시가 답하지 않아 못 받았으면 멈춘다([get]이 던진다). 모른 채 가면 기본 닉 유동이 한 사람처럼 순위에 섞인다.
        // 그 밖의 까닭(아이폰에서 모바일 화면으로 돌려보냄 등)이면 기본 닉 없이 간다.
        val html = try { get("https://gall.dcinside.com/${gallery.kind.listPath}/write/?id=${gallery.id}") }
            catch (e: GalleryRankingException) { if (e.message == NO_ANSWER_MESSAGE || e.message == DC_WALL_MESSAGE) throw e else null }
            ?: return@withContext null
        runCatching { RankingHtml.defaultNick(html) ?: galleryInfoNick(html, gallery.id) }.getOrNull()
    }

    /**
     * 기간의 글을 받는 대로 [onPost]에 넘기고 원본은 버린다. 댓글이 있는 글은 넘긴 뒤 [targets]에 더해, 댓글 일꾼이 바로 받기 시작한다.
     * 다 읽으면 [targets]를 닫는다. 읽는 동안 [limit]에서 목록 몫(3)을 잡아 둔다.
     */
    suspend fun collectPosts(
        gallery: RankingGallery,
        dates: ClosedRange<LocalDate>,
        targets: CommentTargets,
        onPost: (RankingPost) -> Unit,
        onProgress: (CrawlProgress) -> Unit,
        limit: Semaphore = Semaphore(LIST_BATCH)
    ) {
        var held = 0
        val posts = try {
            repeat(LIST_BATCH) { limit.acquire(); held++ }
            readList(gallery, dates, targets, onPost, onProgress)
        } finally {
            repeat(held) { limit.release() }
        }
        targets.close(posts)
    }

    private suspend fun readList(
        gallery: RankingGallery,
        dates: ClosedRange<LocalDate>,
        targets: CommentTargets,
        onPost: (RankingPost) -> Unit,
        onProgress: (CrawlProgress) -> Unit
    ): Int = coroutineScope {
        val start = dates.start.atStartOfDay()
        val end = dates.endInclusive.plusDays(1).atStartOfDay()
        val spanMinutes = ((end.utcSeconds() - start.utcSeconds()) / 60).toFloat()
        // 찾는 사이·읽는 사이 페이지가 밀리면 같은 글이 뒤쪽에 다시 온다. 그래서 최근 [RECENT_PAGES]쪽의 번호만 기억해 거른다.
        // '본 가장 작은 번호 이상이면 본 글'로 거르지 않는 건, 쪽 맨 아래 끌올 글이 removeBumpedPosts를 빠져나가면
        // 그 아래 번호의 새 글을 다 버리게 되어서다. 읽는 사이 새 글이 수천 개 올라오거나, 쪽 안 큰 번호 구멍 때문에
        // 남은 끌올 글의 제자리가 수천 개 아래여도 이 창 안에서 걸러진다.
        val recentPages = ArrayDeque<MutableLongList>()
        val recent = MutableLongSet()
        var posts = 0
        var listPages = 0
        suspend fun seekPage(p: Int) = SeekPage.of(p,
            removeBumpedPosts(parseListPage(requireHtml(listUrl(gallery.id, gallery.kind, p, LIST_NUM)))).map { it.time })
        val first = seekPage(1)
        if (!first.reaches(end)) onProgress(CrawlProgress(CrawlProgress.Stage.POSTS, seeking = true))
        // 찾는 사이 글이 지워져 페이지가 밀릴 수 있어 한 장 앞부터 읽는다. 겹친 글은 번호로 거른다.
        var page = (seekStartPage(first, end, ::seekPage) - 1).coerceAtLeast(1)
        while (true) {
            val batch = (page until page + LIST_BATCH).map { p ->
                async(deleteEngineDispatcher) { requireHtml(listUrl(gallery.id, gallery.kind, p, LIST_NUM)) }
            }
            // 끝에 닿으면 같이 보낸 뒷쪽은 필요 없다: 기다리지 않고 끊는다(그 쪽이 막혀 다 모은 랭킹이 늦어지거나 실패하지 않게).
            fun done(): Int { batch.forEach { it.cancel() }; return posts }
            page += LIST_BATCH
            for (pending in batch) {
                val parsed = removeBumpedPosts(parseListPage(pending.await()))
                if (parsed.isEmpty()) return@coroutineScope done()
                val kept = MutableLongList()
                recentPages.addLast(kept)
                if (recentPages.size > RECENT_PAGES) recentPages.removeFirst().forEach { recent.remove(it) }
                for (post in parsed) {
                    if (post.time.isBefore(start)) return@coroutineScope done()
                    if (post.time.isBefore(end) && recent.add(post.no)) {
                        kept.add(post.no)
                        posts++
                        onPost(post)
                        if (post.commentCount > 0) targets.add(post.no, post.commentCount)
                    }
                }
                val oldest = parsed.last().time
                val covered = ((end.utcSeconds() - oldest.utcSeconds()) / 60).coerceIn(0, spanMinutes.toLong())
                listPages++
                // 댓글 쪽 수는 다 끝나기까지 남은 시간을 어림하는 데만 쓴다(이 단계 화면은 글 수만 보인다).
                onProgress(CrawlProgress(CrawlProgress.Stage.POSTS, posts, covered / spanMinutes,
                    targets.finishedPages, targets.pages,
                    reachedDate = oldest.toLocalDate().coerceAtMost(dates.endInclusive), listPages = listPages))
            }
        }
        @Suppress("UNREACHABLE_CODE")
        posts
    }

    /**
     * 댓글을 일꾼 [REQUEST_LIMIT]명이 [targets]에서 한 쪽씩 가져가 받는 즉시 [onComment]에 넘긴다. 쌓아 두지 않아 메모리가 늘지 않고,
     * 느린 페이지 하나가 나머지를 막지도 않는다. 글 목록을 읽는 동안에도 이미 넘어온 글부터 받고, 동시 요청은 [limit]으로 목록과 함께 센다.
     * 도착 순서는 실행마다 다르므로 원래 순서([commentOrder])를 함께 넘긴다. 진행은 목록을 다 읽은 뒤부터 알린다.
     */
    suspend fun collectComments(
        gallery: RankingGallery,
        targets: CommentTargets,
        onComment: (comment: RankingComment, order: Long) -> Unit,
        onProgress: (CrawlProgress) -> Unit,
        limit: Semaphore = Semaphore(REQUEST_LIMIT)
    ) = coroutineScope {
        pace.restartBlockClock()
        repeat(REQUEST_LIMIT) {
            launch(deleteEngineDispatcher) {
                // 잘 받아지는 페이지에는 멈출 틈(delay 등)이 없어, 취소·다른 일꾼의 실패를 매번 직접 확인하지 않으면 끝까지 받는다.
                while (isActive) {
                    val page = targets.next() ?: break
                    val text = limit.withPermit { postForm(gallery, page.no, page.page) }
                    if (text == null) targets.missed()
                    // 연도 없는 댓글 시각("01.01 00:05")은 받을 때 시각으로 푼다: 12월 31일 밤에 시작해 자정을 넘기면 새해 댓글이 된다.
                    val comments = text?.let { parseComments(it, kstNow(), page.no) }.orEmpty()
                    // 받는 사이 취소됐다면 버려진 집계에 더하지 않는다.
                    ensureActive()
                    comments.forEachIndexed { i, comment -> onComment(comment, commentOrder(page.target, page.page, i)) }
                    targets.finished()
                    if (targets.closed) onProgress(targets.progress())
                }
            }
        }
    }

    private fun listUrl(id: String, kind: GalleryKind, page: Int, listNum: Int) =
        "https://gall.dcinside.com/${kind.listPath}/lists/?id=$id&page=$page&list_num=$listNum"

    private suspend fun minorGallery(id: String): RankingGallery {
        val html = get(listUrl(id, GalleryKind.MINOR, 1, 1))
        return RankingGallery(id, GalleryKind.MINOR, html?.let(::titleName) ?: id, html?.let(::coverUrl).orEmpty())
    }

    /**
     * 막히거나 실패하면 쉬었다가 다시 받는다(1.5초씩 늘려 최대 1분). 몇 분 동안 못 받으면 랭킹을 멈춘다 — 모은 것을 버리니 몇 초 만에 그만두지 않는다.
     * 디시가 막으면(200·빈 본문, 댓글 목록은 보통 10분 안팎) 1분씩 쉬며 20분까지 기다리고, 풀리면 절반 속도로 잇는다([CommentListPace.boardPages]). 그동안 진행 카드가 막힘을 알린다.
     */
    private suspend fun requireHtml(url: String): String = checkNotNull(fetch(url, required = true))

    /** 없는 페이지(404 등)는 기다리지 않고 null. 통신 실패·디시 서버 오류는 몇 번 다시 받고, 그래도면 던진다(맞는 주소를 틀렸다고 하지 않게). 막힘은 [requireHtml]처럼 기다린다 — 막힌 동안 시작해도 '갤러리를 찾지 못했어요'가 되지 않게. */
    private suspend fun get(url: String): String? = fetch(url, required = false)

    private suspend fun fetch(url: String, required: Boolean): String? {
        var failingSince: Long? = null
        var firstFailed: Long? = null
        var attempt = 0
        var walls = 0
        while (true) {
            val asked = crawlNanos()
            // 빈 본문은 끝이 아니라 막힘이다(예전엔 끝으로 보고 조용히 글이 적은 결과를 냈다).
            val reply = pages.whenOpen(blank = { CommentListPace.blankPage(it.code, it.body) }) {
                http.get(url) ?: RankingHttp.Reply(0, "", url)
            } ?: throw GalleryRankingException(NO_ANSWER_MESSAGE)
            // 방어망에 막힌 것은 기다려도 풀리지 않는다: 한 번 튄 것인지만 몇 번 보고 멈춘다.
            if (CommentListPace.walled(reply.code, reply.body)) {
                if (++walls >= RETRIES) throw GalleryRankingException(DC_WALL_MESSAGE)
                delay(1_500L * walls)
                continue
            }
            val text = when {
                !reply.ok -> null
                // 끝을 넘은 쪽은 마지막 쪽으로 돌려보내진다: 빈 글자로 끝을 알린다.
                queryParameter(reply.url, "page") != queryParameter(url, "page") -> ""
                else -> reply.body
            }
            if (!required) {
                val noAnswer = reply.code == 0 || reply.code == 429 || reply.code >= 500
                if (!noAnswer) return text
                if (++attempt >= RETRIES) throw GalleryRankingException(NO_ANSWER_MESSAGE)
                delay(1_500L * attempt)
                continue
            }
            // 목록 없는 200(알림 페이지 등)은 실패로 보고 다시 받는다.
            if (text != null && (text.isEmpty() || "gall_list" in text)) return text
            val now = crawlNanos()
            // 막힘을 기다린 시간(1분부터)은 '계속 실패한 시간'에 넣지 않는다(요청 하나는 길어야 35초).
            if (now - asked >= CommentListPace.BLOCK_PAUSE_MILLIS * 1_000_000) failingSince = null
            val since = failingSince ?: now.also { failingSince = it }
            val first = firstFailed ?: now.also { firstFailed = it }
            // 막힘과 끊김이 번갈아 와도 끝없이 되풀이하지 않는다.
            if ((now - since) / 1_000_000 >= listGiveUpMillis ||
                (now - first) / 1_000_000 >= listGiveUpMillis + CommentListPace.GIVE_UP_MILLIS) throw GalleryRankingException(NO_ANSWER_MESSAGE)
            attempt++
            delay(minOf(1_500L * attempt, 60_000L))
        }
    }

    /** 아이콘은 종류가 몇 개 안 돼서 순서대로 받는다. 못 받은 아이콘은 빼고 그린다. */
    suspend fun fetchIcons(urls: Collection<String>): Map<String, ByteArray> = withContext(deleteEngineDispatcher) {
        urls.filter(String::isNotEmpty).distinct().mapNotNull { url -> http.bytes(url)?.let { url to it } }.toMap()
    }

    /** 댓글 한 쪽의 JSON. 끝내 받지 못해 이 쪽을 빼면 null. */
    private suspend fun postForm(gallery: RankingGallery, no: Long, page: Int): String? {
        val form = listOf("id" to gallery.id, "cmt_id" to gallery.id, "no" to no.toString(), "cmt_no" to no.toString(),
            "focus_cno" to "", "focus_pno" to "", "e_s_n_o" to "zzz", "comment_page" to page.toString(),
            "sort" to "D", "prevCnt" to "", "board_type" to "", "_GALLTYPE_" to gallery.kind.commentType,
            "secret_article_key" to "", "clean" to "", "nptest" to "")
        // 사파리는 Origin·Referer를 넣어도 빠진다(디시는 X-Requested-With만 있으면 답한다, 2026-12-14 확인).
        val headers = mapOf("X-Requested-With" to "XMLHttpRequest", "Origin" to "https://gall.dcinside.com",
            "Referer" to "https://gall.dcinside.com/${gallery.kind.listPath}/view/?id=${gallery.id}&no=$no")
        var failures = 0
        var walls = 0
        var outageSince: Long? = null
        var outageWaits = 0
        while (true) {
            // 막힘이 [MAX_BLOCK_MILLIS] 넘게 이어지면 남은 쪽은 보내지 않고 뺀다(예전처럼 그 쪽 댓글만 빠진 채 끝난다).
            // 줄은 1초치까지만 잡는다: 자동 정리·디시콘 고르기가 랭킹 뒤에 몇 초씩 밀리지 않게.
            if (!pace.await(maxAheadMillis = 1_000, giveUpMillis = MAX_BLOCK_MILLIS)) return null
            var answered = false
            var serverTrouble = false
            var walled = false
            // 본문까지 다 받은 뒤에야 '응답을 받았다'로 친다(본문을 읽다 끊기면 통신 실패다, 그때 null).
            val text = http.post(COMMENT_URL, form, headers)?.let { response ->
                answered = true
                if (response.ok) response.body else null.also {
                    serverTrouble = response.code == 429 || response.code >= 500
                    walled = CommentListPace.walled(response.code, response.body)
                }
            }
            // 통신 실패(와이파이 끊김 등)·디시 서버 오류는 풀릴 때까지 쉬며 다시 받는다(1.5초씩 늘려 최대 1분, [commentOutageGiveUpMillis]까지).
            // 예전엔 4.5초 안에 3번 실패하면 그 쪽 댓글을 조용히 버려, 몇 분 끊기면 수천 쪽이 빠진 결과가 나왔다.
            if (text == null && (serverTrouble || !answered)) {
                val now = crawlNanos()
                val since = outageSince ?: now.also { outageSince = it }
                if ((now - since) / 1_000_000 >= commentOutageGiveUpMillis) return null
                outageWaits++
                delay(minOf(1_500L * outageWaits, 60_000L))
                continue
            }
            if (text != null && text.trimStart().startsWith("{")) {
                pace.cleared()
                return text
            }
            // 200·빈 본문 = 디시가 막음(약 10분): 다 같이 쉬고 이 쪽을 다시 받는다(예전엔 3번 뒤 조용히 버려 댓글이 빠졌다).
            // 통신 실패·서버 오류가 아닌 응답을 받으면 끊김 시간은 다시 센다(20분은 '이어진' 실패 기준).
            outageSince = null
            outageWaits = 0
            if (text != null && text.isBlank()) {
                pace.blocked()
                continue
            }
            // 방어망에 막혔으면 나머지 쪽도 다 막힌다: 댓글이 빠진 순위를 내지 않고 멈춘다.
            if (walled) {
                if (++walls >= RETRIES) throw GalleryRankingException(DC_WALL_MESSAGE)
                delay(1_500L * walls)
                continue
            }
            // JSON이 아닌 200(안내 페이지 등)·실패는 잠깐 쉬고 다시 받는다. 댓글 한 페이지를 못 받아도 전체를 버리지 않는다.
            if (++failures >= RETRIES) return null
            delay(1_500L * failures)
        }
    }

    companion object {
        private const val LIST_NUM = 100
        private const val LIST_BATCH = 3
        /** 디시에 동시에 보내는 요청 수 한도(목록·댓글 합). */
        internal const val REQUEST_LIMIT = 50
        /** 겹친 글을 거르려고 번호를 기억하는 최근 쪽 수. 번호 1만 개(약 160KB)라 가볍다. */
        private const val RECENT_PAGES = 100
        private const val RETRIES = 3
        private const val NO_ANSWER_MESSAGE = "디시인사이드가 응답하지 않아요. 인터넷 연결을 확인하고 잠시 후 다시 시도해 주세요"
        /** 댓글 목록 막힘을 기다리는 최대 시간(막힘은 보통 8~11분). 넘으면 남은 댓글 쪽은 빼고 끝낸다. */
        internal const val MAX_BLOCK_MILLIS = CommentListPace.GIVE_UP_MILLIS
        /** 위쪽 경계를 모를 때 한 번에 건너뛰는 최대 페이지 수. */
        private const val MAX_SEEK_STEP = 1 shl 16
        /** PC 화면을 받으려고 보내는 브라우저 이름(아이폰 사파리도 이걸로 보내야 모바일 화면으로 옮겨 가지 않는다). */
        internal const val USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
        private const val COMMENT_URL = "https://gall.dcinside.com/board/comment/"
        private val json = Json { ignoreUnknownKeys = true }

        /** 주소의 쿼리 값(첫 번째, 풀어서). 없으면 null. */
        internal fun queryParameter(url: String, name: String): String? =
            url.substringAfter('?', "").substringBefore('#').split('&').firstNotNullOfOrNull { part ->
                part.split('=', limit = 2).takeIf { it[0] == name }?.let { RankingHtml.decodeQueryValue(it.getOrElse(1) { "" }) }
            }

        /** PC·모바일 주소, 또는 ID만 받는다. 종류를 알 수 없으면 kind가 null. */
        internal fun parseGalleryInput(input: String): Pair<String, GalleryKind?>? {
            val text = input.trim()
            if (text.matches(ID_REGEX)) return text to null
            val (host, path, rawQuery) = RankingHtml.splitUrl(if ("://" in text) text else "https://$text") ?: return null
            val id = rawQuery?.split('&')?.firstNotNullOfOrNull { part ->
                part.split('=', limit = 2).takeIf { it.size == 2 && it[0] == "id" }?.get(1)
                    ?.let(RankingHtml::decodeQueryValue)
            }
            return when {
                // 인물 갤러리는 아직 못 읽는다. ID만 떼어 찾으면 같은 ID의 다른 갤러리(예: 0due 미니)를 말없이 보여 준다.
                isPersonGalleryAddress(text) -> null
                host == "gall.dcinside.com" && id != null -> id to when {
                    path.startsWith("/mgallery/") -> GalleryKind.MINOR
                    path.startsWith("/mini/") -> GalleryKind.MINI
                    else -> null // 정식 주소로 마이너 갤러리를 열 수도 있어 확인한다.
                }
                host == "m.dcinside.com" -> {
                    val segments = path.split('/').filter(String::isNotEmpty)
                    when (segments.firstOrNull()) {
                        "mini" -> segments.getOrNull(1)?.let { it to GalleryKind.MINI }
                        "board", "write" -> segments.getOrNull(1)?.let { it to null }
                        else -> null
                    }
                }
                else -> null
            }?.takeIf { it.first.matches(ID_REGEX) }
        }

        private val ID_REGEX = Regex("[A-Za-z0-9_]{2,40}")

        /**
         * 옛 글이 처음 보이는(oldest < end) 가장 앞 페이지를 찾는다. 1페이지에서 보이면 1.
         * lo(모두 end보다 새 글)와 hi(end에 닿았거나 빈 페이지) 사이를 좁혀 hi == lo+1이면 hi.
         */
        internal suspend fun seekStartPage(first: SeekPage, end: LocalDateTime, probe: suspend (Int) -> SeekPage): Int {
            if (first.reaches(end)) return 1
            var lo = first
            var hi: SeekPage? = null
            var expansions = 0
            var streak = 0
            var stalls = 0
            while (true) {
                hi?.takeIf { it.page == lo.page + 1 }?.let { return it.page }
                val width = hi?.let { it.page - lo.page }
                val next = probe(nextSeekPage(first, lo, hi, end, expansions, streak, stalls))
                if (next.reaches(end)) {
                    hi = next
                    streak = if (streak > 0) streak + 1 else 1
                } else {
                    lo = next
                    streak = if (streak < 0) streak - 1 else -1
                    if (hi == null) expansions++
                }
                val narrowed = hi?.let { it.page - lo.page }
                if (width != null && narrowed != null) stalls = if (narrowed > (width + 1) / 2) stalls + 1 else 0
            }
        }

        /**
         * 다음에 볼 페이지. 경계가 없으면 글 쓰는 속도로 end까지 거리를 어림하고, 못 미칠 때마다 두 배씩 더 간다.
         * 경계가 있으면 lo·hi의 가운데 시각으로 보간하되, 같은 쪽에 streak번 연달아 떨어졌으면 반대쪽으로
         * 2^streak-1장 더 옮긴다(보간이 조금씩 빗나갈 때 한 장씩 기어가지 않게). 끝을 넘거나 세 번 연속
         * 절반도 못 줄이면 반으로 가른다.
         */
        internal fun nextSeekPage(
            first: SeekPage, lo: SeekPage, hi: SeekPage?, end: LocalDateTime, expansions: Int, streak: Int, stalls: Int
        ): Int {
            val loTime = lo.median!!
            val minutesPerPage = if (lo.page > first.page) minutesBetween(loTime, first.median!!) / (lo.page - first.page)
                else first.minutesPerPage
            val pagesToEnd = minutesBetween(end, loTime) / minutesPerPage.coerceAtLeast(0.1)
            if (hi == null) {
                val step = ceil(pagesToEnd * (1 shl expansions.coerceAtMost(16)))
                return lo.page + step.coerceIn(1.0, MAX_SEEK_STEP.toDouble()).toInt()
            }
            val bisect = (lo.page + hi.page) / 2
            if (stalls >= 3) return bisect
            val hiTime = hi.median
            val interpolated = when {
                hiTime == null -> lo.page + ceil(pagesToEnd)
                hiTime < loTime -> lo.page + (hi.page - lo.page) * minutesBetween(end, loTime) / minutesBetween(hiTime, loTime)
                else -> return bisect
            }
            // 보간이 이미 경계 밖이면(빈 페이지 너머까지 어림하는 등) 옮겨 봐야 소용없다.
            if (interpolated <= lo.page || interpolated >= hi.page + 1) return bisect
            val shift = (1 shl abs(streak).coerceAtMost(20)) - 1
            val guess = interpolated - shift * streak.sign
            return if (guess > lo.page && guess < hi.page) guess.toInt().coerceIn(lo.page + 1, hi.page - 1) else bisect
        }

        /** 갤러리 정보의 대문 이미지 주소. 마이너·미니는 소개 칸(`.mintro_imgbox`) `span.cover`의 배경, 정식은 정보 창 그림(`data-src`). 없으면 null. */
        internal fun coverUrl(html: String): String? = RankingHtml.coverUrl(html)

        internal fun titleName(html: String): String? = RankingHtml.titleName(html)

        /**
         * 댓글의 원래 순서: 대상 글 순번 → 댓글 쪽 → 쪽 안 위치. 대상이 다 정해지기 전에도 매길 수 있고,
         * 다 모은 뒤 쪽을 한 줄로 펼쳐 매긴 순서와 크기 순이 같다. 쪽·위치는 65,536 아래로 본다(한 쪽은 100개).
         */
        internal fun commentOrder(target: Int, page: Int, position: Int): Long =
            target.toLong() shl 32 or (page.toLong() shl 16) or position.toLong()

        internal fun parseListPage(html: String): List<RankingPost> = RankingHtml.listPage(html)

        /**
         * 끌올된 글(아래 글보다 번호가 작은데 위에 있는 글)과 페이지 끝의 동떨어진 옛 글을 뺀다. 끝 글은 번호와 시각이 둘 다
         * 동떨어질 때만 뺀다: 글이 많이 지워진 구간 뒤의 진짜 글은 번호만 멀고 시각은 이어진다.
         */
        internal fun removeBumpedPosts(posts: List<RankingPost>): List<RankingPost> {
            val kept = ArrayList<RankingPost>()
            var maxBelow = Long.MIN_VALUE
            for (post in posts.asReversed()) {
                if (post.no < maxBelow) continue
                maxBelow = post.no
                kept += post
            }
            kept.reverse()
            if (kept.size < 7) return kept
            val gaps = kept.dropLast(1).zipWithNext { a, b -> a.no - b.no }.filter { it > 0 }
            if (gaps.size < 5) return kept
            val boundaryGap = kept[kept.size - 2].no - kept.last().no
            if (boundaryGap <= gaps.average() * 10) return kept
            val seconds = kept.dropLast(1).zipWithNext { a, b -> a.time.utcSeconds() - b.time.utcSeconds() }.map { it.coerceAtLeast(0) }
            val boundarySeconds = kept[kept.size - 2].time.utcSeconds() - kept.last().time.utcSeconds()
            // 시각은 분 단위로 같은 글이 많아 평균이 0에 가까울 수 있어 1시간 아래는 이어진 것으로 본다.
            return if (boundarySeconds >= 3_600 && boundarySeconds > seconds.average() * 10) kept.dropLast(1) else kept
        }

        internal fun parseComments(text: String, now: LocalDateTime, postNo: Long = 0): List<RankingComment> {
            if (text.isBlank()) return emptyList()
            val comments = runCatching { json.parseToJsonElement(text).jsonObject["comments"] as? JsonArray }
                .getOrNull() ?: return emptyList()
            return comments.mapNotNull { element ->
                val c = element.jsonObject
                fun s(key: String) = c[key]?.jsonPrimitive?.contentOrNull.orEmpty()
                val name = s("name")
                if (name.isBlank() || s("del_yn") == "Y" || s("nicktype") == "COMMENT_BOY") return@mapNotNull null
                val time = commentTime(s("reg_date"), now) ?: return@mapNotNull null
                val uid = s("user_id")
                RankingComment(
                    nick = name,
                    uid = uid,
                    ip = if (uid.isBlank()) s("ip") else "",
                    nickType = nickType(uid, s("gallog_icon")),
                    time = time,
                    content = s("memo"),
                    iconUrl = iconUrl(s("gallog_icon")),
                    reply = (s("depth").toIntOrNull() ?: 0) > 0,
                    postNo = postNo
                )
            }
        }

        /** "10.18 10:52:32"는 올해로 보되, 미래가 되면 작년 글이다. "2025.10.18 ..."도 받는다. */
        internal fun commentTime(raw: String, now: LocalDateTime): LocalDateTime? = runCatching {
            val (date, time) = raw.trim().split(' ', limit = 2)
            val parts = date.split('.').map(String::toInt)
            val (h, m, sec) = time.split(':').map(String::toInt).let { Triple(it[0], it[1], it.getOrElse(2) { 0 }) }
            if (parts.size == 3) LocalDateTime(parts[0], parts[1], parts[2], h, m, sec)
            else LocalDateTime(now.year, parts[0], parts[1], h, m, sec).let { if (it.isAfter(now.plusDays(1))) it.minusYears(1) else it }
        }.getOrNull()

        /** img 태그나 주소에서 디시 도메인 아이콘 주소만 뽑는다. 다른 곳 주소는 내려받지 않는다. */
        internal fun iconUrl(raw: String): String = RankingHtml.iconUrl(raw)

        /** 아이콘 주소의 호스트가 디시인지(앱·사파리 같은 판정). */
        internal fun isDcHost(host: String) =
            host == "dcinside.com" || host.endsWith(".dcinside.com") || host == "dcinside.co.kr" || host.endsWith(".dcinside.co.kr")

        internal fun nickType(uid: String, iconHtml: String): NickType = when {
            uid.isBlank() -> NickType.ANON
            "fix_" in iconHtml || "bestcon_fix" in iconHtml -> NickType.FIXED
            else -> NickType.HALF
        }
    }
}

/**
 * 목록 글 종류(data-type)로 개념글인지 본다. 개념글은 icon_recomtxt·icon_recomimg, 실시간 베스트로 가면
 * 아이콘이 icon_btimebest(실베)·icon_lbtimebest(실베라이트)로 바뀌어 recom이 사라지므로 함께 개념글로 센다.
 */
internal fun isConceptType(dataType: String) = "recom" in dataType || "timebest" in dataType

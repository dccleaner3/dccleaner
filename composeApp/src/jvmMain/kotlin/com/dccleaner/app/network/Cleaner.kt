package com.dccleaner.app.network

import com.dccleaner.app.model.*
import okhttp3.*
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import java.util.concurrent.TimeUnit
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import com.twocaptcha.captcha.ReCaptcha
import com.twocaptcha.TwoCaptcha
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpCookie
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import okhttp3.JavaNetCookieJar
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.dccleaner.app.runtime.GallogBlockedException
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.runtime.REGEX_SYNTAX
import com.dccleaner.app.runtime.compileDeletionRegex
import com.dccleaner.app.runtime.containsMatchWithin
import com.dccleaner.app.runtime.deletionRegexProblem
import com.dccleaner.re2j.Pattern as Re2Pattern

interface CleanerDebugLogger {
    fun d(tag: String, message: String)
    fun w(tag: String, message: String, throwable: Throwable? = null)
    fun e(tag: String, message: String, throwable: Throwable? = null)
}

object NoOpCleanerDebugLogger : CleanerDebugLogger {
    override fun d(tag: String, message: String) = Unit
    override fun w(tag: String, message: String, throwable: Throwable?) = Unit
    override fun e(tag: String, message: String, throwable: Throwable?) = Unit
}

/** 로그 파일에 남길 아이디는 앞 두 글자만. */
internal fun maskIdForLog(id: String): String = id.take(2) + "***"

fun interface CleanerLogSink {
    suspend fun addLog(tag: String, message: String)
}

internal fun gallogListItemText(linkElement: Element?, postType: String): String =
    if (postType == "posting") {
        linkElement?.selectFirst(".galltit strong")?.text().orEmpty()
    } else {
        linkElement?.selectFirst("p.txt")?.text().orEmpty()
    }

/** 갤로그 글 줄의 댓글 수 칸(`[3]`, 보이스리플이 붙으면 `[3/1]`)의 앞 숫자. 칸이 없으면(댓글 없음) 0. */
internal fun gallogCommentNum(text: String?): Int = text?.let { Regex("""\d+""").find(it)?.value?.toIntOrNull() } ?: 0

internal fun gallogTotalCount(doc: org.jsoup.nodes.Document): Int? =
    doc.selectFirst("div.option_sort.gallog > span.num")
        ?.text()
        ?.filter(Char::isDigit)
        ?.takeIf(String::isNotEmpty)
        ?.toIntOrNull()

/** 갤로그 위 로그인 버튼이 "로그인"이면 로그인이 풀린 페이지(비공개 갤로그면 "게시물이 없습니다."가 와도 믿으면 안 된다). */
internal fun gallogLoggedOut(doc: org.jsoup.nodes.Document): Boolean {
    val button = doc.selectFirst("a.btn_top_loginout")
    return button?.text()?.trim() == "로그인" || button?.attr("href")?.contains("sign.dcinside.com/login") == true
}

internal enum class GallogListPage { LIST, PAST_END, UNREADABLE }

/** 목록 위 공개 표시가 "비공개"인 갤로그(로그인이 풀렸거나 남의 눈으로 보면 글이 비어 보인다). */
internal fun gallogShowsPrivate(doc: org.jsoup.nodes.Document): Boolean =
    doc.select("div.option_sort.gallog span.greybox").any { it.text().trim() == "비공개" }

/** 갤로그 목록 한 쪽을 읽은 결과. [failure]는 못 받은 까닭(로그용, 개인 정보 없음). */
/** [loggedOut]면 갤로그가 로그인이 풀린 화면으로 왔다(다시 받아도 같아 바로 멈춘다). [gallogBlocked]면 디시가 갤로그를 막아 쉬는 중([GallogWork]). */
internal class GallogListRead(
    val result: PostListResult, val failure: String? = null, val privateGallog: Boolean = false, val loggedOut: Boolean = false,
    val gallogBlocked: Boolean = false
)

/** 갤로그 첫 화면 응답(로그인 없이 만드는 리캡). [html]이 null이면 못 받은 것, [notFound]면 없는 식별코드(404). */
internal class GallogHomeReply(val html: String?, val notFound: Boolean = false, val blocked: Boolean = false, val failure: String? = null, val gallogBlocked: Boolean = false)

/** 갤로그 달력 한 달 응답. [html]이 null이면 못 받은 것, [blocked]면 403(다시 두드리지 않는다), [gallogBlocked]면 막혀 쉬는 중([GallogWork]). */
internal class GallogCalendarReply(val html: String?, val blocked: Boolean = false, val failure: String? = null, val gallogBlocked: Boolean = false)

// 실제: 끝을 넘은 쪽은 HTTP 200 + `location.replace("?p=N")` 한 줄만 온다(갤로그 목록·방명록 모두).
private val GALLOG_PAST_END_SCRIPT = Regex("""location\.replace\(\s*["']\?p=\d+["']\s*\)""")

/**
 * 갤로그 목록 응답의 종류. 로그인 풀림·목록 구조 없는 알 수 없는 페이지(알림 스크립트 등)는 [GallogListPage.UNREADABLE].
 * [guest](로그인 없이 남의 공개 갤로그를 읽을 때)면 로그인 안 된 화면도 목록으로 읽는다(비공개 표시는 부르는 쪽이 본다).
 */
internal fun gallogListPage(doc: org.jsoup.nodes.Document, html: String, guest: Boolean = false): GallogListPage = when {
    !guest && gallogLoggedOut(doc) -> GallogListPage.UNREADABLE
    doc.selectFirst(".cont_listbox, .gallog_empty, div.option_sort.gallog") != null -> GallogListPage.LIST
    GALLOG_PAST_END_SCRIPT.containsMatchIn(html) -> GallogListPage.PAST_END
    else -> GallogListPage.UNREADABLE
}

internal fun loginBoxShowsLoggedIn(html: String): Boolean =
    Jsoup.parse(html).select("#login_box .logout").isNotEmpty()

data class MonitoredWrittenPost(
    val gallogNo: Long,
    val galleryId: String,
    val postNo: String,
    val galleryType: String,
    val postUrl: String
) {
    val key: String get() = "$galleryId:$postNo"
}

data class MonitoredPostComment(
    val id: String,
    val content: String,
    /** 고닉·반고닉 식별코드. 유동이면 빈 칸. */
    val userId: String = "",
    val nick: String = "",
    /** 유동의 IP 앞자리(예: 118.235). */
    val ip: String = "",
    val dccons: List<DcconRef> = emptyList()
)

internal data class MonitoredCommentPage(
    val comments: List<MonitoredPostComment>,
    val totalCount: Int
)

const val COMMENT_CLEANER_REGEX_PREFIX = "정규식:"

/** 쓸 수 없는 이유: `\W`·`\B`·`&&`(예전 판과 뜻이 달라 업데이트 뒤 더 많은 댓글에 맞을 수 있다). */
const val COMMENT_REGEX_WIDENS = "widens"

/**
 * `정규식:` 줄을 쓸 수 없는 이유(삭제 조건 정규식과 같은 RE2 규칙: [REGEX_SYNTAX]·[REGEX_TOO_LARGE]·[REGEX_MATCHES_EMPTY], 그리고 [COMMENT_REGEX_WIDENS]).
 * 빈 식은 [REGEX_SYNTAX]. 쓸 수 있는 줄·낱말 줄은 null. `광고|`·`a*`처럼 빈 글자에도 맞으면 모든 댓글에 걸려 못 쓴다.
 */
fun commentCleanerRuleProblem(rule: String): String? {
    if (!rule.startsWith(COMMENT_CLEANER_REGEX_PREFIX)) return null
    val pattern = rule.removePrefix(COMMENT_CLEANER_REGEX_PREFIX).trim()
    return when {
        pattern.isEmpty() -> REGEX_SYNTAX
        widensOnAndroid(pattern) || "&&" in pattern -> COMMENT_REGEX_WIDENS
        else -> deletionRegexProblem(commentRegexText(pattern))
    }
}

/**
 * 대소문자 무시를 식 앞에 붙인다. 앞에 붙은 `(?i)` 덕에 `/광고/` 같은 줄도 삭제 조건의 `/식/플래그` 모양으로 읽히지 않고
 * 예전 판처럼 글자 그대로 `/`를 찾는다(감싸는 괄호는 `광고)|(.` 같은 틀린 식을 맞는 식으로 바꿔 쓰지 않는다).
 */
private fun commentRegexText(pattern: String) = "(?i)$pattern"

/**
 * 안드로이드 예전 판(자바)은 `\w`에 한글을 넣었고 RE2는 영문·숫자만이라, 반대 뜻인 `\W`·`\B`와 `[^\w…]`는 한글 댓글까지 맞게 된다.
 * 글자 모음은 `[`·`]`로 따라가고(첫 `]`는 글자, `[:alpha:]`는 건너뜀), 역슬래시는 다음 글자와 짝으로 센다.
 */
internal fun widensOnAndroid(pattern: String): Boolean {
    var i = 0
    var classBody = -1 // 지금 글자 모음 안이면 그 첫 글자 자리
    var negated = false
    while (i < pattern.length) {
        val c = pattern[i]
        when {
            c == '\\' && i + 1 < pattern.length -> {
                val n = pattern[i + 1]
                if (n == 'W' || n == 'B' || (negated && classBody >= 0 && n == 'w')) return true
                i += 2; continue
            }
            classBody < 0 && c == '[' -> {
                negated = pattern.getOrNull(i + 1) == '^'
                classBody = i + if (negated) 2 else 1
                i = classBody; continue
            }
            classBody >= 0 && c == '[' && pattern.getOrNull(i + 1) == ':' -> {
                val end = pattern.indexOf(":]", i + 2)
                if (end >= 0) { i = end + 2; continue }
            }
            classBody >= 0 && c == ']' && i > classBody -> { classBody = -1; negated = false }
        }
        i++
    }
    return false
}

/** `정규식:` 줄을 대소문자 무시로 읽는다. 못 쓰는 줄(예전 판에 저장된 앞뒤 확인 등)은 그 줄만 빼고 나머지를 돌려준다. */
fun commentCleanerPatterns(rules: List<String>): List<Re2Pattern> = rules.mapNotNull { rule ->
    if (!rule.startsWith(COMMENT_CLEANER_REGEX_PREFIX) || commentCleanerRuleProblem(rule) != null) return@mapNotNull null
    compileDeletionRegex(commentRegexText(rule.removePrefix(COMMENT_CLEANER_REGEX_PREFIX).trim()))
}

/** 시간 안에 판정하지 못한 정규식은 맞지 않은 것으로 본다(댓글을 남긴다). */
fun commentContainsBlockedKeyword(content: String, keywords: List<String>, patterns: List<Re2Pattern> = emptyList()): Boolean =
    keywords.any { it.isNotBlank() && content.contains(it, ignoreCase = true) } ||
        patterns.any { it.containsMatchWithin(content) == true }

data class DcconPackage(val idx: String, val title: String, val paths: List<String>)

internal fun parseDcconPackage(text: String): DcconPackage? = runCatching {
    val root = Json.parseToJsonElement(text).jsonObject
    val info = root["info"]?.jsonObject ?: return@runCatching null
    val paths = (root["detail"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.stringValue("path")?.takeIf(String::isNotEmpty) }
    DcconPackage(info.stringValue("package_idx"), info.stringValue("title"), paths).takeIf { it.idx.isNotEmpty() && paths.isNotEmpty() }
}.getOrNull()

/** 디시콘 그림 주소(`…/dccon.php?no=값`)에서 값을 꺼낸다. */
internal fun dcconPath(url: String): String? =
    url.substringAfter("dccon.php?no=", "").substringBefore('&').takeIf { it.isNotEmpty() }

private fun JsonObject.stringValue(key: String): String =
    this[key]?.jsonPrimitive?.content.orEmpty()

internal fun parseMonitoredCommentPage(text: String): MonitoredCommentPage? = runCatching {
    val root = Json.parseToJsonElement(text).jsonObject
    val comments = (root["comments"] as? JsonArray).orEmpty().mapNotNull { element ->
        val comment = element as? JsonObject ?: return@mapNotNull null
        if (comment.stringValue("del_yn") == "Y" ||
            comment.stringValue("nicktype") == "COMMENT_BOY"
        ) return@mapNotNull null
        val id = comment.stringValue("no")
        if (id.isBlank()) return@mapNotNull null
        val memo = comment.stringValue("memo")
        val body = Jsoup.parseBodyFragment(memo.replace(Regex("(?i)<br\\s*/?>"), "\n"))
        MonitoredPostComment(
            id,
            body.text(),
            userId = comment.stringValue("user_id"),
            nick = comment.stringValue("name"),
            ip = comment.stringValue("ip"),
            // 움직이는 콘은 <source>에 주소 뒤로 더 붙은 값이 있어, 콘 요소의 data-src(없으면 src)만 쓴다.
            dccons = body.select(".written_dccon").mapNotNull { element ->
                dcconPath(element.attr("data-src").ifBlank { element.attr("src") })?.let { DcconRef(it, element.attr("alt")) }
            }
        )
    }
    MonitoredCommentPage(
        comments,
        root.stringValue("total_cnt").toIntOrNull()
            ?: root.stringValue("comment_cnt").toIntOrNull()
            ?: comments.size
    )
}.getOrNull()

class Cleaner private constructor(
    private val logSink: CleanerLogSink? = null,
    private val debugLogger: CleanerDebugLogger = NoOpCleanerDebugLogger,
    private val loginBoxUrl: String,
    private val loginSubmitUrl: String
) : CleanerPort, CommentMonitorPort {
    companion object {

        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/87.0.4280.66 Safari/537.36"
        private const val DCINSIDE_SITE_KEY =
            "6LcJyr4UAAAAAOy9Q_e9sDWPSHJ_aXus4UnYLfgL"


        const val POST_REQUEST_DELAY = 1000L // 글 요청 간 최소 1초 딜레이
        /** 큰 움직이는 디시콘은 1~2MB라 넉넉히 둔다. */
        private const val DCCON_IMAGE_MAX_BYTES = 4L * 1024 * 1024
        const val PAGE_REQUEST_DELAY = 900L
        private const val MAX_ATTEMPT = 5
        private const val TIMEOUT_SECONDS = 30L


        private const val BASE_URL = "https://www.dcinside.com"
        private const val GALL_BASE_URL = "https://gall.dcinside.com"
        private const val GALLOG_URL = "https://gallog.dcinside.com"
        private const val TWOCAPTCHA_CHECK_URL = "https://2captcha.com/in.php"

        // 모바일 로그인(개발자 모드). 흐름은 dcinside.js의 mobileLogin과 같다.
        private const val MOBILE_LOGIN_URL = "https://msign.dcinside.com/login"
        private const val MOBILE_LOGIN_ACCESS_URL = "https://msign.dcinside.com/login/access"
        private const val MOBILE_RETURN_URL = "https://m.dcinside.com"
        private const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; SM-G973N) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.77 Mobile Safari/537.36"

        private val DC_ZONE_ID: ZoneId = ZoneId.of("Asia/Seoul")
    }

    constructor(
        logSink: CleanerLogSink? = null,
        debugLogger: CleanerDebugLogger = NoOpCleanerDebugLogger
    ) : this(
        logSink,
        debugLogger,
        "$BASE_URL/main/login_box",
        "https://sign.dcinside.com/login/member_check"
    )

    internal constructor(
        loginBoxUrl: String,
        loginSubmitUrl: String,
        logSink: CleanerLogSink? = null,
        debugLogger: CleanerDebugLogger = NoOpCleanerDebugLogger
    ) : this(logSink, debugLogger, loginBoxUrl, loginSubmitUrl)


    private val cookieManager = CookieManager().apply {
        setCookiePolicy(CookiePolicy.ACCEPT_ALL)
    }

    private val client = createHttpClient(cookieManager)
    private val loginMutex = Mutex()

    private var userId: String = ""
    /** 로그인 없이 [userId]의 갤로그를 읽는 Cleaner([asGuestOf]). 로그인 안 된 화면도 목록으로 읽는다. */
    private var guest = false
    private val postList = ArrayDeque<String>()
    private val postUrlMap = mutableMapOf<String, String>() // postNo -> URL 매핑
    private val postDcconMap = mutableMapOf<String, Boolean>() // postNo -> DCcon 여부
    private val postTextMap = mutableMapOf<String, String>() // postNo -> 댓글 텍스트
    private val postDateMap = mutableMapOf<String, LocalDate>() // postNo -> 목록 날짜
    private val postGalleryNameMap = mutableMapOf<String, String>() // postNo -> 목록에 적힌 갤러리 이름
    private var twocaptchaKey: String = ""


    private fun createHttpClient(cookieManager: CookieManager): OkHttpClient {
        return OkHttpClient.Builder()
            .cookieJar(JavaNetCookieJar(cookieManager))
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }

    private fun createLoginHeaders(): Map<String, String> = mapOf(
        "X-Requested-With" to "XMLHttpRequest",
        "Referer" to BASE_URL,
        "User-Agent" to USER_AGENT
    )

    private fun createLoginBoxHeaders(): Map<String, String> = mapOf(
        "X-Requested-With" to "XMLHttpRequest",
        "Referer" to "$BASE_URL/",
        "Accept" to "text/html, */*; q=0.01",
        "User-Agent" to USER_AGENT
    )

    private fun createDeleteHeaders(): Map<String, String> = mapOf(
        "Accept" to "application/json, text/javascript, */*; q=0.01",
        "Accept-Language" to "ko-KR,ko;q=0.9",
        "Connection" to "keep-alive",
        "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
        "Host" to "gallog.dcinside.com",
        "Origin" to GALLOG_URL,
        "Sec-Fetch-Dest" to "empty",
        "Sec-Fetch-Mode" to "cors",
        "Sec-Fetch-Site" to "same-origin",
        "Sec-Fetch-User" to "?1",
        "Upgrade-Insecure-Requests" to "1",
        "X-Requested-With" to "XMLHttpRequest",
        "User-Agent" to USER_AGENT
    )

    private fun isCaptchaError(message: String): Boolean {
        return message.contains("captcha") ||
                message.contains("g-recaptcha") ||
                message.contains("recaptcha")
    }

    private fun describeTwoCaptchaResponse(responseText: String): String =
        when (responseText) {
            "ERROR_KEY_DOES_NOT_EXIST", "ERROR_WRONG_USER_KEY" -> responseText
            else -> "응답 길이: ${responseText.length}"
        }

    override fun getPostListSize(): Int = postList.size

    override fun getPostList(): List<String> = postList.toList()

    override fun getFirstPost(): String? = postList.firstOrNull()

    fun setPostList(posts: List<String>) {
        postList.clear()
        postList.addAll(posts)
    }

    override fun removeFirstPost() {
        if (postList.isNotEmpty()) {
            val postNo = postList.removeFirst()
            postUrlMap.remove(postNo)
            postDcconMap.remove(postNo)
            postTextMap.remove(postNo)
            postDateMap.remove(postNo)
            postGalleryNameMap.remove(postNo)
        }
    }

    override fun clearPostData() {
        postList.clear()
        postUrlMap.clear()
        postDcconMap.clear()
        postTextMap.clear()
        postDateMap.clear()
        postGalleryNameMap.clear()
    }

    override fun exportCollectedPosts(postNumbers: List<String>): List<CollectedPost> =
        postNumbers.map { postNo ->
            CollectedPost(
                postNo = postNo,
                postUrl = postUrlMap[postNo],
                isDccon = postDcconMap[postNo] ?: false,
                text = postTextMap[postNo] ?: "",
                date = postDateMap[postNo]?.toString(),
                // 삭제 제한 말머리 질문에 갤러리 ID 대신 이름을 보이려고 큐에도 싣는다.
                galleryName = postGalleryNameMap[postNo]
            )
        }

    override fun importCollectedPosts(posts: List<CollectedPost>) {
        clearPostData()
        posts.forEach { post ->
            postList.addLast(post.postNo)
            post.postUrl?.let { postUrlMap[post.postNo] = it }
            postDcconMap[post.postNo] = post.isDccon
            postTextMap[post.postNo] = post.text
            post.galleryName?.let { postGalleryNameMap[post.postNo] = it }
            post.date?.let { date ->
                runCatching { LocalDate.parse(date) }.getOrNull()?.let {
                    postDateMap[post.postNo] = it
                }
            }
        }
    }

    override fun getPostUrl(postNo: String): String? = postUrlMap[postNo]

    override fun isPostDccon(postNo: String): Boolean = postDcconMap[postNo] ?: false

    override fun getPostText(postNo: String): String = postTextMap[postNo] ?: ""

    override fun getPostGalleryName(postNo: String): String? = postGalleryNameMap[postNo]

    fun getPostDate(postNo: String): LocalDate? = postDateMap[postNo]

    override fun getUserId(): String = userId

    /**
     * 로그인 없이 [uid]의 갤로그를 읽게 한다(로그인 없이 만드는 리캡). 로그인한 적 없는 새 Cleaner에만 쓴다:
     * 리캡이 따로 들고 있고 삭제·방명록에는 쓰지 않는다.
     */
    internal fun asGuestOf(uid: String): Cleaner = apply {
        userId = uid
        guest = true
    }

    /** 이 Cleaner와 같은 앱 로그로 쓰는, 로그인 없이 [uid]의 갤로그를 읽는 새 Cleaner(쿠키·로그인은 나누지 않는다). */
    internal fun newGuest(uid: String): Cleaner = Cleaner(logSink, debugLogger).asGuestOf(uid)

    override fun getPostAgeDays(postNo: String): Long? {
        val postDate = getPostDate(postNo) ?: return null
        return ChronoUnit.DAYS.between(postDate, LocalDate.now(DC_ZONE_ID))
    }

    /** 갤로그 요청은 어느 기능이든 한 줄로 서서 하나씩 나가고, 막힌 동안 GET은 보내지 않는다([GallogWork.send]: [GallogBlockedException]). POST는 예전 그대로. */
    private suspend fun execute(request: Request, httpClient: OkHttpClient = client): Response =
        if (GallogWork.isGallog(request.url.host)) {
            GallogWork.send(request.method == "GET", ::gallogBlank, Response::close, confirm = { gallogHomeBlank(httpClient) }) { send(request, httpClient) }
        } else send(request, httpClient)

    /** 갤로그 첫 화면이 200 + 빈 본문인지(막힘 확인용, 문 안에서 바로 보냄). 200이 아니면 모름(null). */
    private suspend fun gallogHomeBlank(httpClient: OkHttpClient): Boolean? =
        send(buildRequest("$GALLOG_URL/"), httpClient).use { if (it.code == 200) it.body.string().isBlank() else null }

    /** 200이면 본문이 비었는지(앞 256바이트만 들여다본다, 본문은 그대로 남는다). 200이 아니면 모름(null). */
    private fun gallogBlank(response: Response): Boolean? =
        if (response.code != 200) null else response.peekBody(256).string().isBlank()

    @OptIn(ExperimentalCoroutinesApi::class)
    private suspend fun send(request: Request, httpClient: OkHttpClient): Response = suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                if (continuation.isActive) {
                    continuation.resume(response) { _, responseToClose, _ -> responseToClose.close() }
                } else {
                    response.close()
                }
            }
        })
    }

    private fun buildRequest(
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: RequestBody? = null,
        userAgent: String = USER_AGENT
    ): Request {
        return Request.Builder()
            .url(url)
            .addHeader("User-Agent", userAgent)
            .apply {
                headers.forEach { (key, value) -> addHeader(key, value) }
                body?.let { post(it) }
            }
            .build()
    }

    private fun serializeForm(inputElements: List<Element>): MutableMap<String, String> {
        return inputElements.fold(mutableMapOf()) { form, element ->
            val name = element.attr("name")
            val value = element.attr("value")
            if (name.isNotEmpty()) {
                form[name] = value
            }
            form
        }
    }


    /**
     * 키를 확인만 한다(이 Cleaner의 키는 바꾸지 않는다, 넣는 건 부르는 쪽이 [restore2CaptchaKey]로).
     * 맞으면 true, 틀리면 false, 연결 문제·2Captcha가 아닌 응답이라 결과를 모르면 null. 판단은 [twoCaptchaKeyCheckResult].
     */
    suspend fun check2CaptchaKey(key: String): Boolean? = withContext(Dispatchers.IO) {
        val url = "$TWOCAPTCHA_CHECK_URL?key=$key"
        val request = buildRequest(url)

        try {
            logSink?.addLog("Cleaner", "2Captcha 키 검증 시작")
            execute(request).use { response ->
                val responseText = response.body.string()
                logSink?.addLog("Cleaner", "2Captcha 응답 수신 - HTTP ${response.code}, ${describeTwoCaptchaResponse(responseText)}")
                val result = twoCaptchaKeyCheckResult(response.code, responseText)
                logSink?.addLog("Cleaner", when (result) {
                    true -> "2Captcha 키 검증 성공"
                    false -> "2Captcha 키 검증 실패 - ${describeTwoCaptchaResponse(responseText)}"
                    null -> "2Captcha 키 검증 보류 - 2Captcha 응답이 아님"
                })
                return@withContext result
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logSink?.addLog("Cleaner", "2Captcha 키 검증 예외: ${e.message}")
            return@withContext null
        }
    }

    override fun has2CaptchaKey(): Boolean = twocaptchaKey.isNotBlank()

    /** Restores the key captured with a deletion task without another network validation. */
    override fun restore2CaptchaKey(key: String) {
        twocaptchaKey = key
    }


    override fun resetCaptchaState() {
        debugLogger.d("Cleaner", "Captcha state reset - clearing internal states")
    }

    private fun clearAuthenticationState() {
        userId = ""
        cookieManager.cookieStore.removeAll()
    }

    fun clearSession() {
        GalleryKinds.stop()
        clearAuthenticationState()
        clearPostData()
        resetCaptchaState()
    }

    suspend fun checkLoginSession(): Boolean? = loginMutex.withLock {
        withContext(Dispatchers.IO) {
            if (userId.isBlank()) return@withContext false
            try {
                execute(buildRequest(loginBoxUrl, createLoginBoxHeaders())).use { response ->
                    if (response.isSuccessful) loginBoxShowsLoggedIn(response.body.string()) else null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logSink?.addLog("Cleaner", "로그인 세션 확인 실패: ${e.message}")
                null
            }
        }
    }

    /**
     * 모바일 로그인 페이지(msign)로 로그인하고 PHPSESSID만 돌려준다. 다른 쿠키는 버린다.
     * 로그인 페이지 → 사전 확인(/login/access) → 로그인 POST 순서이고, 실패하면 null.
     */
    private suspend fun mobileLoginSessionId(userId: String, userPw: String): String? {
        val jar = CookieManager().apply { setCookiePolicy(CookiePolicy.ACCEPT_ALL) }
        val mobile = client.newBuilder().cookieJar(JavaNetCookieJar(jar)).build()
        val pageUrl = "$MOBILE_LOGIN_URL?r_url=${URLEncoder.encode(MOBILE_RETURN_URL, Charsets.UTF_8)}"
        val htmlHeaders = mapOf(
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Language" to "ko,en-US;q=0.9,en;q=0.8"
        )

        val page = Jsoup.parse(execute(buildRequest(pageUrl, htmlHeaders + ("Referer" to MOBILE_RETURN_URL),
            userAgent = MOBILE_USER_AGENT), mobile).use { it.body.string() })
        val csrfToken = page.selectFirst("meta[name=csrf-token]")?.attr("content").orEmpty()
        var conKey = page.selectFirst("#conKey")?.attr("value").orEmpty()
        val returnUrl = page.selectFirst("#r_url")?.attr("value")?.ifBlank { null } ?: MOBILE_RETURN_URL
        val formToken = page.selectFirst("input[name=_token]")?.attr("value").orEmpty()
        if (csrfToken.isBlank() || conKey.isBlank()) {
            logSink?.addLog("Cleaner", "모바일 로그인 페이지에서 토큰을 찾지 못함")
            return null
        }

        val access = FormBody.Builder()
            .add("token_verify", "dc_login").add("conKey", conKey).add("code", userId).add("randcode", "undefined")
            .build()
        val accessText = execute(buildRequest(MOBILE_LOGIN_ACCESS_URL, mapOf(
            "Accept" to "*/*",
            "X-Requested-With" to "XMLHttpRequest",
            "Origin" to "https://msign.dcinside.com",
            "Referer" to pageUrl,
            "X-CSRF-TOKEN" to csrfToken
        ), access, MOBILE_USER_AGENT), mobile).use { it.body.string() }
        val preflight = runCatching { Json.parseToJsonElement(accessText).jsonObject }.getOrNull()
        if (preflight?.get("result")?.jsonPrimitive?.booleanOrNull == false) {
            logSink?.addLog("Cleaner", "모바일 로그인 사전 확인 실패: ${preflight.stringValue("message").ifBlank { "이유 없음" }}")
            return null
        }
        preflight?.stringValue("Block_key")?.takeIf(String::isNotBlank)?.let { conKey = it }

        val form = FormBody.Builder()
            .add("code", userId).add("password", userPw).add("loginCash", "on")
            .add("conKey", conKey).add("r_url", returnUrl).add("_token", formToken.ifBlank { csrfToken })
            .build()
        // 성공하면 m.dcinside.com으로 넘어가며(307은 같은 본문으로 다시 보낸다) OkHttp가 따라간다. 넘어가지 않고 200이면 실패다.
        val redirected = execute(buildRequest(MOBILE_LOGIN_URL, htmlHeaders + mapOf(
            "Origin" to "https://msign.dcinside.com",
            "Referer" to pageUrl,
            "X-CSRF-TOKEN" to csrfToken
        ), form, MOBILE_USER_AGENT), mobile).use { it.priorResponse != null }
        if (!redirected) {
            logSink?.addLog("Cleaner", "모바일 로그인 실패: 아이디·비밀번호 확인 필요")
            return null
        }
        return jar.cookieStore.cookies.firstOrNull { it.name == "PHPSESSID" }?.value
            .also { if (it == null) logSink?.addLog("Cleaner", "모바일 로그인 후 PHPSESSID를 받지 못함") }
    }

    suspend fun login(userId: String, userPw: String, mobile: Boolean = false): Boolean =
        loginMutex.withLock {
            withContext(Dispatchers.IO) {
                val trimmedUserId = userId.trim()
                val normalizedUserId = trimmedUserId.lowercase()
                clearSession()
                logSink?.addLog("Cleaner", "로그인 시작: ${maskIdForLog(trimmedUserId)}${if (mobile) " (모바일)" else ""}")

                try {
                    if (mobile) {
                        val sessionId = mobileLoginSessionId(trimmedUserId, userPw) ?: run {
                            clearAuthenticationState()
                            return@withContext false
                        }
                        // PC 요청(갤로그·삭제)이 같은 세션으로 나가도록 dcinside.com 전체에 심는다.
                        cookieManager.cookieStore.add(URI(BASE_URL), HttpCookie("PHPSESSID", sessionId).apply {
                            domain = ".dcinside.com"
                            path = "/"
                            version = 0
                        })
                    } else {
                        val request = buildRequest(loginBoxUrl, createLoginBoxHeaders())
                        val response = execute(request)

                        val html = response.body.string()
                        val doc = Jsoup.parse(html)
                        val inputElements = doc.select("#login_process input[type=hidden]")

                        val loginData = serializeForm(inputElements)
                        loginData["user_id"] = trimmedUserId
                        loginData["pw"] = userPw
                        loginData["ci_t"] = cookieManager.cookieStore.cookies
                            .find { it.name == "ci_c" }
                            ?.value ?: ""

                        val formBody = FormBody.Builder().apply {
                            loginData.forEach { (k, v) -> add(k, v) }
                        }.build()

                        val loginRequest = buildRequest(
                            loginSubmitUrl,
                            createLoginBoxHeaders(),
                            formBody
                        )
                        execute(loginRequest).close() // 응답만 소비
                    }

                    val checkRequest = buildRequest(loginBoxUrl, createLoginBoxHeaders())
                    val checkResponse = execute(checkRequest)
                    val checkHtml = checkResponse.body.string()
                    val loginSuccess = loginBoxShowsLoggedIn(checkHtml)
                    if (loginSuccess) {
                        this@Cleaner.userId = normalizedUserId
                    } else {
                        clearAuthenticationState()
                    }
                    logSink?.addLog("Cleaner", "로그인 결과: ${if (loginSuccess) "성공" else "실패"}")
                    return@withContext loginSuccess
                } catch (e: CancellationException) {
                    clearAuthenticationState()
                    throw e
                } catch (e: Exception) {
                    clearAuthenticationState()
                    logSink?.addLog("Cleaner", "로그인 예외: ${e.message}")
                    return@withContext false
                }
            }
        }

    /** 마지막으로 읽은 (아이디, 내 글 수). 글 수를 못 읽었으면 남기지 않는다. */
    @Volatile private var lastPostCount: Pair<String, Int>? = null

    /** 이 계정의 글 수를 갤로그 첫 화면에서 읽어 알면 그 수, 모르면 null(댓글 자동 정리가 빈 목록을 믿을지 정할 때 쓴다). */
    fun knownPostCount(): Int? = lastPostCount?.takeIf { it.first == userId && userId.isNotEmpty() }?.second

    /** 갤로그 첫 화면에서 닉네임·글·댓글 수를 읽는다. 못 읽으면(막 깨어난 폰의 네트워크·디시 오류 페이지) null. */
    suspend fun fetchUserInfo(): UserInfo? = withContext(Dispatchers.IO) {
        try {
            execute(buildRequest("https://gallog.dcinside.com/$userId", createLoginHeaders())).use { response ->
                if (response.isSuccessful) parseUserInfo(response.body.string(), userId)?.also { info ->
                    info.article_num.filter(Char::isDigit).toIntOrNull()?.let { lastPostCount = info.userId to it }
                } else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** 화면에 보일 내 정보를 새로 읽는다. 못 읽어도 보이던 값을 빈 값으로 덮어쓰지 않는다([pickUserInfo]). */
    suspend fun refreshUserInfo(shown: UserInfo?): UserInfo = pickUserInfo(shown, userId) { fetchUserInfo() }

    override suspend fun deletePost(
        postNo: String,
        postType: String,
        solveCaptcha: Boolean,
        deleteQuestionPosts: Boolean
    ): DeleteResult = deletePost(postNo, postType, solveCaptcha, deleteQuestionPosts, retryOnFailure = true)

    override suspend fun deletePostOnce(postNo: String, postType: String, deleteQuestionPosts: Boolean): DeleteResult =
        deletePost(postNo, postType, solveCaptcha = false, deleteQuestionPosts = deleteQuestionPosts, retryOnFailure = false)

    /** [retryOnFailure]가 false면 실패(네트워크·HTTP 오류·실패 응답) 뒤 10초 재시도 없이 그 결과를 돌려준다. */
    private suspend fun deletePost(
        postNo: String,
        postType: String,
        solveCaptcha: Boolean,
        deleteQuestionPosts: Boolean,
        retryOnFailure: Boolean
    ): DeleteResult = withContext(Dispatchers.IO) {
        logSink?.addLog("Cleaner", "글 삭제 시작 - postNo: $postNo, type: $postType, captcha: $solveCaptcha")
        try {
            val gallogUrl = "$GALLOG_URL/$userId/$postType"

            val formData = mutableMapOf<String, String>()


            val ci_t = cookieManager.cookieStore.cookies
                .find { it.name == "ci_c" }
                ?.value ?: ""

            formData["ci_t"] = ci_t
            formData["no"] = postNo
            formData["service_code"] = "undefined"
            val confirmQuestionPostUpfront = deleteQuestionPosts && postType == "posting"
            if (confirmQuestionPostUpfront) formData["del_limit_ok"] = "1"


            if (solveCaptcha) {
                logSink?.addLog("Cleaner", "캡챠 해결 시도 중 - postNo: $postNo")
                val captchaResponse = solveCaptchaInternal(gallogUrl)
                debugLogger.d("Cleaner", "Captcha response received: ${captchaResponse?.length ?: 0} chars")
                logSink?.addLog("Cleaner", "캡챠 응답 수신: ${captchaResponse?.length ?: 0}자")

                if (!captchaResponse.isNullOrEmpty()) {
                    formData["g-recaptcha-response"] = captchaResponse
                    logSink?.addLog("Cleaner", "캡챠 토큰 추가됨")
                } else {
                    logSink?.addLog("Cleaner", "캡챠 해결 실패 - 응답 없음")
                }
            }

            debugLogger.d("Cleaner", "Delete form data prepared for post $postNo: ${formData.keys}")

            var formBody = FormBody.Builder().apply {
                formData.forEach { (k, v) -> add(k, v) }
            }.build()

            val deleteHeaders = createDeleteHeaders().toMutableMap()
            deleteHeaders["Referer"] = userId

            debugLogger.d("Cleaner", "Delete headers prepared: ${deleteHeaders.keys}")

            var data: JsonObject? = null
            var requestSuccessful = false
            var needsConfirmationFallback = confirmQuestionPostUpfront

            for (attempt in 0 until MAX_ATTEMPT) {
                debugLogger.d("Cleaner", "Delete attempt ${attempt + 1}/$MAX_ATTEMPT for post $postNo")

                try {
                    val deleteRequest = buildRequest(
                        "$GALLOG_URL/$userId/ajax/log_list_ajax/delete",
                        deleteHeaders,
                        formBody
                    )
                    val deleteResponse = execute(deleteRequest)
                    val responseText = deleteResponse.body.string()

                    debugLogger.d("Cleaner", "Delete response status=${deleteResponse.code}, length=${responseText.length}")

                    if (deleteResponse.code == 200 && responseText.isBlank()) {
                        logSink?.addLog("Cleaner", "삭제 응답이 비어 있어 제외 - postNo: $postNo")
                        return@withContext DeleteResult.Excluded("삭제 응답이 비어 있음")
                    }

                    if (isCaptchaError(responseText)) {
                        debugLogger.w("Cleaner", "Captcha required detected - skip retry")
                        return@withContext DeleteResult.Error("captcha required")
                    }

                    // JSON 대신 로그인 페이지가 오면(로그인 풀림) 다시 보내도 같다.
                    if ("sign.dcinside.com/login" in responseText) {
                        logSink?.addLog("Cleaner", "로그인 필요 응답 - postNo: $postNo")
                        return@withContext DeleteResult.Error("로그인 필요")
                    }

                    if (deleteResponse.isSuccessful) {
                        try {
                            data = Json.parseToJsonElement(responseText).jsonObject
                            debugLogger.d("Cleaner", "Delete JSON parsing successful")
                            logSink?.addLog("Cleaner", "삭제 응답 파싱 성공")


                            val result = data["result"]?.jsonPrimitive?.content
                            val msg = data["msg"]?.jsonPrimitive?.content
                            val isAlreadyDeleted = result == "fail" && msg == "글 번호가 올바르지 않습니다."

                            if (needsConfirmationFallback && result != "success" && !isAlreadyDeleted) {
                                needsConfirmationFallback = false
                                formData.remove("del_limit_ok")
                                formBody = FormBody.Builder().apply {
                                    formData.forEach { (key, value) -> add(key, value) }
                                }.build()
                                logSink?.addLog("Cleaner", "선제 삭제 확인이 거부되어 기존 방식으로 재시도 - postNo: $postNo")
                                continue
                            }

                            if (result == "confirm") {
                                if (deleteQuestionPosts && "del_limit_ok" !in formData) {
                                    formData["del_limit_ok"] = "1"
                                    formBody = FormBody.Builder().apply {
                                        formData.forEach { (key, value) -> add(key, value) }
                                    }.build()
                                    logSink?.addLog("Cleaner", "질문글 삭제 확인 후 재시도 - postNo: $postNo")
                                    continue
                                }
                                logSink?.addLog("Cleaner", "삭제 확인이 필요한 항목 제외 - postNo: $postNo, msg: $msg")
                                return@withContext DeleteResult.Excluded(msg.orEmpty(), restricted = postType == "posting", confirm = true)
                            }

                            if (!msg.isNullOrBlank() && isCaptchaError(msg)) {
                                debugLogger.w("Cleaner", "Captcha required in response msg - skip retry")
                                logSink?.addLog("Cleaner", "캡챠 필요 감지 - postNo: $postNo")
                                return@withContext DeleteResult.Error("captcha required")
                            }

                            // 로그인이 풀렸으면 다시 보내도 같은 답이다. 10초씩 5번(약 40초) 기다리지 않고 바로 실패로 알린다.
                            if (result != "success" && msg?.contains("로그인") == true) {
                                logSink?.addLog("Cleaner", "로그인 필요 응답 - postNo: $postNo")
                                return@withContext DeleteResult.Error(data.toString())
                            }

                            if (result == "success" || isAlreadyDeleted) {
                                debugLogger.d("Cleaner", "Delete result: SUCCESS (or already deleted)")
                                logSink?.addLog("Cleaner", "삭제 성공 - postNo: $postNo ${if (isAlreadyDeleted) "(이미 삭제됨)" else ""}")
                                requestSuccessful = true
                                break // 성공했으므로 루프 종료
                            } else {
                                logSink?.addLog("Cleaner", "삭제 실패 응답 - result: $result, msg: $msg")
                            }

                        } catch (e: CancellationException) {
                            throw e
                        } catch (jsonException: Exception) {
                            debugLogger.e("Cleaner", "JSON parsing failed (length=${responseText.length})", jsonException)
                            logSink?.addLog("Cleaner", "JSON 파싱 실패 - postNo: $postNo: ${jsonException.message}")

                        }
                    } else {
                        debugLogger.e("Cleaner", "HTTP request failed with status: ${deleteResponse.code}")
                        logSink?.addLog("Cleaner", "HTTP 요청 실패 - status: ${deleteResponse.code}")

                    }

                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    debugLogger.e("Cleaner", "Network error on attempt ${attempt + 1}", e)
                    logSink?.addLog("Cleaner", "네트워크 오류 (시도 ${attempt + 1}): ${e.message}")
                }


                if (!retryOnFailure) break
                if (attempt < MAX_ATTEMPT - 1) {
                    debugLogger.d("Cleaner", "Retrying in 10 seconds...")
                    logSink?.addLog("Cleaner", "10초 후 재시도...")
                    delay(10_000)
                }
            }

            if (!requestSuccessful) {
                debugLogger.e("Cleaner", "All $MAX_ATTEMPT attempts failed for post $postNo")
            }

            data?.let { jsonData ->
                val result = jsonData["result"]?.jsonPrimitive?.content
                val msg = jsonData["msg"]?.jsonPrimitive?.content
                val isAlreadyDeleted = result == "fail" && msg == "글 번호가 올바르지 않습니다."

                return@withContext if (result == "success" || isAlreadyDeleted) {
                    DeleteResult.Success(emptyMap())
                } else {
                    DeleteResult.Error(jsonData.toString())
                }
            }

            return@withContext DeleteResult.Failed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return@withContext DeleteResult.Failed
        }
    }

    override suspend fun getPageCount(gno: String, postType: String): Int =
        withContext(Dispatchers.IO) {
            val gallogUrl =
                "$GALLOG_URL/$userId/$postType/index?" +
                        (if (gno.isNotEmpty()) "cno=$gno&" else "") + "p=1"

            try {
                val request = buildRequest(gallogUrl)
                val html = execute(request).use { response ->
                    if (!response.isSuccessful) return@withContext -1
                    response.body.string()
                }
                val doc = Jsoup.parse(html)
                when (gallogListPage(doc, html)) {
                    GallogListPage.UNREADABLE -> return@withContext -1
                    GallogListPage.PAST_END -> return@withContext 1
                    GallogListPage.LIST -> Unit
                }
                if (gallogRequestedGalleryUnavailable(doc, html, gno)) return@withContext 1

                var pages = 1
                val pagingElements = doc.select(".bottom_paging_box > a")

                try {
                    if (pagingElements.isNotEmpty()) {
                        val last = pagingElements.last() ?: return@withContext -1
                        if (last.text() == "끝") {
                            val href = last.attr("href")
                            pages = href.split("&p=").lastOrNull()?.toIntOrNull() ?: 1
                        } else {
                            pages = last.text().toIntOrNull() ?: 1
                        }
                    } else {
                        val emElement = doc.selectFirst(".bottom_paging_box > em")
                        if (emElement?.text() == "1") {
                            pages = 1
                        }
                    }
                } catch (_: Exception) {
                    return@withContext -1
                }

                return@withContext pages
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return@withContext -1
            }
        }

    override suspend fun getPostList(
        gno: String,
        postType: String,
        page: Int,
        cachePostData: Boolean
    ): PostListResult = readGallogList(gno, postType, page, cachePostData).result

    /** [getPostList]와 같고, 못 받은 까닭([GallogListRead.failure])과 비공개 표시도 함께 준다(내 디시 리캡의 로그·안내에 쓴다). */
    internal suspend fun readGallogList(
        gno: String,
        postType: String,
        page: Int,
        cachePostData: Boolean
    ): GallogListRead = withContext(Dispatchers.IO) {
        val gallogUrl =
            "$GALLOG_URL/$userId/$postType/index?" +
                    (if (gno.isNotEmpty()) "cno=$gno&" else "") + "p=$page"

        try {
            val request = buildRequest(gallogUrl)
            val html = execute(request).use { response ->
                if (!response.isSuccessful) {
                    return@withContext if (response.code == 403) GallogListRead(PostListResult.Blocked, "403")
                        else GallogListRead(PostListResult.Failed, "HTTP ${response.code}")
                }
                response.body.string()
            }
            val doc = Jsoup.parse(html)
            val privateMark = gallogShowsPrivate(doc)
            // 로그인 없이 보면 비공개 갤로그는 "게시물이 없습니다."로 온다: 빈 목록이 아니라 읽을 수 없는 것으로(다시 받아도 같다).
            if (guest && privateMark) return@withContext GallogListRead(PostListResult.Failed, "비공개", privateGallog = true, loggedOut = true)

            when (gallogListPage(doc, html, guest)) {
                // 로그인 풀림·알 수 없는 페이지를 빈 목록으로 보면 "0개 지움, 완료"가 된다.
                // 손님은 늘 로그인 안 된 화면이라 이상한 페이지를 "로그인 풀림"으로 보지 않는다(다시 받기로).
                GallogListPage.UNREADABLE -> return@withContext if (!guest && gallogLoggedOut(doc)) {
                    GallogListRead(PostListResult.Failed, "로그인 풀림", privateMark, loggedOut = true)
                } else GallogListRead(PostListResult.Failed, if (html.isBlank()) "빈 응답" else "읽을 수 없는 페이지", privateMark)
                // 끝을 넘은 쪽 = 그 갤러리의 끝. 스크립트에 갤러리 번호가 없어도 다른 갤러리 응답이 아니다.
                GallogListPage.PAST_END -> return@withContext GallogListRead(PostListResult.Success(emptyList()))
                GallogListPage.LIST -> Unit
            }

            if (gallogRequestedGalleryUnavailable(doc, html, gno)) {
                return@withContext GallogListRead(PostListResult.Success(emptyList(), totalCount = 0), privateGallog = privateMark)
            }

            val requestedGalleryMatched = gallogResponseMatchesRequestedGallery(html, gno)
            val totalCount = gallogTotalCount(doc)
            val postListElements = doc.select(".cont_listbox > li")
            if (postListElements.isEmpty()) {
                return@withContext GallogListRead(PostListResult.Success(
                    emptyList(),
                    requestedGalleryMatched = requestedGalleryMatched,
                    totalCount = totalCount
                ), privateGallog = privateMark)
            }

            val collectedPosts = postListElements.reversed().mapNotNull { element ->
                val postNoAttr = element.attr("data-no")
                val linkElement = element.selectFirst(".gall_linkbox .link")
                val postUrl = linkElement?.attr("href")

                if (postNoAttr.isNotEmpty()) {
                    val isDccon = linkElement?.selectFirst(".comment_dccon") != null
                    // 같은 디시콘은 src 주소가 글자 그대로 같다(리캡의 "가장 많이 쓴 디시콘"이 이 주소로 센다).
                    val dcconUrl = linkElement?.selectFirst(".written_dccon")
                        ?.let { it.attr("src").ifBlank { it.attr("data-src") }.ifBlank { it.selectFirst("source")?.attr("src").orEmpty() } }
                        ?.takeIf(String::isNotBlank)
                    val text = gallogListItemText(linkElement, postType)
                    val postDate = parseGallogDate(linkElement?.selectFirst(".date")?.text())
                    val galleryName = linkElement?.selectFirst(".gall_name")?.ownText()?.trim()?.takeIf(String::isNotEmpty)
                    if (cachePostData) {
                        postUrl?.takeIf(String::isNotEmpty)?.let { postUrlMap[postNoAttr] = it }
                        postDcconMap[postNoAttr] = isDccon
                        postTextMap[postNoAttr] = text
                        postDate?.let { postDateMap[postNoAttr] = it }
                        galleryName?.let { postGalleryNameMap[postNoAttr] = it }
                    }
                    CollectedPost(
                        postNo = postNoAttr,
                        postUrl = postUrl,
                        isDccon = isDccon,
                        text = text,
                        date = postDate?.toString(),
                        galleryName = galleryName,
                        dcconUrl = dcconUrl,
                        commentCount = if (postType == "posting") gallogCommentNum(linkElement?.selectFirst(".comment_num")?.text()) else null
                    )
                } else {
                    null
                }
            }

            return@withContext GallogListRead(PostListResult.Success(
                posts = collectedPosts.map(CollectedPost::postNo),
                requestedGalleryMatched = requestedGalleryMatched,
                totalCount = totalCount,
                collectedPosts = collectedPosts
            ), privateGallog = privateMark)
        } catch (e: CancellationException) {
            throw e
        } catch (e: GallogBlockedException) {
            return@withContext GallogListRead(PostListResult.Blocked, "갤로그 막힘", gallogBlocked = true)
        } catch (e: Exception) {
            return@withContext GallogListRead(PostListResult.Failed, "통신 오류 ${e.javaClass.simpleName}")
        }
    }

    /**
     * 내 갤로그 달력 한 달([year]년 [month]월). 활동한 날마다 글·댓글 수가 든 HTML 조각이 온다(풀기는 리캡이 한다).
     * 디시 웹 달력처럼 `ci_c` 쿠키 값을 `ci_t`로 보낸다. 쿠키가 없으면 갤로그 첫 화면을 한 번 받아 만들고, 그래도 없으면 못 받은 것으로 본다.
     */
    internal suspend fun gallogCalendar(year: Int, month: Int): GallogCalendarReply = withContext(Dispatchers.IO) {
        try {
            // 다른 갤로그 요청(삭제·방명록)과 같은 방식으로 ci_c 쿠키를 찾는다.
            fun token() = cookieManager.cookieStore.cookies.find { it.name == "ci_c" }?.value
            if (token() == null) {
                val code = execute(buildRequest("$GALLOG_URL/$userId")).use { it.code }
                if (code == 403) return@withContext GallogCalendarReply(null, blocked = true, failure = "갤로그 첫 화면 403")
                if (code !in 200..299) return@withContext GallogCalendarReply(null, failure = "갤로그 첫 화면 HTTP $code")
                // 첫 화면과 달력 사이도 목록 쪽 사이와 같은 간격을 둔다.
                delay(PAGE_REQUEST_DELAY)
            }
            val ciToken = token() ?: return@withContext GallogCalendarReply(null, failure = "ci_c 없음")
            val url = "$GALLOG_URL/$userId/ajax/calendar_ajax/get_history?ci_t=${URLEncoder.encode(ciToken, "UTF-8")}&y=$year&m=$month&o=0"
            execute(buildRequest(url, mapOf("X-Requested-With" to "XMLHttpRequest", "Referer" to "$GALLOG_URL/$userId"))).use { response ->
                when {
                    response.code == 403 -> GallogCalendarReply(null, blocked = true, failure = "403")
                    !response.isSuccessful -> GallogCalendarReply(null, failure = "HTTP ${response.code}")
                    else -> GallogCalendarReply(response.body.string())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GallogBlockedException) {
            GallogCalendarReply(null, failure = "갤로그 막힘", gallogBlocked = true)
        } catch (e: Exception) {
            GallogCalendarReply(null, failure = "통신 오류 ${e.javaClass.simpleName}")
        }
    }

    /** 갤로그 첫 화면(로그인 없이 만드는 리캡: 닉네임·비공개 칸 확인). 받으면 달력에 쓰는 ci_c 쿠키도 생긴다. */
    internal suspend fun gallogHome(): GallogHomeReply = withContext(Dispatchers.IO) {
        try {
            execute(buildRequest("$GALLOG_URL/$userId")).use { response ->
                when {
                    response.code == 404 -> GallogHomeReply(null, notFound = true, failure = "404")
                    response.code == 403 -> GallogHomeReply(null, blocked = true, failure = "403")
                    !response.isSuccessful -> GallogHomeReply(null, failure = "HTTP ${response.code}")
                    else -> GallogHomeReply(response.body.string())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: GallogBlockedException) {
            GallogHomeReply(null, failure = "갤로그 막힘", gallogBlocked = true)
        } catch (e: Exception) {
            GallogHomeReply(null, failure = "통신 오류 ${e.javaClass.simpleName}")
        }
    }

    /** 앱 로그에 한 줄(개인 정보 없이 쓸 것). 리캡처럼 Cleaner 밖에서 도는 일이 쓴다. */
    internal suspend fun appLog(tag: String, message: String) {
        logSink?.addLog(tag, message)
    }

    override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost>? =
        withContext(Dispatchers.IO) {
            try {
                val request = buildRequest("$GALLOG_URL/$userId/posting/index?p=$page")
                execute(request).use { response ->
                    if (!response.isSuccessful) return@withContext null
                    val html = response.body.string()
                    val doc = Jsoup.parse(html)
                    // 빈 목록으로 답하면 감시가 기준 0으로 예전 글까지 지켜본다. 끝을 넘은 쪽·로그인 풀림은 "모름".
                    if (gallogListPage(doc, html) != GallogListPage.LIST) return@withContext null
                    doc.select(".cont_listbox > li").mapNotNull { item ->
                        val gallogNo = item.attr("data-no").toLongOrNull() ?: return@mapNotNull null
                        val href = item.selectFirst(".gall_linkbox .link")?.attr("href")
                            ?.replace("&amp;", "&")
                            ?.let { if (it.startsWith("http")) it else "$GALL_BASE_URL${if (it.startsWith('/')) it else "/$it"}" }
                            ?: return@mapNotNull null
                        val url = href.toHttpUrlOrNull() ?: return@mapNotNull null
                        val galleryId = url.queryParameter("id") ?: return@mapNotNull null
                        val postNo = url.queryParameter("no") ?: return@mapNotNull null
                        MonitoredWrittenPost(
                            gallogNo = gallogNo,
                            galleryId = galleryId,
                            postNo = postNo,
                            galleryType = when {
                                "/mini/board/" in href -> "MI"
                                "/mgallery/board/" in href -> "M"
                                else -> "G"
                            },
                            postUrl = href
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                debugLogger.w("Cleaner", "댓글 자동 정리 글 목록 조회 실패", e)
                null
            }
        }

    override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost): List<MonitoredPostComment>? =
        withContext(Dispatchers.IO) {
            try {
                val headers = mapOf(
                    "Accept" to "application/json, text/javascript, */*; q=0.01",
                    "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
                    "Origin" to GALL_BASE_URL,
                    "Referer" to post.postUrl,
                    "X-Requested-With" to "XMLHttpRequest"
                )
                val result = linkedMapOf<String, MonitoredPostComment>()
                var page = 1
                var pageCount = 1
                while (page <= pageCount) {
                    currentCoroutineContext().ensureActive()
                    // 간격은 앱 전체가 같이 지키는 속도로(갤창랭킹과 겹쳐도 합쳐서 센다).
                    CommentListPace.shared.await()
                    val body = FormBody.Builder()
                        .add("id", post.galleryId)
                        .add("no", post.postNo)
                        .add("cmt_id", post.galleryId)
                        .add("cmt_no", post.postNo)
                        .add("focus_cno", "")
                        .add("focus_pno", "")
                        .add("e_s_n_o", "zzz")
                        .add("comment_page", page.toString())
                        .add("sort", "D")
                        .add("prevCnt", "")
                        .add("board_type", "")
                        .add("_GALLTYPE_", post.galleryType)
                        .add("secret_article_key", "")
                        .add("clean", "")
                        .add("nptest", "")
                        .build()
                    execute(buildRequest("$GALL_BASE_URL/board/comment/", headers, body)).use { response ->
                        if (!response.isSuccessful) return@withContext null
                        val text = response.body.string()
                        // 200·빈 본문 = 디시가 막음: 앱 전체가 잠시 쉰다(이번 확인은 실패로).
                        if (text.isBlank()) CommentListPace.shared.blocked()
                        val parsed = parseMonitoredCommentPage(text)
                            ?: return@withContext null
                        CommentListPace.shared.cleared()
                        if (page == 1) {
                            pageCount = maxOf(1, (parsed.totalCount + 99) / 100)
                        }
                        parsed.comments.forEach { result[it.id] = it }
                    }
                    page++
                }
                result.values.toList()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                debugLogger.w("Cleaner", "댓글 자동 정리 댓글 조회 실패: ${post.key}", e)
                null
            }
        }

    /** 디시콘 [path]가 든 팩(번호·이름·팩 안 모든 콘 주소). 디시 웹의 "디시콘 보기"가 쓰는 요청이다. 못 받으면 null. */
    suspend fun dcconPackage(path: String): DcconPackage? = withContext(Dispatchers.IO) {
        try {
            val ciToken = cookieManager.cookieStore.cookies.find { it.name == "ci_c" }?.value.orEmpty()
            val body = FormBody.Builder().add("ci_t", ciToken).add("package_idx", "").add("code", path).build()
            val headers = mapOf("Accept" to "*/*", "X-Requested-With" to "XMLHttpRequest", "Origin" to GALL_BASE_URL, "Referer" to "$GALL_BASE_URL/")
            execute(buildRequest("$GALL_BASE_URL/dccon/package_detail", headers, body)).use { response ->
                if (!response.isSuccessful) return@withContext null
                parseDcconPackage(response.body.string())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            debugLogger.w("Cleaner", "디시콘 팩 정보 조회 실패", e)
            null
        }
    }

    /** 디시콘 그림(gif·png, 움직이는 콘은 첫 장면용). 디시 주소를 Referer로 붙여야 받아진다. 너무 크거나 못 받으면 null. */
    suspend fun dcconImage(path: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            execute(buildRequest("https://dcimg5.dcinside.com/dccon.php?no=$path", mapOf("Referer" to "$GALL_BASE_URL/"))).use { response ->
                val length = response.body.contentLength()
                if (!response.isSuccessful || length > DCCON_IMAGE_MAX_BYTES) null else response.body.bytes().takeIf { it.size <= DCCON_IMAGE_MAX_BYTES }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    override suspend fun deleteMonitoredPostComment(
        post: MonitoredWrittenPost,
        commentId: String
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val ciToken = cookieManager.cookieStore.cookies.find { it.name == "ci_c" }?.value.orEmpty()
            if (ciToken.isBlank()) return@withContext false
            val body = FormBody.Builder()
                .add("ci_t", ciToken)
                .add("id", post.galleryId)
                .add("re_no", commentId)
                .add("mode", "del")
                .add("g-recaptcha-response", "")
                .add("_GALLTYPE_", post.galleryType)
                .add("no", post.postNo)
                .add("c_k_v", "dzc")
                .build()
            val headers = mapOf(
                "Accept" to "*/*",
                "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8",
                "Origin" to GALL_BASE_URL,
                "Referer" to post.postUrl,
                "X-Requested-With" to "XMLHttpRequest"
            )
            execute(buildRequest("$GALL_BASE_URL/board/comment/comment_delete_submit", headers, body)).use { response ->
                if (!response.isSuccessful) return@withContext false
                val text = response.body.string().trim()
                runCatching {
                    val result = Json.parseToJsonElement(text).jsonObject["result"]?.jsonPrimitive
                    result?.booleanOrNull == true || result?.content == "1" || result?.content == "success"
                }.getOrDefault(text == "1" || text.equals("true", true) || text.equals("success", true))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            debugLogger.w("Cleaner", "댓글 자동 삭제 실패: ${post.key}/$commentId", e)
            false
        }
    }

    private fun parseGallogDate(dateText: String?): LocalDate? {
        val text = dateText?.trim().orEmpty()
        if (text.isEmpty()) return null
        val today = LocalDate.now(DC_ZONE_ID)

        return when {
            Regex("""\d{4}\.\d{2}\.\d{2}""").matches(text) -> {
                runCatching {
                    LocalDate.parse(text, DateTimeFormatter.ofPattern("yyyy.MM.dd"))
                }.getOrNull()
            }

            Regex("""\d{2}\.\d{2}\.\d{2}""").matches(text) -> {
                runCatching {
                    LocalDate.parse(text, DateTimeFormatter.ofPattern("yy.MM.dd"))
                }.getOrNull()
            }

            Regex("""\d{2}\.\d{2}""").matches(text) -> {
                val month = text.substringBefore(".").toIntOrNull()
                val day = text.substringAfter(".").toIntOrNull()
                if (month == null || day == null) {
                    null
                } else {
                    runCatching {
                        val date = LocalDate.of(today.year, month, day)
                        if (date.isAfter(today)) date.minusYears(1) else date
                    }.getOrNull()
                }
            }

            Regex("""\d{2}:\d{2}""").matches(text) -> today
            else -> try {
                LocalDate.parse(text)
            } catch (_: DateTimeParseException) {
                null
            }
        }
    }

    /**
     * 글의 상세 정보 (추천 수, 댓글 수, 조회 수) 가져오기
     */
    override suspend fun getPostDetails(postUrl: String): PostDetails? = withContext(Dispatchers.IO) {
        try {
            val request = buildRequest(postUrl)
            execute(request).use { response ->
                if (response.code == 404) {
                    debugLogger.d("Cleaner", "Post details returned 404, treating counts as zero - URL: $postUrl")
                    return@withContext PostDetails(recommendCount = 0, commentCount = 0, viewCount = 0)
                }

                if (!response.isSuccessful) {
                    debugLogger.w("Cleaner", "Post details request failed - URL: $postUrl, code: ${response.code}")
                    return@withContext null
                }

                val html = response.body.string()
                if (html.isBlank()) return@withContext null
                val doc = Jsoup.parse(html)
                val recommendElement = doc.selectFirst(".fr .gall_reply_num")
                val commentWrap = doc.selectFirst(".comment_wrap[data-comment-cnt]")
                val legacyCommentElement = doc.selectFirst(".fr .gall_comment a")
                val viewElement = doc.selectFirst(".fr .gall_count")

                // 성인 인증·차단 안내처럼 상세 칸이 없는 200은 그 글만의 일이다. 수를 모르는 것(남김)으로 두고 연결 실패로 세지 않는다.
                if (recommendElement == null && commentWrap == null && legacyCommentElement == null && viewElement == null) {
                    debugLogger.w("Cleaner", "Post details DOM not found - URL: $postUrl")
                    return@withContext PostDetails(recommendCount = null, commentCount = null, viewCount = null)
                }

                val recommendCount = recommendElement?.text()
                    ?.replace("[^0-9]".toRegex(), "")
                    ?.toIntOrNull() ?: if (recommendElement != null) 0 else null
                val commentCount = commentWrap?.attr("data-comment-cnt")
                    ?.replace("[^0-9]".toRegex(), "")
                    ?.toIntOrNull()
                    ?: legacyCommentElement?.text()
                        ?.replace("[^0-9]".toRegex(), "")
                        ?.toIntOrNull()
                    ?: if (commentWrap != null || legacyCommentElement != null) 0 else null
                val viewCount = viewElement?.text()
                    ?.replace("[^0-9]".toRegex(), "")
                    ?.toIntOrNull() ?: if (viewElement != null) 0 else null

                debugLogger.d("Cleaner", "Post details - URL: $postUrl, 추천: $recommendCount, 댓글: $commentCount, 조회: $viewCount")
                return@withContext PostDetails(recommendCount, commentCount, viewCount)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            debugLogger.e("Cleaner", "Failed to get post details", e)
            return@withContext null
        }
    }

    /**
     * 글의 작성자 UID 가져오기 (내 글 필터용)
     */
    override suspend fun getPostWriterUid(postUrl: String): String? = withContext(Dispatchers.IO) {
        try {
            val request = buildRequest(postUrl)
            val html = execute(request).use { response ->
                if (response.code == 404) {
                    debugLogger.d("Cleaner", "Post returned 404, treating as my post (URL: $postUrl)")
                    return@withContext userId
                }
                // 5xx 등은 글을 못 읽은 것(null)이다. 읽었는데 글쓴이 코드가 없는 글(빈 글자)과 다르다.
                if (!response.isSuccessful) return@withContext null
                response.body.string()
            }
            if (html.isBlank()) return@withContext null
            val doc = Jsoup.parse(html)
            val writerUid = doc.selectFirst(".gall_writer[data-uid]")?.attr("data-uid") ?: ""
            debugLogger.d("Cleaner", "Post writer UID: $writerUid (URL: $postUrl)")
            return@withContext writerUid
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            debugLogger.e("Cleaner", "Failed to get post writer uid", e)
            return@withContext null
        }
    }

    suspend fun getGallList(postType: String): GallListResult =
        withContext(Dispatchers.IO) {
            try {
                val request =
                    buildRequest("$GALLOG_URL/$userId/$postType")
                // 500 등 실패·알 수 없는 페이지는 "갤러리 없음"이 아니다(Blocked = 보이던 목록을 그대로 둔다).
                val html = execute(request).use { response ->
                    debugLogger.d("Cleaner", "getGallList response code: ${response.code}")
                    if (!response.isSuccessful) return@withContext GallListResult.Blocked
                    response.body.string()
                }
                val doc = Jsoup.parse(html)

                if (gallogLoggedOut(doc)) {
                    debugLogger.d("Cleaner", "getGallList detected an expired login session")
                    clearAuthenticationState()
                    return@withContext GallListResult.SessionExpired
                }
                if (gallogListPage(doc, html) != GallogListPage.LIST) return@withContext GallListResult.Blocked

                val gallListElements =
                    doc.select("div.option_sort.gallog > div > ul > li")
                if (gallListElements.size <= 1) {
                    return@withContext GallListResult.Success(emptyMap())
                }

                val gallList = mutableMapOf<String, String>()
                gallListElements.drop(1).forEach { element ->
                    val gno = element.attr("data-value")
                    val gname = element.text()
                    if (gno.isNotEmpty()) {
                        gallList[gno] = gname
                    }
                }

                GalleryKinds.onGalleryList(userId, postType, gallList.keys) { uid, type, gno -> lookupGalleryKind(uid, type, gno) }
                return@withContext GallListResult.Success(gallList)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                debugLogger.e("Cleaner", "getGallList Exception", e)
                return@withContext GallListResult.Blocked
            }
        }

    /** 계정 [uid]의 갤로그 [postType] 목록에서 갤로그 갤러리 번호 [gno]의 첫 페이지를 읽어 그 갤러리 종류를 알아낸다. */
    private suspend fun lookupGalleryKind(uid: String, postType: String, gno: String): GalleryKindLookup =
        withContext(Dispatchers.IO) {
            try {
                execute(buildRequest("$GALLOG_URL/$uid/$postType/index?cno=$gno")).use { response ->
                    if (response.isSuccessful) parseGalleryKind(response.body.string(), gno) else GalleryKindLookup.Failed
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                debugLogger.w("Cleaner", "갤러리 종류 확인 실패", e)
                GalleryKindLookup.Failed
            }
        }

    suspend fun solveCaptchaInternal(pageUrl: String): String? =
        withContext(Dispatchers.IO) {
            logSink?.addLog("Cleaner", "2Captcha 해결 시작 - ${pageUrl.substringAfterLast('/')}")  // 주소엔 아이디가 들어 있다
            try {
                val solver = TwoCaptcha(twocaptchaKey)
                solver.setRecaptchaTimeout(180)
                solver.setPollingInterval(10) // 폴링 간격 10초로 증가

                val captcha = ReCaptcha()
                captcha.setSiteKey(DCINSIDE_SITE_KEY)
                captcha.setUrl(pageUrl)
                captcha.setInvisible(true);
                captcha.setAction("verify");

                logSink?.addLog("Cleaner", "2Captcha 요청 전송 중...")
                runInterruptible { solver.solve(captcha) }

                debugLogger.d("Cleaner", "2Captcha solved token length=${captcha.code?.length ?: 0}")
                logSink?.addLog("Cleaner", "2Captcha 해결 완료 - 토큰 길이: ${captcha.code?.length ?: 0}")

                return@withContext captcha.code // 2captcha가 준 토큰
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logSink?.addLog("Cleaner", "2Captcha 해결 실패: ${e.message}")
                debugLogger.e("Cleaner", "2Captcha solve failed", e)
                return@withContext null
            }
        }

    /** 방명록 쓰기 주소. 테스트가 가짜 디시로 바꾼다. */
    internal var guestbookBaseUrl: String = GALLOG_URL

    /**
     * 방명록 작성. HTTP 200이어도 디시가 본문으로 실패를 알려서 본문으로 판정한다([judgeGuestbookWriteResponse]).
     */
    suspend fun writeGuestbook(targetUserId: String, content: String): GuestbookSendResult =
        withContext(Dispatchers.IO) {
            try {
                val phpSessId = cookieManager.cookieStore.cookies
                    .find { it.name == "PHPSESSID" }
                    ?.value ?: ""
                val ciT = cookieManager.cookieStore.cookies
                    .find { it.name == "ci_c" }
                    ?.value.orEmpty()

                val url = "$guestbookBaseUrl/$targetUserId/ajax/guestbook_ajax/write"

                val formBodyBuilder = FormBody.Builder()
                if (ciT.isNotBlank()) {
                    formBodyBuilder.add("ci_t", ciT)
                }
                val formBody = formBodyBuilder
                    .add("memo", content)
                    .add("is_secret", "0")
                    .build()

                val headers = mutableMapOf(
                    "Accept" to "application/json, text/javascript, */*; q=0.01",
                    "Origin" to guestbookBaseUrl,
                    "Referer" to "$guestbookBaseUrl/$targetUserId/guestbook",
                    "X-Requested-With" to "XMLHttpRequest"
                )
                if (phpSessId.isNotEmpty()) {
                    headers["Cookie"] = "PHPSESSID=$phpSessId;"
                }

                val request = buildRequest(url, headers, formBody)
                execute(request).use { response ->
                    val responseText = response.body.string()
                    val result = judgeGuestbookWriteResponse(response.code, responseText)
                    debugLogger.d("Cleaner", "writeGuestbook[$targetUserId] status=${response.code}, length=${responseText.length}, result=$result")
                    result
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                debugLogger.e("Cleaner", "writeGuestbook[$targetUserId] error: ${e.message}")
                GuestbookSendResult.Unknown()
            }
        }

    override suspend fun recordCleanerRunGuestbookLog(
        deletedPosts: Int,
        deletedComments: Int,
        onProgress: (String) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        val targetUserId = userId
        if (targetUserId.isBlank()) return@withContext false
        if (deletedPosts <= 0 && deletedComments <= 0) return@withContext true

        onProgress("🔎 기존 방명록 가동 기록 확인 중")
        val existingEntries = loadCleanerRunLogEntries(targetUserId) ?: run {
            onProgress("⚠️ 기존 방명록 가동 기록 조회 실패")
            return@withContext false
        }
        onProgress("📌 기존 가동 기록 ${existingEntries.size}개 파악")
        val existingLog = existingEntries.firstOrNull()
            ?.let { parseCleanerRunLog(it.memo) }
            .orEmpty()
        val rows = existingLog.toMutableMap()
        val currentMonth = YearMonth.now(DC_ZONE_ID)
        val current = rows[currentMonth] ?: CleanerRunLogCount()
        rows[currentMonth] = current.copy(
            postCount = current.postCount + deletedPosts,
            commentCount = current.commentCount + deletedComments
        )

        val newLogText = formatCleanerRunLog(rows.toSortedMap())
        onProgress("📤 방명록 가동 기록 작성 요청 전송 중")
        if (writeGuestbook(targetUserId, newLogText) != GuestbookSendResult.Sent) {
            onProgress("⚠️ 방명록 가동 기록 작성 요청 실패")
            return@withContext false
        }
        onProgress("✅ 방명록 가동 기록 작성 요청 전송 완료")

        onProgress("🔎 방명록 등록 확인 중")
        val newLogSignature = normalizeCleanerRunLogText(newLogText)
        val existingHeadnums = existingEntries.map { it.headnum }.toSet()
        var logEntries: List<CleanerRunLogEntry> = emptyList()
        var newEntry: CleanerRunLogEntry? = null
        for (attempt in 0 until 5) {
            if (attempt > 0) delay(1_500L)
            logEntries = loadCleanerRunLogEntries(targetUserId) ?: continue
            newEntry = logEntries.firstOrNull { it.headnum !in existingHeadnums }
                ?: logEntries.firstOrNull {
                    normalizeCleanerRunLogText(it.memo) == newLogSignature
                }
            if (newEntry != null) break
        }
        val confirmedNewEntry = newEntry ?: run {
            debugLogger.w("Cleaner", "Cleaner run guestbook log was written, but confirmation lookup missed it")
            onProgress("⚠️ 방명록 등록 확인을 못 했지만 작성 요청은 완료됨")
            return@withContext true
        }
        onProgress("✅ 방명록 등록 확인 완료")

        val oldEntries = logEntries
            .filter { it.headnum in existingHeadnums && it.headnum != confirmedNewEntry.headnum }
        if (oldEntries.isEmpty()) {
            onProgress("ℹ️ 삭제할 이전 가동 기록 없음")
            return@withContext true
        }

        onProgress("🧹 이전 가동 기록 ${oldEntries.size}개 삭제 중")
        val deletedCount = oldEntries.count { deleteGuestbook(targetUserId, it.headnum) }
        if (deletedCount == oldEntries.size) {
            onProgress("✅ 이전 가동 기록 ${deletedCount}개 삭제 완료")
        } else {
            onProgress("⚠️ 이전 가동 기록 삭제 일부 실패 ($deletedCount/${oldEntries.size})")
        }
        true
    }

    private suspend fun loadCleanerRunLogEntries(targetUserId: String): List<CleanerRunLogEntry>? {
        val entries = mutableListOf<CleanerRunLogEntry>()
        for (page in 1..5) {
            val pageUrl = if (page == 1) {
                "$GALLOG_URL/$targetUserId/guestbook"
            } else {
                "$GALLOG_URL/$targetUserId/guestbook?p=$page"
            }
            val request = buildRequest(
                pageUrl,
                headers = mapOf("Referer" to "$GALLOG_URL/$targetUserId")
            )
            val html = runCatching {
                execute(request).use { response ->
                    if (!response.isSuccessful) return@use null
                    response.body.string()
                }
            }.getOrNull()
            if (html == null) {
                if (page == 1) return null else break
            }
            if (html.isBlank()) {
                if (page == 1) return null else break
            }
            // 끝을 넘은 쪽은 `location.replace("?p=1")`만 온다.
            if (page > 1 && GALLOG_PAST_END_SCRIPT.containsMatchIn(html)) break

            val doc = Jsoup.parse(html)
            // 다음 쪽 링크가 없으면 마지막 쪽이다(한 쪽뿐이면 쪽 칸이 <em>1</em>뿐). 없는 쪽을 5쪽까지 읽지 않는다.
            val hasNextPage = doc.select(".bottom_paging_box a").any { it.text().trim() == "${page + 1}" || it.hasClass("page_next") }
            doc.select("#gb_comments li").mapNotNullTo(entries) { item ->
                val writerHref = item.selectFirst(".user_data_list a[href]")?.attr("href").orEmpty()
                val writerId = writerHref.trim('/').substringBefore('/').substringBefore('?')
                val memo = item.selectFirst(".txt.memo") ?: item.selectFirst(".memo")
                val memoText = memo?.let(::memoTextWithLineBreaks).orEmpty()
                val headnum = item.attr("data-headnum")
                val isMyLog = writerId == targetUserId &&
                        (memoText.contains("[디시클리너 모바일 & PC 가동 내역]") ||
                                memoText.contains("[디시클리너 모바일 가동 내역]") ||
                                memoText.contains("[디시클리너 가동내역]") ||
                                memoText.contains("디시클리너 가동로그"))
                if (isMyLog && headnum.isNotBlank()) {
                    CleanerRunLogEntry(headnum = headnum, memo = memoText)
                } else {
                    null
                }
            }
            if (!hasNextPage) break
        }
        return entries
    }

    private suspend fun deleteGuestbook(targetUserId: String, headnum: String): Boolean =
        withContext(Dispatchers.IO) {
            val phpSessId = cookieManager.cookieStore.cookies
                .find { it.name == "PHPSESSID" }
                ?.value.orEmpty()
            val ciT = cookieManager.cookieStore.cookies
                .find { it.name == "ci_c" }
                ?.value.orEmpty()
            if (ciT.isBlank() || headnum.isBlank()) return@withContext false

            val formBody = FormBody.Builder()
                .add("ci_t", ciT)
                .add("headnum", headnum)
                .build()
            val headers = mutableMapOf(
                "Accept" to "*/*",
                "Origin" to GALLOG_URL,
                "Referer" to "$GALLOG_URL/$targetUserId/guestbook",
                "X-Requested-With" to "XMLHttpRequest"
            )
            if (phpSessId.isNotBlank()) {
                headers["Cookie"] = "PHPSESSID=$phpSessId;"
            }
            val request = buildRequest(
                url = "$GALLOG_URL/$targetUserId/ajax/guestbook_ajax/delete",
                headers = headers,
                body = formBody
            )
            runCatching {
                execute(request).use { response ->
                    val responseText = response.body.string()
                    debugLogger.d("Cleaner", "deleteGuestbook[$targetUserId:$headnum] status=${response.code}, length=${responseText.length}")
                    response.isSuccessful
                }
            }.getOrDefault(false)
    }

    private fun memoTextWithLineBreaks(element: Element): String {
        val html = element.html()
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
        return html.lines()
            .joinToString("\n") { Jsoup.parseBodyFragment(it).text() }
            .trim()
    }

    private fun normalizeCleanerRunLogText(text: String): String =
        text.replace("\r\n", "\n")
            .replace('\r', '\n')
            .lines()
            .joinToString("\n") { it.trim() }
            .trim()

    private fun parseCleanerRunLog(text: String): Map<YearMonth, CleanerRunLogCount> {
        val lineRegex = Regex("""(20\d{2})\.(\d{2})\s*[-–]\s*글\s*([\d,]+)개,\s*댓글\s*([\d,]+)개""")
        return lineRegex.findAll(text).mapNotNull { match ->
            val (year, month, postCount, commentCount) = match.destructured
            val yearMonth = runCatching {
                YearMonth.of(year.toInt(), month.toInt())
            }.getOrNull() ?: return@mapNotNull null
            yearMonth to CleanerRunLogCount(
                postCount = postCount.replace(",", "").toIntOrNull() ?: 0,
                commentCount = commentCount.replace(",", "").toIntOrNull() ?: 0
            )
        }.toMap()
    }

    private fun formatCleanerRunLog(rows: Map<YearMonth, CleanerRunLogCount>): String {
        val totalPosts = rows.values.sumOf { it.postCount }
        val totalComments = rows.values.sumOf { it.commentCount }
        return buildString {
            appendLine("[디시클리너 모바일 & PC 가동 내역]")
            rows.forEach { (month, count) ->
                appendLine(
                    "%04d.%02d - 글 %s개, 댓글 %s개".format(
                        Locale.KOREA,
                        month.year,
                        month.monthValue,
                        formatCount(count.postCount),
                        formatCount(count.commentCount)
                    )
                )
            }
            appendLine()
            append(
                "총합 – 글 %s개, 댓글 %s개".format(
                    Locale.KOREA,
                    formatCount(totalPosts),
                    formatCount(totalComments)
                )
            )
        }
    }

    private fun formatCount(count: Int): String = "%,d".format(Locale.KOREA, count)
}

/** 갤로그 첫 화면 HTML에서 닉네임·글·댓글 수. 닉네임 자리가 없으면(오류·점검 페이지) null. */
internal fun parseUserInfo(html: String, userId: String): UserInfo? {
    val doc = Jsoup.parse(html)
    val nickname = doc.selectFirst("#top_bg > div.galler_info > strong")?.text()?.takeIf(String::isNotBlank) ?: return null
    fun count(section: Int) = doc.selectFirst(
        "#container > article > div > div.wrap_right > section > section:nth-child($section) > div > header > div > h2 > span"
    )?.text().orEmpty().let { if (it.length > 2 && it.startsWith("(") && it.endsWith(")")) it.substring(1, it.length - 1) else it }
    return UserInfo(nickname = nickname, article_num = count(2), comment_num = count(3), userId = userId)
}

/**
 * 새로 읽은 내 정보, 못 읽었으면 보이던 값(같은 계정일 때). 보이던 값도 없으면(로그인 직후) 잠깐 뒤 한 번 더 읽고, 그래도 안 되면
 * 빈 값. 예전에는 못 읽으면 빈 값으로 덮어써 앱에 돌아올 때 닉네임·글·댓글 수가 가끔 사라졌다(사용자 2026-11-14).
 * 갤로그가 막혀([blocked]) 못 읽었으면 다시 읽지 않고 글·댓글 수를 빈 글자(알 수 없음)로 둔다: 0으로 두면 초고속 금액·충전 개수가 0개로 계산된다.
 */
internal suspend fun pickUserInfo(
    shown: UserInfo?, userId: String, retryDelayMillis: Long = 3_000L, blocked: () -> Boolean = { GallogWork.isBlocked },
    fetch: suspend () -> UserInfo?
): UserInfo =
    // 닉네임이 빈 값(이어받은 직후·못 읽었을 때의 임시값)은 보이던 값으로 치지 않고 한 번 더 읽는다.
    fetch() ?: shown?.takeIf { it.userId == userId && it.nickname.isNotBlank() }
        ?: (if (blocked()) UserInfo(nickname = "", article_num = "", comment_num = "", userId = userId) else null)
        ?: run { delay(retryDelayMillis); fetch() }
        ?: UserInfo(nickname = "", article_num = "0", comment_num = "0", userId = userId)

internal fun gallogResponseMatchesRequestedGallery(html: String, requestedGalleryNo: String): Boolean {
    if (requestedGalleryNo.isEmpty()) return true
    return selectedGallogGalleryNo(html) == requestedGalleryNo
}

private fun selectedGallogGalleryNo(html: String): String? = Regex(
        """select_ul\([^;]*['"]filter['"]\s*,\s*['"]([^'"]*)['"]\s*\)"""
    ).find(html)?.groupValues?.getOrNull(1)

internal fun gallogRequestedGalleryUnavailable(
    doc: org.jsoup.nodes.Document,
    html: String,
    requestedGalleryNo: String
): Boolean {
    if (requestedGalleryNo.isEmpty() || selectedGallogGalleryNo(html) != "") return false
    val options = doc.select("div.option_sort.gallog > div > ul > li[data-value]")
    return options.any { it.attr("data-value").isEmpty() } &&
            options.none { it.attr("data-value") == requestedGalleryNo }
}

internal fun gallogPostGalleryId(postUrl: String): String? {
    val encodedId = Regex("(?:[?&]|&amp;)id=([^&#]+)")
        .find(postUrl)
        ?.groupValues
        ?.getOrNull(1)
    if (encodedId.isNullOrBlank()) return null
    return runCatching {
        URLDecoder.decode(encodedId, Charsets.UTF_8.name())
    }.getOrNull()?.takeIf(String::isNotBlank)
}

private data class CleanerRunLogCount(
    val postCount: Int = 0,
    val commentCount: Int = 0
)

private data class CleanerRunLogEntry(
    val headnum: String,
    val memo: String
)

/**
 * 2Captcha 키 확인 응답 판단. 2Captcha는 200에 `OK|…` 또는 `ERROR_…` 같은 대문자 코드 한 줄로 답한다.
 * 키 오류 코드(ERROR_KEY_DOES_NOT_EXIST·ERROR_WRONG_USER_KEY)면 false, 그 밖의 2Captcha 답이면 키는 맞다(true).
 * 2xx가 아니거나(5xx 등) 그 모양이 아니면(와이파이 로그인 페이지 HTML·JSON 등) 2Captcha가 답한 게 아니라 null.
 */
internal fun twoCaptchaKeyCheckResult(httpCode: Int, body: String): Boolean? {
    if (httpCode !in 200..299) return null
    val text = body.trim()
    return when {
        text == "ERROR_KEY_DOES_NOT_EXIST" || text == "ERROR_WRONG_USER_KEY" -> false
        text.startsWith("OK|") || TWOCAPTCHA_CODE.matches(text) -> true
        else -> null
    }
}

private val TWOCAPTCHA_CODE = Regex("[A-Z][A-Z0-9_]*")

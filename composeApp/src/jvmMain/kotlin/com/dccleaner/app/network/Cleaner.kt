package com.dccleaner.app.network

import com.dccleaner.app.runtime.GuestbookExecutionRunner
import com.dccleaner.app.runtime.reloggingIn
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
import com.dccleaner.app.dm.DmAccount
import com.dccleaner.app.dm.DmDcconPack
import com.dccleaner.app.dm.DmPage
import com.dccleaner.app.dm.parseDmPage
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpCookie
import java.net.URI
import java.net.URLEncoder
import okhttp3.JavaNetCookieJar
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import java.util.Locale
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.dccleaner.app.runtime.CONFIRM_RESEND_DELAY_MILLIS
import com.dccleaner.app.runtime.GallogBlockedException
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.runtime.REGEX_SYNTAX
import com.dccleaner.app.runtime.compileDeletionRegex
import com.dccleaner.app.runtime.containsMatchWithin
import com.dccleaner.app.runtime.deletionRegexProblem
import com.dccleaner.re2j.Pattern as Re2Pattern

/** 디시에 연결하지 못해 로그인이 실패했을 때(오프라인 등). 비밀번호를 확인하라고 하지 않는다. */
const val LOGIN_UNREACHABLE_MESSAGE = "디시인사이드에 연결하지 못했어요.\n인터넷 연결을 확인한 뒤 다시 시도해 주세요."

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


internal fun gallogTotalCount(doc: org.jsoup.nodes.Document): Int? =
    doc.selectFirst("div.option_sort.gallog > span.num")
        ?.text()
        ?.filter(Char::isDigit)
        ?.takeIf(String::isNotEmpty)
        ?.toIntOrNull()

/** 전체 목록 위 "전체(1,234)" 탭의 개수. [gallogTotalCount] 자리는 갤러리 하나를 골랐을 때만 나온다. */
internal fun gallogAllTabCount(doc: org.jsoup.nodes.Document): Int? =
    gallogHeadingCount(doc.select("button").map { it.text() }, "전체").replace(",", "").toIntOrNull()
        // 로그아웃된 비공개 갤로그도 "전체(0)"이다. 로그인 표시가 있는 페이지의 0만 믿는다.
        ?.takeIf { it > 0 || doc.selectFirst("a.btn_top_loginout") != null && !gallogLoggedOut(doc) }

/** 갤로그 위 로그인 버튼이 "로그인"이면 로그인이 풀린 페이지(비공개 갤로그면 "게시물이 없습니다."가 와도 믿으면 안 된다). */
internal fun gallogLoggedOut(doc: org.jsoup.nodes.Document): Boolean {
    val button = doc.selectFirst("a.btn_top_loginout")
    return button?.text()?.trim() == "로그인" || button?.attr("href")?.contains("sign.dcinside.com/login") == true
}

internal enum class GallogListPage { LIST, PAST_END, UNREADABLE }

// 실제: 끝을 넘은 쪽은 HTTP 200 + `location.replace("?p=N")` 한 줄만 온다(갤로그 목록·방명록 모두).
private val GALLOG_PAST_END_SCRIPT = Regex("""location\.replace\(\s*["']\?p=\d+["']\s*\)""")

/**
 * 갤로그 목록 응답의 종류. 로그인 풀림·목록 구조 없는 알 수 없는 페이지(알림 스크립트 등)는 [GallogListPage.UNREADABLE].
 */
internal fun gallogListPage(doc: org.jsoup.nodes.Document, html: String): GallogListPage = when {
    gallogLoggedOut(doc) -> GallogListPage.UNREADABLE
    doc.selectFirst(".cont_listbox, .gallog_empty, div.option_sort.gallog") != null -> GallogListPage.LIST
    GALLOG_PAST_END_SCRIPT.containsMatchIn(html) -> GallogListPage.PAST_END
    else -> GallogListPage.UNREADABLE
}

internal fun loginBoxShowsLoggedIn(html: String): Boolean =
    Jsoup.parse(html).select("#login_box .logout").isNotEmpty()

/** 로그인 POST 응답의 `alert("…")` 문구(디시가 거절 이유를 이렇게 보낸다). */
internal fun loginSubmitAlert(body: String): String? =
    Regex("""alert\(\s*(["'])(.*?)\1\s*\)""", RegexOption.DOT_MATCHES_ALL).find(body)?.groupValues?.get(2)?.trim()

/**
 * PC 로그인 거절이 비밀번호 탓만은 아닌지. VPN 등으로 PC 로그인만 막힌 계정은 비밀번호 문구 끝에 [ERR_300016]처럼
 * 코드가 붙고(모바일 로그인은 됨), 비밀번호 탓이 아닌 거절도 모바일로 한 번 더 해 본다. 맨 비밀번호 틀림은 다시 보내지 않는다.
 */
internal fun loginMayWorkOnMobile(submitBody: String): Boolean =
    loginSubmitAlert(submitBody)?.let { Regex("""\[ERR_\d+]""").containsMatchIn(it) || !it.contains("비밀번호") } ?: false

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
    private val loginBoxUrl: String,
    private val loginSubmitUrl: String,
    private val mobileLoginUrl: String = MOBILE_LOGIN_URL
) : CleanerPort, CommentMonitorPort, DmAccount {
    companion object {

        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/87.0.4280.66 Safari/537.36"
        private const val DCINSIDE_SITE_KEY =
            "6LcJyr4UAAAAAOy9Q_e9sDWPSHJ_aXus4UnYLfgL"


        /** 다시 로그인한 뒤 이 안에 또 풀리면 되풀이하지 않는다(다른 기기와 서로 밀어내는 경우 등). */
        internal const val RELOGIN_GAP_MILLIS = 10 * 60_000L
        private const val LOGIN_SEEN_MILLIS = 10_000L
        /** 다시 로그인하다 비밀번호를 보내기 전에 연결이 안 됐으면 이만큼 쉰다(보낸 뒤면 [RELOGIN_UNKNOWN_MILLIS]). */
        internal const val RELOGIN_RETRY_MILLIS = 10_000L
        /** 비밀번호를 보냈는데 결과를 모르면 이만큼 쉰다. 삭제가 연결을 기다리는 시간(약 5분 반)보다 짧아야 그 안에 한 번 더 해 본다. */
        internal const val RELOGIN_UNKNOWN_MILLIS = 4 * 60_000L
        /** 비밀번호를 보냈는데 결과를 모르는 것이 잇달아 이만큼이면 더 보내지 않는다(계정 잠김). */
        internal const val RELOGIN_MAX_UNKNOWN = 3
        const val POST_REQUEST_DELAY = com.dccleaner.app.runtime.POST_REQUEST_DELAY_MILLIS // 글 요청 간 최소 1초 딜레이
        /** 큰 움직이는 디시콘은 1~2MB라 넉넉히 둔다. */
        private const val DCCON_IMAGE_MAX_BYTES = 4L * 1024 * 1024
        const val PAGE_REQUEST_DELAY = com.dccleaner.app.runtime.PAGE_REQUEST_DELAY_MILLIS
        private const val MAX_ATTEMPT = 5
        private const val TIMEOUT_SECONDS = 30L


        private const val BASE_URL = "https://www.dcinside.com"
        private const val GALL_BASE_URL = "https://gall.dcinside.com"
        private const val GALLOG_URL = "https://gallog.dcinside.com"
        private const val TWOCAPTCHA_CHECK_URL = "https://2captcha.com/in.php"

        // 모바일 로그인(개발자 모드). 흐름은 dcinside.js의 mobileLogin과 같다.
        private const val MOBILE_LOGIN_URL = "https://msign.dcinside.com/login"
        private const val MOBILE_RETURN_URL = "https://m.dcinside.com"
        private const val MOBILE_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; SM-G973N) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.77 Mobile Safari/537.36"

        private val DC_ZONE_ID: ZoneId = ZoneId.of("Asia/Seoul")
    }

    constructor(
        logSink: CleanerLogSink? = null
    ) : this(
        logSink,
        "$BASE_URL/main/login_box",
        "https://sign.dcinside.com/login/member_check"
    )

    internal constructor(
        loginBoxUrl: String,
        loginSubmitUrl: String,
        logSink: CleanerLogSink? = null,
        mobileLoginUrl: String = MOBILE_LOGIN_URL
    ) : this(logSink, loginBoxUrl, loginSubmitUrl, mobileLoginUrl)


    private val cookieManager = CookieManager().apply {
        setCookiePolicy(CookiePolicy.ACCEPT_ALL)
    }

    private val client = createHttpClient(cookieManager)
    private val loginMutex = Mutex()

    private class Credential(val id: String, val password: String, @Volatile var mobile: Boolean)
    /** 로그인에 성공한 계정. 풀리면 알아서 다시 로그인하려고 앱이 켜져 있는 동안 메모리에만 둔다(사용자 2026-12-24). 로그아웃하면 지운다. */
    @Volatile private var credential: Credential? = null
    /** 로그인할 때마다 는다. 요청하는 사이 다른 요청이 이미 다시 로그인했는지 안다. */
    @Volatile override var loginGeneration = 0
        private set
    private var lastRelogin: Long? = null
    /** 연결이 안 돼 못 한 뒤 다시 해 볼 때(부터 쉰 시각, 쉴 시간). */
    private var reloginRest: Pair<Long, Long>? = null
    private var reloginUnknowns = 0
    /** 방명록이 거절된 뒤 로그인이 살아 있는 것을 마지막으로 본 때. */
    private var loginSeenAt: Long? = null
    /** 마지막 [signIn]이 비밀번호를 보냈는지, 그 답이 거절이었는지. */
    private var passwordSent = false
    private var passwordRefused = false
    /** 마지막 [signIn]이 PC 로그인을 거절당해 모바일로 됐는지. 다음부터 바로 모바일로 한다(비밀번호를 한 번만 보내게). */
    private var signedInOnMobile = false
    /** 테스트가 바꾸는 시계(ms). 기기가 잠든 동안에도 흘러야 해서 벽시계를 쓴다. */
    internal var reloginClock: () -> Long = System::currentTimeMillis

    /** [since]부터 [millis]가 안 지났는지. 시계가 뒤로 갔으면 지난 것으로 본다. */
    private fun within(since: Long, millis: Long) = reloginClock() - since in 0 until millis

    private var userId: String = ""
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

    override fun getFirstPost(): String? = postList.firstOrNull()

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

    /** 디시 시계 − 기기 시계. 갤로그 응답마다 다시 잰다(Date 머리가 없으면 그대로). */
    @Volatile private var clockOffset = 0L

    /** 오늘(한국 시간). 기기 시계가 틀리면 작성일 조건이 남길 글을 지우므로 디시 시계로 맞춘다. */
    private fun today(): LocalDate =
        Instant.ofEpochMilli(System.currentTimeMillis() + clockOffset).atZone(DC_ZONE_ID).toLocalDate()

    override fun getPostAgeDays(postNo: String): Long? {
        val postDate = getPostDate(postNo) ?: return null
        return ChronoUnit.DAYS.between(postDate, today())
    }

    /** 갤로그 요청은 어느 기능이든 한 줄로 서서 하나씩 나가고, 막힌 동안 GET은 보내지 않는다([GallogWork.send]: [GallogBlockedException]). POST는 예전 그대로. */
    private suspend fun execute(request: Request, httpClient: OkHttpClient = client, unspaced: Boolean = false): Response =
        if (GallogWork.isGallog(request.url.host)) {
            GallogWork.send(request.method == "GET", ::gallogBlank, Response::close, confirm = { gallogHomeBlank(httpClient) }, unspaced = unspaced) { send(request, httpClient) }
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
                if (GallogWork.isGallog(request.url.host)) response.headers.getDate("Date")?.let {
                    clockOffset = clockOffsetMillis(it.time, response.sentRequestAtMillis, response.receivedResponseAtMillis)
                }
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


    /** 디시 요청에 `ci_t`로 보내는 쿠키 값. */
    private fun ciToken(): String? = cookieManager.cookieStore.cookies.find { it.name == "ci_c" }?.value

    private fun clearAuthenticationState() {
        userId = ""
        cookieManager.cookieStore.removeAll()
    }

    fun clearSession() {
        credential = null
        GalleryKinds.stop()
        clearAuthenticationState()
        clearPostData()
    }

    /**
     * 풀린 로그인을 다시 한다. true면 됐으니 같은 요청을 한 번 더 보내고, false면 안 되니 로그인 화면으로, null이면 디시에 연결하지 못한 것이다.
     * 디시가 거절하면 비밀번호를 잊어 다시 보내지 않고(계정 잠김), [RELOGIN_GAP_MILLIS] 안에 또 풀리면 되풀이하지 않는다. [seen]은 요청 전 [loginGeneration].
     */
    private suspend fun relogin(seen: Int): Boolean? = loginMutex.withLock {
        if (loginGeneration != seen) return@withLock true
        val account = credential ?: return@withLock false
        if (lastRelogin?.let { within(it, RELOGIN_GAP_MILLIS) } == true) return@withLock false
        if (reloginRest?.let { (since, millis) -> within(since, millis) } == true) return@withLock null
        logSink?.addLog("Cleaner", "로그인이 풀려 다시 로그인")
        reloggingIn.value = true
        val success = try {
            withContext(Dispatchers.IO) { signIn(account.id, account.password, account.mobile) }
        } finally { reloggingIn.value = false }
        when {
            // 그사이 로그아웃했다.
            credential !== account -> { cookieManager.cookieStore.removeAll(); false }
            success -> { if (signedInOnMobile) account.mobile = true; loginGeneration++; lastRelogin = reloginClock(); reloginRest = null; reloginUnknowns = 0; true }
            lastLoginUnreachable && !passwordRefused && (!passwordSent || ++reloginUnknowns < RELOGIN_MAX_UNKNOWN) -> {
                reloginRest = reloginClock() to if (passwordSent) RELOGIN_UNKNOWN_MILLIS else RELOGIN_RETRY_MILLIS
                null
            }
            else -> { credential = null; false }
        }
    }

    /** [request]의 답이 로그인 풀림이면([loggedOut]) 다시 로그인하고 한 번 더 보낸다. 연결을 못 했으면 [unreachable]. 계정이 바뀌었으면 다시 보내지 않는다. */
    private suspend fun <T> withRelogin(loggedOut: (T) -> Boolean, unreachable: T, request: suspend () -> T): T {
        awaitLogin()
        val seen = loginGeneration
        val account = userId
        val result = request()
        if (!loggedOut(result)) return result
        val again = relogin(seen)
        return when {
            userId != account -> result
            again == true -> request()
            again == null -> unreachable
            else -> result
        }
    }

    /** 다른 요청이 다시 로그인하는 중이면 끝나기를 기다린다(쿠키가 빈 사이에 보내지 않게). */
    private suspend fun awaitLogin() = loginMutex.withLock { }

    /** 로그인이 살아 있는지. 풀렸으면 다시 로그인해 보고 그 결과를 준다(null은 모름). */
    suspend fun checkLoginSession(): Boolean? {
        val seen = loginGeneration
        val alive = readLoginSession()
        return if (alive == false && userId.isNotBlank()) relogin(seen) else alive
    }

    private suspend fun readLoginSession(): Boolean? = loginMutex.withLock {
        withContext(Dispatchers.IO) {
            if (userId.isBlank()) return@withContext false
            try {
                execute(buildRequest(loginBoxUrl, createLoginBoxHeaders())).use { response ->
                    // 로그아웃 상태의 상자에는 #login_box가 없고 #login_process만 있다(2026-12-23 실제 응답). 둘 다 없는 페이지(빈 본문·점검 안내)는 만료가 아니라 모르는 것이다.
                    response.takeIf { it.isSuccessful }?.body?.string()
                        ?.takeIf { Jsoup.parse(it).selectFirst("#login_box, #login_process") != null }?.let(::loginBoxShowsLoggedIn)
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
    /** 디시 장애(5xx·403·429·빈 본문)는 비밀번호 탓이 아니므로 연결 실패로 넘긴다. */
    private suspend fun failIfBroken(step: String, code: Int, body: String) {
        if (code !in 500..599 && code != 403 && code != 429 && !(code in 200..299 && body.isBlank())) return
        logSink?.addLog("Cleaner", "로그인 응답 오류: $step HTTP $code, ${body.length}자")
        throw IOException()
    }

    private suspend fun mobileLoginSessionId(userId: String, userPw: String): String? {
        val jar = CookieManager().apply { setCookiePolicy(CookiePolicy.ACCEPT_ALL) }
        val mobile = client.newBuilder().cookieJar(JavaNetCookieJar(jar)).build()
        // 문자열 판: Charset을 받는 판은 안드로이드 13부터라 8~12에서 앱이 꺼진다.
        val pageUrl = "$mobileLoginUrl?r_url=${URLEncoder.encode(MOBILE_RETURN_URL, "UTF-8")}"
        val htmlHeaders = mapOf(
            "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Language" to "ko,en-US;q=0.9,en;q=0.8"
        )

        val page = Jsoup.parse(execute(buildRequest(pageUrl, htmlHeaders + ("Referer" to MOBILE_RETURN_URL),
            userAgent = MOBILE_USER_AGENT), mobile).use { r -> r.body.string().also { failIfBroken("모바일 로그인 화면", r.code, it) } })
        val csrfToken = page.selectFirst("meta[name=csrf-token]")?.attr("content").orEmpty()
        var conKey = page.selectFirst("#conKey")?.attr("value").orEmpty()
        val returnUrl = page.selectFirst("#r_url")?.attr("value")?.ifBlank { null } ?: MOBILE_RETURN_URL
        val formToken = page.selectFirst("input[name=_token]")?.attr("value").orEmpty()
        if (csrfToken.isBlank() || conKey.isBlank()) {
            // 점검 안내 등이다. 비밀번호 탓이 아니다.
            logSink?.addLog("Cleaner", "모바일 로그인 페이지에서 토큰을 찾지 못함")
            throw IOException()
        }

        val access = FormBody.Builder()
            .add("token_verify", "dc_login").add("conKey", conKey).add("code", userId).add("randcode", "undefined")
            .build()
        val accessText = execute(buildRequest("$mobileLoginUrl/access", mapOf(
            "Accept" to "*/*",
            "X-Requested-With" to "XMLHttpRequest",
            "Origin" to mobileLoginUrl.substringBefore("/login"),
            "Referer" to pageUrl,
            "X-CSRF-TOKEN" to csrfToken
        ), access, MOBILE_USER_AGENT), mobile).use { r -> r.body.string().also { if (r.code in 500..599) failIfBroken("모바일 로그인 사전 확인", r.code, it) } }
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
        passwordSent = true
        // 성공하면 m.dcinside.com으로 넘어가며(307은 같은 본문으로 다시 보낸다) OkHttp가 따라간다. 넘어가지 않고 200이면 실패다.
        val redirected = execute(buildRequest(mobileLoginUrl, htmlHeaders + mapOf(
            "Origin" to mobileLoginUrl.substringBefore("/login"),
            "Referer" to pageUrl,
            "X-CSRF-TOKEN" to csrfToken
        ), form, MOBILE_USER_AGENT), mobile).use { r ->
            // 넘어갔으면 로그인은 된 것이고, 코드는 넘어간 곳(모바일 메인)의 것이다.
            // OkHttp가 503을 스스로 다시 보내도 priorResponse가 생기므로 넘어간 응답이 있는지로 본다.
            val moved = generateSequence(r.priorResponse) { it.priorResponse }.any { it.isRedirect }
            if (!moved) failIfBroken("모바일 로그인 제출", r.code, r.body.string())
            moved
        }
        if (!redirected) {
            logSink?.addLog("Cleaner", "모바일 로그인 실패: 아이디·비밀번호 확인 필요")
            return null
        }
        return jar.cookieStore.cookies.firstOrNull { it.name == "PHPSESSID" }?.value
            .also { if (it == null) logSink?.addLog("Cleaner", "모바일 로그인 후 PHPSESSID를 받지 못함") }
    }

    /** 모바일 로그인 세션을 PC 요청(갤로그·삭제)도 쓰도록 dcinside.com 전체에 심는다. */
    private fun useMobileSession(sessionId: String) {
        val host = URI(loginBoxUrl).host
        cookieManager.cookieStore.add(URI(loginBoxUrl), HttpCookie("PHPSESSID", sessionId).apply {
            domain = if (host.endsWith("dcinside.com")) ".dcinside.com" else host
            path = "/"
            version = 0
        })
    }

    /** 마지막 [login]이 디시에 연결하지 못해 실패했는지(비밀번호가 틀린 것과 다르게 알린다). */
    @Volatile var lastLoginUnreachable = false
        private set

    suspend fun login(userId: String, userPw: String, mobile: Boolean = false): Boolean =
        loginMutex.withLock {
            withContext(Dispatchers.IO) {
                val trimmedUserId = userId.trim()
                clearSession()
                val success = signIn(trimmedUserId, userPw, mobile)
                if (success) {
                    this@Cleaner.userId = trimmedUserId.lowercase()
                    credential = Credential(trimmedUserId, userPw, mobile || signedInOnMobile)
                    loginGeneration++
                    lastRelogin = null
                    reloginRest = null
                    reloginUnknowns = 0
                }
                success
            }
        }

    /** 쿠키를 비우고 로그인한다. 아이디([userId])·지울 목록은 건드리지 않는다. 실패하면 쿠키만 비운다. */
    private suspend fun signIn(trimmedUserId: String, userPw: String, mobile: Boolean): Boolean {
        lastLoginUnreachable = false
        passwordSent = false
        passwordRefused = false
        signedInOnMobile = false
        cookieManager.cookieStore.removeAll()
        logSink?.addLog("Cleaner", "로그인 시작: ${maskIdForLog(trimmedUserId)}${if (mobile) " (모바일)" else ""}")

        try {
            var submitBody = ""
            var submitCode = 0 // 모바일 로그인은 0
            if (mobile) {
                val sessionId = mobileLoginSessionId(trimmedUserId, userPw) ?: run {
                    cookieManager.cookieStore.removeAll()
                    return false
                }
                useMobileSession(sessionId)
            } else {
                val request = buildRequest(loginBoxUrl, createLoginBoxHeaders())
                val response = execute(request)

                val html = response.body.string()
                failIfBroken("로그인 상자", response.code, html)
                val doc = Jsoup.parse(html)
                // 로그인 상자가 아닌 답(점검 안내 등)에는 비밀번호를 보내지 않는다([readLoginSession]과 같은 기준).
                if (doc.selectFirst("#login_box, #login_process") == null) {
                    logSink?.addLog("Cleaner", "로그인 상자가 아닌 답")
                    throw IOException()
                }
                val inputElements = doc.select("#login_process input[type=hidden]")

                val loginData = serializeForm(inputElements)
                loginData["user_id"] = trimmedUserId
                loginData["pw"] = userPw
                loginData["ci_t"] = ciToken().orEmpty()

                val formBody = FormBody.Builder().apply {
                    loginData.forEach { (k, v) -> add(k, v) }
                }.build()

                val loginRequest = buildRequest(
                    loginSubmitUrl,
                    createLoginBoxHeaders(),
                    formBody
                )
                passwordSent = true
                submitBody = execute(loginRequest).use { submitCode = it.code; it.body.string() }
                passwordRefused = loginSubmitAlert(submitBody) != null
            }

            val checkRequest = buildRequest(loginBoxUrl, createLoginBoxHeaders())
            val checkResponse = execute(checkRequest)
            val checkHtml = checkResponse.body.string()
            var loginSuccess = loginBoxShowsLoggedIn(checkHtml)
            // 로그인됐으면 앞 응답이 이상했어도 성공이다. 거절 문구가 왔으면 비밀번호 탓이니 연결 실패로 보지 않는다.
            if (!loginSuccess && loginSubmitAlert(submitBody) == null) {
                failIfBroken("제출", submitCode, submitBody)
                failIfBroken("확인", checkResponse.code, checkHtml)
            }
            if (!loginSuccess && !mobile && loginMayWorkOnMobile(submitBody)) {
                logSink?.addLog("Cleaner", "PC 로그인이 거절돼 모바일 로그인으로 한 번 더 시도")
                cookieManager.cookieStore.removeAll()
                loginSuccess = mobileLoginSessionId(trimmedUserId, userPw)?.let { sessionId ->
                    useMobileSession(sessionId)
                    loginBoxShowsLoggedIn(execute(buildRequest(loginBoxUrl, createLoginBoxHeaders())).use { r ->
                        r.body.string().also { failIfBroken("확인", r.code, it) }
                    })
                } ?: false
                signedInOnMobile = loginSuccess
            }
            if (!loginSuccess) cookieManager.cookieStore.removeAll()
            logSink?.addLog("Cleaner", "로그인 결과: ${if (loginSuccess) "성공" else "실패"}")
            return loginSuccess
        } catch (e: CancellationException) {
            cookieManager.cookieStore.removeAll()
            throw e
        } catch (e: Exception) {
            cookieManager.cookieStore.removeAll()
            lastLoginUnreachable = e is IOException
            logSink?.addLog("Cleaner", "로그인 예외: ${e.message}")
            return false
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
    ): DeleteResult = withRelogin({ it is DeleteResult.Error && "로그인" in it.message }, DeleteResult.Failed) {
        deletePostWhileLoggedIn(postNo, postType, solveCaptcha, deleteQuestionPosts, retryOnFailure)
    }

    private suspend fun deletePostWhileLoggedIn(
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


            val ci_t = ciToken().orEmpty()

            formData["ci_t"] = ci_t
            formData["no"] = postNo
            formData["service_code"] = "undefined"
            val confirmQuestionPostUpfront = deleteQuestionPosts && postType == "posting"
            if (confirmQuestionPostUpfront) formData["del_limit_ok"] = "1"


            if (solveCaptcha) {
                logSink?.addLog("Cleaner", "캡챠 해결 시도 중 - postNo: $postNo")
                val captchaResponse = solveCaptchaInternal(gallogUrl)
                logSink?.addLog("Cleaner", "캡챠 응답 수신: ${captchaResponse?.length ?: 0}자")

                if (captchaResponse.isNullOrEmpty()) {
                    // 토큰 없이 보내면 디시는 캡챠를 다시 요구할 뿐이다. 보내지 않고 까닭(잔액·키 문제인지)만 돌려준다.
                    logSink?.addLog("Cleaner", "캡챠 해결 실패 - 응답 없음, 삭제 요청을 보내지 않음")
                    return@withContext DeleteResult.Error(
                        if (twoCaptchaAccountProblem(lastTwoCaptchaError)) CAPTCHA_ACCOUNT_PROBLEM else CAPTCHA_TOKEN_MISSING)
                }
                formData["g-recaptcha-response"] = captchaResponse
                logSink?.addLog("Cleaner", "캡챠 토큰 추가됨")
            }


            var formBody = FormBody.Builder().apply {
                formData.forEach { (k, v) -> add(k, v) }
            }.build()

            val deleteHeaders = createDeleteHeaders().toMutableMap()
            deleteHeaders["Referer"] = userId


            var data: JsonObject? = null
            var needsConfirmationFallback = confirmQuestionPostUpfront

            for (attempt in 0 until MAX_ATTEMPT) {

                try {
                    val deleteRequest = buildRequest(
                        "$GALLOG_URL/$userId/ajax/log_list_ajax/delete",
                        deleteHeaders,
                        formBody
                    )
                    val deleteResponse = execute(deleteRequest)
                    val responseText = deleteResponse.body.string()


                    if (deleteResponse.code == 200 && responseText.isBlank()) {
                        logSink?.addLog("Cleaner", "삭제 응답이 비어 있어 제외 - postNo: $postNo")
                        return@withContext DeleteResult.Excluded("삭제 응답이 비어 있음")
                    }

                    if (isCaptchaError(responseText)) {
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
                                // 확인 단계는 글마다 이 두 번(선제 확인 빼기·확인 넣기)뿐이라 재시도를 안 하는 deletePostOnce도 여기서 끝난다.
                                delay(CONFIRM_RESEND_DELAY_MILLIS)
                                continue
                            }

                            if (result == "confirm") {
                                if (deleteQuestionPosts && "del_limit_ok" !in formData) {
                                    formData["del_limit_ok"] = "1"
                                    formBody = FormBody.Builder().apply {
                                        formData.forEach { (key, value) -> add(key, value) }
                                    }.build()
                                    logSink?.addLog("Cleaner", "질문글 삭제 확인 후 재시도 - postNo: $postNo")
                                    delay(CONFIRM_RESEND_DELAY_MILLIS)
                                    continue
                                }
                                logSink?.addLog("Cleaner", "삭제 확인이 필요한 항목 제외 - postNo: $postNo, msg: $msg")
                                return@withContext DeleteResult.Excluded(msg.orEmpty(), restricted = postType == "posting", confirm = true)
                            }

                            if (!msg.isNullOrBlank() && isCaptchaError(msg)) {
                                logSink?.addLog("Cleaner", "캡챠 필요 감지 - postNo: $postNo")
                                return@withContext DeleteResult.Error("captcha required")
                            }

                            // 로그인이 풀렸으면 다시 보내도 같은 답이다. 10초씩 5번(약 40초) 기다리지 않고 바로 실패로 알린다.
                            if (result != "success" && msg?.contains("로그인") == true) {
                                logSink?.addLog("Cleaner", "로그인 필요 응답 - postNo: $postNo")
                                return@withContext DeleteResult.Error(data.toString())
                            }

                            if (result == "success" || isAlreadyDeleted) {
                                logSink?.addLog("Cleaner", "삭제 성공 - postNo: $postNo ${if (isAlreadyDeleted) "(이미 삭제됨)" else ""}")
                                break // 성공했으므로 루프 종료
                            } else {
                                logSink?.addLog("Cleaner", "삭제 실패 응답 - result: $result, msg: $msg")
                            }

                        } catch (e: CancellationException) {
                            throw e
                        } catch (jsonException: Exception) {
                            logSink?.addLog("Cleaner", "JSON 파싱 실패 - postNo: $postNo: ${jsonException.message}")

                        }
                    } else {
                        logSink?.addLog("Cleaner", "HTTP 요청 실패 - status: ${deleteResponse.code}")

                    }

                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logSink?.addLog("Cleaner", "네트워크 오류 (시도 ${attempt + 1}): ${e.message}")
                }


                if (!retryOnFailure) break
                if (attempt < MAX_ATTEMPT - 1) {
                    logSink?.addLog("Cleaner", "10초 후 재시도...")
                    delay(10_000)
                }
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
        withRelogin({ it == PAGE_COUNT_LOGGED_OUT }, -1) { readPageCount(gno, postType) }

    private suspend fun readPageCount(gno: String, postType: String): Int =
        withContext(Dispatchers.IO) {
            val gallogUrl =
                "$GALLOG_URL/$userId/$postType/index?" +
                        (if (gno.isNotEmpty()) "cno=$gno&" else "") + "p=1"

            try {
                val request = buildRequest(gallogUrl)
                val html = execute(request).use { response ->
                    if (!response.isSuccessful) return@withContext if (response.code == 403) PAGE_COUNT_BLOCKED else -1
                    response.body.string()
                }
                val doc = Jsoup.parse(html)
                when (gallogListPage(doc, html)) {
                    GallogListPage.UNREADABLE -> return@withContext if (gallogLoggedOut(doc)) PAGE_COUNT_LOGGED_OUT else -1
                    GallogListPage.PAST_END -> return@withContext 1
                    GallogListPage.LIST -> Unit
                }
                if (gallogRequestedGalleryUnavailable(doc, html, gno)) return@withContext 1

                return@withContext lastPageOf(doc.select(".bottom_paging_box > a").map { it.text() to it.attr("href") })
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

    override suspend fun readPostList(gno: String, postType: String, page: Int): GallogListRead =
        readGallogList(gno, postType, page, cachePostData = true)

    /** [getPostList]와 같고, 못 받은 까닭([GallogListRead.failure])도 함께 준다. */
    internal suspend fun readGallogList(
        gno: String,
        postType: String,
        page: Int,
        cachePostData: Boolean
    ): GallogListRead = withRelogin(GallogListRead::loggedOut, GallogListRead(PostListResult.Failed, "다시 로그인하려다 통신 오류")) {
        readGallogListOnce(gno, postType, page, cachePostData)
    }

    private suspend fun readGallogListOnce(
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
            when (gallogListPage(doc, html)) {
                // 로그인 풀림·알 수 없는 페이지를 빈 목록으로 보면 "0개 지움, 완료"가 된다.
                GallogListPage.UNREADABLE -> return@withContext if (gallogLoggedOut(doc)) {
                    GallogListRead(PostListResult.Failed, "로그인 풀림", loggedOut = true)
                } else GallogListRead(PostListResult.Failed, if (html.isBlank()) "빈 응답" else "읽을 수 없는 페이지")
                // 끝을 넘은 쪽 = 그 갤러리의 끝. 스크립트에 갤러리 번호가 없어도 다른 갤러리 응답이 아니다.
                GallogListPage.PAST_END -> return@withContext GallogListRead(PostListResult.Success(emptyList()))
                GallogListPage.LIST -> Unit
            }

            if (gallogRequestedGalleryUnavailable(doc, html, gno)) {
                return@withContext GallogListRead(PostListResult.Success(emptyList(), totalCount = 0))
            }

            val requestedGalleryMatched = gallogResponseMatchesRequestedGallery(html, gno)
            val totalCount = gallogTotalCount(doc)
            val postListElements = doc.select(".cont_listbox > li")
            if (postListElements.isEmpty()) {
                return@withContext GallogListRead(PostListResult.Success(
                    emptyList(),
                    requestedGalleryMatched = requestedGalleryMatched,
                    totalCount = totalCount
                ))
            }

            val collectedPosts = postListElements.reversed().mapNotNull { element ->
                val postNoAttr = element.attr("data-no")
                val linkElement = element.selectFirst(".gall_linkbox .link")
                val postUrl = linkElement?.attr("href")

                if (postNoAttr.isNotEmpty()) {
                    val isDccon = linkElement?.selectFirst(".comment_dccon") != null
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
                        galleryName = galleryName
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
            ))
        } catch (e: CancellationException) {
            throw e
        } catch (e: GallogBlockedException) {
            return@withContext GallogListRead(PostListResult.Blocked, "갤로그 막힘", gallogBlocked = true)
        } catch (e: Exception) {
            return@withContext GallogListRead(PostListResult.Failed, "통신 오류 ${e.javaClass.simpleName}")
        }
    }

    override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost>? {
        var loggedOut = false
        return withRelogin({ loggedOut }, null) {
            loggedOut = false
            readRecentWrittenPosts(page) { loggedOut = true }
        }
    }

    private suspend fun readRecentWrittenPosts(page: Int, onLoggedOut: () -> Unit): List<MonitoredWrittenPost>? =
        withContext(Dispatchers.IO) {
            try {
                val request = buildRequest("$GALLOG_URL/$userId/posting/index?p=$page")
                execute(request).use { response ->
                    if (!response.isSuccessful) return@withContext null
                    val html = response.body.string()
                    val doc = Jsoup.parse(html)
                    // 빈 목록으로 답하면 감시가 기준 0으로 예전 글까지 지켜본다. 첫 쪽이 이상하거나 로그인이 풀렸으면 "모름".
                    when (gallogListPage(doc, html)) {
                        GallogListPage.LIST -> Unit
                        // 뒤쪽은 끝을 넘은 것이라 정말 글이 없다. "못 받음"과 섞으면 감시가 기준을 못 올린다.
                        GallogListPage.PAST_END -> return@withContext if (page > 1) emptyList() else null
                        GallogListPage.UNREADABLE -> {
                            if (gallogLoggedOut(doc)) onLoggedOut()
                            return@withContext null
                        }
                    }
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
                                "/person/board/" in href -> "PR"
                                else -> "G"
                            },
                            postUrl = href
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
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
                        if (!response.isSuccessful) {
                            CommentListPace.shared.unknown()
                            return@withContext null
                        }
                        val text = response.body.string()
                        // 200·빈 본문 = 디시가 막음: 앱 전체가 잠시 쉰다(이번 확인은 실패로).
                        if (text.isBlank()) CommentListPace.shared.blocked() else CommentListPace.shared.cleared()
                        val parsed = parseMonitoredCommentPage(text)
                            ?: return@withContext null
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
                CommentListPace.shared.unknown()
                null
            }
        }

    /** 디시콘 [path]가 든 팩(번호·이름·팩 안 모든 콘 주소). 디시 웹의 "디시콘 보기"가 쓰는 요청이다. 못 받으면 null. */
    suspend fun dcconPackage(path: String): DcconPackage? = withContext(Dispatchers.IO) {
        try {
            val ciToken = ciToken().orEmpty()
            val body = FormBody.Builder().add("ci_t", ciToken).add("package_idx", "").add("code", path).build()
            val headers = mapOf("Accept" to "*/*", "X-Requested-With" to "XMLHttpRequest", "Origin" to GALL_BASE_URL, "Referer" to "$GALL_BASE_URL/")
            execute(buildRequest("$GALL_BASE_URL/dccon/package_detail", headers, body)).use { response ->
                if (!response.isSuccessful) return@withContext null
                parseDcconPackage(response.body.string())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** 내가 쓸 수 있는 디시콘 묶음(디시 웹의 디시콘 창과 같은 요청, 한 번에 다 온다). 못 받으면 null. */
    override suspend fun myDccons(): List<DmDcconPack>? = dcconList("icon", ::parseMyDccons)
    /** 디시 글·댓글에서 최근에 쓴 디시콘. 못 받으면 null. */
    override suspend fun recentDccons(): List<String>? = dcconList("recent", ::parseRecentDccons)

    private suspend fun <T> dcconList(target: String, parse: (String) -> T?): T? = withContext(Dispatchers.IO) {
        try {
            awaitLogin()
            val body = FormBody.Builder().add("ci_t", ciToken().orEmpty()).add("target", target).add("page", "0").build()
            val headers = mapOf("Accept" to "*/*", "X-Requested-With" to "XMLHttpRequest", "Origin" to GALL_BASE_URL, "Referer" to "$GALL_BASE_URL/")
            execute(buildRequest("$GALL_BASE_URL/dccon/lists", headers, body)).use { if (it.isSuccessful) parse(it.body.string()) else null }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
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
    ): Boolean {
        awaitLogin()
        val seen = loginGeneration
        val account = userId
        if (deleteMonitoredOnce(post, commentId)) return true
        // 풀림은 갤로그 목록으로 알아채는데, 갤로그가 막힌 동안에는 그 요청이 안 나간다.
        if (!GallogWork.isBlocked || checkLoginSession() != true || loginGeneration == seen || userId != account) return false
        return deleteMonitoredOnce(post, commentId)
    }

    private suspend fun deleteMonitoredOnce(post: MonitoredWrittenPost, commentId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val ciToken = ciToken().orEmpty()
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
            false
        }
    }

    private fun parseGallogDate(dateText: String?): LocalDate? {
        val text = dateText?.trim().orEmpty()
        if (text.isEmpty()) return null
        val today = today()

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

    /** 글 보기 한 쪽의 (응답 코드, 본문). 디시가 막았으면 풀릴 때까지 기다렸다 다시 받고, 오래 안 풀리면 [BoardBlockedException]. */
    private suspend fun boardPage(url: String): Pair<Int, String> =
        CommentListPace.boardPages.whenOpen(blank = { (code, body) -> CommentListPace.blankPage(code, body) }) {
            execute(buildRequest(url)).use { it.code to if (it.isSuccessful) it.body.string() else "" }
        } ?: throw BoardBlockedException()

    /**
     * 글의 상세 정보 (추천 수, 댓글 수, 조회 수) 가져오기
     */
    override suspend fun getPostDetails(postUrl: String): PostDetails? = withContext(Dispatchers.IO) {
        try {
            boardPage(postUrl).let { (code, html) ->
                if (code == 404) {
                    return@withContext PostDetails(recommendCount = 0, commentCount = 0, viewCount = 0)
                }

                if (code !in 200..299 || html.isBlank()) return@withContext null
                val doc = Jsoup.parse(html)
                val recommendElement = doc.selectFirst(".fr .gall_reply_num")
                val commentWrap = doc.selectFirst(".comment_wrap[data-comment-cnt]")
                val legacyCommentElement = doc.selectFirst(".fr .gall_comment a")
                val viewElement = doc.selectFirst(".fr .gall_count")

                // 성인 인증·차단 안내처럼 상세 칸이 없는 200은 그 글만의 일이다. 수를 모르는 것(남김)으로 두고 연결 실패로 세지 않는다.
                if (recommendElement == null && commentWrap == null && legacyCommentElement == null && viewElement == null) {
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

                return@withContext PostDetails(recommendCount, commentCount, viewCount)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: BoardBlockedException) {
            throw e
        } catch (e: Exception) {
            return@withContext null
        }
    }

    /**
     * 글의 작성자 UID 가져오기 (내 글 필터용)
     */
    override suspend fun getPostWriterUid(postUrl: String): String? = withContext(Dispatchers.IO) {
        try {
            val (code, html) = boardPage(postUrl)
            if (code == 404) return@withContext userId
            // 5xx 등은 글을 못 읽은 것(null)이다. 읽었는데 글쓴이 코드가 없는 글(빈 글자)과 다르다.
            if (code !in 200..299 || html.isBlank()) return@withContext null
            val doc = Jsoup.parse(html)
            val writerUid = doc.selectFirst(".gall_writer[data-uid]")?.attr("data-uid") ?: ""
            return@withContext writerUid
        } catch (e: CancellationException) {
            throw e
        } catch (e: BoardBlockedException) {
            throw e
        } catch (e: Exception) {
            return@withContext null
        }
    }

    suspend fun getGallList(postType: String): GallListResult {
        val account = userId
        val result = withRelogin({ it is GallListResult.SessionExpired }, GallListResult.Blocked) { readGallList(postType) }
        if (result is GallListResult.SessionExpired && userId == account) clearAuthenticationState()
        return result
    }

    private suspend fun readGallList(postType: String): GallListResult =
        withContext(Dispatchers.IO) {
            try {
                val request =
                    buildRequest("$GALLOG_URL/$userId/$postType")
                // 500 등 실패·알 수 없는 페이지는 "갤러리 없음"이 아니다(Blocked = 보이던 목록을 그대로 둔다).
                val html = execute(request).use { response ->
                    if (!response.isSuccessful) return@withContext GallListResult.Blocked
                    response.body.string()
                }
                val doc = Jsoup.parse(html)

                if (gallogLoggedOut(doc)) return@withContext GallListResult.SessionExpired
                if (gallogListPage(doc, html) != GallogListPage.LIST) return@withContext GallListResult.Blocked

                val gallListElements =
                    doc.select("div.option_sort.gallog > div > ul > li")
                if (gallListElements.size <= 1) {
                    return@withContext GallListResult.Success(emptyMap(), gallogAllTabCount(doc))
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
                return@withContext GallListResult.Success(gallList, gallogAllTabCount(doc))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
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
                GalleryKindLookup.Failed
            }
        }

    /** 마지막 2Captcha 풀기 실패의 글자(라이브러리 예외: 2Captcha 답 `ERROR_…` 등). 잔액·키 문제를 가린다. */
    @Volatile private var lastTwoCaptchaError: String? = null

    suspend fun solveCaptchaInternal(pageUrl: String): String? =
        withContext(Dispatchers.IO) {
            lastTwoCaptchaError = null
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

                logSink?.addLog("Cleaner", "2Captcha 해결 완료 - 토큰 길이: ${captcha.code?.length ?: 0}")

                return@withContext captcha.code // 2captcha가 준 토큰
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logSink?.addLog("Cleaner", "2Captcha 해결 실패: ${e.message}")
                lastTwoCaptchaError = e.message
                return@withContext null
            }
        }

    /** 막힌 기록이 남아 있고 기다릴 시간이 지났으면 갤로그 첫 화면으로 풀렸는지 본다(방명록은 쓰기뿐이라 풀린 것을 스스로 모른다). */
    suspend fun checkGallogOpen() = withContext(Dispatchers.IO) {
        if (GallogWork.blockedUntil.value != null && !GallogWork.isBlocked)
            try { execute(buildRequest("$guestbookBaseUrl/")).close() } catch (_: IOException) {}
    }

    /** 방명록 쓰기 주소. 테스트가 가짜 디시로 바꾼다. */
    internal var guestbookBaseUrl: String = GALLOG_URL

    /**
     * 방명록 작성. HTTP 200이어도 디시가 본문으로 실패를 알려서 본문으로 판정한다([judgeGuestbookWriteResponse]).
     */
    suspend fun writeGuestbook(targetUserId: String, content: String, secret: Boolean = false): GuestbookSendResult {
        val seen = loginGeneration
        val account = userId
        val result = postGuestbook(targetUserId, content, secret)
        // 디시가 거절한 것만 다시 보낸다(보냈는지 모르는 사람에게 두 번 가지 않게). 로그인이 풀린 답의 글자를 몰라 로그인 상자로 확인한다.
        if (result !is GuestbookSendResult.Failed || result.recipientRefused || credential == null) return result
        // 방금 살아 있던 로그인은 거절당할 때마다 다시 묻지 않는다. 로그인 서버가 안 되면(null) GuestbookExecutionRunner가 한 번에 기다린다.
        if (loginSeenAt?.let { within(it, LOGIN_SEEN_MILLIS) } == true) return result
        val alive = checkLoginSession()
        if (alive == true && loginGeneration == seen) loginSeenAt = reloginClock()
        return when {
            userId != account -> result
            alive == false -> GuestbookSendResult.Failed(GuestbookExecutionRunner.LOGIN_LOST_REASON)
            alive == true && loginGeneration != seen -> postGuestbook(targetUserId, content, secret)
            else -> result
        }
    }

    private suspend fun postGuestbook(targetUserId: String, content: String, secret: Boolean): GuestbookSendResult =
        withContext(Dispatchers.IO) {
            try {
                val phpSessId = cookieManager.cookieStore.cookies
                    .find { it.name == "PHPSESSID" }
                    ?.value ?: ""
                val ciT = ciToken().orEmpty()

                val url = "$guestbookBaseUrl/$targetUserId/ajax/guestbook_ajax/write"

                val formBodyBuilder = FormBody.Builder()
                if (ciT.isNotBlank()) {
                    formBodyBuilder.add("ci_t", ciT)
                }
                val formBody = formBodyBuilder
                    .add("memo", content)
                    .add("is_secret", if (secret) "1" else "0")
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
                // 응답 전에 연결이 끊기면 OkHttp가 같은 글을 저절로 한 번 더 보낸다. 방명록은 두 번 써지므로 이 요청만 끈다.
                execute(request, client.newBuilder().retryOnConnectionFailure(false).build(), unspaced = true).use { response ->
                    val responseText = response.body.string()
                    response.code to responseText
                }.let { (code, text) ->
                    // 막힘인지는 갤로그 첫 화면을 읽어 본다: 막혔으면 갤로그 문이 닫히고 보내기가 기다린다. 이 사람은 '확인 못 함'으로 둔다(두 번 가지 않게).
                    if (code == 200 && text.isBlank()) try { execute(buildRequest("$guestbookBaseUrl/")).close() } catch (_: IOException) {}
                    judgeGuestbookWriteResponse(code, text)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                GuestbookSendResult.Unknown()
            }
        }

    /** 디엠: 방명록 한 쪽. 못 읽었으면 null, 갤로그가 막혔으면 [GallogBlockedException]. */
    override suspend fun readDmPage(owner: String, page: Int): DmPage? {
        awaitLogin()
        val seen = loginGeneration
        val account = userId
        val read = fetchDmPage(owner, page)
        // 내 방명록인데 내가 아니라고 나오면 로그인이 풀렸을 수 있다. 화면에서 이름만 못 읽은 것일 수도 있어 로그인 상자로 확인한 뒤에만 다시 로그인한다.
        if (read == null || !owner.equals(account, ignoreCase = true) || owner.equals(read.viewer, ignoreCase = true)) return read
        val alive = checkLoginSession()
        return when {
            userId != account -> read
            alive == null -> null
            alive && loginGeneration != seen -> fetchDmPage(owner, page)
            else -> read
        }
    }

    private suspend fun fetchDmPage(owner: String, page: Int): DmPage? = withContext(Dispatchers.IO) {
        val url = "$guestbookBaseUrl/$owner/guestbook" + if (page == 1) "" else "?p=$page"
        try {
            execute(buildRequest(url, mapOf("Referer" to "$guestbookBaseUrl/$owner"))).use { if (it.isSuccessful) parseDmPage(it.body.string(), page) else null }
        } catch (e: GallogBlockedException) {
            throw e
        } catch (_: IOException) {
            null
        }
    }

    /** 디엠: 비밀글로 쓴다. 갤로그가 막힌 동안에는 보내지 않는다. */
    override suspend fun writeDmMemo(owner: String, memo: String): GuestbookSendResult {
        GallogWork.blockedLeftMillis()?.let { throw GallogBlockedException(it) }
        return writeGuestbook(owner, memo, secret = true).also { result ->
            if (result is GuestbookSendResult.Unknown) GallogWork.blockedLeftMillis()?.let { throw GallogBlockedException(it) }
        }
    }

    /** 앱 화면 없이 디엠을 확인할 때 쓸 로그인 쿠키. 안전 저장소에만 둔다. */
    fun exportSession(): String = cookieManager.cookieStore.cookies.filter { it.domain.orEmpty().endsWith("dcinside.com") }
        .joinToString("\n") { listOf(it.name, it.value, it.domain, it.path ?: "/").joinToString("\t") }

    fun restoreSession(userId: String, session: String) {
        clearAuthenticationState()
        session.lines().map { it.split('\t') }.filter { it.size == 4 }.forEach { (name, value, domain, path) ->
            cookieManager.cookieStore.add(URI(BASE_URL), HttpCookie(name, value).apply { this.domain = domain; this.path = path; version = 0 })
        }
        this.userId = userId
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
        // 기록이 둘 이상이면 새로 쓴 뒤 모두 지우므로 전부 이어받는다.
        val existingLog = parseCleanerRunLog(existingEntries.joinToString("\n") { it.memo })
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
            // 뒤쪽을 못 읽은 것도 조회 실패다: "기록 없음"으로 보면 새로 쓰고, 다음번에 진짜 누적 기록을 옛 기록으로 지운다.
            if (html.isNullOrBlank()) return null
            // 끝을 넘은 쪽은 `location.replace("?p=1")`만 온다.
            if (page > 1 && GALLOG_PAST_END_SCRIPT.containsMatchIn(html)) break
            // 앞쪽에 링크가 있던 쪽인데 글이 하나도 없으면 방명록이 아닌 답이다.
            if (page > 1 && "data-headnum" !in html) return null

            val doc = Jsoup.parse(html)
            // 로그인이 풀리면 비공개 갤로그의 기록이 안 보여 "기록 없음"으로 읽힌다.
            if (gallogLoggedOut(doc)) return null
            // 1쪽이 방명록 화면이 아니면(점검 안내 등) 조회 실패다. 글이 없는 방명록에는 #gb_comments가 없다.
            if (page == 1 && doc.selectFirst("#gb_comments, .gallog_empty, .cmt_write_box") == null) return null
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
        requestGuestbookDelete(targetUserId, headnum)?.let { (code, _) -> code in 200..299 } == true

    /** 디엠: 방명록 글 하나를 지운다. 디시가 거절하면 false, 답을 못 받았으면 null. */
    override suspend fun deleteDmPost(owner: String, headnum: String): Boolean? {
        GallogWork.blockedLeftMillis()?.let { throw GallogBlockedException(it) }
        val (code, text) = requestGuestbookDelete(owner, headnum) ?: return null
        return when (judgeGuestbookWriteResponse(code, text)) {
            GuestbookSendResult.Sent -> true
            is GuestbookSendResult.Failed -> false
            is GuestbookSendResult.Unknown -> null
        }
    }

    /** 답의 상태 번호와 본문. 못 보냈으면 null. */
    private suspend fun requestGuestbookDelete(targetUserId: String, headnum: String): Pair<Int, String>? =
        withContext(Dispatchers.IO) {
            val phpSessId = cookieManager.cookieStore.cookies
                .find { it.name == "PHPSESSID" }
                ?.value.orEmpty()
            val ciT = ciToken().orEmpty()
            if (ciT.isBlank() || headnum.isBlank()) return@withContext null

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
            try {
                execute(request).use { response -> response.code to response.body.string() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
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

    /** 같은 달이 여러 번 나오면(기록이 둘 이상) 큰 수를 쓴다: 옛 기록을 다 품은 새 기록이 있을 때 더하면 두 번 센다. */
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
        }.groupBy({ it.first }, { it.second })
            .mapValues { (_, counts) -> CleanerRunLogCount(counts.maxOf { it.postCount }, counts.maxOf { it.commentCount }) }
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
    val headings = doc.select("#container h2").map { it.text() }
    return UserInfo(nickname = nickname, article_num = gallogHeadingCount(headings, "게시물"), comment_num = gallogHeadingCount(headings, "댓글"), userId = userId)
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
        ?: UserInfo(nickname = "", article_num = "", comment_num = "", userId = userId)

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

private data class CleanerRunLogCount(
    val postCount: Int = 0,
    val commentCount: Int = 0
)

private data class CleanerRunLogEntry(
    val headnum: String,
    val memo: String
)

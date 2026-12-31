package com.dccleaner.app.network

import com.dccleaner.app.web.parseHtml
import com.dccleaner.app.dm.DmAccount
import com.dccleaner.app.dm.DmDcconPack
import com.dccleaner.app.dm.DmPage
import com.dccleaner.app.runtime.GallogBlocked
import com.dccleaner.app.model.CollectedPost
import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.GallListResult
import com.dccleaner.app.model.PostDetails
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.runtime.CONFIRM_RESEND_DELAY_MILLIS
import com.dccleaner.app.userposts.todayInKorea
import com.dccleaner.app.web.WebReply
import com.dccleaner.app.web.webCookie
import com.dccleaner.app.web.webCrossRequest
import com.dccleaner.app.web.webEncodeUri
import com.dccleaner.app.web.webGetCross
import com.dccleaner.app.web.webNow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

// 아이폰 사파리(유저스크립트)의 일반 삭제 요청. 앱 Cleaner(jvmMain)와 같은 주소·폼·응답 판정을 갤로그 페이지에서 같은 사이트 요청으로 한다.
// 쿠키(로그인)는 브라우저가 붙인다. 바꾸면 앱 Cleaner와 같이 바꾼다.

/** 디시 갤로그 캡챠 사이트키(앱 Cleaner.DCINSIDE_SITE_KEY와 같음). */
internal const val DCINSIDE_SITE_KEY = "6LcJyr4UAAAAAOy9Q_e9sDWPSHJ_aXus4UnYLfgL"
private const val GALLOG_URL = "https://gallog.dcinside.com"
private const val MAX_ATTEMPT = 5
/** 2Captcha 자바 라이브러리(앱이 씀)의 기본 작업 번호. */
private const val TWOCAPTCHA_SOFT_ID = "4581"

/**
 * 폼 글자(application/x-www-form-urlencoded). 앱 FormBody처럼 이름·값을 넣은 순서대로 잇는다.
 */
internal fun formBody(fields: Map<String, String>): String =
    fields.entries.joinToString("&") { (k, v) -> webEncodeUri(k) + "=" + webEncodeUri(v) }

/**
 * 삭제 요청 폼(앱 Cleaner.deletePost와 같은 칸·순서). [captchaToken]이 있으면 캡챠 칸을 더한다.
 */
internal fun deleteForm(ciT: String, postNo: String, confirmUpfront: Boolean, captchaToken: String?): LinkedHashMap<String, String> =
    linkedMapOf("ci_t" to ciT, "no" to postNo, "service_code" to "undefined").apply {
        if (confirmUpfront) put("del_limit_ok", "1")
        if (!captchaToken.isNullOrEmpty()) put("g-recaptcha-response", captchaToken)
    }

private fun String.isCaptchaText() = contains("captcha") || contains("g-recaptcha") || contains("recaptcha")

/**
 * 웹 판 [CleanerPort]. [get]·[post]는 갤로그 문([WebGallogGate])을 지나고, [crossGet]은 2Captcha(다른 사이트)로 간다.
 * [boardGet]은 글 보기(갤러리 사이트, Userscripts 요청 — 쿠키 없이, 모바일 글 보기로 옮겨 갈 수 있다). 시험은 넷을 가짜로 바꿔 끼운다.
 */
internal class WebCleaner(
    private val userId: String,
    private val get: suspend (String) -> WebReply = { WebGallogGate.get(it) },
    private val post: suspend (String, String) -> WebReply = { url, form -> WebGallogGate.post(url, form) },
    private val crossGet: suspend (String) -> WebReply = ::webGetCross,
    // 앱과 같은 PC 글 보기를 받게 PC 브라우저 이름을 싣는다(갤창랭킹과 같음). 그래도 모바일로 옮겨 가면 모바일 칸을 읽되 403은 못 읽음.
    private val boardGet: suspend (String) -> WebReply = { webCrossRequest("GET", it, mapOf("User-Agent" to com.dccleaner.app.ranking.GalleryRankingCrawler.USER_AGENT)) },
    private val cookie: (String) -> String? = ::webCookie,
    private val today: () -> LocalDate = ::todayInKorea,
    private val retryDelayMillis: Long = 10_000L,
    private val twoCaptchaPollMillis: Long = 10_000L,
    private val twoCaptchaTimeoutSeconds: Long = 180L,
    private val nowSeconds: () -> Long = { (webNow() / 1000).toLong() },
    /** 방명록 쓰기·지우기(갤로그 문, [referrer]는 앱이 보내는 Referer와 같은 그 사람 방명록 주소). */
    private val postFrom: suspend (url: String, form: String, referrer: String) -> WebReply =
        { url, form, referrer -> WebGallogGate.post(url, form, referrer, unspaced = url.endsWith("/guestbook_ajax/write")) },
    /** 가동 기록 확인을 다시 읽기 전 쉬는 시간(앱과 같음). */
    private val runLogRecheckMillis: Long = 1_500L,
    /** 이번 달(한국 시간) 연·월. */
    private val thisMonth: () -> Pair<Int, Int> = { today().let { it.year to it.month.ordinal + 1 } }
,
    /** 게시판 사이트에 보내기(디시콘 목록). */
    private val boardPost: suspend (String, String) -> WebReply = { url, form ->
        webCrossRequest("POST", url, mapOf("Accept" to "*/*", "X-Requested-With" to "XMLHttpRequest", "Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8"), form)
    }
) : CleanerPort, DmAccount {
    private val postList = ArrayDeque<String>()
    private val postUrlMap = mutableMapOf<String, String>()
    private val postDcconMap = mutableMapOf<String, Boolean>()
    private val postTextMap = mutableMapOf<String, String>()
    private val postDateMap = mutableMapOf<String, LocalDate>()
    private val postGalleryNameMap = mutableMapOf<String, String>()
    private var twocaptchaKey = ""
    /** 마지막 2Captcha 풀기 실패 때 받은 답(잔액·키 문제를 가린다). */
    private var lastTwoCaptchaReply: String? = null

    /** 디시 시계 − 기기 시계(앱 Cleaner와 같음). 갤로그 응답마다 다시 재고, Date 머리가 없으면 그대로 둔다. */
    private var clockOffset = 0L
    private fun noteClock(reply: WebReply) { reply.clockOffset?.let { clockOffset = it } }
    /** 오늘(한국 시간, UTC+9). 기기 시계가 틀리면 디시 시계로 맞춘다. */
    private fun dcToday(): LocalDate = if (clockOffset == 0L) today() else
        LocalDate.fromEpochDays((nowSeconds() + clockOffset / 1000 + 9 * 3600).floorDiv(86_400L).toInt())

    override fun getPostListSize(): Int = postList.size
    override fun getFirstPost(): String? = postList.firstOrNull()
    override fun removeFirstPost() {
        if (postList.isEmpty()) return
        val postNo = postList.removeFirst()
        postUrlMap.remove(postNo); postDcconMap.remove(postNo); postTextMap.remove(postNo)
        postDateMap.remove(postNo); postGalleryNameMap.remove(postNo)
    }
    override fun clearPostData() {
        postList.clear(); postUrlMap.clear(); postDcconMap.clear(); postTextMap.clear(); postDateMap.clear(); postGalleryNameMap.clear()
    }
    override fun exportCollectedPosts(postNumbers: List<String>): List<CollectedPost> = postNumbers.map { postNo ->
        CollectedPost(postNo = postNo, postUrl = postUrlMap[postNo], isDccon = postDcconMap[postNo] ?: false,
            text = postTextMap[postNo] ?: "", date = postDateMap[postNo]?.toString(), galleryName = postGalleryNameMap[postNo])
    }
    override fun importCollectedPosts(posts: List<CollectedPost>) {
        clearPostData()
        posts.forEach { post ->
            postList.addLast(post.postNo)
            post.postUrl?.let { postUrlMap[post.postNo] = it }
            postDcconMap[post.postNo] = post.isDccon
            postTextMap[post.postNo] = post.text
            post.galleryName?.let { postGalleryNameMap[post.postNo] = it }
            post.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { postDateMap[post.postNo] = it }
        }
    }
    override fun getPostUrl(postNo: String): String? = postUrlMap[postNo]
    override fun isPostDccon(postNo: String): Boolean = postDcconMap[postNo] ?: false
    override fun getPostText(postNo: String): String = postTextMap[postNo] ?: ""
    override fun getPostGalleryName(postNo: String): String? = postGalleryNameMap[postNo]
    override fun getUserId(): String = userId
    override fun getPostAgeDays(postNo: String): Long? = postDateMap[postNo]?.daysUntil(dcToday())?.toLong()

    override fun has2CaptchaKey(): Boolean = twocaptchaKey.isNotBlank()
    override fun restore2CaptchaKey(key: String) { twocaptchaKey = key }

    override suspend fun deletePost(postNo: String, postType: String, solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult =
        deletePost(postNo, postType, solveCaptcha, deleteQuestionPosts, retryOnFailure = true)

    override suspend fun deletePostOnce(postNo: String, postType: String, deleteQuestionPosts: Boolean): DeleteResult =
        deletePost(postNo, postType, solveCaptcha = false, deleteQuestionPosts = deleteQuestionPosts, retryOnFailure = false)

    /** 앱 Cleaner.deletePost와 같은 흐름·판정. [retryOnFailure]가 false면 실패 뒤 10초 재시도를 하지 않는다. */
    private suspend fun deletePost(
        postNo: String, postType: String, solveCaptcha: Boolean, deleteQuestionPosts: Boolean, retryOnFailure: Boolean
    ): DeleteResult {
        try {
            val confirmUpfront = deleteQuestionPosts && postType == "posting"
            val token = if (solveCaptcha) solveCaptcha("$GALLOG_URL/$userId/$postType") else null
            // 토큰 없이 보내지 않는다(앱 Cleaner와 같음). 잔액·키 문제면 엔진이 이 작업에서 2Captcha를 끈다.
            if (solveCaptcha && token.isNullOrEmpty())
                return DeleteResult.Error(if (twoCaptchaAccountProblem(lastTwoCaptchaReply)) CAPTCHA_ACCOUNT_PROBLEM else CAPTCHA_TOKEN_MISSING)
            val formData = deleteForm(cookie("ci_c") ?: "", postNo, confirmUpfront, token)
            var data: JsonObject? = null
            var needsConfirmationFallback = confirmUpfront
            for (attempt in 0 until MAX_ATTEMPT) {
                try {
                    val reply = post("$GALLOG_URL/$userId/ajax/log_list_ajax/delete", formBody(formData)).also(::noteClock)
                    if (reply.status == 0) throw Exception(reply.text)
                    val responseText = reply.text
                    if (reply.status == 200 && responseText.isBlank()) return DeleteResult.Excluded("삭제 응답이 비어 있음")
                    if (responseText.isCaptchaText()) return DeleteResult.Error("captcha required")
                    // JSON 대신 로그인 페이지가 오면(로그인 풀림) 다시 보내도 같다.
                    if ("sign.dcinside.com/login" in responseText) return DeleteResult.Error("로그인 필요")
                    if (reply.status in 200..299) {
                        try {
                            data = Json.parseToJsonElement(responseText).jsonObject
                            val result = data["result"]?.jsonPrimitive?.content
                            val msg = data["msg"]?.jsonPrimitive?.content
                            val isAlreadyDeleted = result == "fail" && msg == "글 번호가 올바르지 않습니다."
                            if (needsConfirmationFallback && result != "success" && !isAlreadyDeleted) {
                                needsConfirmationFallback = false
                                formData.remove("del_limit_ok")
                                // 확인 단계는 글마다 이 두 번뿐이라 재시도를 안 하는 deletePostOnce도 여기서 끝난다(앱과 같음).
                                delay(CONFIRM_RESEND_DELAY_MILLIS)
                                continue
                            }
                            if (result == "confirm") {
                                if (deleteQuestionPosts && "del_limit_ok" !in formData) {
                                    formData["del_limit_ok"] = "1"
                                    delay(CONFIRM_RESEND_DELAY_MILLIS)
                                    continue
                                }
                                return DeleteResult.Excluded(msg.orEmpty(), restricted = postType == "posting", confirm = true)
                            }
                            if (!msg.isNullOrBlank() && msg.isCaptchaText()) return DeleteResult.Error("captcha required")
                            if (result != "success" && msg?.contains("로그인") == true) return DeleteResult.Error(data.toString())
                            if (result == "success" || isAlreadyDeleted) break
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // JSON이 아니면 다시 보낸다(앱과 같음).
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // 연결 오류: 다시 보낸다(앱과 같음).
                }
                if (!retryOnFailure) break
                if (attempt < MAX_ATTEMPT - 1) delay(retryDelayMillis)
            }
            data?.let { json ->
                val result = json["result"]?.jsonPrimitive?.content
                val msg = json["msg"]?.jsonPrimitive?.content
                return if (result == "success" || result == "fail" && msg == "글 번호가 올바르지 않습니다.") DeleteResult.Success(emptyMap())
                    else DeleteResult.Error(json.toString())
            }
            return DeleteResult.Failed
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return DeleteResult.Failed
        }
    }

    /**
     * 2Captcha(옛 API)로 디시 캡챠를 푼다. 앱이 쓰는 2Captcha 자바 라이브러리와 같은 값·순서: in.php로 보내고
     * 10초마다 res.php를 180초까지 본다. 사파리 허용(header_acao=1) 때문에 GET으로 보낸다. 못 풀면 null.
     */
    internal suspend fun solveCaptcha(pageUrl: String): String? {
        lastTwoCaptchaReply = null
        val key = twocaptchaKey.takeIf(String::isNotBlank) ?: return null
        try {
            val sent = crossGet("https://2captcha.com/in.php?" + formBody(linkedMapOf(
                "key" to key, "method" to "userrecaptcha", "googlekey" to DCINSIDE_SITE_KEY, "pageurl" to pageUrl,
                "invisible" to "1", "action" to "verify", "json" to "0", "soft_id" to TWOCAPTCHA_SOFT_ID, "header_acao" to "1"
            )))
            val id = twoCaptchaRequestId(sent) ?: run { lastTwoCaptchaReply = sent.text; return null }
            val startedAt = nowSeconds()
            while (true) {
                if (nowSeconds() - startedAt < twoCaptchaTimeoutSeconds) delay(twoCaptchaPollMillis) else return null
                val reply = crossGet("https://2captcha.com/res.php?" + formBody(linkedMapOf(
                    "key" to key, "action" to "get", "id" to id, "json" to "0", "header_acao" to "1"
                )))
                when (val step = twoCaptchaResult(reply)) {
                    TwoCaptchaPoll.Waiting -> continue
                    TwoCaptchaPoll.Failed -> { lastTwoCaptchaReply = reply.text; return null }
                    is TwoCaptchaPoll.Solved -> return step.token
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
    }

    /** 2Captcha 키 확인(앱 Cleaner.check2CaptchaKey와 같은 주소·판정). 맞으면 true, 틀리면 false, 모르면 null. */
    suspend fun check2CaptchaKey(key: String): Boolean? = try {
        val reply = crossGet("https://2captcha.com/in.php?key=" + webEncodeUri(key) + "&header_acao=1")
        if (reply.status == 0) null else twoCaptchaKeyCheckResult(reply.status, reply.text)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    override suspend fun getPageCount(gno: String, postType: String): Int = try {
        val reply = get("/$userId/$postType/index?" + (if (gno.isNotEmpty()) "cno=$gno&" else "") + "p=1")
        when {
            reply.status == 403 -> PAGE_COUNT_BLOCKED
            reply.status !in 200..299 -> -1
            else -> parseGallogPageCount(reply.text, gno)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        -1
    }

    override suspend fun getPostList(gno: String, postType: String, page: Int, cachePostData: Boolean): PostListResult =
        readList(gno, postType, page, cachePostData).result

    override suspend fun readPostList(gno: String, postType: String, page: Int): GallogListRead = readList(gno, postType, page, true)

    private suspend fun readList(gno: String, postType: String, page: Int, cachePostData: Boolean): GallogListRead = try {
        val reply = get("/$userId/$postType/index?" + (if (gno.isNotEmpty()) "cno=$gno&" else "") + "p=$page").also(::noteClock)
        when {
            reply.status == 403 -> GallogListRead(PostListResult.Blocked, "403")
            reply.status !in 200..299 -> GallogListRead(PostListResult.Failed, "HTTP ${reply.status}")
            else -> parseGallogListPage(reply.text, postType, today = dcToday(), gno = gno).also { read ->
                val result = read.result
                if (cachePostData && result is PostListResult.Success) result.collectedPosts.forEach { post ->
                    post.postUrl?.takeIf(String::isNotEmpty)?.let { postUrlMap[post.postNo] = it }
                    postDcconMap[post.postNo] = post.isDccon
                    postTextMap[post.postNo] = post.text
                    post.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.let { postDateMap[post.postNo] = it }
                    post.galleryName?.let { postGalleryNameMap[post.postNo] = it }
                }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // 갤로그 문이 막힘으로 보내지 않은 것도 여기로 온다(앱은 Blocked, 엔진은 막힘이면 다시 받지 않고 멈춘다).
        if (WebGallogGate.blockedLeftMillis() != null) GallogListRead(PostListResult.Blocked, "갤로그 막힘", gallogBlocked = true)
        else GallogListRead(PostListResult.Failed, "통신 오류")
    }

    // 글 보기(앱 Cleaner와 같은 주소·판정). 요청 간격은 엔진이 앱과 같이 둔다. 연결이 안 되면(status 0) 못 읽음.
    private suspend fun boardPage(url: String): WebReply =
        CommentListPace.boardPages.whenOpen(blank = { CommentListPace.blankPage(it.status, it.text) }) { boardGet(url) }
            ?: throw BoardBlockedException()

    override suspend fun getPostDetails(postUrl: String): PostDetails? = try {
        boardPage(postUrl).let { parsePostDetailsPage(it.status, it.text) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: BoardBlockedException) {
        throw e
    } catch (_: Exception) {
        null
    }

    override suspend fun getPostWriterUid(postUrl: String): String? = try {
        boardPage(postUrl).let { parsePostWriterUid(it.status, it.text, userId) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: BoardBlockedException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** 방명록 쓰기(앱 Cleaner.writeGuestbook과 같은 주소·폼·판정). 연결 오류는 확인 못 함. */
    suspend fun writeGuestbook(targetUserId: String, content: String, secret: Boolean = false): GuestbookSendResult = try {
        val reply = postFrom("$GALLOG_URL/$targetUserId/ajax/guestbook_ajax/write",
            formBody(guestbookWriteForm(cookie("ci_c").orEmpty(), content, secret)), "$GALLOG_URL/$targetUserId/guestbook")
        // 앱과 같다: 막혔는지 갤로그 첫 화면으로 보고, 막혔으면 갤로그 문이 닫혀 보내기가 기다린다.
        if (reply.status == 200 && reply.text.isBlank()) try { get("$GALLOG_URL/") } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        if (reply.status == 0) GuestbookSendResult.Unknown() else judgeGuestbookWriteResponse(reply.status, reply.text)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        GuestbookSendResult.Unknown()
    }

    // 디엠(앱 Cleaner의 readDmPage·writeDmMemo·deleteDmPost·myDccons와 같은 주소·판정). 풀린 로그인은 여기서 다시 하지 못한다.
    override suspend fun readDmPage(owner: String, page: Int): DmPage? = try {
        get("/$owner/guestbook" + if (page == 1) "" else "?p=$page").takeIf { it.status in 200..299 }?.let { parseDmPage(it.text, page) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (e is GallogBlocked) throw e
        null
    }

    override suspend fun writeDmMemo(owner: String, memo: String): GuestbookSendResult {
        throwIfBlocked()
        return writeGuestbook(owner, memo, secret = true).also { if (it is GuestbookSendResult.Unknown) throwIfBlocked() }
    }

    override suspend fun deleteDmPost(owner: String, headnum: String): Boolean? {
        throwIfBlocked()
        val reply = requestGuestbookDelete(owner, headnum)?.takeIf { it.status != 0 } ?: return null
        return when (judgeGuestbookWriteResponse(reply.status, reply.text)) {
            GuestbookSendResult.Sent -> true
            is GuestbookSendResult.Failed -> false
            is GuestbookSendResult.Unknown -> null
        }
    }

    private fun throwIfBlocked() { if (WebGallogGate.blockedLeftMillis() != null) throw WebGallogBlocked() }

    override suspend fun myDccons(): List<DmDcconPack>? = dcconList("icon", ::parseMyDccons)
    override suspend fun recentDccons(): List<String>? = dcconList("recent", ::parseRecentDccons)
    private suspend fun <T> dcconList(target: String, parse: (String) -> T?): T? = try {
        boardPost("https://gall.dcinside.com/dccon/lists", formBody(linkedMapOf("ci_t" to cookie("ci_c").orEmpty(), "target" to target, "page" to "0")))
            .takeIf { it.status in 200..299 }?.let { parse(it.text) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** 앱 Cleaner.recordCleanerRunGuestbookLog와 같은 흐름: 지난 기록에 더해 새로 쓰고, 올라간 것을 확인한 뒤 지난 기록을 지운다. */
    override suspend fun recordCleanerRunGuestbookLog(deletedPosts: Int, deletedComments: Int, onProgress: (String) -> Unit): Boolean {
        val targetUserId = userId
        if (targetUserId.isBlank()) return false
        if (deletedPosts <= 0 && deletedComments <= 0) return true

        onProgress("🔎 기존 방명록 가동 기록 확인 중")
        val existingEntries = loadRunLogEntries(targetUserId) ?: run {
            onProgress("⚠️ 기존 방명록 가동 기록 조회 실패")
            return false
        }
        onProgress("📌 기존 가동 기록 ${existingEntries.size}개 파악")
        val (year, month) = thisMonth()
        val newLogText = nextRunLogText(existingEntries.joinToString("\n") { it.memo }, year, month, deletedPosts, deletedComments)
        onProgress("📤 방명록 가동 기록 작성 요청 전송 중")
        if (writeGuestbook(targetUserId, newLogText) != GuestbookSendResult.Sent) {
            onProgress("⚠️ 방명록 가동 기록 작성 요청 실패")
            return false
        }
        onProgress("✅ 방명록 가동 기록 작성 요청 전송 완료")

        onProgress("🔎 방명록 등록 확인 중")
        val newLogSignature = normalizeRunLogText(newLogText)
        val existingHeadnums = existingEntries.map { it.headnum }.toSet()
        var logEntries: List<RunLogEntry> = emptyList()
        var newEntry: RunLogEntry? = null
        for (attempt in 0 until 5) {
            if (attempt > 0) delay(runLogRecheckMillis)
            logEntries = loadRunLogEntries(targetUserId) ?: continue
            newEntry = logEntries.firstOrNull { it.headnum !in existingHeadnums }
                ?: logEntries.firstOrNull { normalizeRunLogText(it.memo) == newLogSignature }
            if (newEntry != null) break
        }
        val confirmedNewEntry = newEntry ?: run {
            onProgress("⚠️ 방명록 등록 확인을 못 했지만 작성 요청은 완료됨")
            return true
        }
        onProgress("✅ 방명록 등록 확인 완료")

        val oldEntries = logEntries.filter { it.headnum in existingHeadnums && it.headnum != confirmedNewEntry.headnum }
        if (oldEntries.isEmpty()) {
            onProgress("ℹ️ 삭제할 이전 가동 기록 없음")
            return true
        }
        onProgress("🧹 이전 가동 기록 ${oldEntries.size}개 삭제 중")
        val deletedCount = oldEntries.count { deleteGuestbook(targetUserId, it.headnum) }
        if (deletedCount == oldEntries.size) onProgress("✅ 이전 가동 기록 ${deletedCount}개 삭제 완료")
        else onProgress("⚠️ 이전 가동 기록 삭제 일부 실패 ($deletedCount/${oldEntries.size})")
        return true
    }

    /** 방명록 1~5쪽의 내 가동 기록(앱 loadCleanerRunLogEntries와 같음). 한 쪽이라도 못 읽으면 null. */
    private suspend fun loadRunLogEntries(targetUserId: String): List<RunLogEntry>? {
        val entries = mutableListOf<RunLogEntry>()
        for (page in 1..5) {
            val html = try {
                get(if (page == 1) "/$targetUserId/guestbook" else "/$targetUserId/guestbook?p=$page")
                    .takeIf { it.status in 200..299 }?.text
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (html.isNullOrBlank()) return null
            if (page > 1 && GUESTBOOK_PAST_END_SCRIPT.containsMatchIn(html)) break
            if (page > 1 && "data-headnum" !in html) return null
            if (page == 1 && parseHtml(html).querySelector("#gb_comments, .gallog_empty, .cmt_write_box") == null) return null
            val read = parseRunLogPage(html, page, targetUserId)
            entries += read.entries
            if (!read.hasNextPage) break
        }
        return entries
    }

    /** 2xx면 지운 것으로 본다. */
    private suspend fun deleteGuestbook(targetUserId: String, headnum: String): Boolean =
        requestGuestbookDelete(targetUserId, headnum)?.status in 200..299

    /** 앱 Cleaner.requestGuestbookDelete와 같은 폼. ci_t나 번호가 없으면 보내지 않는다(null). */
    private suspend fun requestGuestbookDelete(targetUserId: String, headnum: String): WebReply? {
        val ciT = cookie("ci_c").orEmpty()
        if (ciT.isBlank() || headnum.isBlank()) return null
        return try {
            postFrom("$GALLOG_URL/$targetUserId/ajax/guestbook_ajax/delete",
                formBody(linkedMapOf("ci_t" to ciT, "headnum" to headnum)), "$GALLOG_URL/$targetUserId/guestbook")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** 클리너 탭의 갤러리 고르기 목록(앱 Cleaner.getGallList와 같은 주소·판정). */
    suspend fun getGallList(postType: String): GallListResult = try {
        val reply = get("/$userId/$postType")
        if (reply.status !in 200..299) GallListResult.Blocked else parseGallList(reply.text)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        GallListResult.Blocked
    }

    /** 갤러리 고르기 목록의 종류 표시: 갤로그 [gno] 목록 첫 쪽(앱 Cleaner.lookupGalleryKind와 같은 주소·판정). */
    suspend fun lookupGalleryKind(uid: String, postType: String, gno: String): GalleryKindLookup = try {
        val reply = get("/$uid/$postType/index?cno=$gno")
        if (reply.status in 200..299) parseGalleryKind(reply.text, gno) else GalleryKindLookup.Failed
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        GalleryKindLookup.Failed
    }

    /** 갤로그 첫 화면의 닉네임·글·댓글 수. 못 읽으면 null. */
    suspend fun fetchUserInfo(): UserInfo? = try {
        val reply = get("/$userId")
        if (reply.status !in 200..299) null else parseGallogUserInfo(reply.text, userId)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** 이 탭이 아직 [userId]로 로그인돼 있는지(갤로그 첫 주소가 내 갤로그로 보내는지). 모르면 null. */
    suspend fun checkLoginSession(): Boolean? = try {
        val reply = get("/")
        when {
            reply.status !in 200..299 -> null
            else -> loggedInUidFrom(reply.url, reply.text)?.equals(userId, ignoreCase = true)
                ?: if ("로그인" in reply.text) false else null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }
}

internal sealed class TwoCaptchaPoll {
    object Waiting : TwoCaptchaPoll()
    object Failed : TwoCaptchaPoll()
    class Solved(val token: String) : TwoCaptchaPoll()
}

/** in.php 답에서 작업 번호. 연결 오류·ERROR_·알 수 없는 답이면 null(라이브러리는 예외를 던져 풀기를 그만둔다). */
internal fun twoCaptchaRequestId(reply: WebReply): String? {
    if (reply.status !in 200..299) return null
    val body = reply.text
    if ("ERROR_" in body) return null
    return body.takeIf { it.startsWith("OK|") }?.substring(3)
}

/** res.php 답. 연결 오류(2xx 아님)는 라이브러리처럼 무시하고 다시 본다. */
internal fun twoCaptchaResult(reply: WebReply): TwoCaptchaPoll {
    if (reply.status !in 200..299) return TwoCaptchaPoll.Waiting
    val body = reply.text
    return when {
        "ERROR_" in body -> TwoCaptchaPoll.Failed
        body == "CAPCHA_NOT_READY" -> TwoCaptchaPoll.Waiting
        body.startsWith("OK|") -> TwoCaptchaPoll.Solved(body.substring(3))
        else -> TwoCaptchaPoll.Failed
    }
}

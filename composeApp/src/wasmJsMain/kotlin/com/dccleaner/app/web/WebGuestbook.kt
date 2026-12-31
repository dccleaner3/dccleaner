package com.dccleaner.app.web

import com.dccleaner.app.network.WebGallogGate
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dccleaner.app.network.WebCleaner
import com.dccleaner.app.network.ListSiteBusyException
import com.dccleaner.app.network.extractUserListText
import com.dccleaner.app.network.isListSiteBusy
import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.runtime.GuestbookExecutionRunner
import com.dccleaner.app.runtime.StopTrace
import com.dccleaner.app.runtime.StopTraceSink
import com.dccleaner.app.runtime.usersAfterSend
import com.dccleaner.app.ui.guestbook.GuestbookCacheFilterResult
import com.dccleaner.app.ui.guestbook.filterUnsentUsers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 아이폰 사파리: 더보기 "방명록"(여러 사람에게 보내기). 앱 DesktopApp의 방명록 상태·보내기와 같은 순서·규칙.
// 갤로그 문(WebGallogGate.post)은 막힌 적 있을 때만 한 번에 하나씩 보낸다. 평소 간격·동시 수는 GuestbookExecutionRunner가 정한다(앱과 같음).

/**
 * 이 계정으로 방명록을 보내는 데 성공한 식별코드(앱 GuestbookSentUserCache). 디시 페이지가 못 읽는 Userscripts 저장소에 둔다.
 * [read]는 못 읽으면 던진다(없음과 구분): 못 읽은 채 덧붙여 적으면 지난 기록을 지워 버리므로 그때는 적지 않는다.
 */
internal class WebGuestbookSent(
    private val read: suspend (String) -> String? = com.dccleaner.app.proxy.GmSecureStore::get,
    private val write: suspend (String, String) -> Boolean = ::webSecureSet,
    private val remove: suspend (String) -> Boolean = ::webSecureDelete
) {
    private fun key(senderId: String) = "dcc-guestbook-sent:" + senderId.lowercase()

    /** 못 읽으면 빈 기록(개수 표시용). 거를 때는 [loadOrThrow]: 빈 기록으로 거르면 이미 보낸 사람에게 다시 보낸다. */
    suspend fun load(senderId: String): Set<String> = runCatching { stored(senderId) }.getOrDefault(emptySet())

    /** 못 읽으면 던진다(앱 GuestbookSentUserCache.loadUserIds처럼 보내기 전에 막는다). 취소는 그대로 던진다. */
    suspend fun loadOrThrow(senderId: String): Set<String> = try {
        stored(senderId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw IllegalStateException("보낸 기록을 확인하지 못했어요", e)
    }

    private suspend fun stored(senderId: String): Set<String> =
        if (senderId.isBlank()) emptySet() else read(key(senderId)).orEmpty().lines().map { it.trim() }.filter { it.isNotBlank() }.toHashSet()

    /** 적었으면 true. 못 읽거나 못 적으면 false(부른 쪽이 남겨 두었다가 다시 적는다). */
    suspend fun append(senderId: String, userIds: Collection<String>): Boolean {
        if (senderId.isBlank() || userIds.isEmpty()) return true
        val all = (runCatching { stored(senderId) }.getOrElse { return false }) + userIds.map { it.trim() }.filter { it.isNotBlank() }
        return runCatching { write(key(senderId), all.joinToString("\n", postfix = "\n")) }.getOrDefault(false)
    }

    suspend fun clear(senderId: String): Boolean = senderId.isBlank() || remove(key(senderId))
}

/** 방명록 탭·진행 창이 보는 상태와 보내기. 화면(WebCleanerApp)이 DccleanerScreenState·Actions에 그대로 넘긴다. */
internal class WebGuestbook(
    private val scope: CoroutineScope,
    private val sent: WebGuestbookSent = WebGuestbookSent(),
    /** 페이지가 닫혀 멈춘 보내기의 표시(앱 안드로이드 guestbook_stop_trace). 시작할 때 남기고 끝까지 갔거나 그만두면 지운다. */
    private val traces: StopTraceSink? = null
) {
    var userListText by mutableStateOf("")
    var messageText by mutableStateOf("")
    var secret by mutableStateOf(false)
    var showConfirmDialog by mutableStateOf(false)
    var showProgressDialog by mutableStateOf(false)
    var isSending by mutableStateOf(false)
    var progressDone by mutableIntStateOf(0)
    var progressTotal by mutableIntStateOf(0)
    var successCount by mutableIntStateOf(0)
    var failCount by mutableIntStateOf(0)
    var failedIds by mutableStateOf(emptyList<String>())
    var failReasons by mutableStateOf(emptyMap<String, Int>())
    var autoStopReason by mutableStateOf<String?>(null)
    var cachedUserCount by mutableIntStateOf(0)
    private var stopRequested = false

    /** Userscripts 저장소를 쓸 수 있을 때만 "이미 보낸 사람 빼기"를 보인다(못 쓰면 기록이 남지 않는다). */
    val cacheEnabled: Boolean get() = webHasGm()

    suspend fun refreshCachedCount(senderId: String?) {
        if (!isSending) cachedUserCount = if (senderId.isNullOrBlank()) 0 else sent.load(senderId).size
    }

    suspend fun filterCached(senderId: String, userIds: List<String>): GuestbookCacheFilterResult {
        return filterUnsentUsers(userIds, sent.loadOrThrow(senderId))
    }

    suspend fun clearCached(senderId: String): Boolean = sent.clear(senderId).also { if (it) cachedUserCount = 0 }

    fun stop() { stopRequested = true }

    /** 앱 DesktopApp onStartGuestbookSend와 같다. [currentId]가 보내는 사람과 달라지면(로그인이 풀림) 멈춘다. */
    fun start(cleaner: WebCleaner, ids: List<String>, message: String, secret: Boolean, currentId: () -> String?) {
        showProgressDialog = true
        stopRequested = false
        scope.launch {
            val senderId = cleaner.getUserId()
            // 앱 GuestbookSentRecorder와 같다: 적지 못한 사람은 남겨 두었다가 다음 성공 때·끝날 때 다시 적는다.
            val unsaved = ArrayList<String>()
            suspend fun flush() = withContext(NonCancellable) { if (unsaved.isNotEmpty() && sent.append(senderId, unsaved)) unsaved.clear() }
            try {
                isSending = true
                if (senderId.isNotBlank()) traces?.save(StopTrace(senderId, currentTimeMillis()))
                val result = GuestbookExecutionRunner.run(
                    userIds = ids,
                    message = message,
                    send = { id, text -> cleaner.writeGuestbook(id, text, secret) },
                    checkOpen = { WebGallogGate.checkOpen() },
                    connected = { cleaner.fetchUserInfo() != null },
                    loginAlive = cleaner::checkLoginSession,
                    onResult = { userId, success ->
                        // 디시가 성공이라고 답한 사람만 바로 적는다(탭이 닫혀도 남게).
                        if (success && senderId.isNotBlank()) { unsaved += userId; flush() }
                    },
                    shouldStop = { stopRequested || currentId() != senderId }
                ) { progress ->
                    if (currentId() != senderId) return@run
                    progressDone = progress.done
                    progressTotal = progress.total
                    successCount = progress.successCount
                    failCount = progress.failCount
                    failedIds = progress.failedIds
                    failReasons = progress.failReasons
                    autoStopReason = progress.autoStopReason
                }
                traces?.save(null)
                val sameAccount = currentId() == senderId
                if (sameAccount) usersAfterSend(result)?.let { userListText = it }
                if (sameAccount) showProgressDialog = true
            } finally {
                flush()
                isSending = false
            }
        }
    }
}

/** 받는 사람 명단 링크 읽기(앱 GuestbookUserListFetcher.fetch와 같은 검사·말). 다른 사이트라 Userscripts 요청으로 받는다. */
internal suspend fun fetchGuestbookUserList(
    url: String,
    // User-Agent는 앱 GuestbookUserListFetcher.USER_AGENT와 같은 이름(명단 사이트가 같은 손님으로 본다).
    request: suspend (String) -> WebReply = {
        webCrossRequest("GET", it, mapOf("Accept" to "text/plain,text/html,*/*", "User-Agent" to "DCCleaner"))
    }
): String {
    val trimmed = url.trim()
    val scheme = trimmed.substringBefore("://", "").lowercase()
    require(scheme == "https" || scheme == "http") { "http 또는 https 링크만 사용할 수 있어요." }
    val reply = request(trimmed)
    if (reply.status == 0) error("유저 리스트를 불러오지 못했어요.")
    if (isListSiteBusy(reply.status)) throw ListSiteBusyException(reply.status)
    if (reply.status !in 200..299) error("유저 리스트를 불러오지 못했어요. (${reply.status})")
    return extractUserListText(reply.text).takeIf { it.isNotBlank() } ?: error("링크에서 유저 ID를 찾지 못했어요.")
}

package com.dccleaner.app.web

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.model.DeleteConditions
import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.model.DeleteTaskProgress
import com.dccleaner.app.model.DeleteTaskStartValidator
import com.dccleaner.app.model.GallListResult
import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.model.conditionLines
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.model.retryTask
import com.dccleaner.app.network.WebCleaner
import com.dccleaner.app.network.WebGalleryKinds
import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.proxy.GmSecureStore
import com.dccleaner.app.proxy.WebClipboard
import com.dccleaner.app.proxy.WebProxyCleanerBackend
import com.dccleaner.app.proxy.WebProxyCleanerStorage
import com.dccleaner.app.proxy.WebUriHandler
import com.dccleaner.app.ui.proxy.ProxyCleanerController
import com.dccleaner.app.recap.webLoggedInUid
import com.dccleaner.app.runtime.DccleanerTaskController
import com.dccleaner.app.runtime.StopTrace
import com.dccleaner.app.runtime.stopTraceSupersededByFast
import com.dccleaner.app.runtime.WebScreen
import com.dccleaner.app.runtime.validateDeletionRegex
import com.dccleaner.app.ui.cleaner.GalleryListReload
import com.dccleaner.app.ui.cleaner.LocalGalleryListReload
import com.dccleaner.app.ui.cleaner.twoCaptchaKeyAfterCheck
import com.dccleaner.app.ui.cleaner.twoCaptchaKeyForTask
import com.dccleaner.app.ui.cleaner.twoCaptchaRecheckDue
import com.dccleaner.app.recap.WebGallogGate
import com.dccleaner.app.runtime.WebKeptPosts
import com.dccleaner.app.runtime.decodeWebRestricted
import com.dccleaner.app.runtime.encodeWebRestricted
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image
import com.dccleaner.app.ui.recap.MyRecapContent
import com.dccleaner.app.ui.screen.DccleanerScreenActions
import com.dccleaner.app.ui.screen.DccleanerScreenContent
import com.dccleaner.app.ui.screen.DccleanerScreenState
import com.dccleaner.app.runtime.KeepGuestbookDraft
import com.dccleaner.app.ui.screen.LocalScreenFeatures
import com.dccleaner.app.ui.screen.RECAP_TAB
import com.dccleaner.app.ui.screen.ScreenFeatures
import com.dccleaner.app.ui.theme.DccleanerTheme
import kotlinx.browser.document
import kotlinx.browser.window
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.w3c.dom.HTMLElement

// 아이폰 사파리(유저스크립트): 앱의 클리너 화면(일반 삭제)과 리캡을 같은 코드로 갤로그 페이지 위에 띄운다.
// 지울 대상·삭제 조건·고른 갤러리(계정별)·멈춤 표시·2Captcha 키는 디시 페이지가 못 읽는 Userscripts 저장소에 남긴다(권한 모드가 아니면 이번 실행만).

/** 지금 보는 갤로그의 식별코드(주소 첫 칸). */
internal fun pageUid(): String? = com.dccleaner.app.recap.normalizeGallogUid(window.location.href)

/** 종류마다 따로 정하는 갤러리·날짜 조건·최근부터 삭제(편집 중이 아닌 종류 보관용, 앱 DesktopApp과 같음). */
private data class TypeSettings(
    val selection: List<String>,
    val dateFilterEnabled: Boolean,
    val deleteNewestFirst: Boolean,
    val minPostAgeDaysToDelete: String,
    val dateRecentOnly: Boolean
)

/**
 * 디시 로그인 화면(아이폰에 맞는 모바일 로그인)으로 간다. 로그인하면 이 갤로그로 돌아와 로더가 [tab]을 연다(리캡이면 바로 만든다).
 * [confirmFirst]면 페이지를 떠나기 전에 묻는다(리캡 처음 화면의 링크가 "만들기 중단" 버튼과 같은 자리라).
 */
internal fun goLogin(tab: String, confirmFirst: Boolean) {
    if (confirmFirst && !webConfirm("디시 로그인 화면으로 가요. 로그인하면 내 갤로그에서 리캡을 바로 만들어요.")) return
    webMarkLoginReturn(pageUid().orEmpty(), tab = tab)
    webGo("https://msign.dcinside.com/login?r_url=" + webEncodeUri(window.location.href.substringBefore('#')))
}

/** 앱 로그아웃처럼 만들던 갤창랭킹·찾던 글·리캡과 그 결과(이 사이트 저장소), 방명록 초안을 지운다. */
internal fun clearAccountResults() {
    com.dccleaner.app.ui.ranking.clearGalleryRanking()
    com.dccleaner.app.ui.userposts.clearUserPostSearch()
    com.dccleaner.app.ui.recap.clearMyRecap()
    com.dccleaner.app.runtime.GuestbookDrafts.clearAll()
}

private const val HELP_URL = "https://dccleaner3.github.io/dccleaner/help"
/** 삭제 제한 말머리 질문 저장분(Userscripts 저장소). */
private const val RESTRICTED_PENDING_KEY = "dcc-restricted-pending"

/**
 * [me]: 이 탭에서 로그인한 식별코드(없으면 로그인 안 함). [recapAutoStart]: 리캡 "로그인하고 만들기"로 로그인하고 돌아왔다.
 * [loginNotice]: 페이지는 로그인했는데 갤로그가 막혀 확인하지 못한 까닭("제목 · 할 일"). 있으면 로그인 버튼 대신 이걸 보인다.
 */
@Composable
internal fun WebCleanerApp(me: String?, recapAutoStart: Boolean, openTab: Int, loginNotice: String? = null) {
    var darkTheme by remember { mutableStateOf(webDarkTheme()) }
    val uiColors = remember(darkTheme) { dccleanerUiColors(darkTheme = darkTheme) }
    // 사파리 위 상태 표시줄·앱 칸 바탕도 앱 테마 바탕으로(닫으면 로더가 되돌린다).
    LaunchedEffect(darkTheme) { webApplyTheme(darkTheme) }
    val coroutine = rememberCoroutineScope()
    var recordGuestbookLog by remember { mutableStateOf(webGuestbookLog()) }
    // 페이지가 닫혀(탭 닫기·다른 페이지로 이동) 멈춘 일반 삭제·방명록 보내기의 표시(앱과 같음). 열 때 한 번 읽어 클리너 탭에 한 줄로 알린다.
    val stopTraces = remember { WebStopTraceStore(DELETE_STOP_TRACE_KEY) }
    val guestbookTraces = remember { WebStopTraceStore(GUESTBOOK_STOP_TRACE_KEY) }
    var stopTrace by remember { mutableStateOf<StopTrace?>(null) }
    // 열 때 다른 탭이 이 표시로 지우는 중이었다(최근에 살아 있다고 적음): 줄을 "다른 탭에서 삭제 중"으로 바꾸고 시작을 막는다.
    var stopTraceInOtherTab by remember { mutableStateOf(false) }
    var guestbookStopTrace by remember { mutableStateOf<StopTrace?>(null) }
    LaunchedEffect(Unit) {
        val stored = stopTraces.read()
        stopTrace = stored?.trace
        stopTraceInOtherTab = deletingInOtherTab(stored, null, currentTimeMillis(), me)
    }
    val guestbook = remember { WebGuestbook(coroutine, traces = guestbookTraces) }
    // 방명록 멈춤 줄: 다른 탭이 보내는 중이면 미루고, 그 탭의 살아 있음이 끊기면(멈췄거나 닫힘) 다시 읽어 띄운다(삭제 줄과 같음).
    LaunchedEffect(Unit) {
        var stored = guestbookTraces.read()
        while (!guestbook.isSending && stored != null && shownGuestbookStopTrace(stored, currentTimeMillis()) == null) {
            delay(otherTabRecheckInMs(stored, currentTimeMillis()))
            stored = guestbookTraces.read()
        }
        if (!guestbook.isSending) guestbookStopTrace = shownGuestbookStopTrace(stored, currentTimeMillis())
    }
    // 다른 탭의 살아 있음이 30초 넘게 끊기면(그 탭이 멈췄거나 닫힘) 다시 읽어 "지난 삭제가 멈췄어요 · 다시 시작"으로 바꾼다.
    LaunchedEffect(stopTraceInOtherTab) {
        while (stopTraceInOtherTab) {
            val stored = stopTraces.read()
            if (!deletingInOtherTab(stored, stopTraces.last, currentTimeMillis(), me)) {
                if (stopTrace != null) stopTrace = stored?.trace
                stopTraceInOtherTab = false
            } else delay(otherTabRecheckInMs(stored!!, currentTimeMillis()))
        }
    }
    LaunchedEffect(guestbook.isSending) {
        if (!guestbook.isSending) return@LaunchedEffect
        guestbookStopTrace = null
        // 보내는 동안 "살아 있음"을 적어 다른 탭이 이 표시를 멈춘 것으로 띄우지 않게 한다.
        while (true) { delay(TRACE_BEAT_MS); guestbookTraces.beat() }
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val cleaner = remember(me) { me?.let { WebCleaner(it) } }
    val controller = remember { DccleanerTaskController(stopTrace = stopTraces) }
    /** 앱 로그아웃처럼 결과를 지우고 디시 로그아웃으로 간다. 방명록 멈춤 표시는 지운다(안드로이드 stopForLogout과 같음, 삭제 중엔 로그아웃을 막는다). */
    fun logout() {
        coroutine.launch {
            guestbookTraces.clear()
            clearAccountResults()
            webGo("https://sign.dcinside.com/logout?s_url=" + webEncodeUri(window.location.href.substringBefore('#')))
        }
    }
    LaunchedEffect(cleaner) { cleaner?.let(controller::setCleaner) }
    // 삭제 제한 말머리 질문을 Userscripts 저장소에 남겨 다시 열면 되살린다(앱 restricted_pending.json과 같음, 작업 id를 같이 둔다).
    // 조건으로 남긴 글 기억도 이때 읽어 둔다(엔진은 바로 묻는다).
    LaunchedEffect(controller) {
        launch { runCatching { WebKeptPosts.load() } }
        val saved = gmRead { webSecureGet(RESTRICTED_PENDING_KEY) }
        saved.getOrNull()?.let(::decodeWebRestricted)?.let(controller::restoreRestricted)
        // 못 읽었으면 저장분을 모르니 처음(빈) 상태로 덮지 않고, 이 탭에서 바뀐 뒤부터 적는다.
        controller.restrictedSnapshot.drop(if (saved.isFailure) 1 else 0)
            .collect { snapshot -> catchingFailure { webSecureSet(RESTRICTED_PENDING_KEY, encodeWebRestricted(snapshot)) } }
    }
    DisposableEffect(Unit) { onDispose { controller.close() } }
    // 탭을 닫거나 다른 페이지로 가면 "살아 있음"을 지운다(곧바로 다시 연 탭이 30초 동안 "다른 탭에서 삭제 중"으로 막히지 않게).
    DisposableEffect(Unit) {
        val leave: (org.w3c.dom.events.Event) -> Unit = { stopTraces.leave(); guestbookTraces.leave() }
        window.addEventListener("pagehide", leave)
        onDispose { window.removeEventListener("pagehide", leave) }
    }
    // 초고속 삭제·충전: 토큰을 디시 페이지가 못 읽는 Userscripts 저장소에 둘 수 있을 때(권한 모드)만 연다. 아니면 앱 화면에서 입구가 숨는다.
    val proxyCleaner by produceState<ProxyCleanerController?>(null) {
        if (!webHasGm()) return@produceState
        val storage = WebProxyCleanerStorage(GmSecureStore).apply { load() }
        value = ProxyCleanerController(WebProxyCleanerBackend(storage), storage)
    }
    // 같은 계정의 초고속 작업이 돌면 멈춘 일반 삭제를 이어받은 것이라 멈춤 표시를 지운다(앱과 같음).
    LaunchedEffect(proxyCleaner?.hasActiveJob, me, stopTrace) {
        if (stopTraceSupersededByFast(stopTrace, me, proxyCleaner?.hasActiveJob == true)) {
            stopTrace = null
            stopTraces.save(null)
        }
    }

    var loginInfo by remember { mutableStateOf(me?.let { UserInfo(nickname = pageNickname(it), article_num = "", comment_num = "", userId = it) }) }
    var postingGallList by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var commentGallList by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var galleryListLoading by remember { mutableStateOf(false) }
    var selectedGallList by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectionBeforeEmpty by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var deleteType by remember { mutableStateOf("posting") }
    var deleteBoth by remember { mutableStateOf(false) }
    var noDeleteTarget by remember { mutableStateOf(true) }
    var commentFirst by remember { mutableStateOf(true) }
    var otherTypeSettings by remember { mutableStateOf<TypeSettings?>(null) }
    var otherSelectAll by remember { mutableStateOf(true) }
    var dcconOnlyFilterEnabled by remember { mutableStateOf(false) }
    // 글을 열어 보는 조건(추천·댓글·조회 수, 내 글에 단 댓글만). 앱과 같은 기본값.
    var minRecommendToKeep by remember { mutableStateOf("1") }
    var minCommentToKeep by remember { mutableStateOf("1") }
    var minViewToKeep by remember { mutableStateOf("1") }
    var recommendFilterEnabled by remember { mutableStateOf(false) }
    var commentFilterEnabled by remember { mutableStateOf(false) }
    var viewFilterEnabled by remember { mutableStateOf(false) }
    var myPostFilterEnabled by remember { mutableStateOf(false) }
    // 글 제목·댓글 내용 정규식 조건(앱과 같은 판정, re2kt).
    var postContentFilterEnabled by remember { mutableStateOf(false) }
    var postContentRegex by remember { mutableStateOf("") }
    var postContentRegexNegate by remember { mutableStateOf(false) }
    var commentContentFilterEnabled by remember { mutableStateOf(false) }
    var commentContentRegex by remember { mutableStateOf("") }
    var commentContentRegexNegate by remember { mutableStateOf(false) }
    var dateFilterEnabled by remember { mutableStateOf(false) }
    var deleteNewestFirst by remember { mutableStateOf(false) }
    var deleteQuestionPosts by remember { mutableStateOf(false) }
    var minPostAgeDaysToDelete by remember { mutableStateOf("5") }
    var dateRecentOnly by remember { mutableStateOf(false) }
    var twocaptchaKey by remember { mutableStateOf("") }
    var isTwocaptchaValid by remember { mutableStateOf<Boolean?>(null) }
    var isCheckingTwocaptcha by remember { mutableStateOf(false) }
    var twoCaptchaOff by remember { mutableStateOf(false) }
    fun activeTwoCaptchaKey() = twoCaptchaKeyForTask(twocaptchaKey, isTwocaptchaValid, twoCaptchaOff)
    // 저장된 키를 연결 문제로 확인하지 못했으면 그 키와 마지막 확인 시각. 탭으로 돌아올 때 다시 확인한다(앱 PC와 같음).
    var unverifiedTwoCaptchaKey by remember { mutableStateOf<String?>(null) }
    var twoCaptchaCheckedAt by remember { mutableStateOf(0.0) }
    /** 저장된 키를 확인하고 맞으면 Cleaner·도는 삭제에도 넣는다(쓰지 않음이면 빈 키, 그 사이 키를 고쳤으면 버림). */
    suspend fun checkSavedTwoCaptchaKey(c: WebCleaner, key: String) {
        isCheckingTwocaptcha = true
        try {
            val valid = c.check2CaptchaKey(key)
            twoCaptchaCheckedAt = webNow()
            unverifiedTwoCaptchaKey = key.takeIf { valid == null }
            if (twocaptchaKey != key) return
            isTwocaptchaValid = valid
            twoCaptchaKeyAfterCheck(key, twocaptchaKey, valid, twoCaptchaOff)?.let {
                c.restore2CaptchaKey(it)
                controller.useTwoCaptchaKey(it)
            }
        } finally {
            isCheckingTwocaptcha = false
        }
    }
    // 저장해 둔 키를 확인하고 맞으면 삭제에 넣는다(앱 PC가 켤 때 하는 것과 같음). 연결 문제로 못 확인하면 클리너 탭에 "키 확인".
    LaunchedEffect(cleaner) {
        val c = cleaner ?: return@LaunchedEffect
        // 쓰지 않음을 먼저 읽어야 저장된 키를 저절로 켜지 않는다.
        twoCaptchaOff = webTwoCaptchaOff()
        val saved = webLoadTwoCaptchaKey()
        if (saved.isBlank() || twocaptchaKey.isNotBlank()) return@LaunchedEffect
        twocaptchaKey = saved
        checkSavedTwoCaptchaKey(c, saved)
    }
    LaunchedEffect(cleaner) {
        val c = cleaner ?: return@LaunchedEffect
        while (true) {
            webAwaitVisibleAgain()
            if (twoCaptchaRecheckDue(twocaptchaKey, unverifiedTwoCaptchaKey, isTwocaptchaValid, isCheckingTwocaptcha,
                    (webNow() - twoCaptchaCheckedAt).toLong())) checkSavedTwoCaptchaKey(c, twocaptchaKey)
        }
    }
    // 새 버전: 열 때 한 번, 그 뒤엔 탭으로 돌아올 때 1시간이 지났으면 다시(앱과 같음). 다시 확인이 실패하면 앞서 안 값을 둔다.
    var latestVersion by remember { mutableStateOf<String?>(null) }
    var isCheckingVersion by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        var lastAt: Double? = null
        while (true) {
            if (lastAt == null || webNow() - lastAt >= VERSION_RECHECK_MILLIS) {
                lastAt = webNow()
                isCheckingVersion = true
                try { webFetchLatestVersion()?.let { latestVersion = it } } finally { isCheckingVersion = false }
            }
            webAwaitVisibleAgain()
        }
    }

    var selectedTab by remember { mutableIntStateOf(openTab) }
    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var isCheckingDeletionSession by remember { mutableStateOf(false) }
    var deletionSessionCheckJob by remember { mutableStateOf<Job?>(null) }
    var showDeleteProgressDialog by remember { mutableStateOf(false) }
    var showStopDeleteDialog by remember { mutableStateOf(false) }
    // 캡챠를 풀려고 마지막으로 연 새 탭(다음 캡챠 때 닫고 새로 연다).
    var captchaTab by remember { mutableStateOf<org.w3c.dom.Window?>(null) }
    var showErrorDialog by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }
    var runningPhases by remember { mutableStateOf(emptyList<String>()) }
    var deleteLog by remember { mutableStateOf<List<String>>(emptyList()) }
    var userDataRefreshRequest by remember { mutableIntStateOf(if (me != null) 1 else 0) }
    var lastUserDataRefreshAt by remember { mutableStateOf(-1e15) }
    var deleteTaskWasRunning by remember { mutableStateOf(false) }
    var loginExpired by remember { mutableStateOf(false) }
    // 막힘 안내의 남은 분이 바뀌면 아래 기억해 둔 화면 설정에도 보이게.
    val notice by rememberUpdatedState(loginNotice)

    val isDeleting by controller.isDeleting.collectAsState()
    val isCompleted by controller.isCompleted.collectAsState()
    val progress by controller.progress.collectAsState()
    val currentGallery by controller.currentGallery.collectAsState()
    val estimatedTimeLeft by controller.currentGalleryEstimatedTimeLeft.collectAsState()
    val currentDeletionSpeedPerHour by controller.currentDeletionSpeedPerHour.collectAsState()
    val speedSampleCount by controller.speedSampleCount.collectAsState()
    val methodSpeedPerHour by controller.methodSpeedPerHour.collectAsState()
    val nextCaptchaEstimatedTimeLeft by controller.nextCaptchaEstimatedTimeLeft.collectAsState()
    val isTwoCaptchaConfigured by controller.isTwoCaptchaConfigured.collectAsState()
    val serviceTaskLoginId by controller.currentTaskLoginId.collectAsState()
    val serviceDeleteType by controller.currentDeleteType.collectAsState()
    val itemCounts by controller.itemCounts.collectAsState()
    val runResult by controller.runResult.collectAsState()
    val stopReason by controller.stopReason.collectAsState()
    val deletedCount by controller.deletedCount.collectAsState()
    val totalCount by controller.totalCount.collectAsState()
    val controllerDeleteLog by controller.deleteLog.collectAsState()
    val serviceErrorMessage by controller.errorMessage.collectAsState()
    val showCaptchaDialog by controller.showCaptchaDialog.collectAsState()
    val captchaEpisode by controller.captchaEpisode.collectAsState()
    val restrictedPending by controller.restrictedPending.collectAsState()

    /** 이 탭이 지우는 중인데 다른 탭이 같은 저장소에 새 삭제를 시작했으면 이 탭의 삭제를 멈춘다(한 계정은 한 탭에서만). */
    suspend fun yieldIfTakenOver(): Boolean {
        if (!controller.isDeleting.value || !takenOverByOtherTab(stopTraces.read()?.trace, stopTraces.last)) return false
        stopTraces.yieldToOtherTab()
        controller.stopDeletion()
        errorMessage = "다른 탭에서 삭제를 시작해서\n이 탭의 삭제는 멈췄어요"
        showErrorDialog = true
        return true
    }

    // 덮개를 다시 열거나 탭으로 돌아오면 앱으로 돌아온 것처럼 캡챠 대기 중인 삭제를 바로 다시 지워 본다.
    LaunchedEffect(Unit) { while (true) { webAwaitShownAgain(); if (!yieldIfTakenOver()) WebScreen.returned() } }
    // 지우는 동안 "살아 있음"을 적어 다른 탭이 시작을 막게 하고, 다른 탭이 새로 시작했으면(이 탭이 뒤에 멈춰 있던 사이) 이 탭이 물러난다.
    LaunchedEffect(isDeleting) {
        if (!isDeleting) return@LaunchedEffect
        while (true) {
            // 시작 표시가 저장소에 닿은 뒤에 본다.
            delay(TRACE_BEAT_MS)
            if (yieldIfTakenOver()) break
            stopTraces.beat()
        }
    }
    // 사파리는 화면이 꺼지면 탭을 멈춘다: 지우는 동안 화면을 켜 둔다(사람이 캡챠를 풀기를 기다리는 동안은 놓는다, 앱 웨이크락과 같음).
    // 잡았는지(거절·미지원이면 진행 카드 경고 줄이 화면도 켜 두라고 한다). 잡는 결과는 비동기로 와서 잠깐씩 다시 본다.
    var awakeOk by remember { mutableStateOf(webAwakeOk()) }
    // X로 닫아 둔 채 돌고 있으면 갤로그 위 버튼이 그걸 알린다(끝나면 원래 글자).
    LaunchedEffect(isDeleting, guestbook.isSending) {
        webSetOpenLabel(when {
            isDeleting -> "삭제 중 · 다시 열기"
            guestbook.isSending -> "방명록 중 · 다시 열기"
            else -> null
        })
    }
    LaunchedEffect(isDeleting && !showCaptchaDialog) {
        if (!(isDeleting && !showCaptchaDialog)) return@LaunchedEffect
        val hold = webHoldAwake()
        try { awaitCancellation() } finally { hold.close() }
    }
    // 화면 켜 두기는 삭제·방명록·갤창랭킹·리캡·글 찾기가 각자 잡는다. 어느 쪽이 거절당해도 모든 화면의 경고 줄이 같이 바뀌게 늘 다시 본다(값 하나 읽기라 가볍다).
    LaunchedEffect(Unit) { while (true) { awakeOk = webAwakeOk(); delay(1_000) } }
    // 방명록을 보내는 동안도 화면을 켜 둔다(앱 안드로이드는 서비스로 붙잡는다).
    LaunchedEffect(guestbook.isSending) {
        if (!guestbook.isSending) return@LaunchedEffect
        val hold = webHoldAwake()
        try { awaitCancellation() } finally { hold.close() }
    }
    KeepGuestbookDraft(loginInfo?.userId, guestbook.userListText, guestbook.messageText) {
        guestbook.userListText = it.users
        guestbook.messageText = it.message
    }
    LaunchedEffect(loginInfo?.userId, guestbook.isSending) { guestbook.refreshCachedCount(loginInfo?.userId) }
    // 다 보낸 뒤 내 정보를 다시 읽는다(앱과 같음).
    var guestbookWasSending by remember { mutableStateOf(false) }
    LaunchedEffect(guestbook.isSending) {
        if (guestbookWasSending && !guestbook.isSending) userDataRefreshRequest++
        guestbookWasSending = guestbook.isSending
    }

    fun gallListOf(type: String) = if (type == "posting") postingGallList else commentGallList
    fun otherTypeOf(type: String) = if (type == "posting") "comment" else "posting"
    fun settingsOf(type: String): TypeSettings =
        if (type == deleteType) TypeSettings(selectedGallList, dateFilterEnabled, deleteNewestFirst, minPostAgeDaysToDelete, dateRecentOnly)
        else otherTypeSettings?.let { if (otherSelectAll) it.copy(selection = gallListOf(type).keys.toList()) else it }
            ?: TypeSettings(gallListOf(type).keys.toList(), dateFilterEnabled, deleteNewestFirst, minPostAgeDaysToDelete, dateRecentOnly)
    fun phaseOf(type: String): DeletePhase = settingsOf(type).let {
        val gallList = gallListOf(type)
        DeletePhase(
            deleteType = type,
            selectedGalleries = it.selection,
            galleryMap = DeleteTaskStartValidator.selectedGalleryMap(DeleteTaskStartValidator.retainAvailableSelection(it.selection, gallList), gallList),
            dateFilterEnabled = it.dateFilterEnabled,
            deleteNewestFirst = it.deleteNewestFirst,
            minPostAgeDaysToDelete = if (it.dateFilterEnabled) it.minPostAgeDaysToDelete.toIntOrNull() ?: 5 else -1,
            dateRecentOnly = it.dateFilterEnabled && it.dateRecentOnly
        )
    }
    fun switchEditedType(type: String) {
        if (deleteType == type) return
        val next = settingsOf(type)
        otherTypeSettings = settingsOf(deleteType)
        otherSelectAll = false
        deleteType = type
        selectedGallList = next.selection
        dateFilterEnabled = next.dateFilterEnabled
        deleteNewestFirst = next.deleteNewestFirst
        minPostAgeDaysToDelete = next.minPostAgeDaysToDelete
        dateRecentOnly = next.dateRecentOnly
    }
    fun applyDeleteConditions(c: DeleteConditions) {
        minRecommendToKeep = c.minRecommendToKeep
        minCommentToKeep = c.minCommentToKeep
        minViewToKeep = c.minViewToKeep
        recommendFilterEnabled = c.recommendFilterEnabled
        commentFilterEnabled = c.commentFilterEnabled
        viewFilterEnabled = c.viewFilterEnabled
        postContentFilterEnabled = c.postContentFilterEnabled
        postContentRegex = c.postContentRegex
        postContentRegexNegate = c.postContentRegexNegate
        myPostFilterEnabled = c.myPostFilterEnabled
        dcconOnlyFilterEnabled = c.dcconOnlyFilterEnabled
        commentContentFilterEnabled = c.commentContentFilterEnabled
        commentContentRegex = c.commentContentRegex
        commentContentRegexNegate = c.commentContentRegexNegate
        dateFilterEnabled = c.dateFilterEnabled
        deleteNewestFirst = c.deleteNewestFirst
        minPostAgeDaysToDelete = c.minPostAgeDaysToDelete
        dateRecentOnly = c.dateRecentOnly
    }
    // 지난번 지울 대상·순서·삭제 조건을 되살린다(앱 PC·안드로이드가 켤 때 읽는 것과 같음). 다 읽기 전엔 저장하지 않고 갤러리 목록도 받지 않는다.
    val cleanerSettings = remember { WebCleanerSettings() }
    var cleanerSettingsLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val targets = cleanerSettings.deleteTargets()
        commentFirst = cleanerSettings.commentFirst()
        deleteType = editedTypeOf(targets)
        deleteBoth = targets.size == 2
        noDeleteTarget = targets.isEmpty()
        val saved = cleanerSettings.conditions().editing(deleteType)
        applyDeleteConditions(saved)
        // 다른 종류는 갤러리 전체로 두되 날짜 조건·최근부터는 지난번 값(목록을 받으면 저장한 선택을 되살린다).
        otherTypeSettings = TypeSettings(emptyList(), saved.otherDateFilterEnabled, saved.otherDeleteNewestFirst,
            saved.otherMinPostAgeDaysToDelete, saved.otherDateRecentOnly)
        otherSelectAll = true
        cleanerSettingsLoaded = true
    }
    val otherType = otherTypeOf(deleteType)
    val deleteConditions = DeleteConditions(
        minRecommendToKeep = minRecommendToKeep, minCommentToKeep = minCommentToKeep, minViewToKeep = minViewToKeep,
        recommendFilterEnabled = recommendFilterEnabled, commentFilterEnabled = commentFilterEnabled, viewFilterEnabled = viewFilterEnabled,
        myPostFilterEnabled = myPostFilterEnabled,
        postContentFilterEnabled = postContentFilterEnabled, postContentRegex = postContentRegex, postContentRegexNegate = postContentRegexNegate,
        commentContentFilterEnabled = commentContentFilterEnabled, commentContentRegex = commentContentRegex,
        commentContentRegexNegate = commentContentRegexNegate,
        dcconOnlyFilterEnabled = dcconOnlyFilterEnabled, dateFilterEnabled = dateFilterEnabled, deleteNewestFirst = deleteNewestFirst,
        minPostAgeDaysToDelete = minPostAgeDaysToDelete,
        otherDateFilterEnabled = settingsOf(otherType).dateFilterEnabled,
        otherDeleteNewestFirst = settingsOf(otherType).deleteNewestFirst,
        otherMinPostAgeDaysToDelete = settingsOf(otherType).minPostAgeDaysToDelete,
        editedType = deleteType, dateRecentOnly = dateRecentOnly, otherDateRecentOnly = settingsOf(otherType).dateRecentOnly
    )
    LaunchedEffect(deleteConditions, cleanerSettingsLoaded) {
        if (!cleanerSettingsLoaded) return@LaunchedEffect
        delay(300)
        cleanerSettings.saveConditions(deleteConditions)
    }
    // 고른 갤러리를 계정·종류별로 남겨 다음에 열 때 되살린다(앱과 같음). 목록을 못 받은 종류는 건드리지 않는다.
    val postingSelection = settingsOf("posting").selection
    val commentSelection = settingsOf("comment").selection
    LaunchedEffect(loginInfo?.userId, postingSelection, commentSelection, postingGallList, commentGallList, galleryListLoading, cleanerSettingsLoaded) {
        // 목록을 새로 받는 중에는 한 종류만 받아 선택이 아직 비어 있을 수 있다. 다 받은 뒤에 남긴다.
        if (galleryListLoading || !cleanerSettingsLoaded) return@LaunchedEffect
        val loginId = cleaner?.getUserId()?.takeIf { loginInfo != null && it.isNotBlank() } ?: return@LaunchedEffect
        val toSave = mapOf("posting" to postingSelection, "comment" to commentSelection)
            .filterKeys { gallListOf(it).isNotEmpty() }
            .mapValues { (type, selection) -> DeleteTaskStartValidator.selectionToSave(selection, gallListOf(type)) }
        delay(300)
        toSave.forEach { (type, selection) -> cleanerSettings.saveGallerySelection(loginId, type, selection) }
    }

    /** 로그인이 풀렸다: 로그인 안내로 돌아간다(다시 로그인하면 이 탭이 새로 열린다). */
    fun sessionExpired() {
        loginInfo = null
        WebGalleryKinds.shared.filler.stop()
        postingGallList = emptyMap(); commentGallList = emptyMap(); selectedGallList = emptyList()
        selectionBeforeEmpty = emptyMap(); otherSelectAll = true
        showDeleteProgressDialog = false
        selectedTab = 0
        // 오류 창 대신 로그인 안내 카드에 적는다(앱 로그인 화면의 만료 줄과 같은 자리).
        loginExpired = true
    }

    // 로그인 정보·갤러리 목록(앱의 새로고침과 같은 순서·규칙). 처음 받을 때는 이 계정에서 지난번에 고른 갤러리를 되살린다(없으면 전체).
    LaunchedEffect(userDataRefreshRequest, cleanerSettingsLoaded) {
        val c = cleaner ?: return@LaunchedEffect
        if (userDataRefreshRequest == 0 || loginInfo == null || !cleanerSettingsLoaded) return@LaunchedEffect
        galleryListLoading = true
        try {
            val saved = listOf("posting", "comment").associateWith { cleanerSettings.gallerySelection(c.getUserId(), it) }
            val wasEmpty = mapOf("posting" to postingGallList.isEmpty(), "comment" to commentGallList.isEmpty())
            val previousKeys = mapOf("posting" to postingGallList.keys.toList(), "comment" to commentGallList.keys.toList())
            lastUserDataRefreshAt = webNow()
            // 앱 pickUserInfo와 같다: 못 읽었고 보이던 수도 없으면(처음) 3초 뒤 한 번 더. 막혀서 못 읽었으면 다시 읽지 않는다(수는 "알 수 없음").
            (c.fetchUserInfo() ?: if (loginInfo?.article_num.isNullOrEmpty() && WebGallogGate.blockedLeftMillis() == null) {
                delay(3_000); c.fetchUserInfo()
            } else null)?.let { loginInfo = it }
            for (type in listOf("posting", "comment")) {
                // 로그인 직후 목록을 잠깐 못 받으면(500 등) 빈 목록으로 두지 않고 한 번 더 받는다(앱 로그인과 같음).
                val result = c.getGallList(type).let { if (it is GallListResult.Blocked && wasEmpty.getValue(type)) { delay(2_000); c.getGallList(type) } else it }
                when (result) {
                    GallListResult.SessionExpired -> { sessionExpired(); return@LaunchedEffect }
                    is GallListResult.Success -> {
                        if (type == "posting") postingGallList = result.galleries else commentGallList = result.galleries
                        // 앱 Cleaner.getGallList처럼 모르는 갤러리의 종류(마이너·미니)를 뒤에서 채운다.
                        WebGalleryKinds.shared.onGalleryList(c.getUserId(), type, result.galleries.keys, c::lookupGalleryKind)
                    }
                    GallListResult.Blocked -> Unit
                }
            }
            fun refreshed(type: String, selected: List<String>) = DeleteTaskStartValidator.refreshSelection(
                selected, selectionBeforeEmpty[type], wasEmpty.getValue(type), gallListOf(type), saved.getValue(type), previous = previousKeys.getValue(type)
            )
            val remembered = mutableMapOf<String, List<String>>()
            refreshed(deleteType, selectedGallList).let { selectedGallList = it.selection; it.remembered?.let { r -> remembered[deleteType] = r } }
            if (!otherSelectAll) otherTypeSettings = otherTypeSettings?.let { settings ->
                refreshed(otherType, settings.selection).let { it.remembered?.let { r -> remembered[otherType] = r }; settings.copy(selection = it.selection) }
            } else restoredOtherSelection(saved.getValue(otherType), wasEmpty.getValue(otherType), gallListOf(otherType))?.let {
                otherTypeSettings = settingsOf(otherType).copy(selection = it)
                otherSelectAll = false
            }
            selectionBeforeEmpty = remembered
        } finally {
            galleryListLoading = false
        }
    }

    LaunchedEffect(isDeleting) {
        if (deleteTaskWasRunning && !isDeleting) {
            deleteLog = controllerDeleteLog
            userDataRefreshRequest++
        }
        deleteTaskWasRunning = isDeleting
    }
    // 앱 PC처럼 탭으로 돌아오면(1분에 한 번) 내 정보·갤러리 목록을 다시 받는다: 사파리 밖에서 글·댓글을 썼거나 로그인이 풀렸을 수 있다
    // (목록에서 로그인 풀림을 알아채면 로그인 안내로 간다). 삭제 중·시작 확인 중에는 숫자와 선택을 흔들지 않게 건너뛴다.
    LaunchedEffect(Unit) {
        while (true) {
            webAwaitVisibleAgain()
            if (loginInfo != null && !isDeleting && !showDeleteConfirmDialog && webNow() - lastUserDataRefreshAt >= 60_000) userDataRefreshRequest++
        }
    }
    // 계정 카드 프로필 사진(앱 PC와 같은 주소·2MB 한도). 다른 사이트 그림이라 Userscripts 요청으로 받는다. 못 받으면 기본 그림.
    val profileImage by produceState<ImageBitmap?>(null, loginInfo?.userId) {
        val id = loginInfo?.userId?.takeIf(String::isNotBlank) ?: return@produceState
        value = runCatching {
            webCrossBytes("https://dcimg2.dcinside.co.kr/gallog_upimg.php?mode=profile&gid=${webEncodeUri(id)}&t=${(webNow() / 1000).toLong()}",
                maxBytes = 2 * 1024 * 1024)?.let { Image.makeFromEncoded(it).toComposeImageBitmap() }
        }.getOrNull()
    }
    LaunchedEffect(serviceErrorMessage) {
        serviceErrorMessage?.let {
            errorMessage = it
            showDeleteProgressDialog = false
            showErrorDialog = true
            controller.clearError()
        }
    }
    LaunchedEffect(isCompleted) {
        if (isCompleted) {
            deleteLog = controllerDeleteLog
            if (selectedTab == 0) showDeleteProgressDialog = true
        }
    }

    /**
     * 다른 탭(캡챠를 풀려고 연 탭 등)이 이 계정을 지우는 중이면 알리고 true: 시작하지 않는다(두 탭이 같은 계정을 함께 지우지 않게).
     * 시작 창·못 지운 것 다시 시도·말머리 질문 "삭제"가 모두 이걸 거친다.
     */
    suspend fun blockedByOtherTab(): Boolean {
        // 못 읽으면 한 번 더 읽고, 그래도 모르면 시작하지 않는다(다른 탭이 지우는 중일 수 있다).
        val stored = stopTraces.readChecked().let { if (it.isFailure) stopTraces.readChecked() else it }.getOrElse {
            errorMessage = "다른 탭에서 삭제 중인지 확인하지 못했어요\n새로고침한 뒤 다시 시도해 주세요"
            showErrorDialog = true
            return true
        }
        if (!deletingInOtherTab(stored, stopTraces.last, currentTimeMillis(), me)) return false
        errorMessage = "다른 탭에서 삭제 중이에요\n그 탭에서 끝나거나 멈춘 뒤 다시 시도해 주세요"
        showErrorDialog = true
        return true
    }

    fun openStartDeletionDialog() {
        val c = cleaner ?: return
        if (noDeleteTarget) {
            errorMessage = "지울 것(게시글·댓글)을 먼저 골라 주세요."
            showErrorDialog = true
            return
        }
        // 글+댓글인데 한쪽에 쓴 게 없으면 그 종류는 빼고 시작한다(막지 않는다).
        val types = DeleteTaskStartValidator.typesToDelete(
            if (deleteBoth) listOf("comment", "posting") else listOf(deleteType), ::gallListOf, loginInfo)
        for (type in types) {
            val selection = settingsOf(type).selection
            if (selection.isEmpty()) {
                errorMessage = if (deleteBoth) "${if (type == "posting") "게시글" else "댓글"}을 지울 갤러리를 먼저 골라 주세요." else "삭제할 갤러리를 먼저 골라 주세요."
                showErrorDialog = true
                return
            }
            if (!DeleteTaskStartValidator.hasCompleteGalleryMap(selection, gallListOf(type))) {
                errorMessage = "갤러리 목록을 불러온 뒤 다시 시도해 주세요."
                showErrorDialog = true
                return
            }
        }
        try {
            postContentRegex.validateDeletionRegex("posting" in types && postContentFilterEnabled, "글 제목")
            commentContentRegex.validateDeletionRegex("comment" in types && commentContentFilterEnabled, "댓글 내용")
        } catch (e: IllegalArgumentException) {
            errorMessage = e.message ?: "삭제 조건을 확인해 주세요."
            showErrorDialog = true
            return
        }
        showDeleteConfirmDialog = true
        isCheckingDeletionSession = true
        deletionSessionCheckJob = coroutine.launch {
            if (blockedByOtherTab()) {
                showDeleteConfirmDialog = false
                isCheckingDeletionSession = false
                return@launch
            }
            when (c.checkLoginSession()) {
                false -> {
                    showDeleteConfirmDialog = false
                    isCheckingDeletionSession = false
                    sessionExpired()
                }
                null -> {
                    showDeleteConfirmDialog = false
                    isCheckingDeletionSession = false
                    errorMessage = "로그인 상태를 확인하지 못했어요.\n잠시 후 다시 시도해 주세요."
                    showErrorDialog = true
                }
                true -> isCheckingDeletionSession = false
            }
        }
    }

    fun startRetryTask(task: DeleteTaskProgress) {
        runningPhases = task.followUp?.let { listOf(task.deleteType, it.deleteType) } ?: emptyList()
        showDeleteProgressDialog = true
        deleteLog = emptyList()
        controller.startTask(task)
    }

    val displayedDeleteLog = controllerDeleteLog.ifEmpty { deleteLog }
    val otherSettings = settingsOf(otherType)
    val state = DccleanerScreenState(
        uiColors = uiColors, isDarkTheme = darkTheme, id = me.orEmpty(), pw = "", loginInfo = loginInfo, profileImage = profileImage,
        saveLogin = false, credentialStorageSupported = false, savedAccounts = emptyList(), isLoggingIn = false, sessionExpired = false,
        deleteUiActive = isDeleting, runningLoginId = serviceTaskLoginId, displayedGallery = currentGallery, displayedProgress = progress,
        displayedDeletedCount = deletedCount, itemCounts = itemCounts, runResult = runResult, stopReason = stopReason,
        displayedTotalCount = totalCount, displayedDeleteLog = displayedDeleteLog, selectedTab = selectedTab, developerMode = false,
        commentCleanerRunning = false, postingGallList = postingGallList, commentGallList = commentGallList, deleteType = deleteType,
        selectedGallList = selectedGallList, twocaptchaKey = twocaptchaKey, isTwocaptchaValid = isTwocaptchaValid,
        isCheckingTwocaptcha = isCheckingTwocaptcha, twoCaptchaOff = twoCaptchaOff,
        minRecommendToKeep = minRecommendToKeep, minCommentToKeep = minCommentToKeep, minViewToKeep = minViewToKeep,
        recommendFilterEnabled = recommendFilterEnabled, commentFilterEnabled = commentFilterEnabled, viewFilterEnabled = viewFilterEnabled,
        postContentFilterEnabled = postContentFilterEnabled, postContentRegex = postContentRegex,
        postContentRegexNegate = postContentRegexNegate, myPostFilterEnabled = myPostFilterEnabled,
        dcconOnlyFilterEnabled = dcconOnlyFilterEnabled, commentContentFilterEnabled = commentContentFilterEnabled,
        commentContentRegex = commentContentRegex, commentContentRegexNegate = commentContentRegexNegate, dateFilterEnabled = dateFilterEnabled, deleteNewestFirst = deleteNewestFirst,
        deleteQuestionPosts = deleteQuestionPosts, minPostAgeDaysToDelete = minPostAgeDaysToDelete, dateRecentOnly = dateRecentOnly,
        recordGuestbookLog = recordGuestbookLog, latestVersion = latestVersion, currentVersion = webScriptVersion(), isCheckingVersion = isCheckingVersion,
        showErrorDialog = showErrorDialog, errorMessage = errorMessage, isCheckingDeletionSession = isCheckingDeletionSession,
        showDeleteConfirmDialog = showDeleteConfirmDialog, activeFilters = deleteConditions.conditionLines(deleteType, deleteQuestionPosts),
        showDeleteProgressDialog = showDeleteProgressDialog, progressDeleteType = serviceDeleteType.ifBlank { deleteType },
        deleteBoth = deleteBoth, noDeleteTarget = noDeleteTarget, commentFirst = commentFirst,
        otherSelectedGallList = otherSettings.selection, otherPhase = phaseOf(otherType),
        otherActiveFilters = deleteConditions.conditionLines(otherType, deleteQuestionPosts), runningPhases = runningPhases,
        isCompleted = isCompleted, isDeleting = isDeleting, estimatedTimeLeft = estimatedTimeLeft,
        currentDeletionSpeedPerHour = currentDeletionSpeedPerHour, speedSampleCount = speedSampleCount, methodSpeedPerHour = methodSpeedPerHour,
        nextCaptchaEstimatedTimeLeft = nextCaptchaEstimatedTimeLeft, isTwoCaptchaConfigured = isTwoCaptchaConfigured,
        showStopDeleteDialog = showStopDeleteDialog, showCaptchaDialog = showCaptchaDialog, captchaEpisode = captchaEpisode,
        accountToDelete = null, showDeleteAccountDialog = false,
        guestbookUserListText = guestbook.userListText, guestbookMessageText = guestbook.messageText,
        guestbookShowConfirmDialog = guestbook.showConfirmDialog, showGuestbookProgressDialog = guestbook.showProgressDialog,
        guestbookIsSending = guestbook.isSending, guestbookProgressDone = guestbook.progressDone, guestbookProgressTotal = guestbook.progressTotal,
        guestbookSuccessCount = guestbook.successCount, guestbookFailCount = guestbook.failCount, guestbookFailedIds = guestbook.failedIds,
        guestbookFailReasons = guestbook.failReasons, guestbookAutoStopReason = guestbook.autoStopReason,
        guestbookCacheEnabled = guestbook.cacheEnabled, guestbookCachedUserCount = guestbook.cachedUserCount, restrictedPending = restrictedPending,
        // 설정·갤러리 목록을 다 받기 전엔 "다시 시작"이 목록 오류를 내므로 줄을 미룬다.
        stopTraceLoginId = shownStopTraceLoginId(stopTrace?.loginId, cleanerSettingsLoaded, galleryListLoading,
            postingGallList.isNotEmpty() || commentGallList.isNotEmpty(), cleanerSettings.readFailed),
        cleanerWarning = if (cleanerSettingsLoaded && cleanerSettings.readFailed) "저장한 조건을 못 읽었어요 · 조건·갤러리를 확인해요" else null,
        guestbookStopTraceLoginId = guestbookStopTrace?.loginId,
        // 다른 탭이 지우는 중이면 그 말만(누르면 시작 창 대신 같은 안내), 아니면 앱과 같은 "지난 삭제가 멈췄어요".
        stopTraceText = if (stopTraceInOtherTab) "다른 탭에서 삭제 중이에요" else null,
        stopTraceActionLabel = if (stopTraceInOtherTab) "" else null
    )

    val page = pageUid()
    val mine = me != null && me.equals(page, ignoreCase = true)
    val features = remember(me, mine, uiColors, awakeOk) {
        ScreenFeatures(
            postDetailConditions = webHasGm(), regexConditions = true, captchaGallogButton = "새 탭에서 갤로그 열기",
            captchaGuide = "새 탭에서 글·댓글 하나를 지운 뒤 돌아와\u00A0주세요", captchaWarning = "이 탭에서 지우면 멈춰요",
            // 댓글 자동 정리는 사파리가 탭을 내리면 멈춰 뺀다(사용자 결정). 갤창랭킹은 게시판 요청(Userscripts 권한)이 있을 때만, 페이지를 열어 둔 동안 돈다.
            commentCleaner = false, galleryRanking = webHasGm(),
            // 제목 줄 오른쪽 "사용법"이 덮개 닫기(X) 밑에 깔리지 않게.
            headerEndInset = 36.dp,
            // 무엇을 닫아도 되는지(X)와 무엇은 두어야 하는지(탭)를 나눠 쓴다. 폰 폭에서는 늘 두 줄이라 " · " 대신 줄을 바꾼다.
            // 사파리는 홈·다른 앱·화면 잠금이면 페이지를 곧 멈춘다(돌아오면 이어진다). 화면 켜 두기를 못 잡았으면 화면도 켜 두라고 한 줄로 합친다.
            // 이 문장은 사파리판에서 페이지가 하는 일(삭제·갤창랭킹·리캡·글 찾기·방명록)에 모두 같은 주황 한 줄로 보인다.
            keepOpenNote = "X로 닫아도 계속돼요", inBrowser = true,
            keepOpenWarning = if (awakeOk) "사파리를 나가거나 화면을 끄면 멈춰요" else "화면이 꺼지거나 사파리를 나가면 멈춰요",
            fastMethodDetail = "캡챠 자동 · 꺼도 계속",
            reloadPage = ::webReload,
            pageDcconImage = { url, description, modifier -> PageDcconImage(url, description, modifier) },
            loginPrompt = { LoginPrompt(uiColors, notice = notice, expired = loginExpired) },
            recapContent = { fit, modifier, requestLogout ->
                MyRecapContent(
                    uiColors = uiColors,
                    nickname = if (mine) loginInfo?.nickname.orEmpty() else "",
                    accountCounts = if (mine) (loginInfo?.article_num?.filter(Char::isDigit)?.toIntOrNull() ?: 0) to
                        (loginInfo?.comment_num?.filter(Char::isDigit)?.toIntOrNull() ?: 0) else 0 to 0,
                    // 더보기 로그아웃과 같은 확인(멈추거나 지워지는 일)을 거친다.
                    onLogout = requestLogout,
                    fitHeight = fit,
                    modifier = modifier,
                    // 내 갤로그가 아니거나 로그인 전이면 지금 보는 갤로그를 로그인 없이(앱의 로그인 전 리캡과 같게).
                    guest = !mine,
                    onLogin = { goLogin("recap", confirmFirst = true) },
                    guestPrefill = if (mine) "" else page.orEmpty(),
                    // 이미 로그인한 채 남의 갤로그면 로그인해도 같은 화면이라 로그인 길을 숨긴다.
                    loginPath = me == null,
                    autoStart = mine && recapAutoStart
                )
            }
        )
    }

    DccleanerTheme(darkTheme = darkTheme) {
        CompositionLocalProvider(
            LocalScreenFeatures provides features,
            LocalClipboardManager provides WebClipboard,
            LocalUriHandler provides WebUriHandler,
            LocalGalleryListReload provides GalleryListReload(
                postCount = loginInfo?.article_num?.filter(Char::isDigit)?.toIntOrNull() ?: 0,
                commentCount = loginInfo?.comment_num?.filter(Char::isDigit)?.toIntOrNull() ?: 0,
                loading = galleryListLoading,
                reload = { userDataRefreshRequest++ }
            )
        ) {
            // 아이패드처럼 넓으면 탭 막대·고정 버튼까지 가운데 한 칸(앱 PC 창과 같은 폰 폭)에 둔다.
            Box(Modifier.fillMaxSize().background(uiColors.background).wrapContentWidth().widthIn(max = 520.dp)) {
                DccleanerScreenContent(
                    state = state,
                    actions = DccleanerScreenActions(
                        onDarkThemeChange = { darkTheme = it; webSaveDarkTheme(it) },
                        onIdChange = {}, onPwChange = {}, onSaveLoginChange = {}, onSavedAccountClick = {}, onDeleteSavedAccountClick = {},
                        onLoginClick = { goLogin("cleaner", confirmFirst = false) },
                        onLogoutClick = ::logout,
                        onStopRunningClick = { showStopDeleteDialog = true },
                        onTabChange = { selectedTab = it },
                        onDeveloperModeToggle = {},
                        onRemoteDeletionFinished = { userDataRefreshRequest++ },
                        onStopForProxyHandOff = { controller.stopForHandOff().also { stopped -> if (stopped) runningPhases = emptyList() } },
                        onStartCommentCleaner = { _, _, _ -> }, onStopCommentCleaner = {},
                        onDeleteTypeChange = ::switchEditedType,
                        onDeleteTargetsChange = { targets ->
                            noDeleteTarget = targets.isEmpty()
                            deleteBoth = targets.size == 2
                            targets.singleOrNull()?.let { if (it != deleteType) switchEditedType(it) }
                            coroutine.launch { cleanerSettings.saveDeleteTargets(targets) }
                        },
                        onCommentFirstChange = {
                            commentFirst = it
                            coroutine.launch { cleanerSettings.saveCommentFirst(it) }
                        },
                        onDismissStopTrace = {
                            stopTrace = null
                            // 다른 탭이 지우는 중인 표시는 그 탭 것이라 줄만 닫는다.
                            if (!stopTraceInOtherTab) stopTraces.save(null)
                        },
                        onDismissGuestbookStopTrace = {
                            guestbookStopTrace = null
                            guestbookTraces.save(null)
                        },
                        onTwocaptchaKeyChange = {
                            twocaptchaKey = it
                            if (it.isBlank()) {
                                cleaner?.restore2CaptchaKey("")
                                controller.useTwoCaptchaKey("")
                                coroutine.launch { webSaveTwoCaptchaKey("") }
                            }
                        },
                        onTwocaptchaValidChange = { isTwocaptchaValid = it },
                        onIsCheckingTwocaptchaChange = { isCheckingTwocaptcha = it },
                        onTwoCaptchaOffChange = { off ->
                            twoCaptchaOff = off
                            coroutine.launch { webSaveTwoCaptchaOff(off) }
                            controller.useTwoCaptchaKey(activeTwoCaptchaKey())
                        },
                        onShowDeleteDialog = ::openStartDeletionDialog,
                        onSelectedGallListChange = { selectedGallList = it },
                        onMinRecommendToKeepChange = { minRecommendToKeep = it }, onMinCommentToKeepChange = { minCommentToKeep = it },
                        onMinViewToKeepChange = { minViewToKeep = it },
                        onRecommendFilterEnabledChange = { recommendFilterEnabled = it }, onCommentFilterEnabledChange = { commentFilterEnabled = it },
                        onViewFilterEnabledChange = { viewFilterEnabled = it },
                        onPostContentFilterEnabledChange = { postContentFilterEnabled = it },
                        onPostContentRegexChange = { postContentRegex = it },
                        onPostContentRegexNegateChange = { postContentRegexNegate = it },
                        onMyPostFilterEnabledChange = { myPostFilterEnabled = it },
                        onDcconOnlyFilterEnabledChange = { dcconOnlyFilterEnabled = it },
                        onCommentContentFilterEnabledChange = { commentContentFilterEnabled = it },
                        onCommentContentRegexChange = { commentContentRegex = it },
                        onCommentContentRegexNegateChange = { commentContentRegexNegate = it },
                        onDateFilterEnabledChange = { dateFilterEnabled = it },
                        onDeleteNewestFirstChange = { deleteNewestFirst = it },
                        onDeleteQuestionPostsChange = { deleteQuestionPosts = it },
                        onResetConditions = { type ->
                            applyDeleteConditions(deleteConditions.resetFor(type))
                            if (type == "posting") deleteQuestionPosts = false
                            // 조건으로 남긴 글 기억도 지워 다음 삭제에서 다시 확인한다(앱과 같음).
                            cleaner?.getUserId()?.takeIf(String::isNotBlank)?.let { owner -> coroutine.launch { WebKeptPosts.forget(owner, type) } }
                        },
                        onMinPostAgeDaysToDeleteChange = { minPostAgeDaysToDelete = it },
                        onDateRecentOnlyChange = { dateRecentOnly = it },
                        onRecordGuestbookLogChange = { recordGuestbookLog = it; webSaveGuestbookLog(it) },
                        onCaptchaSectionPosition = {}, onDeleteOptionsSectionPosition = {}, onFilterOptionsSectionPosition = {},
                        onValidateTwocaptchaKey = { key ->
                            cleaner?.check2CaptchaKey(key).also { valid ->
                                if (valid == true) {
                                    // 키를 새로 확인했으면 쓰려는 것이다(쓰지 않음을 푼다).
                                    if (twoCaptchaOff) { twoCaptchaOff = false; webSaveTwoCaptchaOff(false) }
                                    twoCaptchaKeyAfterCheck(key, twocaptchaKey, true, twoCaptchaOff)?.let {
                                        cleaner?.restore2CaptchaKey(it)
                                        controller.useTwoCaptchaKey(it)
                                    }
                                    // 확인한 키를 Userscripts 저장소에 둔다(다시 열어도 남게).
                                    if (twocaptchaKey == key) webSaveTwoCaptchaKey(key)
                                }
                            }
                        },
                        // 사파리는 누른 순간이 아닌 새 창을 막아 바로 연다. Userscripts가 같은 이름의 스크립트를 다시 설치한다.
                        onOpenUpdate = { window.open(SCRIPT_INSTALL_URL, "_blank") },
                        onDismissError = { showErrorDialog = false },
                        onConfirmStartDeletion = {
                            showDeleteConfirmDialog = false
                            deletionSessionCheckJob = null
                            isCheckingDeletionSession = false
                            val preferredFirst = if (!deleteBoth) deleteType else if (commentFirst) "comment" else "posting"
                            val types = DeleteTaskStartValidator.typesToDelete(
                                if (deleteBoth) listOf(preferredFirst, otherTypeOf(preferredFirst)) else listOf(preferredFirst), ::gallListOf, loginInfo)
                            val firstType = types.first()
                            if (types.any { !DeleteTaskStartValidator.hasCompleteGalleryMap(settingsOf(it).selection, gallListOf(it)) }) {
                                errorMessage = "갤러리 목록을 불러온 뒤 다시 시도해 주세요."
                                showErrorDialog = true
                            } else {
                                val first = phaseOf(firstType)
                                val followUp = types.getOrNull(1)?.let(::phaseOf)
                                runningPhases = if (followUp != null) types else emptyList()
                                showDeleteProgressDialog = true
                                deleteLog = emptyList()
                                // 글을 열어 보는 조건과 정규식은 앱 DesktopApp과 같이 넘긴다.
                                controller.startDeletion(
                                    selectedGalleries = first.selectedGalleries,
                                    deleteType = first.deleteType,
                                    galleryMap = first.galleryMap,
                                    twoCaptchaApiKey = activeTwoCaptchaKey(),
                                    recommendFilterEnabled = recommendFilterEnabled,
                                    commentFilterEnabled = commentFilterEnabled,
                                    viewFilterEnabled = viewFilterEnabled,
                                    dateFilterEnabled = first.dateFilterEnabled,
                                    deleteNewestFirst = first.deleteNewestFirst,
                                    deleteQuestionPosts = deleteQuestionPosts,
                                    minRecommendToKeep = if (recommendFilterEnabled) minRecommendToKeep.toIntOrNull() ?: 1 else -1,
                                    minCommentToKeep = if (commentFilterEnabled) minCommentToKeep.toIntOrNull() ?: 1 else -1,
                                    minViewToKeep = if (viewFilterEnabled) minViewToKeep.toIntOrNull() ?: 1 else -1,
                                    myPostFilterEnabled = myPostFilterEnabled,
                                    dcconOnlyFilterEnabled = dcconOnlyFilterEnabled,
                                    postContentFilterEnabled = postContentFilterEnabled,
                                    commentContentFilterEnabled = commentContentFilterEnabled,
                                    postContentRegex = if (postContentFilterEnabled) postContentRegex else "",
                                    commentRegexFilter = if (commentContentFilterEnabled) commentContentRegex else "",
                                    postContentRegexNegate = postContentFilterEnabled && postContentRegexNegate,
                                    commentContentRegexNegate = commentContentFilterEnabled && commentContentRegexNegate,
                                    minPostAgeDaysToDelete = first.minPostAgeDaysToDelete,
                                    dateRecentOnly = first.dateRecentOnly,
                                    recordGuestbookLog = recordGuestbookLog,
                                    followUp = followUp
                                )
                            }
                        },
                        onDismissStartDeletion = {
                            deletionSessionCheckJob?.cancel()
                            deletionSessionCheckJob = null
                            isCheckingDeletionSession = false
                            showDeleteConfirmDialog = false
                        },
                        onCloseDeleteProgress = { showDeleteProgressDialog = false },
                        onOpenDeleteProgress = { showDeleteProgressDialog = true },
                        onCompleteDeleteProgress = {
                            showDeleteProgressDialog = false
                            runningPhases = emptyList()
                            deleteLog = controllerDeleteLog.ifEmpty { deleteLog }
                        },
                        onStopDeleteRequest = { showStopDeleteDialog = true },
                        onConfirmStopDelete = {
                            showStopDeleteDialog = false
                            controller.stopDeletion()
                        },
                        onDismissStopDelete = { showStopDeleteDialog = false },
                        // 같은 탭에서 지우면 디시 갤로그 스크립트가 페이지를 새로고침해 삭제가 끊긴다: 누른 순간 새 탭으로 연다(덮개는 그대로).
                        // 이 탭으로 돌아오면 바로 다시 지워 보고, 보이는 동안은 10초마다 다시 지워 본다.
                        onOpenGallogForCaptcha = open@{
                            val id = cleaner?.getUserId() ?: me ?: return@open
                            // 앞서 연 캡챠 탭은 닫고 새로 연다(캡챠마다 탭이 쌓이지 않게, 이름 붙인 탭은 참조를 끊으면 다시 못 찾는다). 못 닫으면 그냥 둔다.
                            runCatching { captchaTab?.takeIf { !it.closed }?.close() }
                            val tab = window.open(captchaGallogUrl(id, controller.currentDeleteType.value), "_blank")
                            captchaTab = tab
                            // 새 탭이 이 탭을 건드리지 못하게 이어 둔 참조를 끊는다.
                            if (tab != null) tab.opener = null
                            else window.alert("사파리가 새 탭을 막았어요\n새 탭에서 내 PC 갤로그를 열어 글·댓글 하나를 지운 뒤 이 탭으로 돌아와 주세요\n이 탭의 갤로그에서 지우면 새로고침돼 삭제가 멈춰요")
                        },
                        onRetryFailed = retry@{
                            val task = runResult?.takeIf { it.loginId == cleaner?.getUserId() }?.retryTask(activeTwoCaptchaKey()) ?: return@retry
                            coroutine.launch { if (!controller.isDeleting.value && !blockedByOtherTab()) startRetryTask(task) }
                        },
                        onAnswerRestricted = { gallery, delete -> coroutine.launch answer@{
                            val targets = restrictedPending.filter { gallery == RESTRICTED_ALL_GALLERIES || it.key == gallery }
                            val starts = delete && !controller.isDeleting.value && targets.isNotEmpty()
                            // 다른 탭이 지우는 중이면 답하지 않고 질문을 남긴다(나중에 다시 답할 수 있게).
                            if (starts && blockedByOtherTab()) return@answer
                            // 다른 계정의 질문이었으면 버려지고 false: 저장분 작업을 시작하지 않는다.
                            if (!controller.answerRestricted(gallery, delete)) return@answer
                            if (starts) {
                                runningPhases = emptyList()
                                showDeleteProgressDialog = true
                                deleteLog = emptyList()
                                controller.startDeletion(
                                    selectedGalleries = targets.map { it.key },
                                    deleteType = "posting",
                                    galleryMap = targets.associate { it.key to it.name },
                                    twoCaptchaApiKey = activeTwoCaptchaKey(),
                                    deleteQuestionPosts = true,
                                    recordGuestbookLog = false,
                                    restrictedPostNumbers = targets.flatMap { it.postNumbers }
                                )
                            }
                        } },
                        onOpenAutoCaptchaGuide = { window.open("$HELP_URL#captcha-auto", "_blank") },
                        onConfirmDeleteAccount = {}, onDismissDeleteAccount = {},
                        onGuestbookUserListTextChange = { guestbook.userListText = it },
                        onGuestbookMessageTextChange = { guestbook.messageText = it },
                        onGuestbookShowConfirmDialogChange = { guestbook.showConfirmDialog = it },
                        onCloseGuestbookProgress = { guestbook.showProgressDialog = false },
                        onOpenGuestbookProgress = { guestbook.showProgressDialog = true },
                        onStopGuestbookSend = guestbook::stop,
                        onGuestbookIsSendingChange = { guestbook.isSending = it },
                        onGuestbookProgressDoneChange = { guestbook.progressDone = it },
                        onGuestbookProgressTotalChange = { guestbook.progressTotal = it },
                        onGuestbookSuccessCountChange = { guestbook.successCount = it },
                        onGuestbookFailCountChange = { guestbook.failCount = it },
                        onFilterGuestbookCachedUsers = { guestbook.filterCached(me.orEmpty(), it) },
                        onClearGuestbookCachedUsers = { guestbook.clearCached(me.orEmpty()) },
                        onResolveGuestbookUserList = { fetchGuestbookUserList(it) },
                        onStartGuestbookSend = { ids, message ->
                            cleaner?.let { c -> guestbook.start(c, ids, message, currentId = { loginInfo?.userId }) }
                        }
                    ),
                    snackbarHostState = snackbarHostState,
                    coroutineScope = coroutine,
                    maxContentWidth = 520.dp,
                    proxyCleaner = proxyCleaner
                )
                // 앱 제목 줄 오른쪽 끝: 덮개를 닫고 갤로그 페이지로(지우던 것은 계속된다).
                IconButton(onClick = ::webCloseApp, modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 4.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "닫기", tint = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}


/**
 * 캡챠를 풀려고 새 탭에 열 내 PC 갤로그 목록(삭제 버튼이 있는 곳). 지우던 것이 댓글이면 댓글 목록, 그 밖엔 글 목록.
 * 끝의 #dcc-captcha를 보고 로더가 그 탭엔 "디시클리너" 버튼을 붙이지 않는다(그 탭에서 또 지우기 시작하지 않게).
 */
internal fun captchaGallogUrl(userId: String, deleteType: String): String =
    "https://gallog.dcinside.com/$userId/${if (deleteType == "comment") "comment" else "posting"}#dcc-captcha"

/** 지금 페이지가 그 사람 갤로그면 위 닉네임(첫 화면을 받기 전에 비지 않게). */
private fun pageNickname(uid: String): String =
    if (uid.equals(pageUid(), ignoreCase = true)) (document.querySelector(".galler_info .nick_name") as? HTMLElement)?.textContent?.trim().orEmpty() else ""

/**
 * 로그인 칸 대신: 디시 로그인 화면으로 보낸다(아이디·비밀번호를 받지 않는다).
 * [notice]("제목 · 할 일")가 있으면 이미 로그인한 채 갤로그가 막힌 것이라 로그인 버튼 없이 그 말만, [expired]면 로그인이 풀렸다고 적는다.
 */
@Composable
private fun LoginPrompt(uiColors: UiColors, notice: String?, expired: Boolean) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = uiColors.card), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val title = notice?.substringBefore(" · ") ?: if (expired) "로그인이 풀렸어요" else "디시에 로그인해 주세요"
            Text(title.keepWords(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                color = if (notice == null && expired) uiColors.danger else Color.Unspecified)
            Text(
                (notice?.substringAfter(" · ", "") ?: "로그인하면 이 갤로그로 돌아와요\n아이디·비밀번호는 디시에만 넣어요").keepWords(),
                style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary
            )
            if (notice == null) {
                Spacer(Modifier.height(10.dp))
                Button(onClick = { goLogin("cleaner", confirmFirst = false) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(12.dp)) { Text(if (expired) "다시 로그인" else "디시 로그인") }
            }
        }
    }
}

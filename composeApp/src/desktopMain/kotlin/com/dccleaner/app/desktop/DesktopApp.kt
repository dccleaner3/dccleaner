package com.dccleaner.app.desktop

import com.dccleaner.app.runtime.LOGIN_LOST_STOP_MESSAGE
import com.dccleaner.app.ui.cleaner.twoCaptchaKeyAfterCheck
import com.dccleaner.app.ui.cleaner.twoCaptchaKeyForTask
import com.dccleaner.app.ui.cleaner.twoCaptchaRecheckDue
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.dccleaner.app.ui.screen.backTab
import com.dccleaner.app.dm.DesktopDmCurve
import com.dccleaner.app.dm.DmCenter
import com.dccleaner.app.dm.DmStore
import com.dccleaner.app.dm.LocalDm
import com.dccleaner.app.dm.configure
import com.dccleaner.app.ui.dm.DmNav
import com.dccleaner.app.ui.screen.PublishShownDeleteProgress
import com.dccleaner.app.model.AppUpdateState
import com.dccleaner.app.update.AppUpdateController
import kotlinx.coroutines.delay
import com.dccleaner.app.model.DeleteConditions
import com.dccleaner.app.model.conditionLines
import java.io.File
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.dccleaner.app.ui.cleaner.GalleryListReload
import com.dccleaner.app.runtime.CommentCleanerLog
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.runtime.StopTraceStore
import com.dccleaner.app.runtime.stopTraceSupersededByFast
import com.dccleaner.app.ui.cleaner.LocalGalleryListReload
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.model.DeleteTaskProgress
import com.dccleaner.app.model.DeleteTaskStartValidator
import com.dccleaner.app.model.GallListResult
import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.retryTask
import com.dccleaner.app.model.SavedAccount
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.model.fillCounts
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.runtime.CommentMonitorConfig
import com.dccleaner.app.runtime.runCommentMonitor
import com.dccleaner.app.runtime.storedCommentCheckpoint
import com.dccleaner.app.ui.screen.desktopCommentMonitorStorage
import com.dccleaner.app.ui.screen.loadSavedCommentMonitor
import com.dccleaner.app.ui.screen.refreshSavedTubeom
import com.dccleaner.app.network.CleanerLogSink
import com.dccleaner.app.network.LOGIN_UNREACHABLE_MESSAGE
import com.dccleaner.app.network.GalleryKinds
import com.dccleaner.app.ui.screen.CommentDccons
import com.dccleaner.app.network.GuestbookUserListFetcher
import com.dccleaner.app.platform.DesktopExternalNavigator
import com.dccleaner.app.proxy.SupabaseProxyCleanerBackend
import com.dccleaner.app.runtime.DccleanerTaskController
import com.dccleaner.app.runtime.KeptPosts
import com.dccleaner.app.runtime.CAPTCHA_NOTICE
import com.dccleaner.app.runtime.NoticeScreen
import com.dccleaner.app.runtime.RuntimeNotifier
import com.dccleaner.app.runtime.ScreenInView
import com.dccleaner.app.runtime.CAPTCHA_NOTICE_TITLE
import com.dccleaner.app.runtime.proxyJobFinishedBody
import com.dccleaner.app.runtime.proxyJobFinishedTitle
import com.dccleaner.app.runtime.splitNotice
import com.dccleaner.app.runtime.tabOf
import com.dccleaner.app.ui.dialog.SubpageWork
import com.dccleaner.app.ui.dialog.WorkLossDialog
import com.dccleaner.app.ui.dialog.workLossLines
import com.dccleaner.app.ui.userposts.userPostSearchWork
import com.dccleaner.app.runtime.publishScreensInView
import com.dccleaner.app.runtime.GuestbookExecutionRunner
import com.dccleaner.app.runtime.GuestbookDrafts
import com.dccleaner.app.runtime.KeepGuestbookDraft
import com.dccleaner.app.runtime.usersAfterSend
import com.dccleaner.app.runtime.guestbookResultNotice
import com.dccleaner.app.storage.GuestbookSentRecorder
import com.dccleaner.app.storage.GuestbookSentUserCache
import com.dccleaner.app.runtime.validateDeletionRegex
import com.dccleaner.app.ranking.GalleryRankingRunner
import com.dccleaner.app.ranking.GalleryRankingState
import com.dccleaner.app.ui.ranking.clearGalleryRanking
import com.dccleaner.app.ui.userposts.clearUserPostSearch
import com.dccleaner.app.ui.screen.DccleanerScreenActions
import com.dccleaner.app.ui.screen.DccleanerScreenContent
import com.dccleaner.app.ui.screen.DccleanerScreenState
import com.dccleaner.app.ui.guestbook.filterUnsentUsers
import com.dccleaner.app.ui.proxy.ProxyCleanerController
import com.dccleaner.app.ui.proxy.CHARGE_REMINDER_DELAY_MILLIS
import com.dccleaner.app.ui.proxy.CHARGE_REMINDER_MESSAGE
import com.dccleaner.app.ui.proxy.ChargeStage
import com.dccleaner.app.ui.proxy.shouldRemindCharge
import com.dccleaner.app.platform.FunnelStep
import androidx.compose.ui.platform.LocalWindowInfo
import com.dccleaner.app.ui.theme.DccleanerTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.dccleaner.app.platform.ProxyCleanerBackend
import com.dccleaner.app.runtime.decodeRestrictedSnapshot
import com.dccleaner.app.runtime.sameSession
import com.dccleaner.app.runtime.encodeRestrictedSnapshot
import org.jetbrains.skia.Image
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun DesktopDccleanerApp(
    modifier: Modifier = Modifier,
    /** 창을 맨 앞으로(최소화했으면 되살려서). 트레이 알림을 눌렀을 때 쓴다. */
    onBringToFront: () -> Unit = {},
    /** 창 닫기·종료를 눌렀다. 멈출 일이 없으면 바로 [onExit], 있으면 묻고 취소하면 [onCloseCancelled]. */
    closeRequested: Boolean = false,
    onCloseCancelled: () -> Unit = {},
    onExit: () -> Unit = {},
    credentialStore: DesktopCredentialStore? = remember {
        if (credentialStorageSupported()) runCatching { DesktopCredentialStore() }.getOrNull() else null
    },
    /** 시험이 진짜 서버 대신 넣는다. */
    testProxyBackend: ProxyCleanerBackend? = null
) {
    val gallerySelectionStore = remember { DesktopGallerySelectionStore() }
    // 예전 판이 남긴 이어하기 기록 파일을 지운다(지금 판은 쓰지 않는다).
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { deleteOldTaskRecords() } }
    val themeStore = remember { DesktopThemePreferenceStore() }
    LaunchedEffect(credentialStore) { credentialStore?.let { withContext(Dispatchers.IO) { deleteOldOpenAiKey(it) } } }
    val proxyStorage = remember { DesktopProxyCleanerStorage(credentialStore) }
    val proxyBackend = remember(proxyStorage) { testProxyBackend ?: SupabaseProxyCleanerBackend(proxyStorage) }
    val proxyCleaner = remember(proxyBackend) { ProxyCleanerController(proxyBackend, proxyStorage) }
    DisposableEffect(proxyBackend) { onDispose { (proxyBackend as? SupabaseProxyCleanerBackend)?.close() } }
    val logSink = remember { DesktopFileLogSink() }
    val cleaner = remember {
        GalleryKinds.storeFile = File(DesktopPaths.appDataDir, "gallery_kinds.tsv")
        // 갤창랭킹·반고닉 결과와 방명록 초안(PRIVACY.md).
        com.dccleaner.app.runtime.ResultFiles.dir = File(DesktopPaths.appDataDir, "results")
        com.dccleaner.app.runtime.deleteOldRecapResults()
        KeptPosts.storeFile = File(DesktopPaths.appDataDir, "kept_posts.tsv")
        // 갤로그 막힘(남은 시각·예전 속도로 돌아감)을 앱을 다시 켜도 지킨다.
        GallogWork.storeFile = File(DesktopPaths.appDataDir, "gallog_block.txt")
        Cleaner(logSink = CleanerLogSink { tag, message -> logSink.addLog(tag, message) }).also { CommentDccons.cleaner = it }
    }
    // 트레이 아이콘이 하나만 생기도록 삭제 엔진과 초고속 삭제·충전 알림이 같은 알림기를 쓴다.
    val trayNotifier = remember { DesktopTrayNotifier() }
    // 디엠은 대화 파일을 잠글 키를 둘 운영체제 보안 저장소가 있을 때만 쓴다.
    val dm = remember {
        credentialStore?.let { secrets ->
            DmCenter.configure(DmStore(File(DesktopPaths.appDataDir, "dm"), secrets::dmFileKey), DesktopDmCurve, idleMillis = 60_000L) { bytes ->
                runCatching { javax.imageio.ImageIO.read(bytes.inputStream())?.toComposeImageBitmap() }.getOrNull()
            }
            DmCenter.onNews = { title, chat -> dmNoticeChat = chat; trayNotifier.notify(title, if (DesktopTrayNotifier.clickOpensApp) "눌러서 보기" else "더보기 → 디엠에서 볼 수 있어요", NoticeScreen.DM) }
            DmCenter
        }
    }
    val windowInfo = LocalWindowInfo.current
    // 갤창랭킹은 오래 걸려 창을 내려 두기 쉽다. 만들던 것이 끝났을 때 갤창랭킹 화면을 보고 있지 않으면 알린다(취소는 알리지 않는다).
    LaunchedEffect(Unit) {
        var wasRunning = false
        GalleryRankingRunner.state.collect { state ->
            if (wasRunning && !ScreenInView.showing(NoticeScreen.RANKING)) when (state) {
                // 맥은 알림을 눌러도 앱이 열리지 않아 "눌러서"를 쓰지 않는다.
                is GalleryRankingState.Done -> trayNotifier.notify("갤창랭킹이 완성됐어요",
                    state.result.gallery.name + if (DesktopTrayNotifier.clickOpensApp) " · 눌러서 결과 보기" else "", NoticeScreen.RANKING)
                // 이유 문구가 이미 "갤창랭킹을 만들지 못했어요…"인 때가 있어, 실패는 제목에만 쓴다.
                is GalleryRankingState.Failed -> trayNotifier.notify("갤창랭킹을 만들지 못했어요", state.message.removePrefix("갤창랭킹을 만들지 못했어요. "), NoticeScreen.RANKING)
                else -> Unit
            }
            wasRunning = state is GalleryRankingState.Running
        }
    }
    // 앱이 꺼져 멈춘 일반 삭제의 표시. 켤 때 한 번 읽어 클리너 탭에 한 줄로 알린다.
    val stopTraceStore = remember { StopTraceStore(File(DesktopPaths.appDataDir, "delete_stop_trace")) }
    var stopTrace by remember { mutableStateOf(stopTraceStore.load()) }
    val controller = remember {
        DccleanerTaskController(
            stopTrace = stopTraceStore,
            logSink = logSink,
            // 삭제 완료·캡챠·중단은 클리너 탭이나 삭제 진행 창을 보고 있으면 화면에 이미 나와 알리지 않는다.
            notifier = object : RuntimeNotifier {
                override fun notify(title: String, message: String) {
                    // 캡챠 알림을 누르면 닫아 둔 캡챠 화면까지 연다.
                    val captcha = title == CAPTCHA_NOTICE_TITLE
                    val opens = if (captcha) NoticeScreen.CAPTCHA else NoticeScreen.CLEANER
                    when {
                        !ScreenInView.showing(NoticeScreen.CLEANER) -> trayNotifier.notify(title, message, opens)
                        // 캡챠는 풀어야 삭제가 이어진다. 보고 있다가 풀지 않고 창을 떠나면 그때 알린다.
                        captcha -> ScreenInView.sendWhenHidden(CAPTCHA_NOTICE) { trayNotifier.notify(title, message, opens) }
                    }
                }
            }
        ).also { it.setCleaner(cleaner) }
    }
    // 삭제 제한 말머리 질문을 저장해 두고 앱을 다시 켜면 되살린다(작업 id를 같이 둬 같은 작업을 이어하면 지우지 않는다).
    LaunchedEffect(controller) {
        val file = File(DesktopPaths.appDataDir, "restricted_pending.json")
        withContext(Dispatchers.IO) { runCatching { file.takeIf(File::isFile)?.readText() }.getOrNull() }
            ?.let(::decodeRestrictedSnapshot)?.let(controller::restoreRestricted)
        controller.restrictedSnapshot.collect { snapshot ->
            withContext(Dispatchers.IO) { runCatching { file.parentFile?.mkdirs(); file.writeText(encodeRestrictedSnapshot(snapshot)) } }
        }
    }
    DisposableEffect(Unit) {
        onDispose { controller.close() }
    }

    val coroutine = rememberCoroutineScope()
    // 신청서 확인 전에 닫은 충전 창의 알림 예약 하나와, 이미 알린 신청들(앱을 켜 둔 동안만 기억, 예약도 같이 사라진다).
    var chargeReminder by remember { mutableStateOf<Job?>(null) }
    val remindedCharges = remember { mutableSetOf<String>() }
    val snackbarHostState = remember { SnackbarHostState() }
    val systemDarkTheme = isSystemInDarkTheme()
    // 앱에서 고른 적이 없으면 켜 둔 동안에도 컴퓨터 설정을 따라 바뀐다.
    var isDarkTheme by remember(systemDarkTheme) {
        mutableStateOf(themeStore.getDarkTheme(systemDarkTheme))
    }
    val uiColors = remember(isDarkTheme) { dccleanerUiColors(isDarkTheme) }

    var id by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var loginInfo by remember { mutableStateOf<UserInfo?>(null) }
    // 같은 계정의 초고속 작업이 돌면 멈춘 일반 삭제를 이어받은 것이라 멈춤 표시를 지운다(넘기기 때와 같다).
    LaunchedEffect(proxyCleaner.hasActiveJob, loginInfo?.userId) {
        if (stopTraceSupersededByFast(stopTrace, loginInfo?.userId, proxyCleaner.hasActiveJob)) {
            stopTrace = null
            withContext(Dispatchers.IO) { stopTraceStore.save(null) }
        }
    }
    var saveLogin by remember { mutableStateOf(credentialStore != null) }
    var savedAccounts by remember { mutableStateOf(emptyList<SavedAccount>()) }
    // 로그아웃·만료로 세션을 비울 때마다 는다. 그 전에 보낸 로그인·새로고침의 답을 알아보고 버린다([sameSession]).
    var loginSession by remember { mutableStateOf(0) }
    var isLoggingIn by remember { mutableStateOf(false) }
    var sessionExpired by remember { mutableStateOf(false) }
    var loginJob by remember { mutableStateOf<Job?>(null) }
    var refreshJob by remember { mutableStateOf<Job?>(null) }
    var postingGallList by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var galleryListLoading by remember { mutableStateOf(false) }
    var commentGallList by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var selectedGallList by remember { mutableStateOf<List<String>>(emptyList()) }
    // 종류별로 갤러리 목록이 비기 직전의 선택. 목록이 돌아오면 이것을 되살린다(DeleteTaskStartValidator.refreshSelection).
    var selectionBeforeEmpty by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    var twocaptchaKey by remember { mutableStateOf("") }
    var isTwocaptchaValid by remember { mutableStateOf<Boolean?>(null) }
    var isCheckingTwocaptcha by remember { mutableStateOf(false) }
    // 마지막에 고른 지울 대상. 처음이면 아무것도 안 고른 상태로 시작한다.
    val savedDeleteTargets = remember { themeStore.getDeleteTargets() }
    var deleteType by remember { mutableStateOf(if (savedDeleteTargets == setOf("comment")) "comment" else "posting") }
    var deleteLog by remember { mutableStateOf<List<String>>(emptyList()) }

    // 삭제 조건은 앱을 다시 켜도 남긴다(계정 구분 없이 하나).
    val savedConditions = remember { themeStore.getDeleteConditions().editing(deleteType) }
    var minRecommendToKeep by remember { mutableStateOf(savedConditions.minRecommendToKeep) }
    var minCommentToKeep by remember { mutableStateOf(savedConditions.minCommentToKeep) }
    var minViewToKeep by remember { mutableStateOf(savedConditions.minViewToKeep) }
    var recommendFilterEnabled by remember { mutableStateOf(savedConditions.recommendFilterEnabled) }
    var commentFilterEnabled by remember { mutableStateOf(savedConditions.commentFilterEnabled) }
    var viewFilterEnabled by remember { mutableStateOf(savedConditions.viewFilterEnabled) }
    var postContentFilterEnabled by remember { mutableStateOf(savedConditions.postContentFilterEnabled) }
    var postContentRegex by remember { mutableStateOf(savedConditions.postContentRegex) }
    var postContentRegexNegate by remember { mutableStateOf(savedConditions.postContentRegexNegate) }
    var myPostFilterEnabled by remember { mutableStateOf(savedConditions.myPostFilterEnabled) }
    var dcconOnlyFilterEnabled by remember { mutableStateOf(savedConditions.dcconOnlyFilterEnabled) }
    var commentContentFilterEnabled by remember { mutableStateOf(savedConditions.commentContentFilterEnabled) }
    var commentContentRegex by remember { mutableStateOf(savedConditions.commentContentRegex) }
    var commentContentRegexNegate by remember { mutableStateOf(savedConditions.commentContentRegexNegate) }
    var dateFilterEnabled by remember { mutableStateOf(savedConditions.dateFilterEnabled) }
    var deleteNewestFirst by remember { mutableStateOf(savedConditions.deleteNewestFirst) }
    var deleteQuestionPosts by remember { mutableStateOf(false) }
    // [deleteQuestionPosts]를 고른 계정(마지막으로 로그인한 계정).
    var questionPostsAccount by remember { mutableStateOf("") }
    var minPostAgeDaysToDelete by remember { mutableStateOf(savedConditions.minPostAgeDaysToDelete) }
    var dateRecentOnly by remember { mutableStateOf(savedConditions.dateRecentOnly) }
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

    // 글+댓글 함께 지우기. 위 갤러리·날짜·최근부터 값은 편집 중인 종류 것이고, 다른 종류 것은 otherTypeSettings에 보관한다(null이면 아직 안 건드림).
    var deleteBoth by remember { mutableStateOf(savedDeleteTargets.size == 2) }
    var noDeleteTarget by remember { mutableStateOf(savedDeleteTargets.isEmpty()) }
    var commentFirst by remember { mutableStateOf(themeStore.getDeleteCommentFirst()) }
    var otherTypeSettings by remember {
        mutableStateOf<TypeSettings?>(TypeSettings(emptyList(), savedConditions.otherDateFilterEnabled, savedConditions.otherDeleteNewestFirst, savedConditions.otherMinPostAgeDaysToDelete,
            savedConditions.otherDateRecentOnly))
    }
    // true면 보관값의 갤러리 선택 대신 '그 종류 전체'를 쓴다. 다시 로그인해도 날짜 조건 등은 지키고 선택만 새로 고르게 한다.
    var otherSelectAll by remember { mutableStateOf(true) }
    var runningPhases by remember { mutableStateOf(emptyList<String>()) }
    var recordGuestbookLog by remember {
        mutableStateOf(themeStore.getRecordGuestbookLog())
    }
    // "어떻게 지울까요"에서 일반을 골라 2Captcha 키를 두고 쓰지 않는다.
    var twoCaptchaOff by remember { mutableStateOf(themeStore.getTwoCaptchaOff()) }
    /** 삭제 작업에 넘길 2Captcha 키. 클리너 탭 표시와 같은 기준(확인 성공 + 쓰지 않음 아님), 아니면 빈 키(캡챠를 직접 푼다). */
    fun activeTwoCaptchaKey() = twoCaptchaKeyForTask(twocaptchaKey, isTwocaptchaValid, twoCaptchaOff)
    // 저장된 키를 연결 문제로 확인하지 못했으면 그 키와 마지막 확인 시각. 앱으로 돌아올 때 다시 확인한다.
    var unverifiedTwoCaptchaKey by remember { mutableStateOf<String?>(null) }
    var twoCaptchaCheckedAt by remember { mutableStateOf(0L) }
    /** 저장된 키를 확인하고, 맞으면 Cleaner·도는 삭제에도 넣는다(쓰지 않음이면 빈 키, 그 사이 키를 고쳤으면 버림). */
    suspend fun checkSavedTwoCaptchaKey(key: String) {
        isCheckingTwocaptcha = true
        try {
            val valid = cleaner.check2CaptchaKey(key)
            twoCaptchaCheckedAt = System.currentTimeMillis()
            unverifiedTwoCaptchaKey = key.takeIf { valid == null }
            // 확인하는 사이 키를 고쳤으면 결과를 버린다(새 키는 설정 창에서 확인한다).
            if (twocaptchaKey != key) return
            isTwocaptchaValid = valid
            twoCaptchaKeyAfterCheck(key, twocaptchaKey, valid, twoCaptchaOff)?.let {
                cleaner.restore2CaptchaKey(it)
                controller.useTwoCaptchaKey(it)
            }
        } finally {
            isCheckingTwocaptcha = false
        }
    }
    LaunchedEffect(Unit) {
        ScreenInView.foregroundFlow.collect { foreground ->
            if (foreground && twoCaptchaRecheckDue(twocaptchaKey, unverifiedTwoCaptchaKey, isTwocaptchaValid,
                    isCheckingTwocaptcha, System.currentTimeMillis() - twoCaptchaCheckedAt)) checkSavedTwoCaptchaKey(twocaptchaKey)
        }
    }

    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var isCheckingDeletionSession by remember { mutableStateOf(false) }
    var deletionSessionCheckJob by remember { mutableStateOf<Job?>(null) }
    var showDeleteProgressDialog by remember { mutableStateOf(false) }
    var showStopDeleteDialog by remember { mutableStateOf(false) }
    var showErrorDialog by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var accountToDelete by remember { mutableStateOf<SavedAccount?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var developerMode by remember {
        mutableStateOf(themeStore.getDeveloperMode())
    }
    // 캡챠 알림을 누를 때마다 올린다. 화면이 닫아 둔 캡챠 화면을 다시 연다.
    var captchaOpenRequest by remember { mutableIntStateOf(0) }
    // 마지막으로 트레이로 알린 초고속 삭제 결과의 작업 ID. 그 알림을 누르면 그 작업의 진행 창(결과)을 연다.
    var fastNoticeJobId by remember { mutableStateOf<String?>(null) }
    // 트레이 알림을 누르면 창을 앞으로 가져오고 그 알림의 탭을 연다(안드로이드 알림과 같다).
    DisposableEffect(trayNotifier) {
        trayNotifier.onOpen = { screen ->
            onBringToFront()
            screen?.let { selectedTab = tabOf(it) }
            if (screen == NoticeScreen.CAPTCHA) captchaOpenRequest++
            if (screen == NoticeScreen.DM) DmNav.noticed = dmNoticeChat
            // 초고속 삭제 결과 알림은 그 작업의 진행 창(결과)까지 연다(계정을 바꿨거나 새 작업이면 열지 않는다).
            if (screen == NoticeScreen.FAST_DELETE) fastNoticeJobId?.let(proxyCleaner::requestJobResult)
        }
        onDispose { trayNotifier.onOpen = {} }
    }
    LaunchedEffect(DmNav.invited) { if (DmNav.invited != null) selectedTab = tabOf(NoticeScreen.DM) }
    // 누른 순간 작업을 읽는 중이었거나 아직 이 계정을 읽지 않았으면, 다 읽은 뒤 요청한 결과 창을 연다(안드로이드와 같다).
    LaunchedEffect(proxyCleaner.jobResultRequest, proxyCleaner.accountId, proxyCleaner.isRefreshing,
        proxyCleaner.checkedAccountId, proxyCleaner.job?.id) { proxyCleaner.openRequestedJobResult() }

    var guestbookUserListText by remember { mutableStateOf("") }
    var guestbookMessageText by remember { mutableStateOf("") }
    var guestbookSecret by remember { mutableStateOf(false) }
    var guestbookShowConfirmDialog by remember { mutableStateOf(false) }
    var showGuestbookProgressDialog by remember { mutableStateOf(false) }
    var guestbookIsSending by remember { mutableStateOf(false) }
    var guestbookProgressDone by remember { mutableStateOf(0) }
    var guestbookProgressTotal by remember { mutableStateOf(0) }
    var guestbookSuccessCount by remember { mutableStateOf(0) }
    var guestbookFailCount by remember { mutableStateOf(0) }
    var guestbookFailedIds by remember { mutableStateOf(emptyList<String>()) }
    var guestbookFailReasons by remember { mutableStateOf(emptyMap<String, Int>()) }
    var guestbookAutoStopReason by remember { mutableStateOf<String?>(null) }
    val guestbookSentUserCache = remember {
        GuestbookSentUserCache(File(DesktopPaths.appDataDir, GuestbookSentUserCache.DIRECTORY_NAME))
    }
    var guestbookCachedUserCount by remember { mutableIntStateOf(0) }
    // 그만 보내기: 보내던 요청까지만 마치고 멈춘다.
    val guestbookStopRequested = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    var latestVersion by remember { mutableStateOf<String?>(null) }
    var isCheckingVersion by remember { mutableStateOf(false) }
    var userDataRefreshRequest by remember { mutableIntStateOf(0) }
    var lastUserDataRefreshAt by remember { mutableStateOf(Long.MIN_VALUE / 2) }
    var deleteTaskWasRunning by remember { mutableStateOf(false) }
    var guestbookTaskWasRunning by remember { mutableStateOf(false) }
    // 방명록 명단·메시지를 계정별로 저장하고 앱을 새로 켜면 로그인 뒤 되살린다(안드로이드와 같게).
    val flushGuestbookDraft = KeepGuestbookDraft(loginInfo?.userId, guestbookUserListText, guestbookMessageText, guestbookSecret) {
        guestbookUserListText = it.users
        guestbookMessageText = it.message
        guestbookSecret = it.secret
    }

    LaunchedEffect(loginInfo?.userId) { if (loginInfo != null && dm != null) DmCenter.attach(cleaner) }

    LaunchedEffect(credentialStore) {
        if (credentialStore == null) {
            if (credentialStorageSupported()) {
                snackbarHostState.showSnackbar("운영체제 보안 저장소를 열지 못해 로그인 정보 저장을 사용할 수 없어요.")
            }
            return@LaunchedEffect
        }
        try {
            savedAccounts = withContext(Dispatchers.IO) { credentialStore.getAccounts() }
        } catch (_: Exception) {
            snackbarHostState.showSnackbar("저장된 계정을 읽지 못했어요. 기존 데이터는 그대로 있어요.")
        }
        try {
            val savedKey = withContext(Dispatchers.IO) { credentialStore.getTwoCaptchaKey() }
            if (savedKey.isNotBlank()) {
                twocaptchaKey = savedKey
                // 쓰지 않음이면 확인만 하고 삭제에는 넣지 않는다. 연결 문제로 못 확인하면 클리너 탭에 "키 확인".
                checkSavedTwoCaptchaKey(savedKey)
            }
        } catch (_: Exception) {
            snackbarHostState.showSnackbar("저장된 2Captcha 키를 읽지 못했어요. 기존 데이터는 그대로 있어요.")
        }
    }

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
    // 작업 표시줄(윈도우)·Dock(맥) 진행 막대와 캡챠 때 주의 끌기.
    LaunchedEffect(controller, proxyCleaner) { DesktopTaskbar.follow(controller, proxyCleaner, trayNotifier) }

    fun requestUserDataRefresh() {
        userDataRefreshRequest++
    }

    /** 못 지운 번호만 다시 지우는 작업을 시작한다. */
    fun startRetryTask(task: DeleteTaskProgress) {
        runningPhases = task.followUp?.let { listOf(task.deleteType, it.deleteType) } ?: emptyList()
        showDeleteProgressDialog = true
        deleteLog = emptyList()
        controller.startTask(task)
    }

    fun gallListOf(type: String) = if (type == "posting") postingGallList else commentGallList
    fun otherTypeOf(type: String) = if (type == "posting") "comment" else "posting"

    // 종류별 갤러리·날짜 조건·최근부터 삭제. 안 건드린 다른 종류는 갤러리 전체 + 지금 값 복사로 시작한다.
    fun settingsOf(type: String): TypeSettings =
        if (type == deleteType) TypeSettings(selectedGallList, dateFilterEnabled, deleteNewestFirst, minPostAgeDaysToDelete, dateRecentOnly)
        else otherTypeSettings?.let { if (otherSelectAll) it.copy(selection = gallListOf(type).keys.toList()) else it }
            ?: TypeSettings(gallListOf(type).keys.toList(), dateFilterEnabled, deleteNewestFirst, minPostAgeDaysToDelete, dateRecentOnly)

    // 화면을 그릴 때마다 다른 종류로 부른다. 보관값에 목록에서 사라진 갤러리가 남아 있어도(이어 하기 복원, 새로고침 중간) 죽지 않게 있는 것만 담는다.
    // 시작할 때는 hasCompleteGalleryMap으로 먼저 걸러 둘이 같다.
    fun phaseOf(type: String): DeletePhase = settingsOf(type).let {
        val gallList = gallListOf(type)
        DeletePhase(
            deleteType = type,
            selectedGalleries = it.selection,
            galleryMap = DeleteTaskStartValidator.selectedGalleryMap(
                DeleteTaskStartValidator.retainAvailableSelection(it.selection, gallList),
                gallList
            ),
            dateFilterEnabled = it.dateFilterEnabled,
            deleteNewestFirst = it.deleteNewestFirst,
            minPostAgeDaysToDelete = if (it.dateFilterEnabled) it.minPostAgeDaysToDelete.toIntOrNull() ?: 5 else -1,
            dateRecentOnly = it.dateFilterEnabled && it.dateRecentOnly
        )
    }

    // 편집 중인 종류를 바꾸면 화면 값과 보관값을 맞바꾼다.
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
    val deleteConditions = DeleteConditions(
        minRecommendToKeep, minCommentToKeep, minViewToKeep, recommendFilterEnabled, commentFilterEnabled, viewFilterEnabled,
        postContentFilterEnabled, postContentRegex, myPostFilterEnabled, dcconOnlyFilterEnabled, commentContentFilterEnabled, commentContentRegex,
        dateFilterEnabled, deleteNewestFirst, minPostAgeDaysToDelete,
        otherDateFilterEnabled = settingsOf(otherTypeOf(deleteType)).dateFilterEnabled,
        otherDeleteNewestFirst = settingsOf(otherTypeOf(deleteType)).deleteNewestFirst,
        otherMinPostAgeDaysToDelete = settingsOf(otherTypeOf(deleteType)).minPostAgeDaysToDelete,
        editedType = deleteType,
        dateRecentOnly = dateRecentOnly,
        otherDateRecentOnly = settingsOf(otherTypeOf(deleteType)).dateRecentOnly,
        postContentRegexNegate = postContentRegexNegate, commentContentRegexNegate = commentContentRegexNegate
    )
    // 고른 갤러리를 계정·종류별로 기기에 남겨 다음 로그인 때 되살린다(같은 갤러리로 바로 다시 시작). 목록을 못 받은 종류는 건드리지 않는다.
    val postingSelection = settingsOf("posting").selection
    val commentSelection = settingsOf("comment").selection
    LaunchedEffect(loginInfo?.userId, postingSelection, commentSelection, postingGallList, commentGallList, galleryListLoading) {
        // 목록을 새로 받는 중에는 한 종류만 받아 선택이 아직 비어 있을 수 있다. 다 받은 뒤에 남긴다.
        if (galleryListLoading) return@LaunchedEffect
        val loginId = cleaner.getUserId().takeIf { loginInfo != null && it.isNotBlank() } ?: return@LaunchedEffect
        val toSave = mapOf("posting" to postingSelection, "comment" to commentSelection)
            .filterKeys { gallListOf(it).isNotEmpty() }
            .mapValues { (type, selection) -> DeleteTaskStartValidator.selectionToSave(selection, gallListOf(type)) }
        delay(300)
        withContext(Dispatchers.IO) { toSave.forEach { (type, selection) -> gallerySelectionStore.save(loginId, type, selection) } }
    }

    /** 로그인해 목록을 처음 받으면 이 계정에서 지난번에 고른 갤러리를 되살린다(목록에 없는 것은 뺀다). 저장분이 없으면 전체. */
    fun restoreSavedGallerySelection() {
        val loginId = cleaner.getUserId()
        selectedGallList = DeleteTaskStartValidator.initialSelection(gallerySelectionStore.restore(loginId, deleteType), gallListOf(deleteType))
        selectionBeforeEmpty = emptyMap()
        val otherType = otherTypeOf(deleteType)
        val otherSaved = gallerySelectionStore.restore(loginId, otherType)
        // 저장분이 없으면 다른 종류는 전체로 두되, 날짜 조건·최근부터는 지킨다.
        otherSelectAll = otherSaved == null
        if (otherSaved != null) otherTypeSettings = settingsOf(otherType).copy(
            selection = DeleteTaskStartValidator.initialSelection(otherSaved, gallListOf(otherType)))
    }

    // 너무 길어 저장하지 못한 조건이면 클리너 탭에 알린다(앱을 다시 켜면 이전 조건으로 돌아가므로).
    var conditionsTooLongToSave by remember { mutableStateOf(false) }
    LaunchedEffect(deleteConditions) {
        delay(300)
        conditionsTooLongToSave = !themeStore.saveDeleteConditions(deleteConditions)
    }

    // 댓글 자동 정리. 안드로이드 서비스와 같은 감시 루프를 앱이 켜져 있는 동안 돌린다.
    var commentMonitorJob by remember { mutableStateOf<Job?>(null) }
    // 도는 중에 고친 설정은 감시를 멈추지 않고 여기만 바꾼다(감시가 확인할 때마다 읽는다).
    val commentCheckpoint = remember { storedCommentCheckpoint(desktopCommentMonitorStorage()) }
    var commentMonitorConfig by remember { mutableStateOf<CommentMonitorConfig?>(null) }

    fun stopCommentMonitor() {
        commentMonitorJob?.cancel()
        commentMonitorJob = null
    }

    fun startCommentMonitor(keywords: List<String>, intervalSeconds: Int, monitorMinutes: Int) {
        // 로그아웃·세션 만료로 화면이 닫히며 고친 것을 넘길 때 다시 켜지 않는다.
        if (loginInfo == null) return
        val config = CommentMonitorConfig.of(cleaner, keywords, intervalSeconds, monitorMinutes)
        if (!config.hasWork) return stopCommentMonitor()
        commentMonitorConfig = config
        if (commentMonitorJob != null) return
        commentMonitorJob = coroutine.launch {
            try {
                runCommentMonitor(
                    { commentMonitorConfig ?: config },
                    nowMillis = { System.nanoTime() / 1_000_000 },
                    checkpoint = commentCheckpoint,
                    onFailing = { trayNotifier.notify("댓글을 지우지 못하고 있어요", "로그인이 풀렸을 수 있어요 · 다시 로그인해 주세요", NoticeScreen.COMMENT_CLEANER) }
                )
                // 예상 못 한 오류로 멈추면 runCommentMonitor가 화면에 멈춤으로 남기고 끝난다.
            } finally {
                if (commentMonitorJob === currentCoroutineContext()[Job]) commentMonitorJob = null
            }
        }
    }

    LaunchedEffect(loginInfo != null) {
        if (loginInfo == null) {
            stopCommentMonitor()
        } else if (commentMonitorJob == null) {
            // 읽는 사이 스위치를 꺼도 옛 설정으로 켜지지 않게 같은 스레드에서 읽는다.
            val saved = loadSavedCommentMonitor(desktopCommentMonitorStorage())
            startCommentMonitor(saved.keywords, saved.intervalSeconds, saved.monitorMinutes)
        }
    }

    // 투범 목록은 가진 것으로 먼저 지키고, 로그인한 동안 한 시간마다 하루 지났는지 보고 새로 받아 감시에 다시 넘긴다
    // (목록에서 뺀 문장이 화면을 안 여는 사람에게도 닿게). 도는 중이면 설정만 바뀐다.
    LaunchedEffect(loginInfo != null) {
        while (loginInfo != null) {
            // 예상 못 한 오류로 멈춘 감시는 다시 켜지 않는다(로그인 때와 같은 원칙).
            if (withContext(Dispatchers.IO) { refreshSavedTubeom(desktopCommentMonitorStorage()) } &&
                (commentMonitorJob != null || CommentCleanerLog.state.value.stopReason == null)) {
                val saved = loadSavedCommentMonitor(desktopCommentMonitorStorage())
                startCommentMonitor(saved.keywords, saved.intervalSeconds, saved.monitorMinutes)
            }
            delay(60 * 60_000L)
        }
    }

    fun handleExpiredGallListSession() {
        if (loginInfo == null) return // 이미 로그아웃했다
        loginSession++
        cleaner.clearSession()
        controller.clearLogs()
        loginInfo = null
        sessionExpired = true
        postingGallList = emptyMap()
        commentGallList = emptyMap()
        selectedGallList = emptyList()
        selectionBeforeEmpty = emptyMap()
        // 다시 로그인하면 다른 종류 갤러리는 전체로 두되, 날짜 조건·최근부터는 지킨다(몰래 더 지우지 않게).
        otherSelectAll = true
        deleteLog = emptyList()
        showDeleteProgressDialog = false
    }

    // 창 밖에서 글·댓글을 썼을 수 있어 돌아오면 다시 불러온다. 요청이 셋이라 1분에 한 번만,
    // 삭제 중(끝나면 어차피 불러온다)·시작 확인 중에는 숫자와 선택을 흔들지 않게 건너뛴다.
    LaunchedEffect(windowInfo.isWindowFocused) {
        if (windowInfo.isWindowFocused && loginInfo != null && !isDeleting && !showDeleteConfirmDialog &&
            System.nanoTime() - lastUserDataRefreshAt >= 60_000_000_000L
        ) {
            requestUserDataRefresh()
        }
    }
    // 로그인이 풀려 멈췄으면 진행 창이 닫힌다. 다시 로그인한 뒤 클리너 탭 한 줄로 알리게 멈춤 표시를 다시 읽는다.
    LaunchedEffect(sessionExpired, isDeleting, stopReason) {
        if (sessionExpired && !isDeleting && stopReason == LOGIN_LOST_STOP_MESSAGE) stopTrace = stopTraceStore.load()
    }
    // 로그인 중이라 미룬 새로고침.
    var refreshAfterLogin by remember { mutableStateOf(false) }
    // 미룬 새로고침은 로그인이 끝나고 삭제·시작 확인 창도 없을 때 한 번(확인 창이 떠 있는 동안 선택이 바뀌지 않게).
    LaunchedEffect(isLoggingIn, isDeleting, showDeleteConfirmDialog) {
        if (refreshAfterLogin && !isLoggingIn && !isDeleting && !showDeleteConfirmDialog) {
            refreshAfterLogin = false
            if (loginInfo != null) requestUserDataRefresh()
        }
    }

    LaunchedEffect(userDataRefreshRequest) {
        if (userDataRefreshRequest == 0) return@LaunchedEffect
        // 로그인도 목록을 받아 저장한 선택을 되살린다. 먼저 끝나면 그사이 고른 것과 저장분이 덮이므로 로그인 뒤로 미룬다.
        if (isLoggingIn) {
            refreshAfterLogin = true
            return@LaunchedEffect
        }
        refreshJob = coroutineContext[Job]
        lastUserDataRefreshAt = System.nanoTime()

        val uiLoginId = cleaner.getUserId()
        if (uiLoginId.isBlank()) {
            loginInfo = null
            id = serviceTaskLoginId
            postingGallList = emptyMap()
            commentGallList = emptyMap()
            selectedGallList = emptyList()
            selectionBeforeEmpty = emptyMap()
            otherSelectAll = true
        } else {
            try {
                galleryListLoading = true
                val session = loginSession
                val wasEmpty = mapOf("posting" to postingGallList.isEmpty(), "comment" to commentGallList.isEmpty())
                val previousKeys = mapOf("posting" to postingGallList.keys.toList(), "comment" to commentGallList.keys.toList())
                val shownInfo = loginInfo
                val freshInfo = sameSession(session, { loginSession }) { cleaner.refreshUserInfo(shownInfo) }
                loginInfo = freshInfo.fillCounts(null, null, shownInfo)

                val posting = sameSession(session, { loginSession }) { cleaner.getGallList("posting") }
                when (posting) {
                    GallListResult.SessionExpired -> {
                        handleExpiredGallListSession()
                        return@LaunchedEffect
                    }
                    is GallListResult.Success -> postingGallList = posting.galleries
                    GallListResult.Blocked -> Unit
                }

                val comment = sameSession(session, { loginSession }) { cleaner.getGallList("comment") }
                when (comment) {
                    GallListResult.SessionExpired -> {
                        handleExpiredGallListSession()
                        return@LaunchedEffect
                    }
                    is GallListResult.Success -> commentGallList = comment.galleries
                    GallListResult.Blocked -> Unit
                }

                loginInfo = freshInfo.fillCounts(posting, comment, shownInfo)
                // 오류로 빈 목록이 오면 선택을 기억해 두고, 목록이 돌아오면 그 선택을 되살린다(전체로 넓히지 않는다).
                fun refreshed(type: String, selected: List<String>) = DeleteTaskStartValidator.refreshSelection(
                    selected, selectionBeforeEmpty[type], wasEmpty.getValue(type), gallListOf(type),
                    // 비었던 목록이 돌아와 저장분으로 되살릴 때만 쓴다. 그때 못 읽으면 전체로 보이므로 저장을 막고 알린다.
                    if (wasEmpty.getValue(type) && selected.isEmpty()) gallerySelectionStore.restore(uiLoginId, type) else null,
                    previous = previousKeys.getValue(type)
                )
                val remembered = mutableMapOf<String, List<String>>()
                refreshed(deleteType, selectedGallList).let {
                    selectedGallList = it.selection
                    it.remembered?.let { r -> remembered[deleteType] = r }
                }
                val otherType = otherTypeOf(deleteType)
                if (!otherSelectAll) otherTypeSettings = otherTypeSettings?.let { settings ->
                    refreshed(otherType, settings.selection).let {
                        it.remembered?.let { r -> remembered[otherType] = r }
                        settings.copy(selection = it.selection)
                    }
                }
                selectionBeforeEmpty = remembered
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            } finally {
                galleryListLoading = false
            }
        }
    }

    LaunchedEffect(isDeleting) {
        if (deleteTaskWasRunning && !isDeleting) {
            // The controller remains the source of truth while a task is running. Keep a
            // snapshot when it stops so the progress dialog does not briefly fall back to
            // the empty UI-local log.
            deleteLog = controllerDeleteLog
            requestUserDataRefresh()
        }
        deleteTaskWasRunning = isDeleting
    }

    // 창이 앞에 없으면 삭제 제한 말머리 글을 물을 때 트레이로 알린다(직접·초고속). 같은 갤러리는 한 번만.
    // 초고속 질문은 창이 뜰 때만 알린다. 미룬 질문도 아직 답하지 않은 것이라 알린 표시는 지우지 않는다.
    val restrictedAsked = restrictedPending + if (proxyCleaner.canAskRestricted) proxyCleaner.restrictedPending else emptyList()
    val restrictedWaiting = restrictedPending.isNotEmpty() || proxyCleaner.restrictedPending.isNotEmpty()
    val restrictedNotified = remember { mutableSetOf<String>() }
    LaunchedEffect(restrictedAsked, restrictedWaiting) {
        if (!restrictedWaiting) restrictedNotified.clear()
        val new = restrictedAsked.filter { restrictedNotified.add(it.key) }
        // 질문 창은 어느 탭 위에든 뜨므로 앱이 맨 앞이면 보고 있는 것이다.
        if (new.isNotEmpty() && !ScreenInView.foreground) {
            trayNotifier.notify("삭제 제한 말머리 글을 삭제할까요?", "${new.first().name} 갤러리에서 건너뛴 글이 있어요. 앱에서 골라 주세요.", NoticeScreen.CLEANER)
        }
    }

    LaunchedEffect(guestbookIsSending) {
        // 보내는 중 로그아웃했으면 새로고침하지 않는다(로그인 화면의 아이디 칸을 지난 작업 계정으로 덮는다).
        // 일반 삭제 중에는 숫자를 흔들지 않는다(지운 만큼 두 번 빠진다). 삭제가 끝나면 다시 읽는다.
        if (guestbookTaskWasRunning && !guestbookIsSending && loginInfo != null && !isDeleting) {
            requestUserDataRefresh()
        }
        guestbookTaskWasRunning = guestbookIsSending
    }

    LaunchedEffect(loginInfo, guestbookIsSending) {
        if (!guestbookIsSending) {
            guestbookCachedUserCount = if (loginInfo == null) 0 else guestbookSentUserCache.count(cleaner.getUserId())
        }
    }

    // 앱 안 업데이트. 삭제·방명록·갤창랭킹·반고닉 글 찾기가 도는 중에는 앱을 끄면 안 되므로 막는다.
    val appUpdater = remember {
        DesktopUpdateInstaller.platform?.let { platform ->
            AppUpdateController(
                platform = platform,
                currentVersion = DesktopBuildConfig.VERSION_NAME,
                workDir = DesktopUpdateInstaller.workDir,
                blockedReason = {
                    if (controller.isDeleting.value || guestbookIsSending) "삭제나 방명록 작업이 끝난 뒤에 업데이트해 주세요."
                    else if (GalleryRankingRunner.state.value is GalleryRankingState.Running) "갤창랭킹을 다 만든 뒤에 업데이트해 주세요."
                    else if (userPostSearchWork() == SubpageWork.RUNNING) "반고닉 글 찾기가 끝나면 업데이트해 주세요."
                    else null
                },
                install = DesktopUpdateInstaller::install,
                openReleasePage = { DesktopExternalNavigator.openUrl(RELEASE_PAGE_URL) }
            )
        }
    }

    // 지난번 업데이트를 설치하지 못했으면(스크립트가 남긴 결과) 한 번 알린다.
    LaunchedEffect(appUpdater) {
        val failure = withContext(Dispatchers.IO) { DesktopUpdateInstaller.takeLastFailure() }
        if (failure != null) appUpdater?.reportInstallFailure(failure)
    }

    // 켤 때 한 번, 그 뒤엔 창으로 돌아올 때 1시간이 지났으면 다시(켜 둔 채 쓰는 PC도 새 버전을 알게).
    // 확인은 화면 범위에서 돌려 확인 중에 포커스가 바뀌어도 끊기지 않게 한다.
    var versionCheckStarted by remember { mutableStateOf(false) }
    val versionScope = rememberCoroutineScope()
    val versionRecheck = remember { com.dccleaner.app.update.ReleaseRecheck(versionScope) }
    LaunchedEffect(windowInfo.isWindowFocused) {
        if (versionCheckStarted && !windowInfo.isWindowFocused) return@LaunchedEffect
        versionCheckStarted = true
        versionRecheck.request({ isCheckingVersion = it }) { latestVersion = it }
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
            // 클리너 탭에 있을 때만 결과 창을 띄운다. 다른 탭이면 완료 알림과 클리너 탭 "삭제 완료" 바로 알린다(사용자 2026-11-23).
            if (selectedTab == 0) showDeleteProgressDialog = true
        }
    }

    // A stop changes isDeleting before the UI-local snapshot is applied. Prefer the
    // controller's retained log whenever it is available so the dialog never clears.
    val displayedDeleteLog = controllerDeleteLog.ifEmpty { deleteLog }
    val otherType = if (deleteType == "posting") "comment" else "posting"
    val otherSettings = settingsOf(otherType)
    val state = DccleanerScreenState(
        uiColors = uiColors,
        isDarkTheme = isDarkTheme,
        id = id,
        pw = pw,
        loginInfo = loginInfo,
        profileImage = rememberDesktopUserProfileImage(loginInfo?.userId.orEmpty()),
        savedAccountImage = { rememberDesktopUserProfileImage(it) },
        saveLogin = saveLogin,
        credentialStorageSupported = credentialStore != null,
        savedAccounts = savedAccounts,
        isLoggingIn = isLoggingIn,
        sessionExpired = sessionExpired,
        deleteUiActive = isDeleting,
        runningLoginId = serviceTaskLoginId,
        displayedGallery = currentGallery,
        displayedProgress = progress,
        displayedDeletedCount = deletedCount,
        itemCounts = itemCounts,
        runResult = runResult,
        stopReason = stopReason,
        displayedTotalCount = totalCount,
        displayedDeleteLog = displayedDeleteLog,
        selectedTab = selectedTab,
        developerMode = developerMode,
        commentCleanerRunning = commentMonitorJob != null,
        postingGallList = postingGallList,
        commentGallList = commentGallList,
        deleteType = deleteType,
        selectedGallList = selectedGallList,
        twocaptchaKey = twocaptchaKey,
        isTwocaptchaValid = isTwocaptchaValid,
        isCheckingTwocaptcha = isCheckingTwocaptcha,
        twoCaptchaOff = twoCaptchaOff,
        minRecommendToKeep = minRecommendToKeep,
        minCommentToKeep = minCommentToKeep,
        minViewToKeep = minViewToKeep,
        recommendFilterEnabled = recommendFilterEnabled,
        commentFilterEnabled = commentFilterEnabled,
        viewFilterEnabled = viewFilterEnabled,
        postContentFilterEnabled = postContentFilterEnabled,
        postContentRegex = postContentRegex,
        postContentRegexNegate = postContentRegexNegate,
        myPostFilterEnabled = myPostFilterEnabled,
        dcconOnlyFilterEnabled = dcconOnlyFilterEnabled,
        commentContentFilterEnabled = commentContentFilterEnabled,
        commentContentRegex = commentContentRegex,
        commentContentRegexNegate = commentContentRegexNegate,
        dateFilterEnabled = dateFilterEnabled,
        deleteNewestFirst = deleteNewestFirst,
        deleteQuestionPosts = deleteQuestionPosts,
        minPostAgeDaysToDelete = minPostAgeDaysToDelete,
        dateRecentOnly = dateRecentOnly,
        recordGuestbookLog = recordGuestbookLog,
        latestVersion = latestVersion,
        currentVersion = DesktopBuildConfig.VERSION_NAME,
        isCheckingVersion = isCheckingVersion,
        appUpdate = appUpdater?.state ?: AppUpdateState.Idle,
        showErrorDialog = showErrorDialog,
        errorMessage = errorMessage,
        isCheckingDeletionSession = isCheckingDeletionSession,
        showDeleteConfirmDialog = showDeleteConfirmDialog,
        activeFilters = deleteConditions.conditionLines(deleteType, deleteQuestionPosts),
        showDeleteProgressDialog = showDeleteProgressDialog,
        progressDeleteType = serviceDeleteType.ifBlank { deleteType },
        deleteBoth = deleteBoth,
        noDeleteTarget = noDeleteTarget,
        conditionsTooLongToSave = conditionsTooLongToSave,
        cleanerWarning = if (loginInfo != null && gallerySelectionStore.readFailed) "저장한 갤러리 선택을 못 읽었어요 · 갤러리를 확인해요" else null,
        stopTraceLoginId = stopTrace?.loginId,
        commentFirst = commentFirst,
        otherSelectedGallList = otherSettings.selection,
        otherPhase = phaseOf(otherType),
        otherActiveFilters = deleteConditions.conditionLines(otherType, deleteQuestionPosts),
        runningPhases = runningPhases,
        isCompleted = isCompleted,
        isDeleting = isDeleting,
        estimatedTimeLeft = estimatedTimeLeft,
        currentDeletionSpeedPerHour = currentDeletionSpeedPerHour,
        speedSampleCount = speedSampleCount,
        methodSpeedPerHour = methodSpeedPerHour,
        nextCaptchaEstimatedTimeLeft = nextCaptchaEstimatedTimeLeft,
        isTwoCaptchaConfigured = isTwoCaptchaConfigured,
        showStopDeleteDialog = showStopDeleteDialog,
        showCaptchaDialog = showCaptchaDialog,
        captchaEpisode = captchaEpisode,
        captchaOpenRequest = captchaOpenRequest,
        accountToDelete = accountToDelete,
        showDeleteAccountDialog = showDeleteAccountDialog,
        guestbookUserListText = guestbookUserListText,
        guestbookMessageText = guestbookMessageText,
        guestbookSecret = guestbookSecret,
        guestbookShowConfirmDialog = guestbookShowConfirmDialog,
        showGuestbookProgressDialog = showGuestbookProgressDialog,
        guestbookIsSending = guestbookIsSending,
        guestbookProgressDone = guestbookProgressDone,
        guestbookProgressTotal = guestbookProgressTotal,
        guestbookSuccessCount = guestbookSuccessCount,
        guestbookFailCount = guestbookFailCount,
        guestbookFailedIds = guestbookFailedIds,
        guestbookFailReasons = guestbookFailReasons,
        guestbookAutoStopReason = guestbookAutoStopReason,
        guestbookCacheEnabled = true,
        guestbookCachedUserCount = guestbookCachedUserCount,
        restrictedPending = restrictedPending
    )

    // 창을 닫으면 이 기기에서 돌던 일이 멈춘다. 있으면 묻고, 없으면 지금처럼 바로 닫는다(초고속 삭제는 서버에서 돌아 멈추지 않는다).
    var closeLossLines by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(closeRequested) {
        if (!closeRequested) return@LaunchedEffect
        val lines = workLossLines(
            deleting = controller.isDeleting.value,
            guestbookSending = guestbookIsSending,
            ranking = if (GalleryRankingRunner.state.value is GalleryRankingState.Running) SubpageWork.RUNNING else SubpageWork.NONE,
            userPosts = if (userPostSearchWork() == SubpageWork.RUNNING) SubpageWork.RUNNING else SubpageWork.NONE
        )
        if (lines.isEmpty()) { flushGuestbookDraft(); onExit() } else {
            onBringToFront()
            closeLossLines = lines
        }
    }

    // 지금 보고 있는 화면을 알림 쪽에 알린다. 창이 활성인지는 창이 직접 알린다(DesktopMain, 최소화하면 다시 그리지 않아서).
    val proxyProgressShown = proxyCleaner.showProgress && proxyCleaner.job != null
    SideEffect { state.publishScreensInView(proxyProgressShown) }
    // 캡챠를 풀었으면 창을 떠날 때 보내려던 캡챠 알림을 지운다.
    LaunchedEffect(showCaptchaDialog) { if (!showCaptchaDialog) ScreenInView.cancelWhenHidden(CAPTCHA_NOTICE) }

    // 더보기 안 화면(로그인 전에 연 갤창랭킹·반고닉 글 찾기는 로그인 화면)에서 Esc·마우스 뒤로 버튼은 왼쪽 위 화살표처럼 돌아간다(안드로이드 뒤로 키와 같다).
    // Esc는 뒤로 가기 처리기로 받아, 나중에 열린 창·시트가 먼저 받아 닫힌다. 마우스 버튼은 창이 열려 있으면 그 창이 가려 받지 않는다.
    val backTab = state.backTab
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), isBackEnabled = backTab != null) {
        backTab?.let { if (!DmNav.closeChat(selectedTab)) selectedTab = it }
    }
    val backButtonModifier = Modifier.onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
        if (event.button == PointerButton.Back && backTab != null) {
            if (!DmNav.closeChat(selectedTab)) selectedTab = backTab
            event.changes.forEach { it.consume() }
        }
    }

    /** 삭제 시작 창을 연다(검사·세션 확인 포함). */
    fun openStartDeletionDialog() {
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
                errorMessage = if (deleteBoth) {
                    "${if (type == "posting") "게시글" else "댓글"}을 지울 갤러리를 먼저 골라 주세요."
                } else {
                    "삭제할 갤러리를 먼저 골라 주세요."
                }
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
            when (cleaner.checkLoginSession()) {
                false -> {
                    showDeleteConfirmDialog = false
                    isCheckingDeletionSession = false
                    handleExpiredGallListSession()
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

    DccleanerTheme(darkTheme = isDarkTheme) {
        // 갤러리 목록을 못 받았을 때 클리너 탭의 "다시 불러오기"가 쓴다.
        CompositionLocalProvider(LocalGalleryListReload provides GalleryListReload(
            postCount = loginInfo?.article_num?.filter(Char::isDigit)?.toIntOrNull() ?: 0,
            commentCount = loginInfo?.comment_num?.filter(Char::isDigit)?.toIntOrNull() ?: 0,
            loading = galleryListLoading || isLoggingIn,
            reload = { requestUserDataRefresh() }
        ), LocalDm provides dm) {
        PublishShownDeleteProgress(state)
        DccleanerScreenContent(
            state = state,
            actions = DccleanerScreenActions(
            onDarkThemeChange = { enabled ->
                isDarkTheme = enabled
                themeStore.saveDarkTheme(enabled)
            },
            onIdChange = { id = it },
            onPwChange = { pw = it },
            onSaveLoginChange = { saveLogin = it },
            onSavedAccountClick = {
                id = it.id
                pw = it.password
            },
            onDeleteSavedAccountClick = {
                accountToDelete = it
                showDeleteAccountDialog = true
            },
            onLoginClick = {
                loginJob = coroutine.launch {
                    id = id.trim()
                    isLoggingIn = true
                    val session = loginSession
                    try {
                        val success = cleaner.login(id, pw, mobile = developerMode)
                        if (!success) {
                            errorMessage = if (cleaner.lastLoginUnreachable) LOGIN_UNREACHABLE_MESSAGE
                                else "로그인에 실패했어요.\n아이디와 비밀번호를 확인해 주세요.\n디시인사이드 2단계 인증이 켜져 있으면 끄고 다시 시도해 주세요."
                            showErrorDialog = true
                            return@launch
                        }
                        controller.setCleaner(cleaner)
                        val freshInfo = sameSession(session, { loginSession }) { cleaner.refreshUserInfo(loginInfo) }
                        loginInfo = freshInfo.fillCounts(null, null, null)
                        // 지난번과 다른 계정으로 로그인하면(세션 만료 뒤 등) 삭제 제한 말머리 글도 지우기를 끈다. 같은 계정이면 고른 그대로 둔다.
                        if (!cleaner.getUserId().equals(questionPostsAccount, ignoreCase = true)) deleteQuestionPosts = false
                        questionPostsAccount = cleaner.getUserId()
                        if (saveLogin && credentialStore != null && id.isNotBlank() && pw.isNotBlank()) {
                            val account = SavedAccount(id, pw, loginInfo?.nickname.orEmpty())
                            try {
                                savedAccounts = withContext(Dispatchers.IO) {
                                    credentialStore.addAccount(account)
                                }
                            } catch (_: Exception) {
                                snackbarHostState.showSnackbar("로그인 정보를 저장하지 못했어요.")
                            }
                        }
                        sameSession(session, { loginSession }) { CommentCleanerLog.useAccount(cleaner.getUserId()) }
                        sessionExpired = false
                        // 로그인 직후 목록을 잠깐 못 받으면(500 등) 빈 목록으로 두지 않고 한 번 더 받는다.
                        val posting = sameSession(session, { loginSession }) {
                            cleaner.getGallList("posting").let { if (it is GallListResult.Blocked) { delay(2_000); cleaner.getGallList("posting") } else it }
                        }
                        if (posting is GallListResult.SessionExpired) {
                            handleExpiredGallListSession()
                            return@launch
                        }
                        val comment = sameSession(session, { loginSession }) {
                            cleaner.getGallList("comment").let { if (it is GallListResult.Blocked) { delay(2_000); cleaner.getGallList("comment") } else it }
                        }
                        if (comment is GallListResult.SessionExpired) {
                            handleExpiredGallListSession()
                            return@launch
                        }
                        loginInfo = freshInfo.fillCounts(posting, comment, null)
                        postingGallList = (posting as? GallListResult.Success)?.galleries ?: emptyMap()
                        commentGallList = (comment as? GallListResult.Success)?.galleries ?: emptyMap()
                        restoreSavedGallerySelection()
                    } finally {
                        // 로그아웃으로 취소된 앞 로그인이 늦게 끝나며 새 로그인의 표시를 끄지 않게.
                        if (loginJob === coroutineContext[Job]) isLoggingIn = false
                    }
                }
            },
            onLogoutClick = {
                loginSession++
                // 로그인 직후·새로고침으로 목록을 받던 중이면 멈춘다. 두면 세션이 없다는 답을 받아 "로그인이 만료됐어요"가 뜬다(사용자 2026-12-22).
                loginJob?.cancel()
                isLoggingIn = false
                refreshJob?.cancel()
                if (dm != null) DmCenter.logout()
                cleaner.clearSession()
                // 로그아웃하면 만들던 갤창랭킹·찾던 글과 결과도 지운다.
                clearGalleryRanking()
                clearUserPostSearch()
                GuestbookDrafts.clearAll()
                CommentCleanerLog.useAccount(null)
                controller.clearLogs()
                // 남은 삭제 제한 말머리 글 질문은 이 계정 것이라 건너뛴 것으로 비운다(안드로이드 로그아웃과 같게).
                if (!controller.isDeleting.value) controller.answerRestricted(RESTRICTED_ALL_GALLERIES, false)
                loginInfo = null
                sessionExpired = false
                id = ""
                pw = ""
                // 삭제 제한 말머리 글도 지우기는 저장하지 않는 설정이라 다음 계정에 켜진 채 넘기지 않는다(안드로이드와 같게).
                deleteQuestionPosts = false
                postingGallList = emptyMap()
                commentGallList = emptyMap()
                selectedGallList = emptyList()
                selectionBeforeEmpty = emptyMap()
                // 다른 종류의 작성일·최근부터 조건은 남기고 갤러리 선택만 비운다(삭제 조건은 앱을 다시 켜도 남는다).
                otherSelectAll = true
                deleteLog = emptyList()
                showDeleteProgressDialog = false
                // 안드로이드처럼 클리너 탭에서 다시 시작하고 방명록 명단·메시지를 비운다(다음 계정이 지난 명단을 보지 않게).
                // 보내던 방명록은 계정이 바뀌어 스스로 멈춘다.
                selectedTab = 0
                guestbookUserListText = ""
                guestbookMessageText = ""
                guestbookSecret = false
                guestbookShowConfirmDialog = false
                showGuestbookProgressDialog = false
                guestbookProgressDone = 0
                guestbookProgressTotal = 0
                guestbookSuccessCount = 0
                guestbookFailCount = 0
                guestbookFailedIds = emptyList()
                guestbookFailReasons = emptyMap()
                guestbookAutoStopReason = null
            },
            onStopRunningClick = { showStopDeleteDialog = true },
            onTabChange = { selectedTab = it },
            onDeveloperModeToggle = {
                developerMode = !developerMode
                themeStore.saveDeveloperMode(developerMode)
            },
            onRemoteDeletionFinished = {
                // 로그아웃한 뒤 끝났으면 새로고침하지 않는다(로그인 화면에 입력하던 아이디를 지운다).
                if (loginInfo != null) requestUserDataRefresh()
                // 초고속 삭제 화면을 보고 있지 않을 때만 끝났다고 알린다.
                proxyCleaner.job?.let {
                    if (!ScreenInView.showing(NoticeScreen.FAST_DELETE)) {
                        fastNoticeJobId = it.id
                        trayNotifier.notify(proxyJobFinishedTitle(it), proxyJobFinishedBody(it), NoticeScreen.FAST_DELETE)
                    }
                }
            },
            onChargeNotice = { message -> if (!ScreenInView.showing(NoticeScreen.CHARGE)) splitNotice(message).let { (title, text) -> trayNotifier.notify(title, text, NoticeScreen.CHARGE) } },
            onChargeWaiting = { if (it != null) chargeReminder?.cancel() },
            onChargeDialogShown = { ScreenInView.chargeDialogShown = it },
            onChargeClosedUnsent = { purchase ->
                chargeReminder?.cancel()
                val closedAt = System.currentTimeMillis()
                chargeReminder = coroutine.launch {
                    delay(CHARGE_REMINDER_DELAY_MILLIS)
                    val progress = try { proxyBackend.purchaseProgress(purchase.id) }
                        catch (e: CancellationException) { throw e } catch (_: Exception) { null }
                    if (shouldRemindCharge(ChargeStage.SEND_REQUEST, closedAt, System.currentTimeMillis(), purchase.expiresAtMillis,
                            progress?.first, progress?.second == true, purchase.id in remindedCharges,
                            ScreenInView.showing(NoticeScreen.CHARGE))) {
                        remindedCharges += purchase.id
                        splitNotice(CHARGE_REMINDER_MESSAGE).let { (title, text) -> trayNotifier.notify(title, text, NoticeScreen.CHARGE) }
                        proxyCleaner.countStep(FunnelStep.CHARGE_REMINDER)
                    }
                }
            },
            onStopForProxyHandOff = {
                controller.stopForHandOff().also { stopped -> if (stopped) runningPhases = emptyList() }
            },
            onStartCommentCleaner = ::startCommentMonitor,
            onStopCommentCleaner = ::stopCommentMonitor,
            onDeleteTypeChange = ::switchEditedType,
            onDeleteTargetsChange = { targets ->
                noDeleteTarget = targets.isEmpty()
                deleteBoth = targets.size == 2
                // 하나만 남으면 그 종류를 지울 대상(=설정 중인 종류)으로 맞춘다.
                targets.singleOrNull()?.let { if (it != deleteType) switchEditedType(it) }
                themeStore.saveDeleteTargets(targets)
            },
            onCommentFirstChange = {
                commentFirst = it
                themeStore.saveDeleteCommentFirst(it)
            },
            onTwocaptchaKeyChange = {
                twocaptchaKey = it
                if (it.isBlank()) {
                    // 도는 작업도 키를 지운 상태로 맞춘다(진행 화면 표시·다음 단계·이어 하기에 옛 키가 남지 않게).
                    cleaner.restore2CaptchaKey("")
                    controller.useTwoCaptchaKey("")
                    if (credentialStore != null) coroutine.launch {
                        try {
                            withContext(Dispatchers.IO) { credentialStore.removeTwoCaptchaKey() }
                        } catch (_: Exception) {
                            snackbarHostState.showSnackbar("저장된 2Captcha 키를 삭제하지 못했어요.")
                        }
                    }
                }
            },
            onTwocaptchaValidChange = { isTwocaptchaValid = it },
            onIsCheckingTwocaptchaChange = { isCheckingTwocaptcha = it },
            onTwoCaptchaOffChange = { off ->
                twoCaptchaOff = off
                themeStore.saveTwoCaptchaOff(off)
                // 도는 삭제(캡챠를 기다리는 중 포함)에도 바로 적용한다. 키를 쓰면 기다리던 캡챠를 바로 푼다.
                controller.useTwoCaptchaKey(activeTwoCaptchaKey())
            },
            onShowDeleteDialog = { openStartDeletionDialog() },
            onDismissStopTrace = {
                stopTrace = null
                stopTraceStore.save(null)
            },
            onSelectedGallListChange = { selectedGallList = it },
            onMinRecommendToKeepChange = { minRecommendToKeep = it },
            onMinCommentToKeepChange = { minCommentToKeep = it },
            onMinViewToKeepChange = { minViewToKeep = it },
            onRecommendFilterEnabledChange = { recommendFilterEnabled = it },
            onCommentFilterEnabledChange = { commentFilterEnabled = it },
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
                // 조건으로 남긴 글 기억도 지워 다음 삭제에서 다시 확인한다.
                val owner = cleaner.getUserId()
                if (owner.isNotBlank()) coroutine.launch(Dispatchers.IO) { KeptPosts.forget(owner, type) }
            },
            onMinPostAgeDaysToDeleteChange = { minPostAgeDaysToDelete = it },
            onDateRecentOnlyChange = { dateRecentOnly = it },
            onRecordGuestbookLogChange = { enabled ->
                recordGuestbookLog = enabled
                themeStore.saveRecordGuestbookLog(enabled)
            },
            onValidateTwocaptchaKey = { key ->
                cleaner.check2CaptchaKey(key).also { valid ->
                    if (valid == true) {
                        // 키를 새로 확인했으면 쓰려는 것이다(쓰지 않음을 푼다).
                        if (twoCaptchaOff) { twoCaptchaOff = false; themeStore.saveTwoCaptchaOff(false) }
                        twoCaptchaKeyAfterCheck(key, twocaptchaKey, true, twoCaptchaOff)?.let {
                            cleaner.restore2CaptchaKey(it)
                            controller.useTwoCaptchaKey(it)
                        }
                        if (credentialStore != null && twocaptchaKey == key) {
                            try {
                                withContext(Dispatchers.IO) { credentialStore.saveTwoCaptchaKey(key) }
                            } catch (_: Exception) {
                                snackbarHostState.showSnackbar("2Captcha 키를 저장하지 못했어요.")
                            }
                        }
                    }
                }
            },
            onOpenUpdate = {
                if (appUpdater != null) appUpdater.start(coroutine) else DesktopExternalNavigator.openUrl(RELEASE_PAGE_URL)
            },
            onDismissAppUpdate = { appUpdater?.dismiss() },
            onCancelAppUpdate = { appUpdater?.cancel() },
            onQuitApp = { kotlin.system.exitProcess(0) },
            onOpenReleasePage = { DesktopExternalNavigator.openUrl(RELEASE_PAGE_URL) },
            onDismissError = { showErrorDialog = false },
            onConfirmStartDeletion = {
                showDeleteConfirmDialog = false
                // 누른 그때의 값으로 바로 시작한다(미뤄지는 사이 목록이 새로 받아지면 확인 창과 다른 것을 지운다).
                coroutine.launch(start = CoroutineStart.UNDISPATCHED) startDeletion@{
                    deletionSessionCheckJob = null
                    isCheckingDeletionSession = false
                    val preferredFirst = if (!deleteBoth) deleteType else if (commentFirst) "comment" else "posting"
                    val types = DeleteTaskStartValidator.typesToDelete(
                        if (deleteBoth) listOf(preferredFirst, if (preferredFirst == "posting") "comment" else "posting") else listOf(preferredFirst),
                        ::gallListOf, loginInfo)
                    val firstType = types.first()
                    if (types.any { !DeleteTaskStartValidator.hasCompleteGalleryMap(settingsOf(it).selection, gallListOf(it)) }) {
                        errorMessage = "갤러리 목록을 불러온 뒤 다시 시도해 주세요."
                        showErrorDialog = true
                        return@startDeletion
                    }
                    val first = phaseOf(firstType)
                    val followUp = types.getOrNull(1)?.let(::phaseOf)
                    runningPhases = if (followUp != null) types else emptyList()
                    showDeleteProgressDialog = true
                    deleteLog = emptyList()
                    controller.startDeletion(
                        selectedGalleries = first.selectedGalleries,
                        deleteType = first.deleteType,
                        galleryMap = first.galleryMap,
                        twoCaptchaApiKey = activeTwoCaptchaKey(),
                        recommendFilterEnabled = recommendFilterEnabled,
                        commentFilterEnabled = commentFilterEnabled,
                        viewFilterEnabled = viewFilterEnabled,
                        postContentFilterEnabled = postContentFilterEnabled,
                        commentContentFilterEnabled = commentContentFilterEnabled,
                        dateFilterEnabled = first.dateFilterEnabled,
                        deleteNewestFirst = first.deleteNewestFirst,
                        deleteQuestionPosts = deleteQuestionPosts,
                        minRecommendToKeep = if (recommendFilterEnabled) minRecommendToKeep.toIntOrNull() ?: 1 else -1,
                        minCommentToKeep = if (commentFilterEnabled) minCommentToKeep.toIntOrNull() ?: 1 else -1,
                        minViewToKeep = if (viewFilterEnabled) minViewToKeep.toIntOrNull() ?: 1 else -1,
                        myPostFilterEnabled = myPostFilterEnabled,
                        dcconOnlyFilterEnabled = dcconOnlyFilterEnabled,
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
            onOpenGallogForCaptcha = {
                val userId = serviceTaskLoginId.ifBlank { cleaner.getUserId() }
                if (userId.isNotBlank()) DesktopExternalNavigator.openUrl("https://gallog.dcinside.com/$userId")
            },
            onRetryFailed = retry@{
                val task = runResult?.takeIf { it.loginId == cleaner.getUserId() }?.retryTask(activeTwoCaptchaKey()) ?: return@retry
                if (!controller.isDeleting.value) startRetryTask(task)
            },
            onAnswerRestricted = { gallery, delete ->
                // 작업이 끝난 뒤의 삭제는 저장해 둔 글 번호만 지우는 새 작업으로 처리한다.
                val targets = restrictedPending.filter { gallery == RESTRICTED_ALL_GALLERIES || it.key == gallery }
                // 다른 계정의 질문이었으면 버려지고 false: 저장분 작업을 시작하지 않는다.
                val answered = controller.answerRestricted(gallery, delete)
                if (answered && delete && !controller.isDeleting.value && targets.isNotEmpty()) {
                    runningPhases = emptyList()
                    showDeleteProgressDialog = true
                    deleteLog = emptyList()
                    controller.startDeletion(
                        selectedGalleries = targets.map { it.key },
                        deleteType = "posting",
                        galleryMap = targets.associate { it.key to it.name },
                        twoCaptchaApiKey = activeTwoCaptchaKey(),
                        deleteQuestionPosts = true,
                        // 저장분만 다시 지우는 작업이라 방명록은 원래 작업에서 이미 남겼다.
                        recordGuestbookLog = false,
                        restrictedPostNumbers = targets.flatMap { it.postNumbers }
                    )
                }
            },
            onOpenAutoCaptchaGuide = {
                DesktopExternalNavigator.openUrl("https://dccleaner3.github.io/dccleaner/help#captcha-auto")
            },
            onConfirmDeleteAccount = {
                val accountId = accountToDelete?.id
                showDeleteAccountDialog = false
                accountToDelete = null
                if (accountId != null && credentialStore != null) coroutine.launch {
                    try {
                        savedAccounts = withContext(Dispatchers.IO) { credentialStore.removeAccount(accountId) }
                    } catch (_: Exception) {
                        snackbarHostState.showSnackbar("저장된 계정을 삭제하지 못했어요.")
                    }
                }
            },
            onDismissDeleteAccount = {
                showDeleteAccountDialog = false
                accountToDelete = null
            },
            onGuestbookUserListTextChange = { guestbookUserListText = it },
            onGuestbookMessageTextChange = { guestbookMessageText = it },
            onGuestbookSecretChange = { guestbookSecret = it },
            onGuestbookShowConfirmDialogChange = { guestbookShowConfirmDialog = it },
            onCloseGuestbookProgress = { showGuestbookProgressDialog = false },
            onOpenGuestbookProgress = { showGuestbookProgressDialog = true },
            onStopGuestbookSend = { guestbookStopRequested.set(true) },
            onGuestbookIsSendingChange = { guestbookIsSending = it },
            onGuestbookProgressDoneChange = { guestbookProgressDone = it },
            onGuestbookProgressTotalChange = { guestbookProgressTotal = it },
            onGuestbookSuccessCountChange = { guestbookSuccessCount = it },
            onGuestbookFailCountChange = { guestbookFailCount = it },
            onFilterGuestbookCachedUsers = { userIds ->
                filterUnsentUsers(userIds, guestbookSentUserCache.loadUserIds(cleaner.getUserId()))
            },
            onClearGuestbookCachedUsers = {
                guestbookSentUserCache.clear(cleaner.getUserId()).also { cleared ->
                    if (cleared) guestbookCachedUserCount = 0
                }
            },
            onResolveGuestbookUserList = { url -> GuestbookUserListFetcher.fetch(url) },
            onStartGuestbookSend = { ids, message, secret ->
                showGuestbookProgressDialog = true
                guestbookStopRequested.set(false)
                coroutine.launch {
                    // 디시가 성공이라고 답한 사람만 이 계정의 보낸 기록에 바로 적는다(앱이 꺼져도 남게).
                    val senderId = cleaner.getUserId()
                    // 적지 못한 사람은 남겨 두었다가 다음 성공 때·끝날 때 다시 적는다(안드로이드·웹과 같다).
                    val sentRecorder = GuestbookSentRecorder(guestbookSentUserCache, senderId)
                    try {
                        guestbookIsSending = true
                        val result = GuestbookExecutionRunner.run(
                            userIds = ids,
                            message = message,
                            send = { id, text -> cleaner.writeGuestbook(id, text, secret) },
                            checkOpen = cleaner::checkGallogOpen,
                            connected = { cleaner.fetchUserInfo() != null },
                            loginAlive = cleaner::checkLoginSession,
                            onResult = sentRecorder::record,
                            // 보내는 중 로그아웃·계정이 바뀌면 멈춘다(다른 계정 이름으로 보내거나 기록이 어긋나지 않게).
                            shouldStop = { guestbookStopRequested.get() || cleaner.getUserId() != senderId }
                        ) { progress ->
                            // 로그아웃 뒤 멈추기 직전의 진행은 지난 계정 것이라 화면 상태에 다시 쓰지 않는다.
                            if (cleaner.getUserId() != senderId) return@run
                            guestbookProgressDone = progress.done
                            guestbookProgressTotal = progress.total
                            guestbookSuccessCount = progress.successCount
                            guestbookFailCount = progress.failCount
                            guestbookFailedIds = progress.failedIds
                            guestbookFailReasons = progress.failReasons
                            guestbookAutoStopReason = progress.autoStopReason
                        }
                        // 로그아웃·계정 변경으로 멈춘 것은 결과 창도 알림도 띄우지 않는다(지난 계정 결과가 로그인 화면 위에 뜨지 않게).
                        val sameAccount = cleaner.getUserId() == senderId
                        // 끝까지 보냈으면 명단에 실패한 사람만 남긴다(메시지는 그대로, usersAfterSend).
                        if (sameAccount) usersAfterSend(result)?.let { guestbookUserListText = it }
                        if (sameAccount) showGuestbookProgressDialog = true
                        // 끝나면 진행 창이 어느 탭에서든 떠서 결과를 보여 주므로, 창이 앞에 있으면 알리지 않는다(ScreenInView 규칙과 같다).
                        if (sameAccount && !ScreenInView.foreground) {
                            val (title, text) = guestbookResultNotice(result.done, result.total, result.successCount, result.failCount,
                                autoStopReason = result.autoStopReason)
                            trayNotifier.notify(title, text, NoticeScreen.GUESTBOOK)
                        }
                    } catch (error: CancellationException) {
                        throw error
                    } finally {
                        sentRecorder.flush()
                        guestbookIsSending = false
                    }
                }
            }
            ),
            modifier = modifier.then(backButtonModifier),
            snackbarHostState = snackbarHostState,
            coroutineScope = coroutine,
            applySystemBarsPadding = false,
            maxContentWidth = 520.dp,
            proxyCleaner = proxyCleaner
        )
        }
        closeLossLines?.let { lines ->
            WorkLossDialog(uiColors, title = "앱을 닫을까요?", lines = lines, confirmLabel = "닫기",
                onConfirm = { flushGuestbookDraft(); onExit() }, onDismiss = { closeLossLines = null; onCloseCancelled() },
                note = "초고속 삭제는 서버에서 계속돼요".takeIf { proxyCleaner.job?.isActive == true })
        }
    }
}

@Composable
private fun rememberDesktopUserProfileImage(userId: String): ImageBitmap? = key(userId) {
    val image by produceState<ImageBitmap?>(null) {
        if (userId.isNotBlank()) value = loadDesktopUserProfileImage(userId)
    }
    image
}

private suspend fun loadDesktopUserProfileImage(userId: String): ImageBitmap? = withContext(Dispatchers.IO) {
    val encodedId = URLEncoder.encode(userId, StandardCharsets.UTF_8)
    val url = "https://dcimg2.dcinside.co.kr/gallog_upimg.php?mode=profile&gid=$encodedId&t=${System.currentTimeMillis() / 1_000}"
    val connection = URI(url).toURL().openConnection() as HttpURLConnection
    connection.connectTimeout = 5_000
    connection.readTimeout = 5_000
    try {
        if (connection.responseCode !in 200..299) return@withContext null
        val limit = 2 * 1024 * 1024
        if (connection.contentLengthLong > limit) return@withContext null
        val bytes = connection.inputStream.use { it.readNBytes(limit + 1) }
        if (bytes.size > limit) return@withContext null
        Image.makeFromEncoded(bytes).toComposeImageBitmap()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    } finally {
        connection.disconnect()
    }
}

/** 종류마다 따로 정하는 갤러리·날짜 조건·최근부터 삭제(편집 중이 아닌 종류 보관용). */
private data class TypeSettings(
    val selection: List<String>,
    val dateFilterEnabled: Boolean,
    val deleteNewestFirst: Boolean,
    val minPostAgeDaysToDelete: String,
    val dateRecentOnly: Boolean
)

private const val RELEASE_PAGE_URL = "https://github.com/dccleaner3/dccleaner/releases"

/** 마지막 디엠 알림이 가리키는 대화. */
@Volatile private var dmNoticeChat: com.dccleaner.app.dm.DmChatRef? = null

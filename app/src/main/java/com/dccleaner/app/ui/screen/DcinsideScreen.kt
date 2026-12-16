package com.dccleaner.app.ui.screen

import com.dccleaner.app.storage.deleteStopTraceStore
import com.dccleaner.app.storage.guestbookStopTraceStore
import com.dccleaner.app.runtime.GuestbookDrafts
import com.dccleaner.app.runtime.KeepGuestbookDraft
import com.dccleaner.app.runtime.clearsUsersAfterSend
import com.dccleaner.app.runtime.stopTraceSupersededByFast
import com.dccleaner.app.ui.cleaner.twoCaptchaKeyAfterCheck
import com.dccleaner.app.ui.cleaner.twoCaptchaKeyForTask
import com.dccleaner.app.ui.cleaner.twoCaptchaRecheckDue
import com.dccleaner.app.ranking.GalleryRankingRunner
import com.dccleaner.app.ranking.GalleryRankingState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.dccleaner.app.update.AppUpdateController
import com.dccleaner.app.update.InstallOutcome
import com.dccleaner.app.update.UpdatePlatform
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import com.dccleaner.app.model.DeleteConditions
import com.dccleaner.app.model.conditionLines
import com.dccleaner.app.util.openLink
import androidx.activity.compose.BackHandler
import com.dccleaner.app.BuildConfig
import com.dccleaner.app.model.*
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.CleanerLogSink
import com.dccleaner.app.network.LOGIN_UNREACHABLE_MESSAGE
import com.dccleaner.app.network.GuestbookUserListFetcher
import com.dccleaner.app.ranking.GalleryRankingService
import com.dccleaner.app.service.ChargeReminder
import com.dccleaner.app.service.ChargeWatchService
import com.dccleaner.app.service.DcCleanerNotifier
import com.dccleaner.app.service.DcCleanerService
import com.dccleaner.app.service.ProxyJobWatcher
import com.dccleaner.app.service.ServiceManager
import com.dccleaner.app.storage.addSavedAccount
import com.dccleaner.app.storage.getSavedAccounts
import com.dccleaner.app.storage.getSavedDeleteConditions
import com.dccleaner.app.storage.saveDeleteConditions
import com.dccleaner.app.storage.getSavedGallerySelection
import com.dccleaner.app.storage.saveGallerySelection
import com.dccleaner.app.storage.getSavedTwoCaptchaKey
import com.dccleaner.app.storage.removeSavedAccount
import com.dccleaner.app.storage.removeSavedTwoCaptchaKey
import com.dccleaner.app.storage.saveTwoCaptchaKey
import com.dccleaner.app.storage.GuestbookSentUserCache
import com.dccleaner.app.storage.AndroidProxyCleanerStorage
import com.dccleaner.app.proxy.SupabaseProxyCleanerBackend
import com.dccleaner.app.ui.proxy.ProxyCleanerController
import com.dccleaner.app.storage.getSavedRecordGuestbookLog
import com.dccleaner.app.storage.getSavedDeleteCommentFirst
import com.dccleaner.app.storage.getSavedDeleteTargets
import com.dccleaner.app.storage.saveDeleteCommentFirst
import com.dccleaner.app.storage.saveDeleteTargets
import com.dccleaner.app.storage.getSavedDeveloperMode
import com.dccleaner.app.storage.saveDeveloperMode
import com.dccleaner.app.storage.saveRecordGuestbookLog
import com.dccleaner.app.storage.getSavedTwoCaptchaOff
import com.dccleaner.app.storage.saveTwoCaptchaOff
import com.dccleaner.app.util.LogManager
import com.dccleaner.app.update.ReleaseVersionChecker
import com.dccleaner.app.ui.card.*
import com.dccleaner.app.ui.cleaner.DcCleanerTabContent
import com.dccleaner.app.ui.cleaner.GalleryListReload
import com.dccleaner.app.runtime.CommentCleanerLog
import com.dccleaner.app.ui.userposts.userPostSearchWork
import com.dccleaner.app.ui.recap.myRecapWork
import com.dccleaner.app.ui.dialog.SubpageWork
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.ui.cleaner.LocalGalleryListReload
import com.dccleaner.app.ui.dialog.*
import com.dccleaner.app.ui.guestbook.GuestbookTabContent
import com.dccleaner.app.ui.ranking.clearGalleryRanking
import com.dccleaner.app.ui.userposts.clearUserPostSearch
import com.dccleaner.app.ui.recap.clearMyRecap
import com.dccleaner.app.ui.guestbook.filterUnsentUsers
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import android.app.Application
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancelAndJoin
import com.dccleaner.app.runtime.validateDeletionRegex
import com.dccleaner.app.runtime.KeptPosts
import com.dccleaner.app.model.retryTask
import com.dccleaner.app.model.RETRY_FAILED_GALLERY
import com.dccleaner.app.runtime.NoticeScreen
import com.dccleaner.app.runtime.ScreenInView
import com.dccleaner.app.runtime.publishScreensInView
import android.app.Activity
import android.content.Intent
import android.webkit.CookieManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DcinsideScreen(
    /** 멈춘 삭제 알림으로 들어오면 그 작업의 로그인 아이디. 클리너 탭을 열고, 로그아웃 상태면 그 계정으로 로그인 칸을 채운다. */
    stoppedLoginId: String? = null,
    onStoppedLoginConsumed: () -> Unit = {},
    openGalleryRanking: Boolean = false,
    onOpenGalleryRankingConsumed: () -> Unit = {},
    /** 삭제 완료 알림으로 들어오면 클리너 탭을 연다(다른 탭에 있었으면 "삭제 끝남" 바가 거기 있다). */
    openCleaner: Boolean = false,
    onOpenCleanerConsumed: () -> Unit = {},
    /** "지우지 못하고 있어요" 알림으로 들어오면 댓글 자동 정리 화면을 연다. */
    openCommentCleaner: Boolean = false,
    onOpenCommentCleanerConsumed: () -> Unit = {},
    /** 충전 신청서 알림으로 들어오면 충전 탭을 연다. */
    openCharge: Boolean = false,
    onOpenChargeConsumed: () -> Unit = {},
    /** 캡챠 알림으로 들어오면 클리너 탭과 닫아 둔 캡챠 화면을 연다. */
    openCaptcha: Boolean = false,
    onOpenCaptchaConsumed: () -> Unit = {},
    /** 방명록 결과 알림으로 들어오면 방명록 탭을 연다. */
    openGuestbook: Boolean = false,
    onOpenGuestbookConsumed: () -> Unit = {},
    /** 초고속 삭제 결과 알림으로 들어오면(값: 작업 ID) 클리너 탭과 그 작업의 진행 창(결과)을 연다. 앱을 새로 켰으면 로그인해 작업을 읽은 뒤. */
    openFastResult: String? = null,
    onOpenFastResultConsumed: () -> Unit = {},
    /** "이어서 삭제" 바로가기: 클리너 탭을 연다(같은 갤러리·조건으로 다시 시작하면 남은 것부터 지운다). 삭제 중이면 진행 화면. */
    resumeLatest: Boolean = false,
    onResumeLatestConsumed: () -> Unit = {},
    /** "반고닉 글 찾기" 바로가기로 들어오면 그 화면을 연다(로그인 여부와 상관없이 탭만 바꾼다). */
    openUserPosts: Boolean = false,
    onOpenUserPostsConsumed: () -> Unit = {},
    /** 내 디시 리캡 알림으로 들어오면 리캡 화면을 연다(로그인 전이면 로그인 화면이 먼저 보인다). */
    openMyRecap: Boolean = false,
    onOpenMyRecapConsumed: () -> Unit = {},
    /** 삭제·초고속 삭제·방명록·댓글 자동 정리·갤창랭킹·충전 확인이 시작될 때(권한을 처음 한 번 묻는다). */
    onWorkStarted: () -> Unit = {},
    isDarkTheme: Boolean = false,
    onDarkThemeChange: (Boolean) -> Unit = {}
) {

    val context = LocalContext.current
    val appContext = context.applicationContext
    val session = remember(context) {
        ViewModelProvider(context as ViewModelStoreOwner,
            ViewModelProvider.AndroidViewModelFactory.getInstance(appContext as Application))
            .get(DccleanerSession::class.java)
    }
    val cleaner = session.cleaner
    val serviceManager = remember(appContext) { ServiceManager(appContext) }
    val guestbookSentUserCache = remember(appContext) { GuestbookSentUserCache(appContext) }
    val proxyStorage = remember(appContext) { AndroidProxyCleanerStorage(appContext) }
    val proxyBackend = remember(proxyStorage) { SupabaseProxyCleanerBackend(proxyStorage) }
    val proxyCleaner = remember(proxyBackend) { ProxyCleanerController(proxyBackend, proxyStorage) }
    DisposableEffect(proxyBackend) { onDispose { proxyBackend.close() } }
    val snackbarHostState = remember { SnackbarHostState() }
    val scrollState = rememberScrollState()
    val restoreScrollTopPadding = with(LocalDensity.current) { 72.dp.roundToPx() }
    var captchaSectionScrollY by remember { mutableIntStateOf(0) }
    var deleteOptionsSectionScrollY by remember { mutableIntStateOf(0) }
    var filterOptionsSectionScrollY by remember { mutableIntStateOf(0) }

    suspend fun animateRestoreScrollTo(sectionY: Int) {
        if (sectionY <= 0) return
        scrollState.animateScrollTo(
            value = (sectionY - restoreScrollTopPadding).coerceIn(0, scrollState.maxValue),
            animationSpec = tween(
                durationMillis = 1_200,
                easing = FastOutSlowInEasing
            )
        )
        kotlinx.coroutines.delay(500)
    }


    val uiColors = remember(isDarkTheme) { dccleanerUiColors(isDarkTheme) }


    var id by session.id
    var pw by session.password
    var loginInfo by session.loginInfo
    var saveLogin by rememberSaveable { mutableStateOf(true) } // 로그인 정보 저장 여부 (기본값: true)
    var savedAccounts by remember { mutableStateOf<List<SavedAccount>>(emptyList()) }
    var isLoggingOut by remember { mutableStateOf(false) }
    // 다른 계정으로 로그인한 채 그 계정 아닌 작업의 알림을 누르면 띄우는 안내(그 작업 계정 이름).
    var otherAccountTaskName by remember { mutableStateOf<String?>(null) }
    // 로그아웃을 시작하면 성공해 화면을 떠날 때까지 댓글 자동 정리를 다시 켜지 않는다(실패하면 다시 푼다).
    var logoutStarted by remember { mutableStateOf(false) }
    var isLoggingIn by remember { mutableStateOf(false) } // 로그인 중 상태
    var galleryListLoading by remember { mutableStateOf(false) }
    var sessionExpired by remember { mutableStateOf(false) }


    var postingGallList by session.postingGalleries
    var commentGallList by session.commentGalleries
    var selectedGallList by session.selectedGalleries
    var userDataRefreshRequest by remember { mutableIntStateOf(0) }
    var lastUserDataRefreshAt by remember { mutableStateOf(Long.MIN_VALUE / 2) }
    var refreshAfterReading by remember { mutableStateOf(false) }
    var sessionCheckRequest by remember { mutableIntStateOf(0) }


    var twocaptchaKey by remember { mutableStateOf("") }
    var isTwocaptchaValid by remember { mutableStateOf<Boolean?>(null) }
    var isCheckingTwocaptcha by remember { mutableStateOf(false) }
    // "어떻게 지울까요"에서 일반을 골라 2Captcha 키를 두고 쓰지 않는다.
    var twoCaptchaOff by remember(appContext) { mutableStateOf(getSavedTwoCaptchaOff(appContext)) }
    /** 삭제 작업에 넘길 2Captcha 키. 클리너 탭 표시와 같은 기준(확인 성공 + 쓰지 않음 아님), 아니면 빈 키(캡챠를 직접 푼다). */
    fun activeTwoCaptchaKey() = twoCaptchaKeyForTask(twocaptchaKey, isTwocaptchaValid, twoCaptchaOff)

    // 마지막에 고른 지울 대상. 처음이면 아무것도 안 고른 상태로 시작한다.
    val savedDeleteTargets = remember(appContext) { getSavedDeleteTargets(appContext) }
    var deleteType by rememberSaveable { mutableStateOf(if (savedDeleteTargets == setOf("comment")) "comment" else "posting") }
    var deleteLog by remember { mutableStateOf<List<String>>(emptyList()) }

    // 삭제 조건 설정
    // 삭제 조건은 앱을 다시 켜도 남긴다(계정 구분 없이 하나).
    val savedConditions = remember { getSavedDeleteConditions(appContext).editing(deleteType) }
    var minRecommendToKeep by rememberSaveable { mutableStateOf(savedConditions.minRecommendToKeep) }
    var minCommentToKeep by rememberSaveable { mutableStateOf(savedConditions.minCommentToKeep) }
    var minViewToKeep by rememberSaveable { mutableStateOf(savedConditions.minViewToKeep) }
    var recommendFilterEnabled by rememberSaveable { mutableStateOf(savedConditions.recommendFilterEnabled) }
    var commentFilterEnabled by rememberSaveable { mutableStateOf(savedConditions.commentFilterEnabled) }
    var viewFilterEnabled by rememberSaveable { mutableStateOf(savedConditions.viewFilterEnabled) }
    var postContentFilterEnabled by rememberSaveable { mutableStateOf(savedConditions.postContentFilterEnabled) }
    var postContentRegex by rememberSaveable { mutableStateOf(savedConditions.postContentRegex) }
    var postContentRegexNegate by rememberSaveable { mutableStateOf(savedConditions.postContentRegexNegate) }
    var myPostFilterEnabled by rememberSaveable { mutableStateOf(savedConditions.myPostFilterEnabled) }
    var dcconOnlyFilterEnabled by rememberSaveable { mutableStateOf(savedConditions.dcconOnlyFilterEnabled) }
    var commentContentFilterEnabled by rememberSaveable { mutableStateOf(savedConditions.commentContentFilterEnabled) }
    var commentContentRegex by rememberSaveable { mutableStateOf(savedConditions.commentContentRegex) }
    var commentContentRegexNegate by rememberSaveable { mutableStateOf(savedConditions.commentContentRegexNegate) }
    var dateFilterEnabled by rememberSaveable { mutableStateOf(savedConditions.dateFilterEnabled) }
    var deleteNewestFirst by rememberSaveable { mutableStateOf(savedConditions.deleteNewestFirst) }
    var deleteQuestionPosts by rememberSaveable { mutableStateOf(false) }
    // [deleteQuestionPosts]를 고른 계정(마지막으로 로그인한 계정).
    var questionPostsAccount by rememberSaveable { mutableStateOf("") }
    var minPostAgeDaysToDelete by rememberSaveable { mutableStateOf(savedConditions.minPostAgeDaysToDelete) }
    var dateRecentOnly by rememberSaveable { mutableStateOf(savedConditions.dateRecentOnly) }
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
    // 글+댓글 함께 지우기. 위 날짜 조건·최근부터 삭제·선택 갤러리는 '지금 설정 중인 종류' 값이고, 다른 종류 값은 아래에 맡겨 둔다.
    var deleteBoth by rememberSaveable { mutableStateOf(savedDeleteTargets.size == 2) }
    var noDeleteTarget by rememberSaveable { mutableStateOf(savedDeleteTargets.isEmpty()) }
    var commentFirst by rememberSaveable { mutableStateOf(getSavedDeleteCommentFirst(appContext)) }
    var runningPhases by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var otherSelectedGallList by session.otherSelectedGalleries
    var selectionBeforeEmpty by session.selectionBeforeEmpty
    var otherTrioStashed by rememberSaveable { mutableStateOf(true) } // false면 다른 종류도 지금 값을 그대로 따른다. 처음엔 저장해 둔 값을 쓴다
    var otherDateFilterEnabled by rememberSaveable { mutableStateOf(savedConditions.otherDateFilterEnabled) }
    var otherDeleteNewestFirst by rememberSaveable { mutableStateOf(savedConditions.otherDeleteNewestFirst) }
    var otherMinPostAgeDaysToDelete by rememberSaveable { mutableStateOf(savedConditions.otherMinPostAgeDaysToDelete) }
    var otherDateRecentOnly by rememberSaveable { mutableStateOf(savedConditions.otherDateRecentOnly) }

    fun gallListOf(type: String) = if (type == "posting") postingGallList else commentGallList
    fun otherTypeOf(type: String) = if (type == "posting") "comment" else "posting"
    fun otherSelection() = otherSelectedGallList ?: gallListOf(otherTypeOf(deleteType)).keys.toList()
    fun otherDateFilter() = if (otherTrioStashed) otherDateFilterEnabled else dateFilterEnabled
    fun otherNewestFirst() = if (otherTrioStashed) otherDeleteNewestFirst else deleteNewestFirst
    fun otherMinAge() = if (otherTrioStashed) otherMinPostAgeDaysToDelete else minPostAgeDaysToDelete
    fun otherRecentOnly() = if (otherTrioStashed) otherDateRecentOnly else dateRecentOnly
    val deleteConditions = DeleteConditions(
        minRecommendToKeep, minCommentToKeep, minViewToKeep, recommendFilterEnabled, commentFilterEnabled, viewFilterEnabled,
        postContentFilterEnabled, postContentRegex, myPostFilterEnabled, dcconOnlyFilterEnabled, commentContentFilterEnabled, commentContentRegex,
        dateFilterEnabled, deleteNewestFirst, minPostAgeDaysToDelete,
        otherDateFilterEnabled = otherDateFilter(), otherDeleteNewestFirst = otherNewestFirst(), otherMinPostAgeDaysToDelete = otherMinAge(),
        editedType = deleteType, dateRecentOnly = dateRecentOnly, otherDateRecentOnly = otherRecentOnly(),
        postContentRegexNegate = postContentRegexNegate, commentContentRegexNegate = commentContentRegexNegate
    )
    LaunchedEffect(deleteConditions) {
        delay(300)
        saveDeleteConditions(appContext, deleteConditions)
    }

    // 설정 중인 종류를 바꾸면 지금 값과 맡겨 둔 다른 종류 값을 맞바꾼다.
    fun switchEditedType(newType: String) {
        if (newType == deleteType) return
        val selection = otherSelection()
        val date = otherDateFilter()
        val newest = otherNewestFirst()
        val minAge = otherMinAge()
        val recent = otherRecentOnly()
        otherSelectedGallList = selectedGallList
        otherDateFilterEnabled = dateFilterEnabled
        otherDeleteNewestFirst = deleteNewestFirst
        otherMinPostAgeDaysToDelete = minPostAgeDaysToDelete
        otherDateRecentOnly = dateRecentOnly
        otherTrioStashed = true
        selectedGallList = selection
        dateFilterEnabled = date
        deleteNewestFirst = newest
        minPostAgeDaysToDelete = minAge
        dateRecentOnly = recent
        deleteType = newType
    }

    // 종류별로 따로인 갤러리·날짜 조건·최근부터 삭제를 담은 단계 설정.
    fun phaseOf(type: String): DeletePhase {
        val edited = type == deleteType
        val selection = if (edited) selectedGallList else otherSelection()
        val date = if (edited) dateFilterEnabled else otherDateFilter()
        return DeletePhase(
            deleteType = type,
            selectedGalleries = selection,
            galleryMap = DeleteTaskStartValidator.selectedGalleryMap(selection, gallListOf(type)),
            dateFilterEnabled = date,
            deleteNewestFirst = if (edited) deleteNewestFirst else otherNewestFirst(),
            minPostAgeDaysToDelete = if (date) (if (edited) minPostAgeDaysToDelete else otherMinAge()).toIntOrNull() ?: 5 else -1,
            dateRecentOnly = date && (if (edited) dateRecentOnly else otherRecentOnly())
        )
    }

    fun phaseHasCompleteMap(type: String) = DeleteTaskStartValidator.hasCompleteGalleryMap(
        if (type == deleteType) selectedGallList else otherSelection(),
        gallListOf(type)
    )

    /** 로그인해 목록을 처음 받으면 이 계정에서 지난번에 고른 갤러리를 되살린다(목록에 없는 것은 뺀다). 저장분이 없으면 전체. */
    fun restoreSavedGallerySelection() {
        val loginId = cleaner.getUserId()
        selectedGallList = DeleteTaskStartValidator.initialSelection(getSavedGallerySelection(appContext, loginId, deleteType), gallListOf(deleteType))
        selectionBeforeEmpty = emptyMap()
        val otherType = otherTypeOf(deleteType)
        // 저장분이 없으면 null(그 종류 전체)로 둔다.
        otherSelectedGallList = getSavedGallerySelection(appContext, loginId, otherType)
            ?.let { DeleteTaskStartValidator.initialSelection(it, gallListOf(otherType)) }
    }

    // 고른 갤러리를 계정·종류별로 기기에 남겨 다음 로그인 때 되살린다(같은 갤러리로 바로 다시 시작). 목록을 못 받은 종류는 건드리지 않는다.
    val postingSelection = if (deleteType == "posting") selectedGallList else otherSelection()
    val commentSelection = if (deleteType == "comment") selectedGallList else otherSelection()
    LaunchedEffect(loginInfo?.userId, postingSelection, commentSelection, postingGallList, commentGallList, galleryListLoading) {
        // 목록을 새로 받는 중에는 한 종류만 받아 선택이 아직 비어 있을 수 있다. 다 받은 뒤에 남긴다.
        if (galleryListLoading) return@LaunchedEffect
        val loginId = cleaner.getUserId().takeIf { loginInfo != null && it.isNotBlank() } ?: return@LaunchedEffect
        val toSave = mapOf("posting" to postingSelection, "comment" to commentSelection)
            .filterKeys { gallListOf(it).isNotEmpty() }
            .mapValues { (type, selection) -> DeleteTaskStartValidator.selectionToSave(selection, gallListOf(type)) }
        delay(300)
        withContext(session.storageDispatcher) { toSave.forEach { (type, selection) -> saveGallerySelection(appContext, loginId, type, selection) } }
    }

    var recordGuestbookLog by remember(appContext) {
        mutableStateOf(getSavedRecordGuestbookLog(appContext))
    }


    var showDeleteConfirmDialog by remember { mutableStateOf(false) }
    var isCheckingDeletionSession by remember { mutableStateOf(false) }
    var deletionSessionCheckJob by remember { mutableStateOf<Job?>(null) }
    var showDeleteProgressDialog by remember { mutableStateOf(false) }
    var showStopDeleteDialog by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    var isCompleted by remember { mutableStateOf(false) }
    var currentProgress by remember { mutableStateOf(0f) }
    var currentGallery by remember { mutableStateOf("") }
    var totalPosts by remember { mutableStateOf(0) }
    var deletedPosts by remember { mutableStateOf(0) }
    var estimatedTimeLeft by remember { mutableStateOf(0L) }


    // 캡챠 다이얼로그는 서비스 상태를 직접 사용 (로컬 상태 제거)
    // var showCaptchaDialog by remember { mutableStateOf(false) }
    // var captchaFlag by remember { mutableStateOf(false) }


    var showErrorDialog by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }

    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    var accountToDelete by remember { mutableStateOf<SavedAccount?>(null) }

    // 탭 관련 상태
    var selectedTab by rememberSaveable { mutableStateOf(0) }
    var developerMode by remember(appContext) {
        mutableStateOf(getSavedDeveloperMode(appContext))
    }

    // 버전 체크 관련 상태
    var latestVersion by remember { mutableStateOf<String?>(null) }
    var isCheckingVersion by remember { mutableStateOf(false) }
    var versionCheckRequest by remember { mutableStateOf(0) }


    val profileImage = rememberUserProfileImage(loginInfo?.userId.orEmpty())
    val itemCounts by serviceManager.itemCounts.collectAsStateWithLifecycle()
    val runResult by serviceManager.runResult.collectAsStateWithLifecycle()
    val stopReason by serviceManager.stopReason.collectAsStateWithLifecycle()
    val isServiceDeleting by serviceManager.isDeleting.collectAsStateWithLifecycle()
    val isServiceConnected by serviceManager.isServiceConnected.collectAsStateWithLifecycle()
    // 앱이 꺼져 멈춘 일반 삭제의 표시. 켤 때 한 번 읽고, 서비스에 붙어 지금 삭제가 도는지 안 뒤에 클리너 탭 한 줄로 알린다.
    val stopTraceStore = remember { deleteStopTraceStore(context) }
    var stopTrace by remember { mutableStateOf(stopTraceStore.load()) }
    // 탭 한 줄로 알렸으니 서비스가 나중에 다시 살아나도 같은 멈춤을 알림으로 또 알리지 않는다.
    LaunchedEffect(isServiceConnected, isServiceDeleting) {
        if (isServiceConnected && !isServiceDeleting) withContext(Dispatchers.IO) { stopTraceStore.markStopped() }
    }
    // 같은 계정의 초고속 작업이 돌면 멈춘 일반 삭제를 이어받은 것이라 멈춤 표시를 지운다(넘기기 때와 같다).
    LaunchedEffect(proxyCleaner.hasActiveJob, loginInfo?.userId) {
        if (stopTraceSupersededByFast(stopTrace, loginInfo?.userId, proxyCleaner.hasActiveJob)) {
            stopTrace = null
            withContext(Dispatchers.IO) { stopTraceStore.save(null) }
        }
    }
    val serviceProgress by serviceManager.progress.collectAsStateWithLifecycle()
    val serviceCurrentGallery by serviceManager.currentGallery.collectAsStateWithLifecycle()
    val serviceCurrentGalleryEstimatedTimeLeft by serviceManager.currentGalleryEstimatedTimeLeft.collectAsStateWithLifecycle()
    val serviceCurrentDeletionSpeedPerHour by serviceManager.currentDeletionSpeedPerHour.collectAsStateWithLifecycle()
    val serviceSpeedSampleCount by serviceManager.speedSampleCount.collectAsStateWithLifecycle()
    val serviceMethodSpeedPerHour by serviceManager.methodSpeedPerHour.collectAsStateWithLifecycle()
    val serviceNextCaptchaEstimatedTimeLeft by serviceManager.nextCaptchaEstimatedTimeLeft.collectAsStateWithLifecycle()
    val serviceIsTwoCaptchaConfigured by serviceManager.isTwoCaptchaConfigured.collectAsStateWithLifecycle()
    val serviceTaskLoginId by serviceManager.currentTaskLoginId.collectAsStateWithLifecycle()
    val serviceDeleteType by serviceManager.currentDeleteType.collectAsStateWithLifecycle()
    val serviceDeletedCount by serviceManager.deletedCount.collectAsStateWithLifecycle()
    val serviceTotalCount by serviceManager.totalCount.collectAsStateWithLifecycle()
    val serviceDeleteLog by serviceManager.deleteLog.collectAsStateWithLifecycle()
    val serviceIsCompleted by serviceManager.isCompleted.collectAsStateWithLifecycle()
    val serviceErrorMessage by serviceManager.errorMessage.collectAsStateWithLifecycle()
    val serviceShowCaptchaDialog by serviceManager.showCaptchaDialog.collectAsStateWithLifecycle()
    val serviceCaptchaEpisode by serviceManager.captchaEpisode.collectAsStateWithLifecycle()
    val serviceCaptchaFlag by serviceManager.captchaFlag.collectAsStateWithLifecycle()
    val restrictedPending by serviceManager.restrictedPending.collectAsStateWithLifecycle()

    val serviceGuestbookIsSending by serviceManager.isGuestbookSending.collectAsStateWithLifecycle()
    val commentCleanerRunning by serviceManager.isCommentCleanerRunning.collectAsStateWithLifecycle()
    // 앱이 꺼져 멈춘 방명록 보내기의 표시. 일반 삭제 표시와 같게 클리너 탭 한 줄로 알리고, 알렸으니 서비스가 다시 살아나도 또 알리지 않는다.
    val guestbookStopTraceStore = remember { guestbookStopTraceStore(context) }
    var guestbookStopTrace by remember { mutableStateOf(guestbookStopTraceStore.load()) }
    LaunchedEffect(isServiceConnected, serviceGuestbookIsSending) {
        if (serviceGuestbookIsSending) guestbookStopTrace = null
        else if (isServiceConnected) withContext(Dispatchers.IO) { guestbookStopTraceStore.markStopped() }
    }


    LaunchedEffect(loginInfo != null, commentCleanerRunning, logoutStarted) {
        // 로그아웃 중에 서비스가 멈추면 지울 세션으로 다시 켜지는 것을 막는다.
        // 예상 못 한 오류로 멈춘 것도 다시 켜지 않는다(PC처럼 멈춤으로 둔다, 곧바로 다시 켜면 같은 오류로 디시에 요청을 되풀이한다).
        if (loginInfo != null && !commentCleanerRunning && !logoutStarted && CommentCleanerLog.state.value.stopReason == null) {
            val settings = loadSavedCommentMonitor(androidCommentMonitorStorage(appContext))
            if (settings.keywords.isNotEmpty()) {
                serviceManager.startCommentCleaner(
                    cleaner,
                    settings.keywords,
                    settings.intervalSeconds,
                    settings.monitorMinutes
                )
            }
        }
    }
    val serviceGuestbookProgress by serviceManager.guestbookProgress.collectAsStateWithLifecycle()
    val serviceGuestbookProgressDone = serviceGuestbookProgress.done
    val serviceGuestbookProgressTotal = serviceGuestbookProgress.total
    val serviceGuestbookSuccessCount = serviceGuestbookProgress.successCount
    val serviceGuestbookFailCount = serviceGuestbookProgress.failCount

    // 방명록 관련 상태
    var guestbookUserListText by session.guestbookUsers
    var guestbookMessageText by session.guestbookMessage
    var guestbookShowConfirmDialog by remember { mutableStateOf(false) }
    var showGuestbookProgressDialog by remember { mutableStateOf(false) }
    var guestbookCachedUserCount by remember { mutableIntStateOf(0) }

    var deleteTaskWasRunning by remember { mutableStateOf(false) }
    var guestbookTaskWasRunning by remember { mutableStateOf(false) }
    // 방명록 명단·메시지를 계정별로 저장하고 앱을 새로 켜면 로그인 뒤 되살린다.
    KeepGuestbookDraft(loginInfo?.userId, guestbookUserListText, guestbookMessageText) {
        guestbookUserListText = it.users
        guestbookMessageText = it.message
    }

    LaunchedEffect(loginInfo, serviceGuestbookIsSending) {
        if (!serviceGuestbookIsSending) {
            guestbookCachedUserCount = if (loginInfo == null) {
                0
            } else {
                guestbookSentUserCache.count(cleaner.getUserId())
            }
        }
    }

    fun requestUserDataRefresh() {
        userDataRefreshRequest++
    }

    fun handleExpiredGallListSession() {
        val expiredLoginId = cleaner.getUserId().ifBlank { id }
        val reloginPassword = savedAccounts
            .firstOrNull { it.id.equals(expiredLoginId, ignoreCase = true) }
            ?.password
            ?: pw
        cleaner.clearSession()
        serviceManager.stopCommentCleaner()
        serviceManager.clearLogs()
        loginInfo = null
        id = expiredLoginId
        pw = reloginPassword
        sessionExpired = true
        postingGallList = emptyMap()
        commentGallList = emptyMap()
        selectedGallList = emptyList()
        selectionBeforeEmpty = emptyMap()
        // 갤러리는 계정마다 달라 비우지만, 날짜 조건·최근부터 삭제는 지금 종류처럼 다른 종류 것도 그대로 둔다.
        otherSelectedGallList = null
        deleteLog = emptyList()
        showDeleteProgressDialog = false
        isLoggingIn = false
    }

    LaunchedEffect(sessionCheckRequest) {
        if (sessionCheckRequest == 0 || loginInfo == null || isServiceDeleting) return@LaunchedEffect
        when (cleaner.checkLoginSession()) {
            false -> handleExpiredGallListSession()
            true -> {
                sessionExpired = false
                // 앱 밖에서 글·댓글을 썼을 수 있어 돌아오면 다시 불러온다. 요청이 셋이라 1분에 한 번만,
                // 삭제 중(끝나면 어차피 불러온다)·시작 확인 중에는 숫자와 선택을 흔들지 않게 건너뛴다.
                // 리캡이 읽는 중이면 그 요청 사이에 끼지 않게 미뤘다가 리캡이 끝나면 한 번 불러온다.
                if (!isServiceDeleting && !isDeleting && !showDeleteConfirmDialog &&
                    SystemClock.elapsedRealtime() - lastUserDataRefreshAt >= 60_000
                ) {
                    if (GallogWork.isReading) refreshAfterReading = true else requestUserDataRefresh()
                }
            }
            null -> Unit
        }
    }
    val gallogReaders by GallogWork.readingCount.collectAsState()
    // 미룬 새로고침은 리캡이 끝나고 삭제·시작 확인 창도 없을 때 한 번(확인 창이 떠 있는 동안 선택이 바뀌지 않게).
    LaunchedEffect(gallogReaders == 0, isDeleting, isServiceDeleting, showDeleteConfirmDialog) {
        if (gallogReaders == 0 && refreshAfterReading && !isDeleting && !isServiceDeleting && !showDeleteConfirmDialog) {
            refreshAfterReading = false
            if (loginInfo != null) requestUserDataRefresh()
        }
    }

    LaunchedEffect(userDataRefreshRequest) {
        if (userDataRefreshRequest == 0) return@LaunchedEffect
        lastUserDataRefreshAt = SystemClock.elapsedRealtime()

        val uiLoginId = cleaner.getUserId()
        if (uiLoginId.isBlank()) {
            loginInfo = null
            id = serviceTaskLoginId
            postingGallList = emptyMap()
            commentGallList = emptyMap()
            selectedGallList = emptyList()
            selectionBeforeEmpty = emptyMap()
            otherSelectedGallList = null
        } else {
            try {
                galleryListLoading = true
                val wasEmpty = mapOf("posting" to postingGallList.isEmpty(), "comment" to commentGallList.isEmpty())
                val previousKeys = mapOf("posting" to postingGallList.keys.toList(), "comment" to commentGallList.keys.toList())
                loginInfo = cleaner.refreshUserInfo(loginInfo)

                val postingGallResult = cleaner.getGallList("posting")
                when (postingGallResult) {
                    GallListResult.SessionExpired -> {
                        handleExpiredGallListSession()
                        return@LaunchedEffect
                    }
                    is GallListResult.Success -> postingGallList = postingGallResult.galleries
                    GallListResult.Blocked -> Unit
                }

                val commentGallResult = cleaner.getGallList("comment")
                when (commentGallResult) {
                    GallListResult.SessionExpired -> {
                        handleExpiredGallListSession()
                        return@LaunchedEffect
                    }
                    is GallListResult.Success -> commentGallList = commentGallResult.galleries
                    GallListResult.Blocked -> Unit
                }

                // 오류로 빈 목록이 오면 선택을 기억해 두고, 목록이 돌아오면 그 선택을 되살린다(전체로 넓히지 않는다).
                fun refreshed(type: String, selected: List<String>) = DeleteTaskStartValidator.refreshSelection(
                    selected, selectionBeforeEmpty[type], wasEmpty.getValue(type), gallListOf(type),
                    getSavedGallerySelection(appContext, uiLoginId, type),
                    previous = previousKeys.getValue(type)
                )
                val remembered = mutableMapOf<String, List<String>>()
                refreshed(deleteType, selectedGallList).let {
                    selectedGallList = it.selection
                    it.remembered?.let { r -> remembered[deleteType] = r }
                }
                val otherType = otherTypeOf(deleteType)
                otherSelectedGallList = otherSelectedGallList?.let { selected ->
                    refreshed(otherType, selected).let {
                        it.remembered?.let { r -> remembered[otherType] = r }
                        it.selection
                    }
                    // 목록을 처음 받았으면(이어받은 로그인 등) 다른 종류도 저장한 선택을 되살린다. 저장분이 없으면 전체 그대로.
                } ?: getSavedGallerySelection(appContext, uiLoginId, otherType)?.takeIf { wasEmpty.getValue(otherType) }
                    ?.let { DeleteTaskStartValidator.initialSelection(it, gallListOf(otherType)) }
                selectionBeforeEmpty = remembered
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DcinsideScreen", "사용자 데이터 새로고침 오류", e)
            } finally {
                galleryListLoading = false
            }
        }
    }

    LaunchedEffect(isServiceDeleting) {
        if (deleteTaskWasRunning && !isServiceDeleting) {
            requestUserDataRefresh()
        }
        deleteTaskWasRunning = isServiceDeleting
    }

    // 초고속 삭제가 도는 동안 백그라운드 확인을 걸어 두고, 앱이 먼저 끝난 걸 보면 초고속 삭제 화면을 보고 있지 않을 때만 알린다.
    val proxyJob = proxyCleaner.job
    // 계정을 바꾼 직후 남은 예전 계정의 작업은 새 계정 이름으로 걸지 않는다(그 작업은 예전 계정으로 이미 지켜보는 중).
    val proxyJobOwned = proxyCleaner.jobForCurrentAccount
    LaunchedEffect(proxyJob?.id, proxyJob?.status, proxyJob?.needsSettlement, proxyJobOwned) {
        val job = proxyJob ?: return@LaunchedEffect
        if (job.isActive || job.needsSettlement) { if (proxyJobOwned) ProxyJobWatcher.watch(appContext, job.id, proxyCleaner.accountId) }
        else ProxyJobWatcher.finished(appContext, job, notify = true)
    }

    // 초고속 삭제의 삭제 제한 말머리 질문에 다 답하면 남은 질문 알림을 지운다(일반 삭제 질문이 남았으면 그대로, 그쪽은 서비스가 지운다).
    val proxyRestrictedWaiting = proxyCleaner.restrictedPending.isNotEmpty()
    var proxyRestrictedSeen by remember { mutableStateOf(false) }
    LaunchedEffect(proxyRestrictedWaiting) {
        if (proxyRestrictedWaiting) proxyRestrictedSeen = true
        else {
            // 앱을 보는 중 답했으면 떠날 때 보내려던 알림도 지운다.
            ScreenInView.cancelWhenHidden(ProxyJobWatcher.PROXY_RESTRICTED_NOTICE)
            if (proxyRestrictedSeen && restrictedPending.isEmpty()) {
                proxyRestrictedSeen = false
                DcCleanerNotifier(appContext).cancelRestrictedNotification()
            }
        }
    }

    LaunchedEffect(serviceGuestbookIsSending) {
        if (serviceGuestbookIsSending) {
            showGuestbookProgressDialog = true
        }
        if (guestbookTaskWasRunning && !serviceGuestbookIsSending) {
            // 끝까지 보냈으면 명단만 비운다(저장된 초안은 서비스가 비운다, GuestbookDrafts.afterSend).
            if (clearsUsersAfterSend(serviceGuestbookProgress)) guestbookUserListText = ""
            requestUserDataRefresh()
            if (serviceGuestbookProgressTotal > 0) {
                showGuestbookProgressDialog = true
            }
        }
        guestbookTaskWasRunning = serviceGuestbookIsSending
    }

    // 저장된 키를 연결 문제로 확인하지 못했으면 그 키와 마지막 확인 시각. 앱으로 돌아올 때 다시 확인한다.
    var unverifiedTwoCaptchaKey by remember { mutableStateOf<String?>(null) }
    var twoCaptchaCheckedAt by remember { mutableStateOf(0L) }
    /**
     * 저장된 키를 확인하고, 맞으면 도는 삭제(확인이 끝나기 전에 시작·이어 한 것 포함)에도 넣는다. 쓰지 않음이면 확인만 하고 넣지 않는다.
     * 연결 문제로 못 확인하면 클리너 탭에 "키 확인"가 뜨고 앱으로 돌아올 때 다시 확인한다.
     */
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
                serviceManager.useTwoCaptchaKey(it)
            }
        } finally {
            isCheckingTwocaptcha = false
        }
    }
    LaunchedEffect(Unit) {
        val savedKey = withContext(session.storageDispatcher) { getSavedTwoCaptchaKey(appContext) }
        if (savedKey.isNotBlank()) {
            twocaptchaKey = savedKey
            isTwocaptchaValid = null
            checkSavedTwoCaptchaKey(savedKey)
        }
    }
    LaunchedEffect(Unit) {
        ScreenInView.foregroundFlow.collect { foreground ->
            if (foreground && twoCaptchaRecheckDue(twocaptchaKey, unverifiedTwoCaptchaKey, isTwocaptchaValid,
                    isCheckingTwocaptcha, System.currentTimeMillis() - twoCaptchaCheckedAt)) checkSavedTwoCaptchaKey(twocaptchaKey)
        }
    }

    LaunchedEffect(isTwocaptchaValid, twocaptchaKey) {
        if (isTwocaptchaValid == true && twocaptchaKey.isNotBlank()) {
            withContext(session.storageDispatcher) { saveTwoCaptchaKey(appContext, twocaptchaKey) }
        }
    }


    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, serviceManager) {
        val lifecycle = lifecycleOwner.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            // 앱이 맨 앞일 때만 화면을 보고 있다(알림을 줄일 때 쓴다). 화면을 다시 그리지 않아도 바로 바뀌게 여기서 쓴다.
            ScreenInView.setForeground(lifecycle, lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
            when (event) {
                Lifecycle.Event.ON_START -> {
                    serviceManager.setUiObservationEnabled(true)
                    sessionCheckRequest++
                    versionCheckRequest++
                }
                Lifecycle.Event.ON_STOP -> serviceManager.setUiObservationEnabled(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        ScreenInView.setForeground(lifecycle, lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
        serviceManager.setUiObservationEnabled(
            lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        )
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            sessionCheckRequest++
        }
        serviceManager.bindService()
        onDispose {
            lifecycle.removeObserver(observer)
            ScreenInView.setForeground(lifecycle, false)
            serviceManager.unbindService()
        }
    }

    LaunchedEffect(Unit) {
        val loadedAccounts = withContext(session.storageDispatcher) { getSavedAccounts(appContext) }
        if (loadedAccounts == null) {
            errorMessage = "저장된 계정을 읽지 못했어요. 기존 데이터는 그대로 있으니 앱을 다시 열어 시도해 주세요."
            showErrorDialog = true
        } else {
            savedAccounts = loadedAccounts
        }
        if (loginInfo != null) requestUserDataRefresh()
    }

    // 갤창랭킹 알림을 누르고 들어오면 진행 상황·결과가 있는 갤창랭킹 화면을 연다(로그인 전이어도 바로 보인다).
    LaunchedEffect(openGalleryRanking) {
        if (openGalleryRanking) {
            selectedTab = RANKING_TAB
            onOpenGalleryRankingConsumed()
        }
    }
    LaunchedEffect(openCleaner) {
        if (openCleaner) {
            selectedTab = 0
            // 알림으로 클리너를 열었으면 리캡에서 로그인하러 온 표시를 지운다(로그인 화면도 탭 값이 0이라 탭 변화로는 안 지워진다).
            RecapLoginReturn.pending = false
            onOpenCleanerConsumed()
        }
    }
    LaunchedEffect(resumeLatest) {
        if (!resumeLatest) return@LaunchedEffect
        selectedTab = 0
        RecapLoginReturn.pending = false
        if (isServiceDeleting) showDeleteProgressDialog = true
        onResumeLatestConsumed()
    }
    LaunchedEffect(openMyRecap) {
        if (openMyRecap) {
            selectedTab = RECAP_TAB
            onOpenMyRecapConsumed()
        }
    }
    LaunchedEffect(openUserPosts) {
        if (openUserPosts) {
            selectedTab = USER_POSTS_TAB
            onOpenUserPostsConsumed()
        }
    }
    var captchaOpenRequest by remember { mutableIntStateOf(0) }
    LaunchedEffect(openCaptcha) {
        if (openCaptcha) {
            selectedTab = 0
            RecapLoginReturn.pending = false
            captchaOpenRequest++
            onOpenCaptchaConsumed()
        }
    }
    LaunchedEffect(openCharge) {
        if (openCharge) {
            selectedTab = 3
            onOpenChargeConsumed()
        }
    }
    LaunchedEffect(openCommentCleaner) {
        if (openCommentCleaner) {
            selectedTab = COMMENT_CLEANER_TAB
            onOpenCommentCleanerConsumed()
        }
    }
    LaunchedEffect(openGuestbook) {
        if (openGuestbook) {
            selectedTab = GUESTBOOK_TAB
            onOpenGuestbookConsumed()
        }
    }
    LaunchedEffect(openFastResult) {
        openFastResult?.let {
            selectedTab = 0
            RecapLoginReturn.pending = false
            proxyCleaner.requestJobResult(it)
            onOpenFastResultConsumed()
        }
    }
    // 로그인 직후 작업을 다 읽은 뒤(앱을 새로 켜 알림으로 들어온 경우) 요청한 결과 창을 연다.
    LaunchedEffect(proxyCleaner.jobResultRequest, proxyCleaner.accountId, proxyCleaner.isRefreshing,
        proxyCleaner.checkedAccountId, proxyCleaner.job?.id) { proxyCleaner.openRequestedJobResult() }
    val rankingRunning = com.dccleaner.app.ranking.GalleryRankingRunner.state.collectAsStateWithLifecycle().value is
        com.dccleaner.app.ranking.GalleryRankingState.Running
    val recapRunning = com.dccleaner.app.recap.MyRecapRunner.state.collectAsStateWithLifecycle().value is
        com.dccleaner.app.recap.MyRecapState.Loading
    val working = isServiceDeleting || serviceGuestbookIsSending || commentCleanerRunning ||
        proxyCleaner.job?.isActive == true || rankingRunning || recapRunning
    LaunchedEffect(working) { if (working) onWorkStarted() }

    LaunchedEffect(stoppedLoginId) {
        // 멈춘 삭제 알림으로 들어오면 클리너 탭을 열어 같은 설정으로 다시 시작하게 한다.
        val taskLoginId = stoppedLoginId ?: return@LaunchedEffect
        selectedTab = 0
        RecapLoginReturn.pending = false
        // 저장된 계정은 앱을 새로 켠 직후 아직 안 읽었을 수 있어 여기서 다시 읽는다.
        val accounts = withContext(session.storageDispatcher) { getSavedAccounts(appContext) } ?: savedAccounts
        when (val open = resumeTaskOpen(taskLoginId, cleaner.getUserId().takeIf { loginInfo != null }, accounts, id, pw, isLoggingIn)) {
            is ResumeTaskOpen.FillLogin -> {
                id = open.id
                pw = open.password
            }
            ResumeTaskOpen.LeaveLogin -> Unit
            is ResumeTaskOpen.OtherAccount -> otherAccountTaskName = open.name
        }
        onStoppedLoginConsumed()
    }
    otherAccountTaskName?.let { name ->
        AlertDialog(
            onDismissRequest = { otherAccountTaskName = null },
            title = { Text("다른 계정 작업이에요") },
            text = { Text("$name 계정으로 로그인해 다시 시작하면 멈춘 곳부터 지워요.".keepWords()) },
            confirmButton = { TextButton(onClick = { otherAccountTaskName = null }) { Text("닫기", color = uiColors.primary) } }
        )
    }

    // 앱 안 업데이트. 안드로이드는 새 APK를 브라우저로 받게 넘긴다(설치 권한 없이). 삭제·방명록·갤창랭킹 수집 중에는
    // 설치가 앱을 끄므로 막는다.
    val appUpdater = remember {
        AppUpdateController(
            platform = UpdatePlatform.ANDROID,
            currentVersion = BuildConfig.VERSION_NAME,
            workDir = java.io.File(context.cacheDir, "updates"),
            blockedReason = {
                if (serviceManager.isDeleting.value || isDeleting || serviceManager.isGuestbookSending.value) {
                    "삭제나 방명록 작업이 끝난 뒤에 업데이트해 주세요."
                } else if (GalleryRankingRunner.state.value is GalleryRankingState.Running) {
                    "갤창랭킹을 다 만든 뒤에 업데이트해 주세요."
                } else if (myRecapWork() == SubpageWork.RUNNING) {
                    // PC와 같게: 만드는 중에 새 앱을 설치하면 앱이 꺼져 진행이 사라진다.
                    "리캡을 다 만든 뒤에 업데이트해 주세요."
                } else if (userPostSearchWork() == SubpageWork.RUNNING) {
                    "반고닉 글 찾기가 끝나면 업데이트해 주세요."
                } else null
            },
            install = { InstallOutcome.Failed("이 기기에서는 앱 안에서 설치하지 않아요.") },
            openReleasePage = { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(RELEASE_PAGE_URL))) },
            openDownload = { asset -> context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(asset.url))) }
        )
    }

    // GitHub Releases에서 최신 버전 가져오기: 켤 때, 그 뒤엔 앱으로 돌아올 때 1시간이 지났으면 다시.
    // 확인은 화면 범위에서 돌려 다시 확인 신호(켜자마자 오는 ON_START 포함)가 끊지 않게 한다.
    val versionScope = rememberCoroutineScope()
    val versionRecheck = remember { com.dccleaner.app.update.ReleaseRecheck(versionScope) }
    LaunchedEffect(versionCheckRequest) {
        versionRecheck.request({ isCheckingVersion = it }) { latestVersion = it }
    }


    LaunchedEffect(isServiceDeleting, isServiceConnected) {
        if (!isServiceConnected) return@LaunchedEffect
        if (isServiceDeleting) {
            isDeleting = true
            if (serviceDeleteType == "posting" || serviceDeleteType == "comment") {
                switchEditedType(serviceDeleteType)
            }
            showDeleteConfirmDialog = false
            showDeleteProgressDialog = true
        } else if (!isServiceDeleting && isDeleting && !serviceIsCompleted) {
            isDeleting = false
            if (loginInfo == null && serviceTaskLoginId.isNotBlank()) id = serviceTaskLoginId
        }
    }

    LaunchedEffect(serviceDeleteType, isServiceDeleting) {
        if (isServiceDeleting &&
            (serviceDeleteType == "posting" || serviceDeleteType == "comment")
        ) {
            // 글+댓글 작업은 도중에 종류가 바뀌니, 화면도 그 종류 설정으로 맞바꾼다.
            switchEditedType(serviceDeleteType)
        }
    }

    LaunchedEffect(serviceTaskLoginId, isServiceDeleting) {
        if (isServiceDeleting && serviceTaskLoginId.isNotBlank()) {
            id = serviceTaskLoginId
        }
    }

    LaunchedEffect(serviceIsCompleted) {
        if (serviceIsCompleted) {
            isCompleted = true
            isDeleting = false
            // 클리너 탭에 있을 때만 결과 창을 띄운다. 다른 탭이면 완료 알림과 클리너 탭 "삭제 끝남" 바로 알린다(사용자 2026-11-23).
            if (selectedTab == 0) showDeleteProgressDialog = true
        }
    }

    LaunchedEffect(serviceProgress) {
        currentProgress = serviceProgress
    }

    LaunchedEffect(serviceCurrentGallery) {
        currentGallery = serviceCurrentGallery
    }

    LaunchedEffect(serviceCurrentGalleryEstimatedTimeLeft) {
        estimatedTimeLeft = serviceCurrentGalleryEstimatedTimeLeft
    }

    LaunchedEffect(serviceDeletedCount) {
        deletedPosts = serviceDeletedCount
    }

    LaunchedEffect(serviceTotalCount) {
        totalPosts = serviceTotalCount
    }

    LaunchedEffect(serviceDeleteLog) {
        deleteLog = serviceDeleteLog
    }

    LaunchedEffect(serviceErrorMessage) {
        serviceErrorMessage?.let { error ->
            errorMessage = error
            if (!serviceManager.isDeleting.value) isDeleting = false
            showDeleteProgressDialog = false
            showErrorDialog = true
            serviceManager.clearError()
        }
    }

    // 캡챠 상태 동기화는 제거 - 서비스 상태를 직접 사용
    // LaunchedEffect(serviceShowCaptchaDialog) {
    //     showCaptchaDialog = serviceShowCaptchaDialog
    // }

    // LaunchedEffect(serviceCaptchaFlag) {
    //     captchaFlag = serviceCaptchaFlag
    // }

    val coroutine = rememberCoroutineScope()


    val primaryColor = uiColors.primary
    val backgroundColor = uiColors.background
    val cardColor = uiColors.card
    val deleteUiActive = isServiceDeleting || isDeleting
    val displayedProgress = if (isServiceDeleting) serviceProgress else currentProgress
    val displayedGallery = if (isServiceDeleting) serviceCurrentGallery else currentGallery
    val displayedDeletedCount = if (isServiceDeleting) serviceDeletedCount else deletedPosts
    val displayedTotalCount = if (isServiceDeleting) serviceTotalCount else totalPosts
    val displayedDeleteLog = if (isServiceDeleting) serviceDeleteLog else deleteLog

    /** 못 지운 번호만 다시 지우는 작업을 시작한다. */
    fun startRetryTask(task: DeleteTaskProgress) {
        runningPhases = task.followUp?.let { listOf(task.deleteType, it.deleteType) } ?: emptyList()
        isDeleting = true
        isCompleted = false
        showDeleteProgressDialog = true
        deleteLog = emptyList()
        currentProgress = 0f
        deletedPosts = 0
        totalPosts = 0
        if (!serviceManager.startTask(cleaner, task)) {
            isDeleting = false
            showDeleteProgressDialog = false
        }
    }

    val screenState = DccleanerScreenState(
        uiColors = uiColors,
        isDarkTheme = isDarkTheme,
        id = id,
        pw = pw,
        loginInfo = loginInfo,
        saveLogin = saveLogin,
        savedAccounts = savedAccounts,
        isLoggingIn = isLoggingIn,
        sessionExpired = sessionExpired,
        deleteUiActive = deleteUiActive,
        runningLoginId = serviceTaskLoginId,
        stopTraceLoginId = stopTrace?.loginId?.takeIf { isServiceConnected },
        guestbookStopTraceLoginId = guestbookStopTrace?.loginId?.takeIf { isServiceConnected },
        displayedGallery = displayedGallery,
        displayedProgress = displayedProgress,
        displayedDeletedCount = displayedDeletedCount,
        itemCounts = itemCounts,
        runResult = runResult,
        stopReason = stopReason,
        profileImage = profileImage,
        displayedTotalCount = displayedTotalCount,
        displayedDeleteLog = displayedDeleteLog,
        selectedTab = selectedTab,
        developerMode = developerMode,
        commentCleanerRunning = commentCleanerRunning,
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
        currentVersion = BuildConfig.VERSION_NAME,
        isCheckingVersion = isCheckingVersion,
        appUpdate = appUpdater.state,
        showErrorDialog = showErrorDialog,
        errorMessage = errorMessage,
        isCheckingDeletionSession = isCheckingDeletionSession,
        showDeleteConfirmDialog = showDeleteConfirmDialog,
        activeFilters = deleteConditions.conditionLines(deleteType, deleteQuestionPosts),
        deleteBoth = deleteBoth,
        noDeleteTarget = noDeleteTarget,
        commentFirst = commentFirst,
        otherSelectedGallList = otherSelection(),
        otherPhase = phaseOf(otherTypeOf(deleteType)),
        otherActiveFilters = deleteConditions.conditionLines(otherTypeOf(deleteType), deleteQuestionPosts),
        runningPhases = runningPhases,
        showDeleteProgressDialog = showDeleteProgressDialog,
        progressDeleteType = deleteType,
        isCompleted = isCompleted,
        isDeleting = deleteUiActive,
        estimatedTimeLeft = estimatedTimeLeft,
        currentDeletionSpeedPerHour = serviceCurrentDeletionSpeedPerHour,
        speedSampleCount = serviceSpeedSampleCount,
        methodSpeedPerHour = serviceMethodSpeedPerHour,
        nextCaptchaEstimatedTimeLeft = serviceNextCaptchaEstimatedTimeLeft,
        isTwoCaptchaConfigured = serviceIsTwoCaptchaConfigured,
        showStopDeleteDialog = showStopDeleteDialog,
        showCaptchaDialog = serviceShowCaptchaDialog,
        captchaEpisode = serviceCaptchaEpisode,
        captchaOpenRequest = captchaOpenRequest,
        accountToDelete = accountToDelete,
        showDeleteAccountDialog = showDeleteAccountDialog,
        guestbookUserListText = guestbookUserListText,
        guestbookMessageText = guestbookMessageText,
        guestbookShowConfirmDialog = guestbookShowConfirmDialog,
        showGuestbookProgressDialog = showGuestbookProgressDialog,
        guestbookIsSending = serviceGuestbookIsSending,
        guestbookProgressDone = serviceGuestbookProgressDone,
        guestbookProgressTotal = serviceGuestbookProgressTotal,
        guestbookSuccessCount = serviceGuestbookSuccessCount,
        guestbookFailCount = serviceGuestbookFailCount,
        guestbookFailedIds = serviceGuestbookProgress.failedIds,
        guestbookFailReasons = serviceGuestbookProgress.failReasons,
        guestbookAutoStopReason = serviceGuestbookProgress.autoStopReason,
        guestbookCacheEnabled = true,
        guestbookCachedUserCount = guestbookCachedUserCount,
        restrictedPending = restrictedPending
    )
    // 지금 보고 있는 화면을 알림 쪽에 알린다. 앱이 맨 앞인지는 아래 생명주기 관찰이 바로 바꾼다.
    val proxyProgressShown = proxyCleaner.showProgress && proxyCleaner.job != null
    SideEffect { screenState.publishScreensInView(proxyProgressShown) }
    // 그 화면을 열면 이미 와 있던 알림을 지운다(결과가 화면에 있다).
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsState()
    val resumed = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val loggedIn = loginInfo != null
    LaunchedEffect(resumed, selectedTab, loggedIn) {
        if (!resumed) return@LaunchedEffect
        when (selectedTab) {
            RANKING_TAB -> GalleryRankingService.cancelResultNotification(appContext)
            RECAP_TAB -> com.dccleaner.app.recap.MyRecapService.cancelResultNotification(appContext)
            0 -> if (loggedIn) DcCleanerNotifier(appContext).cancelDeletionResultNotifications(serviceTaskLoginId.ifBlank { loginInfo?.userId })
            GUESTBOOK_TAB -> DcCleanerNotifier(appContext).cancelGuestbookNotification()
            3 -> DcCleanerNotifier(appContext).cancelChargeNotification()
            COMMENT_CLEANER_TAB -> DcCleanerNotifier(appContext).cancelCommentCleanerFailingNotification()
        }
    }

    // 갤러리 목록을 못 받았을 때 클리너 탭의 "다시 불러오기"가 쓴다.
    // 댓글 자동 정리·방명록 등은 더보기 안의 화면이라 뒤로 가기를 누르면 더보기로 돌아간다.
    // 로그인 전에 연 갤창랭킹·반고닉 글 찾기는 로그인 화면으로 돌아간다(입력하던 아이디는 그대로).
    // 다른 계정의 삭제가 돌아 "삭제 작업" 화면만 보일 때는 뒤의 탭을 바꾸지 않는다(PC와 같다).
    val deleteBlocksScreen = deleteUiActive && (loginInfo == null ||
        (serviceTaskLoginId.isNotBlank() && !serviceTaskLoginId.equals(loginInfo?.userId, ignoreCase = true)))
    val backTarget = backTab(loginInfo != null, deleteBlocksScreen, selectedTab, RecapLoginReturn.pending)
    BackHandler(enabled = backTarget != null) {
        backTarget?.let { selectedTab = it }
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
            val selection = if (type == deleteType) selectedGallList else otherSelection()
            if (selection.isEmpty()) {
                errorMessage = when {
                    !deleteBoth -> "삭제할 갤러리를 먼저 골라 주세요."
                    type == "posting" -> "게시글을 지울 갤러리를 먼저 골라 주세요."
                    else -> "댓글을 지울 갤러리를 먼저 골라 주세요."
                }
                showErrorDialog = true
                return
            }
        }
        if (!types.all(::phaseHasCompleteMap)) {
            errorMessage = "갤러리 목록을 불러온 뒤 다시 시도해 주세요."
            showErrorDialog = true
            return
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

    CompositionLocalProvider(LocalGalleryListReload provides GalleryListReload(
        postCount = loginInfo?.article_num?.filter(Char::isDigit)?.toIntOrNull() ?: 0,
        commentCount = loginInfo?.comment_num?.filter(Char::isDigit)?.toIntOrNull() ?: 0,
        loading = galleryListLoading || isLoggingIn,
        reload = { requestUserDataRefresh() }
    )) {
    PublishShownDeleteProgress(screenState)
    DccleanerScreenContent(
        state = screenState,
        actions = DccleanerScreenActions(
            onDarkThemeChange = onDarkThemeChange,
            onIdChange = { id = it },
            onPwChange = { pw = it },
            onSaveLoginChange = { saveLogin = it },
            onSavedAccountClick = { account ->
                id = account.id
                pw = account.password
            },
            onDeleteSavedAccountClick = { account ->
                accountToDelete = account
                showDeleteAccountDialog = true
            },
            onLoginClick = {
                coroutine.launch {
                    id = id.trim()
                    isLoggingIn = true
                    val success = cleaner.login(id, pw, mobile = developerMode)
                    if (!success) {
                        Log.w("DcinsideScreen", "로그인 실패 감지")
                        errorMessage = if (cleaner.lastLoginUnreachable) LOGIN_UNREACHABLE_MESSAGE
                            else "로그인에 실패했어요.\n아이디와 비밀번호를 확인해 주세요.\n디시인사이드 2단계 인증이 켜져 있으면 끄고 다시 시도해 주세요."
                        showErrorDialog = true
                        isLoggingIn = false
                        return@launch
                    }
                    // 내 정보는 한 번만 읽어 화면과 저장할 계정 이름에 같이 쓴다.
                    val userInfo = cleaner.refreshUserInfo(loginInfo)
                    // 지난번과 다른 계정으로 로그인하면(세션 만료 뒤 등) 삭제 제한 말머리 글도 지우기를 끈다. 같은 계정이면 고른 그대로 둔다.
                    if (!cleaner.getUserId().equals(questionPostsAccount, ignoreCase = true)) deleteQuestionPosts = false
                    questionPostsAccount = cleaner.getUserId()
                    if (saveLogin && id.isNotBlank() && pw.isNotBlank()) {
                        val updatedAccounts = withContext(session.storageDispatcher) {
                            addSavedAccount(appContext, SavedAccount(id, pw, userInfo.nickname))
                        }
                        if (updatedAccounts != null) {
                            savedAccounts = updatedAccounts
                        } else {
                            snackbarHostState.showSnackbar("로그인 정보를 저장하지 못했어요.")
                        }
                    }
                    loginInfo = userInfo
                    sessionExpired = false
                    CommentCleanerLog.useAccount(cleaner.getUserId())
                    // 로그인 직후 목록을 잠깐 못 받으면(500 등) 빈 목록으로 두지 않고 한 번 더 받는다.
                    val posting = cleaner.getGallList("posting").let { if (it is GallListResult.Blocked) { delay(2_000); cleaner.getGallList("posting") } else it }
                    if (posting is GallListResult.SessionExpired) {
                        handleExpiredGallListSession()
                        return@launch
                    }
                    val comment = cleaner.getGallList("comment").let { if (it is GallListResult.Blocked) { delay(2_000); cleaner.getGallList("comment") } else it }
                    if (comment is GallListResult.SessionExpired) {
                        handleExpiredGallListSession()
                        return@launch
                    }
                    postingGallList = (posting as? GallListResult.Success)?.galleries ?: emptyMap()
                    commentGallList = (comment as? GallListResult.Success)?.galleries ?: emptyMap()
                    restoreSavedGallerySelection()
                    isLoggingIn = false
                }
            },
            onLogoutClick = {
                if (!isLoggingOut) coroutine.launch {
                    isLoggingOut = true
                    logoutStarted = true
                    try {
                        deletionSessionCheckJob?.cancelAndJoin()
                        serviceManager.stopForLogout()
                        cleaner.clearSession()
                        suspendCancellableCoroutine<Unit> { continuation ->
                            CookieManager.getInstance().removeAllCookies { continuation.resume(Unit) }
                        }
                        // 로그아웃에 성공했을 때만 만들던 갤창랭킹·찾던 글·리캡과 결과를 지운다(실패하면 그대로 둔다).
                        clearGalleryRanking()
                        clearUserPostSearch()
                        clearMyRecap()
                        withContext(Dispatchers.IO) { GuestbookDrafts.clearAll() }
                        CommentCleanerLog.useAccount(null)
                        val activity = context as Activity
                        activity.startActivity(DcCleanerNotifier.launcherIntent(activity))
                        activity.finish()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        logoutStarted = false
                        errorMessage = error.message ?: "로그아웃하지 못했어요. 다시 시도해 주세요."
                        showErrorDialog = true
                    } finally {
                        isLoggingOut = false
                    }
                }
            },
            onStopRunningClick = { showStopDeleteDialog = true },
            onTabChange = { selectedTab = it },
            onDeveloperModeToggle = {
                developerMode = !developerMode
                saveDeveloperMode(appContext, developerMode)
            },
            onRemoteDeletionFinished = ::requestUserDataRefresh,
            // 백그라운드에서는 화면이 얼어 확인하지 못하므로 포그라운드 서비스가 확인하고 알린다.
            // 메시지를 확인받은 뒤 신청 창을 닫으면 멈추지 않는다(PC처럼 닫은 뒤에도 "충전됐어요"를 알린다). 서비스는 충전되거나 제한 시간이 지나면 스스로 끝난다.
            onChargeWaiting = { purchase ->
                if (purchase != null) {
                    ChargeReminder.cancel(appContext)
                    ChargeWatchService.start(appContext, purchase.id, purchase.amountWon, purchase.creditedCount, purchase.code)
                    onWorkStarted()
                }
            },
            // 메시지를 보내기 전에 닫았으면 확인을 멈추고("코드를 보내 주세요" 상시 알림도 내린다) 15분 뒤 알림 한 번으로 넘긴다.
            onChargeClosedUnsent = {
                ChargeWatchService.stop(it.id)
                ChargeReminder.schedule(appContext, it)
            },
            onChargeDialogShown = { ScreenInView.chargeDialogShown = it },
            onStopForProxyHandOff = {
                serviceManager.stopForHandOff().also { stopped -> if (stopped) runningPhases = emptyList() }
            },
            onStartCommentCleaner = { keywords, intervalSeconds, monitorMinutes ->
                // 로그아웃·세션 만료로 화면이 닫히며 고친 것을 넘길 때 다시 켜지 않는다.
                if (loginInfo != null && !logoutStarted) {
                    serviceManager.startCommentCleaner(cleaner, keywords, intervalSeconds, monitorMinutes)
                }
            },
            onStopCommentCleaner = serviceManager::stopCommentCleaner,
            onDeleteTypeChange = { newDeleteType ->
                switchEditedType(newDeleteType)
            },
            onDeleteTargetsChange = { targets ->
                noDeleteTarget = targets.isEmpty()
                deleteBoth = targets.size == 2
                // 하나만 남으면 그 종류를 지울 대상(=설정 중인 종류)으로 맞춘다.
                targets.singleOrNull()?.let { if (it != deleteType) switchEditedType(it) }
                saveDeleteTargets(appContext, targets)
            },
            onCommentFirstChange = {
                commentFirst = it
                saveDeleteCommentFirst(appContext, it)
            },
            onTwocaptchaKeyChange = {
                twocaptchaKey = it
                if (it.isBlank()) {
                    coroutine.launch(session.storageDispatcher) { removeSavedTwoCaptchaKey(appContext) }
                    cleaner.restore2CaptchaKey("")
                    // 도는 작업도 키를 지운 상태로 맞춘다(진행 화면 표시·다음 단계·이어 하기에 옛 키가 남지 않게).
                    serviceManager.useTwoCaptchaKey("")
                }
            },
            onTwocaptchaValidChange = { isTwocaptchaValid = it },
            onIsCheckingTwocaptchaChange = { isCheckingTwocaptcha = it },
            onTwoCaptchaOffChange = { off ->
                twoCaptchaOff = off
                saveTwoCaptchaOff(appContext, off)
                // 도는 삭제(캡챠를 기다리는 중 포함)에도 바로 적용한다. 키를 쓰면 기다리던 캡챠를 바로 푼다.
                cleaner.restore2CaptchaKey(activeTwoCaptchaKey())
                serviceManager.useTwoCaptchaKey(activeTwoCaptchaKey())
            },
            onShowDeleteDialog = { openStartDeletionDialog() },
            onDismissStopTrace = {
                stopTrace = null
                stopTraceStore.save(null)
            },
            onDismissGuestbookStopTrace = {
                guestbookStopTrace = null
                coroutine.launch(Dispatchers.IO) { guestbookStopTraceStore.save(null) }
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
                saveRecordGuestbookLog(appContext, enabled)
            },
            onCaptchaSectionPosition = { captchaSectionScrollY = it },
            onDeleteOptionsSectionPosition = { deleteOptionsSectionScrollY = it },
            onFilterOptionsSectionPosition = { filterOptionsSectionScrollY = it },
            onValidateTwocaptchaKey = { key ->
                (cleaner.check2CaptchaKey(key) == true).also { valid ->
                    if (valid) {
                        // 키를 새로 확인했으면 쓰려는 것이다(쓰지 않음을 푼다).
                        if (twoCaptchaOff) { twoCaptchaOff = false; saveTwoCaptchaOff(appContext, false) }
                        twoCaptchaKeyAfterCheck(key, twocaptchaKey, true, twoCaptchaOff)?.let {
                            cleaner.restore2CaptchaKey(it)
                            serviceManager.useTwoCaptchaKey(it)
                        }
                    }
                }
            },
            onOpenUpdate = { appUpdater.start(coroutine) },
            onDismissAppUpdate = appUpdater::dismiss,
            onCancelAppUpdate = appUpdater::cancel,
            onOpenReleasePage = { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(RELEASE_PAGE_URL))) },
            onDismissError = { showErrorDialog = false },
            onConfirmStartDeletion = {
                showDeleteConfirmDialog = false
                coroutine.launch startDeletion@{
                    deletionSessionCheckJob = null
                    isCheckingDeletionSession = false
                    val preferredFirst = if (!deleteBoth) deleteType else if (commentFirst) "comment" else "posting"
                    val types = DeleteTaskStartValidator.typesToDelete(
                        listOfNotNull(preferredFirst, otherTypeOf(preferredFirst).takeIf { deleteBoth }), ::gallListOf, loginInfo)
                    val firstType = types.first()
                    val secondType = types.getOrNull(1)
                    if (!types.all(::phaseHasCompleteMap)) {
                        errorMessage = "갤러리 목록을 불러온 뒤 다시 시도해 주세요."
                        showErrorDialog = true
                        return@startDeletion
                    }
                    val first = phaseOf(firstType)
                    val followUp = secondType?.let(::phaseOf)
                    runningPhases = if (followUp != null) listOf(firstType, followUp.deleteType) else emptyList()
                    isDeleting = true
                    isCompleted = false
                    showDeleteProgressDialog = true
                    deleteLog = emptyList()
                    currentProgress = 0f
                    deletedPosts = 0
                    totalPosts = 0
                    val started = serviceManager.startDeletion(
                        cleaner = cleaner,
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
                        recordGuestbookLog = recordGuestbookLog,
                        followUp = followUp,
                        dateRecentOnly = first.dateRecentOnly
                    )
                    if (!started) {
                        isDeleting = false
                        showDeleteProgressDialog = false
                        runningPhases = emptyList()
                    }
                }
            },
            onDismissStartDeletion = {
                deletionSessionCheckJob?.cancel()
                deletionSessionCheckJob = null
                isCheckingDeletionSession = false
                showDeleteConfirmDialog = false
            },
            onOpenDeleteProgress = { showDeleteProgressDialog = true },
            onCloseDeleteProgress = close@{
                showDeleteProgressDialog = false
                // 삭제 중에 닫으면 창만 숨긴다. 진행 값은 서비스가 끝날 때 정리한다.
                if (deleteUiActive) return@close
                currentProgress = 0f
                deletedPosts = 0
                totalPosts = 0
                estimatedTimeLeft = 0L
                isCompleted = false
            },
            onCompleteDeleteProgress = {
                showDeleteProgressDialog = false
                serviceManager.dismissDeletionNotification()
                runningPhases = emptyList()
                currentProgress = 0f
                deletedPosts = 0
                totalPosts = 0
                estimatedTimeLeft = 0L
                isCompleted = false
            },
            onStopDeleteRequest = { showStopDeleteDialog = true },
            onConfirmStopDelete = {
                showStopDeleteDialog = false
                serviceManager.stopDeletion()
                deleteLog = deleteLog + "🛑 사용자에 의해 중단됨"
            },
            onDismissStopDelete = { showStopDeleteDialog = false },
            onOpenGallogForCaptcha = {
                val userId = serviceTaskLoginId.ifBlank { serviceManager.getCurrentTaskLoginId() }.ifBlank { cleaner.getUserId() }
                if (userId.isNotEmpty()) context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://gallog.dcinside.com/$userId")))
            },
            onRetryFailed = retry@{
                val task = runResult?.takeIf { it.loginId == cleaner.getUserId() }?.retryTask(activeTwoCaptchaKey()) ?: return@retry
                if (!serviceManager.isDeleting.value) startRetryTask(task)
            },
            onAnswerRestricted = { gallery, delete ->
                // 작업이 끝난 뒤의 삭제는 저장해 둔 글 번호만 지우는 새 작업으로 처리한다.
                val targets = restrictedPending.filter { gallery == RESTRICTED_ALL_GALLERIES || it.key == gallery }
                serviceManager.answerRestricted(gallery, delete)
                if (delete && !serviceManager.isDeleting.value && targets.isNotEmpty()) {
                    runningPhases = emptyList()
                    isDeleting = true
                    isCompleted = false
                    showDeleteProgressDialog = true
                    deleteLog = emptyList()
                    currentProgress = 0f
                    deletedPosts = 0
                    totalPosts = 0
                    val started = serviceManager.startDeletion(
                        cleaner = cleaner,
                        selectedGalleries = targets.map { it.key },
                        deleteType = "posting",
                        galleryMap = targets.associate { it.key to it.name },
                        twoCaptchaApiKey = activeTwoCaptchaKey(),
                        deleteQuestionPosts = true,
                        // 저장분만 다시 지우는 작업이라 방명록은 원래 작업에서 이미 남겼다.
                        recordGuestbookLog = false,
                        restrictedPostNumbers = targets.flatMap { it.postNumbers }
                    )
                    if (!started) {
                        isDeleting = false
                        showDeleteProgressDialog = false
                    }
                }
            },
            onOpenAutoCaptchaGuide = {
                openLink(context, "https://dccleaner3.github.io/dccleaner/help#captcha-auto", isDarkTheme)
            },
            onConfirmDeleteAccount = {
                val account = accountToDelete
                showDeleteAccountDialog = false
                accountToDelete = null
                if (account != null) coroutine.launch {
                    val updatedAccounts = withContext(session.storageDispatcher) { removeSavedAccount(appContext, account.id) }
                    if (updatedAccounts != null) savedAccounts = updatedAccounts
                    else {
                        errorMessage = "저장된 계정을 삭제하지 못했어요. 기존 데이터는 그대로 있어요."
                        showErrorDialog = true
                    }
                }
            },
            onDismissDeleteAccount = {
                showDeleteAccountDialog = false
                accountToDelete = null
            },
            onGuestbookUserListTextChange = { guestbookUserListText = it },
            onGuestbookMessageTextChange = { guestbookMessageText = it },
            onGuestbookShowConfirmDialogChange = { guestbookShowConfirmDialog = it },
            onCloseGuestbookProgress = { showGuestbookProgressDialog = false },
            onOpenGuestbookProgress = { showGuestbookProgressDialog = true },
            onStopGuestbookSend = serviceManager::stopGuestbook,
            onGuestbookIsSendingChange = { },
            onGuestbookProgressDoneChange = { },
            onGuestbookProgressTotalChange = { },
            onGuestbookSuccessCountChange = { },
            onGuestbookFailCountChange = { },
            onFilterGuestbookCachedUsers = { userIds ->
                val cachedUserIds = guestbookSentUserCache.loadUserIds(cleaner.getUserId())
                withContext(Dispatchers.Default) { filterUnsentUsers(userIds, cachedUserIds) }
            },
            onClearGuestbookCachedUsers = {
                guestbookSentUserCache.clear(cleaner.getUserId()).also { cleared ->
                    if (cleared) guestbookCachedUserCount = 0
                }
            },
            onResolveGuestbookUserList = { url -> GuestbookUserListFetcher.fetch(url) },
            onStartGuestbookSend = { ids, message ->
                if (serviceManager.startGuestbook(cleaner, ids, message)) {
                    showGuestbookProgressDialog = true
                }
            }
        ),
        snackbarHostState = snackbarHostState,
        coroutineScope = coroutine,
        localBannerJson = if (BuildConfig.DEBUG) BuildConfig.LOCAL_AD_JSON else null,
        applySystemBarsPadding = true,
        proxyCleaner = proxyCleaner
    )
    }
    if (isLoggingOut) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("로그아웃 중") },
            text = { Text("진행 중인 요청을 멈추고 있어요.") },
            confirmButton = {},
            properties = androidx.compose.ui.window.DialogProperties(
                dismissOnBackPress = false, dismissOnClickOutside = false
            )
        )
    }

}

private const val RELEASE_PAGE_URL = "https://github.com/dccleaner3/dccleaner/releases"

/** 멈춘 삭제 알림을 눌렀을 때 할 일. */
internal sealed interface ResumeTaskOpen {
    /** 로그아웃 상태: 그 작업 계정으로 로그인 칸을 채운다. */
    data class FillLogin(val id: String, val password: String) : ResumeTaskOpen {
        override fun toString() = "FillLogin(id=$id, password=${if (password.isEmpty()) "" else "***"})"
    }
    /** 로그인 칸·로그인을 그대로 둔다(같은 계정이면 그 작업 카드에 초점, 로그인 요청 중이면 칸을 바꾸지 않음). */
    data object LeaveLogin : ResumeTaskOpen
    /** 다른 계정으로 로그인 중: 로그인은 건드리지 않고 안내만. [name]은 저장된 계정의 닉네임, 없으면 아이디. */
    data class OtherAccount(val name: String) : ResumeTaskOpen
}

/**
 * [loggedInId]는 로그인 중인 아이디(로그아웃이면 null). 로그아웃 상태면 비밀번호는 저장된 계정 것을 채우고, 저장된 게 없으면
 * 칸의 아이디([currentId])가 작업 아이디와 같을 때만 지금 비밀번호를 두고 아니면 비운다(다른 계정 비밀번호가 남지 않게).
 * 로그인 요청 중([loggingIn])이면 칸을 바꾸지 않는다(보내는 중인 아이디·비밀번호와 저장 계정이 섞이지 않게).
 */
internal fun resumeTaskOpen(
    taskLoginId: String, loggedInId: String?, savedAccounts: List<SavedAccount>,
    currentId: String, currentPassword: String, loggingIn: Boolean
): ResumeTaskOpen {
    val saved = savedAccounts.firstOrNull { it.id.equals(taskLoginId, ignoreCase = true) }
    return when {
        loggedInId.isNullOrBlank() && loggingIn -> ResumeTaskOpen.LeaveLogin
        loggedInId.isNullOrBlank() -> ResumeTaskOpen.FillLogin(taskLoginId,
            saved?.password ?: currentPassword.takeIf { currentId.equals(taskLoginId, ignoreCase = true) }.orEmpty())
        loggedInId.equals(taskLoginId, ignoreCase = true) -> ResumeTaskOpen.LeaveLogin
        else -> ResumeTaskOpen.OtherAccount(saved?.nickname?.takeIf(String::isNotBlank) ?: taskLoginId)
    }
}

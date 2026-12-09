package com.dccleaner.app.ui

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.dccleaner.app.model.CreditLedgerEntry
import com.dccleaner.app.model.CreditPurchase
import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.model.ProxyCleanerPricingTier
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.model.ProxyJobConfig
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.platform.ProxyCleanerBackend
import com.dccleaner.app.platform.ProxyCleanerStorage
import com.dccleaner.app.ui.cleaner.GalleryListReload
import com.dccleaner.app.ui.cleaner.LocalGalleryListReload
import com.dccleaner.app.ui.proxy.ProxyCleanerController
import com.dccleaner.app.ui.screen.DccleanerScreenActions
import com.dccleaner.app.ui.screen.DccleanerScreenContent
import com.dccleaner.app.ui.screen.DccleanerScreenState
import com.dccleaner.app.ui.theme.DccleanerTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

/**
 * 탭 바 위에 고정한 시작 버튼이 로그인 직후 값이 바뀌어도 따라오는지(2026-12-09 기기 녹화: 목록을 다 받았는데
 * "갤러리 목록 불러오는 중"에 멈추고 충전 탭을 갔다 와야 풀림). 데스크톱에서는 재현되지 않아 안드로이드에서 본다.
 */
class PinnedBottomBarRefreshTest {
    @get:Rule val compose = createComposeRule()
    private val galls = linkedMapOf("g1" to "싱글벙글", "g2" to "롤토체스", "g3" to "국내 주식", "g4" to "야구", "g5" to "프로그래밍")
    private val pricing = ProxyCleanerPricing(0.3, 3_000, 2.5, listOf(ProxyCleanerPricingTier(1, 15_000, 1.0),
        ProxyCleanerPricingTier(15_001, 50_000, 0.5), ProxyCleanerPricingTier(50_001, null, 0.3)), "https://open.kakao.com/o/x")

    private fun base(dark: Boolean) = DccleanerScreenState(
        uiColors = dccleanerUiColors(dark), isDarkTheme = dark, id = "", pw = "",
        loginInfo = UserInfo("롤토장인", "3812", "15204", "cling2258"),
        saveLogin = true, savedAccounts = emptyList(), isLoggingIn = false, sessionExpired = false,
        deleteUiActive = false, runningLoginId = "", displayedGallery = "", displayedProgress = 0f, displayedDeletedCount = 0,
        displayedTotalCount = 0, displayedDeleteLog = emptyList(), interruptedTasks = emptyList(), resumeEnabled = true,
        restoringTaskId = null, focusedTaskId = null, restoringMessage = "", selectedTab = 0, developerMode = false,
        commentCleanerRunning = false, postingGallList = galls, commentGallList = galls, deleteType = "posting",
        selectedGallList = galls.keys.toList(), twocaptchaKey = "", isTwocaptchaValid = null, isCheckingTwocaptcha = false,
        minRecommendToKeep = "10", minCommentToKeep = "5", minViewToKeep = "1000", recommendFilterEnabled = false,
        commentFilterEnabled = false, viewFilterEnabled = false, postContentFilterEnabled = false, postContentRegex = "",
        postContentRegexNegate = false, myPostFilterEnabled = false, dcconOnlyFilterEnabled = false, commentContentFilterEnabled = false,
        commentContentRegex = "", commentContentRegexNegate = false, dateFilterEnabled = false, deleteNewestFirst = false,
        deleteQuestionPosts = false, minPostAgeDaysToDelete = "30", dateRecentOnly = false, recordGuestbookLog = false,
        latestVersion = null, currentVersion = "2.10.0", isCheckingVersion = false, showErrorDialog = false, errorMessage = "",
        deleteTaskToRemove = null, isCheckingDeletionSession = false, showDeleteConfirmDialog = false, activeFilters = emptyList(),
        showDeleteProgressDialog = false, progressDeleteType = "posting", deleteBoth = true, otherSelectedGallList = galls.keys.toList(),
        isCompleted = false, isDeleting = false, estimatedTimeLeft = 0, currentDeletionSpeedPerHour = 0, nextCaptchaEstimatedTimeLeft = 0,
        isTwoCaptchaConfigured = false, showStopDeleteDialog = false, showCaptchaDialog = false, accountToDelete = null,
        showDeleteAccountDialog = false, guestbookUserListText = "", guestbookMessageText = "", guestbookShowConfirmDialog = false,
        showGuestbookProgressDialog = false, guestbookIsSending = false, guestbookProgressDone = 0, guestbookProgressTotal = 0,
        guestbookSuccessCount = 0, guestbookFailCount = 0, guestbookCacheEnabled = true, guestbookCachedUserCount = 0
    )

    private class FakeBackend(val bal: Long, val job: ProxyJob?, val pending: CreditPurchase?) : ProxyCleanerBackend {
        override suspend fun ensureUserCode() = "CODE"
        override suspend fun createUserCode() = "CODE"
        override suspend fun balance(): Long = if (bal < 0) throw RuntimeException("x") else bal
        override suspend fun createPurchase(requestedCount: Int, requestId: String): CreditPurchase = error("no")
        override suspend fun pendingPurchase(requestedCount: Int?, minRemainingMillis: Long) = pending?.let { it to false }
        override suspend fun ledger() = emptyList<CreditLedgerEntry>()
        override suspend fun latestJob(accountId: String?): ProxyJob? = job
        override suspend fun startJob(deleteType: String, config: ProxyJobConfig, userId: String, password: String) = "j"
        override suspend fun cancelJob(jobId: String) = Unit
        override suspend fun answerRestricted(jobId: String, gallery: String, delete: Boolean) = Unit
        override fun logEvent(name: String, props: Map<String, String>) = Unit
    }

    private object NoStorage : ProxyCleanerStorage {
        override fun readRefreshToken(): String? = "t"
        override fun writeRefreshToken(token: String) = Unit
        override fun hasConsent() = true
        override fun saveConsent() = Unit
    }

    private val actions = DccleanerScreenActions(
        onDarkThemeChange = {}, onIdChange = {}, onPwChange = {}, onSaveLoginChange = {}, onSavedAccountClick = {},
        onDeleteSavedAccountClick = {}, onLoginClick = {}, onLogoutClick = {}, onStopRunningClick = {}, onResumeTask = {},
        onDeleteTask = {}, onDeleteAllTasks = {}, onTabChange = {}, onDeveloperModeToggle = {}, onStartCommentCleaner = { _, _, _ -> },
        onStopCommentCleaner = {}, onDeleteTypeChange = {}, onTwocaptchaKeyChange = {}, onTwocaptchaValidChange = {},
        onIsCheckingTwocaptchaChange = {}, onShowDeleteDialog = {}, onSelectedGallListChange = {}, onMinRecommendToKeepChange = {},
        onMinCommentToKeepChange = {}, onMinViewToKeepChange = {}, onRecommendFilterEnabledChange = {}, onCommentFilterEnabledChange = {},
        onViewFilterEnabledChange = {}, onPostContentFilterEnabledChange = {}, onPostContentRegexChange = {}, onPostContentRegexNegateChange = {},
        onMyPostFilterEnabledChange = {}, onDcconOnlyFilterEnabledChange = {}, onCommentContentFilterEnabledChange = {},
        onCommentContentRegexChange = {}, onCommentContentRegexNegateChange = {}, onDateFilterEnabledChange = {}, onDeleteNewestFirstChange = {},
        onDeleteQuestionPostsChange = {}, onResetConditions = {}, onMinPostAgeDaysToDeleteChange = {}, onDateRecentOnlyChange = {},
        onRecordGuestbookLogChange = {}, onCaptchaSectionPosition = {}, onDeleteOptionsSectionPosition = {}, onFilterOptionsSectionPosition = {},
        onValidateTwocaptchaKey = { false }, onOpenUpdate = {}, onDismissError = {}, onConfirmDeleteTaskRecord = {},
        onDismissDeleteTaskRecord = {}, onConfirmStartDeletion = {}, onDismissStartDeletion = {}, onCloseDeleteProgress = {},
        onOpenDeleteProgress = {}, onCompleteDeleteProgress = {}, onStopDeleteRequest = {}, onConfirmStopDelete = {},
        onDismissStopDelete = {}, onOpenGallogForCaptcha = {}, onOpenAutoCaptchaGuide = {}, onConfirmDeleteAccount = {},
        onDismissDeleteAccount = {}, onGuestbookUserListTextChange = {}, onGuestbookMessageTextChange = {},
        onGuestbookShowConfirmDialogChange = {}, onCloseGuestbookProgress = {}, onGuestbookIsSendingChange = {},
        onGuestbookProgressDoneChange = {}, onGuestbookProgressTotalChange = {}, onGuestbookSuccessCountChange = {},
        onGuestbookFailCountChange = {}, onFilterGuestbookCachedUsers = { com.dccleaner.app.ui.guestbook.GuestbookCacheFilterResult(it, 0) },
        onClearGuestbookCachedUsers = { true }, onResolveGuestbookUserList = { it }, onStartGuestbookSend = { _, _ -> }
    )


    @Test fun startButtonFollowsLoginLoading() {
        var st by mutableStateOf(base(true).copy(loginInfo = null, isLoggingIn = true))
        var loading by mutableStateOf(false)
        val c = ProxyCleanerController(FakeBackend(1_687_101L, null, null), NoStorage)
        c.javaClass.methods.first { it.name.startsWith("setPricing") }.invoke(c, pricing)
        compose.setContent {
            DccleanerTheme(darkTheme = true) {
                CompositionLocalProvider(LocalGalleryListReload provides GalleryListReload(3812, 15204, loading) {}) {
                    DccleanerScreenContent(st, actions, proxyCleaner = c, applySystemBarsPadding = true)
                }
            }
        }
        // 로그인 직후: 목록이 비었고 불러오는 중. 잔고 확인은 화면이 알아서 한다.
        compose.runOnIdle {
            loading = true
            st = st.copy(loginInfo = UserInfo("롤토장인", "3812", "15204", "cling2258"),
                postingGallList = emptyMap(), commentGallList = emptyMap(), selectedGallList = emptyList(), otherSelectedGallList = emptyList())
        }
        compose.waitForIdle()
        // 목록이 오면 탭을 옮기지 않아도 버튼이 바로 바뀐다.
        compose.runOnIdle {
            loading = false
            st = st.copy(isLoggingIn = false, postingGallList = galls, commentGallList = galls,
                selectedGallList = galls.keys.toList(), otherSelectedGallList = galls.keys.toList())
        }
        compose.waitForIdle()
        compose.onNodeWithText("게시글·댓글 함께 초고속 삭제", useUnmergedTree = true).assertExists()
        compose.onNodeWithText("갤러리 목록 불러오는 중", useUnmergedTree = true).assertDoesNotExist()
    }
}

package com.dccleaner.app.ui.screen

import com.dccleaner.app.runtime.LOGIN_LOST_STOP_MESSAGE
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.dccleaner.app.model.CreditLedgerEntry
import com.dccleaner.app.model.CreditPurchase
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.model.ProxyJobConfig
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.platform.ProxyCleanerBackend
import com.dccleaner.app.platform.ProxyCleanerStorage
import com.dccleaner.app.ui.guestbook.GuestbookCacheFilterResult
import com.dccleaner.app.ui.proxy.ProxyCleanerController
import com.dccleaner.app.ui.theme.DccleanerTheme
import com.dccleaner.app.ui.theme.EARLY_PRESS_MILLIS
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 시작 창에서 확인한 뒤 비밀번호 창이 떠 있는 사이 목록이 새로 받아지면, 확인하지 않은 것을 지우지 않고 시작 창을 다시 연다. */
class ProxyStartFlowTest {
    private class Backend : ProxyCleanerBackend {
        val started = mutableListOf<Pair<String, ProxyJobConfig>>()
        override suspend fun ensureUserCode() = "CODE"
        override suspend fun createUserCode() = "CODE"
        override suspend fun balance() = 5_000L
        override suspend fun createPurchase(requestedCount: Int, requestId: String): CreditPurchase = error("no")
        override suspend fun pendingPurchase(requestedCount: Int?, minRemainingMillis: Long): Pair<CreditPurchase, Boolean>? = null
        override suspend fun ledger() = emptyList<CreditLedgerEntry>()
        override suspend fun latestJob(accountId: String?): ProxyJob? = null
        override suspend fun startJob(deleteType: String, config: ProxyJobConfig, userId: String, password: String): String {
            started += deleteType to config
            return "j"
        }
        override suspend fun cancelJob(jobId: String) = Unit
        override suspend fun answerRestricted(jobId: String, gallery: String, delete: Boolean) = Unit
        override fun logEvent(name: String, props: Map<String, String>) = Unit
    }

    private object Storage : ProxyCleanerStorage {
        override fun readRefreshToken(): String? = null
        override fun writeRefreshToken(token: String) = Unit
        override fun hasConsent() = true
        override fun saveConsent() = Unit
    }

    private inner class Screen(first: DccleanerScreenState) {
        var state by mutableStateOf(first.copy(loginInfo = first.loginInfo!!.copy(userId = "user"), showDeleteConfirmDialog = true))
        val backend = Backend()
        val controller = ProxyCleanerController(backend, Storage, fetchPricing = { null }).also {
            it.accountId = "user"
            runBlocking { it.refresh() }
        }
        val scene = ImageComposeScene(width = 800, height = 1000, density = Density(1f)) {
            DccleanerTheme(darkTheme = false) { DccleanerScreenContent(state, actions(), localBannerJson = "{}", proxyCleaner = controller) }
        }

        fun settle() { repeat(5) { scene.render(it * 100_000_000L); Thread.sleep(5) } }
        private fun nodes(): List<SemanticsNode> = scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }
        private fun SemanticsNode.text() = config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString(" ").replace("\u2060", "").replace('\u00A0', ' ')
        fun shows(text: String) = nodes().any { text in it.text() }

        /** 맨 위 창의 버튼을 누른다. */
        fun click(text: String) {
            val node = nodes().last { text in it.text() && SemanticsActions.OnClick in it.config }
            assertFalse(SemanticsProperties.Disabled in node.config, "$text 꺼짐")
            Thread.sleep(EARLY_PRESS_MILLIS) // 창이 뜬 직후의 누름은 버려진다
            node.config[SemanticsActions.OnClick].action!!.invoke()
            settle()
        }

        fun typePassword() {
            nodes().last { SemanticsActions.SetText in it.config }.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("pw"))
            settle()
        }

        private fun actions() = DccleanerScreenActions(
            onDarkThemeChange = {}, onIdChange = {}, onPwChange = {}, onSaveLoginChange = {}, onSavedAccountClick = {},
            onDeleteSavedAccountClick = {}, onLoginClick = {}, onLogoutClick = {}, onStopRunningClick = {},
            onTabChange = {}, onDeveloperModeToggle = {}, onStartCommentCleaner = { _, _, _ -> },
            onStopCommentCleaner = {}, onDeleteTypeChange = {}, onTwocaptchaKeyChange = {}, onTwocaptchaValidChange = {},
            onIsCheckingTwocaptchaChange = {}, onShowDeleteDialog = { state = state.copy(showDeleteConfirmDialog = true) },
            onSelectedGallListChange = {}, onMinRecommendToKeepChange = {},
            onMinCommentToKeepChange = {}, onMinViewToKeepChange = {}, onRecommendFilterEnabledChange = {}, onCommentFilterEnabledChange = {},
            onViewFilterEnabledChange = {}, onPostContentFilterEnabledChange = {}, onPostContentRegexChange = {}, onPostContentRegexNegateChange = {},
            onMyPostFilterEnabledChange = {}, onDcconOnlyFilterEnabledChange = {}, onCommentContentFilterEnabledChange = {},
            onCommentContentRegexChange = {}, onCommentContentRegexNegateChange = {}, onDateFilterEnabledChange = {}, onDeleteNewestFirstChange = {},
            onDeleteQuestionPostsChange = {}, onMinPostAgeDaysToDeleteChange = {}, onDateRecentOnlyChange = {}, onRecordGuestbookLogChange = {},
            onValidateTwocaptchaKey = { false }, onOpenUpdate = {}, onDismissError = {}, onConfirmStartDeletion = {},
            onDismissStartDeletion = { state = state.copy(showDeleteConfirmDialog = false) }, onCloseDeleteProgress = {},
            onOpenDeleteProgress = {}, onCompleteDeleteProgress = {}, onStopDeleteRequest = {}, onConfirmStopDelete = {},
            onDismissStopDelete = {}, onOpenGallogForCaptcha = {}, onOpenAutoCaptchaGuide = {}, onConfirmDeleteAccount = {},
            onDismissDeleteAccount = {}, onGuestbookUserListTextChange = {}, onGuestbookMessageTextChange = {},
            onGuestbookShowConfirmDialogChange = {}, onCloseGuestbookProgress = {}, onGuestbookIsSendingChange = {},
            onGuestbookProgressDoneChange = {}, onGuestbookProgressTotalChange = {}, onGuestbookSuccessCountChange = {},
            onGuestbookFailCountChange = {}, onFilterGuestbookCachedUsers = { GuestbookCacheFilterResult(it, 0) },
            onClearGuestbookCachedUsers = { true }, onResolveGuestbookUserList = { it }, onStartGuestbookSend = { _, _, _ -> }
        )
    }

    private val galls = mapOf("a" to "A갤", "b" to "B갤")
    private val none = emptyMap<String, String>() to emptyList<String>()

    /** 시작 창에서 시작 → 비밀번호 창 → [whileAsking] → 비밀번호 확인. */
    private fun confirmThen(first: DccleanerScreenState, whileAsking: (DccleanerScreenState) -> DccleanerScreenState, check: Screen.() -> Unit) {
        val screen = Screen(first)
        screen.scene.use {
            screen.settle()
            screen.click("삭제 시작")
            assertFalse(screen.state.showDeleteConfirmDialog)
            screen.state = whileAsking(screen.state)
            screen.settle()
            screen.typePassword()
            screen.click("초고속 삭제 시작")
            screen.check()
        }
    }

    /** 삭제 중 로그인이 풀리면 진행 창이 닫힌다. 다시 로그인하면 멈췄다고 알린다(그냥 멈췄을 때는 결과 화면이 알려 안 보인다). */
    @Test
    fun aDeletionStoppedByALostLoginIsAnnouncedAfterSigningInAgain() {
        val screen = Screen(startState(galls to listOf("a"), none, UserInfo("닉", "12", "0")))
        screen.scene.use {
            val signedIn = screen.state.copy(showDeleteConfirmDialog = false, stopTraceLoginId = "user")
            screen.state = signedIn.copy(deleteUiActive = true); screen.settle()
            screen.state = signedIn; screen.settle()
            assertFalse(screen.shows("지난 삭제가 멈췄어요"))
            // 다른 까닭으로 멈춘 것은 결과 화면이 이미 알렸다: 나중에 로그인이 풀려도 다시 꺼내지 않는다.
            screen.state = signedIn.copy(loginInfo = null, sessionExpired = true, stopReason = "연결 끊김"); screen.settle()
            screen.state = signedIn; screen.settle()
            assertFalse(screen.shows("지난 삭제가 멈췄어요"))
            screen.state = signedIn.copy(loginInfo = null, sessionExpired = true, stopReason = LOGIN_LOST_STOP_MESSAGE); screen.settle()
            screen.state = signedIn.copy(stopReason = LOGIN_LOST_STOP_MESSAGE); screen.settle()
            assertTrue(screen.shows("지난 삭제가 멈췄어요"))
        }
    }

    @Test
    fun aKindThatAppearedAfterConfirmingIsShownAgainBeforeDeleting() =
        confirmThen(startState(galls to listOf("a", "b"), none, UserInfo("닉", "12", "0")), whileAsking = {
            it.copy(loginInfo = it.loginInfo!!.copy(comment_num = "1"), commentGallList = mapOf("a" to "A갤"),
                otherSelectedGallList = listOf("a"), otherPhase = it.otherPhase!!.copy(selectedGalleries = listOf("a")))
        }) {
            assertEquals(emptyList(), backend.started.toList())
            assertTrue(state.showDeleteConfirmDialog)
            assertTrue(shows("글과 댓글을"))
            // 바뀐 내용을 확인하고 다시 누르면 비밀번호를 또 묻지 않고 시작한다.
            click("삭제 시작")
            assertEquals(listOf("comment"), backend.started.map { it.first })
            assertEquals("posting", backend.started.single().second.followUp?.deleteType)
        }

    @Test
    fun aGalleryThatAppearedAfterConfirmingIsShownAgainBeforeDeleting() =
        confirmThen(startState(galls to listOf("a", "b"), none, UserInfo("닉", "12", "0"), both = false), whileAsking = {
            it.copy(postingGallList = galls + ("c" to "C갤"), selectedGallList = listOf("a", "b", "c"))
        }) {
            assertEquals(emptyList(), backend.started.toList())
            assertTrue(state.showDeleteConfirmDialog)
        }

    /** 고른 갤러리는 그대로인데 안 고른 갤러리가 목록에서 빠지면 '전체'로 바뀌어, 그 뒤 새로 쓴 갤러리까지 지운다. */
    @Test
    fun aPartialPickThatBecameEveryGalleryIsShownAgainBeforeDeleting() =
        confirmThen(startState(galls to listOf("a"), none, UserInfo("닉", "12", "0"), both = false), whileAsking = {
            it.copy(postingGallList = mapOf("a" to "A갤"))
        }) {
            assertEquals(emptyList(), backend.started.toList())
            assertTrue(state.showDeleteConfirmDialog)
        }

    @Test
    fun aRefreshThatChangesNothingPickedStartsRightAway() =
        confirmThen(startState(galls to listOf("a", "b"), none, UserInfo("닉", "12", "0")), whileAsking = {
            // 목록 순서만 바뀌고 수가 줄었다.
            it.copy(loginInfo = it.loginInfo!!.copy(article_num = "11"), selectedGallList = listOf("b", "a"))
        }) {
            assertEquals(listOf("posting"), backend.started.map { it.first })
            assertFalse(state.showDeleteConfirmDialog)
        }
}

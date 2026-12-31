package com.dccleaner.app.ui.screen

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.ui.guestbook.GuestbookCacheFilterResult
import com.dccleaner.app.ui.theme.DccleanerTheme
import com.dccleaner.app.ui.theme.EARLY_PRESS_MILLIS
import kotlin.test.Test
import kotlin.test.assertEquals

/** 실패한 사람 다시 보내기·남은 사람 남기기는 그사이 스위치를 바꿨어도 처음 보낼 때 고른 비밀글 값으로 돌려놓는다. */
class GuestbookSecretRetryTest {
    private val none = emptyMap<String, String>() to emptyList<String>()
    private var state by mutableStateOf(
        startState(none, none, UserInfo("닉", "0", "0"), both = false).let {
            it.copy(loginInfo = it.loginInfo!!.copy(userId = "user"), selectedTab = 1,
                guestbookUserListText = "aaa\nbbb", guestbookMessageText = "안녕", guestbookSecret = true)
        }
    )
    private val sends = mutableListOf<Boolean>()
    private var time = 0L

    @Test fun retryFailedKeepsTheFirstChoice() = retryKeepsTheFirstChoice("다시 보낼", done = 2, failed = listOf("bbb"))

    @Test fun keepUnsentKeepsTheFirstChoice() = retryKeepsTheFirstChoice("받는 사람에 넣기", done = 1, failed = emptyList())

    private fun retryKeepsTheFirstChoice(button: String, done: Int, failed: List<String>) =
        ImageComposeScene(width = 800, height = 1400, density = Density(1f)) {
            DccleanerTheme(darkTheme = false) { DccleanerScreenContent(state, actions(), localBannerJson = "{}") }
        }.use { scene ->
            scene.click("2명에게 보내기")
            scene.click("2명에게 보내기")
            assertEquals(listOf(true), sends.toList())

            state = state.copy(guestbookSecret = false, showGuestbookProgressDialog = true,
                guestbookProgressDone = done, guestbookProgressTotal = 2, guestbookFailedIds = failed)
            scene.click(button)
            assertEquals(true, state.guestbookSecret)
        }

    private fun ImageComposeScene.settle() = repeat(30) { render(time); time += 16_000_000L; Thread.sleep(2) }

    /** 맨 위 창에서 [text]가 든 버튼을 누른다. */
    private fun ImageComposeScene.click(text: String) {
        settle()
        Thread.sleep(EARLY_PRESS_MILLIS) // 창이 뜬 직후의 누름은 버려진다
        val node = semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }.last { n ->
            SemanticsActions.OnClick in n.config && n.config.getOrNull(SemanticsProperties.Text).orEmpty()
                .any { text in it.text.replace("\u2060", "").replace('\u00A0', ' ') }
        }
        node.config[SemanticsActions.OnClick].action!!.invoke()
        settle()
    }

    private fun actions() = DccleanerScreenActions(
        onDarkThemeChange = {}, onIdChange = {}, onPwChange = {}, onSaveLoginChange = {}, onSavedAccountClick = {},
        onDeleteSavedAccountClick = {}, onLoginClick = {}, onLogoutClick = {}, onStopRunningClick = {},
        onTabChange = {}, onDeveloperModeToggle = {}, onStartCommentCleaner = { _, _, _ -> },
        onStopCommentCleaner = {}, onDeleteTypeChange = {}, onTwocaptchaKeyChange = {}, onTwocaptchaValidChange = {},
        onIsCheckingTwocaptchaChange = {}, onShowDeleteDialog = {},
        onSelectedGallListChange = {}, onMinRecommendToKeepChange = {},
        onMinCommentToKeepChange = {}, onMinViewToKeepChange = {}, onRecommendFilterEnabledChange = {}, onCommentFilterEnabledChange = {},
        onViewFilterEnabledChange = {}, onPostContentFilterEnabledChange = {}, onPostContentRegexChange = {}, onPostContentRegexNegateChange = {},
        onMyPostFilterEnabledChange = {}, onDcconOnlyFilterEnabledChange = {}, onCommentContentFilterEnabledChange = {},
        onCommentContentRegexChange = {}, onCommentContentRegexNegateChange = {}, onDateFilterEnabledChange = {}, onDeleteNewestFirstChange = {},
        onDeleteQuestionPostsChange = {}, onMinPostAgeDaysToDeleteChange = {}, onDateRecentOnlyChange = {}, onRecordGuestbookLogChange = {},
        onValidateTwocaptchaKey = { false }, onOpenUpdate = {}, onDismissError = {}, onConfirmStartDeletion = {},
        onDismissStartDeletion = {}, onCloseDeleteProgress = {},
        onOpenDeleteProgress = {}, onCompleteDeleteProgress = {}, onStopDeleteRequest = {}, onConfirmStopDelete = {},
        onDismissStopDelete = {}, onOpenGallogForCaptcha = {}, onOpenAutoCaptchaGuide = {}, onConfirmDeleteAccount = {},
        onDismissDeleteAccount = {},
        onGuestbookUserListTextChange = { state = state.copy(guestbookUserListText = it) },
        onGuestbookMessageTextChange = {}, onGuestbookSecretChange = { state = state.copy(guestbookSecret = it) },
        onGuestbookShowConfirmDialogChange = { state = state.copy(guestbookShowConfirmDialog = it) },
        onCloseGuestbookProgress = { state = state.copy(showGuestbookProgressDialog = false) }, onGuestbookIsSendingChange = {},
        onGuestbookProgressDoneChange = {}, onGuestbookProgressTotalChange = {}, onGuestbookSuccessCountChange = {},
        onGuestbookFailCountChange = {}, onFilterGuestbookCachedUsers = { GuestbookCacheFilterResult(it, 0) },
        onClearGuestbookCachedUsers = { true }, onResolveGuestbookUserList = { it },
        onStartGuestbookSend = { _, _, secret -> sends += secret }
    )
}

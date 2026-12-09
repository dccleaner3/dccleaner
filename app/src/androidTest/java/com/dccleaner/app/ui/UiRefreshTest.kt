package com.dccleaner.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.dccleaner.app.model.SavedAccount
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.ui.card.DeleteProgressCard
import com.dccleaner.app.ui.card.DeleteRunningContent
import com.dccleaner.app.ui.card.LoginCard
import com.dccleaner.app.ui.card.UpdateNotice
import com.dccleaner.app.ui.cleaner.GallListSelectUI
import com.dccleaner.app.ui.theme.DccleanerTheme
import com.dccleaner.app.ui.screen.CommentCleanerTabContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File

class UiRefreshTest {
    @get:Rule val compose = createComposeRule()

    @Test fun updateNoticeOnlyOffersNewerReleasesAndOpensTheDownloadAction() {
        var latest by mutableStateOf<String?>("2.4.0")
        var checking by mutableStateOf(true)
        var updateClicks = 0
        compose.setContent {
            DccleanerTheme(darkTheme = false) {
                UpdateNotice("2.3.1", latest, checking) { updateClicks++ }
            }
        }
        compose.onNodeWithText("업데이트").assertDoesNotExist()
        compose.runOnIdle { checking = false }
        compose.onNodeWithText("새 버전 2.4.0").assertIsDisplayed()
        compose.onNodeWithText("업데이트").performClick()
        compose.runOnIdle { assertEquals(1, updateClicks) }
        for (version in listOf("2.3.1", "2.2.9", "invalid", null)) {
            compose.runOnIdle { latest = version }
            compose.onNodeWithText("업데이트").assertDoesNotExist()
        }
        compose.runOnIdle { latest = "2.10.0" }
        compose.onNodeWithText("업데이트").assertIsDisplayed()
    }

    @Test fun profileFallbackAndBoundedDecoding() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val fallback = android.graphics.BitmapFactory.decodeResource(context.resources, com.dccleaner.app.R.drawable.default_profile)
        assertEquals(90, fallback.width)
        assertEquals(90, fallback.height)
        assertEquals(null, com.dccleaner.app.ui.screen.decodeProfileImage(byteArrayOf()))
        assertEquals(null, com.dccleaner.app.ui.screen.decodeProfileImage("<html>no image</html>".toByteArray()))
        val large = Bitmap.createBitmap(2048, 1024, Bitmap.Config.ARGB_8888)
        val bytes = java.io.ByteArrayOutputStream().also { large.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        large.recycle()
        val decoded = com.dccleaner.app.ui.screen.decodeProfileImage(bytes)!!
        assertEquals(256, decoded.width)
        assertEquals(128, decoded.height)
        compose.setContent {
            DccleanerTheme(darkTheme = false) {
                com.dccleaner.app.ui.card.UserInfoCard(dccleanerUiColors(false),
                    com.dccleaner.app.model.UserInfo("테스트 계정", "1,234", "567"),
                    com.dccleaner.app.ui.screen.rememberUserProfileImage(""))
            }
        }
        compose.onNodeWithText("테스트 계정").assertIsDisplayed()
        screenshot("ui-profile-fallback")
    }

    @Test fun cleanerActionsFollowSetupAndRemainReachableForBothTypes() {
        var deleteClicks = 0
        var proxyClicks = 0
        var deleteType by mutableStateOf("posting")
        var newestFirst by mutableStateOf(false)
        compose.setContent {
            DccleanerTheme(darkTheme = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                    com.dccleaner.app.ui.cleaner.DcCleanerTabContent(
                        uiColors = dccleanerUiColors(false),
                        postingGallList = mapOf("test" to "테스트 갤러리"),
                        commentGallList = mapOf("test" to "테스트 갤러리"),
                        deleteType = deleteType,
                        onDeleteTypeChange = { deleteType = it },
                        onShowDeleteDialog = { deleteClicks++ },
                        selectedGallList = listOf("test"),
                        onSelectedGallListChange = {},
                        minRecommendToKeep = "",
                        onMinRecommendToKeepChange = {},
                        minCommentToKeep = "",
                        onMinCommentToKeepChange = {},
                        minViewToKeep = "",
                        onMinViewToKeepChange = {},
                        recommendFilterEnabled = false,
                        onRecommendFilterEnabledChange = {},
                        commentFilterEnabled = false,
                        onCommentFilterEnabledChange = {},
                        viewFilterEnabled = false,
                        onViewFilterEnabledChange = {},
                        postContentFilterEnabled = false,
                        onPostContentFilterEnabledChange = {},
                        postContentRegex = "",
                        onPostContentRegexChange = {},
                        postContentRegexNegate = false,
                        onPostContentRegexNegateChange = {},
                        myPostFilterEnabled = false,
                        onMyPostFilterEnabledChange = {},
                        dcconOnlyFilterEnabled = false,
                        onDcconOnlyFilterEnabledChange = {},
                        commentContentFilterEnabled = false,
                        onCommentContentFilterEnabledChange = {},
                        commentContentRegex = "",
                        onCommentContentRegexChange = {},
                        commentContentRegexNegate = false,
                        onCommentContentRegexNegateChange = {},
                        dateFilterEnabled = false,
                        onDateFilterEnabledChange = {},
                        deleteNewestFirst = newestFirst,
                        onDeleteNewestFirstChange = { newestFirst = it },
                        deleteQuestionPosts = false,
                        onDeleteQuestionPostsChange = {},
                        minPostAgeDaysToDelete = "",
                        onMinPostAgeDaysToDeleteChange = {},
                        dateRecentOnly = false,
                        onDateRecentOnlyChange = {},
                        recordGuestbookLog = false,
                        onRecordGuestbookLogChange = {},
                        methodPicker = {
                            com.dccleaner.app.ui.cleaner.DeleteMethodPicker(dccleanerUiColors(false),
                                com.dccleaner.app.ui.cleaner.DeleteMethod.GENERAL, fastPrice = "11,200원", fastSpeed = "×5",
                                onPick = { proxyClicks++ })
                        },
                    )
                }
            }
        }
        }
        compose.onNodeWithText("무엇을 지울까요").assertIsDisplayed()
        for (type in listOf("posting", "comment")) {
            compose.runOnIdle { deleteType = type }
            val label = if (type == "posting") "최근 글부터 삭제" else "최근 댓글부터 삭제"
            // 조건은 고른 줄을 누르면 열리는 설정 시트 안에 있다.
            val typeLabel = if (type == "posting") "게시글" else "댓글"
            compose.onNodeWithContentDescription("$typeLabel 설정 열기").performScrollTo().performClick()
            if (compose.onAllNodesWithText(label).fetchSemanticsNodes().isEmpty()) {
                compose.onNodeWithText("고급 옵션", substring = true).performScrollTo().performClick()
            }
            compose.onNodeWithText(label).performScrollTo()
            val switch = compose.onNodeWithContentDescription(label)
            switch.performScrollTo().assertIsDisplayed()
            screenshot("ui-cleaner-switch")
            switch.performClick()
            compose.runOnIdle { assertEquals(type == "posting", newestFirst) }
            compose.onNodeWithText("완료").performClick()
            compose.onNodeWithText("삭제 시작").performScrollTo().assertHasClickAction().performClick()
            compose.onNodeWithText("캡챠 자동 해결").assertDoesNotExist()
            compose.onNodeWithText("2Captcha").performScrollTo()
                .assertHasClickAction().performClick()
        }
        compose.runOnIdle { assertEquals(2, deleteClicks); assertEquals(2, proxyClicks) }
        screenshot("ui-cleaner-actions")
    }

    @Test fun twoCaptchaSetupOpensKeyPageAndValidatesInApp() {
        var guideOpens = 0
        var keyText by mutableStateOf("")
        var valid by mutableStateOf<Boolean?>(null)
        var checking by mutableStateOf(false)
        var checkedKey = ""
        var dismissed = 0
        compose.setContent {
            DccleanerTheme(darkTheme = false) {
                com.dccleaner.app.ui.cleaner.TwoCaptchaSetupDialog(
                    uiColors = dccleanerUiColors(false), twocaptchaKey = keyText,
                    onTwocaptchaKeyChange = { keyText = it }, isTwocaptchaValid = valid,
                    onTwocaptchaValidChange = { valid = it }, isCheckingTwocaptcha = checking,
                    onIsCheckingTwocaptchaChange = { checking = it },
                    coroutine = rememberCoroutineScope(),
                    snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() },
                    onValidateTwocaptchaKey = { checkedKey = it; true },
                    onOpenAutoCaptchaGuide = { guideOpens++ }, onDismiss = { dismissed++ })
            }
        }
        compose.onNodeWithText("2Captcha 자동 해결 안내").assertDoesNotExist()
        compose.onNodeWithText("2Captcha 키 얻기").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, guideOpens) }
        compose.onNode(hasSetTextAction()).performTextInput("test-key")
        compose.onNodeWithText("키 확인").performScrollTo().performClick()
        compose.waitForIdle()
        compose.runOnIdle { assertEquals("test-key", checkedKey); assertEquals(true, valid) }
        compose.onNodeWithContentDescription("닫기").performClick()
        compose.runOnIdle { assertEquals(1, dismissed) }
    }

    @Test fun captchaShowsMethodsAndOnlyTheGallogButton() {
        var opened = 0
        var closed = 0
        var stopped = 0
        var picked = 0
        compose.setContent {
            DccleanerTheme(darkTheme = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                    com.dccleaner.app.ui.dialog.CaptchaDialog(dccleanerUiColors(false),
                        onOpenGallog = { opened++ }, onClose = { closed++ }, onStop = { stopped++ },
                        methodPicker = {
                            com.dccleaner.app.ui.cleaner.DeleteMethodPicker(dccleanerUiColors(false),
                                com.dccleaner.app.ui.cleaner.DeleteMethod.GENERAL, fastPrice = "8,800원", fastSpeed = "×5",
                                onPick = { picked++ })
                        })
                }
            }
        }
        // 갤로그에서 풀면 자동으로 이어 지우므로 재개 버튼은 없다. X는 화면만 닫는다.
        compose.onNodeWithText("해결 후 재개").assertDoesNotExist()
        compose.onNodeWithText("자동 해결 설정하기").assertDoesNotExist()
        compose.onNodeWithText("갤로그 열기").assertIsDisplayed().performClick()
        compose.onNodeWithText("초고속").performScrollTo().performClick()
        compose.onNodeWithText("삭제 중단").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("닫기").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, opened); assertEquals(1, closed); assertEquals(1, stopped); assertEquals(1, picked) }
        screenshot("ui-captcha-large-text")
    }

    @Test fun guestbookRequiresContentAndConfirmsActualRecipientCount() {
        var recipients by mutableStateOf("")
        var message by mutableStateOf("")
        var confirm by mutableStateOf(false)
        var sends = 0
        compose.setContent {
            DccleanerTheme(darkTheme = false) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                    com.dccleaner.app.ui.guestbook.GuestbookTabContent(
                        uiColors = dccleanerUiColors(false), coroutine = rememberCoroutineScope(),
                        userListText = recipients, onUserListTextChange = { recipients = it },
                        messageText = message, onMessageTextChange = { message = it },
                        showConfirmDialog = confirm, onShowConfirmDialogChange = { confirm = it },
                        isSending = false, onIsSendingChange = {},
                        progressDone = 0, onProgressDoneChange = {}, progressTotal = 0, onProgressTotalChange = {},
                        onSuccessCountChange = {}, onFailCountChange = {},
                        cacheEnabled = true, cachedUserCount = 0,
                        onFilterCachedUsers = { com.dccleaner.app.ui.guestbook.GuestbookCacheFilterResult(it, 0) },
                        onClearCachedUsers = { true }, onResolveUserList = { error("No network expected") },
                        onStartGuestbookSend = { ids, body ->
                            assertEquals(listOf("test1", "test2"), ids)
                            assertEquals("테스트 메시지", body)
                            sends++
                        }, onOpenRanking = {}, onOpenProgress = {})
                }
            }
        }
        compose.onNodeWithText("보내기").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { recipients = "test1\ntest1\ntest2"; message = "테스트 메시지" }
        compose.onNodeWithText("2명에게 보내기").performScrollTo().performClick()
        compose.waitUntil { confirm }
        compose.onNodeWithText("2명에게 보낼까요?").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, sends) }
        compose.onNodeWithText("취소").performClick()
        compose.runOnIdle { assertEquals(0, sends) }
        compose.onNodeWithText("2명에게 보내기").performScrollTo().performClick()
        compose.onNode(hasText("2명에게 보내기") and hasAnyAncestor(isDialog())).performClick()
        compose.runOnIdle { assertEquals(1, sends) }
    }

    private fun screenshot(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = when {
            name == "ui-two-captcha-setup" -> compose.onAllNodes(isDialog()).onLast()
            name.startsWith("ui-proxy") || name.startsWith("ui-captcha") -> compose.onNode(isDialog())
            else -> compose.onRoot()
        }
        val bitmap = root.captureToImage().asAndroidBitmap()
        val directory = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
            ?.let(::File) ?: context.getExternalFilesDir(null)!!
        directory.mkdirs()
        File(directory, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    @Test fun savedAccountSelectionStillReachesLogin() {
        var loginCount = 0
        var loggingIn by mutableStateOf(false)
        compose.setContent {
            DccleanerTheme(darkTheme = false) {
                var id by remember { mutableStateOf("") }
                var pw by remember { mutableStateOf("") }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                    LoginCard(
                        uiColors = dccleanerUiColors(false), savedAccounts = listOf(SavedAccount("saved-user", "test-only", "테스트 계정")),
                        id = id, onIdChange = { id = it }, pw = pw, onPwChange = { pw = it },
                        saveLogin = false, onSaveLoginChange = {}, isLoggingIn = loggingIn, sessionExpired = false,
                        onSavedAccountClick = { id = it.id; pw = it.password }, onDeleteSavedAccountClick = {},
                        onLoginClick = { loginCount++; loggingIn = true }
                    )
                }
            }
        }
        compose.onNodeWithText("아이디").assertDoesNotExist()
        // 비밀번호가 저장된 계정은 누르자마자 로그인한다.
        compose.onNodeWithText("saved-user").performClick()
        compose.runOnIdle { assertEquals(1, loginCount) }
        compose.onNodeWithText("로그인 중…").assertIsDisplayed()
        // 로그인이 끝났는데 이 화면이 남았으면 실패라, 그 계정을 고른 채 칸을 펼쳐 다시 로그인하게 한다.
        compose.runOnIdle { loggingIn = false }
        compose.onAllNodesWithText("saved-user").onFirst().assertIsSelected()
        compose.onNodeWithText("아이디").assertExists()
        compose.onNode(hasText("로그인") and hasClickAction()).performScrollTo().performClick()
        compose.runOnIdle { assertEquals(2, loginCount) }
        screenshot("ui-login")
    }

    @Test fun gallerySelectionWorksWithLargeText() {
        compose.setContent {
            DccleanerTheme(darkTheme = true) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                    var selected by remember { mutableStateOf(emptyList<String>()) }
                    val colors = dccleanerUiColors(true)
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                        GallListSelectUI(
                            mapOf("one" to "첫 번째 갤러리", "two" to "두 번째 갤러리"), colors.primary, colors, "posting",
                            selected, { selected = it }
                        )
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("갤러리 선택 열기").performClick()
        compose.onNodeWithText("전체 선택", substring = false).performClick()
        compose.onNodeWithContentDescription("닫기").performClick()
        compose.onNodeWithText("2개 선택 · 전체 2개").assertExists()
        screenshot("ui-gallery-large-text")
    }

    @Test fun commentCleanerSettingsShowOnTheScreen() {
        compose.setContent {
            DccleanerTheme(darkTheme = false) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                    CommentCleanerTabContent(
                        running = false, onStartCommentCleaner = { _, _, _ -> }, onStopCommentCleaner = {},
                        uiColors = dccleanerUiColors(false), modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        // 시트를 거치지 않고 설정이 화면에 바로 보인다.
        compose.onNodeWithText("자동으로 지우기").assertIsDisplayed()
        compose.onNodeWithText("차단할 것").assertIsDisplayed()
        compose.onNodeWithText("지켜보기 설정").assertExists()
        compose.onNodeWithText("앱을 닫아도 알림을 띄워 두고 계속 지켜봐요").assertExists()
        screenshot("ui-comment-cleaner")
    }

    @Test fun progressLogsAreOptionalAndStopRemainsReachable() {
        var stopped = false
        var totalGalleries by mutableStateOf(0)
        compose.setContent {
            DccleanerTheme(darkTheme = false) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                    DeleteProgressCard(
                        uiColors = dccleanerUiColors(false), deleteType = "posting", isCompleted = false, isDeleting = true,
                        totalPosts = totalGalleries, deletedPosts = 2, currentProgress = .25f, estimatedTimeLeft = 420,
                        currentDeletionSpeedPerHour = 1800, nextCaptchaEstimatedTimeLeft = 60, isTwoCaptchaConfigured = false,
                        deleteLog = listOf("이전 상세 로그", "현재 갤러리 처리 중"),
                        onClose = {}, onComplete = {}, onStop = { stopped = true },
                        currentGallery = "테스트 갤러리", itemCounts = com.dccleaner.app.model.DeleteItemCounts(deleted = 1_234, skipped = 56)
                    )
                }
            }
        }
        compose.onNodeWithText("갤러리 확인 중").assertDoesNotExist()
        compose.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo))
            .assertDoesNotExist()
        compose.runOnIdle { totalGalleries = 8 }
        compose.onNode(SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.ProgressBarRangeInfo))
            .assertIsDisplayed()
        // 막대 아래 줄은 보통 글씨 일반 삭제에선 한 줄(말줄임)이라 U+2060 없이 그대로 보인다.
        compose.onNodeWithText("2 / 8 갤러리 완료").assertIsDisplayed()
        compose.onNodeWithText("1,234개").assertIsDisplayed()
        compose.onNodeWithText("56개").assertIsDisplayed()
        screenshot("ui-progress-counts")
        // 펼친 로그 줄은 낱말 중간에서 줄이 바뀌지 않게 글자 사이에 U+2060을 넣어 보인다(앱의 keepWords와 같게).
        val olderLog = "이전 상세 로그".split(' ').joinToString(" ") { it.toList().joinToString("\u2060") }
        compose.onNodeWithText(olderLog).assertDoesNotExist()
        // 상세 로그는 카드 맨 아래 "로그 ›" 버튼이 연다(읽기 이름 "상세 로그 보기").
        compose.onNodeWithContentDescription("상세 로그 보기").performScrollTo().performClick()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(olderLog))
        compose.onNodeWithText(olderLog).assertIsDisplayed()
        compose.onNodeWithText("삭제 중단").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(true, stopped) }
        screenshot("ui-progress-large-text")
    }

    @Test fun twoCaptchaRequestReplacesStaleDeletionProgress() {
        var latestLog by mutableStateOf("[12:00:00] [[DCCLEANER_PROGRESS]]🗑️ 20/100 (20%)")
        compose.setContent {
            DccleanerTheme(darkTheme = false) {
                DeleteRunningContent(
                    uiColors = dccleanerUiColors(false), loginId = "", currentGallery = "테스트 갤러리",
                    progress = .2f, deletedCount = 0, totalCount = 3, latestLog = latestLog,
                    itemCounts = com.dccleaner.app.model.DeleteItemCounts(20, 0), onStop = {}
                )
            }
        }
        compose.onNodeWithText("0 / 3 갤러리 완료").assertIsDisplayed()
        compose.onNodeWithText("20%").assertIsDisplayed()
        compose.onNodeWithText("20/100", substring = true).assertIsDisplayed()
        compose.runOnIdle { latestLog = "[12:00:01] [[DCCLEANER_PROGRESS]]2Captcha 캡챠 해결 중 (1/3)" }
        compose.onNodeWithText("2Captcha 캡챠 해결 중 (1/3)").assertIsDisplayed()
        compose.onNodeWithText("0 / 3 갤러리 완료").assertDoesNotExist()
        compose.onNodeWithText("20%").assertDoesNotExist()
        compose.onNodeWithText("20/100", substring = true).assertDoesNotExist()
    }
}

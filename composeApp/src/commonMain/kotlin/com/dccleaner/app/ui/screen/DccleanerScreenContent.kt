package com.dccleaner.app.ui.screen

import com.dccleaner.app.platform.FullScreenDialogWindow
import androidx.compose.runtime.key
import com.dccleaner.app.runtime.LOGIN_LOST_STOP_MESSAGE
import com.dccleaner.app.ui.theme.DialogButtons
import com.dccleaner.app.ui.theme.SoftButton
import com.dccleaner.app.remote.showsOn
import com.dccleaner.app.ui.proxy.FastReviewPrompt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Lock
import com.dccleaner.app.ui.card.DeleteRunningBand
import androidx.compose.ui.draw.alpha
import com.dccleaner.app.model.AppUpdateState
import com.dccleaner.app.ui.card.AppUpdateDialog

import com.dccleaner.app.model.CreditPurchase
import com.dccleaner.app.ui.proxy.ChargeRequestDialog
import com.dccleaner.app.ui.proxy.ChargeStage
import com.dccleaner.app.ui.proxy.chargeKakaoClip
import com.dccleaner.app.ui.proxy.applicationText
import com.dccleaner.app.model.countsKnown
import com.dccleaner.app.model.USER_STOPPED_REASON
import com.dccleaner.app.model.DeleteItemCounts
import com.dccleaner.app.model.DeleteRunResult
import com.dccleaner.app.model.DeleteTimeEstimator
import com.dccleaner.app.model.isNumbersOnlyJob
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
import com.dccleaner.app.ui.theme.BusyIndicator
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.*
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import com.dccleaner.app.ui.dm.DmNav
import com.dccleaner.app.ui.dm.DmScreen
import com.dccleaner.app.ui.shared.helpPage
import com.dccleaner.app.ui.shared.LocalPinnedBottomBar
import com.dccleaner.app.ui.shared.PinnedBottomBarHost
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dccleaner.app.model.RemoteBannerConfig
import com.dccleaner.app.model.SavedAccount
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.ui.card.DeleteProgressCard
import com.dccleaner.app.ui.card.progressCountText
import com.dccleaner.app.ui.card.DeleteRunningContent
import com.dccleaner.app.ui.card.GuestbookProgressCard
import com.dccleaner.app.ui.card.LoginCard
import com.dccleaner.app.ui.card.RemoteBannerCard
import com.dccleaner.app.ui.card.StoppedDeleteNotice
import com.dccleaner.app.ui.card.showsStoppedDeleteNotice
import com.dccleaner.app.ui.card.TaskProgressDialog
import androidx.compose.foundation.layout.systemBars
import com.dccleaner.app.ui.card.AccountChip
import com.dccleaner.app.ui.card.AccountSheet
import com.dccleaner.app.ui.card.AccountSwitch
import com.dccleaner.app.ui.card.GallogBlockedLine
import com.dccleaner.app.ui.card.withCommas
import com.dccleaner.app.ui.card.VersionInfoCard
import com.dccleaner.app.ui.card.UpdateNotice
import com.dccleaner.app.ui.card.ReloadAfterUpdateNotice
import com.dccleaner.app.ui.cleaner.DcCleanerTabContent
import com.dccleaner.app.ui.cleaner.deleteTypeLabel
import com.dccleaner.app.ui.cleaner.TwoCaptchaSetupDialog
import com.dccleaner.app.ui.cleaner.DeleteMethod
import com.dccleaner.app.ui.cleaner.DeleteMethodPicker
import com.dccleaner.app.ui.cleaner.MethodAction
import com.dccleaner.app.ui.cleaner.currentDeleteMethod
import com.dccleaner.app.ui.cleaner.fastPriceText
import com.dccleaner.app.ui.cleaner.twoCaptchaPriceWon
import com.dccleaner.app.ui.cleaner.MethodSpeedBase
import com.dccleaner.app.ui.cleaner.METHOD_SPEED_CAP
import com.dccleaner.app.ui.cleaner.fastDeletionsPerHour
import com.dccleaner.app.ui.cleaner.forFastEstimate
import com.dccleaner.app.ui.cleaner.speedTimes
import com.dccleaner.app.ui.cleaner.methodSpeedTexts
import com.dccleaner.app.ui.cleaner.methodAfterFastStop
import com.dccleaner.app.ui.cleaner.stopFastDialogStillValid
import com.dccleaner.app.ui.cleaner.methodAction
import com.dccleaner.app.ui.cleaner.fastShortText
import com.dccleaner.app.ui.cleaner.fastJobRunning
import com.dccleaner.app.ui.cleaner.fastShownInCleaner
import com.dccleaner.app.ui.cleaner.startButtonOverride
import com.dccleaner.app.ui.cleaner.StartButtonOverride
import com.dccleaner.app.ui.cleaner.twoCaptchaNeedsCheck
import com.dccleaner.app.ui.dialog.CaptchaDialog
import com.dccleaner.app.ui.dialog.DeleteDialogPhase
import com.dccleaner.app.ui.dialog.DeleteAccountDialog
import com.dccleaner.app.ui.dialog.ErrorDialog
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.dialog.StartDeletionDialog
import com.dccleaner.app.ui.cleaner.isFilter
import com.dccleaner.app.ui.dialog.DeleteScope
import com.dccleaner.app.ui.dialog.deleteScopeTitle
import com.dccleaner.app.ui.dialog.StopDeleteDialog
import com.dccleaner.app.ui.dialog.UpdateGuideDialog
import com.dccleaner.app.ui.dialog.isConfiguredKakaoOpenChatUrl
import com.dccleaner.app.platform.FunnelStep
import com.dccleaner.app.ui.guestbook.GuestbookTabContent
import com.dccleaner.app.ui.guestbook.GuestbookCacheFilterResult
import com.dccleaner.app.ui.guestbook.GuestbookRecipientsInsertDialog
import com.dccleaner.app.ui.guestbook.addGuestbookRecipients
import com.dccleaner.app.platform.fetchRemoteBannerConfig
import com.dccleaner.app.model.PRIVACY_POLICY_URL
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.model.PROXY_CONCURRENT_COMMENTS_LEFT_DETAIL
import com.dccleaner.app.model.PROXY_CONCURRENT_DETAIL
import com.dccleaner.app.model.ProxyJobConfig
import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.ui.dialog.RestrictedPostDialog
import com.dccleaner.app.model.proxyGalleryScope
import com.dccleaner.app.model.ProxyGalleryHint
import com.dccleaner.app.model.PROXY_TOO_MANY_GALLERIES_MESSAGE
import com.dccleaner.app.model.DeleteTaskStartValidator
import com.dccleaner.app.model.galleryHint
import com.dccleaner.app.model.proxyBandText
import com.dccleaner.app.model.shouldShowFinishedJob
import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.platform.currentPlatform
import com.dccleaner.app.platform.PlatformFamily
import com.dccleaner.app.ui.proxy.contactForm
import com.dccleaner.app.ui.proxy.FinishedProxyJobNotice
import androidx.compose.material.icons.filled.Close
import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.model.ProxyFollowUp
import com.dccleaner.app.ui.dialog.buildProxyCleanerApplicationMessage
import com.dccleaner.app.model.withDeleteProgressMarked
import com.dccleaner.app.model.DELETE_PROGRESS_LOG_MARKER
import com.dccleaner.app.ui.dialog.TWO_CAPTCHA_DELETIONS_PER_HOUR
import com.dccleaner.app.ui.dialog.slowPostFilter
import com.dccleaner.app.ui.dialog.hourlyDeletionCount
import com.dccleaner.app.ui.dialog.formatNumber
import com.dccleaner.app.model.formatWon
import com.dccleaner.app.ui.dialog.ProxyStartSummary
import com.dccleaner.app.ui.proxy.ProxyCancelDialog
import com.dccleaner.app.ui.proxy.ProxyCleanerController
import com.dccleaner.app.ui.proxy.ProxyStartResult
import com.dccleaner.app.ui.proxy.reusablePendingPurchase
import com.dccleaner.app.ui.proxy.ProxyConsentDialog
import com.dccleaner.app.ui.proxy.ProxyCreditTabContent
import com.dccleaner.app.ui.ranking.GalleryRankingContent
import com.dccleaner.app.ui.ranking.galleryRankingBadge
import com.dccleaner.app.ui.ranking.galleryRankingWork
import com.dccleaner.app.ui.dialog.WorkLossDialog
import com.dccleaner.app.ui.dialog.workLossLines
import com.dccleaner.app.ui.userposts.UserPostSearchContent
import com.dccleaner.app.ui.userposts.userPostSearchBadge
import com.dccleaner.app.ui.userposts.userPostSearchWork
import com.dccleaner.app.ui.proxy.ProxyPasswordDialog
import com.dccleaner.app.ui.proxy.ProxyStartingCard
import com.dccleaner.app.ui.proxy.ProxyHandOffDialog
import com.dccleaner.app.ui.cleaner.fastChargeEntry
import com.dccleaner.app.ui.cleaner.AfterChargeStart
import com.dccleaner.app.ui.cleaner.afterChargeStart
import com.dccleaner.app.ui.cleaner.FastChargeEntry
import com.dccleaner.app.ui.cleaner.fastChargeDismissLabel
import com.dccleaner.app.ui.cleaner.opensKakaoRightAway
import com.dccleaner.app.ui.cleaner.resumeChargeNote
import com.dccleaner.app.ui.proxy.FastChargeSheet
import com.dccleaner.app.ui.proxy.KAKAO_HANDOFF_TOAST
import com.dccleaner.app.ui.proxy.rememberSystemToast
import com.dccleaner.app.model.fastBudgetCounts
import com.dccleaner.app.ui.proxy.UltraButton
import androidx.compose.material.icons.filled.AccountBalanceWallet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val REMOTE_BANNER_REFRESH_INTERVAL_MILLIS = 5 * 60 * 1_000L

data class DccleanerScreenState(
    val uiColors: UiColors,
    val isDarkTheme: Boolean,
    val id: String,
    val pw: String,
    val loginInfo: UserInfo?,
    val profileImage: androidx.compose.ui.graphics.ImageBitmap? = null,
    /** 저장된 계정의 프로필 그림. null이면 사람 그림을 보인다. */
    val savedAccountImage: @Composable (userId: String) -> androidx.compose.ui.graphics.ImageBitmap? = { null },
    val itemCounts: DeleteItemCounts = DeleteItemCounts(),
    /** 방금 끝난 일반 삭제의 결과(지움·조건으로 남김·못 지움). */
    val runResult: DeleteRunResult? = null,
    /** 일반 삭제가 끝나기 전에 멈춘 까닭. [com.dccleaner.app.model.USER_STOPPED_REASON]이면 사용자가 중단했다. */
    val stopReason: String? = null,
    val saveLogin: Boolean,
    val credentialStorageSupported: Boolean = true,
    val savedAccounts: List<SavedAccount>,
    val isLoggingIn: Boolean,
    val sessionExpired: Boolean,
    val deleteUiActive: Boolean,
    val runningLoginId: String,
    val displayedGallery: String,
    val displayedProgress: Float,
    val displayedDeletedCount: Int,
    val displayedTotalCount: Int,
    val displayedDeleteLog: List<String>,
    val selectedTab: Int,
    val developerMode: Boolean,
    val commentCleanerRunning: Boolean,
    val postingGallList: Map<String, String>,
    val commentGallList: Map<String, String>,
    val deleteType: String,
    val selectedGallList: List<String>,
    val twocaptchaKey: String,
    val isTwocaptchaValid: Boolean?,
    val isCheckingTwocaptcha: Boolean,
    /** 2Captcha 키를 두고 "쓰지 않음"(어떻게 지울까요에서 일반을 골랐다). 키가 있어도 캡챠를 직접 푼다. */
    val twoCaptchaOff: Boolean = false,
    val minRecommendToKeep: String,
    val minCommentToKeep: String,
    val minViewToKeep: String,
    val recommendFilterEnabled: Boolean,
    val commentFilterEnabled: Boolean,
    val viewFilterEnabled: Boolean,
    val postContentFilterEnabled: Boolean,
    val postContentRegex: String,
    val postContentRegexNegate: Boolean,
    val myPostFilterEnabled: Boolean,
    val dcconOnlyFilterEnabled: Boolean,
    val commentContentFilterEnabled: Boolean,
    val commentContentRegex: String,
    val commentContentRegexNegate: Boolean,
    val dateFilterEnabled: Boolean,
    val deleteNewestFirst: Boolean,
    val deleteQuestionPosts: Boolean,
    val minPostAgeDaysToDelete: String,
    /** 작성일 조건 방향(설정 중인 종류). true면 "최근 N일 안에 쓴 것만". */
    val dateRecentOnly: Boolean,
    val recordGuestbookLog: Boolean,
    val latestVersion: String?,
    val currentVersion: String,
    val isCheckingVersion: Boolean,
    /** 앱 안 업데이트 진행 상태(받는 중·설치 중·안내·실패). 플랫폼의 AppUpdateController.state를 넘긴다. */
    val appUpdate: AppUpdateState = AppUpdateState.Idle,
    val showErrorDialog: Boolean,
    val errorMessage: String,
    val isCheckingDeletionSession: Boolean,
    val showDeleteConfirmDialog: Boolean,
    val activeFilters: List<String>,
    val showDeleteProgressDialog: Boolean,
    val progressDeleteType: String,
    /** 글+댓글을 순서대로 함께 지울지. 켜져 있으면 [deleteType]은 '지금 설정 중인 종류'다. */
    val deleteBoth: Boolean = false,
    /** 지울 대상을 하나도 고르지 않았다(처음 기본값). 이때 [deleteType]은 '시트에서 고칠 종류'일 뿐이다. */
    val noDeleteTarget: Boolean = false,
    /** PC: 삭제 조건이 너무 길어 저장하지 못했다(앱을 다시 켜면 이어지지 않는다). */
    val conditionsTooLongToSave: Boolean = false,
    /** 앱이 꺼져 멈춘 일반 삭제의 로그인 아이디(멈춤 표시). 없거나 아직 모르면(안드로이드 서비스 연결 전) null. */
    val stopTraceLoginId: String? = null,
    /** 멈춤 줄의 글. null이면 "지난 삭제가 멈췄어요"(아이폰은 페이지가 닫혀 멈춘 것을 따로 알린다). */
    val stopTraceText: String? = null,
    /** 멈춤 줄 오른쪽 글. null이면 "다시 시작 ›", 빈 글자면 숨긴다(아이폰: 다른 탭에서 지우는 중). */
    val stopTraceActionLabel: String? = null,
    /** 클리너 탭 위 주황 한 줄(아이폰: 저장한 조건을 못 읽어 기본값으로 열었다). */
    val cleanerWarning: String? = null,
    /** 앱이 꺼져 멈춘 방명록 보내기의 로그인 아이디(안드로이드·아이폰). 없으면 null. */
    val guestbookStopTraceLoginId: String? = null,
    /** 함께 지울 때 댓글을 먼저 지울지(기본은 댓글 먼저). */
    val commentFirst: Boolean = true,
    /** 함께 지울 때, 설정 중이 아닌 다른 종류의 선택 갤러리와 적용 조건. */
    val otherSelectedGallList: List<String> = emptyList(),
    /** 함께 지울 때 설정 중이 아닌 종류의 단계 설정(갤러리·날짜 조건·최근부터). 초고속 이어 삭제에 쓴다. */
    val otherPhase: DeletePhase? = null,
    val otherActiveFilters: List<String> = emptyList(),
    /** 지금 도는 작업이 함께 지우기면 단계 순서(예: ["comment", "posting"]), 아니면 빈 목록. */
    val runningPhases: List<String> = emptyList(),
    val isCompleted: Boolean,
    val isDeleting: Boolean,
    val estimatedTimeLeft: Long,
    val currentDeletionSpeedPerHour: Int,
    /** [currentDeletionSpeedPerHour]를 잰 개수(이번 실행·이번 단계에서 지움 + 남김). 3줄 속도 배수의 20개 가드에 쓴다. */
    val speedSampleCount: Int = 0,
    /** 3줄 속도 배수의 기준 속도. [currentDeletionSpeedPerHour]와 같되 캡챠 대기는 한 번당 2분까지만 넣고 캡챠 중엔 그대로 둔다. */
    val methodSpeedPerHour: Int = 0,
    val nextCaptchaEstimatedTimeLeft: Long,
    val isTwoCaptchaConfigured: Boolean,
    val showStopDeleteDialog: Boolean,
    val showCaptchaDialog: Boolean,
    /** 지금 캡챠 대기를 가리키는 값(엔진의 captchaEpisode). 캡챠 화면을 닫아 둔 것은 이 캡챠에만 적용된다. */
    val captchaEpisode: Long = 0L,
    /** 캡챠 알림을 누를 때마다 플랫폼이 올린다. 바뀌면 닫아 둔 캡챠 화면을 다시 연다. */
    val captchaOpenRequest: Int = 0,
    val accountToDelete: SavedAccount?,
    val showDeleteAccountDialog: Boolean,
    val guestbookUserListText: String,
    val guestbookMessageText: String,
    val guestbookSecret: Boolean = false,
    val guestbookShowConfirmDialog: Boolean,
    val showGuestbookProgressDialog: Boolean,
    val guestbookIsSending: Boolean,
    val guestbookProgressDone: Int,
    val guestbookProgressTotal: Int,
    val guestbookSuccessCount: Int,
    val guestbookFailCount: Int,
    /** 방금 보내기에서 실패한 식별코드(보낸 순서). 진행 창의 실패 다시 보내기·복사가 쓴다. */
    val guestbookFailedIds: List<String> = emptyList(),
    val guestbookFailReasons: Map<String, Int> = emptyMap(),
    val guestbookAutoStopReason: String? = null,
    val guestbookCacheEnabled: Boolean,
    val guestbookCachedUserCount: Int,
    /** 일반 삭제에서 삭제 제한 말머리 글 답을 기다리는 갤러리. 작업이 끝나도 답할 때까지 남는다. */
    val restrictedPending: List<RestrictedGallery> = emptyList()
)

class DccleanerScreenActions(
    val onDarkThemeChange: (Boolean) -> Unit,
    val onIdChange: (String) -> Unit,
    val onPwChange: (String) -> Unit,
    val onSaveLoginChange: (Boolean) -> Unit,
    val onSavedAccountClick: (SavedAccount) -> Unit,
    val onDeleteSavedAccountClick: (SavedAccount) -> Unit,
    val onLoginClick: () -> Unit,
    val onLogoutClick: () -> Unit,
    val onStopRunningClick: () -> Unit,
    val onTabChange: (Int) -> Unit,
    val onDeveloperModeToggle: () -> Unit,
    /** 초고속 삭제(서버 작업)가 끝났을 때. 일반 삭제처럼 글·댓글 수와 갤러리 목록을 다시 불러온다. */
    val onRemoteDeletionFinished: () -> Unit = {},
    /** 충전 신청서가 확인됐거나 충전됐다. 사용자는 보통 카카오톡에 가 있으니 앱이 화면에 없으면 알림으로 띄운다. */
    val onChargeNotice: (String) -> Unit = {},
    /** 신청 창이 열려 충전을 기다리는 신청(없으면 null). 백그라운드에서 앱이 멈추는 플랫폼은 이걸로 따로 확인을 돌린다. */
    val onChargeWaiting: (CreditPurchase?) -> Unit = {},
    /** 신청서가 확인되기 전에 충전 창을 닫았다. 플랫폼이 [com.dccleaner.app.ui.proxy.CHARGE_REMINDER_DELAY_MILLIS] 뒤 한 번 알릴지 본다. 창을 다시 열면([onChargeWaiting]) 취소한다. */
    val onChargeClosedUnsent: (CreditPurchase) -> Unit = {},
    /** 충전 신청 창이 떴는지(true)·닫혔는지(false). 알림 쪽이 충전 화면을 보고 있는 것으로 센다. */
    val onChargeDialogShown: (Boolean) -> Unit = {},
    /**
     * 초고속 삭제로 바꾸려고 일반 삭제를 멈춘다. 초고속 시작을 취소해도 같은 설정으로 다시 시작하면 남은 것부터 지운다.
     * 이미 끝나는 중이라 멈출 게 없으면 false.
     */
    val onStopForProxyHandOff: suspend () -> Boolean = { false },
    val onStartCommentCleaner: (List<String>, Int, Int) -> Unit,
    val onStopCommentCleaner: () -> Unit,
    val onDeleteTypeChange: (String) -> Unit,
    /** 지울 대상 체크가 바뀌었다. 빈 집합·한 종류·두 종류 모두 올 수 있다. */
    val onDeleteTargetsChange: (Set<String>) -> Unit = {},
    val onCommentFirstChange: (Boolean) -> Unit = {},
    val onTwocaptchaKeyChange: (String) -> Unit,
    val onTwocaptchaValidChange: (Boolean?) -> Unit,
    val onIsCheckingTwocaptchaChange: (Boolean) -> Unit,
    /** 2Captcha "쓰지 않음"을 바꾼다. 플랫폼이 저장하고 도는 삭제에도 바로 적용한다(쓰지 않으면 빈 키, 쓰면 저장된 키). */
    val onTwoCaptchaOffChange: (Boolean) -> Unit = {},
    val onShowDeleteDialog: () -> Unit,
    /** 클리너 탭 "지난 삭제가 멈췄어요" 줄을 ×로 닫았다(멈춤 표시를 지운다). */
    val onDismissStopTrace: () -> Unit = {},
    /** 멈춘 방명록 보내기 한 줄을 닫거나 눌렀을 때(표시를 지운다). */
    val onDismissGuestbookStopTrace: () -> Unit = {},
    val onSelectedGallListChange: (List<String>) -> Unit,
    val onMinRecommendToKeepChange: (String) -> Unit,
    val onMinCommentToKeepChange: (String) -> Unit,
    val onMinViewToKeepChange: (String) -> Unit,
    val onRecommendFilterEnabledChange: (Boolean) -> Unit,
    val onCommentFilterEnabledChange: (Boolean) -> Unit,
    val onViewFilterEnabledChange: (Boolean) -> Unit,
    val onPostContentFilterEnabledChange: (Boolean) -> Unit,
    val onPostContentRegexChange: (String) -> Unit,
    val onPostContentRegexNegateChange: (Boolean) -> Unit,
    val onMyPostFilterEnabledChange: (Boolean) -> Unit,
    val onDcconOnlyFilterEnabledChange: (Boolean) -> Unit,
    val onCommentContentFilterEnabledChange: (Boolean) -> Unit,
    val onCommentContentRegexChange: (String) -> Unit,
    val onCommentContentRegexNegateChange: (Boolean) -> Unit,
    val onDateFilterEnabledChange: (Boolean) -> Unit,
    val onDeleteNewestFirstChange: (Boolean) -> Unit,
    val onDeleteQuestionPostsChange: (Boolean) -> Unit,
    /** 삭제 설정 시트의 "초기화". 넘기지 않으면 버튼이 없다. */
    val onResetConditions: ((type: String) -> Unit)? = null,
    val onMinPostAgeDaysToDeleteChange: (String) -> Unit,
    val onDateRecentOnlyChange: (Boolean) -> Unit,
    val onRecordGuestbookLogChange: (Boolean) -> Unit,
    /** 맞음 true, 틀림 false, 확인 못 함(연결 문제 등) null. */
    val onValidateTwocaptchaKey: suspend (String) -> Boolean?,
    /** "업데이트": 앱 안에서 받아 설치한다(플랫폼이 AppUpdateController.update를 부른다). */
    val onOpenUpdate: () -> Unit,
    /** 업데이트 실패·안내 창 닫기. */
    val onDismissAppUpdate: () -> Unit = {},
    /** 업데이트 받는 중 "취소". */
    val onCancelAppUpdate: () -> Unit = {},
    /** 맥에서 새 버전을 직접 옮기라고 할 때 "앱 끄기". */
    val onQuitApp: () -> Unit = {},
    /** 업데이트 실패 때 "직접 받기": 릴리스 페이지를 연다. */
    val onOpenReleasePage: () -> Unit = {},
    val onDismissError: () -> Unit,
    val onConfirmStartDeletion: () -> Unit,
    val onDismissStartDeletion: () -> Unit,
    val onCloseDeleteProgress: () -> Unit,
    val onOpenDeleteProgress: () -> Unit,
    val onCompleteDeleteProgress: () -> Unit,
    val onStopDeleteRequest: () -> Unit,
    val onConfirmStopDelete: () -> Unit,
    val onDismissStopDelete: () -> Unit,
    val onOpenGallogForCaptcha: () -> Unit,
    /** 끝난 일반 삭제에서 못 지운 번호만 다시 지운다. */
    val onRetryFailed: () -> Unit = {},
    /** 일반 삭제의 삭제 제한 말머리 글 답. 갤러리 key 또는 RESTRICTED_ALL_GALLERIES(다시 묻지 않기). */
    val onAnswerRestricted: (String, Boolean) -> Unit = { _, _ -> },
    val onOpenAutoCaptchaGuide: () -> Unit,
    val onConfirmDeleteAccount: () -> Unit,
    val onDismissDeleteAccount: () -> Unit,
    val onGuestbookUserListTextChange: (String) -> Unit,
    val onGuestbookMessageTextChange: (String) -> Unit,
    val onGuestbookSecretChange: (Boolean) -> Unit = {},
    val onGuestbookShowConfirmDialogChange: (Boolean) -> Unit,
    val onCloseGuestbookProgress: () -> Unit,
    /** 보내는 중에 닫은 진행 창을 다시 연다(더보기 > 방명록). */
    val onOpenGuestbookProgress: () -> Unit = {},
    /** 그만 보내기: 보내던 요청까지만 마치고 멈춘다. */
    val onStopGuestbookSend: () -> Unit = {},
    val onGuestbookIsSendingChange: (Boolean) -> Unit,
    val onGuestbookProgressDoneChange: (Int) -> Unit,
    val onGuestbookProgressTotalChange: (Int) -> Unit,
    val onGuestbookSuccessCountChange: (Int) -> Unit,
    val onGuestbookFailCountChange: (Int) -> Unit,
    val onFilterGuestbookCachedUsers: suspend (List<String>) -> GuestbookCacheFilterResult,
    val onClearGuestbookCachedUsers: suspend () -> Boolean,
    val onResolveGuestbookUserList: suspend (String) -> String,
    val onStartGuestbookSend: (List<String>, String, Boolean) -> Unit
)

@Composable
fun DccleanerScreenContent(
    state: DccleanerScreenState,
    actions: DccleanerScreenActions,
    modifier: Modifier = Modifier,
    localBannerJson: String? = null,
    snackbarHostState: SnackbarHostState = androidx.compose.runtime.remember { SnackbarHostState() },
    coroutineScope: CoroutineScope = rememberCoroutineScope(),
    applySystemBarsPadding: Boolean = false,
    maxContentWidth: Dp = Dp.Unspecified,
    proxyCleaner: ProxyCleanerController? = null
) {
    val tabScrollStates = List(DM_TAB + 1) { rememberScrollState() }
    val scrollState = tabScrollStates[state.selectedTab]
    // 다른 탭에 있을 때 끝난 일반 삭제는 결과 창을 덮어 띄우지 않고(플랫폼 쪽), 클리너 탭 맨 위 "삭제 완료" 바로 알린다.
    // 결과 창을 열거나 새 삭제가 시작되면 사라진다.
    // 로그아웃·다른 계정으로 바뀌면 지난 계정의 결과 바를 지운다.
    var unseenDeleteResult by remember(state.loginInfo?.userId) { mutableStateOf(false) }
    var wasCompleted by remember(state.loginInfo?.userId) { mutableStateOf(state.isCompleted) }
    // 이번 실행에서 일반 삭제가 돌았다. 그 뒤로는 그 삭제의 결과·멈춤 화면이 알리므로 "지난 삭제가 멈췄어요" 줄을 보이지 않는다.
    var deleteRanThisSession by remember { mutableStateOf(false) }
    // 로그인이 풀려 멈추면 그 화면이 닫히므로, 다시 로그인한 뒤에는 이 줄이 알린다(다른 까닭으로 멈춘 것은 결과 화면이 이미 알렸다).
    LaunchedEffect(state.deleteUiActive, state.sessionExpired, state.stopReason) {
        if (state.deleteUiActive) deleteRanThisSession = true else if (state.sessionExpired && state.stopReason == LOGIN_LOST_STOP_MESSAGE) deleteRanThisSession = false
    }
    LaunchedEffect(state.isCompleted, state.showDeleteProgressDialog) {
        if (state.showDeleteProgressDialog || !state.isCompleted) unseenDeleteResult = false
        else if (!wasCompleted) unseenDeleteResult = true
        wasCompleted = state.isCompleted
    }
    // 캡챠 화면을 X·뒤로 가기로 닫았다(삭제는 캡챠를 기다린 채 멈춰 있다). 진행 바·진행 창의 "캡챠 풀기"·캡챠 알림으로 다시 연다.
    // 닫은 것은 그 캡챠 하나에만 적용한다: 앱이 뒤에 있는 동안 풀리고 새 캡챠가 떠도(화면이 풀린 순간을 못 봐도) 새 캡챠는 다시 뜬다.
    var captchaHiddenEpisode by remember { mutableStateOf<Long?>(null) }
    val captchaHidden = captchaHiddenEpisode == state.captchaEpisode
    LaunchedEffect(state.captchaOpenRequest) { captchaHiddenEpisode = null }
    /** 일반 삭제 진행 창을 연다. 캡챠를 기다리는 중이면 닫아 둔 캡챠 화면을 연다(풀어야 이어지므로). */
    fun openDeleteProgress() {
        if (state.showCaptchaDialog) captchaHiddenEpisode = null else actions.onOpenDeleteProgress()
    }
    // 갤창랭킹·반고닉 글 찾기는 탭을 떠났다 와도 결과의 보기 설정(순위 수·이미지/텍스트 등)과 입력이 남게 한다. 로그아웃하면 지운다.
    val subpageStateHolder = rememberSaveableStateHolder()
    LaunchedEffect(state.loginInfo?.userId) {
        if (state.loginInfo == null) {
            subpageStateHolder.removeState(RANKING_TAB)
            subpageStateHolder.removeState(USER_POSTS_TAB)
        } else {
            // 로그인 화면의 펼친 입력 칸은 로그인 전 갤창랭킹·반고닉을 다녀와도 남기고, 로그인하면 버린다(다음 로그아웃은 처음 모습).
            subpageStateHolder.removeState(LOGIN_SCREEN_KEY)
        }
    }
    val uriHandler = LocalUriHandler.current
    var remoteBanner by remember { mutableStateOf<RemoteBannerConfig?>(null) }
    var dismissedBannerId by remember { mutableStateOf<String?>(null) }
    // 마지막으로 보낸 방명록 명단(보낸 순서). 그만둔 뒤 보내지 않은 사람만 명단에 남길 때 쓴다.
    var lastGuestbookIds by remember { mutableStateOf<List<String>>(emptyList()) }
    // 마지막으로 보낼 때 고른 비밀글 여부. 다시 보내기·남은 사람 남기기는 스위치를 이 값으로 돌려놓는다. 화면이 다시 만들어져도 남긴다.
    var lastGuestbookSecret by rememberSaveable { mutableStateOf<Boolean?>(null) }
    var showTwoCaptchaSetup by remember { mutableStateOf(false) }
    // 로그아웃하면 멈추거나 지워지는 것. 있으면 로그아웃 전에 묻는 창을 띄운다.
    var logoutLossLines by remember { mutableStateOf<List<String>?>(null) }
    var showAppInfo by remember { mutableStateOf(false) }
    var proxyConsentVisible by remember { mutableStateOf(false) }
    var proxyPasswordVisible by remember { mutableStateOf(false) }
    var proxyCancelVisible by remember { mutableStateOf(false) }
    var proxyMessage by remember { mutableStateOf<Pair<String, String>?>(null) }
    // 클리너 탭 "지난 초고속 삭제" 안내를 띄운 작업. 띄울 때 본 것으로 저장하니 다음 실행에는 다시 뜨지 않는다.
    var finishedNoticeJobId by remember { mutableStateOf<String?>(null) }
    // 충전 신청서와 오픈채팅 주소. 카카오톡으로 넘어가기 전에 남은 단계를 보여 준다.
    var chargeRequest by remember { mutableStateOf<Pair<CreditPurchase, String>?>(null) }
    /** 신청 창이 열려 있는 동안 실제로 충전된 개수. 있으면 창이 마지막 단계(충전됐어요)를 보여 준다. */
    var chargedCount by remember { mutableStateOf<Long?>(null) }
    // 잔고 없이 초고속 줄을 눌렀을 때 띄우는 충전 시트(클리너 위, SHEET) 또는 같은 내용의 창(삭제 화면 위, DIALOG). 닫혀 있으면 null.
    var fastChargeSheet by remember { mutableStateOf<FastChargeEntry?>(null) }
    // 충전하기를 눌렀는데 남은 삭제 개수를 아직 몰라 읽는 중([openFastCharge]).
    var chargeChecking by remember { mutableStateOf(false) }
    // 충전 시트가 "금액 확인 중"에 닫혔다(뒤로 가기·Esc). 신청은 서버에 남기되 신청 창·카카오톡은 열지 않는다([requestCharge]).
    var chargeSheetClosedBusy by remember { mutableStateOf(false) }
    // 초고속이 지운 것 중 지금 로그인 정보(글·댓글 수)에 아직 안 빠진 개수([tallyFastDeleted]). 계정 수에서 뺀다.
    var fastDeleted by remember { mutableStateOf<FastDeletedTally?>(null) }
    var showProxyCredits by remember(state.loginInfo?.userId) { mutableStateOf(false) }
    val creditsVisible = state.selectedTab == 3 || showProxyCredits
    val openUrl: (String) -> Unit = { url -> runCatching { uriHandler.openUri(url) } }
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val systemToast = rememberSystemToast()
    val screenFeatures = LocalScreenFeatures.current
    // 아이폰판은 앱용 사용법 대신 아이폰 설치·사용 안내로.
    val helpUrl = if (screenFeatures.inBrowser) IPHONE_HELP_URL else HELP_URL
    // 아이폰판: 업데이트(새 스크립트 열기)를 누른 뒤 이 탭에 "설치했으면 새로고침" 띠를 남긴다(페이지를 새로 읽어야 새 판이 돈다).
    var updateOpened by remember { mutableStateOf(false) }
    // 아이폰판은 설치 파일을 바로 열지 않고 업데이트 방법 창부터(글자 페이지만 열리면 뭘 할지 몰라서).
    var showUpdateGuide by remember { mutableStateOf(false) }
    val openUpdate: () -> Unit = {
        if (screenFeatures.inBrowser) showUpdateGuide = true
        else {
            actions.onOpenUpdate()
            if (screenFeatures.reloadPage != null) updateOpened = true
        }
    }
    // 더보기·멈춘 초고속 화면의 문의하기: 문의 양식(사용자 코드·버전·기기·마지막 초고속 작업)을 복사하고 알린 뒤
    // 충전 오픈채팅을 연다(가격 파일을 못 받았으면 도움말의 문의하기). 안내를 읽을 틈을 두고 연다.
    var contactOpening by remember { mutableStateOf<Job?>(null) }
    val openContact: () -> Unit = openContact@{
        // 여는 중에 또 누르면 창이 여러 개 열리고 안내가 줄을 선다.
        if (contactOpening?.isActive == true) return@openContact
        val chatUrl = proxyCleaner?.pricing?.kakaoOpenChatUrl?.takeIf { it.isConfiguredKakaoOpenChatUrl() }
        clipboard.setText(AnnotatedString(contactForm(
            // 코드를 서버에서 못 읽었으면 "없음"(충전한 적 없음)과 구분한다.
            userCode = proxyCleaner?.userCode ?: if (proxyCleaner?.loadError != null) "확인 못 함" else null,
            appVersion = state.currentVersion,
            device = currentPlatform.name,
            job = proxyCleaner?.job?.takeIf { proxyCleaner.jobForCurrentAccount },
            stalled = proxyCleaner?.jobStalled == true
        )))
        coroutineScope.launch {
            snackbarHostState.showSnackbar(
                if (chatUrl != null) "문의 양식을 복사했어요. 오픈채팅에 붙여넣어 보내 주세요"
                else "문의 양식을 복사했어요. 도움말의 문의 안내대로 보내 주세요"
            )
        }
        val contactUrl = chatUrl ?: "$HELP_URL#contact"
        // 사파리는 누른 순간이 아닌 새 창을 막아 브라우저판은 바로 연다(안내는 돌아와서 본다).
        if (screenFeatures.inBrowser) {
            openUrl(contactUrl)
            // 연타 막기만(위 isActive 확인이 듣게).
            contactOpening = coroutineScope.launch { delay(1200) }
        } else contactOpening = coroutineScope.launch {
            delay(1200)
            openUrl(contactUrl)
        }
    }
    val proxyUserId = state.id.ifBlank { state.loginInfo?.userId.orEmpty() }
    // Keep existing local-only conditions; never silently drop them to enable server deletion.
    // 글+댓글은 서버가 한 작업에서 이어 지운다(초고속 이어 삭제). 서버가 앱보다 먼저 배포된다.
    val runOnServer = proxyCleaner?.runOnServer == true
    // 로그인 뒤 이 계정의 잔고·작업을 읽었는지, 초고속 작업이 도는지(돌면 잔고가 0으로 읽힌다).
    // 잔고 확인 뒤 다시 판단할 때 지금 값을 읽도록 함수로 둔다.
    fun fastBalanceChecked() = proxyCleaner?.checkedAccountId == proxyUserId
    // 계정을 바꾼 직후 남아 있는 예전 계정의 작업은 보지 않는다(다른 곳의 jobForCurrentAccount와 같다). 정산 대기도 도는 것으로 본다.
    fun fastRunning() = proxyCleaner != null && fastJobRunning(proxyCleaner.isStarting, proxyCleaner.jobForCurrentAccount,
        proxyCleaner.hasActiveJob, proxyCleaner.job?.needsSettlement == true)
    // 이 계정 초고속을 중단했고 정산을 기다린다(서버도 새 시작을 받지 않는다). 화면마다 "마무리 중"으로 같게 보인다.
    // 중단을 요청해 러너가 멈추는 중(진행 창 "중단하는 중")도 같다: 다른 방식으로 바꿀 수 없고 끝나기를 기다린다.
    val fastStopping = proxyCleaner?.jobStopping == true
    val fastSettling = proxyCleaner?.jobSettling == true || fastStopping
    val fastPicked = proxyCleaner != null && !proxyCleaner.serverOptOut
    // 클리너 탭 3줄·시작 버튼·시작 창이 같이 보는 "초고속 사용 중"([fastShownInCleaner]).
    val fastShown = fastShownInCleaner(runOnServer, fastRunning(), fastPicked, fastBalanceChecked())
    // The mode is fixed when the confirmation dialog opens so late balance reads can't change what "시작" does.
    val dialogUseProxy = remember(state.showDeleteConfirmDialog) { mutableStateOf(fastShown) }
    // 끝난 초고속 작업에서 지우기로 한 삭제 제한 말머리 글 번호. 비밀번호를 받은 뒤 이 번호만 지우는 작업을 시작한다.
    var restrictedProxyNumbers by remember { mutableStateOf<List<String>?>(null) }
    // 일반 삭제 중 충전되면 초고속 삭제로 바꿀지 묻는다(충전된 개수).
    var handOffOffer by remember { mutableStateOf<Long?>(null) }
    var handingOff by remember { mutableStateOf(false) }
    // 일반 삭제 중 초고속으로 바꾸자고 물을 수 있는 상황(서버 작업·충전 창·중단 창이 없고 같은 계정).
    val canOfferHandOff = proxyCleaner != null && state.isDeleting && chargeRequest == null && !state.showStopDeleteDialog &&
        !proxyCleaner.jobBusy && !proxyCleaner.isStarting && !handingOff &&
        (state.runningLoginId.isBlank() || state.runningLoginId.equals(proxyUserId, ignoreCase = true))
    // 일반 삭제 중(진행·캡챠 화면) 이번 작업의 남은 대상. 넘기기 창이 보여 준다.
    val localRemaining = if (state.isDeleting) state.remainingLocalItems() else null

    // 넘기기로 멈춘 일반 삭제가 지운 수를 뺀 계정 글·댓글 수. 멈추면 삭제 중이 아니라 로그인 때 수로 돌아가므로,
    // 넘기기 창에서 본 개수가 시작 창·충전 금액에서도 같게 시작 창이 닫힐 때까지 둔다(사용자 2026-11-26 기준).
    var handOffCounts by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LaunchedEffect(state.showDeleteConfirmDialog) { if (!state.showDeleteConfirmDialog) handOffCounts = null }
    // 갤러리를 안 고른 것 등으로 시작 창이 열리지 못하고 오류만 떴으면 넘기기도 끝났다.
    LaunchedEffect(state.showErrorDialog) { if (state.showErrorDialog && !state.showDeleteConfirmDialog) handOffCounts = null }

    /**
     * 일반 삭제를 멈추고 클리너의 삭제 시작 창을 초고속으로 연다. 시작 창·비밀번호·동의 창에서 취소해도 같은 갤러리·조건이
     * 화면에 남아 있어 다시 시작하면 남은 것부터 지운다.
     * 일반 삭제는 보내던 요청까지 끝난 뒤에야 창이 열리므로 같은 계정에서 둘이 함께 돌지 않는다.
     */
    fun switchToProxyStart() {
        // 멈추기 전에 잡는다(멈춘 뒤에는 이번 실행에서 지운 수를 빼지 않는다).
        val countsBeforeStop = state.accountCountsNow()
        coroutineScope.launch {
            withContext(NonCancellable) {
                handingOff = true
                val stopped = try { actions.onStopForProxyHandOff() } finally { handingOff = false }
                if (!stopped) {
                    proxyMessage = "초고속 삭제로\n바꾸지 못했어요" to "지금 삭제가 이미 끝나는 중이에요. 끝난 뒤 클리너에서 초고속 삭제를 시작해 주세요."
                    return@withContext
                }
                actions.onCloseDeleteProgress()
                // 삭제 중 충전은 전체 화면으로 열려 있으니 같이 닫아야 클리너 탭과 시작 창이 보인다.
                showProxyCredits = false
                proxyCleaner?.serverOptOut = false
                actions.onTabChange(0)
                actions.onShowDeleteDialog()
                handOffCounts = countsBeforeStop
            }
        }
    }

    // 시작 창에서 시작을 누를 때의 지울 범위([startScope]).
    var confirmedStartScope by remember { mutableStateOf<Map<String, Pair<Set<String>, Boolean>>?>(null) }
    fun launchProxyStart(password: String) {
        val controller = proxyCleaner ?: return
        restrictedProxyNumbers?.let { numbers ->
            restrictedProxyNumbers = null
            coroutineScope.launch {
                controller.start("posting", restrictedProxyJobConfig(numbers), proxyUserId, password)?.let {
                    controller.retryRestrictedAnswers()
                    proxyMessage = "초고속 삭제를 시작하지 못했어요" to it
                }
            }
            return
        }
        // 서버는 빈 갤러리 목록을 '전체 갤러리'로 본다. 확인 창이 열린 사이 새로고침으로 선택이 비면 고른 것보다 많이 지우므로 막는다.
        state.unselectedType()?.let { type ->
            proxyMessage = "초고속 삭제를 시작하지 못했어요" to
                if (state.deleteBoth) "${deleteTypeLabel(type)}을 지울 갤러리를 먼저 골라 주세요." else "삭제할 갤러리를 먼저 골라 주세요."
            return
        }
        // 비밀번호·동의 창이 떠 있는 사이 목록이 새로 받아져 지울 범위가 달라졌으면, 확인하지 않은 것을 지우지 않게 시작 창을 다시 연다.
        if (state.startScope() != confirmedStartScope) {
            actions.onShowDeleteDialog()
            return
        }
        val config = state.toProxyJobConfig()
        // 시작 창이 버튼을 막지만, 창이 열린 사이 갤러리 목록이 바뀌었을 때를 위해 한 번 더 본다.
        if (config.galleryHint() == ProxyGalleryHint.TooMany) {
            proxyMessage = "초고속 삭제를 시작하지 못했어요" to PROXY_TOO_MANY_GALLERIES_MESSAGE
            return
        }
        coroutineScope.launch {
            val result = controller.submit(state.proxyFirstDeleteType(), config, proxyUserId, password)
            (result as? ProxyStartResult.Failed)?.message?.let { proxyMessage = "초고속 삭제를 시작하지 못했어요" to it }
        }
    }

    // 비밀번호 창에서 받은 비밀번호(이 계정). 로그인 때 비밀번호보다 먼저 쓴다.
    // 로그아웃하면 잊는다(같은 아이디로 다시 로그인해도 그때 비밀번호를 쓴다).
    var proxyPassword by remember(state.loginInfo?.userId) { mutableStateOf<String?>(null) }
    fun continueProxyStart() {
        // 직전 작업이 로그인 실패로 끝났으면(비밀번호를 바꾼 사람) 같은 비밀번호로 또 실패하지 않게 다시 묻는다.
        val known = (proxyPassword ?: state.pw).takeIf { it.isNotBlank() && proxyCleaner?.lastJobLoginFailed != true }
        if (known != null) launchProxyStart(known) else proxyPasswordVisible = true
    }

    fun beginProxyStart() {
        val controller = proxyCleaner ?: return
        confirmedStartScope = state.startScope()
        // Closes the local confirmation dialog and cancels its session check.
        actions.onDismissStartDeletion()
        if (controller.hasConsent()) continueProxyStart() else proxyConsentVisible = true
    }

    /** 가격·카톡 주소를 몰라 시트를 못 열 때 충전 탭(오류·새로고침이 거기 있다). */
    fun openCredits() {
        // 삭제 확인 창에서 왔다면 창을 닫지 않고 위에 띄워, 충전 뒤 그대로 시작할 수 있게 한다.
        if (state.deleteUiActive || state.showDeleteProgressDialog || state.showCaptchaDialog || state.showDeleteConfirmDialog) {
            showProxyCredits = true
        } else {
            actions.onDismissStartDeletion()
            actions.onTabChange(3)
        }
    }

    // 신청 코드만으로 서버가 신청을 찾으므로 두 줄이면 된다. 코드를 주지 않는 이전 서버면 예전 신청서(신청 ID 포함)를 쓴다.
    fun chargeApplicationClip(purchase: CreditPurchase): String = purchase.applicationText()
        ?: "${buildProxyCleanerApplicationMessage(purchase.requestedCount, purchase.amountWon)}\n문의용 내 번호: ${proxyCleaner?.userCode.orEmpty()}\n충전 신청 ID: ${purchase.id}"

    fun copyChargeApplication(purchase: CreditPurchase) {
        clipboard.setText(AnnotatedString(chargeApplicationClip(purchase)))
    }

    /**
     * 충전 신청을 만들고 신청 창을 연다(충전 탭과 초고속 시트가 같이 쓴다). [openKakao]면(초고속 시트의 결제 버튼) 휴대폰에서는
     * 신청서를 복사한 뒤 알림을 띄우고 카카오톡까지 연다([opensKakaoRightAway]). 신청 창은 그대로 남아 돌아왔을 때 지금 단계를 보여 준다.
     */
    fun requestCharge(kakaoUrl: String, requestedCount: Int, openKakao: Boolean = false, shownWon: Int? = null) {
        val controller = proxyCleaner ?: return
        coroutineScope.launch {
            chargeSheetClosedBusy = false
            val (purchase, error) = controller.createPurchase(requestedCount)
            // 기다리는 사이 시트를 닫았으면 창·카카오톡을 열지 않는다(신청은 충전 탭 "충전 이어서 하기"로 남는다).
            if (chargeSheetClosedBusy) { chargeSheetClosedBusy = false; return@launch }
            if (purchase == null || controller.userCode == null) {
                proxyMessage = "충전을 시작하지 못했어요" to error.orEmpty()
                return@launch
            }
            // 운영자가 이미 확인한 신청을 이어 쓰면(송금 단계) 신청 메시지를 다시 복사하거나 카톡을 열지 않는다.
            // 신청 창이 송금(금액 붙여넣기) 단계로 열린다.
            val transferStep = controller.requestSeen && controller.purchase?.id == purchase.id
            if (!transferStep) copyChargeApplication(purchase)
            chargedCount = null
            fastChargeSheet = null
            chargeRequest = purchase to kakaoUrl
            if (!transferStep && openKakao && opensKakaoRightAway(currentPlatform.family == PlatformFamily.Android && !screenFeatures.inBrowser, purchase.code, shownWon, purchase.amountWon)) {
                // 신청 창 1단계 "카카오톡 열기"와 같은 일(신청서는 위에서 복사했다).
                controller.countStep(FunnelStep.KAKAO_OPEN)
                systemToast(KAKAO_HANDOFF_TOAST)
                openUrl(kakaoUrl)
            }
        }
    }

    // 충전을 마친 사람을 삭제 시작 창으로 보낸다. 삭제가 도는 중이면 시작할 수 없으니 버튼을 숨긴다.
    val canStartAfterCharge = !state.deleteUiActive && proxyCleaner?.jobBusy != true
    // 갤로그가 막힌 채 로그인해 글·댓글 수를 모르면(빈 글자) 충전 시트가 "잔고로 계정 전체를 지울 수 있어요"라고 하지 않는다(0개로 보고 다 된다고 하지 않게).
    val accountCountsKnown = state.loginInfo?.countsKnown() != false
    val canStartWholeAccount = canStartAfterCharge && accountCountsKnown
    fun startDeleteAfterCharge() {
        // "충전 완료" 안내는 실제로 작업을 시작하거나 새 신청을 만들 때 컨트롤러가 비운다.
        // 여기서 비우면 시작 창을 닫거나(돌아가기) 갤러리를 안 골라 못 열었을 때 안내가 사라지고 큰 "충전하기"가 돌아온다.
        chargeRequest = null
        chargedCount = null
        showProxyCredits = false
        // 방금 돈을 내고 누른 버튼이라 초고속으로 연다. 전에 시작 창에서 초고속을 꺼 둔 적이 있어도 되돌린다(switchToProxyStart와 같음).
        proxyCleaner?.serverOptOut = false
        // 삭제 시작 창에서 충전하러 왔으면(시트·신청 창은 그 위에 뜬다) 충전 창만 닫으면 그 시작 창이 그대로 보인다.
        when (afterChargeStart(state.showDeleteConfirmDialog)) {
            AfterChargeStart.KEEP_START_DIALOG -> dialogUseProxy.value = true
            AfterChargeStart.OPEN_START_DIALOG -> {
                actions.onTabChange(0)
                actions.onShowDeleteDialog()
            }
        }
    }

    // "어떻게 지울까요" 3줄. 클리너 탭은 고른 모드(시작 창 초고속 스위치·2Captcha 쓰지 않음), 삭제 중은 실제로 도는 방식을 보인다.
    val hasTwoCaptchaKey = state.twocaptchaKey.isNotBlank() && state.isTwocaptchaValid == true
    // 키 없이 2Captcha를 눌러 설정 창을 열었다. 키가 확인되면 2Captcha 모드로 바꾼다(초고속 끔). 창을 닫으면 잊는다.
    var twoCaptchaPicked by remember { mutableStateOf(false) }
    LaunchedEffect(twoCaptchaPicked, state.isTwocaptchaValid) {
        if (twoCaptchaPicked && state.isTwocaptchaValid == true) { proxyCleaner?.serverOptOut = true; twoCaptchaPicked = false }
    }
    LaunchedEffect(showTwoCaptchaSetup) { if (!showTwoCaptchaSetup) twoCaptchaPicked = false }
    // 클리너 탭은 시작 버튼·시작 창과 같은 조건([fastShown])으로 지금 모드를 보인다(이 계정 초고속이 돌면 늘 초고속).
    fun methodShown(deleting: Boolean): DeleteMethod =
        if (deleting) currentDeleteMethod(useProxy = false, hasTwoCaptchaKey = state.isTwoCaptchaConfigured, twoCaptchaOff = false)
        else currentDeleteMethod(useProxy = fastShown, hasTwoCaptchaKey, state.twoCaptchaOff)
    // 초고속이 아니면 2Captcha로 지우는지. 삭제 중이면 엔진이 실제로 키를 쓰는지로 본다.
    val localTwoCaptcha = DeleteMethod.TWO_CAPTCHA ==
        if (state.isDeleting) methodShown(true) else currentDeleteMethod(useProxy = false, hasTwoCaptchaKey, state.twoCaptchaOff)
    // 초고속·2Captcha 금액과 충전 개수는 늘 계정 전체 글·댓글 수 기준(잔고는 충전 탭·금액 계산이 뺀다, 사용자 2026-11-26).
    // 넘기기로 연 시작 창이 떠 있는 동안은 멈추기 전 개수(넘기기 창·시작 창·충전 금액이 같은 수를 보인다).
    val accountCounts = handOffCounts ?: state.accountCountsNow().let { counts ->
        // 초고속이 지운 만큼은 로그인 정보를 새로 받을 때까지 빼 둔다(안 빼면 잔고 소진 직후 충전 개수가 그만큼 많다).
        fastDeleted?.takeIf { it.login === state.loginInfo }?.let { fastBudgetCounts(counts.first, counts.second, it.unreflected) } ?: counts
    }
    // 로그아웃하면 세션이 지워져 돌던 삭제가 깨진다. 먼저 끝내거나 중단하게 한다.
    // 그 밖에 멈추거나 지워지는 것(방명록·갤창랭킹·반고닉 글 찾기)이 있으면 한 번 묻는다.
    // [next]가 있으면 로그아웃한 뒤 그 계정으로 로그인한다.
    var leavingFor by remember { mutableStateOf<AccountSwitch.Next?>(null) }
    // 열린 채 로그인이 풀리면 닫는다(다시 로그인했을 때 저절로 뜨지 않게).
    var showAccounts by remember(state.loginInfo == null) { mutableStateOf(false) }
    fun leave(next: AccountSwitch.Next?) { AccountSwitch.set(next); actions.onLogoutClick() }
    fun requestLeave(next: AccountSwitch.Next?) {
        if (state.deleteUiActive) {
            coroutineScope.launch { snackbarHostState.showSnackbar(if (next != null) "삭제가 끝나거나 중단한 뒤 계정을 바꿀 수 있어요" else "삭제가 끝나거나 중단한 뒤 로그아웃할 수 있어요") }
        } else {
            val lines = workLossLines(guestbookSending = state.guestbookIsSending, ranking = galleryRankingWork(), userPosts = userPostSearchWork(),
                guestbookDraft = state.guestbookUserListText.isNotBlank() || state.guestbookMessageText.isNotBlank())
            if (lines.isEmpty()) leave(next) else { leavingFor = next; logoutLossLines = lines }
        }
    }
    val requestLogout: () -> Unit = { requestLeave(null) }
    /** 삭제 중 초고속으로 바꿀 수 없는 이유([canOfferHandOff]가 false인 경우). */
    fun cantSwitchReason(): String = when {
        fastRunning() -> "초고속 삭제가 이미 진행 중이에요. 끝난 뒤 다시 시도해 주세요."
        state.runningLoginId.isNotBlank() && !state.runningLoginId.equals(proxyUserId, ignoreCase = true) ->
            "지금 지우는 계정과 로그인한 계정이 달라 바꿀 수 없어요."
        handingOff -> "초고속 삭제로 바꾸는 중이에요."
        else -> "지금은 바꿀 수 없어요. 잠시 뒤 다시 눌러 주세요."
    }
    /**
     * 충전하러 갈 때(초고속 줄·시작 창의 충전·잔고를 다 써 멈춘 작업·충전 탭의 충전하기). 가격·카톡 주소를 모르면 충전 탭
     * (오류·새로고침이 거기 있다), 아니면 충전 시트(삭제 화면·충전 창 위면 같은 내용의 창). 낼 수 있는 신청이 있으면 시트가 그 개수로 열린다.
     */
    fun fastKakaoUrl() = proxyCleaner?.pricing?.kakaoOpenChatUrl?.takeIf { it.isConfiguredKakaoOpenChatUrl() }
    /** 같은 개수로 충전하면 이어 쓰는 충전 신청(만료가 가깝거나 가격이 바뀐 신청은 새로 만들어지므로 없는 것으로 본다). */
    fun pendingCharge() = proxyCleaner?.reusablePurchase()
    // 충전을 누른 자리(탭·삭제 화면·충전 창). 가격을 받는 사이 다른 데로 옮겼으면 늦게 시트·충전 탭을 띄우지 않는다.
    val chargePlace by rememberUpdatedState(listOf(state.selectedTab, state.deleteUiActive, state.showDeleteProgressDialog,
        state.showCaptchaDialog, state.showDeleteConfirmDialog, showProxyCredits, state.loginInfo?.userId))
    fun openFastCharge() {
        val controller = proxyCleaner ?: return
        // 앱을 켤 때 가격 파일을 못 받았으면 지금 다시 받는다(못 받으면 그대로 충전 탭으로 가 오류를 보인다).
        if (controller.pricing == null) {
            if (chargeChecking) return
            chargeChecking = true
            val place = chargePlace
            coroutineScope.launch {
                try { controller.loadPricing() } finally { chargeChecking = false }
                if (chargePlace != place) return@launch
                if (controller.pricing != null) openFastCharge() else openCredits()
            }
            return
        }
        val kakaoReady = fastKakaoUrl() != null
        // 남은 삭제 개수를 못 읽은 채 시트를 열면 이미 남은 개수가 있어도 계정 전체를 충전하라고 보인다. 잠깐 읽고 모자란 만큼으로 연다.
        // 못 읽으면 열지 않는다. 기다리는 동안 충전 탭의 버튼은 "확인 중"이다.
        if (kakaoReady && controller.balance == null) {
            if (chargeChecking) return
            chargeChecking = true
            val place = chargePlace
            coroutineScope.launch {
                val read = try { controller.ensureBalance() } finally { chargeChecking = false }
                // 읽는 사이 다른 데로 옮겼으면 늦게 시트를 띄우지 않는다(가격 다시 받기와 같게).
                if (chargePlace != place) return@launch
                if (read) openFastCharge() else proxyMessage = BALANCE_CHECK_FAILED
            }
            return
        }
        val overDeleteScreen = state.deleteUiActive || state.showDeleteProgressDialog || state.showCaptchaDialog || state.showDeleteConfirmDialog ||
            showProxyCredits
        when (val entry = fastChargeEntry(kakaoReady, overDeleteScreen)) {
            FastChargeEntry.CHARGE_TAB -> openCredits()
            FastChargeEntry.SHEET, FastChargeEntry.DIALOG -> fastChargeSheet = entry
        }
    }
    // 초고속 진행 화면에서 고른 다른 방식. 초고속을 멈출지 묻는 창이 열려 있다.
    var stopFastFor by remember { mutableStateOf<DeleteMethod?>(null) }
    /** [action]이 있으면 판단하지 않고 그 일을 한다(초고속을 멈춘 뒤 고른 방식 적용). */
    fun pickMethod(picked: DeleteMethod, deleting: Boolean, countTap: Boolean = true, fastProgress: Boolean = false,
                   action: MethodAction? = null) {
        if (countTap) proxyCleaner?.countStep(when (picked) {
            DeleteMethod.GENERAL -> FunnelStep.METHOD_GENERAL
            DeleteMethod.FAST -> FunnelStep.METHOD_FAST
            DeleteMethod.TWO_CAPTCHA -> FunnelStep.METHOD_TWOCAPTCHA
        })
        val remaining = localRemaining.takeIf { deleting }
        when (action ?: methodAction(picked, methodShown(deleting), deleting, hasTwoCaptchaKey, proxyCleaner?.balance, remaining?.total,
            canOfferHandOff, balanceChecked = fastBalanceChecked(), fastRunning = fastRunning(), fastDeleting = fastProgress,
            fastSettling = fastSettling)) {
            MethodAction.USE_GENERAL -> { proxyCleaner?.serverOptOut = true; actions.onTwoCaptchaOffChange(true) }
            MethodAction.USE_TWO_CAPTCHA -> { proxyCleaner?.serverOptOut = true; actions.onTwoCaptchaOffChange(false) }
            MethodAction.OPEN_TWO_CAPTCHA_SETUP -> {
                if (!hasTwoCaptchaKey) twoCaptchaPicked = true
                showTwoCaptchaSetup = true
            }
            MethodAction.USE_FAST -> proxyCleaner?.serverOptOut = false
            MethodAction.CHARGE -> openFastCharge()
            MethodAction.HAND_OFF -> handOffOffer = proxyCleaner?.balance
            MethodAction.OPEN_FAST_PROGRESS -> proxyCleaner?.showProgress = true
            // 진행·캡챠 화면 위에서는 스낵바가 가려져 안내 창으로 알린다.
            MethodAction.CANT_SWITCH -> proxyMessage = "초고속 삭제로\n바꿀 수 없어요" to cantSwitchReason()
            MethodAction.STOP_FAST_FIRST -> stopFastFor = picked
            MethodAction.FAST_FINISHING -> proxyMessage = (if (fastStopping) "초고속 삭제를\n중단하고 있어요" else "초고속 삭제를\n마무리하고 있어요") to
                "끝나면 다른 방식으로 바꿀 수 있어요."
            MethodAction.CHECK_BALANCE -> coroutineScope.launch {
                proxyCleaner?.refresh()
                if (fastBalanceChecked()) pickMethod(picked, deleting, countTap = false)
                else proxyMessage = BALANCE_CHECK_FAILED
            }
        }
    }
    // 3줄 속도 배수의 기준(지금 방식의 잰 속도). 삭제 중 화면과 캡챠 화면이 이 하나를 같이 본다.
    // 일반 삭제가 도는 동안 1분마다 엔진의 이번 단계 평균 속도로 다시 보고, 단계가 바뀌면 버린다([MethodSpeedBase]).
    val speedBase = remember(state.isDeleting) { MethodSpeedBase(currentTimeMillis()) }
    var speedBasePerHour by remember(speedBase) { mutableStateOf(speedBase.perHour) }
    val measuredSpeed by rememberUpdatedState(state.methodSpeedPerHour)
    val processedThisPhase by rememberUpdatedState(state.speedSampleCount)
    val speedPhase by rememberUpdatedState(state.progressDeleteType)
    LaunchedEffect(speedBase) {
        if (!state.isDeleting) return@LaunchedEffect
        while (true) {
            if (speedBase.update(currentTimeMillis(), measuredSpeed, processedThisPhase, speedPhase)) speedBasePerHour = speedBase.perHour
            delay(1_000)
        }
    }
    // 지금 단계가 조건 때문에 절반 속도인지(조건 카드의 "조건 때문에 절반"과 같은 규칙). 일반·2Captcha·초고속 예상 속도를 같이 절반으로 본다.
    // 지우는 중이 아니면 기준도 예상 속도라 절반이어도 배수가 같아 보지 않는다.
    val runningPhaseHalved = state.isDeleting && state.halvedType(state.progressDeleteType)
    // 낮은 화면은 "어떻게 지울까요" 칸도 낮춰 삭제 중 화면이 스크롤 없이 다 보이고 클리너 탭 아래 줄이 잘리지 않게 한다(사용자 2026-11-23·11-25).
    // 넉넉한 화면은 그림 있는 큰 칸이 낫다(가림 비교 2026-12-22). 큰 칸은 삭제 중 화면에 약 690dp, 캡챠 화면에 약 610dp가 든다.
    // 안드로이드 창(Dialog) 안에서는 막대 높이가 0으로 읽혀 여기(메인 창)서 잰다.
    val systemBars = WindowInsets.systemBars
    val screenHeight = with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height - systemBars.getTop(this) - systemBars.getBottom(this)).toDp() }
    /** [fastProgress]면 초고속 진행 화면(초고속 "사용 중", 다른 줄은 초고속을 멈출지 묻는다). */
    @Composable
    fun MethodPicker(deleting: Boolean, fastProgress: Boolean = false, captcha: Boolean = false) {
        val count = accountCounts.first.toLong() + accountCounts.second
        val current = if (fastProgress) DeleteMethod.FAST else methodShown(deleting)
        // 지우는 중이 아니면 기준은 같은 조건의 예상 속도. 초고속 진행 화면은 배수를 두지 않는다(지금 줄 ×1은 뜻이 없다).
        // 고른 방식·초고속 진행 중과 상관없이 늘 같은 배수(일반 ×1 기준)를 보인다.
        val speeds = methodSpeedTexts(speedBasePerHour.takeIf { deleting },
            proxyCleaner?.pricing?.forFastEstimate(state.newestFirstAny), deleting && runningPhaseHalved)
        val resumeNote = resumeChargeNote(pendingCharge() != null, fastKakaoUrl() != null, fastBalanceChecked(), fastProgress || fastRunning())
        DeleteMethodPicker(
            uiColors = state.uiColors,
            low = screenHeight < if (captcha) 620.dp else 700.dp,
            current = current,
            fastPrice = proxyCleaner?.let { fastPriceText(it.pricing, count, it.balance, fastBalanceChecked(), fastProgress || fastRunning(),
                fastSettling, checkFailed = it.loadError != null && !it.isRefreshing, fastStopping = fastStopping) },
            fastSpeed = speeds[DeleteMethod.FAST],
            generalSpeed = speeds[DeleteMethod.GENERAL],
            twoCaptchaSpeed = speeds[DeleteMethod.TWO_CAPTCHA],
            onPick = { pickMethod(it, deleting, fastProgress = fastProgress) },
            // 낼 수 있는 신청이 있으면 "충전 이어서 ›"(누르면 그 개수를 넣은 충전 시트), 아니면 "N개 부족".
            fastPriceNote = proxyCleaner?.let {
                resumeNote ?: fastShortText(current == DeleteMethod.FAST, count, it.balance, fastBalanceChecked(), fastProgress || fastRunning())
            },
            onFastPriceNote = resumeNote?.let { { proxyCleaner?.countStep(FunnelStep.CHARGE_RESUME); openFastCharge() } },
            // 삭제 중 화면은 엔진이 실제로 키를 쓰는지만 본다(쓰면 2Captcha "사용 중").
            twoCaptchaPriceWon = twoCaptchaPriceWon(count),
            twoCaptchaNeedsCheck = current != DeleteMethod.TWO_CAPTCHA &&
                twoCaptchaNeedsCheck(state.twocaptchaKey, state.isTwocaptchaValid, state.isCheckingTwocaptcha, state.twoCaptchaOff)
        )
    }

    /** 클리너 탭 아래 시작 버튼을 시작 대신 쓸 때(초고속이 돌면 진행 화면, 초고속을 골랐는데 잔고를 모르면 다시 확인). */
    fun cleanerStartOverride(): Pair<String, () -> Unit>? {
        val controller = proxyCleaner ?: return null
        val (label, action) = startButtonOverride(fastRunning(), fastSettling, fastPicked, fastBalanceChecked()) ?: return null
        return label to when (action) {
            StartButtonOverride.OPEN_FAST_PROGRESS -> { { controller.showProgress = true } }
            StartButtonOverride.CHECK_BALANCE -> { {
                coroutineScope.launch {
                    controller.refresh()
                    if (!fastBalanceChecked()) proxyMessage = BALANCE_CHECK_FAILED
                }
                Unit
            } }
        }
    }

    val creditContent: @Composable () -> Unit = {
        if (proxyCleaner != null) ProxyCreditTabContent(
            uiColors = state.uiColors,
            controller = proxyCleaner,
            onRefresh = { coroutineScope.launch { if (proxyCleaner.pricing == null) proxyCleaner.loadPricing(); proxyCleaner.refresh() } },
            onOpenUrl = openUrl,
            onOpenProgress = if (showProxyCredits) null else { { proxyCleaner.showProgress = true } },
            onCharge = { openFastCharge() },
            chargeChecking = chargeChecking,
            onShowPendingCharge = { purchase ->
                proxyCleaner.countStep(FunnelStep.CHARGE_RESUME)
                val kakaoUrl = fastKakaoUrl()
                if (kakaoUrl != null) { chargedCount = null; chargeRequest = purchase to kakaoUrl }
                else proxyMessage = "가격 정보를 불러오지 못했어요" to "새로고침한 뒤 다시 시도해 주세요."
            },
            onStartDelete = if (canStartAfterCharge) ::startDeleteAfterCharge else null
        )
    }

    if (proxyCleaner != null) {
        // Without a charged account this is a local no-op; the account is created on "충전하기".
        LaunchedEffect(state.loginInfo?.userId) {
            if (state.loginInfo == null) return@LaunchedEffect
            // 계정마다 서버 작업이 따로 있으므로 로그인한 계정의 작업을 보여 준다.
            proxyCleaner.accountId = proxyUserId
            proxyCleaner.refresh()
            proxyCleaner.showProgress = proxyCleaner.hasActiveJob
        }
        // 충전 탭(또는 삭제 시작 창에서 연 충전 화면)을 열 때마다 한 번 센다.
        val creditsOpen = creditsVisible && state.loginInfo != null
        LaunchedEffect(creditsOpen) { if (creditsOpen) proxyCleaner.countStep(FunnelStep.CHARGE_TAB_OPEN) }
        LaunchedEffect(creditsVisible || state.showDeleteConfirmDialog) {
            if ((creditsVisible || state.showDeleteConfirmDialog) && proxyCleaner.userCode == null) {
                proxyCleaner.refresh()
            }
        }
        // Picks up operator charges without a manual refresh: quickly on the balance tab, slowly elsewhere.
        // 신청 창이 열려 있으면 단계가 바로 바뀌도록 더 자주 본다.
        val chargeWatching = chargeRequest != null && chargedCount == null
        val waitingPurchase = chargeRequest?.first?.takeIf { chargeWatching }
        LaunchedEffect(waitingPurchase?.id) { actions.onChargeWaiting(waitingPurchase) }
        // 주기 확인과 작업이 끝난 순간의 확인이 겹치면 같은 알림을 두 번 낸다.
        val balanceCheck = remember { Mutex() }
        suspend fun checkBalance() = balanceCheck.withLock {
            val pending = proxyCleaner.purchase.takeIf { !proxyCleaner.requestSeen }
            val charged = proxyCleaner.refreshBalance()
            if (pending != null && proxyCleaner.requestSeen && proxyCleaner.purchase?.id == pending.id) {
                actions.onChargeNotice("메시지를 확인했어요. 오픈채팅에서 ${formatWon(pending.amountWon.toDouble())}을 송금해 주세요.")
            }
            if (charged > 0) actions.onChargeNotice("충전됐어요 · ${formatNumber(charged)}개 지울 수 있어요")
            if (charged > 0) handOffOffer = charged
            if (charged > 0 && chargeRequest != null) chargedCount = charged
            else if (charged > 0) snackbarHostState.showSnackbar("충전됐어요 · ${formatNumber(charged)}개 지울 수 있어요")
        }
        LaunchedEffect(proxyCleaner.userCode != null, creditsVisible, chargeWatching) {
            if (proxyCleaner.userCode == null) return@LaunchedEffect
            while (true) {
                delay(if (chargeWatching) 3_000L else if (creditsVisible) 5_000L else 30_000L)
                checkBalance()
            }
        }
        val latestJob = proxyCleaner.job
        // 계정을 바꾸고 새 작업을 읽기 전에는 예전 계정의 작업이 남아 있으니 알리지 않는다.
        val jobIsCurrentAccount = proxyCleaner.jobForCurrentAccount
        LaunchedEffect(latestJob?.id, latestJob?.isActive, latestJob?.needsSettlement, proxyCleaner.showProgress, state.selectedTab, state.deleteUiActive, jobIsCurrentAccount) {
            if (latestJob == null || !jobIsCurrentAccount) return@LaunchedEffect
            if (proxyCleaner.showProgress && !latestJob.isActive && !latestJob.needsSettlement) {
                // 결과 창으로 봤으면 안내는 필요 없다.
                proxyCleaner.markJobSeen(latestJob.id)
                if (finishedNoticeJobId == latestJob.id) finishedNoticeJobId = null
            } else if (state.selectedTab == 0 && !state.deleteUiActive &&
                shouldShowFinishedJob(latestJob, proxyCleaner.seenFinishedJobIds, currentTimeMillis())) {
                finishedNoticeJobId = latestJob.id
                proxyCleaner.markJobSeen(latestJob.id)
            }
        }
        // 일반 삭제가 돌지 않으면 물을 게 없다. 나중에 시작한 일반 삭제에 예전 충전으로 묻지 않게 지운다.
        LaunchedEffect(handOffOffer, state.isDeleting) { if (!state.isDeleting) handOffOffer = null }
        // 이 계정 작업을 한 번은 읽은 뒤에만 센다(읽기 전의 "작업 없음"을 믿으면 앱을 다시 켠 사람의 도는 작업을 새 작업으로 본다).
        val tallyJob = proxyCleaner.job.takeIf { proxyCleaner.jobForCurrentAccount }
        val tallyReady = state.loginInfo != null && proxyCleaner.accountId != null && proxyCleaner.checkedAccountId == proxyCleaner.accountId &&
            proxyCleaner.jobForCurrentAccount
        LaunchedEffect(state.loginInfo, tallyReady, tallyJob?.id, tallyJob?.deletedCount) {
            if (tallyReady) fastDeleted = tallyFastDeleted(fastDeleted, state.loginInfo, tallyJob?.id, tallyJob?.deletedCount ?: 0)
        }
        LaunchedEffect(Unit) { proxyCleaner.loadPricing() }
        // 처음에 가격 파일을 못 받았으면 앱·창으로 돌아올 때 다시 받는다.
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(windowFocused) { if (windowFocused && proxyCleaner.pricingFailed) proxyCleaner.loadPricing() }
        // 중단 뒤 정산 대기 중일 때도 계속 갱신해야 정산 결과와 잔고가 화면에 반영된다.
        LaunchedEffect(proxyCleaner.job?.id, proxyCleaner.anyJobActive, proxyCleaner.job?.needsSettlement) {
            if (proxyCleaner.anyJobActive || proxyCleaner.job?.needsSettlement == true) proxyCleaner.pollActiveJob()
        }
        // 중단 후 정산이 끝날 때까지 서버가 마저 지울 수 있으므로 정산까지 기다렸다가 새로고침한다.
        val proxyJobRunning = proxyCleaner.anyJobActive || proxyCleaner.job?.needsSettlement == true
        var proxyJobWasRunning by remember { mutableStateOf(false) }
        LaunchedEffect(proxyJobRunning) {
            val finished = proxyJobWasRunning && !proxyJobRunning
            proxyJobWasRunning = proxyJobRunning
            if (finished) {
                actions.onRemoteDeletionFinished()
                // 작업을 지켜보던 확인은 끝나는 순간 취소돼, 돌려받은 개수가 다음 주기(최대 30초)까지 옛 값으로 보였다.
                checkBalance()
            }
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            try {
                remoteBanner = fetchRemoteBannerConfig(localBannerJson)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Throwable) {
                // 못 받았으면 떠 있던 공지를 그대로 둔다.
            }
            delay(REMOTE_BANNER_REFRESH_INTERVAL_MILLIS)
        }
    }

    val pinnedBottomBar = remember { PinnedBottomBarHost() }
    CompositionLocalProvider(LocalPinnedBottomBar provides pinnedBottomBar) {
    Scaffold(
        modifier = modifier.fillMaxSize().background(state.uiColors.background).ignoringPressAfterSheet()
            .then(if (applySystemBarsPadding) Modifier.systemBarsPadding().imePadding() else Modifier),
        containerColor = state.uiColors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (state.shownTab != DM_TAB) HeaderCard(state, actions, onAccount = { showAccounts = true })
        },
        bottomBar = {
            Column {
            // 탭 화면이 고정한 주 버튼(스크롤 없이 늘 보임). 내용 칸과 같은 폭.
            pinnedBottomBar.content?.let { bar ->
                // 본문이 버튼 아래로 더 이어질 때만 경계선(시트·창의 고정 버튼과 같은 모양).
                Box(Modifier.fillMaxWidth().background(state.uiColors.background).drawBehind {
                    if (scrollState.canScrollForward) drawLine(state.uiColors.outline, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
                }, contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.then(if (maxContentWidth != Dp.Unspecified) Modifier.widthIn(max = maxContentWidth) else Modifier)
                        .fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) { bar() }
                }
            }
            // 키보드가 떠 있는 동안은 아래 탭을 숨겨 입력 칸이 보일 자리를 넓힌다(고정 주 버튼은 키보드 위에 남는다).
            val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            // 브라우저판은 사파리 도구막대가 아래에 늘 있어, 뒤로 가기가 있는 더보기 안쪽 화면에서는 앱 탭을 숨긴다(막대가 세 겹 쌓이지 않게).
            val stackedBars = LocalScreenFeatures.current.inBrowser && state.selectedTab in MORE_SUBPAGES
            if (state.loginInfo != null && !state.deleteBlocksScreen && !imeVisible && !stackedBars &&
                !(state.shownTab == DM_TAB && DmNav.chatCoversList)) TabsCard(state, actions, showCredits = proxyCleaner != null,
                cleanerBusy = state.deleteUiActive || fastRunning(),
                onReselectCleaner = { coroutineScope.launch { scrollState.animateScrollTo(0) } })
            }
        }
    ) { contentPadding ->
        Box(Modifier.fillMaxSize().padding(contentPadding), contentAlignment = Alignment.TopCenter) {
            // 대화는 제 스크롤과 아래 입력 칸이 있어 스크롤 칸 밖에 따로 그린다.
            if (state.shownTab == DM_TAB) DmScreen(state.uiColors, onLeave = { actions.onTabChange(MORE_TAB) }, onRelogin = LocalScreenFeatures.current.relogin ?: requestLogout)
            else Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (maxContentWidth != Dp.Unspecified) Modifier.widthIn(max = maxContentWidth) else Modifier)
                    .verticalScroll(scrollState)
                    .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp)
            ) {
                if (!state.deleteBlocksScreen) {
                    val reload = screenFeatures.reloadPage
                    if (updateOpened && reload != null) ReloadAfterUpdateNotice(Modifier.padding(vertical = 8.dp), onReload = reload, onReopen = actions.onOpenUpdate)
                    else UpdateNotice(state.currentVersion, state.latestVersion, state.isCheckingVersion,
                        modifier = Modifier.padding(vertical = 8.dp), onUpdateClick = openUpdate)
                }
                if (state.deleteBlocksScreen) {
                    DeleteRunningContent(
                        uiColors = state.uiColors,
                        loginId = state.runningLoginId,
                        currentGallery = state.displayedGallery,
                        progress = state.itemProgress() ?: state.displayedProgress,
                        deletedCount = state.displayedDeletedCount,
                        itemCounts = state.itemCounts,
                        totalCount = state.displayedTotalCount,
                        latestLog = state.displayedDeleteLog.lastOrNull(),
                        itemProgressCounts = state.itemProgressCounts(),
                        onStop = actions.onStopRunningClick,
                        // 진행 창을 닫아도 이 화면에서 다시 열 수 있게 한다.
                        onOpenProgress = (::openDeleteProgress).takeIf { !state.showDeleteProgressDialog },
                        waitingCaptcha = state.showCaptchaDialog
                    )
                } else if (state.shownTab == null) {
                    val loginPrompt = LocalScreenFeatures.current.loginPrompt
                    if (loginPrompt != null) loginPrompt()
                    else subpageStateHolder.SaveableStateProvider(LOGIN_SCREEN_KEY) {
                        LoginCard(
                            uiColors = state.uiColors,
                            savedAccounts = state.savedAccounts,
                            accountImage = state.savedAccountImage,
                            id = state.id,
                            onIdChange = actions.onIdChange,
                            pw = state.pw,
                            onPwChange = actions.onPwChange,
                            saveLogin = state.saveLogin,
                            credentialStorageSupported = state.credentialStorageSupported,
                            onSaveLoginChange = actions.onSaveLoginChange,
                            isLoggingIn = state.isLoggingIn,
                            sessionExpired = state.sessionExpired,
                            onSavedAccountClick = actions.onSavedAccountClick,
                            onDeleteSavedAccountClick = actions.onDeleteSavedAccountClick,
                            onLoginClick = actions.onLoginClick
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    NoLoginToolsSection(
                        uiColors = state.uiColors,
                        rankingStatus = galleryRankingBadge(),
                        onOpenRanking = { actions.onTabChange(RANKING_TAB) },
                        userPostsStatus = userPostSearchBadge(),
                        onOpenUserPosts = { actions.onTabChange(USER_POSTS_TAB) }
                    )
                    Spacer(Modifier.height(8.dp))
                    // 로그인 전에는 더보기 탭이 없으므로 사용법·처리방침은 여기서만 열 수 있다.
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        TextButton(onClick = { openUrl(helpUrl) }) {
                            Text("사용법", color = state.uiColors.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { openUrl(PRIVACY_POLICY_URL) }) {
                            Text("개인정보처리방침", color = state.uiColors.textSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else {
                    // 로그인 전 갤창랭킹·반고닉 글 찾기는 그 화면만 보인다.
                    if (state.loginInfo != null) {
                        // 업데이트 뒤 "새로고침" 띠가 떠 있는 동안은 "다시 설치해 주세요" 같은 공지와 말이 엇갈려 숨긴다.
                        remoteBanner
                            ?.takeUnless { it.id == dismissedBannerId || updateOpened || !it.showsOn(state.currentVersion) }
                            ?.let { banner ->
                                RemoteBannerCard(
                                    banner = banner,
                                    uiColors = state.uiColors,
                                    onAction = { url -> runCatching { uriHandler.openUri(url) } },
                                    onDismiss = { dismissedBannerId = banner.id }
                                )
                                Spacer(Modifier.height(20.dp))
                            }
                        // 계정은 모든 탭에서 제목 줄 오른쪽에 있다([accountInHeader]). 글·댓글 수는 클리너 탭의 지울 대상 줄에 있다.
                        GallogBlockedLine(state.uiColors, Modifier.padding(start = 4.dp, bottom = 12.dp))
                    }
                    if (!state.showDeleteProgressDialog) {
                        when (state.selectedTab) {
                            0 -> Column {
                                val bandJob = proxyCleaner?.job
                                // 일반 삭제 중: 진행 창을 닫아도 맨 위 진행 바로 다시 열고, 다른 탭도 오갈 수 있다(초고속 진행 띠와 같은 방식).
                                // 아래 설정 대신 요약만 보인다(도는 삭제와 다른 조건으로 새 삭제를 시작하지 않게).
                                if (state.deleteUiActive) {
                                    DeleteRunningBand(
                                        uiColors = state.uiColors,
                                        progress = state.itemProgress() ?: state.displayedProgress,
                                        deletedCount = state.itemCounts.deleted,
                                        captcha = state.displayedDeleteLog.lastOrNull()?.contains("2Captcha 캡챠 해결 중") == true,
                                        onOpen = ::openDeleteProgress,
                                        waitingCaptcha = state.showCaptchaDialog
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = state.uiColors.textSecondary,
                                            modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("삭제 중에는 조건을 바꿀 수 없어요", style = MaterialTheme.typography.bodySmall,
                                            color = state.uiColors.textSecondary)
                                    }
                                    Spacer(Modifier.height(16.dp))
                                } else if (unseenDeleteResult) {
                                    DeleteRunningBand(
                                        uiColors = state.uiColors,
                                        progress = 1f,
                                        // 함께 지우기면 두 단계 합계(결과 창과 같은 숫자).
                                        deletedCount = state.runResult?.counts?.deleted
                                            ?: (state.itemCounts.deleted + state.itemCounts.earlierPhasesDeleted),
                                        captcha = false,
                                        onOpen = actions.onOpenDeleteProgress,
                                        finished = true
                                    )
                                    Spacer(Modifier.height(20.dp))
                                }
                                // 이 계정 작업이 돌거나 정산을 기다리면(마무리 중) 진행 띠. 3줄·시작 버튼·시작 창과 같은 기준이다.
                                if (!state.deleteUiActive && proxyCleaner?.jobBusy == true && bandJob != null) {
                                    UltraButton(
                                        proxyBandText(bandJob),
                                        onClick = { proxyCleaner.showProgress = true },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(Modifier.height(20.dp))
                                }
                                // 앱을 꺼 둔 사이 끝난 초고속 삭제 결과를 한 번 알린다. 띄우는 순간 본 것으로 저장하고, 이번 실행 동안만 남긴다.
                                if (proxyCleaner != null && bandJob != null && finishedNoticeJobId == bandJob.id && !bandJob.isActive &&
                                    proxyCleaner.jobForCurrentAccount) {
                                    FinishedProxyJobNotice(state.uiColors, bandJob.deletedCount) {
                                        finishedNoticeJobId = null
                                        proxyCleaner.showProgress = true
                                    }
                                    Spacer(Modifier.height(20.dp))
                                }
                                state.cleanerWarning?.let {
                                    Text(it.keepWords(), style = MaterialTheme.typography.bodyMedium, color = state.uiColors.warningText)
                                    Spacer(Modifier.height(20.dp))
                                }
                                if (showsStoppedDeleteNotice(state.stopTraceLoginId, state.loginInfo?.userId, state.deleteUiActive, deleteRanThisSession)) {
                                    // 시작 버튼과 같은 흐름(고른 갤러리는 계정별로 되살아나 있다).
                                    StoppedDeleteNotice(state.uiColors,
                                        onRestart = { cleanerStartOverride()?.second?.invoke() ?: actions.onShowDeleteDialog() },
                                        onDismiss = actions.onDismissStopTrace,
                                        text = state.stopTraceText ?: "지난 삭제가 멈췄어요",
                                        actionLabel = state.stopTraceActionLabel ?: "다시 시작 ›")
                                    Spacer(Modifier.height(4.dp))
                                }
                                // 앱이 꺼져 멈춘 방명록 보내기. 누르면 되살린 명단·메시지가 있는 방명록 탭으로(보낸 사람은 보낼 때 건너뛴다).
                                if (showsStoppedDeleteNotice(state.guestbookStopTraceLoginId, state.loginInfo?.userId,
                                        deleting = state.guestbookIsSending || state.deleteUiActive, ranThisSession = false)) {
                                    StoppedDeleteNotice(state.uiColors,
                                        onRestart = { actions.onDismissGuestbookStopTrace(); actions.onTabChange(GUESTBOOK_TAB) },
                                        onDismiss = actions.onDismissGuestbookStopTrace,
                                        // 오른쪽 버튼 글이 길면 좁은 폰·큰 글씨에서 왼쪽 글이 잘려(320dp·1.3배 캡처) 둘 다 짧게.
                                        text = "방명록이 멈췄어요", actionLabel = "이어서 ›")
                                    Spacer(Modifier.height(4.dp))
                                }
                                Box {
                                // 삭제 중엔 바꿀 수 없는 설정 대신 무엇을 어떻게 지우는지 요약만 보인다(시작 버튼도 없다).
                                CompositionLocalProvider(LocalPinnedBottomBar provides pinnedBottomBar) {
                                DcCleanerTabContent(
                                uiColors = state.uiColors,
                                itemCountOf = { type -> state.loginInfo?.let { withCommas(if (type == "posting") it.article_num else it.comment_num) } },
                                postingGallList = state.postingGallList,
                                commentGallList = state.commentGallList,
                                deleteType = state.deleteType,
                                onDeleteTypeChange = actions.onDeleteTypeChange,
                                onShowDeleteDialog = actions.onShowDeleteDialog,
                                selectedGallList = state.selectedGallList,
                                onSelectedGallListChange = actions.onSelectedGallListChange,
                                minRecommendToKeep = state.minRecommendToKeep,
                                onMinRecommendToKeepChange = actions.onMinRecommendToKeepChange,
                                minCommentToKeep = state.minCommentToKeep,
                                onMinCommentToKeepChange = actions.onMinCommentToKeepChange,
                                minViewToKeep = state.minViewToKeep,
                                onMinViewToKeepChange = actions.onMinViewToKeepChange,
                                recommendFilterEnabled = state.recommendFilterEnabled,
                                onRecommendFilterEnabledChange = actions.onRecommendFilterEnabledChange,
                                commentFilterEnabled = state.commentFilterEnabled,
                                onCommentFilterEnabledChange = actions.onCommentFilterEnabledChange,
                                viewFilterEnabled = state.viewFilterEnabled,
                                onViewFilterEnabledChange = actions.onViewFilterEnabledChange,
                                postContentFilterEnabled = state.postContentFilterEnabled,
                                onPostContentFilterEnabledChange = actions.onPostContentFilterEnabledChange,
                                postContentRegex = state.postContentRegex,
                                onPostContentRegexChange = actions.onPostContentRegexChange,
                                postContentRegexNegate = state.postContentRegexNegate,
                                onPostContentRegexNegateChange = actions.onPostContentRegexNegateChange,
                                myPostFilterEnabled = state.myPostFilterEnabled,
                                onMyPostFilterEnabledChange = actions.onMyPostFilterEnabledChange,
                                dcconOnlyFilterEnabled = state.dcconOnlyFilterEnabled,
                                onDcconOnlyFilterEnabledChange = actions.onDcconOnlyFilterEnabledChange,
                                commentContentFilterEnabled = state.commentContentFilterEnabled,
                                onCommentContentFilterEnabledChange = actions.onCommentContentFilterEnabledChange,
                                commentContentRegex = state.commentContentRegex,
                                onCommentContentRegexChange = actions.onCommentContentRegexChange,
                                commentContentRegexNegate = state.commentContentRegexNegate,
                                onCommentContentRegexNegateChange = actions.onCommentContentRegexNegateChange,
                                dateFilterEnabled = state.dateFilterEnabled,
                                onDateFilterEnabledChange = actions.onDateFilterEnabledChange,
                                deleteNewestFirst = state.deleteNewestFirst,
                                onDeleteNewestFirstChange = actions.onDeleteNewestFirstChange,
                                deleteQuestionPosts = state.deleteQuestionPosts,
                                onDeleteQuestionPostsChange = actions.onDeleteQuestionPostsChange,
                                minPostAgeDaysToDelete = state.minPostAgeDaysToDelete,
                                onMinPostAgeDaysToDeleteChange = actions.onMinPostAgeDaysToDeleteChange,
                                dateRecentOnly = state.dateRecentOnly,
                                onDateRecentOnlyChange = actions.onDateRecentOnlyChange,
                                recordGuestbookLog = state.recordGuestbookLog,
                                // 일반 삭제 중(잠긴 탭)에는 진행 화면과 같이 실제로 도는 방식을 보인다.
                                lockedMethod = methodShown(true).takeIf { state.deleteUiActive },
                                lockedTypes = state.typesToDelete,
                                lockedJobName = state.displayedGallery.takeIf { state.deleteUiActive && isNumbersOnlyJob(it) },
                                methodPicker = { MethodPicker(deleting = state.deleteUiActive) },
                                // 일반 삭제 중(잠긴 탭)에는 충전돼 초고속이 켜져도 지금 도는 방식(3줄과 같은 [methodShown])대로 보인다.
                                runOnServer = fastShown && !state.deleteUiActive,
                                startOverride = cleanerStartOverride(),
                                // 조건 카드는 지금 고치는 종류의 카드라 그 종류의 최근부터만 본다.
                                proxySpeedPerHour = proxyCleaner?.pricing?.forFastEstimate(state.deleteNewestFirst)
                                    ?.let { hourlyDeletionCount(it.deletionsPerSecond) },
                                deleteBoth = state.deleteBoth,
                                startsBoth = state.typesToDelete.size == 2,
                                noGalleryType = state.unselectedType(),
                                noDeleteTarget = state.noDeleteTarget,
                                conditionsNotSaved = state.conditionsTooLongToSave,
                                onDeleteTargetsChange = actions.onDeleteTargetsChange,
                                commentFirst = state.commentFirst,
                                onCommentFirstChange = actions.onCommentFirstChange,
                                otherSelectedCount = state.otherSelectedGallList.size,
                                otherOnlyGallery = state.otherSelectedGallList.singleOrNull()?.let(state.gallListOf(if (state.deleteType == "posting") "comment" else "posting")::get),
                                activeFilters = state.activeFilters,
                                otherActiveFilters = state.otherActiveFilters,
                                onResetConditions = actions.onResetConditions
                                )
                                }
                                }
                            }
                            1 -> GuestbookTabContent(
                                uiColors = state.uiColors,
                                coroutine = coroutineScope,
                                userListText = state.guestbookUserListText,
                                onUserListTextChange = actions.onGuestbookUserListTextChange,
                                messageText = state.guestbookMessageText,
                                onMessageTextChange = actions.onGuestbookMessageTextChange,
                                secret = state.guestbookSecret,
                                onSecretChange = actions.onGuestbookSecretChange,
                                showConfirmDialog = state.guestbookShowConfirmDialog,
                                onShowConfirmDialogChange = actions.onGuestbookShowConfirmDialogChange,
                                // 방금 보낸 명단을 그대로 다시 보내려 하면 확인 창에서 알린다(모두 실패했으면 다시 보내도 되니 알리지 않는다).
                                justSentIds = lastGuestbookIds.takeIf { state.guestbookSuccessCount > 0 },
                                isSending = state.guestbookIsSending,
                                onIsSendingChange = actions.onGuestbookIsSendingChange,
                                progressDone = state.guestbookProgressDone,
                                onProgressDoneChange = actions.onGuestbookProgressDoneChange,
                                progressTotal = state.guestbookProgressTotal,
                                onProgressTotalChange = actions.onGuestbookProgressTotalChange,
                                onSuccessCountChange = actions.onGuestbookSuccessCountChange,
                                onFailCountChange = actions.onGuestbookFailCountChange,
                                cacheEnabled = state.guestbookCacheEnabled,
                                cachedUserCount = state.guestbookCachedUserCount,
                                onFilterCachedUsers = actions.onFilterGuestbookCachedUsers,
                                onClearCachedUsers = actions.onClearGuestbookCachedUsers,
                                onResolveUserList = actions.onResolveGuestbookUserList,
                                onStartGuestbookSend = { ids, message, secret ->
                                    lastGuestbookIds = ids
                                    lastGuestbookSecret = secret
                                    actions.onStartGuestbookSend(ids, message, secret)
                                },
                                onOpenRanking = { actions.onTabChange(RANKING_TAB) },
                                onOpenProgress = actions.onOpenGuestbookProgress
                            )
                            COMMENT_CLEANER_TAB -> CommentCleanerTabContent(
                                running = state.commentCleanerRunning,
                                onStartCommentCleaner = actions.onStartCommentCleaner,
                                onStopCommentCleaner = actions.onStopCommentCleaner,
                                uiColors = state.uiColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                            3 -> creditContent()
                            MORE_TAB -> MoreTabContent(
                                uiColors = state.uiColors,
                                commentCleanerStatus = commentCleanerBadge(state.commentCleanerRunning),
                                guestbookStatus = if (state.guestbookIsSending)
                                    "보내는 중 ${state.guestbookProgressDone}/${state.guestbookProgressTotal}" else null,
                                isDarkTheme = state.isDarkTheme,
                                currentVersion = state.currentVersion,
                                onOpenCommentCleaner = { actions.onTabChange(COMMENT_CLEANER_TAB) },
                                // 보내는 중에는 닫아 둔 진행 창을 다시 연다.
                                onOpenGuestbook = { if (state.guestbookIsSending) actions.onOpenGuestbookProgress() else actions.onTabChange(GUESTBOOK_TAB) },
                                rankingStatus = galleryRankingBadge(),
                                onOpenRanking = { actions.onTabChange(RANKING_TAB) },
                                userPostsStatus = userPostSearchBadge(),
                                onOpenUserPosts = { actions.onTabChange(USER_POSTS_TAB) },
                                onOpenDm = { actions.onTabChange(DM_TAB) },
                                onDarkThemeChange = actions.onDarkThemeChange,
                                recordGuestbookLog = state.recordGuestbookLog,
                                onRecordGuestbookLogChange = actions.onRecordGuestbookLogChange,
                                deleting = state.deleteUiActive,
                                onOpenManual = { openUrl(helpUrl) },
                                onContact = openContact,
                                onAppInfo = { showAppInfo = true },
                                onOpenPrivacy = { openUrl(PRIVACY_POLICY_URL) },
                                onLogout = requestLogout
                            )
                            RANKING_TAB -> subpageStateHolder.SaveableStateProvider(RANKING_TAB) {
                                // 받는 사람만 채우고, 메시지와 보내기는 방명록 화면에서 직접 한다. 칸이 비어 있지 않으면 바꿀지 더할지 묻는다.
                                var pendingGuestbookIds by remember { mutableStateOf<List<String>?>(null) }
                                fun putGuestbookIds(text: String) {
                                    pendingGuestbookIds = null
                                    actions.onGuestbookUserListTextChange(text)
                                    actions.onTabChange(GUESTBOOK_TAB)
                                }
                                GalleryRankingContent(
                                    uiColors = state.uiColors,
                                    // 방명록은 로그인해야 보낼 수 있어 로그인 전에는 넣기 버튼을 숨긴다.
                                    onSendGuestbook = if (state.loginInfo == null) null else { ids ->
                                        if (state.guestbookUserListText.isBlank()) putGuestbookIds(ids.joinToString("\n"))
                                        else pendingGuestbookIds = ids
                                    },
                                    guestbookSending = state.guestbookIsSending
                                )
                                pendingGuestbookIds?.let { ids ->
                                    GuestbookRecipientsInsertDialog(
                                        uiColors = state.uiColors,
                                        existingText = state.guestbookUserListText,
                                        newCount = ids.size,
                                        onReplace = { putGuestbookIds(ids.joinToString("\n")) },
                                        onAdd = { putGuestbookIds(addGuestbookRecipients(state.guestbookUserListText, ids)) },
                                        onDismiss = { pendingGuestbookIds = null }
                                    )
                                }
                            }
                            USER_POSTS_TAB -> subpageStateHolder.SaveableStateProvider(USER_POSTS_TAB) {
                                UserPostSearchContent(uiColors = state.uiColors)
                            }
                        }
                    }
                }

                // 고정 버튼이 있는 탭은 버튼이 아래를 받쳐 주니 여백을 더하지 않는다.
                if (pinnedBottomBar.content == null) Spacer(Modifier.height(24.dp))
            }

            if (state.shownTab != DM_TAB) PlatformVerticalScrollbar(
                scrollState = scrollState,
                uiColors = state.uiColors,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .padding(top = 8.dp, bottom = 8.dp, end = 4.dp)
            )

            if (!showProxyCredits) SnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter))
            state.loginInfo?.takeIf { showAccounts }?.let { info ->
                AccountSheet(state.uiColors, info, state.profileImage, state.savedAccounts, state.savedAccountImage,
                    onSwitch = { showAccounts = false; requestLeave(AccountSwitch.Next(it)) }, onLogout = { showAccounts = false; requestLogout() }, onDismiss = { showAccounts = false })
            }
            logoutLossLines?.let { lines ->
                WorkLossDialog(state.uiColors, title = if (leavingFor != null) "계정을 바꿀까요?" else "로그아웃할까요?", lines = lines, confirmLabel = if (leavingFor != null) "바꾸기" else "로그아웃",
                    onConfirm = { logoutLossLines = null; leave(leavingFor?.let { AccountSwitch.Next(it.id) }) }, onDismiss = { logoutLossLines = null })
            }
            // 앞에서부터 보내므로 보낸 수 뒤가 안 보낸 사람이다. 화면이 다시 만들어져 명단을 잊었으면(개수가 다르면) null(버튼 숨김).
            // 스스로 멈췄으면 실패한 사람도 남기고, 이 명단을 복사한다(사용자 2026-12-15).
            val guestbookKeep = guestbookKeepIds(lastGuestbookIds, state.guestbookProgressDone, state.guestbookProgressTotal,
                state.guestbookFailedIds, autoStopped = state.guestbookAutoStopReason != null)
            ScreenDialogs(
                captchaHidden = captchaHidden,
                onCaptchaHiddenChange = { hidden -> captchaHiddenEpisode = if (hidden) state.captchaEpisode else null },
                state = state,
                actions = actions,
                showTwoCaptchaSetup = showTwoCaptchaSetup,
                onShowTwoCaptchaSetupChange = { showTwoCaptchaSetup = it },
                coroutineScope = coroutineScope,
                snackbarHostState = snackbarHostState,
                // 시작 창에서만 쓴다. 갤러리 안내가 설정 JSON 크기를 재므로 창이 닫혀 있으면 만들지 않는다.
                proxySummary = proxyCleaner?.takeIf { state.showDeleteConfirmDialog }
                    ?.let { controller -> state.proxyStartSummary(controller, accountCounts) },
                useProxy = dialogUseProxy.value,
                onConfirmProxyStart = ::beginProxyStart,
                onOpenCredits = proxyCleaner?.let { { openFastCharge() } },
                progressMethodPicker = { MethodPicker(deleting = true) },
                captchaMethodPicker = { MethodPicker(deleting = true, captcha = true) },
                guestbookKeepList = guestbookKeep,
                onKeepUnsentGuestbook = guestbookKeep?.let { ids -> {
                    actions.onGuestbookUserListTextChange(ids.joinToString("\n"))
                    lastGuestbookSecret?.let(actions.onGuestbookSecretChange)
                    actions.onCloseGuestbookProgress()
                    actions.onTabChange(GUESTBOOK_TAB)
                } },
                // 실패한 사람만 받는 사람 칸에 넣고 방명록 화면으로 간다(메시지는 그대로라 바로 다시 보낼 수 있다).
                onRetryFailedGuestbook = state.guestbookFailedIds.takeIf { it.isNotEmpty() }?.let { ids -> {
                    actions.onGuestbookUserListTextChange(ids.joinToString("\n"))
                    lastGuestbookSecret?.let(actions.onGuestbookSecretChange)
                    actions.onCloseGuestbookProgress()
                    actions.onTabChange(GUESTBOOK_TAB)
                } },
                onRetryBalance = proxyCleaner?.let { controller -> { coroutineScope.launch { controller.refresh() }; Unit } },
                // 창 안에서 바꾸면 눈에 띄지 않고, 갤러리·조건이 함께 바뀌므로 창을 닫고 맨 위에서 확인하게 한다.
                onAddComments = {
                    actions.onDismissStartDeletion()
                    actions.onDeleteTargetsChange(setOf("posting", "comment"))
                    coroutineScope.launch {
                        scrollState.animateScrollTo(0)
                        snackbarHostState.showSnackbar("댓글도 동시에 지울게요. 댓글 갤러리와 조건을 확인하고 시작해 주세요")
                    }
                }
            )
            val proxyJob = proxyCleaner?.job
            if (proxyCleaner != null && proxyCleaner.showProgress && proxyJob != null && !state.showDeleteProgressDialog) {
                TaskProgressDialog(onBack = { proxyCleaner.showProgress = false }) {
                    ProxyJobProgressCard(state.uiColors, proxyJob, proxyCleaner,
                        onClose = { proxyCleaner.showProgress = false },
                        onStop = { proxyCancelVisible = true },
                        // 계정을 바꾼 직후 남은 예전 계정 작업에서는 바꾸지 않는다.
                        methodPicker = if (proxyCleaner.jobForCurrentAccount) { { MethodPicker(deleting = false, fastProgress = true) } } else null,
                        onContact = openContact,
                        // 충전한 개수를 다 써서 멈췄으면 계정 전체 글·댓글 수로 충전 시트를 연다(잔고는 시트가 뺀다). 충전하면 "삭제 시작하기"로 이어 간다.
                        // 작업이 끝나면 글·댓글 수를 다시 받아 오므로 로그인 정보의 개수가 남은 개수다(받기 전이면 조금 많을 수 있다).
                        onChargeAndContinue = {
                            proxyCleaner.showProgress = false
                            openFastCharge()
                        },
                        // 충전 대신 남은 것을 앱에서 지우기: 초고속만 끄고(2Captcha 설정은 그대로) 삭제 시작 창을 연다(무엇을 지울지 다시 보고 시작).
                        // 삭제가 도는 중이거나 예전 계정 작업이면 버튼을 두지 않는다("삭제 시작하기"와 같은 조건).
                        onContinueGeneral = if (canStartAfterCharge && proxyCleaner.jobForCurrentAccount) { {
                            proxyCleaner.showProgress = false
                            proxyCleaner.serverOptOut = true
                            actions.onTabChange(0)
                            actions.onShowDeleteDialog()
                        } } else null,
                        twoCaptcha = localTwoCaptcha)
                }
            } else if (proxyCleaner?.isStarting == true || handingOff) {
                TaskProgressDialog { ProxyStartingCard(state.uiColors, stoppingLocal = handingOff) }
            }
            if (proxyCleaner != null) {
                if (showProxyCredits) Dialog(
                    onDismissRequest = { showProxyCredits = false },
                    properties = DialogProperties(usePlatformDefaultWidth = false)
                ) {
                    FullScreenDialogWindow()
                    Surface(Modifier.fillMaxSize(), color = state.uiColors.background) {
                        Column(Modifier.fillMaxSize()) {
                            // 다른 전체 화면 창(견적·진행)처럼 제목 오른쪽 위 X로 닫는다.
                            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text("충전", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                                IconButton(onClick = { showProxyCredits = false }) {
                                    Icon(androidx.compose.material.icons.Icons.Default.Close, contentDescription = "닫기")
                                }
                            }
                            HorizontalDivider(color = state.uiColors.outline)
                            Box(Modifier.weight(1f)) {
                                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                                    // 고정 자리는 창 뒤의 탭 화면에 있다. 비워 두면 "충전하기"가 창 안 제자리에 나온다.
                                    CompositionLocalProvider(LocalPinnedBottomBar provides null) { creditContent() }
                                }
                                SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter))
                            }
                        }
                    }
                }
                if (proxyConsentVisible) ProxyConsentDialog(
                    uiColors = state.uiColors,
                    onAgree = {
                        proxyConsentVisible = false
                        if (proxyCleaner.saveConsent()) continueProxyStart()
                        else proxyMessage = "동의를 저장하지 못했어요" to "잠시 후 다시 시도해 주세요."
                    },
                    onOpenUrl = openUrl,
                    onDismiss = { proxyConsentVisible = false }
                )
                if (proxyPasswordVisible) ProxyPasswordDialog(
                    uiColors = state.uiColors,
                    userId = proxyUserId,
                    onConfirm = { password ->
                        proxyPasswordVisible = false
                        proxyPassword = password
                        launchProxyStart(password)
                    },
                    onDismiss = {
                        proxyPasswordVisible = false
                        if (restrictedProxyNumbers != null) {
                            restrictedProxyNumbers = null
                            proxyCleaner.retryRestrictedAnswers()
                        }
                    }
                )
                // 묻는 사이 작업이 끝났거나 창을 연 3줄(초고속 진행 화면·클리너 탭)이 사라졌으면 창을 닫는다.
                val stopFastValid = stopFastDialogStillValid(
                    pickerVisible = !state.showDeleteProgressDialog &&
                        (proxyCleaner.showProgress || (state.selectedTab == 0 && !state.deleteUiActive)),
                    jobForCurrentAccount = proxyCleaner.jobForCurrentAccount, jobActive = proxyCleaner.hasActiveJob)
                LaunchedEffect(stopFastValid, stopFastFor) { if (!stopFastValid) stopFastFor = null }
                stopFastFor?.takeIf { stopFastValid }?.let { picked ->
                    val name = if (picked == DeleteMethod.TWO_CAPTCHA) "2Captcha" else "일반"
                    AlertDialog(
                        onDismissRequest = { stopFastFor = null },
                        title = { Text("초고속 삭제를 멈추고 ${name}으로 바꿀까요?".keepWords()) },
                        text = { Text("쓰지 않은 개수는 그대로 남아요".keepWords()) },
                        confirmButton = {
                            DialogButtons("멈추고 바꾸기", dismiss = "계속 지우기", onDismiss = { stopFastFor = null }, danger = true, onConfirm = {
                                stopFastFor = null
                                coroutineScope.launch {
                                    // 초고속 중단 창(ProxyCancelDialog)과 같은 길로 멈춘 뒤 모드만 바꾼다. 새 삭제는 사용자가 클리너 탭에서 시작한다.
                                    proxyCleaner.cancel()?.let { proxyMessage = "작업을 중단하지 못했어요" to it; return@launch }
                                    // 멈춘 직후엔 잔고를 다시 읽지 않아 지금 모드로 판단하면 틀린다(초고속이 남는다). 고른 방식을 그대로 적용하고,
                                    // 2Captcha 키가 없어 설정 창만 열려도 다음 시작이 초고속이 되지 않게 초고속을 끈다.
                                    proxyCleaner.serverOptOut = true
                                    val next = methodAfterFastStop(picked, hasTwoCaptchaKey)
                                    // 설정 창이 열리면 진행 화면을 닫아 그 창이 가려지지 않게 한다.
                                    if (next == MethodAction.OPEN_TWO_CAPTCHA_SETUP) proxyCleaner.showProgress = false
                                    pickMethod(picked, deleting = false, countTap = false, action = next)
                                }
                            })
                        }
                    )
                }
                // 묻는 사이 작업이 끝나면 중단 창도 닫는다(끝난 작업에 "중단"을 묻지 않게).
                LaunchedEffect(proxyCancelVisible, proxyCleaner.hasActiveJob) {
                    if (proxyCancelVisible && !proxyCleaner.hasActiveJob) proxyCancelVisible = false
                }
                if (proxyCancelVisible) ProxyCancelDialog(
                    uiColors = state.uiColors,
                    onConfirm = {
                        proxyCancelVisible = false
                        coroutineScope.launch {
                            proxyCleaner.cancel()?.let { proxyMessage = "작업을 중단하지 못했어요" to it }
                        }
                    },
                    onDismiss = { proxyCancelVisible = false }
                )
                fastChargeSheet?.let { entry ->
                    val pricing = proxyCleaner.pricing
                    val kakaoUrl = pricing?.kakaoOpenChatUrl
                    // 신청 창이 열리거나 가격을 잃으면 닫는다. 지울 개수가 0이어도(충전돼 잔고로 다 지울 수 있다) 열어 두고 시트가 개수 칸을 보인다.
                    if (pricing == null || kakaoUrl == null || chargeRequest != null) {
                        LaunchedEffect(Unit) { fastChargeSheet = null }
                    } else {
                        LaunchedEffect(Unit) {
                            launch { proxyCleaner.loadReviewSummary() }
                            proxyCleaner.loadPurchaseActivity()
                        }
                        FastChargeSheet(
                            uiColors = state.uiColors,
                            pricing = pricing.forFastEstimate(state.newestFirstAny), // 걸리는 시간만 바뀐다(금액은 그대로)
                            // 계정 전체 글·댓글 수 − 잔고(삭제 중이면 이번 실행에서 지운 수를 뺀 계정 수, 사용자 2026-11-26).
                            defaultCounts = fastBudgetCounts(accountCounts.first, accountCounts.second, proxyCleaner.balance),
                            // 낼 수 있는 신청이 있으면 그 개수로 연다(같은 개수로 결제하면 그 신청을 이어 쓴다).
                            pendingCount = pendingCharge()?.requestedCount,
                            countsKnown = accountCountsKnown,
                            twoCaptcha = localTwoCaptcha,
                            reviews = proxyCleaner.reviewSummary,
                            activity = proxyCleaner.purchaseActivity,
                            balance = proxyCleaner.balance ?: 0L,
                            busy = proxyCleaner.isCreatingPurchase,
                            onCharge = { count, won -> requestCharge(kakaoUrl, count, openKakao = true, shownWon = won) },
                            onDismiss = { if (proxyCleaner.isCreatingPurchase) chargeSheetClosedBusy = true; fastChargeSheet = null },
                            asDialog = entry == FastChargeEntry.DIALOG,
                            dismissLabel = fastChargeDismissLabel(state.isDeleting, methodShown(true)),
                            // 잔고로 계정 전체를 지울 수 있으면 충전 뒤 "삭제 시작하기"와 같은 길로 보낸다(시트는 닫는다).
                            onStartDelete = if (canStartWholeAccount) { { fastChargeSheet = null; startDeleteAfterCharge() } } else null
                        )
                    }
                }
                chargeRequest?.let { (purchase, kakaoUrl) ->
                    DisposableEffect(Unit) {
                        actions.onChargeDialogShown(true)
                        onDispose { actions.onChargeDialogShown(false) }
                    }
                    // 주기 확인이 아니라 새로고침이 먼저 충전을 알아채면(신청 상태로) [chargedCount]가 비어 있다. 창을 연 뒤 충전 안내가 늘었고
                    // 이 신청이 끝났으면 충전된 것으로 본다(신청 단계로 되돌아가 또 송금하지 않게).
                    val chargedAtOpen = remember(purchase.id) { proxyCleaner?.justCharged ?: 0L }
                    val chargedElsewhere = (proxyCleaner?.justCharged ?: 0L) > chargedAtOpen && proxyCleaner?.purchase?.id != purchase.id
                    val chargeStage = when {
                        chargedCount != null || chargedElsewhere -> ChargeStage.CHARGED
                        proxyCleaner?.requestSeen == true && proxyCleaner.purchase?.id == purchase.id -> ChargeStage.TRANSFER
                        else -> ChargeStage.SEND_REQUEST
                    }
                    // 신청 시간이 지났거나 이어서 송금할 수 없게 되면(확인된 신청은 만료 10분 전) 창을 닫고 충전 탭의 "이어 쓸 수 없는 신청" 카드로 보낸다.
                    // 가격은 보지 않는다(버튼 금액과 서버 금액이 달라도 이 창에서 서버 금액을 보여 준다).
                    if (chargeStage != ChargeStage.CHARGED) LaunchedEffect(purchase.id) {
                        while (true) {
                            val seen = proxyCleaner?.requestSeen == true && proxyCleaner.purchase?.id == purchase.id
                            if (reusablePendingPurchase(purchase, null, currentTimeMillis(), seen) == null) {
                                chargeRequest = null
                                openCredits()
                                break
                            }
                            delay(15_000)
                        }
                    }
                    ChargeRequestDialog(
                        uiColors = state.uiColors,
                        amountWon = purchase.amountWon,
                        expiresAtMillis = purchase.expiresAtMillis,
                        creditedCount = chargedCount ?: purchase.creditedCount,
                        code = purchase.code,
                        stage = chargeStage,
                        // 창은 충전될 때까지 열어 두고 단계가 바뀌는 걸 보여 준다. PC에서는 여기서 QR을 찍고 신청 코드를 휴대폰에 친다.
                        // 송금 단계에서는 "금액 복사"로 넣어 둔 금액을 신청 메시지로 덮지 않게 송금 금액을 복사한다(메시지 단계는 신청 메시지).
                        onOpenKakao = {
                            proxyCleaner?.countStep(FunnelStep.KAKAO_OPEN)
                            clipboard.setText(AnnotatedString(chargeKakaoClip(chargeStage, purchase.amountWon) { chargeApplicationClip(purchase) }))
                            openUrl(kakaoUrl)
                        },
                        onDismiss = {
                            if (chargeStage == ChargeStage.SEND_REQUEST) {
                                proxyCleaner?.countStep(FunnelStep.CHARGE_CLOSED_UNSENT)
                                actions.onChargeClosedUnsent(purchase)
                            }
                            chargeRequest = null; chargedCount = null
                        },
                        onStartDelete = if (canStartAfterCharge) ::startDeleteAfterCharge else null,
                        kakaoUrl = kakaoUrl,
                        onCopyRequest = { copyChargeApplication(purchase) }
                    )
                }
                // 서버 작업이 이미 있으면 묻지 않고 일반 삭제를 이어 간다. 바꾸기를 누르면 일반 삭제를 끝내고 삭제 시작 창을 연다.
                handOffOffer?.takeIf { canOfferHandOff }?.let {
                    ProxyHandOffDialog(
                        uiColors = state.uiColors,
                        // 시작 창과 같은 수: 지금 고른 종류의 계정 글·댓글 수에서 이번 실행에서 지운 수를 뺀다.
                        remainingCount = if (state.remainingLocalItems() == null) 0L else state.targetCount(accountCounts).toLong(),
                        // 경고·"N개만" 버튼은 이번 작업의 실제 남은 대상(갤러리 일부·조건이면 그 대상)으로 정한다.
                        taskRemaining = state.remainingLocalItems()?.total ?: 0L,
                        balance = proxyCleaner.balance ?: 0L,
                        twoCaptcha = localTwoCaptcha,
                        onConfirm = {
                            handOffOffer = null
                            switchToProxyStart()
                        },
                        onDismiss = { handOffOffer = null }
                    )
                }
                proxyMessage?.let { (title, message) ->
                    ErrorDialog(state.uiColors, title, message, onDismiss = { proxyMessage = null })
                }
                LaunchedEffect(state.selectedTab) {
                    if (state.selectedTab == 3) proxyCleaner.logEvent("proxy_tab_view")
                }
            }
        }
    }
    }
    // 답하지 않은 갤러리가 여러 개면 하나씩 묻는다. 일반 삭제를 먼저, 그다음 초고속 삭제.
    // 앱을 다시 켜 되살린 질문은 로그인한 뒤에만 묻는다(로그인 전에 답하면 지울 계정이 없다).
    val localRestricted = state.restrictedPending.firstOrNull()?.takeIf { state.loginInfo != null }
    // 계정을 바꾼 직후 남은 예전 계정 작업의 질문은 묻지 않는다(답하면 지금 계정으로 그 글 번호를 지우는 작업이 시작된다).
    val proxyRestricted = proxyCleaner?.takeIf { it.canAskRestricted }?.restrictedPending?.firstOrNull()
    // 서버가 답을 받을 때까지 몇 초 걸려, 그사이 다시 누르면 바뀐 창(다음 갤러리)에 들어간다.
    var answeringRestricted by remember { mutableStateOf(false) }
    if (localRestricted != null) {
        RestrictedPostDialog(state.uiColors, localRestricted, running = state.deleteUiActive, waitingCount = state.restrictedPending.size - 1) { delete, allGalleries ->
            actions.onAnswerRestricted(if (allGalleries) RESTRICTED_ALL_GALLERIES else localRestricted.key, delete)
        }
    } else if (proxyCleaner != null && proxyRestricted != null) key(proxyCleaner.showProgress && proxyCleaner.job != null) {
        // 앱을 다시 열면 질문이 먼저 뜨고 진행 창이 그 위를 덮는다. 진행 창이 뜨면 질문을 새로 띄워 늘 위에 둔다.
        RestrictedPostDialog(
            state.uiColors, proxyRestricted, running = proxyCleaner.hasActiveJob,
            waitingCount = proxyCleaner.restrictedPending.size - 1, capped = proxyCleaner.restrictedCapped,
            answering = answeringRestricted
        ) { delete, allGalleries ->
            answeringRestricted = true
            coroutineScope.launch {
                val (numbers, error) = try {
                    proxyCleaner.answerRestricted(if (allGalleries) RESTRICTED_ALL_GALLERIES else proxyRestricted.key, delete)
                } finally {
                    answeringRestricted = false
                }
                when {
                    error != null -> proxyMessage = "답을 보내지 못했어요" to error
                    numbers.isNotEmpty() -> {
                        restrictedProxyNumbers = numbers
                        continueProxyStart()
                    }
                }
            }
        }
    }
    if (showAppInfo) {
        AlertDialog(
            onDismissRequest = { showAppInfo = false },
            title = { Text("디시클리너") },
            text = {
                VersionInfoCard(
                    uiColors = state.uiColors,
                    currentVersion = state.currentVersion,
                    latestVersion = state.latestVersion,
                    isCheckingVersion = state.isCheckingVersion,
                    onUpdateClick = openUpdate,
                    onDeveloperModeToggle = {
                        actions.onDeveloperModeToggle()
                        coroutineScope.launch {
                            snackbarHostState.showSnackbar(if (state.developerMode) "개발자 모드 해제" else "개발자 모드 활성화")
                        }
                    }
                )
            },
            // 업데이트가 있으면 파란 버튼은 그것 하나다.
            confirmButton = { SoftButton("닫기", { showAppInfo = false }, Modifier.fillMaxWidth()) }
        )
    }
    if (showUpdateGuide) {
        UpdateGuideDialog(
            uiColors = state.uiColors,
            onOpenInstall = {
                actions.onOpenUpdate()
                showUpdateGuide = false
                showAppInfo = false
                if (screenFeatures.reloadPage != null) updateOpened = true
            },
            onOpenPictures = { openUrl("$IPHONE_HELP_URL#update") },
            onDismiss = { showUpdateGuide = false }
        )
    }
    AppUpdateDialog(state.appUpdate, actions.onCancelAppUpdate, actions.onOpenUpdate, actions.onDismissAppUpdate, actions.onOpenReleasePage, actions.onQuitApp)
}

/** 계정을 쓰는 탭은 모두 같은 자리(제목 줄 오른쪽)에 계정을 보인다(사용자 2026-12-22). 갤창랭킹·반고닉 글 찾기는 로그인한 계정을 쓰지 않는다. 다른 계정의 삭제가 화면을 막으면(탭 없음) 그 계정과 헷갈려 두지 않는다. */
private val DccleanerScreenState.accountInHeader: Boolean
    get() = loginInfo != null && shownTab != null && shownTab != RANKING_TAB && shownTab != USER_POSTS_TAB

@Composable
private fun HeaderCard(
    state: DccleanerScreenState,
    actions: DccleanerScreenActions,
    onAccount: () -> Unit
) {
    // 더보기 안의 화면은 뒤로 가면 더보기로, 로그인 전에 연 갤창랭킹·반고닉 글 찾기는 로그인 화면으로 돌아간다.
    val back = state.backTab
    val shown = state.shownTab
    val showAccount = state.accountInHeader
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = if (back != null) 4.dp else 20.dp,
            end = 20.dp + LocalScreenFeatures.current.headerEndInset, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (back != null) IconButton(onClick = { actions.onTabChange(back) }) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = if (back == MORE_TAB) "더보기로 돌아가기" else "로그인 화면으로 돌아가기")
        }
        Text(
            when {
                state.deleteBlocksScreen -> "삭제 작업"
                shown == null -> "디시클리너"
                else -> listOf("클리너", "방명록", "댓글 자동 정리", "충전", "더보기", "갤창랭킹", "반고닉 글 찾기", "디엠")[shown]
            },
            // 제목을 먼저 다 보이고 긴 닉네임을 줄인다.
            modifier = if (showAccount) Modifier else Modifier.weight(1f),
            maxLines = if (showAccount) 1 else Int.MAX_VALUE, softWrap = !showAccount,
            // 로그인 화면과 로그인 전 갤창랭킹·반고닉을 오갈 때 제목 크기가 튀지 않게 모두 같은 크기로 둔다.
            style = MaterialTheme.typography.headlineMedium
        )
        if (showAccount) state.loginInfo?.let { AccountChip(state.uiColors, it.nickname, state.profileImage, onAccount, Modifier.weight(1f).padding(start = 12.dp)) }
        // 갤창랭킹·반고닉 글 찾기는 설명 줄 대신 제목 줄 오른쪽에 사용법(설명은 들어오기 전 줄에 이미 있다, 사용자 2026-12-03).
        val helpPageName = when (shown) {
            RANKING_TAB -> "gallery-ranking"
            USER_POSTS_TAB -> "user-posts"
            else -> null
        }
        if (helpPageName != null && !state.deleteBlocksScreen) {
            val uriHandler = LocalUriHandler.current
            TextButton(onClick = { uriHandler.openUri(helpPage(helpPageName)) }) {
                Text("사용법", color = state.uiColors.primary)
            }
        }
    }
}

/** 사용 방법 모음. 기능별 안내 링크를 이 페이지에서 고른다. */
const val HELP_URL = "https://dccleaner3.github.io/dccleaner/help"
/** 아이폰 사파리판 설치·사용 안내. */
const val IPHONE_HELP_URL = "https://dccleaner3.github.io/dccleaner/iphone.html"

const val GUESTBOOK_TAB = 1
const val COMMENT_CLEANER_TAB = 2
const val MORE_TAB = 4
const val RANKING_TAB = 5
const val USER_POSTS_TAB = 6
const val DM_TAB = 7
/** 로그인 화면의 화면 상태(펼친 입력 칸) 저장 키. 탭 번호와 겹치지 않게 글자로 둔다. */
private const val LOGIN_SCREEN_KEY = "login"
/** 더보기 안의 화면. 뒤로 가면 더보기로 돌아간다. */
val MORE_SUBPAGES = setOf(GUESTBOOK_TAB, COMMENT_CLEANER_TAB, RANKING_TAB, USER_POSTS_TAB, DM_TAB)
/** 로그인·쿠키를 쓰지 않아 로그인 전에도 여는 화면. 로그인 화면의 "로그인 없이 쓰기"에서 연다. */
val NO_LOGIN_SUBPAGES = setOf(RANKING_TAB, USER_POSTS_TAB)

/**
 * 지금 보이는 탭 화면. null이면 탭 대신 로그인 화면이나 "삭제 작업" 화면([deleteBlocksScreen])이 보인다.
 * 로그인 전에는 [NO_LOGIN_SUBPAGES]만 연다(그 밖의 탭 값이면 로그인 화면).
 */
fun visibleTab(loggedIn: Boolean, deleteBlocksScreen: Boolean, tab: Int): Int? = when {
    deleteBlocksScreen -> null
    loggedIn || tab in NO_LOGIN_SUBPAGES -> tab
    else -> null
}

/**
 * 뒤로 가기(화살표·안드로이드 뒤로·Esc)가 갈 탭. 더보기 안 화면은 더보기로, 로그인 전 화면은 로그인 화면(클리너 탭 값)으로. null이면 뒤로 갈 곳이 없다.
 */
fun backTab(loggedIn: Boolean, deleteBlocksScreen: Boolean, tab: Int): Int? = when {
    visibleTab(loggedIn, deleteBlocksScreen, tab) !in MORE_SUBPAGES -> null
    loggedIn -> MORE_TAB
    else -> 0
}

val DccleanerScreenState.shownTab: Int? get() = visibleTab(loginInfo != null, deleteBlocksScreen, selectedTab)
val DccleanerScreenState.backTab: Int? get() = backTab(loginInfo != null, deleteBlocksScreen, selectedTab)

private val MORE_TABS = MORE_SUBPAGES + MORE_TAB

@Composable
private fun TabsCard(
    state: DccleanerScreenState, actions: DccleanerScreenActions, showCredits: Boolean,
    /** 일반 삭제 또는 이 계정 초고속 삭제가 도는 중(정산 대기 포함). 클리너 탭에 "삭제 중"을 보인다. */
    cleanerBusy: Boolean,
    onReselectCleaner: () -> Unit
) {
    // 기본 80dp는 아이콘 둘레가 넓어 본문을 가린다. 글씨를 키우면 이름이 잘리지 않게 원래 높이까지 늘린다.
    val barHeight = (64 * LocalDensity.current.fontScale).coerceIn(64f, 80f).dp
    NavigationBar(Modifier.height(barHeight).clip(androidx.compose.foundation.shape.RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)), containerColor = state.uiColors.card, tonalElevation = 0.dp, windowInsets = WindowInsets(0, 0, 0, 0)) {
        // 자주 쓰는 클리너·충전만 아래에 두고 나머지는 더보기에 모은다.
        val items = listOfNotNull(
            Triple(if (cleanerBusy) "삭제 중" else "클리너", Icons.Filled.DeleteSweep, 0),
            if (showCredits) Triple("충전", Icons.Filled.AccountBalanceWallet, 3) else null,
            Triple("더보기", Icons.Filled.Menu, MORE_TAB)
        )
        items.forEach { (label, icon, tab) ->
            val selected = if (tab == MORE_TAB) state.selectedTab in MORE_TABS else state.selectedTab == tab
            NavigationBarItem(
                selected = selected,
                // 삭제 중에도 클리너 탭으로 옮겨 간다. 진행 창은 탭 맨 위 진행 바로 연다.
                // 이미 클리너 탭이면 맨 위로 올려 진행 바가 보이게 한다.
                onClick = { if (tab == 0 && state.selectedTab == 0) onReselectCleaner() else actions.onTabChange(tab) },
                // 진행 중인 작업은 더보기 안 각 줄의 상태와 완료 알림이 알려 준다. 탭 점은 '새 소식'으로 읽혀 두지 않는다.
                icon = { if (tab == 0 && cleanerBusy) DeletingTabIcon(icon, state.uiColors.primary) else Icon(icon, contentDescription = null) },
                label = { Text(label) },
                colors = NavigationBarItemDefaults.colors(
                    // 화면에서 파란색은 고른 것과 주 버튼에만 쓴다.
                    selectedIconColor = MaterialTheme.colorScheme.onSurface,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    unselectedIconColor = state.uiColors.textSecondary.copy(alpha = 0.6f),
                    unselectedTextColor = state.uiColors.textSecondary,
                    indicatorColor = state.uiColors.card
                )
            )
        }
    }
}

/** 삭제 중 클리너 탭 아이콘. 점·배지는 '새 소식'으로 읽혀, 아이콘을 도는 원으로 '일하는 중'만 알린다. */
@Composable
internal fun DeletingTabIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, color: androidx.compose.ui.graphics.Color) {
    // 아이콘 칸은 다른 탭과 같은 24dp로 두고 원만 밖으로 넘치게 그려 글자 줄이 어긋나지 않게 한다.
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
        val ring = Modifier.requiredSize(32.dp)
        androidx.compose.foundation.Canvas(ring) {
            drawCircle(color.copy(alpha = 0.16f), radius = (size.minDimension - 2.dp.toPx()) / 2,
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
        BusyIndicator(ring, color = color, strokeWidth = 2.dp)
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun ScreenDialogs(
    state: DccleanerScreenState,
    actions: DccleanerScreenActions,
    captchaHidden: Boolean,
    onCaptchaHiddenChange: (Boolean) -> Unit,
    showTwoCaptchaSetup: Boolean,
    onShowTwoCaptchaSetupChange: (Boolean) -> Unit,
    coroutineScope: CoroutineScope,
    snackbarHostState: SnackbarHostState,
    proxySummary: ProxyStartSummary?,
    useProxy: Boolean,
    onConfirmProxyStart: () -> Unit,
    /** 충전 시트를 연다(개수는 시트가 계정 전체 − 잔고로 채운다). */
    onOpenCredits: (() -> Unit)?,
    onAddComments: () -> Unit,
    /** 일반 삭제 진행·캡챠 화면의 "어떻게 지울까요" 3줄. */
    progressMethodPicker: @Composable () -> Unit = {},
    captchaMethodPicker: @Composable () -> Unit = {},
    guestbookKeepList: List<String>? = null,
    onKeepUnsentGuestbook: (() -> Unit)? = null,
    onRetryFailedGuestbook: (() -> Unit)? = null,
    /** 시작 창에서 남은 삭제 개수를 못 읽었을 때 다시 읽는다. */
    onRetryBalance: (() -> Unit)? = null
) {
    if (state.showErrorDialog) {
        ErrorDialog(
            uiColors = state.uiColors,
            title = errorDialogTitle(state.errorMessage),
            errorMessage = state.errorMessage,
            onDismiss = actions.onDismissError
        )
    }
    if (state.showDeleteConfirmDialog) {
        val galleryMap = if (state.deleteType == "posting") state.postingGallList else state.commentGallList
        StartDeletionDialog(
            uiColors = state.uiColors,
            deleteType = state.deleteType,
            selectedGalleryCount = state.selectedGallList.size,
            selectedGalleryNames = state.selectedGallList.mapNotNull(galleryMap::get),
            checkingSession = state.isCheckingDeletionSession,
            // 함께 지우면 설정 중인 종류가 댓글이어도 게시글 단계가 있다.
            questionPostsMayBeExcluded = (state.deleteType == "posting" || state.deleteBoth) && !state.deleteQuestionPosts,
            activeFilters = state.activeFilters,
            onConfirm = if (proxySummary != null && useProxy) onConfirmProxyStart else actions.onConfirmStartDeletion,
            onDismiss = actions.onDismissStartDeletion,
            proxy = proxySummary,
            // 초고속 줄과 같은 충전 시트(이 창 위에 뜬다). 개수는 시트 안에서 고친다.
            onCharge = { onOpenCredits?.invoke() },
            useProxy = useProxy,
            remainingCommentCount = state.loginInfo?.comment_num?.toCount() ?: 0,
            onAddComments = onAddComments,
            adviseAddComments = !state.deleteBoth && state.deleteType == "posting" && state.commentGallList.isNotEmpty(),
            phases = state.deletePhasesForDialog(together = useProxy),
            // 초고속 요약과 같은 개수(넘기기 뒤면 멈추기 전 이번 실행에서 지운 수를 뺀 수).
            directEstimate = proxySummary?.let { it.estimatedCount to it.estimateIsUpperBound } ?: state.deleteTargetEstimate(),
            // 3줄과 같은 키 기준(엔진 값은 안드로이드에서 첫 삭제 전엔 키를 몰라 false로 남는다).
            twoCaptchaConfigured = currentDeleteMethod(useProxy = false, state.twocaptchaKey.isNotBlank() && state.isTwocaptchaValid == true,
                state.twoCaptchaOff) == DeleteMethod.TWO_CAPTCHA,
            directHalvedCount = state.directHalvedCount(),
            directSubset = { type: String ->
                if (type !in state.typesToDelete) null else DeleteScope(
                    someGalleries = proxyGalleryScope(state.valuesOf(type).selection, state.gallListOf(type).keys).isNotEmpty(),
                    filtered = (if (type == state.deleteType) state.activeFilters else state.otherActiveFilters).any(::isFilter))
            }.let { scope -> deleteScopeTitle(scope("posting"), scope("comment")) },
            recordGuestbookLog = state.recordGuestbookLog,
            onRetryBalance = onRetryBalance
        )
    }
    if (state.showDeleteProgressDialog) {
        TaskProgressDialog(
            // X와 같게: 끝난 결과 창이면 결과 확인(정리)까지, 진행 중이면 창만 닫는다.
            onBack = if (state.isCompleted) actions.onCompleteDeleteProgress else actions.onCloseDeleteProgress
        ) {
            DeleteProgressCard(
                uiColors = state.uiColors,
                deleteType = state.progressDeleteType,
                currentGallery = state.displayedGallery,
                isCompleted = state.isCompleted,
                isDeleting = state.isDeleting,
                totalPosts = state.displayedTotalCount,
                deletedPosts = state.displayedDeletedCount,
                currentProgress = state.itemProgress() ?: state.displayedProgress,
                estimatedTimeLeft = state.estimatedTimeLeft,
                currentDeletionSpeedPerHour = state.currentDeletionSpeedPerHour,
                nextCaptchaEstimatedTimeLeft = state.nextCaptchaEstimatedTimeLeft,
                isTwoCaptchaConfigured = state.isTwoCaptchaConfigured,
                deleteLog = state.displayedDeleteLog,
                // 닫으면 보던 탭으로 돌아간다. 클리너 탭이면 맨 위 진행 바로 다시 열 수 있다.
                onClose = actions.onCloseDeleteProgress,
                onComplete = actions.onCompleteDeleteProgress,
                onStop = actions.onStopDeleteRequest,
                methodPicker = progressMethodPicker,
                overallTimeLeft = state.overallTimeLeft(),
                subtitle = state.runningPhaseSubtitle(),
                itemCounts = state.itemCounts,
                runResult = state.runResult,
                stopReason = state.stopReason,
                onRetryFailed = actions.onRetryFailed,
                itemProgressCounts = state.itemProgressCounts(),
                onOpenCaptcha = if (state.showCaptchaDialog) ({ onCaptchaHiddenChange(false) }) else null,
                // 멈춘 화면에서 바로 다시 시작: 창을 닫고 클리너의 "삭제 시작"을 누른 것과 같다(지운 것은 목록에서 빠져 남은 것부터 지운다).
                // 같은 계정으로 로그인해 있을 때만(로그인이 풀렸거나 다른 계정이면 둘 데가 없다). 못 지운 것 다시 시도는 조건 삭제가 아니라 뺀다.
                // 직접 중단했으면 보이지 않는다(방금 멈춘 결정을 되돌리라는 말처럼 보여서, 사용자 2026-12-10). 오류·캡챠로 멈췄을 때만.
                secondaryActions = if (!state.isDeleting && !state.isCompleted && !state.deleteUiActive && state.loginInfo != null &&
                    state.stopReason != USER_STOPPED_REASON &&
                    (state.runningLoginId.isBlank() || state.runningLoginId.equals(state.loginInfo.userId, ignoreCase = true)) &&
                    !isNumbersOnlyJob(state.displayedGallery)) { {
                    OutlinedButton(onClick = {
                        actions.onCloseDeleteProgress()
                        actions.onTabChange(0)
                        actions.onShowDeleteDialog()
                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = MaterialTheme.shapes.medium) {
                        Text("다시 시작", color = MaterialTheme.colorScheme.onSurface)
                    }
                } } else null
            )
        }
    }
    if (state.showStopDeleteDialog) {
        StopDeleteDialog(
            uiColors = state.uiColors,
            onConfirm = actions.onConfirmStopDelete,
            onDismiss = actions.onDismissStopDelete
        )
    }
    if (state.showCaptchaDialog && !captchaHidden && !state.showStopDeleteDialog) {
        CaptchaDialog(
            uiColors = state.uiColors,
            onOpenGallog = actions.onOpenGallogForCaptcha,
            onClose = { onCaptchaHiddenChange(true) },
            onStop = actions.onStopDeleteRequest,
            methodPicker = captchaMethodPicker,
            // 이번 작업에서 2Captcha가 잔액·키 문제로 꺼졌으면 그 말을 먼저 보인다.
            // 로그에서는 상수 그대로 찾고, 화면에는 상황을 말하는 글로 보인다.
            note = "2Captcha 잔액·키 확인이 필요해요"
                .takeIf { !state.isTwoCaptchaConfigured && state.displayedDeleteLog.any { com.dccleaner.app.runtime.TWO_CAPTCHA_ACCOUNT_NOTICE in it } }
        )
    }
    if (showTwoCaptchaSetup) {
        TwoCaptchaSetupDialog(
            uiColors = state.uiColors,
            twocaptchaKey = state.twocaptchaKey,
            onTwocaptchaKeyChange = actions.onTwocaptchaKeyChange,
            isTwocaptchaValid = state.isTwocaptchaValid,
            onTwocaptchaValidChange = actions.onTwocaptchaValidChange,
            isCheckingTwocaptcha = state.isCheckingTwocaptcha,
            onIsCheckingTwocaptchaChange = actions.onIsCheckingTwocaptchaChange,
            coroutine = coroutineScope,
            snackbarHostState = snackbarHostState,
            onValidateTwocaptchaKey = actions.onValidateTwocaptchaKey,
            onOpenAutoCaptchaGuide = actions.onOpenAutoCaptchaGuide,
            onDismiss = { onShowTwoCaptchaSetupChange(false) }
        )
    }
    if (state.showDeleteAccountDialog && state.accountToDelete != null) {
        DeleteAccountDialog(
            uiColors = state.uiColors,
            accountToDelete = state.accountToDelete,
            onConfirm = actions.onConfirmDeleteAccount,
            onDismiss = actions.onDismissDeleteAccount
        )
    }
    if (state.showGuestbookProgressDialog) {
        TaskProgressDialog(onBack = actions.onCloseGuestbookProgress) {
            GuestbookProgressCard(
                uiColors = state.uiColors,
                isSending = state.guestbookIsSending,
                progressDone = state.guestbookProgressDone,
                progressTotal = state.guestbookProgressTotal,
                successCount = state.guestbookSuccessCount,
                failCount = state.guestbookFailCount,
                onClose = actions.onCloseGuestbookProgress,
                onStop = actions.onStopGuestbookSend,
                onKeepUnsent = onKeepUnsentGuestbook,
                failedIds = state.guestbookFailedIds,
                onRetryFailed = onRetryFailedGuestbook,
                failReasons = state.guestbookFailReasons,
                autoStopReason = state.guestbookAutoStopReason,
                keepIds = guestbookKeepList
            )
        }
    }
}

private fun String.toCount(): Int = filter(Char::isDigit).toIntOrNull() ?: 0

private fun errorDialogTitle(errorMessage: String): String =
    when {
        errorMessage.startsWith("로그인에 실패") -> "로그인 실패"
        errorMessage.startsWith("디시인사이드에 연결하지") -> "연결 실패"
        else -> "오류"
    }

/** 서버 작업의 첫 종류. */
internal fun DccleanerScreenState.proxyFirstDeleteType(): String = typesToDelete.first()

/**
 * 실제로 지울 종류. 함께 지우기에서 쓴 게 없는 종류는 뺀다. 초고속의 첫 종류가 앞이다(갤러리가 안 맞아 차례로 돌 때는 댓글 먼저가 낫다).
 * 빈 선택 검사([unselectedType])와 서버 설정([toProxyJobConfig])이 꼭 같은 목록을 써야 한다. 다르면 빈 갤러리 목록(서버에서는 전체)이 나간다.
 */
private val DccleanerScreenState.typesToDelete: List<String>
    get() = DeleteTaskStartValidator.typesToDelete(if (deleteBoth) listOf("comment", "posting") else listOf(deleteType), ::gallListOf, loginInfo)

/** 지울 종류 중 갤러리를 하나도 안 고른 종류. 있으면 시작하지 않는다. */
internal fun DccleanerScreenState.unselectedType(): String? =
    typesToDelete.firstOrNull { valuesOf(it).selection.isEmpty() }

/** 지울 범위: 종류 → (고른 갤러리, 서버에 '전체'로 나가는지). 고른 것이 같아도 목록이 줄어 '전체'가 되면 새로 쓴 갤러리까지 지우므로 같이 본다. */
private fun DccleanerScreenState.startScope(): Map<String, Pair<Set<String>, Boolean>> = typesToDelete.associateWith { type ->
    val selection = valuesOf(type).selection
    selection.toSet() to proxyGalleryScope(selection, gallListOf(type).keys).isEmpty()
}

private fun DccleanerScreenState.gallListOf(type: String) = if (type == "posting") postingGallList else commentGallList

/** 종류별로 따로인 값: 고른 갤러리·날짜 조건·작성 후 일수·최근에 쓴 것만·최근부터. 설정 중인 종류는 화면 값, 다른 종류는 [otherPhase]. */
private class TypeValues(
    val selection: List<String>, val dateFilterEnabled: Boolean, val minPostAgeDays: Int, val dateRecentOnly: Boolean, val newestFirst: Boolean
)

private fun DccleanerScreenState.valuesOf(type: String): TypeValues =
    if (type == deleteType || otherPhase == null) {
        TypeValues(selectedGallList, dateFilterEnabled, minPostAgeDaysToDelete.toIntOrNull() ?: 5, dateRecentOnly, deleteNewestFirst)
    } else otherPhase.let {
        TypeValues(it.selectedGalleries, it.dateFilterEnabled, it.minPostAgeDaysToDelete.takeIf { days -> days >= 0 } ?: 5,
            it.dateRecentOnly, it.deleteNewestFirst)
    }

/** 로그아웃했거나 다른 계정의 삭제가 돌면 그 계정 화면을 쓸 수 없어 진행 상황만 보여 준다. */
internal val DccleanerScreenState.deleteBlocksScreen: Boolean
    get() = deleteUiActive && (loginInfo == null ||
        (runningLoginId.isNotBlank() && !runningLoginId.equals(loginInfo.userId, ignoreCase = true)))

/** 이번 작업에 최근부터 삭제가 있는지. 함께 지우면 두 종류 중 하나라도 켜져 있으면 true(초고속 예상 속도를 낮춰 잡는다). */
internal val DccleanerScreenState.newestFirstAny: Boolean
    get() = typesToDelete.any { valuesOf(it).newestFirst }

internal fun DccleanerScreenState.toProxyJobConfig(): ProxyJobConfig {
    val first = proxyFirstDeleteType()
    val firstValues = valuesOf(first)
    // Only options visible for the current mode are sent, so the server applies exactly what the
    // confirmation dialog listed (hidden toggles from the other mode stay behind).
    // 함께 지우면 두 종류 조건을 모두 보낸다. 서버가 단계마다 그 종류 조건만 쓴다.
    val posting = "posting" in typesToDelete
    val comment = "comment" in typesToDelete
    val second = typesToDelete.getOrNull(1)
    return ProxyJobConfig(
        galleries = proxyGalleryScope(firstValues.selection, gallListOf(first).keys),
        deleteNewestFirst = firstValues.newestFirst,
        deleteQuestionPosts = posting && deleteQuestionPosts,
        recommendFilterEnabled = posting && recommendFilterEnabled,
        minRecommendToKeep = minRecommendToKeep.toIntOrNull() ?: 1,
        commentFilterEnabled = posting && commentFilterEnabled,
        minCommentToKeep = minCommentToKeep.toIntOrNull() ?: 1,
        viewFilterEnabled = posting && viewFilterEnabled,
        minViewToKeep = minViewToKeep.toIntOrNull() ?: 1,
        postContentFilterEnabled = posting && postContentFilterEnabled,
        postContentRegex = if (posting && postContentFilterEnabled) postContentRegex else "",
        postContentRegexNegate = posting && postContentFilterEnabled && postContentRegexNegate,
        commentContentFilterEnabled = comment && commentContentFilterEnabled,
        commentContentRegex = if (comment && commentContentFilterEnabled) commentContentRegex else "",
        commentContentRegexNegate = comment && commentContentFilterEnabled && commentContentRegexNegate,
        myPostFilterEnabled = comment && myPostFilterEnabled,
        dcconOnlyFilterEnabled = comment && dcconOnlyFilterEnabled,
        dateFilterEnabled = firstValues.dateFilterEnabled,
        minPostAgeDays = firstValues.minPostAgeDays,
        dateRecentOnly = firstValues.dateFilterEnabled && firstValues.dateRecentOnly,
        excludedPostNumbers = emptyList(),
        recordGuestbookLog = false, // 초고속은 방명록에 남기지 않는다
        followUp = second?.let { type ->
            val values = valuesOf(type)
            ProxyFollowUp(
                deleteType = type,
                galleries = proxyGalleryScope(values.selection, gallListOf(type).keys),
                dateFilterEnabled = values.dateFilterEnabled,
                minPostAgeDays = values.minPostAgeDays,
                dateRecentOnly = values.dateFilterEnabled && values.dateRecentOnly,
                deleteNewestFirst = values.newestFirst
            )
        }
    )
}

/** 끝난 초고속 작업에서 지우기로 한 삭제 제한 말머리 글만 지우는 설정. 나머지 조건은 쓰지 않는다. */
private fun restrictedProxyJobConfig(postNumbers: List<String>) = ProxyJobConfig(
    galleries = emptyList(),
    deleteNewestFirst = false,
    deleteQuestionPosts = true,
    recommendFilterEnabled = false,
    minRecommendToKeep = 1,
    commentFilterEnabled = false,
    minCommentToKeep = 1,
    viewFilterEnabled = false,
    minViewToKeep = 1,
    postContentFilterEnabled = false,
    postContentRegex = "",
    commentContentFilterEnabled = false,
    commentContentRegex = "",
    myPostFilterEnabled = false,
    dcconOnlyFilterEnabled = false,
    dateFilterEnabled = false,
    minPostAgeDays = 5,
    excludedPostNumbers = emptyList(),
    recordGuestbookLog = false,
    restrictedPostNumbers = postNumbers
)

/**
 * 갤러리를 모두 골랐을 때만 메인 화면의 글·댓글 수로 전체 남은 시간을 낸다(다시 불러오지 않는다).
 * 로그인 시점 개수라 오차가 있어, 현재 갤러리 남은 시간보다 길 때만 보여 준다.
 */
private fun DccleanerScreenState.overallTimeLeft(): Long? {
    val total = allSelectedItemTotal() ?: return null
    return DeleteTimeEstimator.estimateRemainingSeconds(currentDeletionSpeedPerHour, itemCounts.deleted, itemCounts.skipped, total)
        .takeIf { it > estimatedTimeLeft }
}

/** 일반 삭제에서 남은 글·댓글 수. [upperBound]면 갤러리 일부만 골랐거나 조건이 있어 실제로는 더 적을 수 있다. */
internal data class LocalRemaining(val posts: Int, val comments: Int, val upperBound: Boolean) {
    val total: Long get() = posts.toLong() + comments
}

/**
 * 지금 단계부터 남은 개수: 로그인 때 받은 글·댓글 수에서 이번 실행에서 지운 개수만 뺀다.
 * 이어 삭제 중이면 지금 단계부터만 센다(지운 개수는 단계마다 0부터 다시 센다).
 */
internal fun localRemaining(
    phases: List<String>,
    currentType: String,
    postCount: Int,
    commentCount: Int,
    deleted: Int,
    upperBound: Boolean
): LocalRemaining {
    val types = phases.dropWhile { it != currentType }.ifEmpty { listOf(currentType) }
    fun left(type: String, count: Int) = when (type) {
        !in types -> 0
        currentType -> (count - deleted).coerceAtLeast(0)
        else -> count
    }
    return LocalRemaining(left("posting", postCount), left("comment", commentCount), upperBound)
}

/** 일반 삭제에서 지금 단계부터 남은 개수([localRemaining]). 번호만 지우는 작업은 개수를 모르므로 null. */
private fun DccleanerScreenState.remainingLocalItems(): LocalRemaining? {
    if (isNumbersOnlyJob(displayedGallery)) return null
    val types = runningPhases.dropWhile { it != progressDeleteType }.ifEmpty { listOf(progressDeleteType) }
    val upperBound = types.any { type ->
        proxyGalleryScope(valuesOf(type).selection, gallListOf(type).keys).isNotEmpty() ||
            (if (type == deleteType) activeFilters else otherActiveFilters).isNotEmpty()
    }
    return localRemaining(runningPhases, progressDeleteType, loginInfo?.article_num?.toCount() ?: 0,
        loginInfo?.comment_num?.toCount() ?: 0, itemCounts.deleted, upperBound)
}

/** 그 종류([type])의 갤러리를 모두 골랐으면 로그인 때 받은 개수, 아니면 null. 번호만 지우는 작업도 null(엔진 진행률). */
private fun DccleanerScreenState.accountTotalIfAllSelected(type: String): Int? {
    if (isNumbersOnlyJob(displayedGallery)) return null
    val gallList = gallListOf(type)
    // 함께 지우면 도는 단계가 설정 중인 종류와 다를 수 있어 그 종류의 선택으로 본다.
    if (gallList.isEmpty() || valuesOf(type).selection.toSet() != gallList.keys) return null
    return (if (type == "posting") loginInfo?.article_num else loginInfo?.comment_num)?.toCount()?.takeIf { it > 0 }
}

/** 갤러리를 모두 골랐을 때 이번 단계에서 지울 전체 개수. 아니면 null. */
private fun DccleanerScreenState.allSelectedItemTotal(): Int? =
    accountTotalIfAllSelected(progressDeleteType)

/**
 * 화면의 개수 기준 진행률의 바탕: 종류("posting"·"comment")별로 갤러리를 모두 골랐을 때의 로그인 개수.
 * 작업 표시줄·Dock·안드로이드 진행 알림이 엔진의 지운 수·지금 단계로 화면과 같은 %를 내게 화면이 넣어 둔다.
 * %를 나누지 않는 까닭: 앱이 뒤로 가면 화면이 다시 그려지지 않아 그 순간 값에 멈추고, 함께 지우기의 단계도 화면 없이 바뀐다.
 * 없는 종류(갤러리 일부만 고름·다른 계정 작업·화면이 아직 없음)는 엔진의 갤러리 기준 진행률을 쓴다.
 */
object ShownDeleteProgress {
    val accountTotals = MutableStateFlow<Map<String, Int>>(emptyMap())
}

/** 처리한 개수 ÷ 전체. 전체가 로그인 때 개수라 넘칠 수 있어 끝나기 전엔 99%에서 멈춘다. */
fun itemProgressOf(counts: DeleteItemCounts, total: Int): Float =
    ((counts.deleted + counts.skipped).toFloat() / total).coerceIn(0f, 0.99f)

/** 화면과 같은 진행률: 지금 단계([type]) 종류의 개수를 화면이 알려 줬으면 개수 기준, 없으면 엔진의 갤러리 기준([engine]). */
fun sharedDeleteProgress(counts: DeleteItemCounts, accountTotals: Map<String, Int>, type: String, engine: Float): Float =
    accountTotals[type]?.takeIf { it > 0 }?.let { itemProgressOf(counts, it) } ?: engine

/**
 * 앱 밖(안드로이드 알림·PC 트레이)에 보일 일반 삭제 진행 한 줄. 화면 진행 카드와 같은 문구([progressCountText]):
 * 개수를 알면 "약 X / Y개", 아니면 "N / M 갤러리 완료", 갤러리 수도 모르면 목록을 모으는 중.
 */
fun sharedDeleteProgressLine(
    counts: DeleteItemCounts, accountTotals: Map<String, Int>, type: String, galleriesDone: Int, galleriesTotal: Int
): String {
    val itemCounts = accountTotals[type]?.takeIf { it > 0 }?.let { (counts.deleted + counts.skipped) to it }
    return if (itemCounts == null && galleriesTotal <= 0) "갤러리 목록을 모으는 중" else progressCountText(itemCounts, galleriesDone, galleriesTotal)
}

/** [ShownDeleteProgress]에 종류별 개수를 넣는다. 다른 계정의 작업이 화면을 덮으면 이 계정 수가 맞지 않아 비운다. */
@Composable
fun PublishShownDeleteProgress(state: DccleanerScreenState) {
    val totals = if (state.isDeleting && !state.isCompleted && !state.deleteBlocksScreen) {
        listOf("posting", "comment").mapNotNull { type -> state.accountTotalIfAllSelected(type)?.let { type to it } }.toMap()
    } else emptyMap()
    LaunchedEffect(totals) { ShownDeleteProgress.accountTotals.value = totals }
}

/**
 * 갤러리를 모두 골랐으면 진행률을 남은 시간처럼 개수 기준으로 낸다(갤러리마다 같은 몫이면 작은 갤러리 9곳이 끝나면 90%로 보인다).
 * 모르면 null(엔진의 갤러리 기준 진행률).
 */
private fun DccleanerScreenState.itemProgress(): Float? {
    if (isCompleted || !isDeleting) return null
    val total = allSelectedItemTotal() ?: return null
    return itemProgressOf(itemCounts, total)
}

/** [itemProgress]의 바탕 (처리한 개수, 전체 개수). 진행률이 개수 기준이 아니면 null(갤러리 수를 보인다). */
private fun DccleanerScreenState.itemProgressCounts(): Pair<Int, Int>? {
    if (itemProgress() == null) return null
    val total = allSelectedItemTotal() ?: return null
    return (itemCounts.deleted + itemCounts.skipped) to total
}

/** 초고속이 지운 것 중 [login](로그인 정보, 같은 객체인 동안)의 글·댓글 수에 아직 안 빠진 개수. [seen]은 [jobId] 작업의 마지막으로 본 지운 수. */
internal data class FastDeletedTally(val login: Any?, val jobId: String?, val seen: Int, val unreflected: Long)

/**
 * 이 계정 작업([jobId]·지운 수 [deleted], 없으면 null)을 볼 때마다 부른다. 처음 보거나 로그인 정보를 새로 받았으면 지금까지 지운 것은
 * 그 수에 이미 빠졌다고 보고 0부터, 그 뒤 늘어난 만큼과 그 뒤 새로 시작한 작업이 지운 것은 모두 더한다(새로고침을 못 해 두 작업이 이어져도 쌓인다).
 */
internal fun tallyFastDeleted(prev: FastDeletedTally?, login: Any?, jobId: String?, deleted: Int): FastDeletedTally = when {
    prev == null || prev.login !== login -> FastDeletedTally(login, jobId, deleted, 0)
    jobId == null -> prev
    jobId != prev.jobId -> FastDeletedTally(login, jobId, deleted, prev.unreflected + deleted)
    else -> prev.copy(seen = deleted, unreflected = prev.unreflected + (deleted - prev.seen).coerceAtLeast(0))
}

/**
 * 방명록을 그만둔 뒤 받는 사람 칸에 남길 명단(보낸 순서 그대로). 앞에서부터 보내므로 [done] 뒤가 안 보낸 사람이고,
 * 스스로 멈췄으면([autoStopped]) 실패한 사람([failedIds], 막아 둔 사람 뺌)도 남긴다(사용자 2026-12-15).
 * 화면이 다시 만들어져 명단을 잊었으면(개수가 다르면) null.
 */
internal fun guestbookKeepIds(sentIds: List<String>, done: Int, total: Int, failedIds: List<String>, autoStopped: Boolean): List<String>? {
    if (sentIds.size != total) return null
    val failed = if (autoStopped) failedIds.toSet() else emptySet()
    return sentIds.filterIndexed { i, id -> i >= done || id in failed }
}

private fun DccleanerScreenState.accountCount(type: String): Int =
    (if (type == "posting") loginInfo?.article_num else loginInfo?.comment_num)?.toCount() ?: 0

/**
 * 지금 계정에 남은 (게시글, 댓글) 수: 로그인 때 받은 수에서 이번 일반 삭제가 지운 수를 뺀다(삭제 중이 아니면 로그인 때 수).
 * 로그인 정보의 수는 삭제가 도는 동안 줄지 않아서, 빼지 않으면 이미 지운 것까지 초고속 금액·충전 개수에 들어간다.
 */
private fun DccleanerScreenState.accountCountsNow(): Pair<Int, Int> {
    val posts = accountCount("posting")
    val comments = accountCount("comment")
    if (!isDeleting) return posts to comments
    val earlier = runningPhases.takeWhile { it != progressDeleteType }
    fun left(type: String, count: Int) = when (type) {
        progressDeleteType -> count - itemCounts.deleted
        in earlier -> count - itemCounts.earlierPhasesDeleted
        else -> count
    }.coerceAtLeast(0)
    return left("posting", posts) to left("comment", comments)
}

/** 일반 삭제가 조건 때문에 절반 속도로 도는 대상 수(조건 카드의 "조건 때문에 절반"과 같은 규칙). */
private fun DccleanerScreenState.directHalvedCount(): Int = typesToDelete.filter(::halvedType).sumOf(::accountCount)

/** [type](글·댓글) 일반 삭제가 조건 때문에 절반 속도인지. */
private fun DccleanerScreenState.halvedType(type: String): Boolean =
    if (type == "posting") slowPostFilter(recommendFilterEnabled, commentFilterEnabled, viewFilterEnabled) else myPostFilterEnabled

/** 시작 창에서 지울 종류([typesToDelete])의 개수 합. [counts]는 (게시글, 댓글). */
private fun DccleanerScreenState.targetCount(counts: Pair<Int, Int>): Int =
    typesToDelete.sumOf { if (it == "posting") counts.first else counts.second }

/** 시작 창의 삭제 대상 수: 로그인 때 받은 글·댓글 수 합과, 갤러리 일부·조건 때문에 실제로는 더 적을 수 있는지. */
internal fun DccleanerScreenState.deleteTargetEstimate(
    counts: Pair<Int, Int> = accountCount("posting") to accountCount("comment")
): Pair<Int, Boolean> {
    val types = typesToDelete
    val total = targetCount(counts)
    // A gallery subset or any filter can only lower the account total.
    return total to types.any {
        proxyGalleryScope(valuesOf(it).selection, gallListOf(it).keys).isNotEmpty() ||
            (if (it == deleteType) activeFilters else otherActiveFilters).isNotEmpty()
    }
}

/** [chargeCounts]는 화면의 계정 글·댓글 수(3줄·충전 시트와 같다, 넘기기 뒤면 멈추기 전 이번 실행에서 지운 수를 뺀 수). */
private fun DccleanerScreenState.proxyStartSummary(controller: ProxyCleanerController, chargeCounts: Pair<Int, Int>): ProxyStartSummary {
    val fastPricing = controller.pricing?.forFastEstimate(newestFirstAny)
    val (total, upperBound) = deleteTargetEstimate(chargeCounts)
    return ProxyStartSummary(
        estimatedCount = total,
        estimateIsUpperBound = upperBound,
        refreshing = controller.isRefreshing,
        balance = controller.balance,
        // 정산을 기다리는 동안도 서버가 새 시작을 받지 않으니 같이 막는다(문구는 "마무리 중").
        activeJob = controller.jobBusy,
        settling = controller.jobSettling,
        starting = controller.isStarting,
        // 3줄(클리너 탭)과 같은 계산·내림: 일반 예상 속도 대비, 최소 2배, 상한 50배.
        speedMultiplier = speedTimes(fastDeletionsPerHour(fastPricing), TWO_CAPTCHA_DELETIONS_PER_HOUR, minimum = 2)
            ?.coerceAtMost(METHOD_SPEED_CAP),
        pricing = controller.pricing,
        // 3줄·충전 탭과 같은 계정 전체 기준. 견적은 잔고를 뺀 개수로 [ProxyStartSummary.chargeQuote]가 계산한다.
        chargePostCount = chargeCounts.first,
        chargeCommentCount = chargeCounts.second,
        galleryHint = toProxyJobConfig().galleryHint()
    )
}

@Composable
internal fun ProxyJobProgressCard(
    uiColors: UiColors,
    job: ProxyJob,
    /** null이면 읽기 전용: 중단 버튼·동기화 바를 숨기고 [stalledOverride]로 멈춤을 판단한다. */
    controller: ProxyCleanerController?,
    onClose: () -> Unit,
    onStop: () -> Unit,
    stalledOverride: Boolean = false,
    /** 충전한 개수를 다 써서 멈춘 작업에서 충전하고 이어 지우기. null이면 버튼 없이 "완료"만. */
    onChargeAndContinue: (() -> Unit)? = null,
    /** 작업이 멈췄을 때 "문의하기"(더보기의 문의하기와 같은 곳). null이면 버튼이 없다. */
    onContact: (() -> Unit)? = null,
    /** 충전한 개수를 다 써서 멈춘 작업에서 남은 것을 일반 삭제로 이어 지우기. null이면 버튼이 없다. */
    onContinueGeneral: (() -> Unit)? = null,
    /** [onContinueGeneral]이 2Captcha로 이어 지운다. */
    twoCaptcha: Boolean = false,
    /** 지우는 중 진행 카드 아래 "어떻게 지울까요" 3줄. 중단을 요청한 뒤에는 숨긴다. */
    methodPicker: (@Composable () -> Unit)? = null
) {
    // 첫 완료 작업 뒤 한 번 묻는 후기. 띄울지는 이 작업에서 처음 한 번만 정한다(보내면 저장돼 조건이 바로 꺼지므로 "고마워요"가 남게).
    val askReview = remember(job.id, job.status) { controller?.shouldAskReview(job) == true }
    val stalled = controller?.jobStalled ?: stalledOverride
    val cancelling = controller?.isCancelling == true
    val stopRequested = cancelling || job.cancelRequested
    // 서버 작업이 멈춰 상태가 갱신되지 않으면 일반 삭제 중 정지했을 때처럼 멈춘 화면으로 보여 준다.
    // 폴링은 계속되므로 서버가 이어서 처리하면 다시 '삭제 중'으로 돌아간다.
    val halted = job.isActive && stalled
    // 러너가 글·댓글을 동시에 지우면 단계를 넘기지 않고 current_gallery에 세부 상태 한 줄을 보낸다. 그 문구로 구분한다.
    // 차례로 지우는 작업(예전 러너)은 갤러리 이름·단계별 진행을 그대로 보여 준다. 대기 중에는 이전 실행 문구가 남을 수 있어 구분하지 않는다.
    val combined = job.phaseCount >= 2 && job.status != "queued" &&
        job.currentGallery in setOf(PROXY_CONCURRENT_DETAIL, PROXY_CONCURRENT_COMMENTS_LEFT_DETAIL)
    // 러너가 첫 진행을 보내기 전에는 동시인지 모른다. 시작 창이 "동시에"라고 했으니 "1/2단계"로 보이지 않게 한다.
    val startingBoth = job.phaseCount >= 2 && job.phaseIndex == 1 && (job.status == "queued" || job.currentGallery.isBlank())
    // 처리/전체 개수는 %가 그 개수로 계산됐을 때만 진행 줄 대신 막대 아래 줄에 붙인다.
    // 러너는 엔진(글·댓글)마다 갤러리가 하나이고 전체 개수를 알 때만 처리 ÷ 전체를 %로 보내고, 아니면 갤러리 수 가중 %를 보낸다.
    // 차례로 지우는 작업도 갤러리가 하나면 그 갤러리 진행이 곧 %라 "0 / 1 갤러리 완료" 대신 개수를 보인다(아래 비율 검사로 확인).
    val countCandidate = job.galleryProcessed?.takeIf {
        job.status == "running" && !halted && if (combined) job.galleriesTotal <= job.phaseCount else job.galleriesTotal == 1
    }
        ?.let { processed -> job.galleryTotal?.takeIf { it > 0 }?.let { processed to it } }
    // 한 번 개수가 %와 맞으면 이번 실행(단계)이 끝날 때까지 개수를 계속 보인다. 새로고침마다 비율이 0.5% 안팎을 오가면
    // 진행 줄과 "약 X / Y개"가 번갈아 나타났다 사라지며 카드 높이가 흔들렸다.
    val countsLatched = remember(job.id, job.phaseIndex) { booleanArrayOf(false) }
    if (job.status != "running" || halted) countsLatched[0] = false
    else if (countCandidate?.let { (processed, total) -> kotlin.math.abs(processed.toFloat() / total - job.progress) < 0.005f } == true)
        countsLatched[0] = true
    val combinedCounts = countCandidate?.takeIf { countsLatched[0] }
    val logs = (
        // 대기 중에는 제목·안내 줄이 상태를 말하므로 서버 문구를 겹쳐 보이지 않는다.
        if (job.status == "queued") emptyList()
        else if (job.statusMessage.isNotBlank() && job.logTail.lastOrNull() != job.statusMessage) {
            job.logTail + job.statusMessage
        } else {
            job.logTail
        }
    // 개수가 % 옆에 있으면 "삭제 진행 중"은 제목과 같은 말이라 숨긴다("캡챠 해결 중" 등 다른 상태는 그대로).
    ).filterNot { combinedCounts != null && it.substringAfter("] ", it) == "삭제 진행 중" }.withDeleteProgressMarked().let { base ->
        // 서버는 로그 원문 대신 숫자만 보내므로 일반 삭제처럼 현재 갤러리 진행 줄을 여기서 만든다.
        val line = job.galleryProcessed?.takeIf { job.status == "running" && !halted && combinedCounts == null }?.let { processed ->
            val total = job.galleryTotal?.takeIf { it > 0 }
            DELETE_PROGRESS_LOG_MARKER + "🗑️ " + if (total == null) "${formatNumber(processed.toLong())}개 처리"
            else "${formatNumber(processed.toLong())} / ${formatNumber(total.toLong())}개 처리" +
                // 합친 진행에서 이 비율은 전체 진행률과 다른 숫자라 헷갈리므로 개수만 둔다.
                if (combined) "" else " · ${(processed * 100L / total).coerceIn(0, 100)}%"
        }
        when {
            line == null -> base
            // 캡챠 해결 중 안내는 진행 줄보다 뒤(현재 상태)에 둔다.
            job.statusMessage == "캡챠 해결 중" -> listOf(line) + base
            else -> base + line
        }
    }
    val chargeToContinue = job.stoppedByBalance && onChargeAndContinue != null
    DeleteProgressCard(
        uiColors = uiColors,
        deleteType = job.deleteType,
        // "게시글·댓글 함께 삭제 중"은 부제목("게시글·댓글 정리")과 같은 말이라 숨긴다. 다른 세부 상태는 보인다.
        currentGallery = if (job.status == "queued") "곧 시작해요" else if (combined && job.currentGallery == PROXY_CONCURRENT_DETAIL) "" else job.currentGallery,
        isCompleted = !job.isActive || halted,
        isDeleting = job.isActive && !halted,
        totalPosts = job.galleriesTotal,
        // 정상 완료면 갤러리도 모두 끝난 것이므로 100%와 어긋나지 않게 맞춘다.
        deletedPosts = if (job.status == "completed" && !job.stoppedByBalance) job.galleriesTotal else job.galleriesDone,
        // 정상 완료인데 서버 진행률이 덜 찬 채 끝나면 100%로 보여 준다(잔고 소진·실패·취소는 그대로).
        currentProgress = if (job.status == "completed" && !job.stoppedByBalance) 1f else job.progress,
        // 재개를 기다리는 동안 이전 실행의 남은 시간·속도는 맞지 않으므로 '계산 중'으로 둔다.
        estimatedTimeLeft = if (job.status == "queued") 0L else job.etaSeconds,
        currentDeletionSpeedPerHour = if (job.status == "queued") 0 else job.recentSpeedPerHour.takeIf { it > 0 } ?: job.speedPerHour,
        nextCaptchaEstimatedTimeLeft = 0L,
        isTwoCaptchaConfigured = true,
        deleteLog = logs,
        onClose = onClose,
        onComplete = if (chargeToContinue) onChargeAndContinue!! else onClose,
        onStop = onStop,
        proxyMode = true,
        methodPicker = methodPicker?.takeIf { controller != null && !stopRequested },
        finishedExtra = if (askReview && controller != null) { {
            FastReviewPrompt(uiColors, onRate = { controller.rateReview(job.id, it) }, onAddBody = controller::addReviewBody,
                onSkip = { controller.skipReview() })
        } } else null,
        // 글·댓글을 모두 지운 끝난 작업도 일반 삭제 결과와 같은 말로 보인다.
        subtitle = if (combined || startingBoth || (job.status == "completed" && !job.stoppedByBalance && job.phaseCount >= 2)) "게시글·댓글 정리"
            else job.phaseSubtitle(),
        combinedProgress = combined || startingBoth,
        itemProgressCounts = combinedCounts,
        proxyTitle = when {
            cancelling && job.isActive -> "중단하는 중"
            halted -> "작업 멈춤"
            job.status == "queued" -> "대기 중"
            job.status == "running" && job.cancelRequested -> "중단하는 중"
            job.status == "running" -> "삭제 중"
            // 좁은 폭에서 "썼어 / 요"로 끊기지 않게 어절을 붙인다.
            job.stoppedByBalance -> "충전한 개수를 다 썼어요".keepWords()
            job.status == "completed" -> "삭제 완료"
            job.status == "failed" -> "작업 실패"
            job.status == "cancelled" -> "중단했어요"
            else -> null
        },
        cumulativeSpeedPerHour = job.speedPerHour,
        // 일반 삭제처럼 지움·남김·못 지움 세 칸. 남김은 건너뜀에서 못 지움을 뺀 값이다.
        itemCounts = DeleteItemCounts(deleted = job.deletedCount, skipped = job.skippedCount, failed = job.failedCount),
        // 멈춘 작업도 그만두고 남은 개수를 돌려받을 수 있게 중단 버튼을 남기고, 문의 길을 바로 둔다.
        secondaryActions = if (halted && controller != null) { {
            OutlinedButton(onClick = onStop, enabled = !stopRequested, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                shape = MaterialTheme.shapes.medium) {
                Text(if (stopRequested) "중단하는 중…" else "삭제 중단", color = if (stopRequested) uiColors.textSecondary else uiColors.danger)
            }
            onContact?.let { contact ->
                // 이 화면은 창이라 아래 스낵바가 가려진다. 복사했다는 표시를 버튼에 둔다.
                var copied by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { contact(); copied = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    shape = MaterialTheme.shapes.medium) {
                    if (copied) {
                        Icon(androidx.compose.material.icons.Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("복사했어요. 오픈채팅에 붙여넣어 주세요", modifier = Modifier.padding(start = 6.dp))
                    } else Text("문의하기")
                }
            }
        } } else null,
        // 새로고침 간격은 알리지 않는다(숫자가 바뀌는 것으로 충분). 연결이 끊기거나 중단 중일 때만 상태 줄이 알린다(사용자 2026-11-23).
        statusOverride = when {
            controller == null || !(job.isActive || job.needsSettlement || cancelling) -> null
            controller.isCancelling -> uiColors.danger to "중단하는 중이에요"
            controller.syncFailed -> uiColors.warning to "연결이 불안정해요 · 다시 연결하는 중"
            else -> null
        },
        stopLabel = if (stopRequested) "중단하는 중…" else "삭제 중단",
        stopEnabled = !stopRequested,
        showStop = controller != null,
        completeLabel = if (chargeToContinue) "충전하고 이어서 지우기" else if (job.status == "completed") "완료" else "닫기",
        // 진행 카드의 끝 버튼은 하나라, 충전 버튼 아래에 "일반 삭제로 이어서"와 닫기를 따로 둔다.
        trailingActions = if (chargeToContinue) { {
            onContinueGeneral?.let { continueGeneral ->
                OutlinedButton(onClick = continueGeneral, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    shape = MaterialTheme.shapes.medium) { Text(if (twoCaptcha) "2Captcha로 이어서" else "일반 삭제로 이어서", color = MaterialTheme.colorScheme.onSurface) }
            }
            TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("닫기", color = uiColors.textSecondary) }
        } } else null,
        resultSummary = if (halted) listOf(
            "지운 만큼만 빠지고 나머지는 돌려드려요 · 계속 멈춰 있으면 문의해 주세요".keepWords()
        ) else if (job.isActive) emptyList() else listOfNotNull(
            job.shownError,
            job.closedGalleryNotice,
            if (job.needsSettlement) "삭제 결과를 확인하고 있어요. 끝나면 쓰지 않은 개수를 돌려드려요." else null,
            // 충전·일반 삭제로 잇는 버튼이 있으면 같은 말이라 뺀다.
            if (job.stoppedByBalance && !chargeToContinue) "충전하면 남은 글·댓글을 이어서 지울 수 있어요".keepWords() else null,
            job.returnedCount?.takeIf { it > 0 }?.let { "쓰지 않은 ${formatNumber(it)}개는 돌려드렸어요." }
        )
    )
}

/** 함께 지울 때 시작 확인 창에 보여 줄 단계(쓴 게 없어 빠지는 종류는 뺌). 한 종류만 고르면 빈 목록. 동시에 지우면([together]) 순서가 없다. */
internal fun DccleanerScreenState.deletePhasesForDialog(together: Boolean): List<DeleteDialogPhase> {
    if (!deleteBoth) return emptyList()
    val order = if (commentFirst && !together) listOf("comment", "posting") else listOf("posting", "comment")
    return order.filter(typesToDelete::contains).map { type ->
        val galleries = if (type == "posting") postingGallList else commentGallList
        val editing = type == deleteType
        DeleteDialogPhase(
            label = if (type == "posting") "게시글" else "댓글",
            galleryNames = (if (editing) selectedGallList else otherSelectedGallList).mapNotNull(galleries::get),
            filters = if (editing) activeFilters else otherActiveFilters
        )
    }
}

/** 함께 지우는 중이면 "댓글 정리 · 1/2단계 · 다음은 게시글"처럼 단계를 붙인다. */
private fun DccleanerScreenState.runningPhaseSubtitle(): String? {
    if (runningPhases.size < 2) return null
    val labels = runningPhases.map { if (it == "posting") "게시글" else "댓글" }
    // 끝난 결과는 초고속과 같은 말("게시글·댓글 정리")로 보인다.
    if (isCompleted) return "게시글·댓글 정리"
    val step = runningPhases.indexOf(progressDeleteType).takeIf { it >= 0 } ?: return null
    val current = "${labels[step]} 정리 · ${step + 1}/${runningPhases.size}단계"
    return if (step + 1 < labels.size) "$current · 다음은 ${labels[step + 1]}" else current
}

/** 초고속 이어 삭제 중이면 "댓글 정리 · 1/2단계 · 다음은 게시글". 한 종류 작업이면 null. */
private fun ProxyJob.phaseSubtitle(): String? {
    if (phaseCount < 2) return null
    fun label(type: String) = if (type == "posting") "게시글" else "댓글"
    val current = "${label(deleteType)} 정리 · $phaseIndex/${phaseCount}단계"
    // 끝난 작업(잔고 소진·실패·취소)은 다음 단계로 넘어가지 않으니 '다음은'을 붙이지 않는다.
    return nextDeleteType?.takeIf { isActive && phaseIndex < phaseCount }?.let { "$current · 다음은 ${label(it)}" } ?: current
}

private val BALANCE_CHECK_FAILED = "남은 삭제 개수를\n확인하지 못했어요" to "인터넷 연결을 확인한 뒤 다시 눌러 주세요."

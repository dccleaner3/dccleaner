package com.dccleaner.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.dccleaner.app.dm.DmChatRef
import com.dccleaner.app.ui.dm.DmNav
import com.dccleaner.app.util.InAppUriHandler
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.dccleaner.app.ui.screen.DcinsideScreen
import com.dccleaner.app.ui.theme.DccleanerTheme
import com.dccleaner.app.service.DcCleanerNotifier
import com.dccleaner.app.storage.getSavedDarkTheme
import com.dccleaner.app.storage.saveDarkTheme
import com.dccleaner.app.ranking.EXTRA_OPEN_GALLERY_RANKING
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    companion object {
        /** "글·댓글 삭제" 바로가기. 클리너 탭을 연다(삭제 중이면 진행 화면). */
        const val EXTRA_SHORTCUT_RESUME_DELETE = "shortcut_resume_delete"
        /** "반고닉 글 찾기" 바로가기. */
        const val EXTRA_OPEN_USER_POSTS = "open_user_posts"
    }

    /** 멈춘 삭제 알림으로 들어왔으면 그 작업의 로그인 아이디. */
    private var stoppedLoginId by mutableStateOf<String?>(null)
    private var openCleaner by mutableStateOf(false)
    private var openCharge by mutableStateOf(false)
    private var openCaptcha by mutableStateOf(false)
    private var openCommentCleaner by mutableStateOf(false)
    private var openGuestbook by mutableStateOf(false)
    private var openDm by mutableStateOf(false)
    /** 초고속 삭제 결과 알림으로 들어왔으면 그 작업 ID(진행 창을 연다). */
    private var openFastResult by mutableStateOf<String?>(null)
    /** 갤창랭킹 알림으로 들어왔으면 갤창랭킹 화면을 연다. */
    private var openGalleryRanking by mutableStateOf(false)
    private var openUserPosts by mutableStateOf(false)
    private var resumeLatest by mutableStateOf(false)
    
    /** 앱 화면이 다크인지(앱 설정 값). 화면이 정하기 전엔 null이라 폰 설정을 따른다. */
    private var appDarkTheme: Boolean? = null

    /**
     * 상태 표시줄·아래 막대 글자 색을 폰 설정이 아니라 앱 테마에 맞춘다. enableEdgeToEdge는 처음 부를 때 단 설정 변화 감지 뷰가
     * 그때의 스타일로 다시 칠하므로, 그 스타일이 늘 [appDarkTheme]을 읽게 한다(기본값은 폰이 다크면 앱이 라이트여도 흰 글자로 덮었다).
     */
    private val barsDark: (Resources) -> Boolean = { res ->
        appDarkTheme ?: (res.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
    }

    private fun applySystemBars() = enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT, barsDark),
        // androidx 기본 막대 바탕(API 28 이하에서만 쓰인다)과 같은 값.
        navigationBarStyle = SystemBarStyle.auto(Color.argb(0xe6, 0xFF, 0xFF, 0xFF), Color.argb(0x80, 0x1b, 0x1b, 0x1b), barsDark)
    )

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            android.util.Log.d("MainActivity", "Notification permission granted")
        } else {
            android.util.Log.w("MainActivity", "Notification permission denied")
        }
    }
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 프로세스가 죽은 뒤 복원되거나 최근 앱 목록에서 다시 열 때는 처음 인텐트의 표시를 다시 읽지 않는다(사용자가 보던 탭을 지킨다).
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0) {
            stoppedLoginId = intent.getStringExtra(DcCleanerNotifier.EXTRA_STOPPED_LOGIN_ID)
            openGalleryRanking = intent.getBooleanExtra(EXTRA_OPEN_GALLERY_RANKING, false)
            openCleaner = intent.getBooleanExtra(DcCleanerNotifier.EXTRA_OPEN_CLEANER, false)
            openCommentCleaner = intent.getBooleanExtra(DcCleanerNotifier.EXTRA_OPEN_COMMENT_CLEANER, false)
            openCharge = intent.getBooleanExtra(DcCleanerNotifier.EXTRA_OPEN_CHARGE, false)
            openCaptcha = intent.getBooleanExtra(DcCleanerNotifier.EXTRA_OPEN_CAPTCHA, false)
            openGuestbook = intent.getBooleanExtra(DcCleanerNotifier.EXTRA_OPEN_GUESTBOOK, false)
            openDm = intent.getBooleanExtra(DcCleanerNotifier.EXTRA_OPEN_DM, false)
            if (openDm) DmNav.noticed = DmChatRef.of(intent.getStringExtra(DcCleanerNotifier.EXTRA_DM_CHAT))
            openFastResult = intent.getStringExtra(DcCleanerNotifier.EXTRA_OPEN_FAST_RESULT)
            openUserPosts = intent.getBooleanExtra(EXTRA_OPEN_USER_POSTS, false)
            resumeLatest = intent.getBooleanExtra(EXTRA_SHORTCUT_RESUME_DELETE, false)
        }
        applySystemBars()

        // The app manages saved accounts itself, so keep system autofill services
        // (including Samsung Pass/Wallet) from offering to save the login form.
        findViewById<View>(android.R.id.content).importantForAutofill =
            View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS

        setContent {
            val systemDarkTheme = isSystemInDarkTheme()
            // 앱에서 고른 적이 없으면 켜 둔 동안에도 폰 설정을 따라 바뀐다.
            var darkTheme by remember(systemDarkTheme) {
                mutableStateOf(getSavedDarkTheme(this, systemDarkTheme))
            }

            // 여기서 읽어 둬야 앱에서 다크 모드를 바꿀 때 아래 SideEffect가 다시 돈다(안에서만 읽으면 시계가 옛 색으로 남는다).
            val dark = darkTheme
            SideEffect {
                if (appDarkTheme != dark) {
                    appDarkTheme = dark
                    applySystemBars()
                }
            }

            val uriHandler = remember { InAppUriHandler(this) { darkTheme } }
            CompositionLocalProvider(LocalUriHandler provides uriHandler) {
                DccleanerTheme(darkTheme = darkTheme) {
                    DcinsideScreen(
                        stoppedLoginId = stoppedLoginId,
                        onStoppedLoginConsumed = {
                            stoppedLoginId = null
                            intent.removeExtra(DcCleanerNotifier.EXTRA_STOPPED_LOGIN_ID)
                        },
                        openGalleryRanking = openGalleryRanking,
                        onOpenGalleryRankingConsumed = {
                            openGalleryRanking = false
                            intent.removeExtra(EXTRA_OPEN_GALLERY_RANKING)
                        },
                        openCleaner = openCleaner,
                        onOpenCleanerConsumed = {
                            openCleaner = false
                            intent.removeExtra(DcCleanerNotifier.EXTRA_OPEN_CLEANER)
                        },
                        openCommentCleaner = openCommentCleaner,
                        onOpenCommentCleanerConsumed = {
                            openCommentCleaner = false
                            intent.removeExtra(DcCleanerNotifier.EXTRA_OPEN_COMMENT_CLEANER)
                        },
                        openCharge = openCharge,
                        onOpenChargeConsumed = {
                            openCharge = false
                            intent.removeExtra(DcCleanerNotifier.EXTRA_OPEN_CHARGE)
                        },
                        openCaptcha = openCaptcha,
                        onOpenCaptchaConsumed = {
                            openCaptcha = false
                            intent.removeExtra(DcCleanerNotifier.EXTRA_OPEN_CAPTCHA)
                        },
                        openGuestbook = openGuestbook,
                        onOpenGuestbookConsumed = {
                            openGuestbook = false
                            intent.removeExtra(DcCleanerNotifier.EXTRA_OPEN_GUESTBOOK)
                        },
                        openDm = openDm,
                        onOpenDmConsumed = {
                            openDm = false
                            intent.removeExtra(DcCleanerNotifier.EXTRA_OPEN_DM)
                        },
                        openFastResult = openFastResult,
                        onOpenFastResultConsumed = {
                            openFastResult = null
                            intent.removeExtra(DcCleanerNotifier.EXTRA_OPEN_FAST_RESULT)
                        },
                        resumeLatest = resumeLatest,
                        onResumeLatestConsumed = {
                            resumeLatest = false
                            intent.removeExtra(EXTRA_SHORTCUT_RESUME_DELETE)
                        },
                        openUserPosts = openUserPosts,
                        onOpenUserPostsConsumed = {
                            openUserPosts = false
                            intent.removeExtra(EXTRA_OPEN_USER_POSTS)
                        },
                        onWorkStarted = ::askPermissionsOnce,
                        isDarkTheme = darkTheme,
                        onDarkThemeChange = { enabled ->
                            darkTheme = enabled
                            saveDarkTheme(this, enabled)
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        stoppedLoginId = intent.getStringExtra(DcCleanerNotifier.EXTRA_STOPPED_LOGIN_ID)
        openGalleryRanking = intent.getBooleanExtra(EXTRA_OPEN_GALLERY_RANKING, false)
        openCleaner = intent.getBooleanExtra(DcCleanerNotifier.EXTRA_OPEN_CLEANER, false)
        openCommentCleaner = intent.getBooleanExtra(DcCleanerNotifier.EXTRA_OPEN_COMMENT_CLEANER, false)
        openCharge = intent.getBooleanExtra(DcCleanerNotifier.EXTRA_OPEN_CHARGE, false)
        openCaptcha = intent.getBooleanExtra(DcCleanerNotifier.EXTRA_OPEN_CAPTCHA, false)
        openGuestbook = intent.getBooleanExtra(DcCleanerNotifier.EXTRA_OPEN_GUESTBOOK, false)
        openDm = intent.getBooleanExtra(DcCleanerNotifier.EXTRA_OPEN_DM, false)
        if (openDm) DmNav.noticed = DmChatRef.of(intent.getStringExtra(DcCleanerNotifier.EXTRA_DM_CHAT))
        openFastResult = intent.getStringExtra(DcCleanerNotifier.EXTRA_OPEN_FAST_RESULT)
        openUserPosts = intent.getBooleanExtra(EXTRA_OPEN_USER_POSTS, false)
        resumeLatest = intent.getBooleanExtra(EXTRA_SHORTCUT_RESUME_DELETE, false)
    }

    /**
     * 알림·배터리 최적화 제외는 앱을 켤 때가 아니라 처음 작업(삭제·초고속 삭제·방명록·댓글 자동 정리·갤창랭킹·충전 확인)이 시작될 때 한 번만 묻는다(사용자 2026-11-23).
     * 거절해도 다시 묻지 않는다. 기록은 백업에서 뺀다(새 폰에서는 다시 묻게).
     */
    private fun askPermissionsOnce() {
        val prefs = getSharedPreferences("permission_prompts", MODE_PRIVATE)
        if (prefs.getBoolean("asked", false)) return
        prefs.edit().putBoolean("asked", true).apply()
        requestNotificationPermission()
        requestBatteryOptimizationExemption()
    }
    
    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            when {
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED -> {
                    android.util.Log.d("MainActivity", "Notification permission already granted")
                }
                else -> {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }
    }

    private fun requestBatteryOptimizationExemption() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        val packageName = packageName

        if (!powerManager.isIgnoringBatteryOptimizations(packageName)) {
            try {
                val intent = Intent().apply {
                    action = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                    data = Uri.parse("package:$packageName")
                }
                startActivity(intent)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}

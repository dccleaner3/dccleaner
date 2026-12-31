package com.dccleaner.app.platform

import android.view.WindowManager
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.dccleaner.app.model.RemoteBannerConfig
import com.dccleaner.app.remote.RemoteBannerFetcher
import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.remote.ProxyCleanerPricingFetcher
import java.util.UUID

actual val currentPlatform: RuntimePlatform = RuntimePlatform(
    family = PlatformFamily.Android,
    name = "Android ${android.os.Build.VERSION.RELEASE}"
)

actual fun generateDeleteTaskId(): String = UUID.randomUUID().toString()

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

@Composable
actual fun FullScreenDialogWindow() {
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: return
    val lightBars = MaterialTheme.colorScheme.background.luminance() > 0.5f
    SideEffect {
        // 어둡기만 0으로 하면 안드로이드가 여전히 어두운 창으로 보고 상태 표시줄 글자를 희게 둬 안 보인다.
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        WindowCompat.getInsetsController(window, view).run {
            isAppearanceLightStatusBars = lightBars
            isAppearanceLightNavigationBars = lightBars
        }
    }
}

actual suspend fun fetchRemoteBannerConfig(localJson: String?): RemoteBannerConfig? =
    if (localJson != null) {
        RemoteBannerFetcher.parse(localJson)
    } else {
        RemoteBannerFetcher.fetchRemote()
    }

actual suspend fun fetchProxyCleanerPricing(): ProxyCleanerPricing? =
    ProxyCleanerPricingFetcher.fetchRemote()

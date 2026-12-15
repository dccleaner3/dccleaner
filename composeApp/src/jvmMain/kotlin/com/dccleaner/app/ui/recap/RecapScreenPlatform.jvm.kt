package com.dccleaner.app.ui.recap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.dccleaner.app.ui.ranking.rememberRankingPlatform

/** 앱은 갤창랭킹과 같은 플랫폼 기능(저장 폴더·사진 앱·공유 창·글꼴)을 쓴다. */
@Composable
internal actual fun rememberRecapScreenPlatform(): RecapScreenPlatform {
    val p = rememberRankingPlatform()
    return remember(p) {
        object : RecapScreenPlatform {
            override fun onRecapStarted() = p.onRecapStarted()
            override val keepsRunningInBackground get() = p.keepsRunningInBackground
            override val recapKeepsRunning get() = p.recapKeepsRunning
            override suspend fun saveImage(name: String, folder: String, png: ByteArray) = p.saveImage(name, folder) { it.write(png) }
            override suspend fun shareImage(name: String, png: ByteArray) = p.shareImage(name) { it.write(png) }
            override val canShare get() = p.canShare
            override fun showSavedImages(folder: String) = p.showSavedImages(folder)
            override val rankingFont get() = p.rankingFont
            override fun decodeImage(bytes: ByteArray) = p.decodeImage(bytes)
        }
    }
}

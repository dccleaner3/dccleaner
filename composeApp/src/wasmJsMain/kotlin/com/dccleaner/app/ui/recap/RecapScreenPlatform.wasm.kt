package com.dccleaner.app.ui.recap

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import org.jetbrains.skia.Image
import com.dccleaner.app.web.webAwakeOk
import com.dccleaner.app.web.webCanShare
import com.dccleaner.app.web.webShare
import com.dccleaner.app.web.webShowImage

/** 웹 화면이 시작할 때 받아 둔 이미지 글꼴(앱과 같은 DCCleaner Ranking). */
internal var webRankingFontBytes: ByteArray = ByteArray(0)

@Composable
internal actual fun rememberRecapScreenPlatform(): RecapScreenPlatform = remember {
    object : RecapScreenPlatform {
        override fun onRecapStarted() {}
        // 화면 켜 두기를 잡으면 페이지만 지키면 되고, 못 잡으면(지원 안 함·저전력) 화면도 켜 두라고 한다.
        override val keepsRunningInBackground get() = if (webAwakeOk()) "사파리를 나가거나 화면을 끄면 멈춰요" else "화면이 꺼지거나 사파리를 나가면 멈춰요"
        override val recapKeepsRunning get() = if (webAwakeOk()) "사파리를 나가거나 화면을 끄면 멈춰요" else "화면이 꺼지거나 사파리를 나가면 멈춰요"
        override suspend fun saveImage(name: String, folder: String, png: ByteArray): String {
            webShowImage(png, name)
            return "이미지를 길게 눌러 사진에 저장해 주세요"
        }
        // 공유 창을 못 열면(사파리가 막음 등) null: 화면이 저장으로 넘어간다.
        override suspend fun shareImage(name: String, png: ByteArray): String? =
            if (webShare(png, name)) "공유 창을 열었어요" else null
        override val canShare: Boolean = webCanShare()
        override fun showSavedImages(folder: String) {}
        override val rankingFont = FontFamily(Font("DCCleanerRanking-Medium", webRankingFontBytes, FontWeight.Medium))
        override fun decodeImage(bytes: ByteArray): ImageBitmap? = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()
    }
}

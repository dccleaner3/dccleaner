package com.dccleaner.app.ui.ranking

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.dccleaner.app.ranking.RankingGallery
import com.dccleaner.app.ranking.RankingImage
import com.dccleaner.app.ranking.clearEdgeBackground
import com.dccleaner.app.ui.screen.KeyValueStore
import com.dccleaner.app.userposts.mobileWriteUrl
import com.dccleaner.app.web.webAwakeOk
import com.dccleaner.app.web.webShowImage
import kotlinx.browser.localStorage
import kotlinx.browser.window
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo

// 아이폰 사파리의 갤창랭킹 화면 플랫폼: 저장은 이미지를 크게 띄워 길게 눌러 사진에 저장, 옵션은 이 사이트 저장소, 글쓰기는 새 탭.

@Composable
internal actual fun rememberRankingScreenPlatform(): RankingPlatform = remember { WebRankingPlatform }

/** 모바일 글쓰기를 새 탭으로 연다(갤로그 페이지와 앱은 그대로 둔다). */
@Composable
internal actual fun rememberRankingWriteOpener(): (RankingGallery) -> Unit =
    { gallery -> runCatching { window.open(gallery.mobileWriteUrl(), "_blank") } }

/** 갤창랭킹 이미지 글꼴. 화면을 띄우기 전에 받아 둔다(WebMain). */
internal var webRankingFontBytes = ByteArray(0)

private object WebRankingPlatform : RankingPlatform {
    // 사파리는 탭을 내리거나 다른 앱에 가면 멈춘다. 화면 켜 두기를 못 잡으면 화면도 켜 두라고 한다.
    override val keepsRunningInBackground get() = if (webAwakeOk()) "사파리를 나가거나 화면을 끄면 멈춰요"
        else "화면이 꺼지거나 사파리를 나가면 멈춰요"

    override fun onStarted() = Unit

    // shortcut: 한 장을 통째로 그려 PNG로 만든다(앱은 띠로 나눠 쓴다). 디시 한도(49,000줄)에 가까운 아주 긴 순위는 메모리가 모자랄 수 있다.
    override suspend fun saveRankingImage(name: String, image: RankingImage, page: Int, onProgress: (Int) -> Unit): String {
        val bitmap = image.renderPage(page)
        val png = Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes
        onProgress(100)
        webShowImage(png, name)
        return "이미지를 길게 눌러 사진에 저장해 주세요"
    }

    override val rankingFont: FontFamily by lazy { FontFamily(Font("DCCleanerRanking-Medium", webRankingFontBytes, FontWeight.Medium)) }

    override fun decodeIcon(bytes: ByteArray): ImageBitmap? {
        val decoded = decodeImage(bytes) ?: return null
        val (w, h) = decoded.width to decoded.height
        val pixels = IntArray(w * h)
        decoded.readPixels(pixels)
        clearEdgeBackground(pixels, w, h)
        // ARGB 정수를 작은 끝(little-endian) 바이트로 늘어놓으면 B·G·R·A 순서다.
        val raw = ByteArray(pixels.size * 4)
        pixels.forEachIndexed { i, c ->
            raw[i * 4] = c.toByte(); raw[i * 4 + 1] = (c shr 8).toByte(); raw[i * 4 + 2] = (c shr 16).toByte(); raw[i * 4 + 3] = (c ushr 24).toByte()
        }
        return runCatching {
            Image.makeRaster(ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL), raw, w * 4).toComposeImageBitmap()
        }.getOrNull()
    }

    override fun decodeImage(bytes: ByteArray): ImageBitmap? = runCatching { Image.makeFromEncoded(bytes).toComposeImageBitmap() }.getOrNull()

    override val options: KeyValueStore = LocalStore
}

/** 결과 옵션 저장소(이 사이트 localStorage, 이름표를 붙여 디시 값과 섞이지 않게). 못 쓰면 이번 실행만 쓴다. */
private object LocalStore : KeyValueStore {
    private const val PREFIX = "dcc-ranking:"
    private fun read(key: String): String? = runCatching { localStorage.getItem(PREFIX + key) }.getOrNull()
    private fun write(key: String, value: String) { runCatching { localStorage.setItem(PREFIX + key, value) } }
    override fun getString(key: String, default: String) = read(key) ?: default
    override fun putString(key: String, value: String) = write(key, value)
    override fun getInt(key: String, default: Int) = read(key)?.toIntOrNull() ?: default
    override fun putInt(key: String, value: Int) = write(key, value.toString())
    override fun getBoolean(key: String, default: Boolean) = read(key)?.toBooleanStrictOrNull() ?: default
    override fun putBoolean(key: String, value: Boolean) = write(key, value.toString())
}

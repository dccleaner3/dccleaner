package com.dccleaner.app.ui.ranking

import com.dccleaner.app.ui.dialog.keepWords
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import com.dccleaner.app.ranking.clearEdgeBackground
import com.dccleaner.app.ranking.rankingFontBytes
import com.dccleaner.app.ranking.writeFileSafely
import com.dccleaner.app.ui.screen.KeyValueStore
import com.dccleaner.app.ui.screen.desktopRankingOptionsStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import java.io.OutputStream
import javax.imageio.ImageIO

@Composable
internal actual fun rememberRankingPlatform(): JvmRankingPlatform = DesktopRankingPlatform

private object DesktopRankingPlatform : JvmRankingPlatform {
    override val keepsRunningInBackground = "다른 화면으로 가도 계속 만들어요 · 앱을 닫으면 멈춰요"

    override fun onStarted() = Unit

    override val options: KeyValueStore by lazy { desktopRankingOptionsStorage() }

    override val rankingFont: FontFamily by lazy {
        FontFamily(Font("DCCleanerRanking-Medium", rankingFontBytes(), FontWeight.Medium))
    }

    override fun decodeIcon(bytes: ByteArray): ImageBitmap? {
        val source = runCatching { ImageIO.read(ByteArrayInputStream(bytes)) }.getOrNull() ?: return null
        val (w, h) = source.width to source.height
        val pixels = source.getRGB(0, 0, w, h, null, 0, w)
        clearEdgeBackground(pixels, w, h)
        return BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, w, h, pixels, 0, w) }.toComposeImageBitmap()
    }

    override fun decodeImage(bytes: ByteArray): ImageBitmap? =
        runCatching { ImageIO.read(ByteArrayInputStream(bytes))?.toComposeImageBitmap() }.getOrNull()

    private fun saveDir(folder: String): File {
        val home = File(System.getProperty("user.home"))
        val downloads = File(home, "Downloads").takeIf(File::isDirectory) ?: home
        return File(downloads, folder)
    }

    override suspend fun saveImage(name: String, folder: String, write: (OutputStream) -> Unit): String = withContext(Dispatchers.IO) {
        val dir = saveDir(folder).apply { mkdirs() }
        writeFileSafely(File(dir, name), write)
        "${dir.parentFile?.path?.plus(File.separator).orEmpty()}${dir.name.keepWords()}\u2060에 저장했어요" // 화면 문구 전용: 끝 폴더 이름은 낱말 가운데서 꺾이지 않고 "에"와 붙게
    }

    // 브라우저 첨부 창에서 찾기 쉽게 저장 폴더를 연다. 파일 탐색기가 늦게 떠도 화면을 막지 않게 따로 돈다.
    override fun showSavedImages(folder: String) {
        val dir = saveDir(folder)
        Thread { runCatching { if (dir.isDirectory) java.awt.Desktop.getDesktop().open(dir) } }.apply { isDaemon = true }.start()
    }
}

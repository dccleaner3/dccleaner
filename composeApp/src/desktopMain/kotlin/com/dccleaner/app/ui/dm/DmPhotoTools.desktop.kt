package com.dccleaner.app.ui.dm

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.dccleaner.app.dm.shrinkPhoto
import com.dccleaner.app.ranking.writeFileSafely
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

@Composable
internal actual fun rememberDmPhotoTools(onPicked: (ByteArray?) -> Unit): DmPhotoTools {
    val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(onPicked)
    return remember { DesktopPhotoTools(scope) { done(it) } }
}

private val PHOTO_FILES = listOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
private const val SAVE_FOLDER = "디시클리너 사진"
private const val MAX_FILE = 60L * 1024 * 1024
private const val MAX_PIXELS = 120_000_000L

private class DesktopPhotoTools(private val scope: CoroutineScope, private val onPicked: (ByteArray?) -> Unit) : DmPhotoTools {
    override val pick = {
        val dialog = FileDialog(null as Frame?, "보낼 사진 고르기", FileDialog.LOAD)
        dialog.setFilenameFilter { _, name -> name.substringAfterLast('.').lowercase() in PHOTO_FILES }
        // 윈도우는 위의 거르기를 쓰지 않는다.
        if (System.getProperty("os.name").startsWith("Windows")) dialog.file = PHOTO_FILES.joinToString(";") { "*.$it" }
        dialog.isVisible = true // 고를 때까지 기다린다.
        dialog.file?.let { File(dialog.directory, it) }?.let { file -> scope.launch { onPicked(withContext(Dispatchers.IO) { runCatching { readPhoto(file) }.getOrNull() }) } }
        Unit
    }

    override suspend fun save(name: String, jpeg: ByteArray): String = withContext(Dispatchers.IO) {
        val home = File(System.getProperty("user.home"))
        // writeFileSafely는 그 폴더의 오래된 임시 파일을 치운다. 다른 앱이 받던 파일을 지우지 않게 따로 둔다.
        val dir = File(File(home, "Downloads").takeIf(File::isDirectory) ?: home, SAVE_FOLDER).apply { mkdirs() }
        writeFileSafely(File(dir, name)) { it.write(jpeg) }
        "다운로드 폴더의 '$SAVE_FOLDER'에 저장했어요"
    }
}

internal fun readPhoto(file: File): ByteArray? {
    if (file.length() > MAX_FILE) return null
    // Skia가 사진에 적힌 방향대로 돌려 준다.
    return Image.makeFromEncoded(file.readBytes()).use { photo ->
        if (photo.width.toLong() * photo.height > MAX_PIXELS) return null
        shrinkPhoto(photo.width, photo.height) { width, height, quality ->
            Surface.makeRasterN32Premul(width, height).use { surface ->
                // 투명한 곳은 흰 바탕으로 보낸다(JPEG에는 투명이 없다).
                surface.canvas.clear(-1)
                surface.canvas.drawImageRect(photo, Rect.makeWH(photo.width.toFloat(), photo.height.toFloat()), Rect.makeWH(width.toFloat(), height.toFloat()), FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true)
                surface.makeImageSnapshot().use { it.encodeToData(EncodedImageFormat.JPEG, quality)!!.bytes }
            }
        }
    }
}

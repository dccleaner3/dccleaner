package com.dccleaner.app.recap

import androidx.compose.ui.graphics.ImageBitmap
import com.dccleaner.app.ranking.PngWriter
import java.io.ByteArrayOutputStream
import java.io.OutputStream

internal actual fun encodeRecapPng(image: ImageBitmap): ByteArray = ByteArrayOutputStream().also { writeRecapPng(image, it) }.toByteArray()

/** [image]를 PNG로 [out]에 쓴다. */
internal fun writeRecapPng(image: ImageBitmap, out: OutputStream) {
    val row = IntArray(image.width)
    PngWriter(out, image.width, image.height).use { png ->
        for (y in 0 until image.height) {
            image.readPixels(row, startY = y, width = image.width, height = 1)
            png.writeRow(row)
        }
        png.finish()
    }
}

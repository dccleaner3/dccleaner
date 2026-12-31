package com.dccleaner.app.ui.dm

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.dccleaner.app.dm.shrinkPhoto
import com.dccleaner.app.web.WebPicture
import com.dccleaner.app.web.jpeg
import com.dccleaner.app.web.webPickPicture
import com.dccleaner.app.web.webShowImage
import kotlinx.coroutines.await
import kotlinx.coroutines.launch

@Composable
internal actual fun rememberDmPhotoTools(onPicked: (ByteArray?) -> Unit): DmPhotoTools {
    val scope = rememberCoroutineScope()
    val done by rememberUpdatedState(onPicked)
    return remember { object : DmPhotoTools {
        override val pick = {
            val picking = webPickPicture()
            scope.launch {
                val picture = picking.await<WebPicture?>() ?: return@launch
                done(runCatching { shrinkPhoto(picture.w, picture.h) { w, h, quality -> plainJpeg(picture.jpeg(w, h, quality)) } }.getOrNull())
            }
            Unit
        }
        override suspend fun save(name: String, jpeg: ByteArray): String { webShowImage(jpeg, name); return "이미지를 길게 눌러 사진에 저장해 주세요" }
    } }
}

/** 사파리가 만든 JPEG에는 정보 조각이 붙는데, 받는 앱은 그런 사진을 열지 않는다. 그림이 시작되기 전의 정보 조각을 뺀다. */
internal fun plainJpeg(jpeg: ByteArray): ByteArray {
    fun one(at: Int) = jpeg[at].toInt() and 0xff
    var out = jpeg.copyOf(2); var at = 2
    while (one(at) == 0xff && one(at + 1) != 0xda) {
        val next = at + 2 + (one(at + 2) shl 8) + one(at + 3)
        if (one(at + 1) !in 0xe1..0xef && one(at + 1) != 0xfe) out += jpeg.copyOfRange(at, next)
        at = next
    }
    return out + jpeg.copyOfRange(at, jpeg.size)
}

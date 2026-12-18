package com.dccleaner.app.ui.shared

import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image

// 사파리판은 디시가 디시콘 그림을 주지 않아(출처 표시가 빠져 거절) 움직일 그림이 없다. 다른 그림은 한 장으로.
internal actual fun decodeAnimatedPicture(bytes: ByteArray): AnimatedPicture? =
    runCatching { StillPicture(Image.makeFromEncoded(bytes).toComposeImageBitmap()) }.getOrNull()

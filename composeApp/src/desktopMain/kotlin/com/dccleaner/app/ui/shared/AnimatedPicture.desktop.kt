package com.dccleaner.app.ui.shared

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.AnimationDisposalMode
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Codec
import org.jetbrains.skia.Data
import org.jetbrains.skia.Image

internal actual fun decodeAnimatedPicture(bytes: ByteArray): AnimatedPicture? = runCatching {
    val codec = Codec.makeFromData(Data.makeFromBytes(bytes))
    if (codec.frameCount > 1) SkiaPicture(codec) else StillPicture(Image.makeFromEncoded(bytes).toComposeImageBitmap()).also { codec.close() }
}.getOrNull()

/** 장면을 한 장 크기 그림에 차례로 풀어 쓴다. */
private class SkiaPicture(private val codec: Codec) : AnimatedPicture(codec.framesInfo.map { it.duration }) {
    private val info = codec.framesInfo
    private val work = Bitmap().apply { allocPixels(codec.imageInfo) }
    private var shown = -1
    private var image: ImageBitmap? = null
    // 내보낸 장면 그림. 네이티브 메모리라 GC를 기다리지 않고 닫는다: 그리는 쪽이 바로 앞 장면을 아직 쥐고 있을 수 있어 그 전 것부터.
    private val handedOut = ArrayDeque<Bitmap>()

    override fun frame(index: Int): ImageBitmap {
        image?.takeIf { index == shown }?.let { return it }
        // 바로 앞 장면이 그림에 남아 있으면 그 위에 이어 푼다(앞 장면을 되돌리라는 장면이면 Skia가 처음부터).
        val prior = if (shown >= 0 && index == shown + 1 && info[shown].disposalMethod != AnimationDisposalMode.RESTORE_PREVIOUS) shown else -1
        // 깨진 장면은 Skia가 채운 만큼(또는 앞 장면) 그대로 보인다. 그리는 중이라 예외를 내면 창이 닫힌다.
        runCatching { codec.readPixels(work, index, prior) }
        shown = index
        // 픽셀을 실제로 복사한다(makeClone은 픽셀을 같이 써서 내보낸 장면이 다음 장면으로 바뀌고 work까지 불변이 된다).
        val pixels = runCatching { work.readPixels(work.imageInfo, work.rowBytes, 0, 0) }.getOrNull() ?: return image ?: ImageBitmap(1, 1)
        val copy = Bitmap().apply { installPixels(work.imageInfo, pixels, work.rowBytes); setImmutable() }
        handedOut.addLast(copy)
        if (handedOut.size > 2) handedOut.removeFirst().close()
        return copy.asComposeImageBitmap().also { image = it }
    }
}

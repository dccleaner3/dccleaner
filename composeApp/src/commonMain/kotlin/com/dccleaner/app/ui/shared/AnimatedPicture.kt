package com.dccleaner.app.ui.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.time.TimeSource

/**
 * 움직이는 그림(움직이는 디시콘 GIF 등). 장면은 그릴 때 한 장씩 푼다: 실제 디시콘은 200×200에 장면이 50장 가까이라
 * 미리 다 펼치면 하나에 8MB, 디시콘 고르기처럼 여러 개를 띄우면 수백 MB가 된다(2026-12-17 실제 디시콘 4개로 잼).
 */
abstract class AnimatedPicture(val delaysMs: List<Int>) {
    init {
        require(delaysMs.isNotEmpty())
    }

    /** 장면마다 실제로 띄우는 시간([gifFrameDelay])과 한 바퀴 길이. */
    private val shownMs = delaysMs.map(::gifFrameDelay)
    private val loopMs = shownMs.sumOf { it.toLong() }

    /** 한 바퀴 안 [elapsedMs]에 보일 장면과, 그 장면이 끝날 때까지 남은 ms. */
    internal fun frameAt(elapsedMs: Long): Pair<Int, Long> {
        var t = elapsedMs.mod(loopMs)
        shownMs.forEachIndexed { i, d ->
            if (t < d) return i to (d - t)
            t -= d
        }
        return 0 to shownMs[0].toLong()
    }

    /**
     * [index]번 장면. 같은 그림 객체를 돌려줄 수도 있다(내용만 바뀐다). 앞 장면 다음 장면을 부르면 빠르다.
     * 돌려받은 그림은 이번 그리기 안에서만 쓴다: PC는 두 장면 뒤에 닫혀 그 뒤 쓰면 앱이 꺼진다.
     */
    abstract fun frame(index: Int): ImageBitmap
}

/** 한 장짜리 그림. */
class StillPicture(private val image: ImageBitmap) : AnimatedPicture(listOf(0)) {
    override fun frame(index: Int) = image
}

/** 그림 파일을 움직이는 그림으로 푼다. 한 장짜리면 [StillPicture]. 못 풀면 null(부르는 쪽이 한 장으로 다시 푼다). */
internal expect fun decodeAnimatedPicture(bytes: ByteArray): AnimatedPicture?

/** 움직이는 그림이 함께 쓰는 시계(앱을 켠 뒤 흐른 ms). */
internal object PictureClock {
    private val start = TimeSource.Monotonic.markNow()
    fun elapsedMs(): Long = start.elapsedNow().inWholeMilliseconds
}

/** 장면 하나를 띄우는 시간. 0·10ms로 적힌 GIF는 브라우저처럼 100ms로 본다(그대로 두면 너무 빨리 돈다). */
internal fun gifFrameDelay(ms: Int): Int = if (ms <= 10) 100 else ms

/** [picture]를 칸에 맞춰(비율 그대로, 가운데) 그리고, 여러 장이면 장면 시간에 맞춰 계속 돌린다. */
@Composable
internal fun AnimatedPictureImage(picture: AnimatedPicture, contentDescription: String, modifier: Modifier = Modifier) {
    var index by remember(picture) { mutableIntStateOf(picture.frameAt(PictureClock.elapsedMs()).first) }
    // 모든 자리가 같은 시계로 장면을 고른다: 같은 그림을 두 곳(바둑판과 확인 창 등)에 띄워도 같은 장면이라 서로 다시 풀지 않는다.
    if (picture.delaysMs.size > 1) LaunchedEffect(picture) {
        while (true) {
            val (frame, left) = picture.frameAt(PictureClock.elapsedMs())
            index = frame
            delay(left)
            // 화면 그리기 시계에 맞춘다: 앱이 뒤로 가 그리지 않으면 여기서 멈춘다.
            withFrameMillis { }
        }
    }
    // 장면 번호를 그리는 단계에서 읽어, 장면이 바뀔 때 다시 짜지 않고 다시 그리기만 한다(같은 그림 객체에 내용만 바뀌어도 새로 그린다).
    Box(modifier.semantics { this.contentDescription = contentDescription; role = Role.Image }.drawBehind {
        val image = picture.frame(index)
        val scale = min(size.width / image.width, size.height / image.height)
        val w = (image.width * scale).roundToInt()
        val h = (image.height * scale).roundToInt()
        drawImage(image, dstOffset = IntOffset(((size.width - w) / 2).roundToInt(), ((size.height - h) / 2).roundToInt()),
            dstSize = IntSize(w, h), filterQuality = FilterQuality.Medium)
    })
}

/**
 * GIF 장면마다 적힌 시간(ms, 적힌 그대로). GIF가 아니거나 깨졌으면 null.
 * 안드로이드는 장면 목록을 주는 API가 없어(Movie는 시각으로만 그린다) 장면이 언제 시작하는지 여기서 읽는다.
 * [onDelayAt]은 장면 시간 칸(2바이트)의 자리를 읽기 직전에 알려 준다(고쳐 쓰면 고친 값을 읽는다).
 */
internal fun gifFrameDelays(bytes: ByteArray, onDelayAt: (Int) -> Unit = {}): List<Int>? {
    fun u(i: Int) = bytes[i].toInt() and 0xFF
    if (bytes.size < 13 || bytes.decodeToString(0, 6).let { it != "GIF87a" && it != "GIF89a" }) return null
    var i = 13
    if (u(10) and 0x80 != 0) i += 3 * (1 shl ((u(10) and 7) + 1))
    // 하위 블록들(크기 바이트 + 내용, 크기 0에서 끝)을 건너뛴다.
    fun skipBlocks(start: Int): Int {
        var p = start
        while (p < bytes.size && u(p) != 0) p += u(p) + 1
        return p + 1
    }
    val delays = ArrayList<Int>()
    var pending = 0
    while (i < bytes.size) {
        when (u(i)) {
            0x21 -> {
                if (i + 1 >= bytes.size) return null
                if (u(i + 1) == 0xF9 && i + 6 < bytes.size && u(i + 2) >= 4) {
                    onDelayAt(i + 4)
                    pending = (u(i + 4) or (u(i + 5) shl 8)) * 10
                }
                i = skipBlocks(i + 2)
            }
            0x2C -> {
                if (i + 10 >= bytes.size) return null
                val flags = u(i + 9)
                i += 10
                if (flags and 0x80 != 0) i += 3 * (1 shl ((flags and 7) + 1))
                i = skipBlocks(i + 1) // LZW 최소 코드 크기 1바이트 뒤 그림 데이터
                delays += pending
                pending = 0
            }
            0x3B -> return delays.takeIf { it.isNotEmpty() }
            else -> return null
        }
    }
    // 끝 표시(0x3B) 없이 잘린 파일.
    return null
}

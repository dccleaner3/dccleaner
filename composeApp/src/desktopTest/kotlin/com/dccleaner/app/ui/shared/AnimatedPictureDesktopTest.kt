package com.dccleaner.app.ui.shared

import androidx.compose.ui.graphics.toAwtImage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class AnimatedPictureDesktopTest {
    @Test
    fun animatedGifPlaysItsFramesInAnyOrder() {
        val p = assertNotNull(decodeAnimatedPicture(tinyGif(7, 12, 30)))
        assertEquals(listOf(70, 120, 300), p.delaysMs)
        // 차례로, 되돌아가서, 건너뛰어 불러도 장면이 나온다.
        for (i in listOf(0, 1, 2, 0, 2, 1)) assertEquals(1, p.frame(i).width)
    }

    @Test
    fun oneFrameGifIsStillAndJunkIsNull() {
        assertIs<StillPicture>(decodeAnimatedPicture(tinyGif(5)))
        assertNull(decodeAnimatedPicture(byteArrayOf(1, 2, 3)))
    }

    /** 장면 그림 데이터가 깨져도 그리는 중에 예외를 내지 않는다(내면 PC 창이 닫힌다). */
    @Test
    fun brokenFrameDataDoesNotThrow() {
        val gif = tinyGif(5, 5, 5)
        // 마지막 장면의 LZW 최소 코드 크기(끝 표시 앞 6번째 바이트)를 말이 안 되는 값으로.
        gif[gif.size - 6] = 0x7F
        val p = assertNotNull(decodeAnimatedPicture(gif))
        assertEquals(3, p.delaysMs.size)
        repeat(3) { for (i in p.delaysMs.indices) p.frame(i) }
    }

    /** 실제 디시콘처럼 장면마다 그림이 다른 GIF: 장면을 바꾸면 그려진 색이 바뀐다. */
    @Test
    fun framesShowTheirOwnPixels() {
        val p = assertNotNull(decodeAnimatedPicture(tinyGif(5, 5, colors = listOf(0, 1))))
        val first = p.frame(0).toAwtImage().getRGB(0, 0)
        val second = p.frame(1).toAwtImage().getRGB(0, 0)
        assertEquals(0xFF000000.toInt(), first)
        assertEquals(0xFFFFFFFF.toInt(), second)
        assertEquals(first, p.frame(0).toAwtImage().getRGB(0, 0))
    }

    /** 내보낸 장면 그림은 다음 장면을 불러도 그대로다(그리는 쪽이 앞 장면 기록을 쥐고 있을 수 있다). */
    @Test
    fun earlierFrameKeepsItsPixels() {
        val p = assertNotNull(decodeAnimatedPicture(tinyGif(5, 5, colors = listOf(0, 1))))
        val a = p.frame(0)
        val b = p.frame(1)
        assertEquals(0xFF000000.toInt(), a.toAwtImage().getRGB(0, 0))
        assertEquals(0xFFFFFFFF.toInt(), b.toAwtImage().getRGB(0, 0))
    }
}

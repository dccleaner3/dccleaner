package com.dccleaner.app.ui.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * 1×1 GIF: 장면마다 [delaysCs](1/100초)를 적는다. 첫 장면 앞 확장 블록(NETSCAPE 반복)도 넣는다.
 * [colors]는 장면마다 점 색(0 검정, 1 흰색).
 */
internal fun tinyGif(vararg delaysCs: Int, globalTable: Boolean = true, colors: List<Int> = delaysCs.map { 0 }): ByteArray {
    val out = ArrayList<Int>()
    out += "GIF89a".map { it.code }
    out += listOf(1, 0, 1, 0, if (globalTable) 0x80 else 0, 0, 0)
    if (globalTable) out += listOf(0, 0, 0, 255, 255, 255)
    out += listOf(0x21, 0xFF, 11) + "NETSCAPE2.0".map { it.code } + listOf(3, 1, 0, 0, 0)
    for ((n, cs) in delaysCs.withIndex()) {
        out += listOf(0x21, 0xF9, 4, 0, cs and 0xFF, cs shr 8, 0, 0)
        // 그림 설명: 자리 0,0 크기 1×1, 이 장면만의 색표(2색)는 전역 색표가 없을 때만.
        out += listOf(0x2C, 0, 0, 0, 0, 1, 0, 1, 0, if (globalTable) 0 else 0x80)
        if (!globalTable) out += listOf(0, 0, 0, 255, 255, 255)
        // LZW(최소 코드 2): 지우기·색 번호·끝 세 코드.
        out += listOf(2, 2, if (colors[n] == 1) 0x4C else 0x44, 0x01, 0)
    }
    out += 0x3B
    return ByteArray(out.size) { out[it].toByte() }
}

class GifFrameDelaysTest {
    @Test
    fun readsEachFramesDelay() {
        assertEquals(listOf(70, 0, 1200), gifFrameDelays(tinyGif(7, 0, 120)))
        assertEquals(listOf(50, 50), gifFrameDelays(tinyGif(5, 5, globalTable = false)))
    }

    @Test
    fun notAGifOrCutShortIsNull() {
        assertNull(gifFrameDelays(byteArrayOf(-119, 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())))
        assertNull(gifFrameDelays(ByteArray(0)))
        val gif = tinyGif(7, 7)
        assertNull(gifFrameDelays(gif.copyOf(gif.size - 12)))
        // 장면 시간 블록(0x21 0xF9) 바로 뒤에서 잘려도 예외 없이 null.
        val at = (0 until gif.size - 1).first { gif[it] == 0x21.toByte() && gif[it + 1] == 0xF9.toByte() }
        assertNull(gifFrameDelays(gif.copyOf(at + 2)))
    }

    @Test
    fun tooShortDelaysPlayLikeBrowsers() {
        assertEquals(listOf(100, 100, 20, 70), listOf(0, 10, 20, 70).map(::gifFrameDelay))
    }

    /** 장면 시간 0(→100ms)·200·50ms, 한 바퀴 350ms. 같은 시각이면 어느 자리든 같은 장면. */
    @Test
    fun frameAtFollowsTheSharedClock() {
        val p = object : AnimatedPicture(listOf(0, 200, 50)) {
            override fun frame(index: Int) = error("안 씀")
        }
        assertEquals(0 to 100L, p.frameAt(0))
        assertEquals(0 to 1L, p.frameAt(99))
        assertEquals(1 to 200L, p.frameAt(100))
        assertEquals(2 to 10L, p.frameAt(340))
        assertEquals(0 to 100L, p.frameAt(350))
        assertEquals(1 to 150L, p.frameAt(350 * 1000 + 150))
    }
}

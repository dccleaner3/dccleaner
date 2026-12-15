package com.dccleaner.app.text

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

// 자바(안드로이드·PC)와 웹(아이폰)이 같은 글자를 내는지 모든 플랫폼에서 같은 기대값으로 본다.
class TextTest {
    @Test fun groupsThousands() {
        assertEquals("0", grouped(0))
        assertEquals("999", grouped(999))
        assertEquals("1,000", grouped(1000))
        assertEquals("-1,234,567", grouped(-1234567))
        assertEquals("-123", grouped(-123))
    }

    @Test fun roundsLikeJavaFormat() {
        assertEquals("1.5", fixed(1.45, 1))
        assertEquals("0.1", fixed(0.05, 1))
        assertEquals("10.0", fixed(9.96, 1))
        assertEquals("33.3", fixed(100.0 / 3, 1))
        assertEquals("2", fixed(1.5, 0))
        assertEquals("0.00", fixed(0.0, 2))
        assertEquals("-1.3", fixed(-1.25, 1))
    }

    @Test fun decodesUrlText() {
        assertEquals("갤 a+b c", urlDecode("%EA%B0%A4+a%2Bb%20c"))
        assertFailsWith<IllegalArgumentException> { urlDecode("%E") }
    }
}

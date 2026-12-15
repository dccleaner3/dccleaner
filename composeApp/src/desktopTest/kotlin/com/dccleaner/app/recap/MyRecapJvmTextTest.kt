package com.dccleaner.app.recap

import com.dccleaner.app.network.gallogCommentNum
import com.dccleaner.app.ui.card.withCommas
import kotlin.test.Test
import kotlin.test.assertEquals

/** 리캡이 쓰는 앱 쪽(JVM) 글자 함수. 나머지 리캡 로직 테스트는 shared 모듈에 있다. */
class MyRecapJvmTextTest {
    @Test
    fun commentNumberReadsTheFirstNumber() {
        assertEquals(3, gallogCommentNum("[3]"))
        assertEquals(12, gallogCommentNum("[12/1]"))
        assertEquals(0, gallogCommentNum(null))
        assertEquals(0, gallogCommentNum(""))
    }

    @Test
    fun accountLineHasCommas() {
        assertEquals("15,204", withCommas("15204"))
        assertEquals("3,812", withCommas(" 3812 "))
        assertEquals("0", withCommas("0"))
        assertEquals("-", withCommas("-"))
    }
}

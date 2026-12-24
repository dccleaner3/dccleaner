package com.dccleaner.app.network

import kotlin.test.Test
import kotlin.test.assertEquals

class LastPageOfTest {
    @Test
    fun readsTheLastPageOrSaysItCouldNot() {
        assertEquals(1, lastPageOf(emptyList()))
        assertEquals(3, lastPageOf(listOf("2" to "/a/posting/index?p=2", "3" to "/a/posting/index?p=3")))
        assertEquals(42, lastPageOf(listOf("2" to "?cno=1&p=2", "다음" to "?cno=1&p=11", "끝" to "?p=1&p=42")))
        // 마지막 단추의 글자나 주소 모양이 바뀌어도 1쪽으로 보지 않는다.
        assertEquals(42, lastPageOf(listOf("2" to "?p=2", "맨끝" to "?p=42&cno=1")))
        assertEquals(-1, lastPageOf(listOf("다음" to "#", "끝" to "javascript:;")))
    }
}

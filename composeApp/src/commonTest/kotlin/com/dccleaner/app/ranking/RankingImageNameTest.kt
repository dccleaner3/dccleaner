package com.dccleaner.app.ranking

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class RankingImageNameTest {
    @Test
    fun longNamesFitTheAndroidLimitAndStayDistinct() {
        assertEquals("갤창랭킹_a_하루", rankingImageName("갤창랭킹_a_하루"))
        val base = "갤창랭킹_programming_하루_20261223_" + "가나다라마".repeat(20)
        val a = rankingImageName(base + "_하나"); val b = rankingImageName(base + "_둘")
        assertTrue(a.encodeToByteArray().size <= 200 && b.encodeToByteArray().size <= 200)
        assertNotEquals(a, b)
    }
}

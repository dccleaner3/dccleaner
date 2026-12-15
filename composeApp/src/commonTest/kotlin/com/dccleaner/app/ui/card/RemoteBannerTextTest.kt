package com.dccleaner.app.ui.card

import kotlin.test.Test
import kotlin.test.assertEquals

class RemoteBannerTextTest {
    @Test
    fun keepsWordsButLeavesEmojiSequencesWhole() {
        assertEquals("다⁠시 열⁠기", "다시 열기".keepBannerWords())
        // 그림 글자(대리 쌍)·모양 고르기·줄바꿈 사이엔 넣지 않는다.
        assertEquals("📱새⁠판\n안⁠내", "📱새판\n안내".keepBannerWords())
        assertEquals("❤️좋⁠아", "❤️좋아".keepBannerWords())
    }
}

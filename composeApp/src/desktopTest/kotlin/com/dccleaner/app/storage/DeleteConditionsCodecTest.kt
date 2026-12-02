package com.dccleaner.app.storage

import com.dccleaner.app.model.DeleteConditions
import com.dccleaner.app.model.conditionLines
import kotlin.test.Test
import kotlin.test.assertEquals

class DeleteConditionsCodecTest {
    @Test
    fun savedConditionsComeBackAndBrokenValuesFallBackToDefaults() {
        val c = DeleteConditions(minCommentToKeep = "2", commentFilterEnabled = true, postContentRegex = "\"공지\"", deleteNewestFirst = true)
        assertEquals(c, DeleteConditionsCodec.decode(DeleteConditionsCodec.encode(c)))
        assertEquals(DeleteConditions(), DeleteConditionsCodec.decode(null))
        assertEquals(DeleteConditions(), DeleteConditionsCodec.decode("{깨짐"))
        // 예전에 없던 칸은 기본값
        assertEquals(DeleteConditions(commentFilterEnabled = true), DeleteConditionsCodec.decode("""{"commentFilterEnabled":true}"""))
    }

    @Test
    fun dateDirectionRoundTripsAndOldDataMeansOlderThan() {
        val c = DeleteConditions(dateFilterEnabled = true, minPostAgeDaysToDelete = "7", dateRecentOnly = true, otherDateRecentOnly = true)
        assertEquals(c, DeleteConditionsCodec.decode(DeleteConditionsCodec.encode(c)))
        val old = DeleteConditionsCodec.decode("""{"dateFilterEnabled":true,"minPostAgeDaysToDelete":"30","otherDateFilterEnabled":true}""")
        kotlin.test.assertFalse(old.dateRecentOnly)
        kotlin.test.assertFalse(old.otherDateRecentOnly)
        // 종류를 바꿔 고치면 방향도 그 종류 것으로 바뀌고, 초기화는 기본(지난 것만)으로 돌린다.
        assertEquals(false, c.copy(otherDateRecentOnly = false).editing("comment").dateRecentOnly)
        kotlin.test.assertFalse(c.resetFor("posting").dateRecentOnly)
    }

    @Test
    fun conditionLinesSaySentencesWithTheRegexAndDirection() {
        val c = DeleteConditions(
            recommendFilterEnabled = true, minRecommendToKeep = "2", postContentFilterEnabled = true, postContentRegex = "광고|홍보",
            dateFilterEnabled = true, minPostAgeDaysToDelete = "7", dateRecentOnly = true,
            otherDateFilterEnabled = true, otherMinPostAgeDaysToDelete = "30", myPostFilterEnabled = true
        )
        assertEquals(
            listOf("추천 2개 미만인 글만 지워요", "제목이 정규식과 맞는 글만 지워요 · ‘광고|홍보’", "최근 7일 안에 쓴 글만 지워요"),
            c.conditionLines("posting", deleteQuestionPosts = false)
        )
        assertEquals(listOf("내 글에 단 댓글만 지워요", "작성 후 30일 지난 댓글만 지워요"), c.conditionLines("comment", deleteQuestionPosts = false))
        assertEquals(emptyList<String>(), DeleteConditions().conditionLines("posting", deleteQuestionPosts = false))
    }

    @Test
    fun negateRoundTripsSaysItsSentenceAndOldDataMeansMatching() {
        val c = DeleteConditions(
            postContentFilterEnabled = true, postContentRegex = "공지", postContentRegexNegate = true,
            commentContentFilterEnabled = true, commentContentRegex = "ㅋ+", commentContentRegexNegate = true
        )
        assertEquals(c, DeleteConditionsCodec.decode(DeleteConditionsCodec.encode(c)))
        val old = DeleteConditionsCodec.decode("""{"postContentFilterEnabled":true,"postContentRegex":"공지","commentContentFilterEnabled":true}""")
        kotlin.test.assertFalse(old.postContentRegexNegate)
        kotlin.test.assertFalse(old.commentContentRegexNegate)
        assertEquals(listOf("제목이 정규식과 맞지\u00A0않는 글만 지워요 · ‘공지’"), c.conditionLines("posting", deleteQuestionPosts = false))
        assertEquals(listOf("내용이 정규식과 맞지\u00A0않는 댓글만 지워요 · ‘ㅋ+’"), c.conditionLines("comment", deleteQuestionPosts = false))
        // 초기화는 그 시트의 방향만 기본(맞는 것만)으로 돌린다.
        kotlin.test.assertFalse(c.resetFor("posting").postContentRegexNegate)
        kotlin.test.assertTrue(c.resetFor("posting").commentContentRegexNegate)
        kotlin.test.assertFalse(c.resetFor("comment").commentContentRegexNegate)
    }
}

class DeleteConditionsResetTest {
    @Test
    fun resetClearsOnlyThatSheetPlusSharedOptions() {
        val c = DeleteConditions(commentFilterEnabled = true, minCommentToKeep = "2", dcconOnlyFilterEnabled = true, deleteNewestFirst = true)
        assertEquals(DeleteConditions(dcconOnlyFilterEnabled = true), c.resetFor("posting"))
        assertEquals(DeleteConditions(commentFilterEnabled = true, minCommentToKeep = "2"), c.resetFor("comment"))
        kotlin.test.assertTrue(c.hasAnyFor("posting"))
        kotlin.test.assertFalse(DeleteConditions(dcconOnlyFilterEnabled = true).hasAnyFor("posting"))
        // 꺼진 조건에 값만 남은 건 켜진 조건이 아니다.
        kotlin.test.assertFalse(DeleteConditions(minRecommendToKeep = "5").hasAnyFor("posting"))
    }
}

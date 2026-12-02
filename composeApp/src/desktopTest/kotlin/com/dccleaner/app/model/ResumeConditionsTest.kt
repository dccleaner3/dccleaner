package com.dccleaner.app.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 이어할 작업 카드의 조건 줄과 "지금 화면 조건과 다르면 묻기" 판정. */
class ResumeConditionsTest {
    private fun task(type: String = "posting") = DeleteTaskProgress(
        loginId = "u", deleteType = type, selectedGalleries = listOf("g"), galleryMap = mapOf("g" to "갤")
    )

    @Test
    fun noConditionsMatchesDefaultScreen() {
        assertEquals("조건 없이 모두 지워요" to 0, task().savedConditionSummary())
        assertFalse(task().conditionsDifferFrom(DeleteConditions(), false))
        assertFalse(task("comment").conditionsDifferFrom(DeleteConditions(), false))
    }

    @Test
    fun savedConditionDiffersFromEmptyScreen() {
        val t = task().copy(commentFilterEnabled = true, minCommentToKeep = 2)
        assertEquals("댓글 2개 미만인 글만 지워요" to 0, t.savedConditionSummary())
        assertTrue(t.conditionsDifferFrom(DeleteConditions(), false))
        // 화면에 조건을 걸었는데 옛 작업엔 없으면 남기려던 글이 지워질 수 있어 묻는다.
        assertTrue(task().conditionsDifferFrom(DeleteConditions(commentFilterEnabled = true, minCommentToKeep = "2"), false))
    }

    @Test
    fun sameConditionReadsScreenNumbersLikeStart() {
        val t = task().copy(commentFilterEnabled = true, minCommentToKeep = 2)
        assertFalse(t.conditionsDifferFrom(DeleteConditions(commentFilterEnabled = true, minCommentToKeep = "2"), false))
        assertFalse(t.conditionsDifferFrom(DeleteConditions(commentFilterEnabled = true, minCommentToKeep = "02"), false))
        // 빈 칸은 시작할 때 1로 쓴다.
        val one = task().copy(commentFilterEnabled = true, minCommentToKeep = 1)
        assertFalse(one.conditionsDifferFrom(DeleteConditions(commentFilterEnabled = true, minCommentToKeep = ""), false))
        assertTrue(one.conditionsDifferFrom(DeleteConditions(commentFilterEnabled = true, minCommentToKeep = "3"), false))
    }

    @Test
    fun offConditionsAndOtherTypeConditionsAreIgnored() {
        // 꺼진 조건에 남은 값은 보지 않는다.
        assertFalse(task().conditionsDifferFrom(DeleteConditions(minRecommendToKeep = "9"), false))
        // 댓글 작업은 글 조건(추천·삭제 제한 말머리)을 쓰지 않는다.
        assertFalse(task("comment").conditionsDifferFrom(DeleteConditions(recommendFilterEnabled = true, minRecommendToKeep = "3"), true))
        assertTrue(task("comment").conditionsDifferFrom(DeleteConditions(myPostFilterEnabled = true), false))
    }

    @Test
    fun regexDirectionDateAndRestrictedPostsCount() {
        val regex = task().copy(postContentFilterEnabled = true, postContentRegex = "광고")
        val screen = DeleteConditions(postContentFilterEnabled = true, postContentRegex = "광고")
        assertFalse(regex.conditionsDifferFrom(screen, false))
        assertTrue(regex.conditionsDifferFrom(screen.copy(postContentRegexNegate = true), false))
        assertTrue(regex.conditionsDifferFrom(screen.copy(postContentRegex = "홍보"), false))

        val date = task().copy(dateFilterEnabled = true, minPostAgeDaysToDelete = 7, dateRecentOnly = true)
        assertFalse(date.conditionsDifferFrom(DeleteConditions(dateFilterEnabled = true, minPostAgeDaysToDelete = "7", dateRecentOnly = true), false))
        assertTrue(date.conditionsDifferFrom(DeleteConditions(dateFilterEnabled = true, minPostAgeDaysToDelete = "7"), false))

        assertTrue(task().copy(deleteQuestionPosts = true).conditionsDifferFrom(DeleteConditions(), false))
        assertFalse(task().copy(deleteQuestionPosts = true).conditionsDifferFrom(DeleteConditions(), true))
    }

    @Test
    fun bothPhasesCompareEachTypeWithItsOwnDate() {
        // 댓글 먼저, 다음 단계 글. 두 번째 단계도 첫 단계 조건을 그대로 가진다(엔진 startDeletion과 같게).
        val first = task("comment").copy(recommendFilterEnabled = true, minRecommendToKeep = 3, dateFilterEnabled = true, minPostAgeDaysToDelete = 5)
        val t = first.copy(followUp = first.copy(deleteType = "posting", dateFilterEnabled = false, minPostAgeDaysToDelete = -1).normalizedForExecution())
            .normalizedForExecution()
        assertEquals("작성 후 5일 지난 댓글만 지워요" to 1, t.savedConditionSummary())
        val sameOnScreen = DeleteConditions(
            recommendFilterEnabled = true, minRecommendToKeep = "3",
            dateFilterEnabled = true, minPostAgeDaysToDelete = "5", editedType = "comment"
        )
        assertFalse(t.conditionsDifferFrom(sameOnScreen, false))
        // 화면에서 글 쪽에만 작성일을 걸면 두 번째 단계가 달라진다.
        assertTrue(t.conditionsDifferFrom(sameOnScreen.copy(otherDateFilterEnabled = true), false))
    }

    @Test
    fun oldRecordsWithValuesButSwitchOffStillCount() {
        // 예전 기록은 스위치 없이 값만 있어도 엔진이 조건으로 쓴다.
        assertTrue(task().copy(minRecommendToKeep = 3).conditionsDifferFrom(DeleteConditions(), false))
        assertTrue(task().copy(postContentRegex = "광고").conditionsDifferFrom(DeleteConditions(), false))
    }

    @Test
    fun commentTaskComparesWithScreensOtherTypeDate() {
        val t = task("comment").copy(dateFilterEnabled = true, minPostAgeDaysToDelete = 5)
        val screen = DeleteConditions(editedType = "posting", otherDateFilterEnabled = true, otherMinPostAgeDaysToDelete = "")
        assertFalse(t.conditionsDifferFrom(screen, false))  // 빈 일수 칸은 5
        assertTrue(t.conditionsDifferFrom(screen.copy(otherDateRecentOnly = true), false))
    }

    @Test
    fun restrictedPostsSwitchOnlyMattersForThePostingFollowUp() {
        val first = task("comment").copy(deleteQuestionPosts = true)
        val t = first.copy(followUp = first.copy(deleteType = "posting").normalizedForExecution()).normalizedForExecution()
        assertTrue(t.conditionsDifferFrom(DeleteConditions(), false))
        assertFalse(t.conditionsDifferFrom(DeleteConditions(), true))
    }

    @Test
    fun numbersOnlyJobsHaveNoConditions() {
        val retry = DeleteRunResult("u", DeleteItemCounts(), DeleteFailures(postNumbers = listOf("1"))).retryTask("")!!
        assertEquals("못 지운 것만 다시 지워요" to 0, retry.savedConditionSummary())
        assertFalse(retry.conditionsDifferFrom(DeleteConditions(commentFilterEnabled = true), false))
        val restricted = task().copy(deleteQuestionPosts = true, restrictedPostNumbers = listOf("1"))
        assertEquals("삭제 제한 말머리 글만 지워요" to 0, restricted.savedConditionSummary())
        assertFalse(restricted.conditionsDifferFrom(DeleteConditions(), false))
    }
}

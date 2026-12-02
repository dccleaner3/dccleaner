package com.dccleaner.app.runtime

import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RestrictedPostDecisionsTest {
    @Test
    fun answersApplyPerGalleryUntilAskedNotToAskAgain() {
        val d = RestrictedPostDecisions()
        d.record("a", "에이", "1")
        d.record("b", "비", "2")
        assertEquals(listOf("a", "b"), d.pending.value.map { it.key })
        assertFalse(d.allows("a"))

        d.answer("a", delete = true)
        assertTrue(d.allows("a"))
        assertFalse(d.allows("b"))
        assertEquals(listOf("b"), d.pending.value.map { it.key })
        assertEquals(listOf("1"), d.takeRetries())
        assertEquals(emptyList(), d.takeRetries())

        // 삭제로 답한 뒤 늦게 돌아온 건너뜀은 다시 지울 몫이다.
        d.record("a", "에이", "3")
        assertEquals(listOf("3"), d.takeRetries())

        // 다시 묻지 않기는 아직 답하지 않은 갤러리에만 적용한다. 이미 삭제로 답한 a는 그대로다.
        d.answer(RESTRICTED_ALL_GALLERIES, delete = false)
        assertTrue(d.allows("a"))
        assertFalse(d.allows("c"))
        assertTrue(d.pending.value.isEmpty())
        d.record("c", "씨", "4")
        assertTrue(d.pending.value.isEmpty())
        assertEquals(emptyList(), d.takeRetries())
    }

    @Test
    fun forgetRemovesOnlyNumbersTakenByFollowUpJob() {
        val d = RestrictedPostDecisions()
        d.record("a", "에이", "1")
        d.record("a", "에이", "2")
        d.record("b", "비", "3")
        d.forget(listOf("1", "2"))
        assertEquals(listOf("b"), d.pending.value.map { it.key })
        assertEquals(listOf("3"), d.pending.value.single().postNumbers)
    }

    @Test
    fun sameTaskKeepsAnswersAndUndoneDeletesAreAskedAgain() {
        val d = RestrictedPostDecisions()
        d.claim("job1", keep = false)
        d.record("a", "에이", "1")
        d.answer("a", delete = true)
        d.claim("job1", keep = false) // 같은 작업 이어하기
        assertTrue(d.allows("a"))
        d.reopenUndone() // 끝났는데 못 지움 → 다시 묻는다
        assertEquals(listOf("a"), d.pending.value.map { it.key })
        d.claim("job2", keep = false) // 다른 작업
        assertTrue(d.pending.value.isEmpty())
        assertFalse(d.allows("a"))
    }

    @Test
    fun restoreBringsBackSavedQuestionsOnlyWhenEmpty() {
        val d = RestrictedPostDecisions()
        d.restore(listOf(com.dccleaner.app.model.RestrictedGallery("a", "에이", listOf("1", "2"))))
        assertEquals(listOf("1", "2"), d.pending.value.single().postNumbers)
        d.restore(listOf(com.dccleaner.app.model.RestrictedGallery("b", "비", listOf("3"))))
        assertEquals(listOf("a"), d.pending.value.map { it.key })
    }

    @Test
    fun nextPhaseKeepsAnswersAcrossItsOwnResume() {
        val d = RestrictedPostDecisions()
        d.claim("phase1", keep = false)
        d.record("a", "에이", "1")
        d.answer("a", delete = true)
        d.claim("phase2", keep = true) // 다음 단계로 넘어감
        d.claim("phase2", keep = false) // 다음 단계 이어하기
        assertTrue(d.allows("a"))
        assertEquals(listOf("1"), d.takeRetries())
    }
}

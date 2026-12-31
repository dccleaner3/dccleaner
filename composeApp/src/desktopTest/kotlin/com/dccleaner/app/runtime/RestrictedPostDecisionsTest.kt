package com.dccleaner.app.runtime

import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.model.RestrictedSnapshot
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
        d.claim("job1", keep = false, "me")
        d.record("a", "에이", "1")
        d.answer("a", delete = true)
        d.claim("job1", keep = false, "me") // 같은 작업 이어하기
        assertTrue(d.allows("a"))
        d.reopenUndone() // 끝났는데 못 지움 → 다시 묻는다
        assertEquals(listOf("a"), d.pending.value.map { it.key })
        d.claim("job2", keep = false, "me") // 다른 작업
        assertTrue(d.pending.value.isEmpty())
        assertFalse(d.allows("a"))
    }

    /** "이 갤러리는 삭제" + "모든 갤러리 건너뛰기"로 답하고 못 지운 채 끝나면, 삭제로 답한 갤러리만 다시 묻는다. */
    @Test
    fun undoneDeleteIsAskedAgainEvenAfterSkipAll() {
        val d = RestrictedPostDecisions()
        d.record("a", "에이", "1")
        d.record("b", "비", "2")
        d.answer("a", delete = true)
        d.answer(RESTRICTED_ALL_GALLERIES, delete = false)
        assertTrue(d.pending.value.isEmpty())
        d.reopenUndone()
        assertEquals(listOf("a"), d.pending.value.map { it.key })
        assertFalse(d.allows("a"))
        assertFalse(d.allows("b"))
    }

    @Test
    fun restoreBringsBackSavedQuestionsOnlyWhenEmpty() {
        val d = RestrictedPostDecisions()
        d.restore(RestrictedSnapshot(galleries = listOf(RestrictedGallery("a", "에이", listOf("1", "2"))), loginId = "me"))
        assertEquals(listOf("1", "2"), d.pending.value.single().postNumbers)
        d.restore(RestrictedSnapshot(galleries = listOf(RestrictedGallery("b", "비", listOf("3"))), loginId = "me"))
        assertEquals(listOf("a"), d.pending.value.map { it.key })
    }

    /** 서비스가 죽은 뒤 되살린 질문은 같은 작업을 이어해도 남고, "삭제"로 답한 갤러리의 저장분·답도 돌아온다. */
    @Test
    fun savedSnapshotSurvivesResumeOfTheSameTask() {
        val before = RestrictedPostDecisions()
        before.claim("job1", keep = false, "me")
        before.record("a", "에이", "1")
        before.record("b", "비", "2")
        before.answer("b", delete = true)
        val stored = encodeRestrictedSnapshot(before.snapshot.value)

        val after = RestrictedPostDecisions()
        after.restore(decodeRestrictedSnapshot(stored)!!)
        after.claim("job1", keep = false, "me") // 같은 작업 이어하기
        assertEquals(listOf("a"), after.pending.value.map { it.key })
        assertTrue(after.allows("b"))
        assertEquals(listOf("2"), after.takeRetries())

        // 다른 작업을 시작하면 예전처럼 비운다.
        after.claim("job2", keep = false, "me")
        assertTrue(after.pending.value.isEmpty())
        assertFalse(after.allows("b"))
    }

    /** 예전 저장 형식(답을 기다리는 갤러리 목록만)도 읽는다. 작업 id가 없어 이어하기 때 비우는 것은 예전과 같다. */
    @Test
    fun oldStoredFormatStillReads() {
        val old = decodeRestrictedSnapshot("""[{"key":"a","name":"에이","postNumbers":["1","2"]},{"key":"","name":"x","postNumbers":["3"]}]""")!!
        assertEquals(RestrictedSnapshot(galleries = listOf(RestrictedGallery("a", "에이", listOf("1", "2")))), old)
        assertEquals(null, decodeRestrictedSnapshot("not json"))
        val missing = decodeRestrictedSnapshot("""{"owner":"job1"}""")!!
        assertEquals(RestrictedSnapshot(owner = "job1"), missing)
    }

    @Test
    fun nextPhaseKeepsAnswersAcrossItsOwnResume() {
        val d = RestrictedPostDecisions()
        d.claim("phase1", keep = false, "me")
        d.record("a", "에이", "1")
        d.answer("a", delete = true)
        d.claim("phase2", keep = true, "me") // 다음 단계로 넘어감
        d.claim("phase2", keep = false, "me") // 다음 단계 이어하기
        assertTrue(d.allows("a"))
        assertEquals(listOf("1"), d.takeRetries())
    }

    /** 질문에는 계정이 붙는다. 계정 없는 예전 저장분은 되살리지 않고, 다른 계정의 작업이 시작되면 이어 쓰는 작업이어도 비운다. */
    @Test
    fun questionsBelongToTheAccountTheyCameFrom() {
        val legacy = RestrictedPostDecisions()
        legacy.restore(RestrictedSnapshot(galleries = listOf(RestrictedGallery("a", "에이", listOf("1")))))
        assertTrue(legacy.pending.value.isEmpty())

        val d = RestrictedPostDecisions()
        d.claim("job1", keep = false, "alice")
        d.record("a", "에이", "1")
        d.answer("a", delete = true)
        val back = RestrictedPostDecisions().apply { restore(decodeRestrictedSnapshot(encodeRestrictedSnapshot(d.snapshot.value))!!) }
        assertTrue(back.belongsTo("ALICE"))
        assertFalse(back.belongsTo("bob"))
        assertFalse(back.belongsTo(null))
        back.claim("retry-of-bob", keep = true, "bob")
        assertFalse(back.allows("a"))
        assertTrue(back.takeRetries().isEmpty())
    }
}

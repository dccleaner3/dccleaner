package com.dccleaner.app.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class DeleteTaskStartValidatorTest {
    @Test
    fun selectedGalleryMapSkipsGalleriesMissingFromTheList() {
        // 새로고침으로 목록에서 빠진 갤러리가 선택에 남아 있어도 화면 그리기가 죽지 않아야 한다.
        val list = mapOf("a" to "A갤", "b" to "B갤")
        assertEquals(mapOf("a" to "A갤"), DeleteTaskStartValidator.selectedGalleryMap(listOf("a", "gone"), list))
        // 시작은 hasCompleteGalleryMap이 막는다.
        assertFalse(DeleteTaskStartValidator.hasCompleteGalleryMap(listOf("a", "gone"), list))
    }

    @Test
    fun oneFailedRefreshDoesNotWidenTheSelectionToAll() {
        val abc = mapOf("a" to "A갤", "b" to "B갤", "c" to "C갤")
        // A만 골랐는데 새로고침 한 번이 실패해 빈 목록이 왔다: 선택은 비지만 A를 기억한다.
        val failed = DeleteTaskStartValidator.refreshSelection(listOf("a"), null, listWasEmpty = false, galleryMap = emptyMap())
        assertEquals(SelectionRefresh(emptyList(), listOf("a")), failed)
        // 한 번 더 실패해도 기억은 그대로다.
        val failedAgain = DeleteTaskStartValidator.refreshSelection(failed.selection, failed.remembered, listWasEmpty = true, galleryMap = emptyMap())
        assertEquals(listOf("a"), failedAgain.remembered)
        // 다음 새로고침이 성공하면 전체가 아니라 A만 되살린다.
        val back = DeleteTaskStartValidator.refreshSelection(failedAgain.selection, failedAgain.remembered, listWasEmpty = true, galleryMap = abc)
        assertEquals(SelectionRefresh(listOf("a"), null), back)
    }

    @Test
    fun restoredSelectionKeepsOnlyGalleriesStillInTheList() {
        val failed = DeleteTaskStartValidator.refreshSelection(listOf("a", "b"), null, listWasEmpty = false, galleryMap = emptyMap())
        val back = DeleteTaskStartValidator.refreshSelection(failed.selection, failed.remembered, listWasEmpty = true, galleryMap = mapOf("b" to "B갤", "c" to "C갤"))
        assertEquals(listOf("b"), back.selection)
    }

    @Test
    fun emptySelectionBeforeFailureStaysEmpty() {
        // 일부러 아무것도 안 골랐으면 목록이 돌아와도 비운 채로 둔다.
        val failed = DeleteTaskStartValidator.refreshSelection(emptyList(), null, listWasEmpty = false, galleryMap = emptyMap())
        assertEquals(emptyList(), failed.remembered)
        val back = DeleteTaskStartValidator.refreshSelection(failed.selection, failed.remembered, listWasEmpty = true, galleryMap = mapOf("a" to "A갤"))
        assertEquals(emptyList(), back.selection)
    }

    @Test
    fun firstLoadAfterLoginFailureSelectsAll() {
        // 로그인 때 목록을 못 받았으면(기억한 선택 없음) 로그인처럼 모두 고른다.
        val list = mapOf("a" to "A갤", "b" to "B갤")
        assertEquals(SelectionRefresh(listOf("a", "b"), null),
            DeleteTaskStartValidator.refreshSelection(emptyList(), null, listWasEmpty = true, galleryMap = list))
        // 목록이 계속 비어 있으면 기억할 것도 없다.
        assertEquals(SelectionRefresh(emptyList(), null),
            DeleteTaskStartValidator.refreshSelection(emptyList(), null, listWasEmpty = true, galleryMap = emptyMap()))
    }

    @Test
    fun normalRefreshKeepsAvailableSelection() {
        val list = mapOf("a" to "A갤", "c" to "C갤")
        assertEquals(SelectionRefresh(listOf("a"), null),
            DeleteTaskStartValidator.refreshSelection(listOf("a", "b"), null, listWasEmpty = false, galleryMap = list))
    }
}

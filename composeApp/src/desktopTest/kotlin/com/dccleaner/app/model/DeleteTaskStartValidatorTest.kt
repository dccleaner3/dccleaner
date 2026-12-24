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
    fun selectAllStaysAllAfterEverythingWasDeleted() {
        // 전체로 두고 다 지워 목록이 비었다가, 새 갤러리 C에 글을 썼다.
        val emptied = DeleteTaskStartValidator.refreshSelection(listOf("a", "b"), null, listWasEmpty = false,
            galleryMap = emptyMap(), previous = listOf("a", "b"))
        assertEquals(SelectionRefresh(emptyList(), null), emptied)
        val back = DeleteTaskStartValidator.refreshSelection(emptied.selection, emptied.remembered, listWasEmpty = true,
            galleryMap = mapOf("a" to "A갤", "c" to "C갤"))
        assertEquals(listOf("a", "c"), back.selection)
        // 일부만 골랐으면 그대로 기억한다.
        assertEquals(listOf("a"), DeleteTaskStartValidator.refreshSelection(listOf("a"), null, listWasEmpty = false,
            galleryMap = emptyMap(), previous = listOf("a", "b")).remembered)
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

    @Test
    fun selectAllStaysAllWhenANewGalleryAppears() {
        // 전체를 고른 채 새 갤러리 c가 생기면 c도 고른다(고정 목록으로 굳어 저장되지 않게).
        val list = mapOf("a" to "A갤", "b" to "B갤", "c" to "C갤")
        val refreshed = DeleteTaskStartValidator.refreshSelection(listOf("a", "b"), null, listWasEmpty = false,
            galleryMap = list, previous = listOf("a", "b"))
        assertEquals(listOf("a", "b", "c"), refreshed.selection)
        assertEquals(null, DeleteTaskStartValidator.selectionToSave(refreshed.selection, list))
        // 일부만 골랐으면 새 갤러리는 고르지 않는다.
        assertEquals(listOf("a"), DeleteTaskStartValidator.refreshSelection(listOf("a"), null, listWasEmpty = false,
            galleryMap = list, previous = listOf("a", "b")).selection)
    }

    @Test
    fun savedSelectionIsRestoredOnlyForGalleriesStillListed() {
        val list = mapOf("a" to "A갤", "b" to "B갤", "c" to "C갤")
        // 저장분이 없으면 로그인처럼 모두.
        assertEquals(listOf("a", "b", "c"), DeleteTaskStartValidator.initialSelection(null, list))
        // 저장분 ∩ 지금 목록. 다 지워 목록에서 빠진 갤러리는 뺀다.
        assertEquals(listOf("a", "c"), DeleteTaskStartValidator.initialSelection(listOf("a", "gone", "c"), list))
        // 저장한 갤러리가 모두 빠졌으면 빈 선택(전체로 넓히지 않는다).
        assertEquals(emptyList(), DeleteTaskStartValidator.initialSelection(listOf("gone"), list))
        // 로그인 때 목록을 못 받아 비었다가 돌아와도 저장분을 쓴다.
        assertEquals(SelectionRefresh(listOf("b"), null),
            DeleteTaskStartValidator.refreshSelection(emptyList(), null, listWasEmpty = true, galleryMap = list, saved = listOf("b")))
    }

    @Test
    fun selectingEveryGalleryIsNotSavedSoNewGalleriesAreIncludedNextTime() {
        val list = mapOf("a" to "A갤", "b" to "B갤")
        assertEquals(null, DeleteTaskStartValidator.selectionToSave(listOf("b", "a"), list))
        assertEquals(listOf("a"), DeleteTaskStartValidator.selectionToSave(listOf("a"), list))
        assertEquals(emptyList(), DeleteTaskStartValidator.selectionToSave(emptyList(), list))
    }

    /** 글+댓글에서 한쪽에 쓴 게 없으면(목록이 비고 내 정보도 0개) 그 종류를 빼고 시작한다. 모르면 빼지 않는다. */
    @Test
    fun bothKindsDropTheKindWithNothingWritten() {
        val lists = mapOf("posting" to mapOf("a" to "A갤"), "comment" to emptyMap<String, String>())
        val noComments = UserInfo("닉", "12", "0")
        val both = listOf("comment", "posting")
        assertEquals(listOf("posting"), DeleteTaskStartValidator.typesToDelete(both, lists::getValue, noComments))
        // 댓글 수가 0이 아니면 목록을 못 받은 것일 수 있다: 빼지 않는다.
        assertEquals(both, DeleteTaskStartValidator.typesToDelete(both, lists::getValue, UserInfo("닉", "12", "3")))
        // 수를 모르면(못 읽음) 빼지 않는다.
        assertEquals(both, DeleteTaskStartValidator.typesToDelete(both, lists::getValue, UserInfo("", "", "")))
        assertEquals(both, DeleteTaskStartValidator.typesToDelete(both, lists::getValue, null))
        // 하나만 고른 작업은 그대로, 둘 다 비면 그대로(고르라는 안내).
        assertEquals(listOf("comment"), DeleteTaskStartValidator.typesToDelete(listOf("comment"), lists::getValue, noComments))
        assertEquals(both, DeleteTaskStartValidator.typesToDelete(both, { emptyMap() }, UserInfo("닉", "0", "0")))
    }
}

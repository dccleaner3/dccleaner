package com.dccleaner.app.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 이어하기가 삭제 시작 창을 거칠 때: 화면에 넣을 저장된 조건과, 시작을 눌렀을 때 이어 갈지(새로 시작할지) 판정. */
class ResumeStartDialogTest {
    private fun task(type: String = "posting", galleries: List<String> = listOf("g")) = DeleteTaskProgress(
        loginId = "u", deleteType = type, selectedGalleries = galleries, galleryMap = galleries.associateWith { "갤" }
    )

    @Test
    fun numbersOnlyTasksResumeWithoutDialog() {
        assertTrue(task(galleries = listOf(RETRY_FAILED_GALLERY)).resumesWithoutStartDialog())
        assertTrue(task().copy(restrictedPostNumbers = listOf("1")).resumesWithoutStartDialog())
        assertTrue(task().copy(retryPostNumbers = listOf("1")).resumesWithoutStartDialog())
        assertFalse(task().resumesWithoutStartDialog())
    }

    @Test
    fun prefilledScreenMatchesSavedConditions() {
        val screen = DeleteConditions(recommendFilterEnabled = true, minRecommendToKeep = "9", myPostFilterEnabled = true,
            postContentFilterEnabled = true, postContentRegex = "화면", dateFilterEnabled = true, minPostAgeDaysToDelete = "3")
        val saved = task().copy(commentFilterEnabled = true, minCommentToKeep = 2, viewFilterEnabled = true, minViewToKeep = 50,
            dateFilterEnabled = true, minPostAgeDaysToDelete = 7, dateRecentOnly = true, deleteQuestionPosts = true)
        assertTrue(saved.conditionsDifferFrom(screen, false))
        val filled = screen.withSavedTask(saved)
        assertFalse(saved.conditionsDifferFrom(filled, saved.savedDeleteQuestionPosts()!!))
        assertEquals("posting", filled.editedType)
        // 작업에 없는 댓글 조건은 화면 값 그대로, 꺼진 글 조건은 숫자·정규식 칸만 남는다.
        assertTrue(filled.myPostFilterEnabled)
        assertFalse(filled.recommendFilterEnabled)
        assertEquals("9", filled.minRecommendToKeep)
        assertFalse(filled.postContentFilterEnabled)
        assertEquals("화면", filled.postContentRegex)
    }

    @Test
    fun bothPhasesFillEachTypeAndOtherDate() {
        val saved = task("comment").copy(
            myPostFilterEnabled = true, commentContentFilterEnabled = true, commentRegexFilter = "광고", commentContentRegexNegate = true,
            dateFilterEnabled = true, minPostAgeDaysToDelete = 4,
            followUp = task("posting").copy(recommendFilterEnabled = true, minRecommendToKeep = 3, deleteNewestFirst = true,
                dateFilterEnabled = true, minPostAgeDaysToDelete = 10, dateRecentOnly = true)
        )
        // 화면은 게시글을 설정 중이었다(작성일 값이 종류마다 따로라 맞바꿔야 한다).
        val filled = DeleteConditions(editedType = "posting", dateFilterEnabled = false, otherDateFilterEnabled = false).withSavedTask(saved)
        assertEquals("comment", filled.editedType)
        assertEquals("4", filled.minPostAgeDaysToDelete)
        assertTrue(filled.otherDateRecentOnly)
        assertEquals("10", filled.otherMinPostAgeDaysToDelete)
        assertTrue(filled.otherDeleteNewestFirst)
        assertFalse(saved.conditionsDifferFrom(filled, false))
        assertEquals(false, saved.savedDeleteQuestionPosts())
        assertNull(task("comment").savedDeleteQuestionPosts())
    }

    @Test
    fun resumesOnlyWhenDialogShowedTheSavedRun() {
        val saved = task(galleries = listOf("a", "b")).copy(commentFilterEnabled = true, minCommentToKeep = 2)
        val screen = DeleteConditions().withSavedTask(saved)
        val listed = mapOf("posting" to setOf("a", "b"), "comment" to setOf("c"))
        assertTrue(saved.resumableFrom(screen, false, mapOf("posting" to listOf("a", "b")), listed))
        // 창에서 조건·갤러리·종류가 바뀌었으면 이어 가지 않고 창에 보인 조건으로 새로 시작한다.
        assertFalse(saved.resumableFrom(screen.copy(minCommentToKeep = "5"), false, mapOf("posting" to listOf("a", "b")), listed))
        assertFalse(saved.resumableFrom(screen, false, mapOf("posting" to listOf("a")), listed))
        assertFalse(saved.resumableFrom(screen, false, mapOf("posting" to listOf("a", "b"), "comment" to listOf("c")), listed))
        assertFalse(saved.resumableFrom(screen, true, mapOf("posting" to listOf("a", "b")), listed))
    }

    @Test
    fun galleriesGoneFromTheListStillResumeFromSavedProgress() {
        // 이미 다 지워 갤러리 b가 지금 목록에 없다. 저장된 진행에서 이어 가야 한다("갤러리 목록을 불러온 뒤 다시 시도"에 갇히지 않게).
        val saved = task(galleries = listOf("a", "b")).copy(galleryMap = mapOf("a" to "갤A", "b" to "갤B"))
        val screen = DeleteConditions().withSavedTask(saved)
        val listedNow = mapOf("a" to "갤A")
        // 시작 창 검사: 지금 목록만으론 b가 없어 막히지만, 작업에 저장된 정보로는 된다.
        assertFalse(DeleteTaskStartValidator.hasCompleteGalleryMap(listOf("a", "b"), listedNow))
        assertTrue(DeleteTaskStartValidator.hasCompleteGalleryMap(listOf("a", "b"), saved.resumeGalleryMap("posting", listedNow)))
        assertEquals("갤A", saved.resumeGalleryMap("posting", mapOf("a" to "갤A")).getValue("a"))
        assertEquals(emptyMap(), saved.resumeGalleryMap("comment", emptyMap()))
        val listed = mapOf("posting" to setOf("a"))
        // 화면 선택이 저장 그대로든, 목록을 다시 받아 b가 빠졌든 이어 간다.
        assertTrue(saved.resumableFrom(screen, false, mapOf("posting" to listOf("a", "b")), listed))
        assertTrue(saved.resumableFrom(screen, false, mapOf("posting" to listOf("a")), listed))
        // 목록에 있는 갤러리를 뺐거나, 작업에 없는 갤러리를 더했거나, 선택이 비면 이어 가지 않는다(범위를 넓히지 않는다).
        val both = mapOf("posting" to setOf("a", "c"))
        assertFalse(saved.resumableFrom(screen, false, mapOf("posting" to listOf("b")), both))
        assertFalse(saved.resumableFrom(screen, false, mapOf("posting" to listOf("a", "b", "c")), both))
        assertFalse(saved.resumableFrom(screen, false, mapOf("posting" to emptyList()), emptyMap()))
        // 함께 지우기는 단계마다 그 종류 목록으로 본다.
        val combined = saved.copy(followUp = task("comment", listOf("x", "y")))
        val bothScreen = DeleteConditions().withSavedTask(combined)
        assertTrue(combined.resumableFrom(bothScreen, false, mapOf("posting" to listOf("a"), "comment" to listOf("x", "y")),
            mapOf("posting" to setOf("a"), "comment" to setOf("x", "y"))))
        assertFalse(combined.resumableFrom(bothScreen, false, mapOf("posting" to listOf("a"), "comment" to listOf("x")),
            mapOf("posting" to setOf("a"), "comment" to setOf("x", "y"))))
        assertTrue(combined.resumeGalleryMap("comment", emptyMap()).keys == setOf("x", "y"))
    }
}

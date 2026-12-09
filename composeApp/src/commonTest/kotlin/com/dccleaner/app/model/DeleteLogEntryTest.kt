package com.dccleaner.app.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeleteLogEntryTest {
    @Test
    fun currentGalleryProgressReadsOnlyTheNumbers() {
        val log = listOf(
            "[12:00:00] 🚀 국내야구 게시글 삭제 시작",
            "[12:00:01] $DELETE_PROGRESS_LOG_MARKER" + deleteGalleryProgressMessage(deleted = 117, skipped = 3, total = 500)
        )
        assertEquals(120 to 500, log.currentGalleryProgress())
        assertEquals(4 to null, listOf(DELETE_PROGRESS_LOG_MARKER + deleteGalleryProgressMessage(4, 0, null)).currentGalleryProgress())
        // 끝난 갤러리의 진행 줄(표지 없음)은 현재 진행으로 보지 않는다.
        assertNull(listOf("[12:00:02] " + deleteGalleryProgressMessage(120, 0, 120)).currentGalleryProgress())
    }

    @Test
    fun guestbookRunCompletionRecognizesSuccessAndFinalFailure() {
        assertTrue("[12:34:56] ✅ 방명록 가동 기록 작성 완료".isGuestbookRunLogCompletion())
        assertTrue("[12:34:56] ⚠️ 방명록 가동 기록 작성 실패".isGuestbookRunLogCompletion())
    }

    @Test
    fun guestbookRunCompletionIgnoresFailureDetailLog() {
        assertFalse(
            "[12:34:56] ⚠️ 방명록 가동 기록 작성 실패: 네트워크 오류"
                .isGuestbookRunLogCompletion()
        )
    }

    @Test
    fun transientProgressStatusesReplaceTheSingleActiveLine() {
        val initial = listOf(
            "[12:00:00] 🚀 테스트 갤러리 글 삭제 시작",
            "[12:00:01] $DELETE_PROGRESS_LOG_MARKER🗑️ 3/10 (30%)"
        )

        val solving = initial.replaceDeleteProgressLog(
            "[12:00:02] $DELETE_PROGRESS_LOG_MARKER⚠️ 캡챠 감지됨 - 자동 해결 시도 (1/3)"
        )
        val retrying = solving.replaceDeleteProgressLog(
            "[12:00:03] $DELETE_PROGRESS_LOG_MARKER⚠️ 2captcha 실패 - 재시도 중... (1/3)"
        )
        val resumed = retrying.replaceDeleteProgressLog(
            "[12:00:04] $DELETE_PROGRESS_LOG_MARKER🗑️ 4/10 (40%)"
        )

        assertEquals(2, resumed.size)
        assertEquals(1, resumed.count(String::isDeleteProgressLog))
        assertTrue(resumed.none { "자동 해결 시도" in it || "재시도 중" in it })
    }

    @Test
    fun manualCaptchaStatusesAreReplacedAfterResume() {
        val waiting = listOf(
            "[12:00:00] $DELETE_PROGRESS_LOG_MARKER⚠️ 캡챠 감지됨 - 수동 해결 필요"
        )
        val resolving = waiting.replaceDeleteProgressLog(
            "[12:00:01] $DELETE_PROGRESS_LOG_MARKER✅ 캡챠 해결 완료 - 삭제 재개"
        )
        val resumed = resolving.replaceDeleteProgressLog(
            "[12:00:02] $DELETE_PROGRESS_LOG_MARKER🗑️ 5/10 (50%)"
        )

        assertEquals(1, resumed.size)
        assertTrue("수동 해결 필요" !in resumed.single())
        assertTrue("해결 완료" !in resumed.single())
    }

    @Test
    fun completedStatusReplacesAndFinalizesAnActiveStatus() {
        val running = listOf(
            "[12:00:00] $DELETE_PROGRESS_LOG_MARKER📝 방명록 가동 기록 작성 중"
        )
        val completed = running.replaceDeleteProgressLog(
            "[12:00:01] ✅ 방명록 가동 기록 작성 완료"
        )

        assertEquals(1, completed.size)
        assertFalse(completed.single().isDeleteProgressLog())
        assertTrue("작성 중" !in completed.single())
    }

    /** 사용자 2026-12-05: 화면엔 줄 앞 이모지를 그리지 않는다. 줄 종류 판단은 원문으로 그대로 된다. */
    @Test
    fun displayDropsLeadingEmojiButDetectionKeepsWorking() {
        assertEquals("[12:00:00] 국내야구 게시글 삭제 시작", "[12:00:00] 🚀 국내야구 게시글 삭제 시작".deleteLogDisplayText())
        assertEquals("[12:00:01] 140/420 (33%)", ("[12:00:01] $DELETE_PROGRESS_LOG_MARKER" + deleteGalleryProgressMessage(140, 0, 420)).deleteLogDisplayText())
        assertEquals("[12:00:02] 캡챠 감지됨 - 수동 해결 필요", "[12:00:02] ⚠️ 캡챠 감지됨 - 수동 해결 필요".deleteLogDisplayText())
        assertEquals("[12:00:03] 삭제할 이전 가동 기록 없음", "[12:00:03] ℹ️ 삭제할 이전 가동 기록 없음".deleteLogDisplayText())
        assertEquals("사용자에 의해 중단됨", "🛑 사용자에 의해 중단됨".deleteLogDisplayText())
        assertEquals("[12:00:03] 이전 가동 기록 2개 삭제 중", "[12:00:03] 🧹 이전 가동 기록 2개 삭제 중".deleteLogDisplayText())
        // 이모지가 없는 줄·글 가운데 이모지는 그대로.
        assertEquals("[12:00:04] 삭제 진행 중", "[12:00:04] 삭제 진행 중".deleteLogDisplayText())
        assertEquals("[12:00:05] 모든 작업 완료! 🎉", "[12:00:05] 모든 작업 완료! 🎉".deleteLogDisplayText())
        assertTrue("[12:00:00] 🚀 국내야구 게시글 삭제 시작".isDeleteGalleryStartLog())
        assertTrue("[12:00:06] ✅ 국내야구 게시글 삭제 완료 (삭제 5개)".isDeleteGalleryCompletionLog())
        assertTrue("[12:00:02] ⚠️ 캡챠 감지됨 - 수동 해결 필요".isDeleteProblemLog())
        assertTrue("[12:00:07] ❌ 오류: 연결 끊김".isDeleteProblemLog())
        assertFalse("[12:00:06] ✅ 국내야구 게시글 삭제 완료 (삭제 5개)".isDeleteProblemLog())
    }

    private fun live(message: String) = "[12:00:01] $DELETE_PROGRESS_LOG_MARKER$message"

    @Test
    fun listCollectingPagesComeFromTheLiveLineOnly() {
        val log = listOf("[12:00:00] 🚀 국내야구 게시글 삭제 시작", live("📋 국내야구 게시글 목록 수집 중: 12/40 페이지"))
        assertEquals(12 to 40, log.currentListCollectingPages())
        // 같은 진행 줄이 삭제 진행으로 바뀌면 목록 수집은 끝난 것이다.
        assertNull((log + live(deleteGalleryProgressMessage(3, 0, 50))).currentListCollectingPages())
        assertNull(listOf("[12:00:02] 📋 국내야구 게시글 목록 수집 중: 40/40 페이지").currentListCollectingPages())
        assertNull(log.currentGalleryProgress())
    }

    @Test
    fun liveNoteLiftsTwoCaptchaRetriesAndGuestbookToTheStatusLine() {
        assertEquals(DeleteLiveNote("2Captcha가 캡챠를 푸는 중이에요", false), listOf(live("2Captcha 캡챠 해결 중 (1/3)")).deleteLiveNote())
        assertEquals(DeleteLiveNote("2Captcha가 다시 시도해요 (1/3)", true), listOf(live("⚠️ 2captcha 실패 - 재시도 중... (1/3)")).deleteLiveNote())
        assertEquals(DeleteLiveNote("2Captcha가 다시 푸는 중이에요 (2/3)", true), listOf(live("2Captcha 캡챠 해결 중 (2/3)")).deleteLiveNote())
        assertEquals(DeleteLiveNote("방명록에 가동 기록을 남기는 중이에요", false), listOf(live("📝 방명록 가동 기록 작성 중")).deleteLiveNote())
        // 나머지 진행 줄·끝난 줄(표지 없음)·상세 로그는 올리지 않는다.
        assertNull(listOf(live(deleteGalleryProgressMessage(0, 0, null))).deleteLiveNote())
        assertNull(listOf(live("📋 국내야구 게시글 목록 수집 중: 1/4 페이지")).deleteLiveNote())
        assertNull(listOf("[12:00:02] ⚠️ 2captcha 실패 - 재시도 중... (1/3)").deleteLiveNote())
        assertNull(listOf("[12:00:03] ✅ 방명록 가동 기록 작성 완료").deleteLiveNote())
        // 진행 줄 뒤에 붙은 다른 로그가 있어도 진행 줄을 본다.
        assertEquals(true, listOf(live("⚠️ 2captcha 실패 - 재시도 중... (2/3)"), "[12:00:04] 다른 로그").deleteLiveNote()?.warning)
    }
}

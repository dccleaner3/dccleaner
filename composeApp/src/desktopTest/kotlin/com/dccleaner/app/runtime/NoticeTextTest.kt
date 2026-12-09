package com.dccleaner.app.runtime

import com.dccleaner.app.model.DeleteItemCounts
import com.dccleaner.app.model.DeleteTaskState
import kotlin.test.Test
import kotlin.test.assertEquals

class NoticeTextTest {
    @Test fun deleteDoneUsesResultCardNamesAndHidesZeros() {
        assertEquals("지움 1,234개", deleteDoneBody(DeleteItemCounts(deleted = 1234)))
        // skipped에는 못 지움이 들어 있어 남김은 skipped − failed.
        assertEquals("지움 5개 · 남김 2개 · 못 지움 1개", deleteDoneBody(DeleteItemCounts(deleted = 5, skipped = 3, failed = 1)))
        assertEquals("댓글 2개 · 글 3개 지움 · 남김 1개",
            deleteDoneBody(DeleteItemCounts(deleted = 5, skipped = 1), listOf("댓글" to 2, "글" to 3)))
    }

    @Test fun pausedTitles() {
        assertEquals(CAPTCHA_NOTICE_TITLE, pausedNoticeTitle(DeleteTaskState.CAPTCHA_REQUIRED))
        assertEquals("네트워크 오류로 삭제가 멈췄어요", pausedNoticeTitle(DeleteTaskState.NETWORK_ERROR))
        assertEquals("삭제가 멈췄어요", pausedNoticeTitle(DeleteTaskState.INTERRUPTED))
    }

    @Test fun pausedBodySaysHowToContinueWithoutRepeatingTitle() {
        assertEquals(PAUSED_RESUME_HINT, pausedNoticeBody(DeleteTaskState.SERVICE_TIMEOUT, "Android 백그라운드 실행 시간이 다 됐어요."))
        assertEquals(PAUSED_RESUME_HINT, pausedNoticeBody(DeleteTaskState.INTERRUPTED, APP_CLOSED_PAUSE_MESSAGE))
        // 무엇을 확인할지 담은 문구는 그대로.
        val pageFailed = "갤 3페이지를 불러오지 못했어요. 이어서 하면 이 페이지부터 다시 시작해요."
        assertEquals(pageFailed, pausedNoticeBody(DeleteTaskState.NETWORK_ERROR, pageFailed))
    }

    @Test fun splitAtFirstSeparator() {
        assertEquals("충전됐어요" to "12,000개 지울 수 있어요", splitNotice("충전됐어요 · 12,000개 지울 수 있어요"))
        assertEquals("메시지를 확인했어요" to "오픈채팅에서 3,000원을 송금해 주세요.",
            splitNotice("메시지를 확인했어요. 오픈채팅에서 3,000원을 송금해 주세요."))
        assertEquals("충전이 아직 안 끝났어요" to "카톡에 코드 4글자만 보내면 이어져요", splitNotice(com.dccleaner.app.ui.proxy.CHARGE_REMINDER_MESSAGE))
        assertEquals("한 줄" to "", splitNotice("한 줄"))
    }
}

package com.dccleaner.app.runtime

import kotlin.test.Test
import kotlin.test.assertEquals

class GuestbookResultNoticeTest {
    @Test fun doneSaysSentAndStoppedSaysStopped() {
        assertEquals("방명록을 다 보냈어요" to "성공 3명 · 실패 1명", guestbookResultNotice(4, 4, 3, 1, autoStopReason = null))
        assertEquals("방명록 보내기를 멈췄어요" to "성공 1명 · 실패 1명", guestbookResultNotice(2, 4, 1, 1, autoStopReason = null))
        assertEquals("방명록 보내기를 멈췄어요" to "로그인이 풀렸어요 · 성공 0명 · 실패 10명", guestbookResultNotice(10, 20, 0, 10, autoStopReason = GuestbookExecutionRunner.LOGIN_LOST_REASON))
        assertEquals("방명록 보내기를 멈췄어요" to "디시가 오래 막고 있어요 · 성공 0명 · 실패 10명", guestbookResultNotice(10, 20, 0, 10, autoStopReason = GuestbookExecutionRunner.GALLOG_BLOCKED_REASON))
    }
}

package com.dccleaner.app.ui.screen

import com.dccleaner.app.ui.proxy.handOffPartial
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HandOffAndResumeRulesTest {
    @Test
    fun handOffWarnsOnlyWhenTheBalanceIsShortOfThisTasksTargets() {
        // 계정 5만 개를 보여 줘도 이번 작업의 실제 남은 대상이 2천 개고 잔고가 5천 개면 다 지울 수 있다.
        assertFalse(handOffPartial(taskRemaining = 2_000, balance = 5_000))
        assertTrue(handOffPartial(taskRemaining = 6_000, balance = 5_000))
        // 남은 대상을 모르면(번호만 지우는 작업) 다 쓰면 멈춘다고 알린다.
        assertTrue(handOffPartial(taskRemaining = 0, balance = 5_000))
    }

    @Test
    fun resumeRecheckRunsOnlyWhileTheNoticeIsUpInFrontForUpToThirtyMinutes() {
        assertTrue(resumeRecheckActive(noticeShown = true, foreground = true, blockedForMillis = 0))
        assertFalse(resumeRecheckActive(noticeShown = false, foreground = true, blockedForMillis = 0), "창을 닫으면 멈춘다")
        assertFalse(resumeRecheckActive(noticeShown = true, foreground = false, blockedForMillis = 0), "앱이 뒤로 가면 멈춘다")
        assertTrue(resumeRecheckActive(true, true, RESUME_RECHECK_STOP_MILLIS - 1))
        assertFalse(resumeRecheckActive(true, true, RESUME_RECHECK_STOP_MILLIS), "30분 넘게 못 읽으면 다음 누름 때만")
    }
}

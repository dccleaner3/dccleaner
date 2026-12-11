package com.dccleaner.app.ui.screen

import com.dccleaner.app.ui.proxy.handOffPartial
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HandOffRulesTest {
    @Test
    fun handOffWarnsOnlyWhenTheBalanceIsShortOfThisTasksTargets() {
        // 계정 5만 개를 보여 줘도 이번 작업의 실제 남은 대상이 2천 개고 잔고가 5천 개면 다 지울 수 있다.
        assertFalse(handOffPartial(taskRemaining = 2_000, balance = 5_000))
        assertTrue(handOffPartial(taskRemaining = 6_000, balance = 5_000))
        // 남은 대상을 모르면(번호만 지우는 작업) 다 쓰면 멈춘다고 알린다.
        assertTrue(handOffPartial(taskRemaining = 0, balance = 5_000))
    }
}

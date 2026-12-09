package com.dccleaner.app.ui.screen

import com.dccleaner.app.model.DeleteItemCounts
import kotlin.test.Test
import kotlin.test.assertEquals

class SharedDeleteProgressTest {
    private val totals = mapOf("posting" to 300, "comment" to 5000)

    @Test
    fun usesLiveCountsOfTheRunningPhase() {
        // 화면이 굳어도(뒤로 감) 엔진의 지운 수가 늘면 %도 는다.
        assertEquals(0.5f, sharedDeleteProgress(DeleteItemCounts(deleted = 140, skipped = 10), totals, "posting", engine = 0.9f))
        // 함께 지우기가 화면 없이 댓글 단계로 넘어가도 댓글 수로 나눈다.
        assertEquals(0.1f, sharedDeleteProgress(DeleteItemCounts(deleted = 500), totals, "comment", engine = 0.9f))
    }

    @Test
    fun addsBackWhatEarlierRunsDeleted() {
        // 이어 하기: 로그인 때 수(300)에 앞 실행이 지운 100이 빠져 있다.
        assertEquals(0.5f, sharedDeleteProgress(DeleteItemCounts(deleted = 200, deletedThisRun = 100), totals, "posting", engine = 0f))
    }

    @Test
    fun fallsBackToEngineWhenTheTypeIsUnknown() {
        assertEquals(0.4f, sharedDeleteProgress(DeleteItemCounts(deleted = 10), mapOf("posting" to 300), "comment", engine = 0.4f))
        assertEquals(0.4f, sharedDeleteProgress(DeleteItemCounts(deleted = 10), emptyMap(), "posting", engine = 0.4f))
    }

    @Test
    fun staysBelowFullUntilDone() {
        assertEquals(0.99f, sharedDeleteProgress(DeleteItemCounts(deleted = 400), totals, "posting", engine = 0.5f))
    }
}

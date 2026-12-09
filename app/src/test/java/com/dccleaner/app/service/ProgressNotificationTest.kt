package com.dccleaner.app.service

import com.dccleaner.app.ranking.collectAsProgressNotification
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ProgressNotificationTest {
    /** (상태, 값). 상태가 바뀌면 바로, 아니면 2초 간격으로 그린다. */
    @Test fun drawsChangesAtMostEveryTwoSecondsButStateChangesAtOnce() = runTest {
        val drawn = mutableListOf<Pair<Long, String>>()
        flow {
            emit("a" to 1)               // 0ms: 처음이라 바로
            delay(500); emit("a" to 1)   // 500ms: 같은 값은 건너뜀
            delay(500); emit("a" to 2)   // 1000ms: 2초 안이라 기다림
            delay(500); emit("a" to 3)   // 1500ms: 기다리던 값을 덮음 → 2000ms에 마지막 값만
            delay(1_500); emit("b" to 3) // 3000ms: 상태가 바뀌어 바로
            delay(100); emit("b" to 4)   // 3100ms: 흐름이 끝나도 남은 시간 뒤(5000ms) 꼭 그림
        }.collectAsProgressNotification({ it.first }, clock = { testScheduler.currentTime }) {
            drawn += testScheduler.currentTime to "${it.first}${it.second}"
        }
        assertEquals(listOf(0L to "a1", 2_000L to "a3", 3_000L to "b3", 5_000L to "b4"), drawn)
    }

    /** 고정 알림: 상태가 바뀐 그림은 2초 뒤 한 번 더(안드로이드가 연달아 온 갱신을 버려도 끝 상태가 남게). 그새 새 값이 오면 그 값만. */
    @Test fun redrawsStateChangesOnceAfterTheGap() = runTest {
        val drawn = mutableListOf<Pair<Long, String>>()
        flow {
            emit("a" to 1)               // 0ms: 처음이라 바로, 2000ms 다시 그리기 예약
            delay(500); emit("b" to 1)   // 500ms: 상태가 바뀌어 바로(a1 다시 그리기는 취소), 2500ms에 b1 한 번 더
            delay(3_000); emit("b" to 2) // 3500ms: 같은 상태라 간격(2500ms + 2초)을 지켜 4500ms
        }.collectAsProgressNotification({ it.first }, clock = { testScheduler.currentTime }, redrawStateChange = true) {
            drawn += testScheduler.currentTime to "${it.first}${it.second}"
        }
        assertEquals(listOf(0L to "a1", 500L to "b1", 2_500L to "b1", 4_500L to "b2"), drawn)
    }
}

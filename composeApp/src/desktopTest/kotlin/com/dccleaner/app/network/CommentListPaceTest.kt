package com.dccleaner.app.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 원글 댓글 목록 요청: 앱 전체 1초 7개, 막히면 다 같이 쉰다. */
class CommentListPaceTest {
    /** 기다리면 그만큼 시계가 가는 가짜 시계. */
    private class Clock {
        var t = 1_000_000L
        val now = { t }
        val sleep: suspend (Long) -> Unit = { t += it }
    }

    @Test fun neverMoreThanSevenStartsInAnySecond(): Unit = runBlocking {
        val clock = Clock()
        val pace = CommentListPace(now = clock.now, sleep = clock.sleep)
        val starts = (1..50).map { pace.await(); clock.t }
        assertEquals(143L, CommentListPace.GAP_MILLIS)
        starts.zipWithNext { a, b -> assertTrue(b - a >= CommentListPace.GAP_MILLIS, "간격 ${b - a}ms") }
        for (s in starts) assertTrue(starts.count { it in s until s + 1_000 } <= 7, "1초에 7개 넘음")
    }

    @Test fun blockStopsEveryoneUntilPauseEnds(): Unit = runBlocking {
        val clock = Clock()
        val pace = CommentListPace(gapMillis = 100, pauseMillis = 60_000, now = clock.now, sleep = clock.sleep)
        pace.await()
        val blockedAt = clock.t
        pace.blocked()
        pace.await()
        assertEquals(blockedAt + 60_000, clock.t, "막힌 뒤 1분 안에 다시 보냄")
    }

    @Test fun callerWaitingForItsTurnAlsoWaitsOutANewBlock(): Unit = runBlocking {
        val clock = Clock()
        lateinit var pace: CommentListPace
        var blockOnce = true
        // 차례를 기다리는 사이(sleep 중) 다른 일꾼이 막힘을 알린다.
        pace = CommentListPace(gapMillis = 100, pauseMillis = 60_000, now = clock.now, sleep = { ms ->
            clock.t += ms
            if (blockOnce) { blockOnce = false; pace.blocked() }
        })
        pace.await() // 첫 자리는 기다림 없음
        val before = clock.t
        pace.await() // 100ms 기다리는 사이 막힘 → 막힘이 풀릴 때까지 더 기다림
        assertTrue(clock.t >= before + 100 + 60_000, "막힘을 모르고 보냄: ${clock.t - before}ms")
    }

    @Test fun lateWakerDoesNotLetEightOutInOneSecond(): Unit = runBlocking {
        val clock = Clock()
        var late = true
        // 첫 일꾼만 예약보다 100ms 늦게 깬다(가비지 수집 등). 다음 일꾼은 실제로 나간 시각에서 간격을 채워야 한다.
        val pace = CommentListPace(now = clock.now, sleep = { ms -> clock.t += ms + if (late) 100 else 0; late = false })
        pace.await()
        val starts = mutableListOf(clock.t)
        repeat(20) { pace.await(); starts += clock.t }
        starts.zipWithNext { a, b -> assertTrue(b - a >= CommentListPace.GAP_MILLIS, "간격 ${b - a}ms") }
    }

    /** 랭킹 일꾼 50명이 줄을 [maxAheadMillis]치만 잡으므로, 화면에서 부른 요청은 그만큼만 기다린다(실제 시계, 간격 10ms). */
    @Test fun rankingKeepsOnlyAShortQueueSoOthersAreNotPushedBack(): Unit = runBlocking {
        val pace = CommentListPace(gapMillis = 10)
        val ranking = (1..50).map {
            launch(Dispatchers.Default) { while (true) pace.await(maxAheadMillis = 50) }
        }
        delay(200)
        val started = System.nanoTime()
        pace.await()
        val waited = (System.nanoTime() - started) / 1_000_000
        ranking.forEach { it.cancel() }
        // 줄을 다 잡았다면 50 × 10ms = 500ms를 기다린다.
        assertTrue(waited < 250, "랭킹 뒤에 밀림: ${waited}ms")
    }

    @Test fun blockStreakEndsOnSuccess(): Unit = runBlocking {
        val clock = Clock()
        val pace = CommentListPace(now = clock.now, sleep = clock.sleep)
        pace.blocked()
        clock.t += 30 * 60_000
        assertTrue(pace.blockedLongerThan(20 * 60_000))
        assertTrue(!pace.paused())
        pace.cleared()
        assertTrue(!pace.blockedLongerThan(0))
    }
}

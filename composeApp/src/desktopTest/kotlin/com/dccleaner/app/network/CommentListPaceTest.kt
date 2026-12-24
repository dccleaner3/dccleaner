package com.dccleaner.app.network

import com.dccleaner.app.runtime.ResultFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 원글 댓글 목록 요청: 앱 전체가 한 속도를 지키고, 막히면 다 같이 쉬었다가 느리게 이어 간다. */
class CommentListPaceTest {
    /** 기다리면 그만큼 시계가 가는 가짜 시계. */
    private class Clock {
        var t = 1_000_000L
        val now = { t }
        val sleep: suspend (Long) -> Unit = { t += it }
    }

    @Test fun neverFasterThanTheLimit(): Unit = runBlocking {
        val clock = Clock()
        val pace = CommentListPace(now = clock.now, sleep = clock.sleep)
        val starts = (1..200).map { pace.await(); clock.t }
        starts.zipWithNext { a, b -> assertEquals(CommentListPace.GAP_MILLIS, b - a) }
    }

    private suspend fun CommentListPace.recover() = repeat(CommentListPace.RECOVERED_COUNT) { cleared() }

    /** 한계를 더 느리게 준 문(글 목록)은 막힐 때마다 계속 절반: 1초 6 → 3 → 1.5 → 0.75쪽. */
    @Test fun aLowerFloorKeepsHalving(): Unit = runBlocking {
        val clock = Clock()
        val pace = CommentListPace(gapMillis = 167, pauseMillis = 0, now = clock.now, sleep = clock.sleep, wallClock = { 1_000L },
            slowestMillis = 167L * 8, recoveredCount = 10)
        suspend fun gap(): Long { pace.await(); val a = clock.t; pace.await(); return clock.t - a }
        val gaps = (1..5).map { gap().also { repeat(10) { pace.cleared() }; pace.blocked() } }
        assertEquals(listOf(167L, 334L, 668L, 1_336L, 1_336L), gaps)
    }

    /** 막힘 → 절반 속도 → 하루 뒤 원래 속도. 1초 7개 밑으로는 안 내려간다. */
    @Test fun blockHalvesTheRateForADay(): Unit = runBlocking {
        val day = 24 * 60 * 60_000L
        val clock = Clock()
        var wall = 1_000 * day
        val pace = CommentListPace(gapMillis = 20, pauseMillis = 0, now = clock.now, sleep = clock.sleep, wallClock = { wall })
        suspend fun gap(): Long { pace.await(); val a = clock.t; pace.await(); return clock.t - a }
        assertEquals(20, gap())
        pace.blocked(); assertEquals(40, gap())
        pace.recover(); pace.blocked(); assertEquals(80, gap())
        pace.recover(); pace.blocked(); assertEquals(CommentListPace.SLOWEST_GAP_MILLIS, gap())
        pace.recover(); pace.blocked(); assertEquals(CommentListPace.SLOWEST_GAP_MILLIS, gap())
        wall += day - 1; assertEquals(CommentListPace.SLOWEST_GAP_MILLIS, gap())
        wall += 1; assertEquals(20, gap())
        pace.blocked(); assertEquals(40, gap()) // 하루가 지난 뒤의 막힘은 바로 새로 센다
    }

    /** 한 막힘은 몇 분을 가든, 그사이 응답이 새어 들어오거나 랭킹을 새로 시작해도 한 번만 센다. */
    @Test fun oneLongBlockSlowsOnlyOnce(): Unit = runBlocking {
        val clock = Clock()
        var wall = 1_000_000_000_000L
        val pace = CommentListPace(gapMillis = 20, pauseMillis = 0, now = clock.now, sleep = clock.sleep, wallClock = { wall })
        pace.blocked()
        repeat(60) {
            wall += 60_000; clock.t += 60_000
            repeat(50) { pace.cleared() }
            pace.blocked()
            pace.restartBlockClock()
            pace.blocked()
        }
        pace.await(); val a = clock.t; pace.await()
        assertEquals(40, clock.t - a)
    }

    /** 막힌 동안엔 하나만 물어보고, 답이 오면 나머지가 바로 이어 간다. */
    @Test fun onlyOneAsksWhileBlocked(): Unit = runBlocking {
        val clock = Clock()
        val pace = CommentListPace(gapMillis = 20, pauseMillis = 60_000, now = clock.now, sleep = clock.sleep)
        pace.blocked()
        pace.await()
        val asked = clock.t
        pace.await() // 물으러 간 하나가 답 없이 사라지면(취소·통신 실패) 1분 뒤 다음 사람이 묻는다
        assertEquals(asked + 60_000, clock.t)
        pace.cleared()
        val open = clock.t
        pace.await()
        assertTrue(clock.t - open <= 40, "풀렸는데 더 기다림: ${clock.t - open}ms")
    }

    /** 서버가 잰 속도를 그대로 쓴다. 이 기기가 막혀 늦춘 것은 배수라, 서버 값이 바뀌면 그 값의 절반이 된다. */
    @Test fun serverRateIsUsedAsIs(): Unit = runBlocking {
        val clock = Clock()
        val pace = CommentListPace(pauseMillis = 0, now = clock.now, sleep = clock.sleep, wallClock = { 1_000_000_000_000L })
        suspend fun gap(): Long { pace.await(); val a = clock.t; pace.await(); return clock.t - a }
        pace.limitTo(20); assertEquals(50, gap())
        pace.limitTo(240); assertEquals(5, gap())
        pace.limitTo(4); assertEquals(250, gap())
        pace.limitTo(50); pace.blocked(); assertEquals(40, gap())
        pace.limitTo(100); assertEquals(20, gap())
        pace.limitTo(4); assertEquals(500, gap())
        pace.recover(); pace.blocked(); assertEquals(500, gap()) // 절반까지만
        // 빠른 값에서 여러 번 막힌 배수가 느린 값에 곱해져도 절반보다 느려지지 않는다.
        pace.limitTo(250); repeat(5) { pace.recover(); pace.blocked() }
        pace.limitTo(7); assertEquals(286, gap())
        pace.limitTo(40); assertEquals(CommentListPace.SLOWEST_GAP_MILLIS, gap())
        for ((text, expected) in listOf("48" to 48, " 48\n" to 48, "null" to null, "0" to null, "" to null, "{}" to null))
            assertEquals(expected, com.dccleaner.app.remote.parseCommentListPace(text))
    }

    @Test fun slowedRateSurvivesARestart(): Unit = runBlocking {
        val saved = ResultFiles.dir
        ResultFiles.dir = Files.createTempDirectory("pace").toFile()
        try {
            val clock = Clock()
            var wall = 1_000_000_000_000L
            fun start() = CommentListPace(gapMillis = 20, pauseMillis = 0, now = clock.now, sleep = clock.sleep, wallClock = { wall }, file = "pace.txt")
            suspend fun gap(pace: CommentListPace): Long { pace.await(); val a = clock.t; pace.await(); return clock.t - a }
            start().blocked()
            assertEquals(40, gap(start()))
            start().blocked() // 막힌 동안 앱을 껐다 켬: 같은 막힘
            assertEquals(40, gap(start()))
            wall -= 400L * 24 * 60 * 60_000 // 시계가 앞서 있다가 고쳐짐: 그때부터 하루를 센다
            assertEquals(40, gap(start()))
            wall += 24 * 60 * 60_000L - 1
            assertEquals(40, gap(start()))
            wall += 1
            assertEquals(20, gap(start()))
            start().run { recover(); blocked() } // 하루가 지난 뒤 또 막히면 처음처럼 두 배
            assertEquals(40, gap(start()))
            start().run { limitTo(4); recover(); blocked() } // 1초 7개보다 느리게 늦춘 것도 다시 켠 뒤 그대로
            start().let { it.limitTo(4); assertEquals(500, gap(it)) }
            ResultFiles.write("pace.txt", "깨진 내용")
            assertEquals(20, gap(start()))
        } finally {
            ResultFiles.dir = saved
        }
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

    /** 일꾼 하나가 늦게 깨도 뒷사람 차례는 그대로다: 실제 시계·일꾼 50명으로도 정한 속도에 가깝게 나간다. */
    @Test fun manyWorkersReachTheRate(): Unit = runBlocking {
        val pace = CommentListPace(gapMillis = 20)
        val sent = java.util.concurrent.atomic.AtomicInteger()
        val workers = (1..50).map { launch(Dispatchers.Default) { while (true) { pace.await(maxAheadMillis = 1_000); sent.incrementAndGet() } } }
        delay(2_000)
        workers.forEach { it.cancel() }
        assertTrue(sent.get() in 60..105, "2초에 100개쯤이어야 함: ${sent.get()}")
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

    /** 막힘이 한도를 넘기면 1분에 한 명씩이 아니라 기다리던 50명이 함께 그만둔다(실제 시계). */
    @Test fun everyoneGivesUpTogether(): Unit = runBlocking {
        val pace = CommentListPace(gapMillis = 0, pauseMillis = 200)
        pace.blocked()
        val started = System.nanoTime()
        withTimeout(10_000) {
            (1..50).map { launch(Dispatchers.Default) { while (pace.await(giveUpMillis = 500)) pace.blocked() } }.joinAll()
        }
        val took = (System.nanoTime() - started) / 1_000_000
        assertTrue(took in 500..3_000, "그만두기까지 ${took}ms")
    }

    /** 막히기 전에 보낸 요청의 답이 쉬는 중에 와도 풀린 것으로 보지 않는다: 쉬고 나서도 하나만 묻는다. */
    @Test fun lateGoodAnswerDoesNotOpenTheGate(): Unit = runBlocking {
        val clock = Clock()
        val pace = CommentListPace(gapMillis = 20, pauseMillis = 60_000, now = clock.now, sleep = clock.sleep)
        pace.blocked()
        clock.t += 100
        pace.cleared()
        assertTrue(pace.blockedMillis() != null)
        pace.restartBlockClock()
        pace.await()
        assertTrue(pace.paused(), "한 명이 물으러 나간 동안 다른 곳(댓글 자동 정리)은 기다리지 않고 회차를 끝낸다")
        val asked = clock.t
        pace.await()
        assertEquals(asked + 60_000, clock.t)
    }

    /** 댓글 자동 정리: 막힌 뒤 처음 물은 글이 서버 오류여도 다음 글을 바로 묻고, 빈 본문이 아닌 답이면 막힘이 끝난다. */
    @Test fun cleanerAsksTheNextPostAfterAServerError(): Unit = runBlocking {
        val replies = ArrayDeque(listOf(FakeDc.Reply(500, ""), FakeDc.ok("""{"total_cnt":0,"comment_cnt":0,"comments":null}"""),
            FakeDc.ok(""), FakeDc.ok("<html>안내</html>")))
        val dc = FakeDc { replies.removeFirst() }
        val cleaner = Cleaner().also { FakeDc.attach(it, dc, "tester") }
        val saved = CommentListPace.shared
        // 쉬는 시간은 지났지만 막힘 기록은 남은 상태.
        val clock = Clock()
        val pace = CommentListPace(gapMillis = 0, pauseMillis = 60_000, now = clock.now, sleep = clock.sleep)
        CommentListPace.shared = pace
        val post = com.dccleaner.app.network.MonitoredWrittenPost(1, "gg", "1", "G", "https://gall.dcinside.com/board/view/?id=gg&no=1")
        try {
            pace.blocked(); clock.t += 60_000
            assertEquals(null, cleaner.getMonitoredPostComments(post))
            assertTrue(!pace.paused(), "실패한 글 하나 때문에 다음 글을 못 물음")
            assertTrue(pace.blockedMillis() != null)
            cleaner.getMonitoredPostComments(post)
            assertEquals(null, pace.blockedMillis())
            cleaner.getMonitoredPostComments(post)
            assertTrue(pace.paused())
            clock.t += 60_000
            cleaner.getMonitoredPostComments(post)
            assertEquals(null, pace.blockedMillis())
        } finally { CommentListPace.shared = saved; FakeDc.close(dc) }
    }

    @Test fun blockStreakEndsOnSuccess(): Unit = runBlocking {
        val clock = Clock()
        val pace = CommentListPace(now = clock.now, sleep = clock.sleep)
        pace.blocked()
        clock.t += 30 * 60_000
        assertTrue(!pace.paused())
        assertTrue(!pace.await(giveUpMillis = 20 * 60_000))
        pace.cleared()
        assertEquals(null, pace.blockedMillis())
        assertTrue(pace.await(giveUpMillis = 0))
        pace.blocked()
        clock.t += 60 * 60_000
        pace.restartBlockClock() // 한참 전 기록이면 새 랭킹에 막힘 안내를 띄우지 않는다
        assertEquals(null, pace.blockedMillis())
    }
}

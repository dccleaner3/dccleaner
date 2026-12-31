package com.dccleaner.app.runtime

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 실제 시간으로 돌리되 간격을 줄여(0.9초 → 90ms) 빠르게 본다. 시각 비교는 늦는 쪽으로만 여유를 둔다. */
class GallogGateTest {
    private class Sent(val who: String, val start: Long, val end: Long)

    private fun now() = System.nanoTime() / 1_000_000

    @Test
    fun requestsFromManyFeaturesGoOneAtATimeInArrivalOrderWithTheGap() = runBlocking {
        val gate = RequestGate { 90 }
        val sent = mutableListOf<Sent>()
        var inFlight = 0
        var maxInFlight = 0
        // 삭제·새로고침 3개·갤러리 종류가 한꺼번에 몰린 경우. 응답은 30ms씩 걸린다.
        val names = listOf("delete", "refresh1", "refresh2", "refresh3", "kinds")
        val jobs = names.map { who ->
            launch {
                gate.pass {
                    synchronized(sent) { inFlight++; maxInFlight = maxOf(maxInFlight, inFlight) }
                    val start = now()
                    delay(30)
                    synchronized(sent) { inFlight--; sent += Sent(who, start, now()) }
                }
            }
        }
        jobs.joinAll()
        assertEquals(1, maxInFlight)
        assertEquals(names, sent.map { it.who })
        sent.zipWithNext().forEach { (a, b) -> assertTrue(b.start - a.end >= 89, "${b.who}는 ${a.who} 응답 뒤 간격을 기다려야 한다: ${b.start - a.end}ms") }
    }

    @Test
    fun aFeatureThatAlreadyWaitsItsOwnGapIsNotSlowedDown() = runBlocking {
        val gate = RequestGate { 90 }
        val waits = mutableListOf<Long>()
        // 삭제처럼 응답 뒤 간격을 스스로 쉬는 기능 하나만 돌면 문에서 더 기다리지 않는다.
        repeat(3) {
            gate.pass { delay(10) }
            delay(95)
            val before = now()
            gate.pass { waits += now() - before }
        }
        assertTrue(waits.all { it < 20 }, "기다림: $waits")
    }

    /** 방명록 쓰기는 앞 응답을 기다리지 않지만, 막힌 적 있는 기기에서는 한 줄로 나가고, 뒤따르는 읽기는 간격을 지킨다. */
    @Test
    fun guestbookWritesOverlapOnlyWhileTheDeviceWasNotBlocked() = runBlocking {
        val file = java.io.File.createTempFile("gallog", ".txt")
        suspend fun most(): Int {
            var open = 0
            var most = 0
            coroutineScope {
                repeat(3) { launch { GallogWork.send(get = false, blank = { null }, unspaced = true) { most = maxOf(most, ++open); delay(50); open-- } } }
            }
            return most
        }
        GallogWork.startGapMillis = 200
        try {
            assertEquals(3, most())
            val before = now()
            GallogWork.send<Unit>(get = true, blank = { false }) {}
            assertTrue(now() - before >= 100)
            file.writeText("slow\n\n")
            GallogWork.storeFile = file
            assertEquals(1, most())
        } finally {
            GallogWork.storeFile = null
            GallogWork.resetForTest()
            GallogWork.startGapMillis = 0
            file.delete()
        }
    }

    /** 삭제 같은 요청은 겹쳐 나간 방명록 쓰기의 답을 기다린 뒤 응답 뒤 간격을 센다. */
    @Test
    fun otherRequestsWaitForOverlappingWritesToFinish() = runBlocking {
        val gate = RequestGate { 0 }
        var writeDone = 0L
        val write = launch { gate.pass({ 0L }, { 0L }, overlap = { true }) { delay(150); writeDone = now() } }
        delay(20)
        gate.pass({ 0L }, { 80L }) { assertTrue(writeDone > 0 && now() - writeDone >= 75) }
        write.join()
    }

    @Test
    fun aFailedRequestStillCountsForTheGapAndFreesTheGate() = runBlocking {
        val gate = RequestGate { 90 }
        var failedAt = 0L
        assertFailsWith<IllegalStateException> { gate.pass { delay(10); failedAt = now(); error("연결 끊김") } }
        val startedAt = withTimeout(2_000) { gate.pass { now() } }
        assertTrue(startedAt - failedAt >= 85, "실패 뒤에도 간격을 지켜야 한다: ${startedAt - failedAt}ms")
    }

    @Test
    fun everyRequestStartsTheGapAfterTheLastStartPostsAlsoWaitAfterTheResponse() = runBlocking {
        val saved = Triple(GallogWork.startGapMillis, GallogWork.gapMillis, GallogWork.blockMillis)
        GallogWork.resetForTest()
        // 1.3초 → 100ms(막히면 200ms), 0.9초(POST) → 300ms로 줄여 본다. 응답은 30ms. 느린 기계에서도 규칙이 섞이지 않게 넉넉히 벌렸다.
        GallogWork.startGapMillis = 100
        GallogWork.gapMillis = 300
        GallogWork.blockMillis = 1
        suspend fun burst(get: Boolean): List<Sent> {
            val sent = mutableListOf<Sent>()
            var inFlight = 0
            var maxInFlight = 0
            (1..3).map { i ->
                launch {
                    GallogWork.send<Unit>(get = get, blank = { false }) {
                        synchronized(sent) { inFlight++; maxInFlight = maxOf(maxInFlight, inFlight) }
                        val start = now()
                        delay(30)
                        synchronized(sent) { inFlight--; sent += Sent("$i", start, now()) }
                    }
                }
            }.joinAll()
            assertEquals(1, maxInFlight, "한 번에 하나")
            return sent
        }
        try {
            burst(get = true).zipWithNext().forEach { (a, b) ->
                assertTrue(b.start - a.start >= 99, "시작 사이 간격: ${b.start - a.start}ms")
                assertTrue(b.start - a.end < 250, "GET은 응답 뒤로 재지 않는다: ${b.start - a.end}ms")
            }
            // 방명록·삭제 같은 POST는 예전처럼 앞 응답 뒤 0.9초.
            delay(400)
            burst(get = false).zipWithNext().forEach { (a, b) -> assertTrue(b.start - a.end >= 299, "POST는 응답 뒤 간격: ${b.start - a.end}ms") }
            assertFailsWith<GallogBlockedException> { GallogWork.send<Unit>(get = true, blank = { true }) {} }
            assertTrue(GallogWork.slowed)
            delay(5)
            burst(get = true).zipWithNext().forEach { (a, b) -> assertTrue(b.start - a.start >= 199, "막힌 뒤엔 GET이 시작 뒤 느린 간격: ${b.start - a.start}ms") }
        } finally {
            GallogWork.resetForTest()
            GallogWork.startGapMillis = saved.first
            GallogWork.gapMillis = saved.second
            GallogWork.blockMillis = saved.third
        }
    }

    @Test
    fun postsAreNeverRefusedOrCountedAsABlockOnlyGetsAre() = runBlocking {
        val saved = GallogWork.gapMillis to GallogWork.startGapMillis
        GallogWork.resetForTest()
        GallogWork.gapMillis = 0
        GallogWork.startGapMillis = 0
        try {
            // 삭제·방명록(POST)의 빈 응답은 몇 번이 와도 막힘이 아니다(예전 그대로 그 글만 제외).
            repeat(3) { GallogWork.send<Unit>(get = false, blank = { true }) {} }
            assertFalse(GallogWork.isBlocked)
            assertFalse(GallogWork.slowed)
            // GET 빈 응답은 막힘. 막힌 동안 GET은 보내지 않고, POST는 예전처럼 보낸다.
            assertFailsWith<GallogBlockedException> { GallogWork.send<Unit>(get = true, blank = { true }) {} }
            var sent = 0
            assertFailsWith<GallogBlockedException> { GallogWork.send<Unit>(get = true, blank = { false }) { sent++ } }
            GallogWork.send<Unit>(get = false, blank = { false }) { sent++ }
            assertEquals(1, sent)
            assertTrue(GallogWork.isBlocked, "POST 정상 응답으로 막힘이 풀리지 않는다(확인은 GET만)")
            // 판단 중 예외가 나도 응답을 닫는다.
            GallogWork.resetForTest()
            var closed = false
            assertFailsWith<java.io.IOException> {
                GallogWork.send<Unit>(get = true, blank = { throw java.io.IOException("끊김") }, close = { closed = true }) {}
            }
            assertTrue(closed)
        } finally {
            GallogWork.resetForTest()
            GallogWork.gapMillis = saved.first
            GallogWork.startGapMillis = saved.second
        }
    }

    @Test
    fun mixedPostsAndGetsAndTheBlockCheckKeepTheStartGap() = runBlocking {
        val saved = GallogWork.startGapMillis to GallogWork.gapMillis
        GallogWork.resetForTest()
        // 1.3초 → 200ms(늦추면 400ms), 0.9초 → 100ms. 응답은 20ms라 "응답 뒤 100ms"만 지키면 시작 간격이 200ms보다 짧아진다.
        GallogWork.startGapMillis = 200
        GallogWork.gapMillis = 100
        val starts = mutableListOf<Long>()
        suspend fun one(get: Boolean) = GallogWork.send<Unit>(get = get, blank = { false }) { synchronized(starts) { starts += now() }; delay(20) }
        try {
            // POST → GET → POST → GET: 어느 쪽이 앞이어도 시작 사이 200ms.
            listOf(false, true, false, true).map { get -> launch { one(get) } }.joinAll()
            starts.zipWithNext().forEach { (a, b) -> assertTrue(b - a >= 199, "섞여도 시작 사이 간격: ${b - a}ms") }
            // 한 쪽만 빈 응답이면 첫 화면 확인 요청도 한 요청으로 친다: 원래 요청 시작 뒤 400ms, 다음 요청은 확인 시작 뒤 400ms(이제 느린 기기).
            delay(450)
            starts.clear()
            var confirmAt = 0L
            val first = launch {
                assertFailsWith<java.io.IOException> {
                    GallogWork.send<Unit>(get = true, blank = { true }, confirm = { confirmAt = now(); false }) { synchronized(starts) { starts += now() } }
                }
            }
            delay(5)
            val next = launch { one(true) }
            joinAll(first, next)
            assertTrue(confirmAt - starts[0] >= 399, "확인 요청은 원래 요청 시작 뒤 느린 간격: ${confirmAt - starts[0]}ms")
            assertTrue(starts[1] - confirmAt >= 399, "다음 요청은 확인 요청 뒤 느린 간격: ${starts[1] - confirmAt}ms")
        } finally {
            GallogWork.resetForTest()
            GallogWork.startGapMillis = saved.first
            GallogWork.gapMillis = saved.second
        }
    }

    /** 막힐 때마다 두 배(1.3 → 2.6 → 5.2 → 10.4초), 풀린 적 없는 같은 막힘은 다시 세지 않고, 마지막 막힘 하루 뒤 원래대로. 앱을 다시 켜도 남는다. */
    @Test
    fun everyNewBlockDoublesTheGapAndADayLaterItIsNormalAgain() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("gallog-slow").toFile()
        val file = java.io.File(dir, "gallog_block.txt")
        val saved = GallogWork.startGapMillis to GallogWork.clock
        GallogWork.resetForTest()
        try {
            var now = 1_000_000_000L
            GallogWork.clock = { now }
            GallogWork.startGapMillis = 0
            GallogWork.storeFile = file
            fun gap(): Long { GallogWork.startGapMillis = 1_300; return GallogWork.currentGapMillis.also { GallogWork.startGapMillis = 0 } }
            suspend fun block() { assertFailsWith<GallogBlockedException> { GallogWork.send<Unit>(get = true, blank = { true }) {} }; now += GallogWork.BLOCK_MILLIS }
            suspend fun open() = GallogWork.send<Unit>(get = true, blank = { false }) {}
            assertEquals(1_300, gap())
            // 한 쪽만 빈 답(막힘 아님)은 이번 실행만 늦추고 막힌 횟수에 넣지 않는다.
            assertFailsWith<java.io.IOException> { GallogWork.send<Unit>(get = true, blank = { true }, confirm = { false }) {} }
            assertEquals(2_600, gap())
            block(); assertEquals(2_600, gap())
            block(); assertEquals(2_600, gap())
            open(); block(); assertEquals(5_200, gap())
            open(); block(); assertEquals(10_400, gap())
            open(); block(); assertEquals(10_400, gap())
            open()
            GallogWork.resetForTest()
            assertEquals(1_300, gap())
            GallogWork.storeFile = file
            assertEquals(10_400, gap())
            now += 24 * 60 * 60_000L
            assertEquals(1_300, gap())
            block(); assertEquals(2_600, gap())
            // 예전 판이 남긴 "slow"(시각 없음)는 읽은 때부터 하루.
            GallogWork.resetForTest()
            file.writeText("slow\n\n")
            GallogWork.storeFile = file
            assertEquals(2_600, gap())
            assertEquals("slow 1 $now", file.readLines()[0])
            now += 24 * 60 * 60_000L
            assertEquals(1_300, gap())
        } finally {
            GallogWork.storeFile = null
            GallogWork.startGapMillis = saved.first
            GallogWork.clock = saved.second
            GallogWork.resetForTest()
            dir.deleteRecursively()
        }
    }

    @Test
    fun guestbookGapStartsAtOneSecondAfterABlock() {
        val gaps = (0..3).map { GallogSlow(it, 5).guestbookGap(10, GallogSlow.GUESTBOOK_GAP_MILLIS) }
        assertEquals(listOf(0L, 1_000L, 2_000L, 4_000L), gaps)
    }

    @Test
    fun theBlockIsKeptOnTheDeviceAndNeverLastsLongerThanTwentyMinutes() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("gallog-block").toFile()
        val savedClock = GallogWork.clock
        GallogWork.resetForTest()
        try {
            var now = 1_000_000L
            GallogWork.clock = { now }
            GallogWork.blockMillis = GallogWork.BLOCK_MILLIS
            GallogWork.storeFile = java.io.File(dir, "gallog_block.txt")
            assertFailsWith<GallogBlockedException> { GallogWork.send<Unit>(get = true, blank = { true }) {} }
            // 앱을 다시 켠 것처럼 기억을 비우고 파일에서 되살린다.
            GallogWork.resetForTest()
            assertFalse(GallogWork.isBlocked)
            GallogWork.storeFile = java.io.File(dir, "gallog_block.txt")
            assertTrue(GallogWork.slowed)
            assertEquals(GallogWork.BLOCK_MILLIS, GallogWork.blockedLeftMillis())
            // 시계가 1시간 앞서 있을 때 막혔다가 고쳐져도 20분을 넘겨 막지 않는다.
            now -= 60 * 60_000L
            assertEquals(GallogWork.BLOCK_MILLIS, GallogWork.blockedLeftMillis())
            now += 20 * 60_000L
            assertNull(GallogWork.blockedLeftMillis())
        } finally {
            GallogWork.storeFile = null
            GallogWork.clock = savedClock
            GallogWork.resetForTest()
            dir.deleteRecursively()
        }
    }

    @Test
    fun onlyGallogHostGoesThroughTheGate() {
        assertTrue(GallogWork.isGallog("gallog.dcinside.com"))
        assertFalse(GallogWork.isGallog("gall.dcinside.com"))
        assertFalse(GallogWork.isGallog("m.dcinside.com"))
    }
}

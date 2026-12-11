package com.dccleaner.app.runtime

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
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
        // 리캡·새로고침 3개·갤러리 종류가 한꺼번에 몰린 경우. 응답은 30ms씩 걸린다.
        val names = listOf("recap", "refresh1", "refresh2", "refresh3", "kinds")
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
        // 리캡처럼 응답 뒤 간격을 스스로 쉬는 기능 하나만 돌면 문에서 더 기다리지 않는다.
        repeat(3) {
            gate.pass { delay(10) }
            delay(95)
            val before = now()
            gate.pass { waits += now() - before }
        }
        assertTrue(waits.all { it < 20 }, "기다림: $waits")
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
    fun deferrableWorkWaitsForRecapReading() = runBlocking {
        val recapDone = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        val reading = launch { GallogWork.reading { started.complete(Unit); recapDone.await() } }
        started.await()
        assertTrue(GallogWork.isReading)
        var quiet = false
        val waiter = launch { GallogWork.awaitQuiet(); quiet = true }
        delay(50)
        assertFalse(quiet)
        recapDone.complete(Unit)
        withTimeout(2_000) { reading.join(); waiter.join() }
        assertTrue(quiet)
        assertFalse(GallogWork.isReading)
    }

    @Test
    fun onlyGallogHostGoesThroughTheGate() {
        assertTrue(GallogWork.isGallog("gallog.dcinside.com"))
        assertFalse(GallogWork.isGallog("gall.dcinside.com"))
        assertFalse(GallogWork.isGallog("m.dcinside.com"))
    }
}

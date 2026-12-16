package com.dccleaner.app.update

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReleaseRecheckTest {
    @Test
    fun checksFirstTimeThenOnlyAfterAnHour() {
        assertTrue(ReleaseVersionChecker.shouldRecheck(null, 1_000))
        assertFalse(ReleaseVersionChecker.shouldRecheck(0, ReleaseVersionChecker.RECHECK_MILLIS - 1))
        assertTrue(ReleaseVersionChecker.shouldRecheck(0, ReleaseVersionChecker.RECHECK_MILLIS))
    }

    /** 3.0.0 안드로이드: 켜자마자 오는 두 번째 신호가 첫 확인을 끊어 1시간 동안 새 버전을 몰랐다. */
    @Test
    fun aSecondSignalWhileCheckingStillGetsTheResult() = runBlocking {
        var clock = 0L
        var calls = 0
        var answer = CompletableDeferred<String?>()
        val recheck = ReleaseRecheck(CoroutineScope(coroutineContext), fetch = { calls++; answer.await() }, now = { clock })
        var version: String? = null
        var checking = false
        fun signal() = recheck.request({ checking = it }) { version = it }

        signal(); yield()
        signal(); yield() // 확인 중에 다시 온 신호는 새로 시작하지도, 돌던 확인을 끊지도 않는다
        assertEquals(1, calls)
        assertTrue(checking)
        answer.complete("3.0.1"); yield()
        assertEquals("3.0.1", version)
        assertFalse(checking)

        clock = ReleaseVersionChecker.RECHECK_MILLIS - 1
        signal(); yield()
        assertEquals(1, calls, "성공한 지 1시간 안이면 건너뛴다")

        clock = ReleaseVersionChecker.RECHECK_MILLIS
        answer = CompletableDeferred<String?>().apply { complete(null) }
        signal(); yield(); yield()
        assertEquals(2, calls)
        assertEquals("3.0.1", version, "실패하면 앞서 안 값을 둔다")
        answer = CompletableDeferred<String?>().apply { complete("3.0.2") }
        clock += ReleaseRecheck.RETRY_AFTER_FAILURE_MILLIS - 1
        signal(); yield(); yield()
        assertEquals(2, calls, "실패한 뒤 10분 안 신호는 건너뛴다")
        clock += 1
        signal(); yield(); yield()
        assertEquals(3, calls, "실패한 뒤 10분이 지나면 다시 본다")
        assertEquals("3.0.2", version)
    }

    @Test
    fun failureLeavesNothingAndRetriesAfterTenMinutes() = runBlocking {
        var calls = 0
        var clock = 0L
        val recheck = ReleaseRecheck(CoroutineScope(coroutineContext), fetch = { calls++; error("offline") }, now = { clock })
        var version: String? = null
        recheck.request({}) { version = it }; yield(); yield()
        recheck.request({}) { version = it }; yield(); yield()
        assertEquals(1, calls, "실패 직후 신호마다 다시 요청하지 않는다")
        clock = ReleaseRecheck.RETRY_AFTER_FAILURE_MILLIS
        recheck.request({}) { version = it }; yield(); yield()
        assertEquals(2, calls)
        assertNull(version)
    }
}

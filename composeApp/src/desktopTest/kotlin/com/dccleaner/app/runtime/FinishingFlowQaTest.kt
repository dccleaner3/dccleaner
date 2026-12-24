package com.dccleaner.app.runtime

import com.dccleaner.app.network.FakeDc
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** QA: 다 지운 뒤 마무리(방명록 가동 기록) 중에 멈추거나 다시 시작할 때. */
class FinishingFlowQaTest {
    private fun QaRun.holdGuestbook(): Pair<CountDownLatch, CountDownLatch> {
        val held = CountDownLatch(1)
        val release = CountDownLatch(1)
        before = { req ->
            when {
                req.url.encodedPath.contains("/guestbook") -> {
                    held.countDown(); release.await(20, TimeUnit.SECONDS)
                    FakeDc.Reply(500, "")
                }
                QaRun.isDelete(req) && QaRun.no(req) == "4" -> FakeDc.Reply(200, "") // 못 지움 하나
                else -> null
            }
        }
        return held to release
    }

    /** 1. 다 지운 뒤 방명록 기록 중에 "삭제 중단": 지운 결과·못 지운 목록(다시 시도)이 사라지면 안 된다. */
    @Test fun stopDuringGuestbookStepKeepsTheResult() = runBlocking {
        QaRun { add("posting", "22", "프로그래밍", "programming", 5) }.use { run ->
            val (held, release) = run.holdGuestbook()
            assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = true))
            assertTrue(held.await(20, TimeUnit.SECONDS), "방명록 단계에 못 감: ${run.log}")
            assertEquals(listOf("4"), run.gallog.live("posting").map { it.no.toString() })
            run.controller.stopDeletion()
            release.countDown()
            run.awaitStopped("stop")
            // 중단은 isDeleting을 바로 내리므로 마무리(결과·완료)가 들어올 때까지 기다린다.
            run.awaitUntil("result") { run.controller.runResult.value != null }
            val result = run.controller.runResult.value
            val state = "완료=${run.controller.isCompleted.value} 멈춘까닭=${run.controller.stopReason.value} 결과=$result"
            assertNotNull(result, "지울 것은 다 지웠는데 결과·다시 시도 목록이 사라짐 ($state)")
            assertTrue(run.controller.isCompleted.value, "완료로 보여야 함 ($state)")
            assertEquals(null, run.controller.stopReason.value, "멈춤으로 보이면 안 됨 ($state)")
            assertEquals(listOf("4"), result.failures.postNumbers, state)
        }
    }

    /** 2. 같은 단계에서 앱 종료(일시정지)도. */
    @Test fun appCloseDuringGuestbookStepKeepsTheResult() = runBlocking {
        QaRun { add("posting", "22", "프로그래밍", "programming", 5) }.use { run ->
            val (held, release) = run.holdGuestbook()
            assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = true))
            assertTrue(held.await(20, TimeUnit.SECONDS))
            run.controller.interruptDeletion(notify = false)
            release.countDown()
            run.awaitStopped("pause")
            run.awaitUntil("result") { run.controller.runResult.value != null }
            val state = "완료=${run.controller.isCompleted.value} 멈춘까닭=${run.controller.stopReason.value} 결과=${run.controller.runResult.value}"
            assertNotNull(run.controller.runResult.value, "결과 사라짐 ($state)")
            assertTrue(run.controller.isCompleted.value, "완료로 보여야 함 ($state)")
            Unit
        }
    }

    /** 3. 방명록 단계 중 다시 시작 누름: 거절되면 화면은 그대로여야 하고, 받아들이면 새 작업이 돈다. */
    @Test fun startDuringGuestbookStep() = runBlocking {
        QaRun { add("posting", "22", "프로그래밍", "programming", 5) }.use { run ->
            val (held, release) = run.holdGuestbook()
            assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = true))
            assertTrue(held.await(20, TimeUnit.SECONDS))
            val second = run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false)
            release.countDown()
            run.awaitStopped("finish")
            assertFalse(second, "방명록 단계에서 두 번째 시작을 받아들임")
            assertTrue(run.controller.isCompleted.value)
        }
    }
}

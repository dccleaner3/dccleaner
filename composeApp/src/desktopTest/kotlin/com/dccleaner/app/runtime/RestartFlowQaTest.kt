package com.dccleaner.app.runtime

import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.network.FakeGallog
import com.dccleaner.app.runtime.DccleanerTaskController
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus
import kotlinx.datetime.toKotlinLocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** QA: 멈춤·오류·다시 시작 흐름. 진짜 Cleaner + 진짜 엔진, 디시만 FakeGallog. */
class RestartFlowQaTest {
    private val today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul")).toKotlinLocalDate()

    private fun DccleanerTaskController.posting(
        galleries: List<String>, regex: String = "", negate: Boolean = false, newest: Boolean = false,
        days: Int = -1, recentOnly: Boolean = false
    ) = startDeletion(
        galleries, "posting", galleries.associateWith { "갤$it" }, recordGuestbookLog = false, deleteNewestFirst = newest,
        postContentFilterEnabled = regex.isNotEmpty(), postContentRegex = regex, postContentRegexNegate = negate,
        dateFilterEnabled = days >= 0, minPostAgeDaysToDelete = days, dateRecentOnly = recentOnly
    )

    private fun FakeGallog.textOf(no: String) = items.firstOrNull { it.no.toString() == no }?.text

    /** n번째 삭제 요청을 붙잡는다(서버까지 간 요청처럼 풀린 뒤에 지워진다). */
    private fun QaRun.holdNthDelete(n: Int): Pair<CountDownLatch, CountDownLatch> {
        val held = CountDownLatch(1)
        val release = CountDownLatch(1)
        val seen = AtomicInteger()
        before = { req ->
            if (QaRun.isDelete(req) && seen.incrementAndGet() == n) { held.countDown(); release.await(20, TimeUnit.SECONDS) }
            null
        }
        return held to release
    }

    /** 1. 멈추고 바로 다른 정규식으로 다시 시작(앞 요청이 아직 안 끝남). 새 조건만 지키고 앞 조건 글을 더 지우지 않는다. */
    @Test fun stopThenRestartWithChangedRegexWhileOldRequestIsInFlight() = runBlocking {
        for (newest in listOf(false, true)) QaRun {
            for (i in 1..30) add("posting", "22", "프로그래밍", "programming", 1, text = if (i % 2 == 0) "A글$i" else "B글$i")
        }.use { run ->
            val texts = run.gallog.items.associate { it.no.toString() to it.text }
            val (held, release) = run.holdNthDelete(3)
            assertTrue(run.controller.posting(listOf("22"), regex = "A글", newest = newest))
            assertTrue(held.await(20, TimeUnit.SECONDS))
            run.controller.stopDeletion()
            val restarted = run.controller.posting(listOf("22"), regex = "B글", newest = newest)
            release.countDown()
            assertTrue(restarted, "다시 시작 거절")
            run.awaitStopped("newest=$newest")
            assertTrue(run.controller.isCompleted.value, "newest=$newest ${run.log}")
            val calls = run.deleteCalls()
            val aAfterStop = calls.drop(3).filter { texts[it]?.startsWith("A") == true }
            assertEquals(emptyList(), aAfterStop, "newest=$newest 멈춘 뒤 앞 조건(A) 글을 지움: $calls")
            assertTrue(run.gallog.live("posting").none { it.text.startsWith("B") }, "newest=$newest B 글이 남음")
            assertEquals(15 - 3, run.gallog.live("posting").count { it.text.startsWith("A") }, "newest=$newest A 남은 수")
        }
    }

    /** 2. 두 갤러리 중 앞 갤러리 도중 멈추고 뒤 갤러리만 골라 다시 시작: 앞 갤러리는 더 지우지 않는다. */
    @Test fun restartWithOnlyTheOtherGalleryLeavesTheFirstAlone() = runBlocking {
        for (newest in listOf(false, true)) QaRun {
            add("posting", "22", "프로그래밍", "programming", 20)
            add("posting", "13", "고전게임", "oldgame", 20)
        }.use { run ->
            val (held, release) = run.holdNthDelete(3)
            assertTrue(run.controller.posting(listOf("22", "13"), newest = newest))
            assertTrue(held.await(20, TimeUnit.SECONDS))
            run.controller.stopDeletion()
            release.countDown()
            run.awaitStopped("stop")
            assertTrue(run.controller.posting(listOf("13"), newest = newest))
            run.awaitStopped("restart")
            assertTrue(run.controller.isCompleted.value, run.log)
            assertEquals(17, run.gallog.live("posting", "22").size, "newest=$newest 고르지 않은 갤러리를 지움")
            assertEquals(0, run.gallog.live("posting", "13").size)
        }
    }

    /** 3. 삭제 도중 로그인이 풀림 → 로그인 안내로 멈춤(완료 아님) → 다시 로그인해 시작 → 남은 것만, 남길 글은 끝까지 안 건드림. */
    @Test fun loginLostMidRunStopsThenRestartDeletesOnlyTheRest() = runBlocking {
        for (newest in listOf(false, true)) QaRun {
            for (i in 1..40) add("posting", "22", "프로그래밍", "programming", 1, text = if (i % 5 == 0) "남길 글$i" else "지울 글$i")
        }.use { run ->
            val ok = AtomicInteger()
            run.before = { req ->
                if (QaRun.isDelete(req) && ok.incrementAndGet() == 7) run.gallog.loggedIn = false
                null
            }
            assertTrue(run.controller.posting(listOf("22"), regex = "지울", newest = newest))
            run.awaitStopped("login lost")
            assertFalse(run.controller.isCompleted.value, "newest=$newest 로그인 풀렸는데 완료: ${run.log}")
            assertTrue("로그인" in run.controller.stopReason.value.orEmpty(), "newest=$newest 멈춘 까닭: ${run.controller.stopReason.value}")
            run.before = { null }
            run.gallog.loggedIn = true
            assertTrue(run.controller.posting(listOf("22"), regex = "지울", newest = newest))
            run.awaitStopped("restart")
            assertTrue(run.controller.isCompleted.value, "newest=$newest ${run.log}")
            assertEquals(8, run.gallog.live("posting").size)
            assertTrue(run.gallog.live("posting").all { it.text.startsWith("남길") })
            val keptNos = run.gallog.live("posting").map { it.no.toString() }.toSet()
            assertTrue(run.deleteCalls().none { it in keptNos }, "newest=$newest 남길 글에 삭제 요청")
        }
    }

    /** 4. 캡챠 창이 뜬 채 "삭제 중단" → 다른 조건(그 글을 남기는)으로 다시 시작: 그 글은 지우지 않고 캡챠 창도 다시 안 뜬다. */
    @Test fun stopDuringCaptchaThenRestartWithConditionThatKeepsThatPost() = runBlocking {
        for (newest in listOf(false, true)) QaRun {
            for (i in 1..12) add("posting", "22", "프로그래밍", "programming", 1, text = "글$i")
        }.use { run ->
            var target: String? = null
            run.before = { req ->
                if (QaRun.isDelete(req) && target == null && run.gallog.deleteCalls.size >= 3) {
                    target = QaRun.no(req)
                    run.gallog.deleteCalls += target!!
                    FakeDc.Reply(200, """{"result":"fail","msg":"captcha"}""")
                } else if (QaRun.isDelete(req) && QaRun.no(req) == target) {
                    run.gallog.deleteCalls += "captcha-again:" + QaRun.no(req)
                    FakeDc.Reply(200, """{"result":"fail","msg":"captcha"}""")
                } else null
            }
            assertTrue(run.controller.posting(listOf("22"), newest = newest))
            run.awaitUntil("captcha") { run.controller.showCaptchaDialog.value }
            val t = target!!
            val tText = run.gallog.textOf(t)!!
            run.controller.stopDeletion()
            run.awaitStopped("stop")
            // 같은 글을 남기는 조건: 그 글 제목에 맞지 않는 것만 지우기.
            assertTrue(run.controller.posting(listOf("22"), regex = "^$tText$", negate = true, newest = newest))
            run.awaitStopped("restart")
            assertTrue(run.controller.isCompleted.value, "newest=$newest ${run.log}")
            assertFalse(run.controller.showCaptchaDialog.value)
            assertEquals(listOf(t), run.gallog.live("posting").map { it.no.toString() }, "newest=$newest")
            assertTrue(run.deleteCalls().count { it == t || it == "captcha-again:$t" } == 1, "newest=$newest 남길 글에 다시 요청: ${run.deleteCalls()}")
        }
    }

    /** 5. 앱이 꺼져 멈춤(새 엔진) → 같은 날짜 조건으로 다시: 조건 밖 글은 끝까지 안 지운다. 최근 N일 / N일 지난 것 × 두 순서. */
    @Test fun appRestartMidRunKeepsDateConditionInEveryDirection() = runBlocking {
        for (recentOnly in listOf(true, false)) for (newest in listOf(false, true)) QaRun {
            add("posting", "22", "프로그래밍", "programming", 30, date = today.minus(10, DateTimeUnit.DAY), text = "옛 글")
            add("posting", "22", "프로그래밍", "programming", 30, date = today, text = "새 글")
        }.use { run ->
            val label = "recentOnly=$recentOnly newest=$newest"
            val (held, release) = run.holdNthDelete(5)
            assertTrue(run.controller.posting(listOf("22"), newest = newest, days = 3, recentOnly = recentOnly))
            assertTrue(held.await(20, TimeUnit.SECONDS), label)
            run.controller.interruptDeletion(notify = false)
            release.countDown()
            run.controller.close()
            run.controller = run.newController()
            assertTrue(run.controller.posting(listOf("22"), newest = newest, days = 3, recentOnly = recentOnly))
            run.awaitStopped(label)
            assertTrue(run.controller.isCompleted.value, "$label ${run.log}")
            val keep = if (recentOnly) "옛 글" else "새 글"
            assertEquals(30, run.gallog.live("posting").size, label)
            assertTrue(run.gallog.live("posting").all { it.text == keep }, "$label 남은 것: ${run.gallog.live("posting").map { it.text }.toSet()}")
        }
    }

    /** 6. 도는 중에 두 번째 시작(다른 조건)은 거절되고 첫 조건이 그대로 쓰인다. */
    @Test fun secondStartWhileRunningIsRefusedAndDoesNotChangeConditions() = runBlocking {
        QaRun {
            for (i in 1..20) add("posting", "22", "프로그래밍", "programming", 1, text = if (i % 2 == 0) "A글$i" else "B글$i")
        }.use { run ->
            val (held, release) = run.holdNthDelete(2)
            assertTrue(run.controller.posting(listOf("22"), regex = "A글"))
            assertTrue(held.await(20, TimeUnit.SECONDS))
            val second = run.controller.posting(listOf("22"), regex = "B글")
            release.countDown()
            assertFalse(second, "도는 중 두 번째 시작이 받아들여짐")
            run.awaitStopped("run")
            assertTrue(run.controller.isCompleted.value)
            assertTrue(run.gallog.live("posting").all { it.text.startsWith("B") })
            assertEquals(10, run.gallog.live("posting").size)
        }
    }
}

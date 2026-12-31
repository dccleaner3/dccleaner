package com.dccleaner.app.runtime

import com.dccleaner.app.model.DeleteItemCounts
import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.RESTRICTED_JOB_NAME
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.model.retryTask
import com.dccleaner.app.runtime.DccleanerTaskController
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** QA: 삭제 제한 말머리 저장분 작업·목록 읽기 실패 뒤 다시 시작. 진짜 Cleaner + 진짜 엔진, 디시만 FakeGallog. */
class RestrictedAndListFlowQaTest {
    private val confirm = """{"result":"confirm","msg":"'질문' 말머리의 글 삭제 시, 매니저에 의해 차단됩니다. 삭제하시겠습니까?"}"""

    /** [restricted] 번호는 확인 값 없이 지우면 디시가 확인을 묻는다. [refused] 번호는 늘 빈 응답(못 지움). */
    private fun QaRun.dcRules(restricted: Set<String>, refused: Set<String> = emptySet(), hold: (Request) -> Unit = {}) {
        before = { req ->
            if (!QaRun.isDelete(req)) null else {
                hold(req)
                val no = QaRun.no(req)
                when {
                    no in refused -> { gallog.deleteCalls += "refused:$no"; FakeDc.Reply(200, "") }
                    no in restricted && FakeDc.form(req, "del_limit_ok") != "1" -> { gallog.deleteCalls += "confirm:$no"; FakeDc.ok(confirm) }
                    else -> null
                }
            }
        }
    }

    private fun DccleanerTaskController.startRestrictedOnly(answer: String? = null) {
        val targets = restrictedPending.value
        assertTrue(targets.isNotEmpty(), "물을 갤러리가 없음")
        assertTrue(answerRestricted(answer ?: targets.first().key, true))
        assertTrue(startDeletion(
            selectedGalleries = targets.map { it.key }, deleteType = "posting", galleryMap = targets.associate { it.key to it.name },
            deleteQuestionPosts = true, recordGuestbookLog = false, restrictedPostNumbers = targets.flatMap { it.postNumbers }
        ))
    }

    /** 끝난 뒤 "모두 삭제"로 답해도, 묻지 않은 갤러리의 제한 글은 "못 지운 것 다시 시도"에서 확인 값과 함께 지우지 않는다. */
    @Test fun deleteAllAfterTheJobEndedDoesNotReachGalleriesThatWereNotAsked() = runBlocking {
        QaRun { add("posting", "22", "프로그래밍", "programming", 2); add("posting", "33", "야구", "baseball", 1) }.use { run ->
            val refused = mutableSetOf("3")
            run.dcRules(restricted = setOf("2", "3"), refused = refused)
            assertTrue(run.controller.startDeletion(listOf("22", "33"), "posting", mapOf("22" to "프로그래밍", "33" to "야구"), recordGuestbookLog = false))
            run.awaitStopped("first")
            run.controller.startRestrictedOnly(RESTRICTED_ALL_GALLERIES)
            run.awaitStopped("restricted-only")
            assertEquals(listOf("3"), run.gallog.live("posting").map { it.no.toString() })
            refused.clear()
            run.controller.startTask(assertNotNull(run.controller.runResult.value?.retryTask("")))
            run.awaitStopped("retry")
            assertTrue("confirm:3" in run.gallog.deleteCalls, "다시 시도가 요청하지 않음: ${run.gallog.deleteCalls}")
            assertEquals(listOf("3"), run.gallog.live("posting").map { it.no.toString() }, run.log)
        }
    }

    /** 위와 같은데, 한 갤러리의 저장분을 지우는 중에 다음 갤러리 질문에서 "모두 삭제"를 누른 경우. */
    @Test fun deleteAllDuringTheFollowUpJobDoesNotReachGalleriesThatWereNotAsked() = runBlocking {
        QaRun { add("posting", "22", "프로그래밍", "programming", 1); add("posting", "33", "야구", "baseball", 1); add("posting", "44", "축구", "soccer", 1) }.use { run ->
            val refused = mutableSetOf("3"); val held = CountDownLatch(1); val release = CountDownLatch(1); var hold = false
            run.dcRules(restricted = setOf("1", "2", "3"), refused = refused) { if (hold) { held.countDown(); release.await(20, TimeUnit.SECONDS) } }
            assertTrue(run.controller.startDeletion(listOf("22", "33", "44"), "posting", mapOf("22" to "프로그래밍", "33" to "야구", "44" to "축구"), recordGuestbookLog = false))
            run.awaitStopped("first")
            val first = run.controller.restrictedPending.value.first(); hold = true
            assertTrue(run.controller.answerRestricted(first.key, true))
            assertTrue(run.controller.startDeletion(selectedGalleries = listOf(first.key), deleteType = "posting", galleryMap = mapOf(first.key to first.name),
                deleteQuestionPosts = true, recordGuestbookLog = false, restrictedPostNumbers = first.postNumbers))
            assertTrue(held.await(20, TimeUnit.SECONDS))
            assertTrue(run.controller.answerRestricted(RESTRICTED_ALL_GALLERIES, true))
            hold = false; release.countDown()
            run.awaitStopped("restricted-only")
            assertEquals(listOf("3"), run.gallog.live("posting").map { it.no.toString() }, run.log)
            refused.clear()
            run.controller.startTask(assertNotNull(run.controller.runResult.value?.retryTask("")))
            run.awaitStopped("retry")
            assertTrue("confirm:3" in run.gallog.deleteCalls, "다시 시도가 요청하지 않음: ${run.gallog.deleteCalls}")
            assertEquals(listOf("3"), run.gallog.live("posting").map { it.no.toString() }, run.log)
        }
    }

    /** 1. 앞 작업 마지막 갤러리에 못 지운 글이 있으면, 끝난 뒤 저장분만 지우는 작업의 결과 줄에 그 "못 지움"이 따라온다. */
    @Test fun restrictedOnlyJobResultLineDoesNotCarryTheEarlierGallerysFailures() = runBlocking {
        QaRun { add("posting", "22", "프로그래밍", "programming", 5) }.use { run ->
            run.dcRules(restricted = setOf("2"), refused = setOf("4"))
            assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false))
            run.awaitStopped("first")
            assertTrue(run.controller.isCompleted.value, run.log)
            assertTrue(run.controller.deleteLog.value.any { "못 지움 1개" in it }, run.log)
            run.controller.startRestrictedOnly()
            run.awaitStopped("restricted-only")
            assertTrue(run.controller.isCompleted.value, run.log)
            assertEquals(listOf("4"), run.gallog.live("posting").map { it.no.toString() })
            val line = run.controller.deleteLog.value.last { "$RESTRICTED_JOB_NAME 삭제 완료" in it }
            assertFalse("못 지움" in line, "저장분 작업은 1개를 지우고 실패가 없는데 결과 줄: $line")
        }
    }

    /** 1b. 저장분 작업에서 확인 값을 넣어도 못 지운 글은 결과 줄에 "못 지움"이어야 한다("남김"은 조건으로 남긴 것). */
    @Test fun restrictedOnlyJobOwnFailureIsShownAsFailedNotKept() = runBlocking {
        QaRun { add("posting", "22", "프로그래밍", "programming", 5) }.use { run ->
            run.dcRules(restricted = setOf("2", "3"))
            assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false))
            run.awaitStopped("first")
            assertTrue(run.controller.deleteLog.value.none { "못 지움" in it }, run.log)
            // 3번은 확인 값을 넣어도 빈 응답(못 지움).
            run.dcRules(restricted = setOf("2"), refused = setOf("3"))
            run.controller.startRestrictedOnly()
            run.awaitStopped("restricted-only")
            val line = run.controller.deleteLog.value.last { "$RESTRICTED_JOB_NAME 삭제 완료" in it }
            assertTrue("못 지움 1개" in line && "남김" !in line, "저장분 1개 실패의 결과 줄: $line")
        }
    }

    /** 2. 저장분만 지우는 작업을 도중에 멈추면, 아직 못 지운 저장분 질문이 다시 떠야 한다(사라지면 사용자는 지운 줄 안다). */
    @Test fun stoppingTheRestrictedOnlyJobAsksAgainForWhatIsLeft() = runBlocking {
        QaRun { add("posting", "22", "프로그래밍", "programming", 6) }.use { run ->
            val restricted = setOf("2", "3", "5")
            val held = CountDownLatch(1)
            val release = CountDownLatch(1)
            val confirmed = AtomicInteger()
            run.dcRules(restricted, hold = { req ->
                if (FakeDc.form(req, "del_limit_ok") == "1" && confirmed.incrementAndGet() == 2) { held.countDown(); release.await(20, TimeUnit.SECONDS) }
            })
            assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false))
            run.awaitStopped("first")
            assertTrue(run.controller.isCompleted.value, run.log)
            assertEquals(restricted, run.controller.restrictedPending.value.flatMap { it.postNumbers }.toSet())
            run.controller.startRestrictedOnly()
            assertTrue(held.await(20, TimeUnit.SECONDS))
            run.controller.stopDeletion()
            release.countDown()
            run.awaitStopped("stopped")
            val left = run.gallog.live("posting").map { it.no.toString() }.toSet()
            val asked = run.controller.restrictedPending.value.flatMap { it.postNumbers }.toSet()
            // 붙잡힌 요청은 서버에서 지워졌을 수 있다. 남은 제한 글은 다시 물어야 한다.
            val leftRestricted = left intersect restricted
            assertTrue(leftRestricted.isNotEmpty(), "시험 전제: 남은 제한 글이 있어야 함 (남은 $left)")
            assertEquals(leftRestricted, asked intersect leftRestricted, "멈춘 뒤 남은 제한 글 $leftRestricted 중 다시 묻는 것: $asked")
            // 다시 답해 끝내면 처음 작업과 멈춘 작업에서 지운 것까지 모두 더해 보인다.
            run.controller.startRestrictedOnly()
            run.awaitStopped("again")
            assertEquals(emptySet(), run.gallog.live("posting").map { it.no.toString() }.toSet() intersect restricted, run.log)
            assertEquals(DeleteItemCounts(deleted = 6 - run.gallog.live("posting").size, skipped = run.gallog.live("posting").size), run.controller.runResult.value?.counts)
        }
    }

    /** 3. 같은 흐름, 일반 작업 안에서 "삭제"로 답한 뒤 갤러리가 끝나기 전에 사용자가 멈춤. */
    @Test fun stoppingAfterAnsweringDeleteMidGalleryAsksAgain() = runBlocking {
        QaRun { add("posting", "22", "프로그래밍", "programming", 30) }.use { run ->
            val restricted = setOf("3")
            val held = CountDownLatch(1)
            val release = CountDownLatch(1)
            val seen = AtomicInteger()
            run.dcRules(restricted, hold = { _ -> if (seen.incrementAndGet() == 10) { held.countDown(); release.await(20, TimeUnit.SECONDS) } })
            assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false))
            assertTrue(held.await(20, TimeUnit.SECONDS))
            run.awaitUntil("asked") { run.controller.restrictedPending.value.isNotEmpty() }
            assertTrue(run.controller.answerRestricted("programming", true))
            run.controller.stopDeletion()
            release.countDown()
            run.awaitStopped("stopped")
            assertTrue("3" in run.gallog.live("posting").map { it.no.toString() }, "시험 전제: 3번은 아직 안 지워짐")
            assertEquals(listOf("3"), run.controller.restrictedPending.value.flatMap { it.postNumbers },
                "삭제로 답했지만 못 지운 채 멈춤: 다시 묻지 않으면 답이 사라진다")
        }
    }

    /** 4. 목록 쪽을 연달아 못 읽어 멈춤 → 다시 시작: 남길 글은 안 지우고 남은 것만, 두 순서. */
    @Test fun listPageFailsThenRestartDeletesOnlyWhatIsLeft() = runBlocking {
        for (newest in listOf(false, true)) QaRun {
            for (i in 1..70) add("posting", "22", "프로그래밍", "programming", 1, text = if (i % 7 == 0) "남길 글$i" else "지울 글$i")
        }.use { run ->
            val listCalls = AtomicInteger()
            run.gallog.beforeList = { _, _, _ -> if (listCalls.incrementAndGet() in 3..3 + LIST_READ_RETRIES) FakeDc.Reply(500, "") else null }
            assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false,
                deleteNewestFirst = newest, postContentFilterEnabled = true, postContentRegex = "지울"))
            run.awaitStopped("fail")
            assertFalse(run.controller.isCompleted.value, "newest=$newest ${run.log}")
            run.gallog.beforeList = { _, _, _ -> null }
            assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false,
                deleteNewestFirst = newest, postContentFilterEnabled = true, postContentRegex = "지울"))
            run.awaitStopped("restart")
            assertTrue(run.controller.isCompleted.value, "newest=$newest ${run.log}")
            assertEquals(10, run.gallog.live("posting").size)
            assertTrue(run.gallog.live("posting").all { it.text.startsWith("남길") })
            assertEquals(run.deleteCalls().size, run.deleteCalls().toSet().size, "newest=$newest 같은 글에 두 번 요청")
        }
    }
}

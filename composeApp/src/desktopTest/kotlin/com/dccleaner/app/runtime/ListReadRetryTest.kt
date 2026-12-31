package com.dccleaner.app.runtime

import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.network.FakeGallog
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 일반 삭제의 목록 읽기: 한 쪽 실패는 몇 번 다시 받고, 1쪽 줄을 못 읽으면 "0개 지움 완료" 대신 멈춘다. 디시는 가짜. */
class ListReadRetryTest {
    private class Run(val change: (Request, FakeDc.Reply) -> FakeDc.Reply? = { _, _ -> null }) : AutoCloseable {
        val gallog = FakeGallog("tester").apply {
            add("posting", "13", "고전게임", "oldgame", 7)
            add("posting", "22", "프로그래밍", "programming", 45)
        }
        val dc = FakeDc { req -> gallog.route(req)?.let { change(req, it) ?: it } ?: FakeDc.Reply(404, "") }
        val cleaner = Cleaner().also { FakeDc.attach(it, dc, "tester") }
        val notices = java.util.concurrent.CopyOnWriteArrayList<Pair<String, String>>()
        val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate, notifier = object : RuntimeNotifier {
            override fun notify(title: String, message: String) { notices += title to message }
        }).also { it.setCleaner(cleaner) }

        suspend fun run(newest: Boolean, galleries: List<String> = listOf("22")) {
            assertTrue(controller.startDeletion(galleries, "posting", galleries.associateWith { if (it == "22") "프로그래밍" else "고전게임" },
                recordGuestbookLog = false, deleteNewestFirst = newest))
            withTimeout(20_000) { delay(30); while (controller.isDeleting.value) delay(5) }
        }

        fun listRequests(page: Int) = dc.count { it.startsWith("GET") && "/posting/index" in it && it.endsWith("p=$page") }

        override fun close() { controller.close(); FakeDc.close(dc) }
    }

    @Test fun aPageThatFailsOnceIsReadAgainAndTheDeleteFinishes() = runBlocking {
        for (newest in listOf(false, true)) {
            var failed = false
            Run { req, _ -> if (req.url.queryParameter("p") == "2" && !failed) { failed = true; FakeDc.Reply(503, "") } else null }.use { run ->
                run.run(newest)
                assertTrue(run.controller.isCompleted.value, "newest=$newest ${run.controller.stopReason.value}")
                assertEquals(7, run.gallog.live("posting").size)
            }
        }
    }

    @Test fun aPageThatKeepsFailingStopsAfterTwoRetries() = runBlocking {
        Run { req, _ -> if (req.url.queryParameter("p") == "2") FakeDc.Reply(503, "") else null }.use { run ->
            run.run(newest = false)
            assertFalse(run.controller.isCompleted.value)
            assertTrue("2페이지를 불러오지 못했어요.$CHECK_CONNECTION_HINT" in run.controller.stopReason.value.orEmpty(), "${run.controller.stopReason.value}")
            assertEquals(1 + LIST_READ_RETRIES, run.listRequests(2))
        }
    }

    /** 갤러리 하나의 목록만 서버 오류로 안 읽히면 그 갤러리만 건너뛴다. */
    @Test fun aGalleryWhoseListKeepsFailingIsSkipped() = runBlocking {
        for (newest in listOf(false, true)) {
            Run { req, _ -> if (req.url.queryParameter("cno") == "22") FakeDc.Reply(503, "") else null }.use { run ->
                run.run(newest, galleries = listOf("22", "13"))
                assertTrue(run.controller.isCompleted.value, "newest=$newest ${run.controller.stopReason.value}")
                assertTrue(run.gallog.live("posting").all { it.cno == "22" })
                assertEquals(45, run.gallog.live("posting").size)
                assertEquals(1, run.controller.runResult.value?.unreadGalleries)
            }
        }
    }

    /** 오래 끊겼다 이어져도 멀쩡한 갤러리를 "못 읽음"으로 건너뛰고 완료로 끝내지 않는다. */
    @Test fun aLongOutageStopsInsteadOfSkippingAHealthyGallery() = runBlocking {
        for (newest in listOf(false, true)) {
            var failed = 0
            Run { req, _ -> if ((req.url.queryParameter("cno") == "22" || failed in 1..12) && failed < 13) { failed++; FakeDc.Reply(503, "") } else null }.use { run ->
                run.run(newest, galleries = listOf("22", "13"))
                assertFalse(run.controller.isCompleted.value, "newest=$newest")
                assertEquals(52, run.gallog.live("posting").size)
            }
        }
    }

    /** 마지막 시도 바로 뒤에 연결이 이어지면 건너뛰지 않고 그 갤러리를 지운다. */
    @Test fun aGalleryIsReadOnceMoreBeforeItIsSkipped() = runBlocking {
        for (newest in listOf(false, true)) {
            var failed = 0
            Run { req, _ -> if (req.url.queryParameter("cno") == "22" && failed < 1 + LIST_READ_RETRIES) { failed++; FakeDc.Reply(503, "") } else null }.use { run ->
                run.run(newest, galleries = listOf("22", "13"))
                assertTrue(run.controller.isCompleted.value, "newest=$newest ${run.controller.stopReason.value}")
                assertEquals(0, run.gallog.live("posting").size, "newest=$newest")
                assertEquals(0, run.controller.runResult.value?.unreadGalleries)
            }
        }
    }

    /** 글이 남았는데 어느 쪽이든 한 번 빈 목록이 와도 끝난 것으로 보지 않는다. */
    @Test fun aMomentarilyEmptyListIsNotTheEnd() = runBlocking {
        for (newest in listOf(false, true)) for (recent in listOf(false, true)) for (nth in 2..4) {
            var lists = 0
            var emptied = false
            Run { req, reply -> if (req.url.queryParameter("cno") == "22" && ++lists == nth) {
                emptied = true
                FakeDc.Reply(reply.code, reply.body.replace(Regex("<li[^>]*data-no.*?</li>", RegexOption.DOT_MATCHES_ALL), ""))
            } else null }.use { run ->
                assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false,
                    deleteNewestFirst = newest, minPostAgeDaysToDelete = if (recent) 30 else -1, dateRecentOnly = recent))
                withTimeout(20_000) { delay(30); while (run.controller.isDeleting.value) delay(5) }
                val label = "newest=$newest recent=$recent nth=$nth ${run.controller.stopReason.value}"
                assertTrue(emptied && run.controller.isCompleted.value, label)
                assertEquals(7, run.gallog.live("posting").size, label)
            }
        }
    }

    @Test fun aBlockedPageCountIsNotReadAgain() = runBlocking {
        Run { req, _ -> if (req.url.queryParameter("p") == "1" && req.url.queryParameter("cno") != null) FakeDc.Reply(403, "") else null }.use { run ->
            run.run(newest = false)
            assertFalse(run.controller.isCompleted.value)
            assertTrue("페이지 수를 불러오지 못했어요" in run.controller.stopReason.value.orEmpty(), "${run.controller.stopReason.value}")
            // 시작 기준(전체 목록 1쪽) 1번 + 막힌 쪽 수 1번.
            assertEquals(2, run.listRequests(1))
        }
    }

    /**
     * 갤러리가 여럿이면 1쪽 줄을 못 읽은 갤러리만 건너뛰고(글 수가 늦게 주는 경우 작업 전체가 멈추지 않게) 다음 갤러리를 지운다.
     * 끝 화면 갤러리별 결과에 건너뛰었다고 남는다.
     */
    @Test fun anUnreadableGalleryIsSkippedWhenThereAreOthers() = runBlocking {
        for (newest in listOf(false, true)) {
            Run { req, reply -> if (req.url.queryParameter("cno") == "22") FakeDc.Reply(reply.code, reply.body.replace("cont_listbox", "cont_listbox_v2")) else null }.use { run ->
                run.run(newest, galleries = listOf("22", "13"))
                assertTrue(run.controller.isCompleted.value, "newest=$newest ${run.controller.stopReason.value}")
                assertEquals(45, run.gallog.live("posting").size, "고전게임 7개만 지움")
                assertTrue(run.gallog.live("posting").all { it.cno == "22" })
                assertTrue(run.controller.deleteLog.value.any { "프로그래밍 글 삭제 완료 ($UNREADABLE_GALLERY_RESULT)" in it }, "${run.controller.deleteLog.value}")
                // 다 지운 줄 알지 않게 끝 요약(결과)과 완료 알림에도 알린다.
                assertEquals(1, run.controller.runResult.value?.unreadGalleries)
                val done = run.notices.single { it.first == DELETE_DONE_TITLE }.second
                assertTrue(com.dccleaner.app.model.unreadGalleriesNote(1) in done, done)
            }
        }
    }

    @Test fun aBlockedListIsNotReadAgain() = runBlocking {
        Run { req, _ -> if (req.url.queryParameter("p") == "2") FakeDc.Reply(403, "") else null }.use { run ->
            run.run(newest = false)
            assertFalse(run.controller.isCompleted.value)
            assertEquals(1, run.listRequests(2))
        }
    }

    /** 디시가 목록 줄 모양을 바꿔 한 줄도 못 읽는데 고른 갤러리의 글 수(45)는 보인다: "0개 지움 완료"로 끝내지 않는다. */
    @Test fun rowsThatCannotBeReadOnTheFirstPageStopInsteadOfFinishing() = runBlocking {
        for (newest in listOf(false, true)) {
            Run { _, reply -> FakeDc.Reply(reply.code, reply.body.replace("cont_listbox", "cont_listbox_v2")) }.use { run ->
                run.run(newest)
                assertFalse(run.controller.isCompleted.value, "newest=$newest")
                assertTrue("불러오지 못했어요" in run.controller.stopReason.value.orEmpty(), "${run.controller.stopReason.value}")
                assertTrue(run.gallog.deleteCalls.isEmpty())
            }
        }
    }

    /** 시작할 때·지우는 중 로그인이 풀리면 "페이지를 못 불러옴"이 아니라 다시 로그인하라고 알리고, 목록은 다시 받지 않는다. */
    @Test fun aLostLoginStopsWithTheLoginMessage() = runBlocking {
        for (newest in listOf(false, true)) for (midway in listOf(false, true)) {
            val label = "newest=$newest midway=$midway"
            Run().use { run ->
                if (midway) run.gallog.deleteReply = { if (run.gallog.deleteCalls.size > 3) { run.gallog.loggedIn = false }; null }
                else run.gallog.loggedIn = false
                run.run(newest)
                assertFalse(run.controller.isCompleted.value, label)
                assertEquals(LOGIN_LOST_STOP_MESSAGE, run.controller.stopReason.value, label)
                if (!midway) assertEquals(0, run.gallog.deleteCalls.size, label)
                // 로그인 풀림은 다시 받지 않는다: 같은 쪽 목록 요청이 거듭되지 않는다.
                assertTrue(run.dc.requests.groupingBy { it }.eachCount().filterKeys { "/posting/index" in it }.values.all { it <= 2 }, "$label ${run.dc.requests}")
            }
        }
    }
}

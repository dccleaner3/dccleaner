package com.dccleaner.app.runtime

import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.network.FakeGallog
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 일반 삭제가 갤로그 막힘(200 + 빈 본문)을 만나면: 풀릴 때까지 기다렸다 이어서 지우고, 지울 글 고르기는 그대로. 디시는 가짜. */
class GallogBlockDeleteTest {
    private val gallog = FakeGallog("tester").apply {
        add("posting", "22", "프로그래밍", "programming", 25, text = "지울 글")
        add("posting", "22", "프로그래밍", "programming", 20, text = "남길 글")
    }
    private val dc = FakeDc { gallog.route(it) ?: FakeDc.Reply(404, "") }
    private val cleaner = Cleaner().also { FakeDc.attach(it, dc, "tester") }
    private val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate).also { it.setCleaner(cleaner) }

    @AfterTest fun close() {
        controller.close()
        FakeDc.close(dc)
        GallogWork.resetForTest()
    }

    private suspend fun run() {
        assertTrue(controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false,
            postContentFilterEnabled = true, postContentRegex = "지울"))
        withTimeout(20_000) {
            delay(30)
            while (controller.isDeleting.value) delay(5)
        }
    }

    /** 막혔다 풀리면 멈추지 않고 이어서 끝까지 지운다. 지울 글 고르기는 그대로다. */
    @Test
    fun aBlockPausesTheDeleteAndContinuesWhereItWas() = runBlocking {
        GallogWork.blockMillis = 300
        // 45개 = 3쪽. 끝 쪽(오래된 5개)을 지운 뒤 2쪽 목록이 한 번 막힌다.
        gallog.homeBlank = true
        var blocks = 1
        gallog.beforeList = { _, _, page -> if (page == 2 && blocks > 0) { blocks--; FakeDc.ok("") } else null }
        run()
        assertTrue(controller.isCompleted.value, "${controller.stopReason.value}")
        assertEquals(0, blocks)
        assertEquals((1..25).toSet(), gallog.deleteCalls.map(String::toInt).toSet())
        assertEquals(25, gallog.deleteCalls.size)
        assertEquals(20, gallog.items.size)
    }

    /** 기다린 뒤에도 잇달아 막히면 끝없이 돌지 않고, 언제 다시 시작하면 되는지 알리며 멈춘다. */
    @Test
    fun aBlockThatNeverOpensStopsWithWhenToRestart() = runBlocking {
        GallogWork.blockMillis = 300
        gallog.homeBlank = true
        var asked = 0
        gallog.beforeList = { _, _, page -> if (page == 2) { asked++; FakeDc.ok("") } else null }
        run()
        assertFalse(controller.isCompleted.value)
        assertEquals("디시가 갤로그를 잠시 막았어요 · 약 1분 뒤 다시 시작해 주세요", controller.stopReason.value)
        assertEquals(1 + GALLOG_BLOCK_WAITS, asked)
        assertEquals((1..5).toSet(), gallog.deleteCalls.map(String::toInt).toSet())
        assertEquals(5, controller.itemCounts.value.deleted)
        assertEquals(0, controller.itemCounts.value.failed)
    }

    @Test
    fun alreadyBlockedSendsNothingUntilItOpens() = runBlocking {
        // 다른 기능이 막힘을 만났다.
        gallog.homeBlank = true
        gallog.beforeList = { _, _, _ -> FakeDc.ok("") }
        cleaner.readGallogList("", "posting", 1, cachePostData = false)
        gallog.beforeList = { _, _, _ -> null }
        val sent = dc.requests.size
        assertTrue(controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false,
            postContentFilterEnabled = true, postContentRegex = "지울"))
        delay(1_500)
        assertTrue(controller.isDeleting.value)
        assertEquals(sent, dc.requests.size)
        // 막힘이 끝나면 저절로 이어진다.
        GallogWork.clock = { System.currentTimeMillis() + GallogWork.BLOCK_MILLIS }
        try {
            withTimeout(20_000) { while (controller.isDeleting.value) delay(5) }
        } finally { GallogWork.clock = System::currentTimeMillis }
        assertTrue(controller.isCompleted.value)
        assertEquals(25, gallog.deleteCalls.size)
    }

    /** 막힘을 기다리는 동안 삭제 속도(초고속 배수의 기준)가 떨어지지 않는다. */
    @Test
    fun waitingDoesNotLowerTheMeasuredSpeed() = runBlocking {
        GallogWork.blockMillis = 5_000
        gallog.homeBlank = true
        var blocks = 1
        gallog.beforeList = { _, _, page -> if (page == 2 && blocks > 0) { blocks--; FakeDc.ok("") } else null }
        assertTrue(controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false,
            postContentFilterEnabled = true, postContentRegex = "지울"))
        withTimeout(10_000) { while (deleteWait.value != DeleteWait.GALLOG) delay(5) }
        delay(1_200)
        val speed = controller.methodSpeedPerHour.value
        assertTrue(speed > 0)
        delay(2_200)
        assertEquals(DeleteWait.GALLOG, deleteWait.value)
        assertEquals(speed, controller.methodSpeedPerHour.value)
        withTimeout(20_000) { while (controller.isDeleting.value) delay(5) }
        assertTrue(controller.isCompleted.value)
    }

    /** 다른 기능이 막힘을 만난 직후여도, 삭제의 글 보기가 서버 오류 한 번 받은 것은 막힘으로 멈추지 않는다. 막힌 뒤 오류만 이어져도 막힘으로 멈춘다. */
    @Test
    fun onlyItsOwnGiveUpCountsAsABlock() = runBlocking {
        suspend fun reasonWhen(view: (Int) -> FakeDc.Reply): Pair<String?, Int> {
            var views = 0
            val route = dc.route
            dc.route = { request -> if ("/view" in request.url.encodedPath) view(++views) else route(request) }
            assertTrue(controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false,
                viewFilterEnabled = true, minViewToKeep = 5))
            withTimeout(30_000) { delay(30); while (controller.isDeleting.value) delay(5) }
            dc.route = route
            return controller.stopReason.value to views
        }
        fun pace() = com.dccleaner.app.network.CommentListPace(gapMillis = 0, pauseMillis = 50, giveUpMillis = 2_000)
            .also { com.dccleaner.app.network.CommentListPace.boardPages = it }
        pace().blocked()
        assertEquals(FAILURE_STREAK_PAUSE_MESSAGE to 2 * FAILURE_STREAK_MAX, reasonWhen { FakeDc.Reply(500, "") })
        pace()
        assertEquals(BOARD_BLOCKED_PAUSE_MESSAGE, reasonWhen { if (it == 1) FakeDc.ok("") else FakeDc.Reply(500, "") }.first)
        assertEquals(0, gallog.deleteCalls.size)
    }

    /** 글 보기가 오래 막히면 글마다 다시 기다리지 않고 첫 포기에서 멈추며, 확인 못 한 글은 지우지도 못 지움으로 넘기지도 않는다. */
    @Test
    fun aLongPostPageBlockStopsAtTheFirstPost() = runBlocking {
        var views = 0
        val route = dc.route
        dc.route = { request -> if ("/view" in request.url.encodedPath) { views++; FakeDc.ok("") } else route(request) }
        com.dccleaner.app.network.CommentListPace.boardPages = com.dccleaner.app.network.CommentListPace(gapMillis = 0, pauseMillis = 100, giveUpMillis = 300)
        assertTrue(controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false,
            viewFilterEnabled = true, minViewToKeep = 5))
        withTimeout(20_000) { delay(30); while (controller.isDeleting.value) delay(5) }
        assertEquals(BOARD_BLOCKED_PAUSE_MESSAGE, controller.stopReason.value)
        assertTrue(views in 2..5, "$views")
        assertTrue(gallog.deleteCalls.isEmpty())
        assertEquals(0, controller.itemCounts.value.failed)
        assertEquals(DeleteWait.NONE, deleteWait.value)
    }

    @Test
    fun emptyDeleteRepliesOnlyExcludeThatPostAsBefore() = runBlocking {
        // 삭제(POST) 빈 응답은 연달아 와도 막힘이 아니다: 그 글만 제외(못 지움)하고 끝까지 지운다(예전 그대로).
        gallog.deleteReply = { no -> if (no == "3" || no == "4") FakeDc.ok("") else null }
        run()
        assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
        assertFalse(GallogWork.isBlocked)
        assertEquals(listOf("3", "4"), controller.runResult.value?.failures?.postNumbers?.sorted())
        assertEquals(listOf("3", "4"), gallog.items.filter { it.text == "지울 글" }.map { it.no.toString() }.sorted())
    }
}

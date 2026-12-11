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

/** 일반 삭제가 갤로그 막힘(200 + 빈 본문)을 만나면: 지금처럼 멈추되 언제 다시 시작하면 되는지 알리고, 지울 글 고르기는 그대로. 디시는 가짜. */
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

    @Test
    fun aBlockStopsTheDeleteWithWhenToRestartAndKeepsTheChoice() = runBlocking {
        // 45개 = 3쪽. 끝 쪽(오래된 5개, 모두 "지울 글")을 지운 뒤 2쪽 목록이 막힌다.
        gallog.homeBlank = true
        gallog.beforeList = { _, _, page -> if (page == 2) FakeDc.ok("") else null }
        run()
        assertFalse(controller.isCompleted.value)
        assertEquals("디시가 갤로그를 잠시 막았어요 · 약 20분 뒤 다시 시작해 주세요", controller.stopReason.value)
        val deleted = gallog.deleteCalls.toList()
        assertEquals(5, deleted.size)
        assertEquals((1..5).map(Int::toString), deleted.sorted())
        // 막혀서 못 지운 것으로 남긴 글은 없다(다시 시작하면 다시 본다). 멈춘 화면의 개수로 본다(멈춘 작업은 runResult가 없다).
        assertEquals(5, controller.itemCounts.value.deleted)
        assertEquals(0, controller.itemCounts.value.failed)
    }

    @Test
    fun alreadyBlockedStopsAtOnceWithoutAnyRequest() = runBlocking {
        // 다른 기능(리캡 등)이 막힘을 만났다.
        gallog.homeBlank = true
        gallog.beforeList = { _, _, _ -> FakeDc.ok("") }
        cleaner.readGallogList("", "posting", 1, cachePostData = false)
        gallog.beforeList = { _, _, _ -> null }
        val sent = dc.requests.size
        run()
        assertTrue(controller.stopReason.value!!.startsWith("디시가 갤로그를 잠시 막았어요 · 약 "))
        assertEquals(sent, dc.requests.size)
        assertTrue(gallog.deleteCalls.isEmpty())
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

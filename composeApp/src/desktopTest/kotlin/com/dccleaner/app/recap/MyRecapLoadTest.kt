package com.dccleaner.app.recap

import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.network.FakeGallog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.time.LocalDate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 내 갤로그 목록 읽기. 디시는 가짜(FakeDc)로 대신하고 실제 Cleaner의 목록 읽기·HTML 풀기를 그대로 쓴다. */
class MyRecapLoadTest {
    private val from = LocalDate.of(2026, 1, 1)
    private val gallog = FakeGallog("tester")
    private val dc = FakeDc { request -> gallog.route(request) ?: FakeDc.ok("<html></html>") }
    private val cleaner = Cleaner().also { FakeDc.attach(it, dc, "tester") }

    @AfterTest fun close() = FakeDc.close(dc)

    private suspend fun read(type: String, onIdle: () -> Unit = {}) = readRecapEntries(
        from, fetch = { cleaner.getPostList("", type, it, cachePostData = false) }, awaitIdle = onIdle,
        pageDelayMillis = 0, retryDelayMillis = 0
    )

    private fun listRequests(type: String) = dc.count { "/tester/$type/index" in it }

    @Test
    fun stopsAtTheFirstPageThatIsAllBeforeTheYear() = runBlocking {
        gallog.add("posting", "1", "옛날 갤러리", "old", 30, LocalDate.of(2025, 6, 1))
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 50, LocalDate.of(2026, 3, 1), text = "롤토체스 질문")
        var idleChecks = 0
        val entries = read("posting") { idleChecks++ }
        assertEquals(50, entries.size)
        assertTrue(entries.all { it.gallery == "싱글벙글" && it.text == "롤토체스 질문" && it.date == LocalDate.of(2026, 3, 1) })
        // 줄 주소의 갤 id·글 번호를 살리고, 갤로그처럼 최신(번호 큰 것) 먼저 모은다.
        assertTrue(entries.all { it.galleryId == "singlebungle" && it.kind == com.dccleaner.app.ranking.GalleryKind.MAJOR })
        assertEquals(entries.mapNotNull { it.postNo }.sortedDescending(), entries.map { it.postNo })
        // 20개씩: 1·2쪽 올해, 3쪽 섞임, 4쪽 모두 작년에서 멈춘다(5쪽은 읽지 않는다).
        assertEquals(4, listRequests("posting"))
        assertEquals(4, idleChecks)
    }

    @Test
    fun leavesOutEntriesAfterTheRangeEnd() = runBlocking {
        // 1월 1~10일의 지난해 리캡: 올해 1월 글이 목록 앞에 있어도 "찾은 수"에 넣지 않는다.
        gallog.add("posting", "1", "싱글벙글", "singlebungle", 5, LocalDate.of(2026, 6, 1))
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate.of(2027, 1, 3))
        val entries = readRecapEntries(
            from, LocalDate.of(2026, 12, 31), fetch = { cleaner.getPostList("", "posting", it, cachePostData = false) },
            pageDelayMillis = 0, retryDelayMillis = 0
        )
        assertEquals(5, entries.size)
        assertTrue(entries.all { it.date.year == 2026 })
    }

    @Test
    fun emptyGallogEndsOnTheFirstPage() = runBlocking {
        assertEquals(0, read("comment").size)
        assertEquals(1, listRequests("comment"))
    }

    @Test
    fun readsToThePastEndPageWhenEverythingIsThisYear() = runBlocking {
        gallog.add("comment", "2", "싱글벙글", "singlebungle", 25, LocalDate.of(2026, 2, 1))
        assertEquals(25, read("comment").size)
        // 1·2쪽 다음 3쪽은 끝을 넘은 쪽(빈 목록)이라 멈춘다.
        assertEquals(3, listRequests("comment"))
    }

    @Test
    fun loggedOutPageFailsAfterRetries() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 5, LocalDate.of(2026, 3, 1))
        gallog.loggedIn = false
        assertFailsWith<RecapLoadException> { read("posting") }
        assertEquals(3, listRequests("posting"))
    }

    @Test
    fun blockedPageIsNotRetriedAndIdleIsCheckedAfterTheWait() = runBlocking {
        val events = mutableListOf<String>()
        assertFailsWith<RecapLoadException> {
            readRecapEntries(from, fetch = { events += "fetch"; com.dccleaner.app.model.PostListResult.Blocked },
                awaitIdle = { events += "idle" }, pageDelayMillis = 0, retryDelayMillis = 0)
        }
        assertEquals(listOf("idle", "fetch"), events)
    }

    @Test
    fun cancelledRunDoesNotComeBack() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate.of(2026, 3, 1))
        MyRecapRunner.start(cleaner, today = LocalDate.of(2026, 12, 7))
        MyRecapRunner.cancel()
        kotlinx.coroutines.delay(3_000)
        assertIs<MyRecapState.Idle>(MyRecapRunner.state.value)
        Unit
    }

    @Test
    fun runnerBuildsTheRecapAndExplainsAnExpiredLogin() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate.of(2026, 3, 1))
        gallog.add("comment", "3", "롤토체스", "tft", 7, LocalDate.of(2026, 4, 2))
        MyRecapRunner.start(cleaner, today = LocalDate.of(2026, 12, 7))
        val done = withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done || it is MyRecapState.Failed } }
        assertIs<MyRecapState.Done>(done)
        assertEquals(3, done.recap.posts)
        assertEquals(7, done.recap.comments)
        assertEquals("롤토체스", done.recap.topGalleries.first().name)

        gallog.loggedIn = false
        MyRecapRunner.clear()
        MyRecapRunner.start(cleaner, today = LocalDate.of(2026, 12, 7))
        val failed = withTimeout(60_000) { MyRecapRunner.state.first { it is MyRecapState.Failed } }
        assertIs<MyRecapState.Failed>(failed)
        assertEquals("로그인이 풀렸어요. 로그아웃한 뒤 다시 로그인하면 만들 수 있어요", failed.message)
        assertTrue(failed.loginExpired)
        MyRecapRunner.clear()
    }

    @Test
    fun waitsWhileThisAccountsFastJobRunsAndThenReads() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate.of(2026, 3, 1))
        MyRecapRunner.setFastBusy(true)
        try {
            MyRecapRunner.start(cleaner, today = LocalDate.of(2026, 12, 7))
            val waiting = withTimeout(10_000) { MyRecapRunner.state.first { it is MyRecapState.Loading && it.waiting } }
            assertIs<MyRecapState.Loading>(waiting)
            assertEquals(null, waiting.etaSeconds)
            kotlinx.coroutines.delay(1_500)
            // 기다리는 동안은 목록을 받지 않는다.
            assertEquals(0, listRequests("posting"))
            MyRecapRunner.setFastBusy(false)
            val done = withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done || it is MyRecapState.Failed } }
            assertIs<MyRecapState.Done>(done)
            assertEquals(3, done.recap.posts)
        } finally {
            MyRecapRunner.setFastBusy(false)
            MyRecapRunner.clear()
        }
    }
}

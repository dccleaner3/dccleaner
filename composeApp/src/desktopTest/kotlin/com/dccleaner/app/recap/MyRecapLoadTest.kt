package com.dccleaner.app.recap

import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.network.FakeGallog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 내 갤로그 목록 읽기. 디시는 가짜(FakeDc)로 대신하고 실제 Cleaner의 목록 읽기·HTML 풀기를 그대로 쓴다. */
class MyRecapLoadTest {
    private val from = LocalDate(2026, 1, 1)
    private val gallog = FakeGallog("tester")
    private val dc = FakeDc { request -> gallog.route(request) ?: FakeDc.ok("<html></html>") }
    private val cleaner = Cleaner().also { FakeDc.attach(it, dc, "tester") }

    init {
        MyRecapRunner.pageDelayMillis = 0
        MyRecapRunner.retryDelays = List(5) { 0L }
        MyRecapRunner.calendarRetryDelays = List(2) { 0L }
    }

    @AfterTest fun close() {
        MyRecapRunner.pageDelayMillis = Cleaner.PAGE_REQUEST_DELAY
        MyRecapRunner.retryDelays = RECAP_RETRY_DELAYS
        MyRecapRunner.calendarRetryDelays = CALENDAR_RETRY_DELAYS
        FakeDc.close(dc)
    }

    private suspend fun read(type: String, onIdle: () -> Unit = {}) = readRecapEntries(
        from, fetch = { cleaner.readGallogList("", type, it, cachePostData = false) }, awaitIdle = onIdle,
        pageDelayMillis = 0, retryDelays = List(5) { 0L }
    )

    private fun listRequests(type: String) = dc.count { "/tester/$type/index" in it }

    @Test
    fun stopsAtTheFirstPageThatIsAllBeforeTheYear() = runBlocking {
        gallog.add("posting", "1", "옛날 갤러리", "old", 30, LocalDate(2025, 6, 1))
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 50, LocalDate(2026, 3, 1), text = "롤토체스 질문")
        var idleChecks = 0
        val entries = read("posting") { idleChecks++ }
        assertEquals(50, entries.size)
        assertTrue(entries.all { it.gallery == "싱글벙글" && it.text == "롤토체스 질문" && it.date == LocalDate(2026, 3, 1) })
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
        gallog.add("posting", "1", "싱글벙글", "singlebungle", 5, LocalDate(2026, 6, 1))
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate(2027, 1, 3))
        val entries = readRecapEntries(
            from, LocalDate(2026, 12, 31), fetch = { cleaner.readGallogList("", "posting", it, cachePostData = false) },
            pageDelayMillis = 0, retryDelays = emptyList()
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
        gallog.add("comment", "2", "싱글벙글", "singlebungle", 25, LocalDate(2026, 2, 1))
        assertEquals(25, read("comment").size)
        // 1·2쪽 다음 3쪽은 끝을 넘은 쪽(빈 목록)이라 멈춘다.
        assertEquals(3, listRequests("comment"))
    }

    @Test
    fun loggedOutPageStopsAtOnce() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 5, LocalDate(2026, 3, 1))
        gallog.loggedIn = false
        gallog.privateGallog = false
        val stop = assertFailsWith<RecapStop> { read("posting") }
        // 로그인이 풀린 화면은 다시 받아도 같아 3·10·30·60·120초를 기다리지 않는다.
        assertTrue(stop.loggedOut)
        assertEquals(1, listRequests("posting"))
    }

    @Test
    fun brokenPageIsRetriedFiveTimes() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 5, LocalDate(2026, 3, 1))
        gallog.beforeList = { _, _, _ -> FakeDc.Reply(500, "") }
        val stop = assertFailsWith<RecapStop> { read("posting") }
        assertEquals("HTTP 500", stop.reason)
        // 처음 + 다시 받기 5번(3·10·30·60·120초).
        assertEquals(6, listRequests("posting"))
    }

    @Test
    fun loggedOutPrivateGallogStopsAtOnceAndSaysSo() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 5, LocalDate(2026, 3, 1))
        gallog.loggedIn = false
        val stop = assertFailsWith<RecapStop> { read("posting") }
        assertTrue(stop.privateGallog)
        // 비공개로 보이는 쪽은 다시 받아도 같아 두드리지 않는다.
        assertEquals(1, listRequests("posting"))
    }

    @Test
    fun blockedPageIsNotRetriedAndIdleIsCheckedAfterTheWait() = runBlocking {
        val events = mutableListOf<String>()
        val stop = assertFailsWith<RecapStop> {
            readRecapEntries(from, fetch = { events += "fetch"; com.dccleaner.app.network.GallogListRead(com.dccleaner.app.model.PostListResult.Blocked, "403") },
                awaitIdle = { events += "idle" }, pageDelayMillis = 0, retryDelays = List(5) { 0L })
        }
        assertTrue(stop.blocked)
        assertEquals(listOf("idle", "fetch"), events)
    }

    @Test
    fun cancelledRunDoesNotComeBack() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate(2026, 3, 1))
        MyRecapRunner.start(cleaner, today = LocalDate(2026, 12, 7))
        MyRecapRunner.cancel()
        kotlinx.coroutines.delay(3_000)
        assertIs<MyRecapState.Idle>(MyRecapRunner.state.value)
        Unit
    }

    @Test
    fun runnerBuildsTheRecapAndExplainsAnExpiredLogin() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate(2026, 3, 1))
        gallog.add("comment", "3", "롤토체스", "tft", 7, LocalDate(2026, 4, 2))
        MyRecapRunner.start(cleaner, today = LocalDate(2026, 12, 7))
        val done = withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done || it is MyRecapState.Failed } }
        assertIs<MyRecapState.Done>(done)
        assertEquals(3, done.recap.posts)
        assertEquals(7, done.recap.comments)
        assertEquals("롤토체스", done.recap.topGalleries.first().name)

        gallog.loggedIn = false
        gallog.privateGallog = false
        MyRecapRunner.clear()
        MyRecapRunner.start(cleaner, today = LocalDate(2026, 12, 7))
        val failed = withTimeout(60_000) { MyRecapRunner.state.first { it is MyRecapState.Failed } }
        assertIs<MyRecapState.Failed>(failed)
        assertEquals("로그인이 풀려 갤로그를 읽을 수 없어요. 다시 로그인하면 바로 만들 수 있어요", failed.message)
        assertTrue(failed.loginExpired)
        MyRecapRunner.clear()
    }

    @Test
    fun waitsWhileThisAccountsFastJobRunsAndThenReads() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate(2026, 3, 1))
        MyRecapRunner.setFastBusy(true)
        try {
            MyRecapRunner.start(cleaner, today = LocalDate(2026, 12, 7))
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

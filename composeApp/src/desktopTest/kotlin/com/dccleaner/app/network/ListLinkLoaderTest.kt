package com.dccleaner.app.network

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 명단 링크를 여러 개 넣어도 사이트의 429에 실패하지 않는다(사용자 2026-12-24 pastebin). */
class ListLinkLoaderTest {
    private val waits = mutableListOf<Long>()
    private val asked = mutableListOf<String>()

    private fun load(links: List<String>, loaded: MutableMap<String, String> = mutableMapOf(), reply: (String) -> String) = runBlocking {
        loadListLinks(links, loaded, {}, wait = { waits += it }) { asked += it; reply(it) }
    }

    @Test
    fun blockedLinkWaitsWhileTheRestAreRead() {
        var blocked = 2
        val texts = load(listOf("a", "b", "c", "a")) { if (it == "b" && blocked-- > 0) throw ListSiteBusyException(429) else "id-$it" }
        assertEquals(listOf("id-a", "id-b", "id-c", "id-a"), texts, "넣은 순서대로")
        assertEquals(listOf("a", "b", "c", "b", "b"), asked, "나머지부터 읽고 막힌 링크만 다시, 같은 링크는 한 번만")
        assertEquals(listOf(LIST_LINK_GAP_MS, LIST_LINK_GAP_MS) + LIST_LINK_RETRY_MS.take(2), waits)
    }

    @Test
    fun stopsTheRoundWhenTheWholeSiteBlocksThenStartsFromUntried() {
        var calls = 0
        val texts = load(listOf("a", "b", "c", "d")) { if (calls++ < 3) throw ListSiteBusyException(429) else it }
        assertEquals(listOf("a", "b", "c", "d"), texts)
        assertEquals(listOf("a", "b", "c", "d", "a", "b", "c"), asked)
    }

    @Test
    fun pressingAgainReadsOnlyWhatIsLeft() {
        val loaded = mutableMapOf<String, String>()
        val e = assertFailsWith<IllegalStateException> { load(listOf("a", "b", "c"), loaded) { if (it == "b") throw ListSiteBusyException(429) else it } }
        assertTrue(" 2번째 링크를 못 읽었어요" in e.message!!, e.message)
        assertEquals(1 + LIST_LINK_RETRY_MS.size, asked.count { it == "b" })
        asked.clear()
        assertEquals(listOf("a", "b", "c"), load(listOf("a", "b", "c"), loaded) { it })
        assertEquals(listOf("b"), asked)
    }

    @Test
    fun otherErrorsFailAtOnce() {
        assertFailsWith<IllegalStateException> { load(listOf("a")) { error("404") } }
        assertEquals(1, asked.size)
        assertEquals(emptyList(), waits)
    }

    @Test
    fun allBrokenLinksAreReportedTogetherAndTheRestIsKept() {
        val loaded = mutableMapOf<String, String>()
        val e = assertFailsWith<IllegalStateException> { load(listOf("a", "b", "c", "d"), loaded) { if (it == "b" || it == "d") error("404") else it } }
        assertEquals("2, 4번째 링크를 불러오지 못했어요: 404", e.message)
        assertEquals(setOf("a", "c"), loaded.keys)
    }

    @Test
    fun offlineIsReportedAfterAFewLinks() {
        assertFailsWith<IllegalStateException> { load((1..30).map { "l$it" }) { error("연결 안 됨") } }
        assertEquals(3, asked.size)
    }

    @Test
    fun fetcherReportsBusySites() {
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/") { x ->
                val body = "user1\nuser2".toByteArray()
                x.sendResponseHeaders(x.requestURI.path.drop(1).toInt(), body.size.toLong()); x.responseBody.use { it.write(body) }
            }
            start()
        }
        try {
            fun get(status: Int) = GuestbookUserListFetcher.fetchOnce("http://127.0.0.1:${server.address.port}/$status")
            assertEquals("user1\nuser2", get(200))
            assertEquals(listOf(429, 503), listOf(429, 503).map { assertFailsWith<ListSiteBusyException> { get(it) }.status })
            assertFalse(assertFailsWith<IllegalStateException> { get(404) } is ListSiteBusyException)
        } finally { server.stop(0) }
    }

    @Test
    fun httpIsTriedUnlessTheSiteSaysTooMany() {
        fun first(https: () -> String, http: () -> String) =
            GuestbookUserListFetcher.fetchFirst(listOf("https", "http")) { asked += it; if (it == "https") https() else http() }
        assertEquals("ok", first({ throw ListSiteBusyException(503) }, { "ok" }))
        assertFailsWith<ListSiteBusyException> { first({ error("연결 안 됨") }, { throw ListSiteBusyException(503) }) }
        asked.clear()
        assertFailsWith<ListSiteBusyException> { first({ throw ListSiteBusyException(429) }, { "ok" }) }
        assertEquals(listOf("https"), asked)
    }
}

package com.dccleaner.app.dm

import kotlinx.coroutines.runBlocking
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

/** 실제로 접속하지 않고 응답만 가짜로 준다. */
class LinkReaderTest {
    private val asked = CopyOnWriteArrayList<String>()
    private fun reader(answer: (String) -> Pair<Int, String>) = LinkReader(OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url.toString(); asked += url
        assertNull(chain.request().header("Cookie"))
        val (code, text) = answer(url)
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("").apply { if (code == 302) header("Location", text) }
            .header("Content-Type", "text/html").body((if (code == 302) "" else text).toResponseBody("text/html".toMediaType())).build()
    })
    private val page = """<meta property="og:title" content="제목">"""

    @Test fun shortLinksAreFollowedButNotIntoDcOrTheHome() = runBlocking {
        assertEquals("제목", reader { if ("short" in it) 302 to "https://example.com/a" else 200 to page }.title("https://short.kr/1"))
        for (to in listOf("https://192.168.0.1/", "http://127.0.0.1:8080/", "https://127%2e0.0.1/", "https://[fd00::1]/", "https://[::ffff:10.0.0.1]/", "https://gall.dcinside.com/", "https://gall.dcinside.com./board", "http://example.com/")) {
            asked.clear()
            assertNull(reader { if ("short" in it) 302 to to else 200 to page }.title("https://short.kr/1"), to); assertEquals(listOf("https://short.kr/1"), asked.toList(), to)
        }
        asked.clear(); assertNull(reader { 302 to "https://short.kr/again" }.title("https://short.kr/1")); assertEquals(5, asked.size)
    }

    @Test fun aSlowOrHostilePageIsGivenUpInTime() = runBlocking {
        for (answer in listOf<(String) -> Pair<Int, String>>({ Thread.sleep(4_000); 200 to page }, { 200 to "<meta ".repeat(90_000) })) {
            val began = System.nanoTime()
            assertNull(reader(answer).title("https://example.com/")); assertTrue((System.nanoTime() - began) / 1_000_000 < 3_000)
        }
    }

    @Test fun nothingMoreIsAskedAfterGivingUp() = runBlocking {
        assertNull(reader { Thread.sleep(1_200); 302 to "https://example.com/next" }.title("https://example.com/"))
        val sofar = asked.size; Thread.sleep(2_500); assertEquals(sofar, asked.size)
    }

    @Test fun homeAddressesAreRefusedByName() {
        for (ip in listOf("127.0.0.1", "10.0.0.1", "192.168.0.1", "169.254.1.1", "100.64.0.1", "100.127.1.1", "fd00::1", "::1", "0.0.0.0")) assertTrue(LinkReader.OutsideOnly.inside(InetAddress.getByName(ip)), ip)
        for (ip in listOf("8.8.8.8", "100.128.0.1", "2001:4860:4860::8888")) assertFalse(LinkReader.OutsideOnly.inside(InetAddress.getByName(ip)), ip)
        assertFailsWith<java.net.UnknownHostException> { LinkReader.OutsideOnly.lookup("localhost") }
    }
}

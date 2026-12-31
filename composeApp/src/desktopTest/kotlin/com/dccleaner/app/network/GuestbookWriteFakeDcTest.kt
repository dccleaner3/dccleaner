package com.dccleaner.app.network

import java.util.concurrent.CopyOnWriteArrayList
import com.dccleaner.app.runtime.GuestbookExecutionRunner
import com.dccleaner.app.storage.GuestbookSentUserCache
import java.nio.file.Files
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 디시 방명록 서버만 가짜로 두고 실제 쓰기 요청·판정·로그인 풀림 멈춤을 돌린다. 진짜 디시에는 보내지 않는다. */
class GuestbookWriteFakeDcTest {
    private fun withFakeGallog(answer: (userId: String) -> Pair<Int, String>, block: suspend (Cleaner, List<String>) -> Unit) = runBlocking {
        val hits = Collections.synchronizedList(mutableListOf<String>())
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            // /{userId}/ajax/guestbook_ajax/write 만 받는다.
            val path = exchange.requestURI.path
            val userId = path.trim('/').substringBefore('/')
            val ok = exchange.requestMethod == "POST" && path.endsWith("/ajax/guestbook_ajax/write")
            val (code, body) = if (ok) { hits += userId; answer(userId) } else 404 to ""
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val cleaner = Cleaner().apply { guestbookBaseUrl = "http://127.0.0.1:${server.address.port}" }
            block(cleaner, hits)
        } finally { server.stop(0) }
    }

    @Test fun successFailureAndOddBodiesAreCountedHonestly() = withFakeGallog({ id ->
        when (id) {
            "ok1", "ok2" -> 200 to """{"result":"success"}"""
            "blocked" -> 200 to """{"result":"fail","msg":"허용된 사용자만 방명록을 작성할 수 있습니다."}"""
            "html" -> 200 to "<html><body>잠시 후 다시</body></html>"
            else -> 503 to ""
        }
    }) { cleaner, hits ->
        val dir = Files.createTempDirectory("guestbook-fake-dc").toFile()
        val cache = GuestbookSentUserCache(java.io.File(dir, GuestbookSentUserCache.DIRECTORY_NAME))
        val result = try {
            // PC 앱과 같은 기록 방식: 성공이라고 답한 사람만 이 계정 기록에 적는다.
            val result = GuestbookExecutionRunner.run(
                userIds = listOf("ok1", "blocked", "html", "down", "ok2"),
                message = "안녕하세요",
                send = cleaner::writeGuestbook,
                onResult = { id, ok -> if (ok) cache.append("me", listOf(id)) }
            )
            assertEquals(setOf("ok1", "ok2"), cache.loadUserIds("me")) // 못 보낸 사람은 보낸 기록에 안 들어간다
            result
        } finally { dir.deleteRecursively() }
        assertEquals(listOf("ok1", "blocked", "html", "down", "ok2"), hits.toList())
        assertEquals(2, result.successCount)
        assertEquals(3, result.failCount)
        assertEquals(listOf("html", "down"), result.failedIds) // 막아 둔 사람은 다시 보낼 목록에서 뺌
        assertEquals(
            mapOf(GuestbookSendResult.RECIPIENT_REFUSED_REASON to 1, GuestbookSendResult.UNKNOWN_REASON to 2),
            result.failReasons
        )
        assertNull(result.autoStopReason)
    }

    @Test fun secretSwitchSetsIsSecretAndTheRunLogStaysPublic() {
        val bodies = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val sent = exchange.requestBody.readBytes().decodeToString()
            if (exchange.requestURI.path.endsWith("guestbook_ajax/write")) bodies += sent
            val reply = """{"result":"fail"}""".toByteArray()
            exchange.sendResponseHeaders(200, reply.size.toLong())
            exchange.responseBody.use { it.write(reply) }
        }
        server.start()
        try {
            val cleaner = Cleaner().apply { guestbookBaseUrl = "http://127.0.0.1:${server.address.port}" }
            runBlocking {
                cleaner.writeGuestbook("you", "hi", secret = true)
                cleaner.writeGuestbook("you", "hi", secret = false)
                cleaner.writeGuestbook("you", "hi")
            }
            assertEquals(listOf("memo=hi&is_secret=1", "memo=hi&is_secret=0", "memo=hi&is_secret=0"), bodies.toList())
        } finally { server.stop(0) }
    }

    @Test fun withdrawnRecipientsDoNotStopSending() = withFakeGallog({ id ->
        if (id == "last") 200 to """{"result":"success"}"""
        else 500 to "<h1>An Error Was Encountered</h1><p>You have specified an invalid database connection group (gallog) in your config/database.php file.</p>"
    }) { cleaner, _ ->
        val result = GuestbookExecutionRunner.run((1..15).map { "gone$it" } + "last", "안녕", cleaner::writeGuestbook, sendGapMillis = 1)
        assertNull(result.autoStopReason)
        assertEquals(1, result.successCount)
        assertEquals(emptyList(), result.failedIds)
        assertEquals(mapOf(GuestbookSendResult.RECIPIENT_GONE_REASON to 15), result.failReasons)
    }

    @Test fun slowAnswersOverlapUpToFive() {
        val open = java.util.concurrent.atomic.AtomicInteger()
        val most = java.util.concurrent.atomic.AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val pool = java.util.concurrent.Executors.newCachedThreadPool()
        server.executor = pool
        server.createContext("/") { exchange ->
            most.accumulateAndGet(open.incrementAndGet(), ::maxOf)
            Thread.sleep(600)
            open.decrementAndGet()
            val reply = """{"result":"success"}""".toByteArray()
            exchange.sendResponseHeaders(200, reply.size.toLong())
            exchange.responseBody.use { it.write(reply) }
        }
        server.start()
        try {
            val cleaner = Cleaner().apply { guestbookBaseUrl = "http://127.0.0.1:${server.address.port}" }
            val ids = (1..12).map { "u$it" }
            // 실제 디시 주소가 아니면 갤로그 문을 지나지 않아 문은 GallogGateTest에서 따로 본다.
            val result = runBlocking { GuestbookExecutionRunner.run(ids, "안녕", cleaner::writeGuestbook) }
            assertEquals(12, result.successCount)
            assertEquals(5, most.get())
        } finally { server.stop(0); pool.shutdownNow() }
    }

    @Test fun loggedOutAnswersStopSoon() = withFakeGallog({ id ->
        if (id == "first") 200 to """{"result":"success"}"""
        else 200 to """{"result":"fail","msg":"로그인 후 이용해 주세요."}"""
    }) { cleaner, hits ->
        val ids = listOf("first") + (1..50).map { "u$it" }
        val result = GuestbookExecutionRunner.run(userIds = ids, message = "안녕", send = cleaner::writeGuestbook, loginAlive = { false })
        assertTrue(hits.size <= 1 + 3 + 5, "${hits.size}")
        assertEquals(GuestbookExecutionRunner.LOGIN_LOST_REASON, result.autoStopReason)
        assertEquals(hits.size, result.done)
        assertEquals(1, result.successCount)
    }
}

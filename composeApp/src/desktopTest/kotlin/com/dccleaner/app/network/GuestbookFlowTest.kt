package com.dccleaner.app.network

import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.GuestbookSendResult
import com.dccleaner.app.runtime.GuestbookDraft
import com.dccleaner.app.runtime.GuestbookDrafts
import com.dccleaner.app.runtime.GuestbookExecutionRunner
import com.dccleaner.app.runtime.ResultFiles
import com.dccleaner.app.storage.GuestbookSentRecorder
import com.dccleaner.app.storage.GuestbookSentUserCache
import com.dccleaner.app.ui.guestbook.filterUnsentUsers
import com.dccleaner.app.ui.guestbook.guestbookRecipientIds
import com.dccleaner.app.ui.screen.guestbookKeepIds
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** QA(flow-b) 임시 테스트: 방명록 보내기 흐름. 디시 대신 로컬 가짜 서버만 쓴다. */
class GuestbookFlowTest {

    private fun <T> withGallog(handler: (id: String, ex: com.sun.net.httpserver.HttpExchange) -> Unit, block: suspend (Cleaner) -> T): T {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { ex ->
            ex.requestBody.readBytes()
            handler(ex.requestURI.path.trim('/').substringBefore('/'), ex)
        }
        server.start()
        try {
            return runBlocking { block(Cleaner().apply { guestbookBaseUrl = "http://127.0.0.1:${server.address.port}" }) }
        } finally { server.stop(0) }
    }

    private fun com.sun.net.httpserver.HttpExchange.ok() {
        val body = """{"result":"success"}""".toByteArray()
        sendResponseHeaders(200, body.size.toLong()); responseBody.use { it.write(body) }
    }

    /**
     * 디시가 글을 적은 뒤 응답 없이 연결을 끊었다(응답 유실, 이어 쓰던 연결). 앱의 HTTP 클라이언트가 같은 POST를 몰래 다시 보내
     * 받는 사람 방명록에 같은 글이 두 번 남는다.
     */
    @Test
    fun aLostResponseMakesTheHttpClientPostTheGuestbookTwice() {
        val writes = Collections.synchronizedList(mutableListOf<String>())
        val lostOnce = Collections.synchronizedSet(mutableSetOf<String>())
        val result = withGallog({ id, ex ->
            writes += id // 디시가 글을 적었다
            if (id == "lost" && lostOnce.add(id)) ex.close() else ex.ok()
        }) { cleaner -> GuestbookExecutionRunner.run(listOf("ok1", "lost", "ok2"), "안녕", cleaner::writeGuestbook) }
        println("QA lost: writes=$writes failed=${result.failedIds} success=${result.successCount}")
        assertEquals(1, writes.count { it == "lost" }, "같은 사람에게 두 번 썼다(앱은 한 번 보냄): $writes")
    }

    /**
     * 디시(앞단)가 글을 적고 502를 줬다 → "보냈는지 확인하지 못함"(실패로 셈) → 진행 창 "다시 보낼 N명 받는 사람에 넣기"
     * → 보낸 기록으로 거름(기록에 없음) → 다시 보냄. 확인 못 한 사람도 다시 보내기에 들어가 두 번 쓸 수 있다(설계 확인용).
     */
    @Test
    fun unknownResultIsOfferedForRetryAndCanWriteTwice() {
        val writes = Collections.synchronizedList(mutableListOf<String>())
        val badOnce = Collections.synchronizedSet(mutableSetOf<String>())
        val dir = Files.createTempDirectory("qa-gb").toFile()
        try {
            withGallog({ id, ex ->
                writes += id
                if (id == "u502" && badOnce.add(id)) { ex.sendResponseHeaders(502, -1); ex.close() } else ex.ok()
            }) { cleaner ->
                val cache = GuestbookSentUserCache(File(dir, GuestbookSentUserCache.DIRECTORY_NAME))
                val rec = GuestbookSentRecorder(cache, "me")
                val first = GuestbookExecutionRunner.run(listOf("ok1", "u502"), "안녕", cleaner::writeGuestbook, rec::record)
                rec.flush()
                assertEquals(listOf("u502"), first.failedIds)
                val retry = filterUnsentUsers(guestbookRecipientIds(first.failedIds.joinToString("\n")).distinct(), cache.loadUserIds("me"))
                GuestbookExecutionRunner.run(retry.userIdsToSend, "안녕", cleaner::writeGuestbook)
            }
            println("QA 502: writes=$writes")
            assertEquals(2, writes.count { it == "u502" }) // 기록용: 두 번 씀(설계상 그럴 수 있음)
        } finally { dir.deleteRecursively() }
    }

    /** 5만 명 명단: 절반 실패(번갈아). 보내기 루프 자체가 느려지지 않는지. */
    @Test
    fun fiftyThousandRecipientsThroughTheSendPath(): Unit = runBlocking {
        val text = (1..50_000).joinToString("\n") { "user$it" }
        val t0 = System.nanoTime()
        val ids = guestbookRecipientIds(text).distinct()
        val sent = (1..50_000 step 2).mapTo(HashSet()) { "USER$it" } // 예전 기록(대문자) 절반
        val filtered = filterUnsentUsers(ids, sent)
        assertEquals(25_000, filtered.skippedCount)
        val tFilter = (System.nanoTime() - t0) / 1_000_000
        var progressCalls = 0
        val t1 = System.nanoTime()
        val result = GuestbookExecutionRunner.run(
            userIds = filtered.userIdsToSend,
            message = "m",
            send = { id, _ -> if (id.takeLast(1).toInt() % 4 == 0) GuestbookSendResult.Unknown() else GuestbookSendResult.Sent },
            sendGapMillis = 0,
            onProgress = { progressCalls++ }
        )
        val tRun = (System.nanoTime() - t1) / 1_000_000
        val keep = guestbookKeepIds(filtered.userIdsToSend, result.done, result.total, result.failedIds, autoStopped = false)
        println("QA 50k: filter=${tFilter}ms run=${tRun}ms failed=${result.failedIds.size} progressCalls=$progressCalls keep=${keep?.size}")
        assertEquals(25_000, result.done)
        assertEquals(0, keep?.size)
        assertTrue(tRun < 10_000, "보내기 루프가 디시 요청 빼고도 ${tRun}ms")
    }

    /** 5만 명 초안이 저장·복원되는지(앱을 다시 켬). */
    @Test
    fun largeDraftSurvivesRestart() {
        val saved = ResultFiles.dir
        val dir = Files.createTempDirectory("qa-draft").toFile().also { ResultFiles.dir = it }
        try {
            val draft = GuestbookDraft((1..50_000).joinToString("\n") { "user$it" }, "안녕")
            GuestbookDrafts.save("me", draft)
            assertEquals(draft, GuestbookDrafts.load("me"))
        } finally {
            ResultFiles.dir = saved
            dir.deleteRecursively()
        }
    }

    /** 그만 보내기 뒤 "보내지 않은 N명만 남기기" → 다시 보내기: 이미 보낸 사람·현재 요청 사람은 다시 안 감. */
    @Test
    fun stopThenKeepUnsentThenSendAgain(): Unit = runBlocking {
        val dir = Files.createTempDirectory("qa-gb2").toFile()
        try {
            val cache = GuestbookSentUserCache(File(dir, GuestbookSentUserCache.DIRECTORY_NAME))
            val writes = mutableListOf<String>()
            var stop = false
            val ids = (1..10).map { "u$it" }
            val rec = GuestbookSentRecorder(cache, "me")
            val first = GuestbookExecutionRunner.run(ids, "m", { id, _ -> writes += id; if (id == "u4") stop = true; GuestbookSendResult.Sent },
                rec::record, shouldStop = { stop })
            rec.flush()
            val keep = guestbookKeepIds(ids, first.done, first.total, first.failedIds, autoStopped = first.autoStopReason != null)!!
            assertEquals((5..10).map { "u$it" }, keep)
            val again = filterUnsentUsers(guestbookRecipientIds(keep.joinToString("\n")).distinct(), cache.loadUserIds("me"))
            GuestbookExecutionRunner.run(again.userIdsToSend, "m", { id, _ -> writes += id; GuestbookSendResult.Sent })
            assertEquals(ids, writes)
        } finally { dir.deleteRecursively() }
    }

    /** 스스로 멈춤 → "보내지 않은 N명만 남기기"(실패한 사람 포함) → 막아 둔 사람은 빠지는지. */
    @Test
    fun autoStopKeepsFailedAndUnsentButNotRefused(): Unit = runBlocking {
        val ids = listOf("ok", "refused") + (1..12).map { "f$it" } + listOf("tail1", "tail2")
        val result = GuestbookExecutionRunner.run(ids, "m", { id, _ ->
            when {
                id == "ok" -> GuestbookSendResult.Sent
                id == "refused" -> GuestbookSendResult.Failed("x", recipientRefused = true)
                else -> GuestbookSendResult.Failed("로그인 후 이용해 주세요.")
            }
        }, loginAlive = { false })
        assertEquals(GuestbookExecutionRunner.LOGIN_LOST_REASON, result.autoStopReason)
        val keep = guestbookKeepIds(ids, result.done, result.total, result.failedIds, autoStopped = true)!!
        assertEquals((1..12).map { "f$it" } + listOf("tail1", "tail2"), keep)
    }
}

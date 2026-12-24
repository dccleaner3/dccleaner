package com.dccleaner.app.runtime

import kotlin.test.assertTrue
import kotlinx.coroutines.withTimeoutOrNull
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.network.FakeGallog
import com.dccleaner.app.runtime.CommentMonitorConfig
import com.dccleaner.app.runtime.runCommentMonitor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.CookieManager
import java.net.HttpCookie
import java.net.URI
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * QA(흐름): 실제 Cleaner + 가짜 디시로 댓글 자동 정리를 돌린다.
 * 사용자가 도는 중에 규칙을 지우면, 그 뒤로는 지운 규칙에만 맞는 댓글을 지우면 안 된다.
 */
class CommentMonitorFlowTest {
    private class World {
        val gallog = FakeGallog("tester")
        /** 글 번호 → 댓글(번호, 내용). */
        val comments = mutableMapOf<String, MutableList<Pair<String, String>>>()
        val deleted = CopyOnWriteArrayList<String>()
        @Volatile var onDelete: (String) -> Unit = {}
        @Volatile var listCalls = 0
        @Volatile var deleteOk = true
        val dc = FakeDc { request ->
            gallog.route(request)?.let { return@FakeDc it }
            val path = request.url.encodedPath
            when {
                path == "/board/comment/" -> {
                    val no = FakeDc.form(request, "no").orEmpty()
                    val list = synchronized(comments) { comments[no].orEmpty().toList() }
                    FakeDc.ok("""{"total_cnt":${list.size},"comments":[""" + list.joinToString(",") { (id, memo) ->
                        """{"no":"$id","memo":"$memo","user_id":"stranger","name":"남","ip":"","del_yn":"N","nicktype":"20"}"""
                    } + "]}")
                }
                path == "/board/comment/comment_delete_submit" -> {
                    val id = FakeDc.form(request, "re_no").orEmpty()
                    deleted += id
                    onDelete(id)
                    FakeDc.ok("""{"result":$deleteOk}""")
                }
                else -> FakeDc.Reply(404, "")
            }
        }
        val cleaner = Cleaner().also { c ->
            FakeDc.attach(c, dc, "tester")
            val cookies = Cleaner::class.java.getDeclaredField("cookieManager").apply { isAccessible = true }.get(c) as CookieManager
            cookies.cookieStore.add(URI("https://gall.dcinside.com/"), HttpCookie("ci_c", "fake").apply { domain = ".dcinside.com"; path = "/" })
        }
    }

    /**
     * 확인 2에서 새 글 2개(댓글 'ㅋ' 든 것 3개)를 찾는다. 첫 댓글을 지우는 순간 사용자가 'ㅋ'을 빼고 '광고'로 바꾼다.
     * 바뀐 뒤에는 'ㅋ'만 든 댓글을 지우면 안 된다.
     */
    @Test fun removingARuleWhileDeletingStopsDeletingByThatRule(): Unit = runBlocking {
        val w = World()
        w.gallog.add("posting", "1", "갤", "g", 1)          // 켜기 전 글(기준)
        w.gallog.beforeList = { _, _, _ ->
            w.listCalls++
            if (w.listCalls == 2) {
                w.gallog.add("posting", "1", "갤", "g", 1)      // gallogNo 2 → postNo 1000002
                w.gallog.add("posting", "1", "갤", "g", 1)      // gallogNo 3 → postNo 1000003
                synchronized(w.comments) {
                    w.comments["1000003"] = mutableListOf("c1" to "ㅋㅋ", "c2" to "ㅋㅋㅋ")
                    w.comments["1000002"] = mutableListOf("c3" to "ㅋ 웃기네")
                }
            }
            null
        }
        val keywords = java.util.concurrent.atomic.AtomicReference(listOf("ㅋ"))
        w.onDelete = { if (it == "c1") keywords.set(listOf("광고")) }
        try {
            val job = launch(Dispatchers.IO) {
                runCommentMonitor({ CommentMonitorConfig(w.cleaner, keywords.get(), 1, 10, myUserId = "tester") },
                    nowMillis = { System.nanoTime() / 1_000_000 })
            }
            withTimeout(20_000) { while (w.listCalls < 3) delay(50) }
            job.cancelAndJoin()
            assertEquals(listOf("c1"), w.deleted.toList(), "규칙 'ㅋ'을 뺀 뒤에도 'ㅋ'만 든 댓글을 지움")
        } finally { FakeDc.close(w.dc) }
    }

    /** 같은 상황에서 규칙을 다 지워 감시를 끄면(화면은 작업을 취소) 첫 댓글 뒤로는 더 지우지 않는다. 대조용. */
    @Test fun stoppingWhileDeletingStopsAtOnce(): Unit = runBlocking {
        val w = World()
        w.gallog.add("posting", "1", "갤", "g", 1)
        w.gallog.beforeList = { _, _, _ ->
            w.listCalls++
            if (w.listCalls == 2) {
                w.gallog.add("posting", "1", "갤", "g", 1)
                synchronized(w.comments) { w.comments["1000002"] = mutableListOf("c1" to "ㅋㅋ", "c2" to "ㅋㅋㅋ", "c3" to "ㅋ") }
            }
            null
        }
        try {
            lateinit var job: kotlinx.coroutines.Job
            w.onDelete = { if (it == "c1") job.cancel() }
            job = launch(Dispatchers.IO) {
                runCommentMonitor({ CommentMonitorConfig(w.cleaner, listOf("ㅋ"), 1, 10, myUserId = "tester") },
                    nowMillis = { System.nanoTime() / 1_000_000 })
            }
            withTimeout(20_000) { job.join() }
            delay(1_500)
            assertEquals(listOf("c1"), w.deleted.toList())
        } finally { FakeDc.close(w.dc) }
    }

    /** 갤로그가 막혀 글 목록을 못 받는 동안에도, 막히기 전부터 지켜보던 글에 새로 달린 차단 댓글은 지운다. */
    @Test fun blockedGallogStillCleansThePostsAlreadyWatched(): Unit = runBlocking {
        val w = World()
        w.gallog.add("posting", "1", "갤", "g", 1)
        w.gallog.beforeList = { _, _, _ ->
            w.listCalls++
            when (w.listCalls) {
                2 -> { w.gallog.add("posting", "1", "갤", "g", 1); null }
                3 -> {
                    w.gallog.homeBlank = true
                    synchronized(w.comments) { w.comments["1000002"] = mutableListOf("c1" to "ㅋㅋ") }
                    FakeDc.ok("")
                }
                else -> null
            }
        }
        try {
            val job = launch(Dispatchers.IO) {
                runCommentMonitor({ CommentMonitorConfig(w.cleaner, listOf("ㅋ"), 1, 10, myUserId = "tester") },
                    nowMillis = { System.nanoTime() / 1_000_000 })
            }
            withTimeout(20_000) { while (w.listCalls < 3) delay(50) }
            withTimeoutOrNull(5_000) { while (w.deleted.isEmpty()) delay(50) }
            delay(1_500)
            job.cancelAndJoin()
            assertTrue(GallogWork.isBlocked)
            assertEquals(3, w.listCalls, "막힌 동안 갤로그에 요청을 보냄")
            assertEquals(listOf("c1"), w.deleted.toList(), "갤로그가 막히자 지켜보던 글의 댓글도 안 봄")
        } finally {
            GallogWork.resetForTest()
            FakeDc.close(w.dc)
        }
    }

    /** 막힌 동안 지울 것이 없던 확인은 성공도 실패도 아니다. 지우기를 거절당하면(로그인 풀림) 막힌 중에도 실패로 센다. */
    @Test fun blockedGallogCountsOnlyDeletesAsChecks(): Unit = runBlocking {
        suspend fun streakAfterBlock(deleteOk: Boolean, comment: String): Int {
            val w = World()
            w.deleteOk = deleteOk
            w.gallog.add("posting", "1", "갤", "g", 1)
            w.gallog.beforeList = { _, _, _ ->
                w.listCalls++
                when (w.listCalls) {
                    2 -> { w.gallog.add("posting", "1", "갤", "g", 1); null }
                    3 -> FakeDc.Reply(500, "") // 막히기 전 실패 하나
                    4 -> {
                        w.gallog.homeBlank = true
                        synchronized(w.comments) { w.comments["1000002"] = mutableListOf("c1" to comment) }
                        FakeDc.ok("")
                    }
                    else -> null
                }
            }
            try {
                val job = kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                    runCommentMonitor({ CommentMonitorConfig(w.cleaner, listOf("ㅋ"), 1, 10, myUserId = "tester") },
                        nowMillis = { System.nanoTime() / 1_000_000 })
                }
                withTimeout(20_000) { while (w.listCalls < 4) delay(50) }
                delay(500)
                job.cancelAndJoin()
                return CommentCleanerLog.state.value.failStreak
            } finally {
                GallogWork.resetForTest()
                FakeDc.close(w.dc)
            }
        }
        assertEquals(1, streakAfterBlock(deleteOk = true, comment = "안녕"))
        assertEquals(2, streakAfterBlock(deleteOk = false, comment = "ㅋㅋ"))
        assertEquals(0, streakAfterBlock(deleteOk = true, comment = "ㅋㅋ"))
    }
}

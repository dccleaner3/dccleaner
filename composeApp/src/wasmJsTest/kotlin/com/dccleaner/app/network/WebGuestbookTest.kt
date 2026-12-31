package com.dccleaner.app.network

import com.dccleaner.app.runtime.GuestbookExecutionRunner
import com.dccleaner.app.web.WebGuestbookSent
import com.dccleaner.app.web.WebReply
import com.dccleaner.app.web.fetchGuestbookUserList
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

@JsFun("(s) => decodeURIComponent(s.replace(/\\+/g, ' '))")
private external fun decode(s: String): String

private fun form(body: String): Map<String, String> =
    body.split('&').filter { it.isNotEmpty() }.associate { decode(it.substringBefore('=')) to decode(it.substringAfter('=', "")) }

/** 가짜 디시 방명록(갤로그 사이트). 진짜 디시에는 보내지 않는다. 받은 요청을 그대로 적는다. */
private class FakeGuestbook(val answer: (userId: String) -> WebReply) {
    class Sent(val url: String, val fields: Map<String, String>, val keys: List<String>, val referrer: String)
    val sent = mutableListOf<Sent>()

    fun cleaner(me: String = "me1", ciC: String? = "ci+tok/en") = WebCleaner(
        me, get = { WebReply(404, "", it) }, post = { u, _ -> WebReply(500, "", u) }, cookie = { if (it == "ci_c") ciC else null },
        today = { LocalDate(2026, 12, 14) },
        postFrom = { url, body, referrer ->
            sent += Sent(url, form(body), body.split('&').map { decode(it.substringBefore('=')) }, referrer)
            answer(url.removePrefix("https://gallog.dcinside.com/").substringBefore('/'))
        }
    )
}

class WebGuestbookTest {
    @Test fun writeSendsTheAppRequest() = runTest {
        val fake = FakeGuestbook { WebReply(200, """{"result":"success"}""", "") }
        assertEquals(GuestbookSendResult.Sent, fake.cleaner().writeGuestbook("you1", "안녕 & 반가워\n둘째 줄"))
        val s = fake.sent.single()
        assertEquals("https://gallog.dcinside.com/you1/ajax/guestbook_ajax/write", s.url)
        // 앱 Cleaner.writeGuestbook과 같은 칸·순서, Referer는 그 사람 방명록.
        assertEquals(listOf("ci_t", "memo", "is_secret"), s.keys)
        assertEquals(mapOf("ci_t" to "ci+tok/en", "memo" to "안녕 & 반가워\n둘째 줄", "is_secret" to "0"), s.fields)
        assertEquals("https://gallog.dcinside.com/you1/guestbook", s.referrer)
        // ci_c 쿠키가 없으면 ci_t 칸을 빼고 보낸다(앱과 같음).
        fake.cleaner(ciC = null).writeGuestbook("you1", "x")
        assertEquals(listOf("memo", "is_secret"), fake.sent.last().keys)
        assertEquals("0", fake.sent.last().fields["is_secret"])
        fake.cleaner().writeGuestbook("you1", "x", secret = true)
        assertEquals("1", fake.sent.last().fields["is_secret"])
    }

    /** 막힘(200·빈 본문): 글 보기는 기다렸다 다시 받고, 방명록 빈 답은 확인 못 함으로 두고 갤로그 첫 화면으로 막힘을 본다. */
    @Test fun blankAnswersAreBlocksLikeTheApp() = runTest {
        val saved = CommentListPace.boardPages
        CommentListPace.boardPages = CommentListPace(gapMillis = 0, pauseMillis = 0)
        try {
            var views = 0
            val home = mutableListOf<String>()
            val cleaner = WebCleaner("me1", get = { home += it; WebReply(200, "<html></html>", it) }, post = { u, _ -> WebReply(500, "", u) }, cookie = { null },
                boardGet = { url -> views++; if (views <= 3) WebReply(200, "", url) else WebReply(404, "", url) },
                postFrom = { url, _, _ -> WebReply(200, "", url) })
            assertEquals(0, cleaner.getPostDetails("https://gall.dcinside.com/board/view/?id=g&no=1")?.viewCount)
            assertEquals(4, views)
            assertEquals(GuestbookSendResult.Unknown(), cleaner.writeGuestbook("you1", "x"))
            assertEquals(listOf("https://gallog.dcinside.com/"), home)
        } finally { CommentListPace.boardPages = saved }
    }

    @Test fun answersAreJudgedLikeTheApp() = runTest {
        suspend fun judge(reply: WebReply) = FakeGuestbook { reply }.cleaner().writeGuestbook("you1", "x")
        assertEquals(GuestbookSendResult.Sent, judge(WebReply(200, """{"result":"success"}""", "")))
        assertEquals(GuestbookSendResult.Failed(GuestbookSendResult.RECIPIENT_REFUSED_REASON, recipientRefused = true),
            judge(WebReply(200, """{"result":"fail","msg":"허용된 사용자만 방명록을 작성할 수 있습니다."}""", "")))
        assertEquals(GuestbookSendResult.Failed("디시 답: 로그인 후 이용해 주세요."), judge(WebReply(200, """{"result":"fail","msg":"로그인 후 이용해 주세요."}""", "")))
        assertEquals(GuestbookSendResult.Failed(GuestbookSendResult.FAILED_WITHOUT_MESSAGE), judge(WebReply(200, """{"result":"fail"}""", "")))
        // result:"success"만 성공: 이상한 답·HTML·서버 오류·연결 안 됨은 확인 못 함.
        assertEquals(GuestbookSendResult.Unknown(), judge(WebReply(200, """{"result":"ok"}""", "")))
        assertEquals(GuestbookSendResult.Unknown(), judge(WebReply(200, "<html>잠시 후 다시</html>", "")))
        assertEquals(GuestbookSendResult.Unknown(), judge(WebReply(503, "", "")))
        assertEquals(GuestbookSendResult.Unknown(), judge(WebReply(0, "TypeError", "")))
    }

    /** 앱 GuestbookWriteFakeDcTest와 같은 사례: 성공만 기록, 막아 둔 사람은 다시 보낼 목록에서 뺌. */
    @Test fun successFailureAndOddBodiesAreCountedLikeTheApp() = runTest {
        val fake = FakeGuestbook { id ->
            when (id) {
                "ok1", "ok2" -> WebReply(200, """{"result":"success"}""", "")
                "blocked" -> WebReply(200, """{"result":"fail","msg":"허용된 사용자만 방명록을 작성할 수 있습니다."}""", "")
                "html" -> WebReply(200, "<html><body>잠시 후 다시</body></html>", "")
                else -> WebReply(503, "", "")
            }
        }
        val store = mutableMapOf<String, String>()
        val cache = WebGuestbookSent(read = { store[it] }, write = { k, v -> store[k] = v; true }, remove = { store.remove(it); true })
        val cleaner = fake.cleaner()
        val result = GuestbookExecutionRunner.run(
            userIds = listOf("ok1", "blocked", "html", "down", "ok2"), message = "안녕하세요", send = cleaner::writeGuestbook,
            onResult = { id, ok -> if (ok) cache.append("Me1", listOf(id)) }
        )
        assertEquals(setOf("ok1", "ok2"), cache.load("me1"))
        assertEquals(listOf("ok1", "blocked", "html", "down", "ok2"), fake.sent.map { it.url.substringAfter(".com/").substringBefore('/') })
        assertEquals(2, result.successCount)
        assertEquals(3, result.failCount)
        assertEquals(listOf("html", "down"), result.failedIds)
        assertEquals(mapOf(GuestbookSendResult.RECIPIENT_REFUSED_REASON to 1, GuestbookSendResult.UNKNOWN_REASON to 2), result.failReasons)
        assertNull(result.autoStopReason)
        assertTrue(cache.clear("me1"))
        assertEquals(emptySet(), cache.load("me1"))
    }

    @Test fun aLostLoginStopsLikeTheApp() = runTest {
        val fake = FakeGuestbook { id ->
            if (id == "first") WebReply(200, """{"result":"success"}""", "") else WebReply(200, """{"result":"fail","msg":"로그인 후 이용해 주세요."}""", "")
        }
        val cleaner = fake.cleaner()
        val result = GuestbookExecutionRunner.run(userIds = listOf("first") + (1..50).map { "u$it" }, message = "안녕", send = cleaner::writeGuestbook, loginAlive = { false })
        assertEquals(fake.sent.size, result.done)
        assertEquals(GuestbookExecutionRunner.LOGIN_LOST_REASON, result.autoStopReason)
        assertTrue(result.done <= 9)
    }

    @Test fun alreadySentPeopleAreSkipped() = runTest {
        val store = mutableMapOf<String, String>()
        val cache = WebGuestbookSent(read = { store[it] }, write = { k, v -> store[k] = v; true }, remove = { store.remove(it); true })
        cache.append("me1", listOf("a", " b "))
        cache.append("me1", listOf("c"))
        val gb = com.dccleaner.app.web.WebGuestbook(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default), cache)
        val filtered = gb.filterCached("me1", listOf("a", "x", "b", "c", "y"))
        assertEquals(listOf("x", "y"), filtered.userIdsToSend)
        assertEquals(3, filtered.skippedCount)
        // 다른 계정 기록은 따로.
        assertEquals(emptySet(), cache.load("other"))
    }

    // 기록을 못 읽으면 아무도 거르지 않은 채 보내지 말고 막는다(이미 보낸 사람에게 다시 보내지 않게).
    @Test fun unreadableSentRecordBlocksFiltering() = runTest {
        val cache = WebGuestbookSent(read = { error("못 읽음") }, write = { _, _ -> true }, remove = { true })
        val gb = com.dccleaner.app.web.WebGuestbook(kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default), cache)
        val e = assertFailsWith<IllegalStateException> { gb.filterCached("me1", listOf("a")) }
        assertEquals("보낸 기록을 확인하지 못했어요", e.message)
        // 개수 표시는 0으로 둔다.
        assertEquals(emptySet(), cache.load("me1"))
    }

    /** 앱 안드로이드 guestbook_stop_trace와 같게: 보내기 시작에 남기고 끝까지 가면 지운다(페이지가 닫혀 멈춘 것만 남는다). */
    @Test fun stopTraceIsLeftOnlyWhileSending() = runTest {
        val saved = mutableListOf<com.dccleaner.app.runtime.StopTrace?>()
        val sink = object : com.dccleaner.app.runtime.StopTraceSink {
            override fun save(trace: com.dccleaner.app.runtime.StopTrace?) { saved += trace }
            override fun markStopped() {}
        }
        val store = mutableMapOf<String, String>()
        val cache = WebGuestbookSent(read = { store[it] }, write = { k, v -> store[k] = v; true }, remove = { store.remove(it); true })
        val gb = com.dccleaner.app.web.WebGuestbook(this, cache, traces = sink)
        gb.start(FakeGuestbook { WebReply(200, """{"result":"success"}""", "") }.cleaner(), listOf("you1"), "안녕", secret = false, currentId = { "me1" })
        testScheduler.advanceUntilIdle()
        assertEquals("me1", saved.first()?.loginId)
        assertNull(saved.last())
        assertEquals(2, saved.size)
    }

    @Test fun startSendsTheChosenSecretValueToEveryone() = runTest {
        val fake = FakeGuestbook { WebReply(200, """{"result":"success"}""", "") }
        val gb = com.dccleaner.app.web.WebGuestbook(this, WebGuestbookSent(read = { null }, write = { _, _ -> true }, remove = { true }))
        gb.start(fake.cleaner(), listOf("you1", "you2"), "안녕", secret = true, currentId = { "me1" })
        gb.secret = false
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("1", "1"), fake.sent.map { it.fields["is_secret"] })
    }

    // 앱 GuestbookSentRecorder와 같다: 기록을 못 적었거나 못 읽은 사람은 다음 성공 때 다시 적고, 못 읽은 채 덮어써 지난 기록을 지우지 않는다.
    @Test fun sentRecordRetriesFailedSavesAndNeverOverwritesOnReadFailure() = runTest {
        val store = mutableMapOf("dcc-guestbook-sent:me1" to "old1\n")
        var readFails = true
        var writeFails = false
        val cache = WebGuestbookSent(read = { if (readFails) error("못 읽음") else store[it] },
            write = { k, v -> if (writeFails) false else { store[k] = v; true } }, remove = { store.remove(it); true })
        assertFalse(cache.append("me1", listOf("x")))
        assertEquals("old1\n", store["dcc-guestbook-sent:me1"])
        readFails = false
        writeFails = true
        var calls = 0
        val gb = com.dccleaner.app.web.WebGuestbook(this, cache)
        gb.start(FakeGuestbook { calls++; if (calls == 2) writeFails = false; WebReply(200, """{"result":"success"}""", "") }.cleaner(),
            listOf("you1", "you2", "you3"), "안녕", secret = false, currentId = { "me1" })
        testScheduler.advanceUntilIdle()
        assertEquals(setOf("old1", "you1", "you2", "you3"), cache.load("me1"))
    }

    @Test fun userListLinkIsReadLikeTheApp() = runTest {
        assertEquals("a1\nb2", extractUserListText("<html><body><pre>\n a1 \n\n b2\n</pre></body></html>"))
        assertEquals("a1\nb2", extractUserListText("a1\r\n\r\nb2\n"))
        assertFailsWith<IllegalArgumentException> { fetchGuestbookUserList("ftp://x/list") { WebReply(200, "a", it) } }
        assertEquals("유저 리스트를 불러오지 못했어요. (404)",
            assertFailsWith<IllegalStateException> { fetchGuestbookUserList("https://x/list") { WebReply(404, "", it) } }.message)
        assertFailsWith<ListSiteBusyException> { fetchGuestbookUserList("https://x/list") { WebReply(429, "", it) } }
        assertEquals("링크에서 유저 ID를 찾지 못했어요.",
            assertFailsWith<IllegalStateException> { fetchGuestbookUserList("https://x/list") { WebReply(200, "<pre>\n</pre>", it) } }.message)
        assertEquals("u1\nu2", fetchGuestbookUserList(" https://x/list ") { WebReply(200, "u1\nu2", it) })
    }
}

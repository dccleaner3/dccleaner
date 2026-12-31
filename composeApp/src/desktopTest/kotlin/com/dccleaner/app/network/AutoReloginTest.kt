package com.dccleaner.app.network

import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.GallListResult
import com.dccleaner.app.model.PostListResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 로그인이 풀리면 알아서 다시 로그인하고 하던 요청을 이어 한다. 디시는 가짜. */
class AutoReloginTest {
    private var loggedIn = false
    private var passwordOk = true
    private var loginServerUp = true
    /** 비밀번호를 받은 뒤에 고장 난다. */
    private var submitBroken = false
    private var shownWhileLoggingIn = false
    private var maintenance = false
    private var breakAfterSubmit = false
    private var logins = 0
    private var now = 0L
    private val writes = mutableListOf<String>()

    private val dc = FakeDc { request ->
        val url = request.url.toString()
        when {
            "login_box" in url && maintenance -> FakeDc.ok("<p>점검 중입니다</p>")
            "login_box" in url -> if (!loginServerUp) FakeDc.Reply(503, "x") else FakeDc.ok(
                if (loggedIn) """<div id="login_box"><a class="logout">로그아웃</a></div>""" else """<form id="login_process"></form>""")
            "member_check" in url -> {
                logins++
                shownWhileLoggingIn = com.dccleaner.app.runtime.reloggingIn.value
                if (submitBroken) return@FakeDc FakeDc.Reply(429, "")
                loggedIn = passwordOk
                if (breakAfterSubmit) loginServerUp = false
                FakeDc.ok(if (passwordOk) "ok" else "<script>alert('비밀번호가 틀렸습니다.')</script>")
            }
            url.endsWith("guestbook_ajax/write") -> {
                if (loggedIn) writes += request.url.pathSegments.first()
                FakeDc.ok(if (loggedIn) """{"result":"success"}""" else """{"result":"fail","msg":"권한이 없습니다."}""")
            }
            url.endsWith("log_list_ajax/delete") ->
                FakeDc.ok(if (loggedIn) """{"result":"success"}""" else """{"result":"fail","msg":"로그인 후 이용해 주세요."}""")
            loggedIn -> FakeDc.ok("""<a class="btn_top_loginout">로그아웃</a><div class="gallog_empty"></div><div class="cont_listbox"></div>""")
            else -> FakeDc.ok("""<a class="btn_top_loginout">로그인</a><div class="gallog_empty"></div>""")
        }
    }

    private fun cleaner() = Cleaner().also {
        FakeDc.attach(it, dc, "")
        it.reloginClock = { now }
        runBlocking { assertTrue(it.login("Tester", "pw")) }
        logins = 0
        assertEquals(false, shownWhileLoggingIn)
    }

    private fun expire() { loggedIn = false; now += Cleaner.RELOGIN_GAP_MILLIS }

    @AfterTest fun close() = FakeDc.close(dc)

    @Test fun everyKindOfWorkContinuesAfterTheLoginExpires() = runBlocking {
        val cleaner = cleaner()
        expire(); assertEquals(true, cleaner.checkLoginSession())
        expire(); assertIs<GallListResult.Success>(cleaner.getGallList("posting"))
        expire(); assertTrue(cleaner.getPageCount("", "posting") > 0)
        expire(); assertIs<PostListResult.Success>(cleaner.readPostList("", "posting", 1).result)
        expire(); assertEquals(DeleteResult.Success(emptyMap()), cleaner.deletePost("1", "posting"))
        expire(); assertEquals(emptyList(), cleaner.getRecentWrittenPosts())
        expire(); assertEquals(GuestbookSendResult.Sent, cleaner.writeGuestbook("you", "안녕"))
        assertEquals(7, logins)
        assertEquals(true to false, shownWhileLoggingIn to com.dccleaner.app.runtime.reloggingIn.value)
        assertEquals(listOf("you"), writes)
        assertEquals("tester", cleaner.getUserId())
    }

    @Test fun reloginKeepsTheListBeingDeleted() = runBlocking {
        val cleaner = cleaner()
        cleaner.importCollectedPosts(listOf(com.dccleaner.app.model.CollectedPost("7", "https://gall.dcinside.com/x", false)))
        expire()
        cleaner.deletePost("1", "posting")
        assertEquals("7", cleaner.getFirstPost())
    }

    @Test fun overlappingRequestsLogInOnce() = runBlocking {
        val cleaner = cleaner()
        expire()
        val results = (1..5).map { async { cleaner.writeGuestbook("u$it", "안녕") } }.awaitAll()
        assertTrue(results.all { it == GuestbookSendResult.Sent })
        assertEquals(1, logins)
        assertEquals(5, writes.distinct().size)
        assertEquals(5, writes.size)
    }

    @Test fun aRejectedPasswordIsSentOnlyOnce() = runBlocking {
        val cleaner = cleaner()
        passwordOk = false
        expire()
        assertEquals(false, cleaner.checkLoginSession())
        now += Cleaner.RELOGIN_GAP_MILLIS
        assertEquals(PAGE_COUNT_LOGGED_OUT, cleaner.getPageCount("", "posting"))
        assertEquals(GallListResult.SessionExpired, cleaner.getGallList("posting"))
        assertEquals(1, logins)
    }

    @Test fun aLoginThatKeepsExpiringIsNotRepeated() = runBlocking {
        val cleaner = cleaner()
        expire(); assertEquals(true, cleaner.checkLoginSession())
        loggedIn = false
        now += Cleaner.RELOGIN_GAP_MILLIS - 1
        assertEquals(false, cleaner.checkLoginSession())
        assertEquals(1, logins)
    }

    @Test fun anUnreachableLoginServerIsTriedAgainLater() = runBlocking {
        val cleaner = cleaner()
        expire()
        loginServerUp = false
        assertEquals(-1, cleaner.getPageCount("", "posting"))
        loginServerUp = true
        assertEquals(-1, cleaner.getPageCount("", "posting")) // 잠깐 쉰다
        now += Cleaner.RELOGIN_RETRY_MILLIS
        assertTrue(cleaner.getPageCount("", "posting") > 0)
    }

    /** 비밀번호를 보냈는데 결과를 모르면 오래 쉬고, 몇 번 안에 그만둔다(계정 잠김). */
    @Test fun aPasswordWhoseResultIsUnknownIsNotSentOverAndOver() = runBlocking {
        val cleaner = cleaner()
        expire()
        submitBroken = true
        repeat(200) { assertNull(cleaner.getRecentWrittenPosts()); now += 60_000L }
        assertEquals(Cleaner.RELOGIN_MAX_UNKNOWN, logins)
    }

    /** 거절 답을 받은 뒤 확인이 끊겨도 거절이다. */
    @Test fun aRefusalFollowedByABrokenCheckIsStillARefusal() = runBlocking {
        val cleaner = cleaner()
        expire()
        passwordOk = false
        breakAfterSubmit = true
        assertEquals(false, cleaner.checkLoginSession())
        loginServerUp = true
        now += Cleaner.RELOGIN_GAP_MILLIS
        assertEquals(false, cleaner.checkLoginSession())
        assertEquals(1, logins)
    }

    private suspend fun guestbook(cleaner: Cleaner, people: Int, connected: suspend () -> Boolean = { true }) =
        com.dccleaner.app.runtime.GuestbookExecutionRunner.run((1..people).map { "u$it" }, "안녕", cleaner::writeGuestbook,
            connected = connected, loginAlive = cleaner::checkLoginSession, sendGapMillis = 1, outageDelayBase = 1)

    /** 방명록을 보내는 중 로그인 서버가 잠깐 안 돼도 기다렸다 다시 로그인해 이어 보낸다. 못 보낸 몇 명은 명단에 남는다. */
    @Test fun guestbookWaitsForTheLoginServer() = runBlocking {
        val cleaner = cleaner()
        expire()
        loginServerUp = false
        var looks = 0
        val result = guestbook(cleaner, 30) { if (++looks == 3) { loginServerUp = true; now += Cleaner.RELOGIN_RETRY_MILLIS }; true }
        assertEquals(30, result.done)
        assertNull(result.autoStopReason)
        assertEquals(1, logins)
        assertEquals(result.successCount, writes.distinct().size)
        assertTrue(result.failedIds.size <= 8 && (result.failedIds.toSet() intersect writes.toSet()).isEmpty(), "${result.failedIds}")
    }

    /** 다시 로그인하다 비밀번호가 거절되면 확인 차례를 기다리지 않고 바로 멈춘다. */
    @Test fun guestbookStopsAtOnceWhenThePasswordIsRefused() = runBlocking {
        val cleaner = cleaner()
        passwordOk = false
        expire()
        val result = guestbook(cleaner, 100)
        assertEquals(com.dccleaner.app.runtime.GuestbookExecutionRunner.LOGIN_LOST_REASON, result.autoStopReason)
        assertTrue(result.done <= 6, "${result.done}")
        assertEquals(1, logins)
        assertEquals(result.done, result.failedIds.size)
    }

    /** 로그인 서버가 끝내 안 되면 명단 끝까지 헛돌지 않고 멈춘다. */
    @Test fun guestbookStopsWhenTheLoginServerStaysDown() = runBlocking {
        val cleaner = cleaner()
        expire()
        loginServerUp = false
        val result = guestbook(cleaner, 100)
        assertEquals(com.dccleaner.app.runtime.GuestbookExecutionRunner.NO_ANSWER_REASON, result.autoStopReason)
        assertTrue(result.done <= 8, "${result.done}")
        assertEquals(result.done, result.failedIds.size)
        assertEquals(emptyList(), writes)
    }

    @Test fun aMaintenancePageGetsNoPasswordAndIsTriedAgain() = runBlocking {
        val cleaner = cleaner()
        expire()
        maintenance = true
        assertEquals(-1, cleaner.getPageCount("", "posting"))
        assertEquals(0, logins)
        maintenance = false
        now += Cleaner.RELOGIN_RETRY_MILLIS
        assertTrue(cleaner.getPageCount("", "posting") > 0)
    }

    /** 시계가 뒤로 가도 다시 로그인한다. */
    @Test fun aClockSetBackDoesNotBlockTheLogin() = runBlocking {
        val cleaner = cleaner()
        expire(); assertEquals(true, cleaner.checkLoginSession())
        loggedIn = false
        now = -1
        assertEquals(true, cleaner.checkLoginSession())
    }

    @Test fun loggingOutForgetsThePassword() = runBlocking {
        val cleaner = cleaner()
        cleaner.clearSession()
        expire()
        assertEquals(false, cleaner.checkLoginSession())
        assertNull(cleaner.getRecentWrittenPosts())
        assertEquals(0, logins)
    }

    /** 지우는 중에 로그인이 풀리고 로그인 서버까지 잠깐 안 되어도, 멈추지 않고 다시 로그인해 같은 목록을 끝까지 지운다. */
    @Test fun aDeleteContinuesThroughAnExpiredLoginAndAShortLoginOutage() = runBlocking {
        val gallog = FakeGallog("tester").apply { add("posting", "22", "프로그래밍", "programming", 25) }
        var boxAsked = 0
        var submits = 0
        var brokenSubmits = 0
        val gallogDc = FakeDc { request ->
            val url = request.url.toString()
            when {
                "login_box" in url -> when {
                    gallog.loggedIn -> FakeDc.ok("""<div id="login_box"><a class="logout">로그아웃</a></div>""")
                    ++boxAsked <= 3 -> FakeDc.Reply(503, "x")
                    else -> FakeDc.ok("""<form id="login_process"></form>""")
                }
                "member_check" in url -> { submits++; if (brokenSubmits-- > 0) FakeDc.Reply(429, "slow") else { gallog.loggedIn = true; FakeDc.ok("ok") } }
                else -> gallog.route(request) ?: FakeDc.Reply(404, "")
            }
        }
        val cleaner = Cleaner().also { FakeDc.attach(it, gallogDc, "") }
        var clock = 0L
        cleaner.reloginClock = { clock += 60_000L; clock }
        gallog.loggedIn = false
        boxAsked = 3
        assertTrue(cleaner.login("tester", "pw"))
        gallog.deleteReply = { if (gallog.deleteCalls.size == 5 && submits == 1) { gallog.loggedIn = false; boxAsked = 0; brokenSubmits = 1 }; null }
        val controller = com.dccleaner.app.runtime.DccleanerTaskController(timing = com.dccleaner.app.runtime.DccleanerExecutionTiming.Immediate)
            .also { it.setCleaner(cleaner) }
        try {
            assertTrue(controller.startDeletion(listOf("22"), "posting", mapOf("22" to "프로그래밍"), recordGuestbookLog = false))
            kotlinx.coroutines.withTimeout(40_000) { kotlinx.coroutines.delay(30); while (controller.isDeleting.value) kotlinx.coroutines.delay(5) }
            assertTrue(controller.isCompleted.value, "${controller.stopReason.value} ${controller.deleteLog.value}")
            assertEquals(3, submits)
            val failed = controller.runResult.value!!.counts.failed
            assertEquals(failed, gallog.live("posting").size)
            assertTrue(failed <= 3, "$failed")
        } finally { controller.close(); FakeDc.close(gallogDc) }
    }

    @Test fun dmReadSignsInAgainOnlyWhenTheLoginReallyExpired() = runBlocking {
        val cleaner = cleaner()
        // 화면에서 내 이름을 못 읽었을 뿐 로그인은 살아 있다: 비밀번호를 보내지 않는다.
        now += Cleaner.RELOGIN_GAP_MILLIS
        cleaner.readDmPage("Tester", 1); assertEquals(0, logins)
        expire(); cleaner.readDmPage("someone", 1); assertEquals(0, logins)
        cleaner.readDmPage("Tester", 1); assertEquals(1, logins)
    }
}

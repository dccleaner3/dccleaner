package com.dccleaner.app.recap

import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.network.FakeGallog
import com.dccleaner.app.network.GallogListPage
import com.dccleaner.app.network.gallogListPage
import com.dccleaner.app.runtime.ResultFiles
import com.dccleaner.app.ui.screen.CommentDccons
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.File
import java.nio.file.Files
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 로그인 없이 만드는 리캡(사용자 2026-12-13): 입력 해석, 첫 화면(닉네임·비공개 칸), 로그인 안 된 목록 읽기, 저장·지우기. 디시는 가짜. */
class MyRecapGuestTest {
    private val uid = "guesttester"
    private val today = LocalDate(2026, 12, 13)
    private val gallog = FakeGallog(uid).apply { loggedIn = false; privateGallog = false }
    @Volatile private var home: () -> FakeDc.Reply = { FakeDc.ok(homeHtml("헤르 미온느", posts = false, comments = false)) }
    private val dc = FakeDc { request -> homeRoute(request) ?: calendar(request) ?: gallog.route(request) ?: FakeDc.ok("<html></html>") }
    private val savedDir = ResultFiles.dir
    private val dir: File = Files.createTempDirectory("recap-guest").toFile().also { ResultFiles.dir = it }

    init {
        MyRecapRunner.pageDelayMillis = 0
        MyRecapRunner.retryDelays = List(5) { 0L }
        MyRecapRunner.calendarRetryDelays = List(2) { 0L }
        MyRecapRunner.guestCleaner = { id ->
            Cleaner().also {
                FakeDc.attach(it, dc, "")
                it.asGuestOf(id)
                // 진짜 디시는 첫 화면이 ci_c 쿠키를 준다(가짜 클라이언트는 쿠키를 받지 않아 미리 넣는다).
                (Cleaner::class.java.getDeclaredField("cookieManager").apply { isAccessible = true }.get(it) as java.net.CookieManager)
                    .cookieStore.add(java.net.URI("https://gallog.dcinside.com"), java.net.HttpCookie("ci_c", "test").apply { domain = ".dcinside.com"; path = "/" })
            }
        }
    }

    @AfterTest fun close() {
        MyRecapRunner.clear()
        MyRecapRunner.pageDelayMillis = Cleaner.PAGE_REQUEST_DELAY
        MyRecapRunner.retryDelays = RECAP_RETRY_DELAYS
        MyRecapRunner.calendarRetryDelays = CALENDAR_RETRY_DELAYS
        MyRecapRunner.guestCleaner = { CommentDccons.cleaner?.newGuest(it) ?: Cleaner().asGuestOf(it) }
        FakeDc.close(dc)
        ResultFiles.dir = savedDir
        dir.deleteRecursively()
    }

    /** 2026-12-13 로그아웃으로 받은 실제 갤로그 첫 화면과 같은 뼈대(닉네임, 칸 제목 onclick, 비공개면 greybox). */
    private fun homeHtml(nick: String, posts: Boolean, comments: Boolean, scrap: Boolean = posts) = buildString {
        append("""<html><body><a class="btn_top_loginout" href="https://sign.dcinside.com/login?s_url=x">로그인</a>""")
        append("""<div class="galler_info"><strong class="nick_name">$nick</strong>의 갤로그입니다.</div><div id="right_cont_wrap" class="wrap_right"><section>""")
        for ((kind, title, private) in listOf(Triple("posting", "게시물", posts), Triple("comment", "댓글", comments), Triple("scrap", "스크랩", scrap))) {
            append("""<section><div class="gallog_cont"><header><div class="cont_head clear">""")
            append("""<h2 class="tit" onclick="location.href='/$uid/$kind';" style="cursor:pointer">$title<span class="num">(12)</span></h2>""")
            if (private) append("""<span class="greybox">비공개</span>""")
            append("""</div></header><div class="cont_box"></div></div></section>""")
        }
        append("</section></div></body></html>")
    }

    private fun homeRoute(request: Request): FakeDc.Reply? {
        val url = request.url
        return if (url.host == "gallog.dcinside.com" && url.pathSegments.filter(String::isNotEmpty) == listOf(uid)) home() else null
    }

    private fun calendar(request: Request): FakeDc.Reply? {
        val url = request.url
        if (url.host != "gallog.dcinside.com" || url.pathSegments.filter(String::isNotEmpty).drop(1) != listOf("ajax", "calendar_ajax", "get_history")) return null
        val year = url.queryParameter("y")!!.toInt()
        val month = url.queryParameter("m")!!.toInt()
        val days = gallog.items.filter { it.date.year == year && it.date.month.number == month }.groupBy { it.date.day }
            .mapValues { (_, rows) -> rows.count { it.type == "posting" } to rows.count { it.type == "comment" } }
        return FakeDc.ok(buildString {
            append("""<div class="cal_topbox"><div class="tit_box"><strong>$year.${"%02d".format(month)}</strong></div></div>""")
            days.forEach { (day, c) -> append("""<script>set_day_popup($day, {"write_cnt":${c.first},"comment_cnt":${c.second},"guestbook_cnt":0});</script>""") }
        })
    }

    private suspend fun settled() = withTimeout(30_000) {
        MyRecapRunner.state.first { (it is MyRecapState.Done && it.recap.detailed) || it is MyRecapState.Failed }
    }

    private fun count(part: String) = dc.count { part in it }

    @Test fun inputIsAGallogAddressOrId() {
        assertEquals("abc_123", recapGuestUid("https://gallog.dcinside.com/abc_123/posting"))
        assertEquals("abc_123", recapGuestUid("m.dcinside.com/gallog/ABC_123"))
        assertEquals("abc123", recapGuestUid("  Abc123 "))
        assertNull(recapGuestUid("헤르 미온느"))
        assertEquals("갤로그 주소나 식별코드를 넣어 주세요", recapGuestInputError(" "))
        assertNotNull(recapGuestInputError("헤르 미온느"))
        assertNull(recapGuestInputError("gallog.dcinside.com/abc123"))
    }

    @Test fun homeTellsNicknameAndEachPrivateColumn() {
        assertEquals(RecapGuestHome("헤르 미온느", false, false), parseRecapGuestHome(homeHtml("헤르 미온느", false, false)))
        // 스크랩만 비공개여도 리캡과는 상관없다.
        assertEquals(RecapGuestHome("a", false, false), parseRecapGuestHome(homeHtml("a", false, false, scrap = true)))
        val posts = assertNotNull(parseRecapGuestHome(homeHtml("a", posts = true, comments = false)))
        // 로그인 길을 끄면(RECAP_LOGIN_PATH) 로그인을 말하지 않는다.
        assertEquals(if (RECAP_LOGIN_PATH) "글이 비공개라 로그인 없이는 만들\u00A0수\u00A0없어요"
            else "글이 비공개라 만들\u00A0수\u00A0없어요 · 공개로 바꾸면 만들 수 있어요", recapGuestPrivateMessage(posts))
        // 이미 로그인한 채 남의 갤로그(사파리)면 로그인을 권하지 않는다.
        assertEquals("글이 비공개라 만들\u00A0수\u00A0없어요 · 공개로 바꾸면 만들 수 있어요", recapGuestPrivateMessage(posts, loginPath = false))
        assertTrue(recapGuestPrivateMessage(parseRecapGuestHome(homeHtml("a", false, true))!!)!!.contains("댓글이 비공개"))
        assertTrue(recapGuestPrivateMessage(parseRecapGuestHome(homeHtml("a", true, true))!!)!!.contains("글과 댓글이 비공개"))
        assertNull(recapGuestPrivateMessage(parseRecapGuestHome(homeHtml("a", false, false))!!))
        // 닉네임이나 칸이 없는 페이지(오류·점검)는 못 읽은 것으로(비공개 아님으로 넘기지 않는다).
        assertNull(parseRecapGuestHome("<html>점검 중</html>"))
        assertNull(parseRecapGuestHome("""<div class="galler_info"><strong class="nick_name">a</strong></div>"""))
    }

    @Test fun loggedOutListIsReadableOnlyForGuests() {
        val html = """<a class="btn_top_loginout" href="https://sign.dcinside.com/login?s_url=x">로그인</a><div class="option_sort gallog"></div><ul class="cont_listbox"></ul>"""
        val doc = Jsoup.parse(html)
        // 로그인 리캡·삭제는 예전 그대로 로그인 풀림으로 본다.
        assertEquals(GallogListPage.UNREADABLE, gallogListPage(doc, html))
        assertEquals(GallogListPage.LIST, gallogListPage(doc, html, guest = true))
    }

    @Test fun publicGallogMakesARecapUnderItsNickname() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 30, LocalDate(2026, 3, 6))
        gallog.add("comment", "3", "롤토체스", "tft", 5, LocalDate(2026, 4, 2))
        MyRecapRunner.startGuest(uid, today)
        val done = assertIs<MyRecapState.Done>(settled())
        assertTrue(done.guest)
        assertEquals(uid, done.userId)
        assertEquals("헤르 미온느", done.recap.owner)
        assertEquals(30, done.recap.posts)
        assertEquals(5, done.recap.comments)
        assertEquals("2026년의 헤르 미온느님은", recapTypeHead(done.recap))
        assertEquals("싱글벙글", done.recap.topGalleries.first().name)
        // 요청: 첫 화면 1번 + 달력 12번 + 목록. 로그인 확인(login_box)은 보내지 않는다.
        assertEquals(1, dc.count { it.endsWith("gallog.dcinside.com/$uid") })
        assertEquals(12, count("calendar_ajax"))
        assertEquals(0, count("login_box"))
        assertTrue(dc.requests.all { "gallog.dcinside.com/$uid" in it }, dc.requests.toString())
        // 기기에 하나만: 손님 파일로 남고 계정 파일은 없다.
        assertEquals(done.recap, MyRecapStore.loadGuest()?.recap)
        assertNull(MyRecapStore.load(uid))
    }

    @Test fun aPrivateColumnStopsBeforeReadingAnything() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate(2026, 3, 6))
        home = { FakeDc.ok(homeHtml("a", posts = false, comments = true)) }
        MyRecapRunner.startGuest(uid, today)
        val failed = assertIs<MyRecapState.Failed>(settled())
        assertTrue(failed.guest && failed.atInput)
        // 입력 화면이 "로그인하고 만들기"를 보인다.
        assertTrue(failed.privateGallog)
        assertFalse(failed.canResume)
        assertTrue("댓글이 비공개" in failed.message, failed.message)
        // 달력·목록은 받지 않는다("0개 리캡"으로 끝나지 않는다).
        assertEquals(0, count("calendar_ajax"))
        assertEquals(0, count("/index"))
    }

    @Test fun anUnknownIdIsToldUnderTheField() = runBlocking {
        home = { FakeDc.Reply(404, FakeGallog.NOT_FOUND) }
        MyRecapRunner.startGuest(uid, today)
        val failed = assertIs<MyRecapState.Failed>(settled())
        assertTrue(failed.atInput)
        // 없는 아이디는 로그인해도 같아 로그인 길을 보이지 않는다.
        assertFalse(failed.privateGallog)
        assertEquals(RECAP_GUEST_NOT_FOUND, failed.message)
        assertEquals(1, dc.requests.size)
    }

    @Test fun aListTurningPrivateFailsInsteadOfAnEmptyRecap() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate(2026, 3, 6))
        // 첫 화면은 공개였는데 목록은 비공개로(그사이 바꿈): 비공개 목록은 "게시물이 없습니다."로 오지만 0개로 끝내지 않는다.
        gallog.privateGallog = true
        MyRecapRunner.startGuest(uid, today)
        val failed = assertIs<MyRecapState.Failed>(settled())
        assertTrue(failed.guest)
        assertFalse(failed.loginExpired)
        assertTrue("비공개" in failed.message, failed.message)
        assertEquals(0, count("login_box"))
    }

    @Test fun aBlockedHomeIsNotAnInputError() = runBlocking {
        home = { FakeDc.Reply(403, "") }
        MyRecapRunner.startGuest(uid, today)
        val failed = assertIs<MyRecapState.Failed>(settled())
        assertFalse(failed.atInput)
        assertTrue(failed.canResume)
        assertEquals("디시가 잠시 요청을 막았어요. 한참 뒤에 이어서 다시 시도해 주세요", failed.message)
        assertEquals(1, dc.requests.size)
    }

    @Test fun anOddListPageIsRetriedNotTakenAsLoggedOut() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 30, LocalDate(2026, 3, 6))
        // 손님 화면은 늘 "로그인" 버튼이 있어, 목록 구조가 없는 알림 페이지를 로그인 풀림으로 보면 다시 받지 않고 멈춘다.
        var odd = 2
        gallog.beforeList = { _, _, page ->
            if (page == 2 && odd-- > 0) FakeDc.ok("""<a class="btn_top_loginout" href="https://sign.dcinside.com/login?s_url=x">로그인</a><script>alert('잠시 후 다시');</script>""") else null
        }
        MyRecapRunner.startGuest(uid, today)
        val done = assertIs<MyRecapState.Done>(settled())
        assertEquals(30, done.recap.posts)
    }

    @Test fun aGallogBlockRestsThenReadsOn() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 30, LocalDate(2026, 3, 6))
        // 첫 쪽을 붙잡아 두고 막힘 시간을 줄인다(가짜 Cleaner를 만들 때 FakeDc.attach가 막힘 시간을 기본값으로 되돌려서 시작 뒤에).
        val gate = java.util.concurrent.CountDownLatch(1)
        var once = true
        gallog.beforeList = { _, _, page ->
            if (page == 1) gate.await(10, java.util.concurrent.TimeUnit.SECONDS)
            if (page == 2 && once) { once = false; gallog.homeBlank = true; FakeDc.ok("") } else null
        }
        try {
            MyRecapRunner.startGuest(uid, today)
            com.dccleaner.app.runtime.GallogWork.blockMillis = 300
            gate.countDown()
            val resting = withTimeout(30_000) { MyRecapRunner.state.first { (it is MyRecapState.Loading && it.gallogBlockedMinutes != null) || it is MyRecapState.Failed } }
            assertIs<MyRecapState.Loading>(resting)
            assertTrue(resting.guest)
            gallog.homeBlank = false
            val done = assertIs<MyRecapState.Done>(settled())
            assertEquals(30, done.recap.posts)
        } finally {
            com.dccleaner.app.runtime.GallogWork.blockMillis = com.dccleaner.app.runtime.GallogWork.BLOCK_MILLIS
            com.dccleaner.app.runtime.GallogWork.resetForTest()
        }
    }

    @Test fun aFailedReadResumesWhereItStopped() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 50, LocalDate(2026, 3, 6))
        var broken = true
        gallog.beforeList = { _, _, page -> if (broken && page == 2) FakeDc.Reply(502, "") else null }
        MyRecapRunner.startGuest(uid, today)
        val failed = assertIs<MyRecapState.Failed>(settled())
        assertTrue(failed.guest && failed.canResume && !failed.atInput && !failed.loginExpired)
        assertEquals(50, failed.quick?.posts)
        val homes = dc.count { it.endsWith("gallog.dcinside.com/$uid") }
        broken = false
        MyRecapRunner.resume(today = today)
        val done = assertIs<MyRecapState.Done>(settled())
        assertEquals(50, done.recap.posts)
        assertEquals("헤르 미온느", done.recap.owner)
        // 이어 읽을 때 첫 화면·달력은 다시 받지 않는다.
        assertEquals(homes, dc.count { it.endsWith("gallog.dcinside.com/$uid") })
        assertEquals(12, count("calendar_ajax"))
    }

    @Test fun guestRecapIsKeptAloneAndGoneOnLoginOrANewOne(): Unit = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate(2026, 3, 6))
        MyRecapRunner.startGuest(uid, today)
        assertIs<MyRecapState.Done>(settled())
        // 앱을 다시 켜면 로그인 전 화면에서 되살린다. 로그인한 계정의 되살리기에는 섞이지 않는다.
        MyRecapRunner.cancel()
        MyRecapRunner.restore(uid, today)
        assertIs<MyRecapState.Idle>(MyRecapRunner.state.value)
        // 아이폰 사파리: 다른 갤로그 페이지에서 열면 되살리지 않고(지우지도 않고), 같은 갤로그면 되살린다.
        MyRecapRunner.restoreGuest(today, onlyFor = "other1")
        assertIs<MyRecapState.Idle>(MyRecapRunner.state.value)
        assertNotNull(MyRecapStore.loadGuest())
        MyRecapRunner.restoreGuest(today, onlyFor = uid.uppercase())
        assertTrue(assertIs<MyRecapState.Done>(MyRecapRunner.state.value).guest)
        MyRecapRunner.cancel()
        MyRecapRunner.restoreGuest(today)
        assertTrue(assertIs<MyRecapState.Done>(MyRecapRunner.state.value).guest)
        // 로그인하면(같은 아이디여도) 지운다.
        MyRecapRunner.keepOnlyFor(uid)
        assertIs<MyRecapState.Idle>(MyRecapRunner.state.value)
        assertNull(MyRecapStore.loadGuest())

        // 새로 만들기 시작하면 앞 결과 파일부터 지운다.
        MyRecapRunner.startGuest(uid, today)
        assertIs<MyRecapState.Done>(settled())
        assertNotNull(MyRecapStore.loadGuest())
        home = { FakeDc.Reply(404, FakeGallog.NOT_FOUND) }
        MyRecapRunner.startGuest("other1", today)
        assertIs<MyRecapState.Failed>(withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Failed } })
        assertNull(MyRecapStore.loadGuest())
        // "리캡 새로 만들기"(discard)도 손님 파일만 지운다.
        MyRecapStore.save("alice", buildCalendarRecap(emptyMap(), today.let { LocalDate(it.year, 1, 1) }, today), emptyMap())
        MyRecapRunner.setStateForTest(MyRecapState.Failed("other1", "x", guest = true))
        MyRecapRunner.discard("other1")
        assertNotNull(MyRecapStore.load("alice"))
    }

    @Test fun loginRecapStillSavesToTheAccountFileAndSaysMe() {
        val r = buildCalendarRecap(emptyMap(), today.let { LocalDate(it.year, 1, 1) }, today)
        assertEquals("2026년의 나는", recapTypeHead(r))
        MyRecapStore.save("alice", r, emptyMap())
        assertNull(MyRecapStore.loadGuest())
        assertEquals(r, MyRecapStore.load("alice")?.recap)
        // 손님 파일은 로그아웃(모두 지우기)에 같이 지워진다.
        MyRecapStore.save(uid, r.copy(owner = "a"), emptyMap())
        assertNotNull(MyRecapStore.loadGuest())
        MyRecapStore.deleteAll()
        assertNull(MyRecapStore.loadGuest())
    }
}

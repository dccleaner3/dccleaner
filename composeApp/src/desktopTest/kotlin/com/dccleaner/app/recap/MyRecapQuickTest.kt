package com.dccleaner.app.recap

import com.dccleaner.app.model.CollectedPost
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.network.FakeGallog
import com.dccleaner.app.network.GallogListRead
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.runtime.KeepAwake
import com.dccleaner.app.runtime.ResultFiles
import com.dccleaner.app.ui.screen.CommentDccons
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Request
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 빠른 리캡(갤로그 달력)·실패 뒤 이어 읽기·새 지표. 디시는 가짜(FakeDc)로 대신한다. */
class MyRecapQuickTest {
    private val from = LocalDate.of(2026, 1, 1)
    private val today = LocalDate.of(2026, 12, 7)
    private val gallog = FakeGallog("tester")
    /** 달 → 이 달 응답을 바꾼다(null이면 [gallog] 항목으로 만든 정상 달력). */
    @Volatile private var calendarReply: (Int) -> FakeDc.Reply? = { null }
    private val dc = FakeDc { request ->
        calendar(request) ?: gallog.route(request)
            // 로그인 확인(login_box): 갤로그가 로그인으로 보이면 로그인된 상자.
            ?: if ("login_box" in request.url.toString() && gallog.loggedIn) FakeDc.ok("""<div id="login_box"><a class="logout">로그아웃</a></div>""")
            else FakeDc.ok("<html></html>")
    }
    private val cleaner = Cleaner().also {
        FakeDc.attach(it, dc, "tester")
        // 달력 요청에 쓰는 ci_c 쿠키(진짜 디시는 갤로그 첫 화면이 준다. 가짜 클라이언트는 쿠키를 받지 않아 미리 넣는다).
        (Cleaner::class.java.getDeclaredField("cookieManager").apply { isAccessible = true }.get(it) as java.net.CookieManager)
            .cookieStore.add(java.net.URI("https://gallog.dcinside.com"), java.net.HttpCookie("ci_c", "test").apply { domain = ".dcinside.com"; path = "/" })
    }

    init {
        MyRecapRunner.pageDelayMillis = 0
        MyRecapRunner.retryDelays = List(5) { 0L }
        MyRecapRunner.calendarRetryDelays = List(2) { 0L }
    }

    @AfterTest fun close() {
        MyRecapRunner.clear()
        MyRecapRunner.pageDelayMillis = Cleaner.PAGE_REQUEST_DELAY
        MyRecapRunner.retryDelays = RECAP_RETRY_DELAYS
        MyRecapRunner.calendarRetryDelays = CALENDAR_RETRY_DELAYS
        FakeDc.close(dc)
    }

    /** 실제 응답(2026-12-10 갤로그 달력)과 같은 모양: 제목 `YYYY.MM`, 활동한 날마다 set_day_popup. */
    private fun calendarHtml(year: Int, month: Int, days: Map<Int, Pair<Int, Int>>) = buildString {
        append("""<div class="cal_topbox"><div class="tit_box"><strong>$year.${"%02d".format(month)}</strong></div></div><table class="calendar_box"><tbody><tr>""")
        days.forEach { (day, counts) ->
            append("""<td><div class="daybox"><span class="$day day writing_day"><button type="button">$day</button></span><script>set_day_popup($day, {"day_class":"mix_day","day_link":"\/tester?date=x","show_album":true,"show_scrap":false,"write_cnt":${counts.first},"comment_cnt":${counts.second},"scrap_cnt":0,"guestbook_cnt":1});</script></div></td>""")
        }
        append("</tr></tbody></table>")
    }

    private fun calendar(request: Request): FakeDc.Reply? {
        val url = request.url
        if (url.host != "gallog.dcinside.com") return null
        val segments = url.pathSegments.filter(String::isNotEmpty)
        if (segments == listOf("tester")) return FakeDc.ok("<html>갤로그</html>")
        if (segments.drop(1) != listOf("ajax", "calendar_ajax", "get_history")) return null
        val year = url.queryParameter("y")!!.toInt()
        val month = url.queryParameter("m")!!.toInt()
        calendarReply(month)?.let { return it }
        val days = gallog.items.filter { it.date.year == year && it.date.monthValue == month }.groupBy { it.date.dayOfMonth }
            .mapValues { (_, rows) -> rows.count { it.type == "posting" } to rows.count { it.type == "comment" } }
        return FakeDc.ok(calendarHtml(year, month, days))
    }

    /** 목록 첫 쪽을 [gate]가 열릴 때까지 붙잡아, 빠른 리캡 뒤 읽는 중 상태를 놓치지 않고 본다. */
    private val gate = CountDownLatch(1)
    private fun holdLists() { gallog.beforeList = { _, _, _ -> gate.await(10, TimeUnit.SECONDS); null } }
    private suspend fun filling() = assertIs<MyRecapState.Loading>(
        withTimeout(30_000) { MyRecapRunner.state.first { (it is MyRecapState.Loading && it.quick != null) || it is MyRecapState.Failed } })

    private fun calendarRequests() = dc.count { "calendar_ajax" in it }
    private fun listRequests(type: String) = dc.count { "/tester/$type/index" in it }

    @Test
    fun readsTheCalendarFragment() {
        val html = calendarHtml(2026, 5, mapOf(1 to (13 to 50), 2 to (0 to 0), 17 to (14 to 137), 40 to (1 to 1)))
        val days = parseRecapCalendar(html, 2026, 5)!!
        // 글·댓글이 없어도 방명록을 받은 날은 남긴다(받은 방명록 합에 쓴다).
        assertEquals(mapOf(LocalDate.of(2026, 5, 1) to RecapDay(13, 50, 1), LocalDate.of(2026, 5, 2) to RecapDay(0, 0, 1),
            LocalDate.of(2026, 5, 17) to RecapDay(14, 137, 1)), days)
        // 방명록 칸이 없어도 글·댓글 수만으로 읽는다.
        assertEquals(RecapDay(13, 50), parseRecapCalendar(html.replace(",\"guestbook_cnt\":1", ""), 2026, 5)!![LocalDate.of(2026, 5, 1)])
        // 다른 달·빈 응답·오류 페이지는 못 읽은 것으로.
        assertNull(parseRecapCalendar(html, 2026, 6))
        assertNull(parseRecapCalendar("", 2026, 5))
        assertNull(parseRecapCalendar("<html>500 Internal Server Error</html>", 2026, 5))
        // 활동 없는 달은 빈 지도.
        assertEquals(emptyMap(), parseRecapCalendar(calendarHtml(2026, 3, emptyMap()), 2026, 3))
        // 숫자 칸 이름이 바뀌면 0이 아니라 못 읽은 것으로(목록 읽기로 넘어간다).
        assertNull(parseRecapCalendar(html.replace("comment_cnt", "reply_cnt"), 2026, 5))
    }

    @Test
    fun calendarRecapHasOnlyWhatTheCalendarKnows() {
        val days = mapOf(
            LocalDate.of(2025, 12, 31) to RecapDay(9, 9), // 기간 밖
            LocalDate.of(2026, 3, 6) to RecapDay(2, 10), // 금요일
            LocalDate.of(2026, 3, 7) to RecapDay(1, 3), // 토요일
            LocalDate.of(2026, 3, 8) to RecapDay(0, 4), // 일요일
            LocalDate.of(2026, 7, 1) to RecapDay(1, 0)
        )
        val r = buildCalendarRecap(days, from, today)
        assertFalse(r.detailed)
        assertEquals(4, r.posts)
        assertEquals(17, r.comments)
        assertEquals(3, r.busiestMonth)
        assertEquals(LocalDate.of(2026, 3, 6), r.busiestDay)
        assertEquals(12, r.busiestDayCount)
        assertEquals(4, r.activeDays)
        assertEquals(3, r.longestStreak)
        assertEquals(listOf(0, 0, 1, 0, 12, 4, 4), r.weekdays)
        assertEquals(5, r.busiestWeekday)
        assertEquals("금요일", weekdayName(5))
        assertTrue(r.topGalleries.isEmpty() && r.words.isEmpty() && r.dcconPercent == null)
        // 유형은 달력으로 정할 수 있는 것만(맞는 게 없어 만능 디시인).
        assertEquals(RecapType.BALANCED, r.type)
        // 빈 칸 없는 이미지 한 줄: 자주 쓴 말 대신 가장 많이 쓴 날.
        assertEquals("가장 많이 쓴 날: 3월 6일 · 12개", recapImageNote(r, hideGalleries = false))
    }

    @Test
    fun stopRuleUsesOnlyRowsWithKnownDates() {
        val old = LocalDate.of(2025, 5, 1)
        assertTrue(recapPageIsPast(listOf(old, null, old), from))
        assertFalse(recapPageIsPast(listOf(null, null), from))
        assertFalse(recapPageIsPast(listOf(old, from), from))
        assertFalse(recapPageIsPast(emptyList(), from))
    }

    /** 20줄짜리 쪽 하나. [dated]가 false면 날짜를 모르는 줄(갤로그가 모양을 바꿨을 때). */
    private fun page(date: LocalDate, first: Int, dated: Boolean = true) = GallogListRead(PostListResult.Success(
        emptyList(), collectedPosts = List(20) { CollectedPost("${first + it}", "https://gall.dcinside.com/board/view?id=g&no=${first + it}",
            date = date.toString().takeIf { _ -> dated || it != 0 }, galleryName = "갤") }
    ))

    @Test
    fun stopsAtAPageOfOldRowsEvenWithAnUndatedRow() = runBlocking {
        val pages = listOf(page(LocalDate.of(2026, 4, 1), 1, dated = false), page(LocalDate.of(2025, 4, 1), 21, dated = false))
        var fetched = 0
        val entries = readRecapEntries(from, fetch = { pages.getOrElse(it - 1) { error("읽지 말아야 할 쪽 $it") }.also { fetched++ } },
            pageDelayMillis = 0, retryDelays = emptyList())
        assertEquals(19, entries.size)
        assertEquals(2, fetched)
    }

    @Test
    fun resumesFromThePageThatFailedWithoutDuplicates() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 70, LocalDate.of(2026, 3, 1))
        var broken = true
        gallog.beforeList = { _, _, page -> if (broken && page == 3) FakeDc.Reply(500, "") else null }
        val cursor = RecapCursor()
        val waits = mutableListOf<Int?>()
        val read = suspend {
            readRecapEntries(from, cursor = cursor, fetch = { cleaner.readGallogList("", "posting", it, cachePostData = false) },
                pageDelayMillis = 0, retryDelays = List(5) { 0L }, onRetry = { attempt, _ -> waits += attempt })
        }
        val stop = assertFailsWith<RecapStop> { read() }
        assertEquals("HTTP 500", stop.reason)
        assertFalse(stop.blocked)
        // 1·2쪽은 남고, 멈춘 곳은 3쪽.
        assertEquals(40, cursor.entries.size)
        assertEquals(3, cursor.page)
        assertEquals(listOf(1, 2, 3, 4, 5, null), waits)
        assertEquals(2 + 6, listRequests("posting"))
        broken = false
        val all = read()
        assertEquals(70, all.size)
        assertEquals(70, all.mapNotNull { it.postNo }.toSet().size)
        // 이어 읽기는 한 쪽 앞인 2쪽부터(1쪽은 다시 받지 않는다): 2·3·4쪽 + 끝을 넘은 5쪽. 2쪽 줄은 이미 넣어 버린다.
        assertEquals(2 + 6 + 4, listRequests("posting"))
    }

    @Test
    fun aPassingRetryKeepsReading() = runBlocking {
        gallog.add("comment", "2", "싱글벙글", "singlebungle", 30, LocalDate.of(2026, 3, 1))
        var failures = 2
        // 서버 오류(200 + 빈 본문은 갤로그 막힘이라 따로 본다, GallogBlockTest).
        gallog.beforeList = { _, _, page -> if (page == 2 && failures-- > 0) FakeDc.Reply(502, "") else null }
        val waits = mutableListOf<Int?>()
        val entries = readRecapEntries(from, fetch = { cleaner.readGallogList("", "comment", it, cachePostData = false) },
            pageDelayMillis = 0, retryDelays = List(5) { 0L }, onRetry = { attempt, _ -> waits += attempt })
        assertEquals(30, entries.size)
        // 두 번 기다렸다가 받았다고 알린다(null = 다시 받기 끝).
        assertEquals(listOf(1, 2, null), waits)
    }

    @Test
    fun blockedPageStopsAtOnceAndKeepsWhatWasRead() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 50, LocalDate.of(2026, 3, 1))
        gallog.beforeList = { _, _, page -> if (page == 2) FakeDc.Reply(403, "") else null }
        val cursor = RecapCursor()
        val stop = assertFailsWith<RecapStop> {
            readRecapEntries(from, cursor = cursor, fetch = { cleaner.readGallogList("", "posting", it, cachePostData = false) },
                pageDelayMillis = 0, retryDelays = List(5) { 0L })
        }
        assertTrue(stop.blocked)
        assertEquals(20, cursor.entries.size)
        assertEquals(2, listRequests("posting"))
    }

    @Test
    fun privateGallogThatLooksEmptyIsNotNoPosts() = runBlocking {
        // 달력엔 글이 있는데 "비공개" 표시와 함께 빈 목록이 오면 "글 없음"이 아니라 비공개로 멈춘다.
        gallog.beforeList = { _, _, _ ->
            FakeDc.ok("""<html><body><a class="btn_top_loginout" href="https://sign.dcinside.com/logout">로그아웃</a>
<div class="cont_box"><div class="option_sort gallog"><span class="greybox">비공개</span></div>
<div class="gallog_empty ">게시물이 없습니다.</div></div></body></html>""")
        }
        val stop = assertFailsWith<RecapStop> {
            readRecapEntries(from, fetch = { cleaner.readGallogList("", "posting", it, cachePostData = false) }, pageDelayMillis = 0, expectedRows = 3)
        }
        assertTrue(stop.privateGallog)
        // 달력을 모르면(또는 0이면) 주인이 글을 다 지운 것일 수 있어 그냥 0개.
        assertEquals(0, readRecapEntries(from, fetch = { cleaner.readGallogList("", "posting", it, cachePostData = false) }, pageDelayMillis = 0).size)
        assertEquals(0, readRecapEntries(from, fetch = { cleaner.readGallogList("", "posting", it, cachePostData = false) }, pageDelayMillis = 0, expectedRows = 0).size)
    }

    private suspend fun readPosts(cursor: RecapCursor, mark: () -> Long = { 0L }) = readRecapEntries(from, cursor = cursor,
        fetch = { cleaner.readGallogList("", "posting", it, cachePostData = false) }, pageDelayMillis = 0, retryDelays = List(5) { 0L }, listMark = mark)

    @Test
    fun resumeAfterNewRowsPushedTheListDownCountsNothingTwice() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 70, LocalDate.of(2026, 3, 1))
        gallog.beforeList = { _, _, page -> if (page == 3) FakeDc.Reply(500, "") else null }
        val cursor = RecapCursor()
        assertFailsWith<RecapStop> { readPosts(cursor) }
        assertEquals(40, cursor.entries.size)
        // 멈춘 사이 새 글 5개(목록 맨 앞) → 옛 줄이 5칸씩 뒤로 밀린다.
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 5, LocalDate.of(2026, 3, 2))
        gallog.beforeList = { _, _, _ -> null }
        val all = readPosts(cursor)
        // 옛 70개를 한 번씩만 센다(새 5개는 이미 지나온 1쪽에 있어 이번 읽기에는 들지 않는다).
        assertEquals(70, all.size)
        assertEquals(70, all.map { it.postNo }.toSet().size)
    }

    @Test
    fun resumeAfterAFewRowsWereDeletedElsewhereSkipsNothing() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 70, LocalDate.of(2026, 3, 1))
        gallog.beforeList = { _, _, page -> if (page == 3) FakeDc.Reply(500, "") else null }
        val cursor = RecapCursor()
        assertFailsWith<RecapStop> { readPosts(cursor) }
        // 웹에서 이미 읽은 글 5개를 지움 → 안 읽은 줄이 5칸 당겨져 2쪽 끝으로 올라온다.
        synchronized(gallog) { repeat(5) { gallog.items.removeAt(0) } }
        gallog.beforeList = { _, _, _ -> null }
        val all = readPosts(cursor)
        // 남은 65개를 모두 읽었다(지운 5개는 읽은 뒤라 남는다: 이 기기 삭제가 아니면 알 수 없다).
        val live = gallog.items.map { 1_000_000L + it.no }.toSet()
        assertTrue(all.mapNotNull { it.postNo }.containsAll(live))
        assertEquals(70, all.map { it.postNo }.toSet().size)
    }

    @Test
    fun aDeleteOnThisDeviceRereadsTheListFromTheTop() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 70, LocalDate.of(2026, 3, 1))
        gallog.beforeList = { _, _, page -> if (page == 3) FakeDc.Reply(500, "") else null }
        var mark = 0L
        val cursor = RecapCursor()
        assertFailsWith<RecapStop> { readPosts(cursor) { mark } }
        // 이 기기에서 삭제가 돌아 30개를 지움(앞쪽 20개 + 안 읽은 10개).
        mark++
        synchronized(gallog) { repeat(20) { gallog.items.removeAt(0) }; repeat(10) { gallog.items.removeAt(30) } }
        gallog.beforeList = { _, _, _ -> null }
        val all = readPosts(cursor) { mark }
        // 처음부터 다시 읽어 지금 남은 40개만 센다.
        assertEquals(gallog.items.map { 1_000_000L + it.no }.toSet(), all.mapNotNull { it.postNo }.toSet())
        assertEquals(40, all.size)
    }

    @Test
    fun readsTheDcconAddressFromGallogRows() = runBlocking {
        val src = "https://dcimg5.dcinside.com/dccon.php?no=62b5df2be09d3ca567b1c5bc12d46b394aa3b1058c6e4d0ca41648b658e82276b88"
        gallog.beforeList = { _, _, page ->
            if (page > 1) FakeDc.ok("""<script type="text/javascript">location.replace("?p=1");</script>""")
            else FakeDc.ok("""<html><body><a class="btn_top_loginout" href="https://sign.dcinside.com/logout">로그아웃</a>
<div class="cont_box"><div class="option_sort gallog"><span class="whitebox">일부공개</span></div><ul class="cont_listbox">
<li class="" data-no="18281"><div class="cont"><div class="gall_linkbox"><a class="link " href="https://gall.dcinside.com/board/view?id=comic_new6&no=4378316&fcno=1" target="_blank">
<div class="comment_dccon clear"><div class="coment_dccon_img fl bigdccon_wrap"> <img class="written_dccon bigdccon" src="$src" conalt="52" alt="52" title="52"></div>
<div class="nameday fl"><span class="gall_name">만화</span><span class="date">2026.05.17</span></div></div><div class="galltit"><strong>원글 제목</strong></div></a></div></div></li>
<li class="" data-no="18282"><div class="cont"><div class="gall_linkbox"><a class="link " href="https://gall.dcinside.com/board/view?id=comic_new6&no=4378317" target="_blank">
<p class="txt">엥  - dc App</p><div class="nameday "><span class="gall_name">만화</span><span class="date">2026.05.17</span></div></a></div></div></li>
</ul></div></body></html>""")
        }
        val entries = readRecapEntries(from, fetch = { cleaner.readGallogList("", "comment", it, cachePostData = false) }, pageDelayMillis = 0)
        assertEquals(listOf(src, null), entries.map { it.dcconUrl })
        assertEquals(listOf(true, false), entries.map { it.dccon })
        // 디시콘 줄에 보이는 원글 제목은 내 댓글 글자가 아니다.
        assertEquals("", entries.first().text)
    }

    @Test
    fun countsDcconsByTheWholeAddress() {
        fun c(url: String?) = RecapEntry(from, "갤", dccon = url != null, dcconUrl = url)
        val a = "https://dcimg5.dcinside.com/dccon.php?no=aaa"
        val b = "https://dcimg5.dcinside.com/dccon.php?no=bbb"
        val once = "https://dcimg5.dcinside.com/dccon.php?no=ccc"
        val comments = List(3) { c(a) } + List(3) { c(b) } + c(once) + c(null) + List(5) { c("https://dcimg5.dcinside.com/dccon.php?no=d$it") }
        // 같은 수면 주소순, 한 번만 쓴 것은 뺀다.
        assertEquals(listOf(a to 3, b to 3), topDccons(comments))
        assertEquals(listOf(a to 3, b to 3), buildMyRecap(emptyList(), comments, from, today).topDccons)
    }

    @Test
    fun frequentWordsDropLinksAppTailsScreenTextAndCommonWords() {
        val texts = listOf(
            "https://gall.dcinside.com/board/view/?id=singlebungle&no=1 이거 봐라 롤토체스",
            "gall.dcinside.com/mgallery/board/view?id=tft 롤토체스 image.jpg",
            "엥  - dc App", "나도 고마워-dcapp", "나도 그래 - dc official App",
            "본문 바로보기", "본문 바로보기", "익명 사용 미니갤에 남긴 글은 작성자만 볼 수 있습니다.", "익명 사용 미니갤에 남긴 글은 작성자만 볼 수 있습니다.",
            "고마워 형님", "형님 ㅋㅋ", "@고닉형 ㄹㅇ", "@고닉형 맞음"
        )
        assertEquals(listOf("고마워" to 2, "롤토체스" to 2, "형님" to 2), recapTopWords(texts.asSequence()))
        // 걸러 낼 것이 없는 글은 예전 세기와 같다(한 줄 안에서 겹친 말은 한 번).
        assertEquals(listOf("공략" to 2, "질문" to 2), recapTopWords(sequenceOf("질문 공략 공략", "질문 공략", "기타")))
        assertEquals("엥", cleanRecapText("엥  - dc App").trim())
        assertEquals("ㄹㅇ 그건 아님", cleanRecapText("@고닉형 ㄹㅇ @유동닉 그건 아님").replace(Regex("\\s+"), " ").trim())
    }

    @Test
    fun progressFollowsRowsWhenTheCalendarCountIsKnown() {
        val to = LocalDate.of(2026, 12, 31)
        // 활동이 최근에 몰려도 읽은 줄 ÷ 달력 수로 간다(날짜로는 12월 1일이면 아직 8%쯤).
        val loading = MyRecapState.Loading("u", posts = true, reached = LocalDate.of(2026, 12, 1), found = 500, expected = 1_000)
        assertEquals(0.5f, recapProgress(loading, from, to))
        assertEquals(0.99f, recapProgress(loading.copy(found = 1_200), from, to))
        assertEquals(0.25f, recapProgress(MyRecapState.Loading("u", true, null, 0, calendar = 3 to 12), from, to))
    }

    @Test
    fun quickRecapComesFromTheCalendarThenTheListIsReadOnItsOwn() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate.of(2026, 3, 6), replies = 4)
        gallog.add("comment", "3", "롤토체스", "tft", 7, LocalDate.of(2026, 4, 2))
        var held = 0
        val closed = AtomicInteger()
        val before = KeepAwake.platform
        KeepAwake.platform = { held++; AutoCloseable { closed.incrementAndGet() } }
        holdLists()
        try {
            MyRecapRunner.start(cleaner, today = today)
            // 빠른 리캡이 나오면 버튼 없이 바로 목록을 읽는다(Done을 거치지 않아 진행 알림·서비스가 이어진다).
            val filling = filling()
            val quick = filling.quick!!
            assertTrue(filling.detail)
            assertFalse(quick.detailed)
            assertEquals(3, quick.posts)
            assertEquals(7, quick.comments)
            // 3월 6일(금) 글 3 · 4월 2일(목) 댓글 7.
            assertEquals(4, quick.busiestWeekday)
            // 아직 읽은 줄이 없으면 남은 줄 수로 어림.
            assertEquals(recapEstimateSeconds(10, 0), recapFillSeconds(filling))
            assertEquals("내 디시 리캡 만드는 중", recapServiceNotice(filling, today)?.title)
            assertNull(recapResultNotice(filling))
            assertEquals(12, calendarRequests())
            gate.countDown()

            val full = withTimeout(30_000) {
                MyRecapRunner.state.first { (it is MyRecapState.Done && it.recap.detailed) || it is MyRecapState.Failed }
            }
            assertIs<MyRecapState.Done>(full)
            assertEquals("롤토체스", full.recap.topGalleries.first().name)
            // 글 줄의 댓글 수 칸을 읽어 올해의 글·받은 댓글을 낸다. 받은 방명록은 달력 것을 이어받는다(활동한 2일 × 1개).
            assertEquals(4, full.recap.topPost?.replies)
            assertEquals(12, full.recap.receivedReplies)
            assertEquals(2, quick.guestbook)
            assertEquals(2, full.recap.guestbook)
            // 빠른 리캡 뒤 이어 읽기: 카드는 새로 생긴 장만, 화면은 새로 그린다(빠른 리캡 화면과 열쇠가 다르다).
            assertTrue(full.afterQuick)
            assertTrue(full.run != filling.view)
            assertEquals("내 디시 리캡이 완성됐어요", recapResultNotice(full)?.first)
            assertEquals(12, calendarRequests())
            // 달력부터 목록까지 한 실행이라 잠자기 막기도 한 번.
            assertEquals(1, held)
            withTimeout(5_000) { while (closed.get() < 1) kotlinx.coroutines.delay(10) }
        } finally {
            KeepAwake.platform = before
        }
    }

    @Test
    fun aGallogBlockRestsWithTheNoticeThenReadsOnByItself() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 30, LocalDate.of(2026, 3, 6))
        GallogWork.blockMillis = 300
        var once = true
        gallog.beforeList = { _, _, page -> if (page == 2 && once) { once = false; gallog.homeBlank = true; FakeDc.ok("") } else null }
        try {
            MyRecapRunner.start(cleaner, today = today)
            val resting = withTimeout(30_000) {
                MyRecapRunner.state.first { (it is MyRecapState.Loading && it.gallogBlockedMinutes != null) || it is MyRecapState.Done && it.recap.detailed || it is MyRecapState.Failed }
            }
            assertIs<MyRecapState.Loading>(resting)
            assertEquals(1, resting.gallogBlockedMinutes)
            assertEquals("디시가 갤로그를 잠시 막았어요 · 약 1분 뒤 이어서 읽어요", recapServiceNotice(resting, today)?.text)
            assertNull(recapServiceNotice(resting, today)?.percent)
            assertEquals("디시가 갤로그를 잠시 막았어요 · 약 1분 뒤 이어서 읽어요", com.dccleaner.app.ui.recap.recapFillTitle(resting))
            assertEquals("읽는 동안 브라우저로 갤로그를 자주 열면 더 막히기 쉬워요", com.dccleaner.app.ui.recap.recapFillNote(resting, 600, ""))
            // 풀리면 다시 받기 없이 저절로 이어 읽어 끝낸다.
            val done = withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done && it.recap.detailed || it is MyRecapState.Failed } }
            assertIs<MyRecapState.Done>(done)
            assertEquals(30, done.recap.posts)
        } finally {
            GallogWork.blockMillis = GallogWork.BLOCK_MILLIS
            GallogWork.resetForTest()
        }
    }

    @Test
    fun emptyOrMissingCalendarGoesStraightToTheList() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate.of(2026, 3, 1))
        // 비공개 등으로 달력이 모두 0이면 목록을 읽는다.
        calendarReply = { month -> FakeDc.ok(calendarHtml(2026, month, emptyMap())) }
        MyRecapRunner.start(cleaner, today = today)
        val done = withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done || it is MyRecapState.Failed } }
        assertIs<MyRecapState.Done>(done)
        assertTrue(done.recap.detailed)
        // 달력 없이 바로 만든 자세한 리캡은 카드 전체를 보인다.
        assertFalse(done.afterQuick)
        assertEquals(3, done.recap.posts)

        // 달력이 500이면 그 달을 짧게 다시 받아 보고(처음 + 2번) 목록으로.
        MyRecapRunner.clear()
        dc.requests.clear()
        calendarReply = { FakeDc.Reply(500, "") }
        MyRecapRunner.start(cleaner, today = today)
        val fallback = withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done || it is MyRecapState.Failed } }
        assertIs<MyRecapState.Done>(fallback)
        assertTrue(fallback.recap.detailed)
        assertFalse(fallback.afterQuick)
        assertEquals(3, calendarRequests())
    }

    @Test
    fun failedDetailKeepsTheQuickRecapAndResumesWhereItStopped() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 50, LocalDate.of(2026, 3, 1))
        gallog.add("comment", "3", "롤토체스", "tft", 30, LocalDate.of(2026, 4, 2))
        var broken = true
        gallog.beforeList = { type, _, page -> if (broken && type == "comment" && page == 2) FakeDc.Reply(502, "") else null }
        MyRecapRunner.start(cleaner, today = today)
        val failed = withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Failed } }
        assertIs<MyRecapState.Failed>(failed)
        assertTrue(failed.canResume)
        assertFalse(failed.loginExpired)
        assertEquals(80, failed.quick?.total)
        assertEquals("자세한 리캡을 만들지 못했어요", recapResultNotice(failed)?.first)
        val postPages = listRequests("posting")

        // 빠른 리캡으로 돌아가면 남은 만큼만 어림한다(글은 다 읽음, 댓글 30개 중 20개 읽음).
        MyRecapRunner.backToQuick()
        val back = assertIs<MyRecapState.Done>(MyRecapRunner.state.value)
        assertTrue(back.openSummary)
        assertEquals(recapEstimateSeconds(0, 10), back.detailSeconds)
        assertNull(recapResultNotice(back))

        broken = false
        MyRecapRunner.detail(today = today)
        val done = withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done && it.recap.detailed } }
        assertIs<MyRecapState.Done>(done)
        assertEquals(50, done.recap.posts)
        assertEquals(30, done.recap.comments)
        // 글 목록은 다시 받지 않았다.
        assertEquals(postPages, listRequests("posting"))
    }

    @Test
    fun blockedCalendarResumesWithTheLists() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate.of(2026, 3, 1))
        calendarReply = { FakeDc.Reply(403, "") }
        MyRecapRunner.start(cleaner, today = today)
        val failed = withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Failed } }
        assertIs<MyRecapState.Failed>(failed)
        assertTrue(failed.canResume)
        assertEquals(1, calendarRequests())
        MyRecapRunner.resume(today = today)
        val done = withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done } }
        assertIs<MyRecapState.Done>(done)
        assertEquals(3, done.recap.posts)
        // 달력을 다시 두드리지 않았다.
        assertEquals(1, calendarRequests())
    }

    @Test
    fun detailDaysLaterReadsUpToThatDayAndThenDropsTheReadRows() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate.of(2026, 3, 1))
        holdLists()
        MyRecapRunner.start(cleaner, today = today)
        filling()
        // 그만 읽고 며칠 뒤 "이어서 채우기".
        MyRecapRunner.stop()
        gate.countDown()
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 2, LocalDate.of(2026, 12, 9))
        MyRecapRunner.detail(today = LocalDate.of(2026, 12, 10))
        val done = withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done && it.recap.detailed } }
        assertIs<MyRecapState.Done>(done)
        assertEquals(LocalDate.of(2026, 12, 10), done.recap.to)
        assertEquals(5, done.recap.posts)
        // 끝나면 읽기 진행을 버려 빠른 리캡으로 돌아갈 것도 없다.
        MyRecapRunner.backToQuick()
        assertEquals(done, MyRecapRunner.state.value)
    }

    @Test
    fun waitingForAnotherJobLetsThePcSleep() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate.of(2026, 3, 1))
        val held = AtomicInteger()
        val before = KeepAwake.platform
        KeepAwake.platform = { held.incrementAndGet(); AutoCloseable { held.decrementAndGet() } }
        MyRecapRunner.setFastBusy(true)
        try {
            MyRecapRunner.start(cleaner, today = today)
            withTimeout(10_000) { MyRecapRunner.state.first { it is MyRecapState.Loading && it.waiting } }
            withTimeout(5_000) { while (held.get() != 0) kotlinx.coroutines.delay(10) }
            MyRecapRunner.setFastBusy(false)
            withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done } }
            withTimeout(5_000) { while (held.get() != 0) kotlinx.coroutines.delay(10) }
        } finally {
            MyRecapRunner.setFastBusy(false)
            KeepAwake.platform = before
        }
    }

    @Test
    fun stoppingTheReadKeepsTheQuickRecapOnTheSameScreen() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate.of(2026, 3, 1))
        holdLists()
        MyRecapRunner.start(cleaner, today = today)
        val filling = filling()
        MyRecapRunner.stop()
        gate.countDown()
        val back = assertIs<MyRecapState.Done>(MyRecapRunner.state.value)
        assertFalse(back.recap.detailed)
        assertTrue(back.openSummary)
        // 읽던 화면과 같은 열쇠라 보던 요약이 처음으로 돌아가지 않는다. 그만 읽은 것은 알리지 않는다.
        assertEquals(filling.view, back.run)
        assertNull(recapResultNotice(back))
        // "이어서 채우기"도 같은 화면에서 이어진다.
        MyRecapRunner.detail()
        val again = filling()
        assertEquals(filling.view, again.view)
        withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done && it.recap.detailed } }
        Unit
    }

    @Test
    fun remakeWhileReadingStartsOverWithoutPassingIdle() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate.of(2026, 3, 1))
        holdLists()
        MyRecapRunner.start(cleaner, today = today)
        filling()
        // 읽는 중에 그냥 시작하면 무시한다(두 번 눌러도 처음부터 다시 읽지 않게).
        MyRecapRunner.start(cleaner, today = today)
        assertEquals(12, calendarRequests())
        val seen = mutableListOf<MyRecapState>()
        val watch = launch(kotlinx.coroutines.Dispatchers.Unconfined) { MyRecapRunner.state.collect { seen += it } }
        val listsBefore = listRequests("posting")
        MyRecapRunner.start(cleaner, today = today, restart = true)
        // 앞 실행은 나가 있던 목록 요청을 끊고 끝난 뒤에야 새 실행이 달력부터 다시 읽는다(앞 실행은 더 요청하지 않는다).
        withTimeout(10_000) { while (listRequests("posting") < listsBefore + 1) kotlinx.coroutines.delay(10) }
        assertEquals(24, calendarRequests())
        kotlinx.coroutines.delay(300)
        assertEquals(listsBefore + 1, listRequests("posting"))
        gate.countDown()
        withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done && it.recap.detailed } }
        watch.cancel()
        // 안드로이드 서비스가 끝난 줄 알고 내려가지 않게 처음 상태를 거치지 않는다.
        assertTrue(seen.none { it is MyRecapState.Idle })
        assertEquals(24, calendarRequests())
    }

    /** 빠른 리캡은 나오는 즉시, 자세한 리캡은 다 읽은 뒤 파일로(앱이 정리돼도 남게). 앱이 다시 켜지면 되살리고, 이어서 채우기는 목록을 처음부터. */
    @Test
    fun savesQuickThenDetailedAndFillsARestoredQuickRecapFromTheStart() = runBlocking {
        val savedDir = ResultFiles.dir
        val savedCleaner = CommentDccons.cleaner
        val dir = java.nio.file.Files.createTempDirectory("recap").toFile()
        ResultFiles.dir = dir
        try {
            gallog.add("posting", "2", "싱글벙글", "singlebungle", 3, LocalDate.of(2026, 3, 1))
            gallog.add("comment", "2", "싱글벙글", "singlebungle", 4, LocalDate.of(2026, 3, 2))
            holdLists()
            MyRecapRunner.start(cleaner, today = today)
            val quick = filling().quick!!
            assertEquals(quick, MyRecapStore.load("tester")!!.recap)
            gate.countDown()
            val done = assertIs<MyRecapState.Done>(withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done } })
            assertEquals(done.recap, MyRecapStore.load("tester")!!.recap)

            // 자세히 읽다 앱이 정리됐다고 치고(파일엔 빠른 리캡만), 다시 켜서 되살린다.
            MyRecapRunner.cancel()
            MyRecapStore.save("tester", quick, emptyMap())
            MyRecapRunner.restore("tester", today)
            assertEquals(quick, assertIs<MyRecapState.Done>(MyRecapRunner.state.value).recap)
            CommentDccons.cleaner = cleaner
            val calendars = calendarRequests()
            val lists = listRequests("posting")
            MyRecapRunner.detail(today)
            val again = assertIs<MyRecapState.Done>(withTimeout(30_000) { MyRecapRunner.state.first { it is MyRecapState.Done && it.recap.detailed } })
            assertEquals(done.recap, again.recap)
            // 달력은 다시 읽지 않고, 글 목록은 1쪽부터 다시 읽는다.
            assertEquals(calendars, calendarRequests())
            assertTrue(listRequests("posting") > lists)
            assertEquals(again.recap, MyRecapStore.load("tester")!!.recap)
        } finally {
            CommentDccons.cleaner = savedCleaner
            MyRecapRunner.clear()
            ResultFiles.dir = savedDir
            dir.deleteRecursively()
        }
    }
}

package com.dccleaner.app.ranking

import com.dccleaner.app.network.CommentListPace
import com.dccleaner.app.network.DC_WALL_MESSAGE
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.userposts.UserPostSearchCrawler
import com.dccleaner.app.userposts.UserPostSearchException
import com.dccleaner.app.userposts.UserPostSearchSession
import com.dccleaner.app.userposts.UserPostTarget
import com.dccleaner.app.userposts.UserPostTargetKind
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * 갤창랭킹 수집·반고닉 글 찾기에 디시가 평소와 다른 응답을 줄 때. 목록 모양·리다이렉트는 2026-12-05 실제 공개 페이지에서 확인:
 * - 정식 주소로 마이너 갤러리를 열면 HTTP 302 → `https://gall.dcinside.com/mgallery/board/lists/?id=…`(page 없음).
 * - 목록·검색에서 끝을 넘은 쪽은 HTTP 302 → 같은 주소의 마지막 쪽(page=마지막).
 * - 없는 갤러리는 HTTP 404.
 * 댓글 API(POST)와 알림 스크립트 페이지는 실제로 받아 보지 않았다(모양은 코드·기존 시험에서).
 */
class OddDcResponseCrawlTest {
    init { com.dccleaner.app.network.FakeDc.noCommentListPace() }

    private val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    private class Row(val no: Long, val nick: String, val uid: String, val ip: String, val at: LocalDateTime, val comments: Int = 0)

    private fun listPage(title: String, rows: List<Row>, paging: String = "", searchNext: String? = null): String {
        val body = rows.joinToString("\n") { r ->
            """<tr class="ub-content us-post" data-no="${r.no}" data-type="icon_txt" >
			  <td class="gall_num">${r.no}</td>
			  <td class="gall_tit ub-word"><a href="/board/view/?id=g&no=${r.no}&page=1" view-msg =""><em class="icon_img icon_txt"></em>제목 ${r.no}</a>
			  ${if (r.comments > 0) """<a class="reply_numbox" href="#"><span class="reply_num">[${r.comments}]</span></a>""" else ""}</td>
			  <td class="gall_writer ub-writer" data-nick="${r.nick}" data-uid="${r.uid}" data-ip="${r.ip}" data-loc="list">
			  	<div class="addbox"><span class='nickname' title='${r.nick}'><em>${r.nick}</em></span></div>
			  </td>
			  <td class="gall_date" title="${r.at.format(time)}">12.04</td>
			  <td class="gall_count">60</td>
			  <td class="gall_recommend">0</td>
			</tr>"""
        }
        val next = searchNext?.let { """<a href="/board/lists/?id=g&page=1&search_pos=$it&s_type=search_name&s_keyword=.EB.8B.89" class="search_next">다음 검색</a>""" }.orEmpty()
        return """<!DOCTYPE html><html><head><title>$title - 커뮤니티 포털 디시인사이드</title></head><body>
            <table class="gall_list"><tbody class="listwrap2 ">$body</tbody></table>
            <div class="bottom_paging_box iconpaging">$paging$next</div></body></html>"""
    }

    /** 갤러리 g: 글 250개(10분 간격), 목록 100개씩 3쪽. 끝을 넘은 쪽은 실제처럼 마지막 쪽으로 302. */
    private fun rankingDc(oddPage: (page: Int) -> FakeDc.Reply? = { null }): FakeDc {
        val now = kstNow().minusMinutes(5)
        val rows = (0 until 250).map { i -> Row(1250L - i, "닉${i % 7}", if (i % 2 == 0) "u${i % 7}" else "", if (i % 2 == 0) "" else "1.${i % 7}", now.minusMinutes(i * 10L), comments = if (i < 3) 1 else 0) }
        return FakeDc { request ->
            val url = request.url
            when {
                url.encodedPath == "/board/lists/" && url.queryParameter("id") == "g" -> {
                    val page = url.queryParameter("page")?.toInt() ?: 1
                    val size = url.queryParameter("list_num")?.toInt() ?: 50
                    val last = (rows.size + size - 1) / size
                    oddPage(page) ?: if (page > last) FakeDc.Reply(302, "", "/board/lists/?id=g&page=$last&list_num=$size")
                    else FakeDc.ok(listPage("테스트", rows.drop((page - 1) * size).take(size)))
                }
                url.encodedPath == "/board/comment/" -> FakeDc.ok(
                    """{"total_cnt":1,"comment_cnt":1,"comments":[{"no":"77","name":"댓글러","user_id":"c1","ip":"","reg_date":"${now.format(DateTimeFormatter.ofPattern("MM.dd HH:mm:ss"))}","memo":"댓글","depth":0,"gallog_icon":"","del_yn":"N","nicktype":"00"}]}"""
                )
                else -> FakeDc.Reply(404, "")
            }
        }
    }

    private fun collect(dc: FakeDc): Int = runBlocking {
        // 막힘에서 1분씩 쉬지 않게(쉬는 시간은 blockedListWaitsLongerAndShowsTheBlock이 따로 본다).
        val crawler = GalleryRankingCrawler(dc.client, ownPages = CommentListPace(gapMillis = 0, pauseMillis = 100))
        val today = kstToday()
        var posts = 0
        try {
            withTimeout(30_000) {
                crawler.collectPosts(RankingGallery("g", GalleryKind.MAJOR, "테스트"), today.minusDays(3)..today, CommentTargets(), { posts++ }, {})
            }
        } finally { FakeDc.close(dc) }
        posts
    }

    /** 디시가 글 목록을 막아 빈 본문(200·0바이트)을 주면 갤 끝으로 보고 조용히 끝내지 않고, 풀릴 때까지 기다렸다 이어 읽는다. */
    @Test fun blankListPageIsABlockNotTheEnd() {
        var blanks = 2
        val dc = rankingDc { page -> if (page == 2 && blanks > 0) { blanks--; FakeDc.ok("") } else null }
        assertEquals(250, collect(dc), "막힌 쪽을 끝으로 봄")
        assertEquals(0, blanks)
    }

    /** 막혔으면 더 긴 한도까지 기다리고 그동안 막힘을 알린다. */
    @Test fun blockedListWaitsLongerAndShowsTheBlock(): Unit = runBlocking {
        val dc = rankingDc { page -> if (page == 2) FakeDc.ok("") else null }
        val pages = CommentListPace(gapMillis = 0, pauseMillis = 300, giveUpMillis = 2_500)
        val crawler = GalleryRankingCrawler(dc.client, listGiveUpMillis = 500, ownPages = pages)
        val today = kstToday()
        var seenBlocked = false
        val started = System.nanoTime()
        try {
            coroutineScope {
                val watch = launch { while (true) { if (pages.blockedMillis() != null) seenBlocked = true; delay(50) } }
                assertFailsWith<GalleryRankingException> {
                    withTimeout(30_000) {
                        crawler.collectPosts(RankingGallery("g", GalleryKind.MAJOR, "테스트"), today.minusDays(3)..today, CommentTargets(), {}, {})
                    }
                }
                watch.cancel()
            }
        } finally { FakeDc.close(dc) }
        assertTrue((System.nanoTime() - started) / 1_000_000 >= 2_500, "막혔는데 짧은 한도로 그만둠")
        assertTrue(seenBlocked, "막힌 동안 안내 신호가 없음")
    }

    /** 기간 시작에 닿으면 같이 보낸 뒷쪽이 막혀 있어도 기다리지 않고 끝낸다. */
    @Test fun reachingTheStartDoesNotWaitForBlockedLaterPages(): Unit = runBlocking {
        // 글은 10분 간격이라 오늘 0시는 늘 1~2쪽 안이다. 3쪽은 계속 막혀 있다.
        val dc = rankingDc { page -> if (page == 3) FakeDc.ok("") else null }
        val today = kstToday()
        var posts = 0
        val started = System.nanoTime()
        try {
            withTimeout(20_000) {
                GalleryRankingCrawler(dc.client).collectPosts(RankingGallery("g", GalleryKind.MAJOR, "테스트"), today..today, CommentTargets(), { posts++ }, {})
            }
        } finally { FakeDc.close(dc) }
        assertTrue(posts > 0)
        assertTrue((System.nanoTime() - started) / 1_000_000 < 10_000, "막힌 뒷쪽을 기다림")
    }

    /** 글 목록을 계속 못 받으면 몇 초가 아니라 정한 시간만큼 기다린 뒤 그만둔다. */
    @Test fun listFailureWaitsBeforeGivingUp(): Unit = runBlocking {
        val dc = rankingDc { page -> if (page == 2) FakeDc.Reply(503, "") else null }
        val crawler = GalleryRankingCrawler(dc.client, listGiveUpMillis = 4_000)
        val today = kstToday()
        val started = System.nanoTime()
        try {
            assertFailsWith<GalleryRankingException> {
                withTimeout(30_000) {
                    crawler.collectPosts(RankingGallery("g", GalleryKind.MAJOR, "테스트"), today.minusDays(3)..today, CommentTargets(), {}, {})
                }
            }
        } finally { FakeDc.close(dc) }
        assertTrue((System.nanoTime() - started) / 1_000_000 >= 4_000, "정한 시간 전에 그만둠")
    }

    /**
     * 읽는 사이 새 글이 올라와 쪽이 밀리면 다음 쪽 첫머리에 이미 본 글이 다시 온다(한 번만 센다).
     * 3쪽 맨 아래에 제자리보다 위로 올라온 글(700, 제자리는 4쪽)이 끌올 거르기를 빠져나가도, 그 위 번호(705~701)를 버리지 않는다.
     * '본 가장 작은 번호 이상이면 본 글'로 거르면 여기서 5개를 잃는다.
     */
    @Test fun shiftedPagesAndABumpedPostAtAPageBottomKeepEveryPostOnce(): Unit = runBlocking {
        val now = kstNow().minusMinutes(5)
        fun row(no: Long) = Row(no, "닉", "u", "", now.minusMinutes(1000 - no))
        val pages = listOf(
            (1000L downTo 901L).map(::row),
            (905L downTo 806L).map(::row),                            // 새 글 5개만큼 밀림: 905~901 다시
            (805L downTo 707L).map(::row) + row(700),                 // 맨 아래 700은 제자리가 아님
            (706L downTo 607L).map(::row)                             // 700의 제자리
        )
        val dc = FakeDc { request ->
            val url = request.url
            val page = url.queryParameter("page")?.toInt() ?: 1
            when {
                url.encodedPath != "/board/lists/" -> FakeDc.Reply(404, "")
                page > pages.size -> FakeDc.Reply(302, "", "/board/lists/?id=g&page=${pages.size}&list_num=100")
                else -> FakeDc.ok(listPage("테스트", pages[page - 1]))
            }
        }
        val seen = ArrayList<Long>()
        try {
            val today = kstToday()
            withTimeout(30_000) {
                GalleryRankingCrawler(dc.client).collectPosts(RankingGallery("g", GalleryKind.MAJOR, "테스트"),
                    today.minusDays(3)..today, CommentTargets(), { seen += it.no }, {})
            }
        } finally { FakeDc.close(dc) }
        assertEquals(seen.size, seen.toSet().size, "같은 글을 두 번 셈")
        assertEquals((1000L downTo 607L).toSet(), seen.toSet())
    }

    /** [pages]를 쪽마다 100개씩 주는 가짜 목록에서 글을 모은다. 없는 쪽은 실제처럼 다른 쪽으로 302(빈 쪽으로 본다). */
    private fun collectNos(pages: (page: Int) -> List<Row>?): List<Long> = runBlocking {
        val dc = FakeDc(maxRequests = 10_000) { request ->
            val url = request.url
            val page = url.queryParameter("page")?.toInt() ?: 1
            val rows = pages(page)
            when {
                url.encodedPath != "/board/lists/" -> FakeDc.Reply(404, "")
                rows == null -> FakeDc.Reply(302, "", "/board/lists/?id=g&page=1&list_num=100")
                else -> FakeDc.ok(listPage("테스트", rows))
            }
        }
        val seen = ArrayList<Long>()
        try {
            val today = kstToday()
            withTimeout(60_000) {
                GalleryRankingCrawler(dc.client).collectPosts(RankingGallery("g", GalleryKind.MAJOR, "테스트"),
                    today.minusDays(3)..today, CommentTargets(), { seen += it.no }, {})
            }
        } finally { FakeDc.close(dc) }
        seen
    }

    /** 3쪽까지 읽은 뒤 새 글 650개가 한꺼번에 올라오면, 이미 본 1~3쪽 글이 7~10쪽에 다시 온다. 한 번만 센다. */
    @Test fun manyNewPostsBetweenBatchesAreNotCountedTwice() {
        val now = kstNow().minusMinutes(5)
        val old = (0 until 1200).map { i -> Row(10_000L - i, "닉", "u", "", now.minusMinutes(2000L + i)) }
        val fresh = (0 until 650).map { j -> Row(20_000L - j, "닉", "u", "", now.minusMinutes(1000L + j)) }
        var list = old
        val lock = Any()
        val seen = collectNos { page ->
            synchronized(lock) {
                // 4쪽 묶음을 주기 전에 새 글이 올라온다.
                if (page >= 4 && list === old) list = fresh + old
                list.drop((page - 1) * 100).take(100).takeIf { it.isNotEmpty() }
            }
        }
        assertEquals(seen.size, seen.toSet().size, "같은 글을 ${seen.size - seen.toSet().size}번 더 셈")
        assertEquals((old.map { it.no } + fresh.drop(300).map { it.no }).toSet(), seen.toSet())
    }

    /**
     * 1쪽에 큰 번호 구멍(199952 → 100049)이 있으면 끝 글 거르기 기준(평균 간격×10)이 느슨해져, 맨 아래 끌올 글 99000이 남는다.
     * 그 제자리는 1,000개 아래(11쪽)다. 거기서 다시 와도 한 번만 센다.
     */
    @Test fun bumpedPostWhoseRealPlaceIsFarBelowIsNotCountedTwice() {
        val now = kstNow().minusMinutes(5)
        val order = (200_000L downTo 199_952L) + (100_049L downTo 98_001L)
        fun row(no: Long) = Row(no, "닉", "u", "", now.minusMinutes(order.indexOf(no).toLong()))
        val firstPage = order.take(98).map(::row) + row(99_000)
        val rest = order.drop(98).map(::row).chunked(100)
        val seen = collectNos { page -> if (page == 1) firstPage else rest.getOrNull(page - 2) }
        assertEquals(seen.size, seen.toSet().size, "같은 글을 ${seen.size - seen.toSet().size}번 더 셈")
        assertEquals(order.toSet(), seen.toSet())
    }

    @Test fun minorGalleryOpenedWithTheMajorAddressIsFound(): Unit = runBlocking {
        val dc = FakeDc { request ->
            val url = request.url
            when (url.encodedPath) {
                "/board/lists/" -> FakeDc.Reply(302, "", "https://gall.dcinside.com/mgallery/board/lists/?id=${url.queryParameter("id")}")
                "/mgallery/board/lists/" -> FakeDc.ok(listPage("미국 주식 마이너 갤러리", listOf(Row(1, "a", "u", "", kstNow()))))
                else -> FakeDc.Reply(404, "")
            }
        }
        try {
            val gallery = GalleryRankingCrawler(dc.client).resolve("https://gall.dcinside.com/board/lists/?id=stockus")
            assertEquals(GalleryKind.MINOR, gallery.kind)
            assertEquals("미국 주식 마이너 갤러리", gallery.name)
            assertFailsWith<GalleryRankingException> { GalleryRankingCrawler(FakeDc { FakeDc.Reply(404, "") }.client).resolve("nogallery") }
        } finally { FakeDc.close(dc) }
    }

    /** 막힌 동안(200·빈 본문) 시작하면 '주소를 확인해 주세요'가 아니라 풀릴 때까지 기다린다. 기다리지 않는 곳은 막혔다고 알린다. */
    @Test fun blockedGalleryCheckIsNotAWrongAddress(): Unit = runBlocking {
        var asked = 0
        // 막힘 두 번 → 기다리는 중 서버 오류 한 번 → 풀림
        val dc = FakeDc { asked++; if (asked <= 2) FakeDc.ok("") else if (asked == 3) FakeDc.Reply(520, "") else FakeDc.ok(listPage("테스트", listOf(Row(1, "a", "u", "", kstNow())))) }
        val blockedDc = FakeDc { FakeDc.ok("") }
        try {
            // 정식 갤을 못 보고 마이너로 넘어가면 종류가 달라진다.
            assertEquals(GalleryKind.MAJOR, GalleryRankingCrawler(dc.client, ownPages = CommentListPace(gapMillis = 0, pauseMillis = 50)).resolve("https://gall.dcinside.com/board/lists/?id=gg").kind)
            val e = assertFailsWith<GalleryRankingException> { GalleryRankingCrawler(blockedDc.client, ownPages = CommentListPace(gapMillis = 0, giveUpMillis = 0)).resolve("nogallery") }
            assertTrue(!e.badInput)
            assertTrue("잠시" in e.message.orEmpty(), e.message)
            val search = com.dccleaner.app.userposts.UserPostSearchCrawler(blockedDc.client)
            assertFailsWith<com.dccleaner.app.userposts.UserPostSearchException> { withTimeout(5_000) { search.resolveGallery("nogallery") } }
        } finally { FakeDc.close(dc); FakeDc.close(blockedDc) }
    }

    /** 디시 방어망(Cloudflare)의 403: 순위는 댓글을 빼고 끝내지 않고 멈추며, 주소·인터넷 탓으로 알리지 않는다. 한 번 튄 것은 넘어간다. */
    @Test fun cloudflareWallStopsInsteadOfDroppingComments(): Unit = runBlocking {
        val wall = FakeDc.Reply(403, """<title>Just a moment...</title><script>window._cf_chl_opt = {};</script>""")
        val gallery = RankingGallery("g", GalleryKind.MAJOR, "테스트")
        val base = rankingDc()
        suspend fun comments(walls: Int, reply: FakeDc.Reply): Pair<Int, Int> {
            val left = java.util.concurrent.atomic.AtomicInteger(walls)
            val dc = FakeDc { if (it.url.encodedPath == "/board/comment/" && left.getAndDecrement() > 0) reply else base.route(it) }
            val targets = CommentTargets().apply { add(1250, 1); close(1) }
            var got = 0
            try { withTimeout(20_000) { GalleryRankingCrawler(dc.client).collectComments(gallery, targets, { _, _ -> got++ }, {}) } } finally { FakeDc.close(dc) }
            return got to dc.requests.size
        }
        val walled = FakeDc { wall }
        try {
            assertEquals(DC_WALL_MESSAGE, assertFailsWith<GalleryRankingException> { comments(99, wall) }.message)
            assertEquals(1 to 2, comments(1, wall))
            assertEquals(0 to 3, comments(99, FakeDc.Reply(403, """<script src="/cdn-cgi/challenge-platform/scripts/jsd/main.js"></script>""")), "디시가 스스로 준 403은 예전처럼 그 쪽만 뺀다")
            val crawler = GalleryRankingCrawler(walled.client)
            val today = kstToday()
            val wrong = assertFailsWith<GalleryRankingException> { crawler.resolve("gg") }
            assertEquals(DC_WALL_MESSAGE to false, wrong.message to wrong.badInput)
            assertEquals(DC_WALL_MESSAGE, assertFailsWith<GalleryRankingException> { crawler.defaultNick(gallery) }.message)
            assertEquals(DC_WALL_MESSAGE, assertFailsWith<GalleryRankingException> {
                withTimeout(20_000) { crawler.collectPosts(gallery, today..today, CommentTargets(), {}, {}) }
            }.message)
            val search = assertFailsWith<UserPostSearchException> { UserPostSearchCrawler(walled.client).searchPage(gallery, "닉", "", 1) }
            assertEquals(DC_WALL_MESSAGE to true, search.message to search.blocked)
            assertEquals(DC_WALL_MESSAGE, assertFailsWith<UserPostSearchException> { UserPostSearchCrawler(walled.client).gallogNickname("me1") }.message)
            // 한 번 튄 것은 다시 받아 이어 간다. 앞선 서버 오류 두 번은 방어망 횟수에 섞지 않는다.
            var asked = 0
            val blip = FakeDc { asked++; if (asked == 1) wall else FakeDc.ok(listPage("테스트", listOf(Row(1, "a", "u", "", kstNow())))) }
            assertEquals(1, UserPostSearchCrawler(blip.client).searchPage(gallery, "닉", "", 1).posts.size)
            FakeDc.close(blip)
            // 서버 오류 뒤 한 번 막힌 것은 막힘이 아니다('처음 글까지'가 쉬었다 이어 간다).
            var turn = 0
            val late = FakeDc { if (++turn < 3) FakeDc.Reply(503, "") else wall }
            assertEquals(false, assertFailsWith<UserPostSearchException> { UserPostSearchCrawler(late.client).searchPage(gallery, "닉", "", 1) }.blocked)
            FakeDc.close(late)
            var tries = 0
            val mixed = rankingDc { page -> if (page != 2) null else when (++tries) { 1, 2 -> FakeDc.Reply(503, ""); 3 -> wall; else -> null } }
            assertEquals(250, collect(mixed))
        } finally { FakeDc.close(walled); FakeDc.close(base) }
    }

    /** 글 목록과 댓글이 함께 막혔다 풀려도 글·댓글 수는 막히지 않았을 때와 같다. */
    @Test fun listAndCommentsBlockedTogetherLoseNothing(): Unit = runBlocking {
        suspend fun run(block: Boolean): Pair<Int, Int> {
            val lists = java.util.concurrent.atomic.AtomicInteger(if (block) 3 else 0)
            val pages = java.util.concurrent.atomic.AtomicInteger(if (block) 3 else 0)
            val base = rankingDc { page -> if (page >= 2 && lists.getAndDecrement() > 0) FakeDc.ok("") else null }
            val dc = FakeDc { request ->
                if (request.url.encodedPath == "/board/comment/" && pages.getAndDecrement() > 0) FakeDc.ok("") else base.route(request)
            }
            val crawler = GalleryRankingCrawler(dc.client, CommentListPace(gapMillis = 0, pauseMillis = 50), ownPages = CommentListPace(gapMillis = 0, pauseMillis = 50))
            val gallery = RankingGallery("g", GalleryKind.MAJOR, "테스트")
            val posts = java.util.concurrent.atomic.AtomicInteger()
            val comments = java.util.concurrent.atomic.AtomicInteger()
            val targets = CommentTargets()
            try {
                withTimeout(30_000) {
                    coroutineScope {
                        launch { crawler.collectComments(gallery, targets, { _, _ -> comments.incrementAndGet() }, {}) }
                        crawler.collectPosts(gallery, kstToday().minusDays(3)..kstToday(), targets, { posts.incrementAndGet() }, {})
                    }
                }
            } finally { FakeDc.close(dc); FakeDc.close(base) }
            assertEquals(0, targets.missedPages)
            return posts.get() to comments.get()
        }
        assertEquals(250 to 3, run(block = false))
        assertEquals(250 to 3, run(block = true))
    }

    @Test fun postsAreCollectedToTheEndWhenTheLastPageRedirects() {
        assertEquals(250, collect(rankingDc()))
    }

    /** 목록 2쪽이 한 번 200 + 알림 스크립트로 오면(모양 실제 확인 안 함) 그 뒤를 버리고 끝내면 안 된다(재시도하거나 실패로 알려야 함). */
    @Test fun alertPageInTheMiddleDoesNotEndTheCollectionSilently() {
        var served = false
        val posts = runCatching {
            collect(rankingDc { page ->
                if (page == 2 && !served) { served = true; FakeDc.ok("""<script type="text/javascript">alert("잠시 후 다시 이용해 주세요.");history.back();</script>""") } else null
            })
        }
        posts.onSuccess { assertEquals(250, it, "목록 한 쪽이 이상하게 오자 글 ${it}개에서 조용히 끝남(250개 중)") }
    }

    /** 댓글 API가 200에 JSON이 아닌 페이지를 한 번 주면(모양 실제 확인 안 함) 다시 받아야 한다(실패 응답은 3번까지 다시 받는다). */
    @Test fun nonJsonCommentPageIsRetriedLikeAFailedOne(): Unit = runBlocking {
        var first = true
        val base = rankingDc()
        val dc = FakeDc { request ->
            if (request.url.encodedPath == "/board/comment/" && first) { first = false; FakeDc.ok("<html><body>잠시 후 다시</body></html>") }
            else base.route(request)
        }
        val crawler = GalleryRankingCrawler(dc.client)
        val targets = CommentTargets().apply { add(1250, 1); close(1) }
        var comments = 0
        try {
            withTimeout(20_000) {
                crawler.collectComments(RankingGallery("g", GalleryKind.MAJOR, "테스트"), targets, { _, _ -> comments++ }, {})
            }
        } finally { FakeDc.close(dc); FakeDc.close(base) }
        assertEquals(1, comments, "JSON이 아닌 200 응답을 '댓글 0개'로 받아들임(다시 받지 않음)")
    }

    /** 디시가 막으면(200·빈 본문) 3번 만에 그 댓글 쪽을 버리지 않고, 다 같이 쉰 뒤 다시 받는다(사용자 2026-12-13). */
    @Test fun blockedCommentPageIsWaitedOutNotDropped(): Unit = runBlocking {
        var blanks = 5
        val base = rankingDc()
        val dc = FakeDc { request ->
            if (request.url.encodedPath == "/board/comment/" && blanks > 0) { blanks--; FakeDc.ok("") }
            else base.route(request)
        }
        val crawler = GalleryRankingCrawler(dc.client, CommentListPace(gapMillis = 0, pauseMillis = 40))
        val targets = CommentTargets().apply { add(1250, 1); close(1) }
        var comments = 0
        val started = System.nanoTime()
        try {
            withTimeout(20_000) {
                crawler.collectComments(RankingGallery("g", GalleryKind.MAJOR, "테스트"), targets, { _, _ -> comments++ }, {})
            }
        } finally { FakeDc.close(dc); FakeDc.close(base) }
        assertEquals(0, blanks)
        assertEquals(1, comments, "막힌 댓글 쪽을 버림")
        assertTrue((System.nanoTime() - started) / 1_000_000 >= 5 * 40, "막힐 때마다 쉬지 않고 바로 다시 보냄")
    }

    /** 와이파이가 끊기거나(통신 실패) 디시가 503을 주면 그 댓글 쪽을 버리지 않고 풀릴 때까지 쉬며 다시 받는다(예전엔 3번 만에 버렸다). */
    @Test fun commentPageSurvivesShortOutages(): Unit = runBlocking {
        var offline = 2
        var failures = 2
        val base = rankingDc()
        val dc = FakeDc { request ->
            when {
                request.url.encodedPath != "/board/comment/" -> base.route(request)
                offline > 0 -> { offline--; throw java.io.IOException("끊김") }
                failures > 0 -> { failures--; FakeDc.Reply(503, "") }
                else -> base.route(request)
            }
        }
        var comments = 0
        try {
            withTimeout(60_000) {
                GalleryRankingCrawler(dc.client, CommentListPace(gapMillis = 0, pauseMillis = 0))
                    .collectComments(RankingGallery("g", GalleryKind.MAJOR, "테스트"), CommentTargets().apply { add(1250, 1); close(1) }, { _, _ -> comments++ }, {})
            }
        } finally { FakeDc.close(dc); FakeDc.close(base) }
        assertEquals(0, offline)
        assertEquals(0, failures)
        assertEquals(1, comments, "통신 실패·서버 오류 4번 뒤 댓글 쪽을 버림")
    }

    /** 통신 실패가 정한 시간보다 오래 이어지면 그 쪽만 빼고(다른 쪽은 받음), 그 전에는 버리지 않는다. */
    @Test fun longOutageDropsOnlyThatPage(): Unit = runBlocking {
        val base = rankingDc()
        val dc = FakeDc { request ->
            if (request.url.encodedPath == "/board/comment/" && FakeDc.form(request, "no") == "1250") FakeDc.Reply(503, "")
            else base.route(request)
        }
        var comments = 0
        val started = System.nanoTime()
        try {
            withTimeout(60_000) {
                GalleryRankingCrawler(dc.client, CommentListPace(gapMillis = 0, pauseMillis = 0), commentOutageGiveUpMillis = 6_000)
                    .collectComments(RankingGallery("g", GalleryKind.MAJOR, "테스트"), CommentTargets().apply { add(1250, 1); add(1249, 1); close(2) }, { _, _ -> comments++ }, {})
            }
        } finally { FakeDc.close(dc); FakeDc.close(base) }
        assertEquals(1, comments, "끊긴 쪽만 빠져야 함")
        // 예전 방식은 3번(약 4.5초) 만에 버렸다.
        assertTrue((System.nanoTime() - started) / 1_000_000 >= 6_000, "정한 시간 전에 그 쪽을 버림")
    }

    /** 막힘이 오래(20분 넘게) 이어지면 남은 댓글 쪽은 보내지 않고 빼서 끝낸다. 새 랭킹은 지난 기록으로 바로 그만두지 않는다. */
    @Test fun longBlockGivesUpTheRestAndNextRankingStartsFresh(): Unit = runBlocking {
        val clock = java.util.concurrent.atomic.AtomicLong()
        val pace = CommentListPace(gapMillis = 0, pauseMillis = 60_000, now = { clock.get() }, sleep = { clock.addAndGet(it) })
        var sent = 0
        var blank = true
        val base = rankingDc()
        val dc = FakeDc { request ->
            if (request.url.encodedPath == "/board/comment/") { sent++; if (blank) FakeDc.ok("") else base.route(request) }
            else base.route(request)
        }
        val crawler = GalleryRankingCrawler(dc.client, pace)
        val gallery = RankingGallery("g", GalleryKind.MAJOR, "테스트")
        try {
            var comments = 0
            withTimeout(20_000) {
                crawler.collectComments(gallery, CommentTargets().apply { add(1250, 1); add(1249, 1); add(1248, 1); close(3) }, { _, _ -> comments++ }, {})
            }
            assertEquals(0, comments)
            assertTrue(sent in 1..60, "막힌 동안 1분에 몇 번꼴로만 물어야 함: $sent")
            assertTrue(clock.get() >= GalleryRankingCrawler.MAX_BLOCK_MILLIS)
            blank = false
            withTimeout(20_000) {
                crawler.collectComments(gallery, CommentTargets().apply { add(1250, 1); close(1) }, { _, _ -> comments++ }, {})
            }
            assertEquals(1, comments, "지난 막힘 기록으로 새 랭킹 댓글을 바로 버림")
        } finally { FakeDc.close(dc); FakeDc.close(base) }
    }

    /**
     * 반고닉 글 찾기: 첫 범위 2쪽(끝 링크는 3쪽) + 다음 범위 1쪽. 3쪽은 실제처럼 마지막 쪽으로 302.
     * 같은 글을 두 번 세지 않고 25개를 찾고 끝난다.
     */
    @Test fun searchFindsEachPostOnceThroughRedirectsAndWindows(): Unit = runBlocking {
        val now = kstNow()
        fun rows(from: Long, n: Int) = (0 until n).map { i -> Row(from - i, "닉", if (i % 2 == 0) "me" else "other", "", now.minusMinutes(from - i)) }
        val window1 = listOf(rows(5000, 20), rows(4980, 20))
        val window2 = rows(3000, 10)
        val dc = FakeDc { request ->
            val url = request.url
            val page = url.queryParameter("page")?.toInt() ?: 1
            val pos = url.queryParameter("search_pos").orEmpty()
            val links = { last: Int -> (1..last).joinToString("") { if (it == page) "<em>$it</em>" else """<a href="/board/lists/?id=g&page=$it&search_pos=$pos&s_type=search_name&s_keyword=.EB.8B.89">$it</a>""" } }
            when {
                url.encodedPath != "/board/lists/" -> FakeDc.Reply(404, "")
                pos.isEmpty() && page == 3 -> FakeDc.Reply(302, "", "/board/lists/?id=g&s_type=search_name&s_keyword=.EB.8B.89&page=2&search_pos=")
                pos.isEmpty() -> FakeDc.ok(listPage("테스트", window1[page - 1], links(3), searchNext = "-1000"))
                pos == "-1000" && page == 1 -> FakeDc.ok(listPage("테스트", window2, links(1)))
                else -> FakeDc.Reply(302, "", "/board/lists/?id=g&s_type=search_name&s_keyword=.EB.8B.89&page=1&search_pos=$pos")
            }
        }
        try {
            val session = UserPostSearchSession(UserPostSearchCrawler(dc.client),
                UserPostTarget(RankingGallery("g", GalleryKind.MAJOR, "테스트"), UserPostTargetKind.UID, "me", "닉"))
            val found = mutableListOf<Long>()
            withTimeout(30_000) { while (!session.exhausted) session.loadMore(20) { page -> found += page.map { it.no } } }
            assertEquals(found.size, found.toSet().size, "같은 글을 두 번 셈")
            assertEquals(25, found.size)
        } finally { FakeDc.close(dc) }
    }

    /** 검색 결과가 200 + 알림 스크립트면 "다 찾았어요"가 아니라 오류로 알린다. */
    @Test fun searchAlertPageIsAnErrorNotTheEnd(): Unit = runBlocking {
        val dc = FakeDc { FakeDc.ok("""<script type="text/javascript">alert("잠시 후 다시 이용해 주세요.");history.back();</script>""") }
        try {
            val session = UserPostSearchSession(UserPostSearchCrawler(dc.client),
                UserPostTarget(RankingGallery("g", GalleryKind.MAJOR, "테스트"), UserPostTargetKind.UID, "me", "닉"))
            assertFailsWith<UserPostSearchException> { withTimeout(20_000) { session.loadMore(5) {} } }
            assertTrue(!session.exhausted)
        } finally { FakeDc.close(dc) }
    }
}

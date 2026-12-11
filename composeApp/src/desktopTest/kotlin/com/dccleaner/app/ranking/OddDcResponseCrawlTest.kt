package com.dccleaner.app.ranking

import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.userposts.UserPostSearchCrawler
import com.dccleaner.app.userposts.UserPostSearchException
import com.dccleaner.app.userposts.UserPostSearchSession
import com.dccleaner.app.userposts.UserPostTarget
import com.dccleaner.app.userposts.UserPostTargetKind
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.time.LocalDate
import java.time.LocalDateTime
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
        val now = LocalDateTime.now(KST).minusMinutes(5)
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
        val crawler = GalleryRankingCrawler(dc.client)
        val today = LocalDate.now(KST)
        var posts = 0
        try {
            withTimeout(30_000) {
                crawler.collectPosts(RankingGallery("g", GalleryKind.MAJOR, "테스트"), today.minusDays(3)..today, CommentTargets(), { posts++ }, {})
            }
        } finally { FakeDc.close(dc) }
        posts
    }

    /**
     * 읽는 사이 새 글이 올라와 쪽이 밀리면 다음 쪽 첫머리에 이미 본 글이 다시 온다(한 번만 센다).
     * 3쪽 맨 아래에 제자리보다 위로 올라온 글(700, 제자리는 4쪽)이 끌올 거르기를 빠져나가도, 그 위 번호(705~701)를 버리지 않는다.
     * '본 가장 작은 번호 이상이면 본 글'로 거르면 여기서 5개를 잃는다.
     */
    @Test fun shiftedPagesAndABumpedPostAtAPageBottomKeepEveryPostOnce(): Unit = runBlocking {
        val now = LocalDateTime.now(KST).minusMinutes(5)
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
            val today = LocalDate.now(KST)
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
            val today = LocalDate.now(KST)
            withTimeout(60_000) {
                GalleryRankingCrawler(dc.client).collectPosts(RankingGallery("g", GalleryKind.MAJOR, "테스트"),
                    today.minusDays(3)..today, CommentTargets(), { seen += it.no }, {})
            }
        } finally { FakeDc.close(dc) }
        seen
    }

    /** 3쪽까지 읽은 뒤 새 글 650개가 한꺼번에 올라오면, 이미 본 1~3쪽 글이 7~10쪽에 다시 온다. 한 번만 센다. */
    @Test fun manyNewPostsBetweenBatchesAreNotCountedTwice() {
        val now = LocalDateTime.now(KST).minusMinutes(5)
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
        val now = LocalDateTime.now(KST).minusMinutes(5)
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
                "/mgallery/board/lists/" -> FakeDc.ok(listPage("미국 주식 마이너 갤러리", listOf(Row(1, "a", "u", "", LocalDateTime.now()))))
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

    /**
     * 반고닉 글 찾기: 첫 범위 2쪽(끝 링크는 3쪽) + 다음 범위 1쪽. 3쪽은 실제처럼 마지막 쪽으로 302.
     * 같은 글을 두 번 세지 않고 25개를 찾고 끝난다.
     */
    @Test fun searchFindsEachPostOnceThroughRedirectsAndWindows(): Unit = runBlocking {
        val now = LocalDateTime.now()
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

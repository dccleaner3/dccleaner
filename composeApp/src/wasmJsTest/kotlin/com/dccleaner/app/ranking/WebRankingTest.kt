package com.dccleaner.app.ranking

import com.dccleaner.app.network.CommentListPace
import com.dccleaner.app.web.WebReply
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** 가짜 디시(PC 화면). 요청을 모두 적어 둔다. */
private class FakeDc(val pages: Map<Int, String>, val comments: (no: String, page: String) -> String, val mobile: Boolean = false) {
    class Sent(val method: String, val url: String, val headers: Map<String, String>, val body: String?)
    val sent = ArrayList<Sent>()

    suspend fun send(method: String, url: String, headers: Map<String, String>, body: String?): WebReply {
        sent += Sent(method, url, headers, body)
        if (mobile && "gall.dcinside.com" in url && "/board/comment/" !in url) return WebReply(200, "<html>모바일</html>", "https://m.dcinside.com/board/gt")
        return when {
            "/board/comment/" in url -> {
                val form = body.orEmpty().split('&').associate { it.substringBefore('=') to it.substringAfter('=') }
                WebReply(200, comments(form.getValue("no"), form.getValue("comment_page")), url)
            }
            "/write/" in url -> WebReply(200, """<input id="gall_nick_name" value="기본닉">""", url)
            "/lists/" in url -> {
                val page = GalleryRankingCrawler.queryParameter(url, "page")!!.toInt()
                // 끝을 넘은 쪽은 마지막 쪽으로 돌려보낸다(디시와 같음).
                val shown = if (page in pages) page else pages.keys.max()
                WebReply(200, pages.getValue(shown), url.replace("page=$page", "page=$shown"))
            }
            else -> WebReply(404, "", url)
        }
    }
}

private fun row(no: Long, nick: String, uid: String, ip: String, time: String, comments: Int) = """
<tr class="ub-content us-post" data-no="$no" data-type="icon_txt"><td class="gall_num">$no</td>
  <td class="gall_tit ub-word"><a href="/v?no=$no"><em class="icon_img icon_txt"></em>제목 $no</a>
  ${if (comments > 0) """<a class="reply_numbox"><span class="reply_num">[$comments]</span></a>""" else ""}</td>
  <td class="gall_writer ub-writer" data-nick="$nick" data-uid="$uid" data-ip="$ip"><em>$nick</em></td>
  <td class="gall_date" title="$time">12.13</td><td class="gall_count">10</td><td class="gall_recommend">0</td></tr>"""

private fun listPage(rows: List<String>) = """<html><head><title>테스트 갤러리 - 커뮤니티 포털 디시인사이드</title></head><body>
<table class="gall_list"><tbody class="listwrap2">${rows.joinToString("")}</tbody></table></body></html>"""

private fun commentJson(vararg c: Triple<String, String, String>) = """{"comments":[""" + c.joinToString(",") { (name, uid, time) ->
    """{"name":"$name","user_id":"$uid","ip":"${if (uid.isEmpty()) "9.9" else ""}","reg_date":"$time","memo":"ㅋㅋ","del_yn":"N","nicktype":"00","gallog_icon":""}"""
} + "]}"

class WebRankingTest {
    private val day = LocalDate(2026, 12, 13)

    /** 실제 글 목록 간격(약 0.17초)을 다른 시험과 나눠 쓰면 2초 한도에 걸린다. */
    private fun noWait() = CommentListPace(gapMillis = 0, pauseMillis = 0)

    private fun fakeGallery(mobile: Boolean = false) = FakeDc(
        pages = mapOf(1 to listPage(listOf(
            row(30, "철수", "chulsoo", "", "2026-12-14 01:00:00", 0),                 // 기간 뒤
            row(29, "철수", "chulsoo", "", "2026-12-13 22:10:00", 2),
            row(28, "영희", "younghee", "", "2026-12-13 21:00:00", 1),
            row(27, "기본닉", "", "1.2", "2026-12-13 20:00:00", 0),                   // 갤 기본 닉 유동은 순위에서 빠진다
            row(26, "영희", "younghee", "", "2026-12-12 23:00:00", 0),                // 기간 앞: 여기서 멈춘다
        ))),
        comments = { no, _ ->
            when (no) {
                "29" -> commentJson(Triple("영희", "younghee", "12.13 22:12:00"), Triple("철수", "chulsoo", "12.13 22:13:00"))
                "28" -> commentJson(Triple("철수", "chulsoo", "12.13 21:01:00"))
                else -> """{"comments":[]}"""
            }
        },
        mobile = mobile
    )

    @Test fun sendsThePcBrowserNameAndCommentHeaders() = runTest {
        val dc = fakeGallery()
        val crawler = GalleryRankingCrawler(WebRankingHttp(dc::send) { _, _ -> null }, noWait(), ownPages = noWait())
        val gallery = crawler.resolve("https://gall.dcinside.com/mgallery/board/lists/?id=gt")
        assertEquals(RankingGallery("gt", GalleryKind.MINOR, "테스트 갤러리", ""), gallery)
        val targets = CommentTargets()
        val acc = GalleryRankingAggregator.Accumulator(day..day, setOfNotNull(crawler.defaultNick(gallery)))
        crawler.collectPosts(gallery, day..day, targets, acc::addPost, {})
        crawler.collectComments(gallery, targets, acc::addComment, {})
        assertTrue(dc.sent.all { it.headers["User-Agent"] == GalleryRankingCrawler.USER_AGENT }, "PC 브라우저 이름이 빠진 요청")
        val comment = dc.sent.first { "/board/comment/" in it.url }
        assertEquals("POST", comment.method)
        assertEquals("XMLHttpRequest", comment.headers["X-Requested-With"])
        assertTrue(comment.headers["Content-Type"]!!.startsWith("application/x-www-form-urlencoded"))
        assertTrue("_GALLTYPE_=M" in comment.body!! && "e_s_n_o=zzz" in comment.body!!, comment.body)
        // 앱과 같은 목록 주소(100개씩).
        assertTrue(dc.sent.any { it.url == "https://gall.dcinside.com/mgallery/board/lists/?id=gt&page=1&list_num=100" })

        val result = acc.result(gallery, RankingPeriod.DAY, 10)
        assertEquals(3, result.postCount)
        assertEquals(3, result.commentCount)
        // 앱 집계와 같은 입력으로 만든 결과와 같다.
        val posts = GalleryRankingCrawler.parseListPage(dc.pages.getValue(1))
        val now = kstNow()
        val comments = GalleryRankingCrawler.parseComments(dc.comments("29", "1"), now, 29) +
            GalleryRankingCrawler.parseComments(dc.comments("28", "1"), now, 28)
        val expected = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, comments, 10, setOf("기본닉"))
        assertEquals(expected, result)
        assertEquals(listOf("철수", "영희"), result.byTime.map { it.nick })
    }

    @Test fun stopsWithAClearMessageWhenSafariGetsTheMobilePage() = runTest {
        val crawler = GalleryRankingCrawler(WebRankingHttp(fakeGallery(mobile = true)::send) { _, _ -> null }, ownPages = noWait())
        val e = assertFailsWith<GalleryRankingException> { crawler.resolve("gt") }
        assertEquals(MOBILE_REDIRECT_MESSAGE, e.message)
    }

    @Test fun runnerMakesAResultFromTheFakeGallery() = runTest {
        CommentListPace.shared = CommentListPace(gapMillis = 0, pauseMillis = 0)
        GalleryRankingRunner.crawler = GalleryRankingCrawler(WebRankingHttp(fakeGallery()::send) { _, _ -> null }, ownPages = noWait())
        val request = GalleryRankingRequest("gt", RankingPeriod.DAY, day..day)
        assertTrue(GalleryRankingRunner.start(request))
        // 러너는 제 범위(Dispatchers.Default)에서 실제 시간으로 돈다.
        val state = withContext(Dispatchers.Default) {
            var waited = 0
            while (GalleryRankingRunner.state.value is GalleryRankingState.Running && waited < 20_000) { delay(20); waited += 20 }
            GalleryRankingRunner.state.value
        }
        assertTrue(state is GalleryRankingState.Done, state.toString())
        assertEquals(listOf("철수", "영희"), state.result.byTime.map { it.nick })
        assertEquals(3, state.result.commentCount)
        GalleryRankingRunner.cancel()
    }
}

package com.dccleaner.app.userposts

import com.dccleaner.app.network.DC_WALL_MESSAGE
import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.ranking.RankingGallery
import com.dccleaner.app.web.WebReply
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val TODAY = LocalDate(2026, 12, 14)
private const val WALL = "<script>window._cf_chl_opt = {};</script>"

/** 2026-12-14 실제 모바일 글쓴이 검색 페이지의 한 줄 모양(값만 바꿈). */
private fun row(no: Long, nick: String, info: String, time: String, icon: String = "sp-lst-txt", title: String = "제목 $no",
                views: Int = 47, recommends: Int = 0, comments: Int = 0, subject: String? = null, gall: String = "programming") =
    """<li   > <div class="gall-detail-lnktb">    <a href="https://m.dcinside.com/board/$gall/$no?s_type=name&amp;serval=%E3%85%87" class="lt">
    <span class="subject-add "> <span class="sp-lst $icon">이미지</span>  <span class="subjectin">$title</span>   <div class="icon-append">  </div>  </span>
    <ul class="ginfo ">  ${subject?.let { "<li>$it</li>" }.orEmpty()}<li class="list-nick"><span style="display:inline-block"><span style='color:#FF001E'>$nick</span></span>(${info})</li>
    <li>$time</li> <li>조회 $views</li> <li >추천 <span>$recommends</span></li> </ul> </a>
    <a href="https://m.dcinside.com/board/$gall/$no#comment_box" class="rt"> <span class="ct ">$comments</span>  </a> </div>
    <span style="display: none;" data-name="$nick" data-info="$info" class="blockInfo"></span> </li>"""

private fun page(rows: List<String>, pages: String, title: String = "프로그래밍 갤러리") =
    """<html><head><title>$title - 커뮤니티 포털 디시인사이드</title></head><body>
    <section class="grid gall-tit-group"><h3 class="gall-tit"><a href="/board/programming" class="gall-tit-lnk"> 프로그래밍 </a></h3></section>
    <ul class="gall-detail-lst ">${rows.joinToString("")}<li class="adv-inner"><div>광고</div></li></ul>
    <section class="gall-lst-group grid "><div class="paging alg-full add-btn" id="pagination_div">$pages</div></section>
    <div class="con-search-box"><form><input name="serval"></form></div></body></html>"""

private const val Q = "https://m.dcinside.com/board/programming?s_type=name&amp;serval=%E3%85%87"

class WebUserPostSearchTest {
    @Test fun galleryInputIsReadLikeTheApp() {
        // 앱 GalleryRankingCrawler.parseGalleryInput과 같은 사례.
        assertEquals("programming" to null, parseGalleryInput(" programming "))
        assertEquals("programming" to GalleryKind.MINOR, parseGalleryInput("https://gall.dcinside.com/mgallery/board/lists/?id=programming"))
        assertEquals("stockus" to GalleryKind.MINOR, parseGalleryInput("gall.dcinside.com/mgallery/board/view/?id=stockus&no=1"))
        assertEquals("abc" to GalleryKind.MINI, parseGalleryInput("https://gall.dcinside.com/mini/board/lists/?id=abc"))
        assertEquals("baseball_new11" to null, parseGalleryInput("https://gall.dcinside.com/board/lists/?id=baseball_new11&page=2"))
        assertEquals("abc" to GalleryKind.MINI, parseGalleryInput("https://m.dcinside.com/mini/abc/12"))
        assertEquals("programming" to null, parseGalleryInput("m.dcinside.com/board/programming/2945163?s_type=name"))
        assertNull(parseGalleryInput("https://gall.dcinside.com/board/lists/?no=1"))
        assertNull(parseGalleryInput("https://example.com/board/lists/?id=programming"))
        assertNull(parseGalleryInput("프로그래밍"))
        assertNull(parseGalleryInput("https://gall.dcinside.com/person/board/lists/?id=0due"))
        assertNull(parseGalleryInput("https://gall.dcinside.com/board/lists/?id=a b"))
        assertTrue(isGalleryInput("programming"))
        assertFalse(isGalleryInput(""))
    }

    @Test fun mobileSearchUrlKeepsTheWindow() {
        val g = RankingGallery("programming", GalleryKind.MINOR, "프로그래밍")
        assertEquals("https://m.dcinside.com/board/programming?s_type=name&serval=%E3%85%87%E3%85%87&page=1", mobileSearchUrl(g, "ㅇㅇ", "", 1))
        assertEquals("https://m.dcinside.com/mini/abc?s_type=name&serval=a.b%2Bc&page=3&s_pos=-20000",
            mobileSearchUrl(RankingGallery("abc", GalleryKind.MINI, ""), "a.b+c", "-20000", 3))
    }

    @Test fun mobileRowsBecomeTheSamePostsAsTheApp() {
        val html = page(listOf(
            row(2945163, "ㅇㅇ", "118.235", "09:56", title = "뮤즈 &amp; 초대", views = 1234, recommends = 4, comments = 7),
            row(2945135, "고닉", "milk6394", "12.13", icon = "sp-lst-img", subject = "일반"),
            row(2945100, "ㅇㅇ", "118.235", "25.03.02", icon = "sp-lst-recotxt"),
            row(2945090, "ㅇㅇ", "118.235", "12.01", icon = "sp-lst-play")
        ), """<a href="$Q&amp;page=1" class="prev"></a><span class="paging-inner"><a href="$Q&amp;page=1"><strong>1</strong></a>
            <a href="$Q&amp;page=2">2</a><a href="$Q&amp;page=3">3</a></span><a href="$Q&amp;page=6" class="next"></a>""")
        val read = parseMobileSearchPage(html, "", TODAY)
        assertEquals(listOf(2945163L, 2945135L, 2945100L, 2945090L), read.posts.map { it.no })
        val first = read.posts[0]
        assertEquals("뮤즈 & 초대", first.title)
        assertEquals("ㅇㅇ", first.nick)
        assertEquals("", first.uid)
        assertEquals("118.235", first.ip)
        assertEquals(LocalDateTime(2026, 12, 14, 9, 56), first.time)
        assertEquals(1234, first.views); assertEquals(4, first.recommends); assertEquals(7, first.commentCount)
        assertEquals(PostKind.TEXT, first.kind)
        val second = read.posts[1]
        assertEquals("milk6394", second.uid); assertEquals("", second.ip)
        assertEquals("일반", second.subject)
        assertEquals(PostKind.IMAGE, second.kind)
        assertEquals(LocalDate(2026, 12, 13), second.time!!.date)
        assertTrue(read.posts[2].recommended)
        assertEquals(LocalDate(2025, 3, 2), read.posts[2].time!!.date)
        assertEquals(PostKind.MOVIE, read.posts[3].kind)
        assertTrue(read.hasNextPage)
        assertEquals(6, read.lastPage)
        assertNull(read.nextWindow)
    }

    // 모르는 시각 모양이어도 줄을 버리지 않고(날짜 없음), 글쓴이 칸이 없는 줄도 센다(숨긴 갤러리 안내가 나오게).
    @Test fun oddTimesAndHiddenWritersAreKeptAsRows() {
        val odd = parseMobileSearchPage(page(listOf(row(5, "ㅇㅇ", "1.2", "방금"), row(4, "고닉", "abc12", "12-01 10:00")), ""), "", TODAY)
        assertEquals(listOf(5L, 4L), odd.posts.map { it.no })
        assertNull(odd.posts[0].time)
        assertEquals("1.2", odd.posts[0].ip)
        assertEquals("abc12", odd.posts[1].uid)
        val hiddenRows = (1L..25L).map { row(it, "ㅇㅇ", "1.2", "12.01").replace(Regex("""<span style="display: none;"[^>]*class="blockInfo"></span>"""), "") }
        val hidden = parseMobileSearchPage(page(hiddenRows, ""), "", TODAY)
        assertEquals(25, hidden.posts.size)
        assertTrue(hidden.posts.all { it.uid.isEmpty() && it.ip.isEmpty() })
    }

    @Test fun hiddenWriterGalleryStopsWithTheAppMessage() = runTest {
        val hiddenRows = (1L..30L).map { row(100 - it, "ㅇㅇ", "1.2", "12.01").replace(Regex("""<span style="display: none;"[^>]*class="blockInfo"></span>"""), "") }
        val source = WebUserPostSearchSource(board = { WebReply(200, page(hiddenRows, """<span class="paging-inner"><a href="$Q&amp;page=1"><strong>1</strong></a></span>"""), it) },
            gallog = { error("x") }, today = { TODAY })
        assertTrue(source.hidesWriters(RankingGallery("programming", GalleryKind.MINOR, "")))
    }

    @Test fun lastPageOfAWindowPointsToTheNextWindow() {
        val w = "-30000"
        val html = page(listOf(row(1, "ㅇㅇ", "1.2", "12.01")),
            """<a href="$Q&amp;s_pos=-20000" class="prev"></a><span class="paging-inner"><a href="$Q&amp;s_pos=$w&amp;page=1">1</a>
            <a href="$Q&amp;s_pos=$w&amp;page=2"><strong>2</strong></a></span><a href="$Q&amp;s_pos=-40000" class="next"></a>""")
        val read = parseMobileSearchPage(html, w, TODAY)
        assertFalse(read.hasNextPage)
        assertEquals(2, read.lastPage)
        assertEquals("-40000", read.nextWindow)
        // 처음 글까지 다 본 범위는 다음 링크가 비어 있다.
        val end = parseMobileSearchPage(page(emptyList(), """<span class="paging-inner"><a href="$Q&amp;page=1"><strong>1</strong></a></span>
            <a href="javascript:;" class="next"></a>"""), "", TODAY)
        assertNull(end.nextWindow)
        assertFalse(end.hasNextPage)
        // 위치가 숫자가 아니면 끝으로 보지 않는다(앱과 같음).
        assertFailsWith<UserPostSearchException> {
            parseMobileSearchPage(page(emptyList(), """<strong>1</strong><a href="$Q&amp;s_pos=abc" class="next"></a>"""), "", TODAY)
        }
    }

    @Test fun searchRetriesThenGivesUpLikeTheApp() = runTest {
        var calls = 0
        val source = WebUserPostSearchSource(board = { calls++; WebReply(200, "<script>alert('잠시 후')</script>", it) }, gallog = { error("x") },
            today = { TODAY })
        val e = assertFailsWith<UserPostSearchException> { source.searchPage(RankingGallery("programming", GalleryKind.MINOR, ""), "ㅇㅇ", "", 1) }
        assertEquals("디시인사이드가 응답하지 않아요. 인터넷 연결을 확인하고 잠시 후 다시 시도해 주세요", e.message)
        assertEquals(3, calls)
    }

    @Test fun cloudflareWallIsNotAMissingGalleryOrInternetTrouble() = runTest {
        val source = WebUserPostSearchSource(board = { WebReply(403, WALL, it) }, gallog = { WebReply(403, WALL, it) }, today = { TODAY })
        assertEquals(DC_WALL_MESSAGE, assertFailsWith<UserPostSearchException> { source.resolveGallery("programming") }.message)
        val e = assertFailsWith<UserPostSearchException> { source.searchPage(RankingGallery("programming", GalleryKind.MINOR, ""), "ㅇㅇ", "", 1) }
        assertEquals(DC_WALL_MESSAGE to true, e.message to e.blocked)
        assertEquals(DC_WALL_MESSAGE, assertFailsWith<UserPostSearchException> { source.gallogNickname("me1") }.message)
        var calls = 0
        val blip = WebUserPostSearchSource(board = { if (++calls == 1) WebReply(403, WALL, it) else WebReply(200, page(emptyList(), "<strong>1</strong>"), it) }, gallog = { error("x") }, today = { TODAY })
        blip.searchPage(RankingGallery("programming", GalleryKind.MINOR, ""), "ㅇㅇ", "", 1)
        assertEquals(2, calls)
        // 막힘과 서버 오류가 섞여도 맞는 주소를 없는 갤러리라고 하지 않는다.
        for (wallAt in 1..3) {
            var turn = 0
            val mixed = WebUserPostSearchSource(board = { if (++turn == wallAt) WebReply(403, WALL, it) else WebReply(503, "", it) }, gallog = { error("x") }, today = { TODAY })
            val m = assertFailsWith<UserPostSearchException> { mixed.resolveGallery("https://m.dcinside.com/mini/programming") }
            assertTrue("응답하지 않아요" in m.message.orEmpty() && !m.blocked, m.message)
        }
    }

    @Test fun resolveAndNicknameUseTheMobileAndGallogPages() = runTest {
        val urls = mutableListOf<String>()
        val source = WebUserPostSearchSource(
            board = { url -> urls += url
                when {
                    url == "https://m.dcinside.com/board/programming" -> WebReply(200, page(listOf(row(1, "a", "u1", "12.01")), "").replace("<body>", "<body><a class=\"sp-mgallinfo\"></a>"), url)
                    url == "https://m.dcinside.com/board/nogall" -> WebReply(200, "<html><body><div class=\"con-search-box\"></div></body></html>", "https://m.dcinside.com/")
                    else -> WebReply(200, "<html><body><div class=\"con-search-box\"></div></body></html>", "https://m.dcinside.com/")
                }
            },
            gallog = { path -> when (path) {
                "/sample1234" -> WebReply(200, """<div class="galler_info"><strong class="nick_name"> 예시닉 </strong></div>""", path)
                else -> WebReply(404, "", path)
            } },
            today = { TODAY }
        )
        assertEquals(RankingGallery("programming", GalleryKind.MINOR, "프로그래밍 갤러리"), source.resolveGallery("programming"))
        assertEquals("갤러리를 찾지 못했어요. 주소나 ID를 확인해 주세요", assertFailsWith<UserPostSearchException> { source.resolveGallery("nogall") }.message)
        assertEquals(listOf("https://m.dcinside.com/board/programming", "https://m.dcinside.com/board/nogall", "https://m.dcinside.com/mini/nogall"), urls)
        assertEquals("예시닉", source.gallogNickname("sample1234"))
        assertEquals("이 식별코드의 갤로그를 찾지 못했어요. 식별코드가 틀렸거나 탈퇴한 계정이에요",
            assertFailsWith<UserPostSearchException> { source.gallogNickname("nobody") }.message)
    }

    /** 앱과 같은 세션 규칙(범위·쪽 순서, 식별코드로 거르기, 끝)을 모바일 페이지로 끝까지 돈다. */
    @Test fun sessionFindsOnlyTheTargetAcrossWindows() = runTest {
        val gallery = RankingGallery("programming", GalleryKind.MINOR, "프로그래밍")
        val source = WebUserPostSearchSource(
            board = { url ->
                val window = Regex("s_pos=(-?\\d+)").find(url)?.groupValues?.get(1) ?: ""
                val p = Regex("page=(\\d+)").find(url)?.groupValues?.get(1)?.toInt() ?: 1
                val html = when (window to p) {
                    "" to 1 -> page(listOf(row(30, "fila", "fila_12", "12.10"), row(29, "fila", "other", "12.10")),
                        """<span class="paging-inner"><a href="$Q&amp;page=1"><strong>1</strong></a><a href="$Q&amp;page=2">2</a></span>""")
                    "" to 2 -> page(listOf(row(20, "fila", "fila_12", "12.09")),
                        """<span class="paging-inner"><a href="$Q&amp;page=1">1</a><a href="$Q&amp;page=2"><strong>2</strong></a></span><a href="$Q&amp;s_pos=-10000" class="next"></a>""")
                    "-10000" to 1 -> page(listOf(row(5, "fila", "fila_12", "25.01.02"), row(4, "fila", "1.2", "25.01.01")),
                        """<span class="paging-inner"><a href="$Q&amp;s_pos=-10000&amp;page=1"><strong>1</strong></a></span><a href="javascript:;" class="next"></a>""")
                    else -> error("모르는 자리 $url")
                }
                WebReply(200, html, url.replace("&amp;", "&"))
            },
            gallog = { error("x") }, today = { TODAY }
        )
        val session = UserPostSearchSession(source, UserPostTarget(gallery, UserPostTargetKind.UID, "fila_12", "fila"))
        val found = mutableListOf<Long>()
        while (!session.exhausted) session.loadMore(100) { posts -> found += posts.map { it.no } }
        assertEquals(listOf(30L, 20L, 5L), found)
    }
}

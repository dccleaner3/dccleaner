package com.dccleaner.app.ranking

import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 2026-12-14 실제 PC 목록(마이너 갤, list_num=100)에서 꼴만 따온 줄(닉·아이디·IP·제목은 바꿈). 앱(Jsoup)과 아이폰 사파리(DOMParser)가
 * 같은 값을 읽는지 두 플랫폼에서 같은 기대값으로 본다. 공지 줄은 빠지고, 고닉 아이콘·유동 IP·개념글·쉼표 없는 조회수를 읽는다.
 */
class RankingRealPageTest {
    private val page = """
<table class="gall_list"><caption>갤러리 리스트</caption><tbody class="listwrap2">
<tr class="ub-content us-post" data-no="70096" data-type="icon_notice" >
  <td class="gall_num">70096</td><td class="gall_subject"><b>공지</b></td>
  <td class="gall_tit ub-word">	<a href="/mgallery/board/view/?id=g&no=70096&list_num=100&page=1" view-msg ="">
    <em class="icon_img icon_notice"></em><b>완장호출벨</b></a>
    <a class="reply_numbox" href="https://gall.dcinside.com/mgallery/board/view/?id=g&no=70096&t=cv"><span class="reply_num">[10]</span></a></td>
  <td class="gall_writer ub-writer" data-nick="매니저" data-uid="manager1" data-ip="" data-loc="list"><div class="addbox">
    <b><span class='nickname in' title='매니저'  style=''><em>매니저</em></span><a class='writer_nikcon '><img src='https://nstatic.dcinside.com/dc/w/images/fix_managernik.gif' border=0 width='12' height='11' alt='갤로그로 이동합니다.'></a></b></div></td>
  <td class="gall_date" title="2024-09-14 15:12:10">24.09.14</td><td class="gall_count">4247</td><td class="gall_recommend">19</td>
</tr>
<tr class="ub-content us-post" data-no="88822" data-type="icon_txt" >
  <td class="gall_num">88822</td><td class="gall_subject">%</td>
  <td class="gall_tit ub-word">	
        <a href="/mgallery/board/view/?id=g&no=88822&list_num=100&page=1" view-msg ="">
        <em class="icon_img icon_txt"></em>와 이번 판은..ㄹㅇ 진짜  빠르네</a>
    <a class="reply_numbox" href="https://gall.dcinside.com/mgallery/board/view/?id=g&no=88822&t=cv"><span class="reply_num">[1]</span></a></td>
  <td class="gall_writer ub-writer" data-nick="유동닉" data-uid="" data-ip="10.20" data-loc="list"><div class="addbox">
    <span class='nickname' title='유동닉'><em>유동닉</em></span><span class="ip">(10.20)</span></div></td>
  <td class="gall_date" title="2026-12-13 20:50:26">12.13</td><td class="gall_count">158</td><td class="gall_recommend">0</td>
</tr>
<tr class="ub-content us-post" data-no="88814" data-type="icon_txt" >
  <td class="gall_num">88814</td><td class="gall_subject">%</td>
  <td class="gall_tit ub-word"><a href="/mgallery/board/view/?id=g&no=88814&list_num=100&page=1" view-msg =""><em class="icon_img icon_txt"></em>슬슬 나와도 이상하지않음</a>
    <a class="reply_numbox" href="#"><span class="reply_num">[1]</span></a></td>
  <td class="gall_writer ub-writer" data-nick="고닉." data-uid="fixed22" data-ip="" data-loc="list"><div class="addbox">
    <span class='nickname in' title='고닉.'  style=''><em>고닉.</em></span><a class='writer_nikcon '><img src='https://nstatic.dcinside.com/dc/w/images/fix_nik.gif' border=0 onClick="window.open('//gallog.dcinside.com/fixed22');"></a></div></td>
  <td class="gall_date" title="2026-12-11 21:42:35">12.11</td><td class="gall_count">143</td><td class="gall_recommend">0</td>
</tr>
<tr class="ub-content us-post" data-no="88792" data-type="icon_recomimg" >
  <td class="gall_num">88792</td><td class="gall_subject">%</td>
  <td class="gall_tit ub-word"><a href="/mgallery/board/view/?id=g&no=88792&list_num=100&page=1" view-msg =""><em class="icon_img icon_recomimg"></em>개념글 &amp; 제목</a>
    <a class="reply_numbox" href="#"><span class="reply_num">[10/2]</span></a></td>
  <td class="gall_writer ub-writer" data-nick="ㅇㅇ" data-uid="" data-ip="117.111" data-loc="list"><div class="addbox">
    <span class='nickname' title='ㅇㅇ'><em>ㅇㅇ</em></span><span class="ip">(117.111)</span></div></td>
  <td class="gall_date" title="2026-12-08 11:48:17">12.08</td><td class="gall_count">1,531</td><td class="gall_recommend">13</td>
</tr>
</tbody></table>"""

    @Test fun readsRealListRowsTheSameOnEveryPlatform() {
        val posts = GalleryRankingCrawler.parseListPage(page)
        assertEquals(listOf(88822L, 88814L, 88792L), posts.map { it.no })
        assertEquals(listOf("와 이번 판은..ㄹㅇ 진짜 빠르네", "슬슬 나와도 이상하지않음", "개념글 & 제목"), posts.map { it.title })
        assertEquals(listOf("유동닉", "고닉.", "ㅇㅇ"), posts.map { it.nick })
        assertEquals(listOf("", "fixed22", ""), posts.map { it.uid })
        assertEquals(listOf("10.20", "", "117.111"), posts.map { it.ip })
        assertEquals(listOf(NickType.ANON, NickType.FIXED, NickType.ANON), posts.map { it.nickType })
        assertEquals(listOf("", "https://nstatic.dcinside.com/dc/w/images/fix_nik.gif", ""), posts.map { it.iconUrl })
        assertEquals(listOf(1, 1, 10), posts.map { it.commentCount })
        assertEquals(listOf(158, 143, 1531), posts.map { it.views })
        assertEquals(listOf(0, 0, 13), posts.map { it.recommends })
        assertEquals(listOf(false, false, true), posts.map { it.concept })
        assertEquals(LocalDateTime(2026, 12, 13, 20, 50, 26), posts[0].time)
    }

    @Test fun readsCommentIconsAndRedirectedPageNumbers() {
        val icon = """<span class="nickname in" title="고닉"><em>고닉</em></span><a class='writer_nikcon '><img src='//nstatic.dcinside.com/dc/w/images/fix_nik.gif' border=0></a>"""
        assertEquals("https://nstatic.dcinside.com/dc/w/images/fix_nik.gif", GalleryRankingCrawler.iconUrl(icon))
        assertEquals("http://x.dcinside.co.kr/a.gif".replaceFirst("http://", "https://"), GalleryRankingCrawler.iconUrl("http://x.dcinside.co.kr/a.gif"))
        assertEquals("", GalleryRankingCrawler.iconUrl("https://dcinside.com.evil.example/a.gif"))
        assertEquals("2", GalleryRankingCrawler.queryParameter("https://gall.dcinside.com/board/lists/?id=a&page=2&list_num=100", "page"))
        assertEquals(null, GalleryRankingCrawler.queryParameter("https://m.dcinside.com/board/a", "page"))
        assertEquals("갤 이름", GalleryRankingCrawler.titleName("<html><head><title>갤 이름 - 커뮤니티 포털 디시인사이드</title></head></html>"))
        assertEquals("ㅇㅇ", RankingHtml.defaultNick("""<input type="text" id="gall_nick_name" value=" ㅇㅇ ">"""))
        assertEquals(null, RankingHtml.defaultNick("""<input type="text" id="gall_nick_name" value="">"""))
    }
}

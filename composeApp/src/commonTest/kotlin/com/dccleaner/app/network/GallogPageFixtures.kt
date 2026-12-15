package com.dccleaner.app.network

import com.dccleaner.app.model.PostListResult

/**
 * 갤로그 목록·첫 화면 견본과 기대 결과. 앱(jsoup, desktopTest GallogPageParityTest)과 아이폰 사파리(브라우저 DOM, wasmJsTest)가
 * 같은 견본을 같은 결과로 풀어야 한다(리캡이 세는 숫자가 플랫폼마다 달라지지 않게). 0폭 공백(&#8203;)·소프트 하이픈(&shy;)은 jsoup처럼 빠져야 한다.
 */
internal class GallogPageFixture(val name: String, val html: String, val type: String, val guest: Boolean, val expected: String)

private const val LOGOUT_BUTTON = """<a class="btn_top_loginout" href="https://sign.dcinside.com/logout">로그아웃</a>"""
private const val LOGIN_BUTTON = """<a class="btn_top_loginout" href="https://sign.dcinside.com/login?s_url=x">로그인</a>"""

private fun page(button: String, sort: String, list: String) = """<!DOCTYPE html><html><head><title>갤로그</title></head><body>
$button
<div class="cont_box">
  <div class="option_sort gallog">
	<div class="select_box select_arraybox"><div class="select_area">전체 보기</div>
	  <ul class="option_box" style="display:none"><li data-value="" onclick="location.href='/u/posting/index'">전체 보기</li></ul></div>
	$sort
  </div>
  <script>select_ul($('.option_sort .select_box'), 'filter', '');</script>
  $list
</div></body></html>"""

private val POSTS = """<ul class="cont_listbox">
  <li class="" data-no="101">
	  <div class="cont"><div class="gall_linkbox">
		  <a class="link " href="https://gall.dcinside.com/board/view?id=programming&no=5" target="_blank">
			<div class="galltit"><strong>  첫   글 &amp; 제&#8203;목&nbsp;끝&shy; </strong><span class="comment_num">[3/1]</span></div>
			<div class="nameday "><span class="gall_name">
								프로그래밍  <em class="sp_img icon_mini">ⓜ</em></span>
				<span class="date">2026.05.17</span></div>
		  </a></div></div>
  </li>
  <li class="" data-no="102">
	  <div class="cont"><div class="gall_linkbox">
		  <a class="link " href="https://gall.dcinside.com/mgallery/board/view?id=tft&no=9" target="_blank">
			<div class="galltit"><strong>둘째<br>줄</strong></div>
			<div class="nameday "><span class="gall_name">롤토체스</span><span class="date">25.12.31</span></div>
		  </a></div></div>
  </li>
  <li class="" data-no=""><div class="cont">번호 없는 줄</div></li>
  <li class="" data-no="103"><div class="cont">링크 없는 줄</div></li>
</ul>"""

private val COMMENTS = """<ul class="cont_listbox">
<li class="" data-no="18281"><div class="cont"><div class="gall_linkbox"><a class="link " href="https://gall.dcinside.com/board/view?id=comic_new6&no=4378316&fcno=1" target="_blank">
<div class="comment_dccon clear"><div class="coment_dccon_img fl bigdccon_wrap"> <img class="written_dccon bigdccon" src="https://dcimg5.dcinside.com/dccon.php?no=62b5df2b" conalt="52" alt="52"></div>
<div class="nameday fl"><span class="gall_name">만화</span><span class="date">2026.05.17</span></div></div><div class="galltit"><strong>원글 제목</strong></div></a></div></div></li>
<li class="" data-no="18282"><div class="cont"><div class="gall_linkbox"><a class="link " href="https://gall.dcinside.com/board/view?id=comic_new6&no=4378317" target="_blank">
<p class="txt">엥&#8203;  - dc App<br/>둘째 줄</p><div class="nameday "><span class="gall_name">만화</span><span class="date">2026.05.16</span></div></a></div></div></li>
<li class="" data-no="18283"><div class="cont"><div class="gall_linkbox"><a class="link " href="https://gall.dcinside.com/board/view?id=x&no=1" target="_blank">
<div class="comment_dccon"><video class="written_dccon" data-src=""><source src="https://dcimg5.dcinside.com/dccon.php?no=movie"></video></div>
<div class="nameday"><span class="gall_name">움짤</span><span class="date">2026.05.15</span></div></a></div></div></li>
</ul>"""

internal val GALLOG_PAGE_FIXTURES = listOf(
    GallogPageFixture("posts", page(LOGOUT_BUTTON, """<span class="num">(1,234)</span><span class="whitebox">일부공개</span>""", POSTS), "posting", false,
        "Success total=1234 private=false loggedOut=false blocked=false failure=null | " +
            "103 url=null dccon=false text= date=null gall=null con=null replies=0 ; " +
            "102 url=https://gall.dcinside.com/mgallery/board/view?id=tft&no=9 dccon=false text=둘째 줄 date=2025-12-31 gall=롤토체스 con=null replies=0 ; " +
            "101 url=https://gall.dcinside.com/board/view?id=programming&no=5 dccon=false text=첫 글 & 제목 끝 date=2026-05-17 gall=프로그래밍 con=null replies=3"),
    GallogPageFixture("comments", page(LOGOUT_BUTTON, """<span class="greybox">비공개</span>""", COMMENTS), "comment", false,
        "Success total=null private=true loggedOut=false blocked=false failure=null | " +
            "18283 url=https://gall.dcinside.com/board/view?id=x&no=1 dccon=true text= date=2026-05-15 gall=움짤 con=https://dcimg5.dcinside.com/dccon.php?no=movie replies=null ; " +
            "18282 url=https://gall.dcinside.com/board/view?id=comic_new6&no=4378317 dccon=false text=엥 - dc App 둘째 줄 date=2026-05-16 gall=만화 con=null replies=null ; " +
            "18281 url=https://gall.dcinside.com/board/view?id=comic_new6&no=4378316&fcno=1 dccon=true text= date=2026-05-17 gall=만화 con=https://dcimg5.dcinside.com/dccon.php?no=62b5df2b replies=null"),
    GallogPageFixture("empty", page(LOGOUT_BUTTON, "", """<div class="gallog_empty ">게시물이 없습니다.</div>"""), "posting", false,
        "Success total=null private=false loggedOut=false blocked=false failure=null | "),
    GallogPageFixture("past end", """<script type="text/javascript">location.replace("?p=3");</script>""", "comment", false,
        "Success total=null private=false loggedOut=false blocked=false failure=null | "),
    GallogPageFixture("logged out", page(LOGIN_BUTTON, "", POSTS), "posting", false,
        "Failed private=false loggedOut=true blocked=false failure=로그인 풀림"),
    GallogPageFixture("odd page", """<script>alert("잘못된 접근입니다.");</script>""", "posting", false,
        "Failed private=false loggedOut=false blocked=false failure=읽을 수 없는 페이지"),
    GallogPageFixture("guest public", page(LOGIN_BUTTON, "", COMMENTS), "comment", true,
        "Success total=null private=false loggedOut=false blocked=false failure=null | " +
            "18283 url=https://gall.dcinside.com/board/view?id=x&no=1 dccon=true text= date=2026-05-15 gall=움짤 con=https://dcimg5.dcinside.com/dccon.php?no=movie replies=null ; " +
            "18282 url=https://gall.dcinside.com/board/view?id=comic_new6&no=4378317 dccon=false text=엥 - dc App 둘째 줄 date=2026-05-16 gall=만화 con=null replies=null ; " +
            "18281 url=https://gall.dcinside.com/board/view?id=comic_new6&no=4378316&fcno=1 dccon=true text= date=2026-05-17 gall=만화 con=https://dcimg5.dcinside.com/dccon.php?no=62b5df2b replies=null"),
    GallogPageFixture("guest private", page(LOGIN_BUTTON, """<span class="greybox">비공개</span>""", """<div class="gallog_empty">게시물이 없습니다.</div>"""), "posting", true,
        "Failed private=true loggedOut=true blocked=false failure=비공개"),
)

/** 결과를 한 줄 글자로(두 플랫폼 결과를 그대로 비교한다). */
internal fun GallogListRead.summary(): String {
    val head = "private=$privateGallog loggedOut=$loggedOut blocked=$gallogBlocked failure=$failure"
    return when (val r = result) {
        is PostListResult.Success -> "Success total=${r.totalCount} $head | " + r.collectedPosts.joinToString(" ; ") {
            "${it.postNo} url=${it.postUrl} dccon=${it.isDccon} text=${it.text} date=${it.date} gall=${it.galleryName} con=${it.dcconUrl} replies=${it.commentCount}"
        }
        PostListResult.Failed -> "Failed $head"
        PostListResult.Blocked -> "Blocked $head"
    }
}

/** 갤로그 첫 화면 견본(로그인 없이 만드는 리캡): (html, 기대 결과). */
internal val GALLOG_HOME_FIXTURES = listOf(
    """$LOGIN_BUTTON<div class="galler_info"><strong class="nick_name"> 헤르 미온느 </strong>의 갤로그입니다.</div>
<section><div class="cont_head clear"><h2 class="tit" onclick="location.href='/u/posting';">게시물<span class="num">(2)</span></h2><span class="greybox">비공개</span></div></section>
<section><div class="cont_head clear"><h2 class="tit" onclick="location.href='/u/comment';">댓글</h2><span class="whitebox">공개</span></div></section>""" to
        "RecapGuestHome(nickname=헤르 미온느, postsPrivate=true, commentsPrivate=false)",
    """<html>점검 중</html>""" to "null",
    """<div class="galler_info"><strong class="nick_name">a</strong></div>""" to "null",
)

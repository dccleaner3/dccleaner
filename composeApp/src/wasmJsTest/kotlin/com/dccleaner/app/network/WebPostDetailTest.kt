package com.dccleaner.app.network

import com.dccleaner.app.model.PostDetails
import com.dccleaner.app.runtime.DccleanerExecutionTiming
import com.dccleaner.app.runtime.DccleanerTaskController
import com.dccleaner.app.runtime.POST_REQUEST_DELAY_MILLIS
import com.dccleaner.app.web.WebReply
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

// 2026-12-14 공개 글(programming 2945140·2945135, 지운 글 2945144·2945160)을 쿠키 없이 받은 실제 응답에서 잘라 둔 것.
// 글쓴이 식별코드는 writer1로 바꿨다. 같은 글을 PC(데스크톱 UA)·모바일(아이폰 UA)로 차례로 받아 조회수는 받을 때마다 1 늘었다.

/** PC 글 보기 머리(앱이 읽는 곳). 2945140: 고닉, 조회 127 · 추천 0 · 댓글 9. */
private const val PC_VIEW = """<div class="gallview_head clear ub-content"><h3 class="title ub-word"><span class="title_subject">나 사실, 국가고시 출신자임.</span></h3>
<div class="gall_writer ub-writer" data-nick="guiyom.org" data-uid="writer1" data-ip="" data-loc="view">
<div class="fl"><span><span class='nickname in' title='guiyom.org'><em>guiyom.org</em></span><span class="gall_date" title="2026-12-14 04:05:13">2026.12.14 04:05:13</span></span></div>
<div class="fr"><span class="gall_scrap"><button class="sp_scrap viewscrap">스크랩</button></span>
<span class="gall_count">조회 127</span>
<span class="gall_reply_num">추천 0</span>
<span class="gall_comment"><a href="#focus_cmt">댓글 9</a></span></div></div></div>
<table><tr class="ub-content"><td class="gall_writer ub-writer" data-nick="남" data-uid="other9" data-loc="view_list"></td><td class="gall_count">61909</td></tr></table>"""

/** 같은 글을 아이폰 UA로 받으면 옮겨 가는 모바일 글 보기(m.dcinside.com/board/programming/2945140). */
private const val MOBILE_VIEW = """<section class="grid"><div class="gallview-tit-box "> <span class="tit"> 나 사실, 국가고시 출신자임. </span> <div class="btm"> <ul class="ginfo2"> <li> <div class="ginfo-area"> <button type="button" class="nick"> guiyom... </button> <a href="/gallog/writer1"><span class='sp-nick gonick'></span></a> </div> </li> <li>2026.12.14 04:05</li> </ul> <div class="rt"> <button type="button" class="btn-scrap" onclick="addScrap();"><em class="blind">스크랩</em></button> <a href="https://m.dcinside.com/gallog/writer1" class="btn btn-line-gray">갤로그 가기</a> </div> </div> </div> <div class="gall-thum-btm"> <div class="gall-thum-btm-inner"> <ul class="ginfo2"> <li>조회수 126</li> <li >추천 <span>0</span></li> <li><a href="#comment_box" class="btn-commentgo">댓글 <span class="point-red">9</span></a></li> </ul> <div class="thum-txt">본문</div></div></div></section>
<form><input type="hidden" id="board_id" name="board_id" value="programming">
	<input id="board_user_id" name="board_user_id" type="hidden" value="writer1">
	<input id="reple_id" name="reple_id" type="hidden" value=""></form>"""

/** 2945135(유동 글, 추천 4 · 댓글 4). PC 조회 132, 모바일 조회 131(모바일을 먼저 받음). */
private const val PC_VIEW_GUEST = """<div class="gall_writer ub-writer" data-nick="ㅇㅇ" data-uid="" data-ip="221.138" data-loc="view"><div class="fr">
<span class="gall_count">조회 132</span><span class="gall_reply_num">추천 4</span><span class="gall_comment"><a href="#focus_cmt">댓글 4</a></span></div></div>"""
private const val MOBILE_VIEW_GUEST = """<div class="gallview-tit-box"><div class="btm"><ul class="ginfo2"><li><div class="ginfo-area"><button type="button" class="nick">ㅇㅇ</button><span>(221.138)</span></div></li><li>2026.12.14 03:51</li></ul></div></div>
<div class="gall-thum-btm"><div class="gall-thum-btm-inner"><ul class="ginfo2"><li>조회수 131</li><li >추천 <span>4</span></li><li><a href="#comment_box" class="btn-commentgo">댓글 <span class="point-red">4</span></a></li></ul></div></div>
<input id="board_user_id" name="board_user_id" type="hidden" value="">"""

/** 지운 글: PC는 404 + 이 한 줄, 모바일은 403 + 안내(작성자 삭제·운영자 숨김 두 가지). */
private const val PC_DELETED = """<script type="text/javascript">location.replace("/derror/deleted/programming/gallery/gallery/2945144");</script>"""
private const val MOBILE_DELETED_BY_WRITER = """<div class="pp-box"> <div class="penalty-box"> <div class="penalty-box-inner"> <div class="penalty-img"><img src="https://nstatic.dcinside.com/dc/m/img/info_img.png" alt="안내이미지" width="110"></div><p class="txt fsize15">게시물 작성자가 삭제했거나 존재하지 않는 페이지입니다.</p><p class="txt font_red weight">잠시 후 갤러리 리스트로 이동됩니다.<br>You will be redirected in a few seconds.</p></div></div></div>"""
private const val MOBILE_DELETED_HIDDEN = """<div class="penalty-box"><div class="penalty-box-inner"><p class="txt fsize15">해당 게시물은 아래와 같은 이유로 숨김 또는 삭제되었습니다.</p><p class="txt3">- 이용약관, 갤러리 이용안내 등의 위반으로 인한 숨김, 삭제<br>- 기타 사유</p></div></div>"""

private fun mobilePage(uid: String, recommend: Int, comments: Int, views: Int) =
    """<div class="gall-thum-btm-inner"><ul class="ginfo2"><li>조회수 $views</li><li >추천 <span>$recommend</span></li><li><a href="#comment_box" class="btn-commentgo">댓글 <span class="point-red">$comments</span></a></li></ul></div>
<input id="board_user_id" name="board_user_id" type="hidden" value="$uid">"""

class WebPostDetailTest {
    @Test fun mobilePageGivesTheSameCountsAndWriterAsThePcPage() {
        val pc = parsePostDetailsPage(200, PC_VIEW)!!
        val mobile = parsePostDetailsPage(200, MOBILE_VIEW)!!
        assertEquals(PostDetails(0, 9, 127), pc)
        assertEquals(PostDetails(0, 9, 126), mobile)
        assertEquals(pc.recommendCount, mobile.recommendCount)
        assertEquals(pc.commentCount, mobile.commentCount)
        assertEquals(parsePostWriterUid(200, PC_VIEW, "me1"), parsePostWriterUid(200, MOBILE_VIEW, "me1"))
        assertEquals("writer1", parsePostWriterUid(200, MOBILE_VIEW, "me1"))

        assertEquals(PostDetails(4, 4, 132), parsePostDetailsPage(200, PC_VIEW_GUEST))
        assertEquals(PostDetails(4, 4, 131), parsePostDetailsPage(200, MOBILE_VIEW_GUEST))
        // 유동 글은 PC·모바일 모두 빈 식별코드(남의 글).
        assertEquals("", parsePostWriterUid(200, PC_VIEW_GUEST, "me1"))
        assertEquals("", parsePostWriterUid(200, MOBILE_VIEW_GUEST, "me1"))
        // 천 단위 쉼표도 앱처럼 숫자만.
        assertEquals(PostDetails(12, 3, 1234), parsePostDetailsPage(200, mobilePage("x", 12, 3, 1234).replace("1234", "1,234")))
    }

    // 앱 OddDcResponseCleanerTest.deletedPostDetailsAreZero·MissingPostPolicyTest와 같은 사례: 지운 글은 수 0, 글쓴이는 나.
    @Test fun deletedPostIsZeroAndMineOnPcAndMobile() {
        for ((status, html) in listOf(404 to PC_DELETED, 404 to "")) {
            assertEquals(PostDetails(0, 0, 0), parsePostDetailsPage(status, html), "$status $html")
            assertEquals("me1", parsePostWriterUid(status, html, "me1"))
        }
        // 모바일 403 안내는 폐쇄된 갤러리의 멀쩡한 글에도 오므로 지운 글로 보지 않고 조용히 남긴다(수 모름·글쓴이 모름, 실패 아님).
        for (html in listOf(MOBILE_DELETED_BY_WRITER, MOBILE_DELETED_HIDDEN)) {
            val details = parsePostDetailsPage(403, html)!!
            assertEquals(PostDetails(null, null, null), details)
            assertFalse(details.hasCountsRequiredBy(recommendFilterEnabled = true, commentFilterEnabled = true, viewFilterEnabled = true))
            assertEquals("", parsePostWriterUid(403, html, "me1"))
        }
    }

    // 앱 OddDcResponseCleanerTest.postWriterTellsAFailedRequestFromAnAnonymousPost와 같은 사례 + 사파리에서만 생기는 것.
    @Test fun failedRequestIsUnknownNotAnAnonymousPost() {
        assertNull(parsePostWriterUid(500, "", "me1"))
        assertNull(parsePostWriterUid(200, "", "me1"))
        assertEquals("", parsePostWriterUid(200, """<div class="gall_writer ub-writer" data-nick="ㅇㅇ" data-uid="" data-ip="1.2"></div>""", "me1"))
        assertEquals("tester", parsePostWriterUid(200, """<div class="gall_writer ub-writer" data-uid="tester"></div>""", "me1"))
        // 안내 문구 없는 403(차단 등)·연결 안 됨(사파리 status 0)은 못 읽음(지운 글로 보지 않는다).
        assertNull(parsePostWriterUid(403, "<html>Forbidden</html>", "me1"))
        assertNull(parsePostDetailsPage(403, "<html>Forbidden</html>"))
        // 같은 안내 틀이라도 모르는 문구(차단 등)는 못 읽음: 남기고 계속 묻지 않게 실패로 센다.
        val blocked = """<div class="penalty-box"><div class="penalty-box-inner"><p class="txt fsize15">비정상적인 접근이 감지되었습니다.</p></div></div>"""
        assertNull(parsePostDetailsPage(403, blocked))
        assertNull(parsePostWriterUid(403, blocked, "me1"))
        assertNull(parsePostWriterUid(0, "timeout", "me1"))
        assertNull(parsePostDetailsPage(0, "error"))
        assertNull(parsePostDetailsPage(500, ""))
        assertNull(parsePostDetailsPage(200, ""))
    }

    // 앱 OddDcResponseCleanerTest.postPageWithoutCountsIsUnknownNotAFailure와 같은 사례.
    @Test fun pageWithoutCountsIsUnknownNotAFailure() {
        val details = parsePostDetailsPage(200, "<html><body><div class='adult_wrap'>성인 인증이 필요합니다.</div></body></html>")!!
        assertEquals(PostDetails(null, null, null), details)
        assertFalse(details.hasCountsRequiredBy(recommendFilterEnabled = true, commentFilterEnabled = false, viewFilterEnabled = false))
    }

    @Test fun cleanerAsksTheBoardWithThePostUrlAndReadsTheReply() = runTest {
        val urls = mutableListOf<String>()
        val c = WebCleaner("me1", get = { WebReply(200, "", it) }, post = { u, _ -> WebReply(200, "", u) }, cookie = { null },
            today = { LocalDate(2026, 12, 14) },
            boardGet = { urls += it; WebReply(200, MOBILE_VIEW, "https://m.dcinside.com/board/programming/2945140") })
        val url = "https://gall.dcinside.com/board/view/?id=programming&no=2945140"
        assertEquals(PostDetails(0, 9, 126), c.getPostDetails(url))
        assertEquals("writer1", c.getPostWriterUid(url))
        assertEquals(listOf(url, url), urls)
        val broken = WebCleaner("me1", cookie = { null }, today = { LocalDate(2026, 12, 14) }, boardGet = { throw IllegalStateException("x") })
        assertNull(broken.getPostDetails(url))
        assertNull(broken.getPostWriterUid(url))
    }

    // ----- 엔진까지 붙여 조건대로만 지우는지(가짜 갤로그 + 가짜 글 보기, 가상 시간). -----

    private class FakeBoard {
        val replies = mutableMapOf<String, WebReply>()
        val gets = mutableListOf<Pair<Long, String>>()
        fun mobile(url: String, uid: String, recommend: Int = 0, comments: Int = 0, views: Int = 0) {
            replies[url] = WebReply(200, mobilePage(uid, recommend, comments, views), url.replace("gall.dcinside.com/board/view/?id=", "m.dcinside.com/board/"))
        }
        fun reply(url: String, status: Int, text: String) { replies[url] = WebReply(status, text, url) }
    }

    private fun url(gno: String, no: String) = "https://gall.dcinside.com/board/view/?id=$gno&no=$no"

    private suspend fun TestScope.runUntilStopped(controller: DccleanerTaskController) {
        var guard = 0
        while (controller.isDeleting.value && guard++ < 20_000) { advanceTimeBy(500); runCurrent() }
        assertFalse(controller.isDeleting.value, "삭제가 끝나지 않음")
    }

    private fun TestScope.cleanerWith(fake: FakeGallog, board: FakeBoard) = WebCleaner(
        fake.uid, get = { fake.get(it) }, post = { u, form -> fake.post(u, form) }, crossGet = { WebReply(0, "막힘", "") },
        cookie = { if (it == "ci_c") "tok" else null }, today = { LocalDate(2026, 12, 14) },
        boardGet = { u -> board.gets += testScheduler.currentTime to u; board.replies[u] ?: WebReply(0, "error", "") }
    )

    @Test fun engineDeletesOnlyPostsUnderTheRecommendCondition() = runTest {
        val fake = FakeGallog().apply {
            posts.getValue("posting") += (1..6).map { FakeGallog.Post("$it", "2026.01.01", "g1", "갤1") }
        }
        val board = FakeBoard().apply {
            mobile(url("g1", "1"), "me1", recommend = 0)
            mobile(url("g1", "2"), "me1", recommend = 5) // 남김
            mobile(url("g1", "3"), "me1", recommend = 1) // 남김(1개 이상)
            reply(url("g1", "4"), 404, PC_DELETED) // 지운 글: 수 0 → 지움(앱과 같음)
            reply(url("g1", "5"), 0, "timeout") // 못 읽음: 남기고 못 지움으로
            reply(url("g1", "6"), 200, "<div class='adult_wrap'>성인 인증</div>") // 수 칸 없음: 남김
        }
        // 앱 기본 간격 그대로(글 열기 사이 1초).
        val controller = DccleanerTaskController(timing = DccleanerExecutionTiming(), scope = backgroundScope)
        controller.setCleaner(cleanerWith(fake, board))
        controller.startDeletion(listOf("g1"), "posting", mapOf("g1" to "갤1"), recommendFilterEnabled = true, minRecommendToKeep = 1)
        runUntilStopped(controller)
        assertEquals(setOf("1", "4"), fake.deleteForms.map { it["no"] }.toSet())
        assertEquals(listOf("2", "3", "5", "6"), fake.posts.getValue("posting").map { it.no })
        assertEquals(7, board.gets.size, "못 읽은 5번만 한 번 더 연다")
        board.gets.zipWithNext().forEach { (a, b) -> assertTrue(b.first - a.first >= POST_REQUEST_DELAY_MILLIS, "글 열기 간격 ${b.first - a.first}") }
    }

    // 폐쇄 갤러리 글처럼 모바일 403 안내가 연달아 와도 "연결 끊김"으로 멈추지 않고 남긴 채 다음 글로 간다(앱의 수 칸 없는 글과 같음).
    @Test fun mobileRefusalsInARowKeepPostsWithoutStopping() = runTest {
        val fake = FakeGallog().apply {
            posts.getValue("posting") += (1..5).map { FakeGallog.Post("$it", "2026.01.01", "g1", "갤1") }
            posts.getValue("comment") += (21..25).map { FakeGallog.Post("$it", "2026.01.01", "g1", "갤1") }
        }
        val board = FakeBoard().apply {
            for (no in listOf("1", "2", "3", "4", "21", "22", "23", "24")) reply(url("g1", no), 403, if (no.toInt() % 2 == 0) MOBILE_DELETED_HIDDEN else MOBILE_DELETED_BY_WRITER)
            mobile(url("g1", "5"), "me1", recommend = 0)
            mobile(url("g1", "25"), "me1")
        }
        val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate, scope = backgroundScope)
        controller.setCleaner(cleanerWith(fake, board))
        controller.startDeletion(listOf("g1"), "posting", mapOf("g1" to "갤1"), recommendFilterEnabled = true, minRecommendToKeep = 1)
        runUntilStopped(controller)
        assertEquals(setOf("5"), fake.deleteForms.map { it["no"] }.toSet())
        assertEquals(listOf("1", "2", "3", "4"), fake.posts.getValue("posting").map { it.no })
        assertNull(controller.stopReason.value)
        assertTrue(controller.isCompleted.value, "멈추지 않고 끝까지")

        fake.deleteForms.clear()
        controller.startDeletion(listOf("g1"), "comment", mapOf("g1" to "갤1"), myPostFilterEnabled = true)
        runUntilStopped(controller)
        assertEquals(setOf("25"), fake.deleteForms.map { it["no"] }.toSet())
        assertEquals(listOf("21", "22", "23", "24"), fake.posts.getValue("comment").map { it.no })
        assertNull(controller.stopReason.value)
        assertTrue(controller.isCompleted.value, "멈추지 않고 끝까지")
    }

    @Test fun engineDeletesOnlyCommentsOnMyPostsIncludingDeletedOnes() = runTest {
        val fake = FakeGallog().apply {
            posts.getValue("comment") += listOf(
                FakeGallog.Post("11", "2026.01.01", "g1", "갤1"), FakeGallog.Post("12", "2026.01.01", "g1", "갤1"),
                FakeGallog.Post("13", "2026.01.01", "g1", "갤1"), FakeGallog.Post("14", "2026.01.01", "g1", "갤1"),
                FakeGallog.Post("15", "2026.01.01", "g1", "갤1"), FakeGallog.Post("16", "2026.01.01", "g1", "갤1"),
                FakeGallog.Post("17", "2026.01.01", "g1", "갤1"))
        }
        val board = FakeBoard().apply {
            mobile(url("g1", "11"), "me1") // 내 글 → 지움
            mobile(url("g1", "12"), "other1") // 남의 글 → 남김
            mobile(url("g1", "13"), "") // 유동 글 → 남김
            reply(url("g1", "14"), 403, MOBILE_DELETED_HIDDEN) // 모바일 403(폐쇄 갤러리일 수 있음) → 지우지 않음
            reply(url("g1", "15"), 404, PC_DELETED) // PC 페이지로 와도 지운 글 → 지움
            reply(url("g1", "16"), 0, "timeout") // 원글 못 읽음 → 지우지 않음
            reply(url("g1", "17"), 200, PC_VIEW.replace("writer1", "me1")) // 아이패드처럼 PC 페이지가 와도 내 글 → 지움
        }
        val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate, scope = backgroundScope)
        controller.setCleaner(cleanerWith(fake, board))
        controller.startDeletion(listOf("g1"), "comment", mapOf("g1" to "갤1"), myPostFilterEnabled = true)
        runUntilStopped(controller)
        assertEquals(setOf("11", "15", "17"), fake.deleteForms.map { it["no"] }.toSet())
        assertEquals(listOf("12", "13", "14", "16"), fake.posts.getValue("comment").map { it.no })
    }
}

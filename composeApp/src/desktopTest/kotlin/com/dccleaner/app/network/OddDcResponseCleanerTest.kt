package com.dccleaner.app.network

import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.GallListResult
import com.dccleaner.app.model.PostListResult
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.net.CookieManager
import java.net.HttpCookie
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 디시가 평소와 다른 응답을 줄 때 Cleaner 한 요청이 어떻게 답하는지. 응답 모양은 2026-12-05 로그인 없이 공개 페이지에서 본 것
 * (FakeGallog 설명 참고). 로그인이 필요한 응답(삭제·로그인 풀린 내 갤로그)은 실제로 보지 못해 코드·기존 시험의 모양을 쓴다.
 */
class OddDcResponseCleanerTest {
    private fun <T> withGallog(setup: FakeGallog.() -> Unit = {}, block: suspend (Cleaner, FakeGallog, FakeDc) -> T): T = runBlocking {
        val gallog = FakeGallog("tester").apply(setup)
        val dc = FakeDc { gallog.route(it) ?: FakeDc.Reply(404, "") }
        val cleaner = Cleaner()
        FakeDc.attach(cleaner, dc, "tester")
        try { block(cleaner, gallog, dc) } finally { FakeDc.close(dc) }
    }

    @Test fun realPagingGivesThePageCountWithAndWithoutGallery(): Unit = withGallog({
        add("posting", "22", "프로그래밍", "programming", 503)
        add("posting", "13", "고전게임", "oldgame", 5)
    }) { cleaner, _, _ ->
        assertEquals(26, cleaner.getPageCount("", "posting"))   // 508개 → 26쪽, 끝 링크 `?p=1&amp;p=26`
        assertEquals(26, cleaner.getPageCount("22", "posting")) // 503개 → 26쪽, `?cno=22&amp;p=26`
        assertEquals(1, cleaner.getPageCount("13", "posting"))  // 쪽 칸이 <em>1</em>뿐
    }

    @Test fun realListMarkupIsReadForPostsAndComments(): Unit = withGallog({
        add("posting", "22", "프로그래밍", "programming", 25)
        add("comment", "22", "프로그래밍", "programming", 3)
    }) { cleaner, _, _ ->
        val posts = assertIs<PostListResult.Success>(cleaner.getPostList("22", "posting", 1))
        assertEquals(20, posts.posts.size)
        assertEquals(25, posts.totalCount)
        assertTrue(posts.requestedGalleryMatched)
        val comments = assertIs<PostListResult.Success>(cleaner.getPostList("", "comment", 1))
        assertEquals(3, comments.posts.size)
        assertEquals(setOf("comment-26", "comment-27", "comment-28"), comments.posts.map(cleaner::getPostText).toSet())
    }

    /** 실제: 끝을 넘은 쪽은 200 + `location.replace("?p=마지막")`. 끝으로 봐야지 "다른 갤러리 응답"으로 보면 삭제가 오류로 멈춘다. */
    @Test fun pageBeyondTheEndIsTheEndNotAnotherGallery(): Unit = withGallog({
        add("posting", "22", "프로그래밍", "programming", 5)
    }) { cleaner, _, _ ->
        val beyond = assertIs<PostListResult.Success>(cleaner.getPostList("22", "posting", 2))
        assertTrue(beyond.posts.isEmpty())
        assertTrue(beyond.requestedGalleryMatched, "끝을 넘은 쪽(자바스크립트 리다이렉트)을 다른 갤러리 응답으로 봄")
    }

    /** 로그인이 풀린 채 비공개 갤로그를 읽으면 "게시물이 없습니다."가 온다(실제 다른 사람 비공개 갤로그로 확인). 빈 목록으로 믿으면 안 된다. */
    @Test fun loggedOutPrivateGallogIsNotAnEmptyList(): Unit = withGallog({
        add("posting", "22", "프로그래밍", "programming", 30)
        loggedIn = false
    }) { cleaner, _, _ ->
        val result = cleaner.getPostList("", "posting", 1)
        assertFalse(result is PostListResult.Success && result.posts.isEmpty(), "로그인 풀린 비공개 갤로그를 '글 0개'로 읽음: $result")
        val inGallery = cleaner.getPostList("22", "posting", 1)
        assertFalse(inGallery is PostListResult.Success && inGallery.posts.isEmpty(), "로그인 풀린 비공개 갤로그를 '그 갤러리 글 0개'로 읽음: $inGallery")
    }

    /** 실제: 어떤 갤로그 첫 화면은 HTTP 500 + 빈 본문으로 왔다(2026-12-05). 갤러리 목록이 비었다고 보이면 안 된다. */
    @Test fun serverErrorWithEmptyBodyIsNotAnEmptyGalleryList(): Unit = runBlocking {
        val dc = FakeDc { FakeDc.Reply(500, "") }
        val cleaner = Cleaner()
        FakeDc.attach(cleaner, dc, "tester")
        try {
            val result = cleaner.getGallList("posting")
            assertFalse(result is GallListResult.Success && result.galleries.isEmpty(), "500 빈 응답을 '갤러리 없음'으로 읽음")
        } finally { FakeDc.close(dc) }
    }

    /** 댓글 자동 정리의 글 목록. 리다이렉트 스크립트·로그인 풀린 페이지는 "글 없음"이 아니라 "모름"(null)이어야 한다. */
    @Test fun recentWrittenPostsOnOddPagesIsUnknown(): Unit = withGallog({
        add("posting", "22", "프로그래밍", "programming", 3)
    }) { cleaner, gallog, _ ->
        assertEquals(3, cleaner.getRecentWrittenPosts(1)?.size)
        assertEquals(null, cleaner.getRecentWrittenPosts(2), "끝을 넘은 쪽(리다이렉트 스크립트)을 '글 0개'로 읽음")
        gallog.loggedIn = false
        assertEquals(null, cleaner.getRecentWrittenPosts(1), "로그인 풀린 비공개 갤로그를 '글 0개'로 읽음")
    }

    /** 실제 삭제 글 주소: HTTP 404 + `/derror/deleted/...`로 보내는 스크립트. 의도된 정책(0으로 봄)대로 읽는지. */
    @Test fun deletedPostDetailsAreZero(): Unit = runBlocking {
        val dc = FakeDc { FakeDc.Reply(404, """<script type="text/javascript">location.replace("/derror/deleted/programming/gallery/gallery/2944229");</script>""") }
        val cleaner = Cleaner()
        FakeDc.attach(cleaner, dc, "tester")
        try {
            val details = cleaner.getPostDetails("https://gall.dcinside.com/board/view?id=programming&no=2944229")
            assertEquals(0, details?.recommendCount)
            assertEquals("tester", cleaner.getPostWriterUid("https://gall.dcinside.com/board/view?id=programming&no=2944229"))
        } finally { FakeDc.close(dc) }
    }

    /** 상세 칸이 없는 200(성인 인증 안내 등)은 그 글만의 일이라 연결 실패(null)가 아니라 "수 모름"으로 읽는다. */
    @Test fun postPageWithoutCountsIsUnknownNotAFailure(): Unit = runBlocking {
        val dc = FakeDc { FakeDc.ok("<html><body><div class='adult_wrap'>성인 인증이 필요합니다.</div></body></html>") }
        val cleaner = Cleaner()
        FakeDc.attach(cleaner, dc, "tester")
        try {
            val details = assertNotNull(cleaner.getPostDetails("https://gall.dcinside.com/board/view?id=programming&no=1"))
            assertEquals(null, details.recommendCount)
            assertEquals(null, details.viewCount)
        } finally { FakeDc.close(dc) }
    }

    /**
     * 로그인이 풀린 뒤 삭제 요청(응답 모양은 실제 확인 안 함). 다시 해도 같은 답이라 바로 알려야 하는데,
     * 지금은 10초 간격으로 5번 보내 글 하나에 40초를 쓴다.
     */
    @Test fun loginRequiredDeleteReplyIsNotRetriedForFortySeconds(): Unit = withGallog({
        add("posting", "22", "프로그래밍", "programming", 1)
        loggedIn = false
        privateGallog = false
    }) { cleaner, gallog, _ ->
        val no = gallog.items.first().no.toString()
        val result = withTimeoutOrNull(12_000) { cleaner.deletePost(no, "posting") }
        assertNotNull(result, "로그인 필요 응답에도 12초 넘게 재시도 중 (보낸 삭제 요청 ${gallog.deleteCalls.size}번)")
    }

    /**
     * 방명록 가동 기록: 실제 방명록은 한 쪽뿐이면 쪽 칸이 <em>1</em>뿐이고, 없는 쪽은 `location.replace("?p=1")`.
     * 이전 기록은 한 번씩만 지우고, 없는 쪽을 매번 5쪽까지 읽지 않아야 한다.
     */
    @Test fun guestbookRunLogReadsOnlyExistingPagesAndDeletesOldEntriesOnce(): Unit = runBlocking {
        val entries = mutableListOf(
            Triple("93001", "tester", "[디시클리너 모바일 & PC 가동 내역]<br />2026.11 - 글 1개, 댓글 2개<br /><br />총합 – 글 1개, 댓글 2개"),
            Triple("93000", "other", "안녕하세요")
        )
        val deletes = mutableListOf<String>()
        fun page(p: Int): String = if (p > 1) """<script type="text/javascript">location.replace("?p=1");</script>""" else
            """<html><body><ul id="gb_comments" class="cont_listbox">""" + entries.joinToString("") { (head, writer, memo) ->
                """<li id="guestbook_$head" data-no="$head" data-headnum="$head" class=" "><div class="inr clear"><div class="cont box1">
                <button type="button" class="writer_info"><em class='nickname in' title='닉'>닉</em></button>
                <div class="user_data" style="display:none"><ul class="user_data_list"><li class="bg_grey"><a href="/$writer" target="_blank">갤로그 가기</a></li></ul></div>
                </div><div class="cont box2"><p class="txt memo">$memo</p></div></div></li>"""
            } + """</ul><div class="bottom_paging_box iconpaging"><em>1</em></div></body></html>"""
        val dc = FakeDc { request ->
            val path = request.url.encodedPath
            when {
                path == "/tester/guestbook" && request.method == "GET" -> FakeDc.ok(page(request.url.queryParameter("p")?.toInt() ?: 1))
                path.endsWith("/guestbook_ajax/write") -> {
                    entries.add(0, Triple("93002", "tester", FakeDc.form(request, "memo").orEmpty().replace("\n", "<br />")))
                    FakeDc.ok("""{"result":"success"}""")
                }
                path.endsWith("/guestbook_ajax/delete") -> {
                    val head = FakeDc.form(request, "headnum").orEmpty()
                    deletes += head
                    entries.removeAll { it.first == head }
                    FakeDc.ok("""{"result":"success"}""")
                }
                else -> FakeDc.Reply(404, "")
            }
        }
        val cleaner = Cleaner()
        FakeDc.attach(cleaner, dc, "tester")
        val cookies = Cleaner::class.java.getDeclaredField("cookieManager").apply { isAccessible = true }.get(cleaner) as CookieManager
        cookies.cookieStore.add(URI("https://gallog.dcinside.com/"), HttpCookie("ci_c", "fake").apply { domain = ".dcinside.com"; path = "/" })
        try {
            assertTrue(withTimeout(20_000) { cleaner.recordCleanerRunGuestbookLog(3, 4) })
            assertEquals(listOf("93001"), deletes)  // 남의 글은 두고 내 이전 기록만 한 번
            val pageReads = dc.count { it.startsWith("GET") && "/tester/guestbook" in it }
            assertTrue(pageReads <= 2, "한 쪽뿐인 방명록을 ${pageReads}번 읽음(없는 2~5쪽까지 매번 읽음): ${dc.requests}")
        } finally { FakeDc.close(dc) }
    }
    /** 원글 글쓴이: 못 읽음(5xx·빈 응답)은 null, 읽었는데 글쓴이 코드가 빈 글(유동)은 빈 글자, 내 글은 내 코드. */
    @Test fun postWriterTellsAFailedRequestFromAnAnonymousPost(): Unit = runBlocking {
        var reply = FakeDc.Reply(500, "")
        val dc = FakeDc { reply }
        val cleaner = Cleaner()
        FakeDc.attach(cleaner, dc, "tester")
        val url = "https://gall.dcinside.com/board/view?id=programming&no=1"
        try {
            assertEquals(null, cleaner.getPostWriterUid(url))
            reply = FakeDc.ok("")
            assertEquals(null, cleaner.getPostWriterUid(url))
            reply = FakeDc.ok("""<div class="gall_writer ub-writer" data-nick="ㅇㅇ" data-uid="" data-ip="1.2"></div>""")
            assertEquals("", cleaner.getPostWriterUid(url))
            reply = FakeDc.ok("""<div class="gall_writer ub-writer" data-uid="tester"></div>""")
            assertEquals("tester", cleaner.getPostWriterUid(url))
        } finally { FakeDc.close(dc) }
    }

    /** 삭제 큐로 내보냈다 다시 넣어도(저장·이어하기) 목록의 갤러리 이름이 남는다(삭제 제한 말머리 질문에 쓴다). */
    @Test fun galleryNameSurvivesTheDeleteQueue(): Unit = withGallog({
        add("posting", "22", "프로그래밍", "programming", 2)
    }) { cleaner, _, _ ->
        val posts = assertIs<PostListResult.Success>(cleaner.getPostList("", "posting", 1)).posts
        val queue = cleaner.exportCollectedPosts(posts)
        cleaner.importCollectedPosts(queue)
        assertEquals(listOf("프로그래밍", "프로그래밍"), posts.map(cleaner::getPostGalleryName))
    }
}

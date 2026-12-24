package com.dccleaner.app.network

import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.GallListResult
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.model.countsKnown
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.ui.card.withCommas
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 갤로그 차단기: 디시가 갤로그를 막으면 200 + 빈 본문을 준다(실측). 디시는 가짜(FakeDc), 막힘 시간만 줄여 실제 시간으로 본다. */
class GallogBlockTest {
    private val gallog = FakeGallog("tester")
    @Volatile private var blank = false
    /** 목록 쪽만 비고 갤로그 첫 화면은 정상인 경우(막힘 아님, 12-11 실제 시험에서 본 것). */
    @Volatile private var onlyPagesBlank = false
    private val dc = FakeDc { request ->
        if (blank && request.url.host == "gallog.dcinside.com" && request.method == "GET") FakeDc.ok("")
        else if (onlyPagesBlank && request.url.host == "gallog.dcinside.com" && request.method == "GET" && request.url.encodedPath != "/") FakeDc.ok("")
        else gallog.route(request) ?: FakeDc.ok("<html></html>")
    }
    private val cleaner = Cleaner().also { FakeDc.attach(it, dc, "tester") }

    @AfterTest fun close() {
        GallogWork.resetForTest()
        GallogWork.blockMillis = GallogWork.BLOCK_MILLIS
        FakeDc.close(dc)
    }

    private fun gallogRequests() = dc.count { it.startsWith("GET ") && "gallog.dcinside.com" in it }
    private suspend fun page(p: Int) = cleaner.readGallogList("", "posting", p, cachePostData = false)

    @Test
    fun anEmptyBodyBlocksEveryGallogRequestUntilTheProbeSucceeds() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 5)
        val shown = UserInfo("닉", "120", "3400", "tester")
        GallogWork.blockMillis = 300
        blank = true
        assertTrue(page(1).gallogBlocked)
        assertTrue(GallogWork.isBlocked)
        assertTrue(GallogWork.slowed, "한 번 막힌 기기는 예전 속도로")
        val sent = gallogRequests()
        // 막힌 동안은 어느 기능이든 디시에 보내지 않고 바로 막힘으로 돌려준다.
        assertTrue(page(2).gallogBlocked)
        assertEquals(-1, cleaner.getPageCount("", "posting"))
        assertEquals(shown, cleaner.refreshUserInfo(shown), "계정 카드는 보이던 값 그대로")
        assertEquals(GallListResult.Blocked, cleaner.getGallList("posting"))
        assertNull(cleaner.getRecentWrittenPosts(1))
        assertEquals(sent, gallogRequests(), "막힌 동안 갤로그 GET 0")
        // 삭제(POST)는 예전 그대로 보낸다(차단기는 GET에만).
        assertEquals(DeleteResult.Success(emptyMap()), cleaner.deletePost("1", "posting", solveCaptcha = false, deleteQuestionPosts = false))
        assertEquals(listOf("1"), gallog.deleteCalls.toList())

        // 막힘이 지나면 첫 요청이 확인: 또 비면 다시 막는다.
        GallogWork.awaitOpen()
        assertTrue(page(1).gallogBlocked)
        // 확인 요청 1번 + 막힘인지 보는 갤로그 첫 화면 1번.
        assertEquals(sent + 2, gallogRequests())
        assertTrue(GallogWork.isBlocked)

        // 정상이면 풀린다.
        blank = false
        GallogWork.awaitOpen()
        val read = page(1)
        assertFalse(read.gallogBlocked)
        // 막힌 동안 POST로 1개를 지워 4개 남았다.
        assertEquals(4, (read.result as PostListResult.Success).posts.size)
        assertNull(GallogWork.blockedUntil.value)
        assertTrue(GallogWork.slowed)
    }

    @Test
    fun oddPagesAndAnEmptyDeleteReplyAreNotABlock() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 5)
        // 끝을 넘은 쪽(스크립트 한 줄)·로그인 풀린 화면은 디시가 평소에도 주는 200이다.
        assertFalse(page(9).gallogBlocked)
        gallog.loggedIn = false
        assertFalse(page(1).gallogBlocked)
        // 삭제(POST)의 빈 응답은 예전처럼 그 글만 제외(연달아 와도).
        gallog.loggedIn = true
        gallog.deleteReply = { FakeDc.ok("") }
        assertIs<DeleteResult.Excluded>(cleaner.deletePost("1", "posting", solveCaptcha = false, deleteQuestionPosts = false))
        assertIs<DeleteResult.Excluded>(cleaner.deletePost("2", "posting", solveCaptcha = false, deleteQuestionPosts = false))
        assertFalse(GallogWork.isBlocked)
        assertFalse(GallogWork.slowed)
    }

    @Test
    fun accountCardShowsUnknownInsteadOfZeroWhenBlockedAtFirstLogin() = runBlocking {
        var reads = 0
        val shown = UserInfo("닉", "120", "3400", "abc")
        assertEquals(shown, pickUserInfo(shown, "abc", 0, blocked = { true }) { reads++; null })
        // 예전 값이 없으면 0·0이 아니라 모름(빈 글자). 막혔으니 다시 읽지 않는다.
        assertEquals(UserInfo("", "", "", "abc"), pickUserInfo(null, "abc", 0, blocked = { true }) { reads++; null })
        assertEquals(2, reads)
        assertEquals("알 수 없음", withCommas(""))
        assertEquals(listOf("15,204", "3,812", "0", "-"), listOf("15204", " 3812 ", "0", "-").map(::withCommas))
        // 막히지 않았으면 한 번 더 읽고 그래도 안 되면 모름.
        val fallback = pickUserInfo(null, "abc", 0, blocked = { false }) { reads++; null }
        assertEquals(UserInfo("", "", "", "abc"), fallback)
        assertFalse(fallback.countsKnown())
        assertEquals(4, reads)
    }

    @Test
    fun aBlankPageWhileTheGallogHomeIsFineIsNotABlock() = runBlocking {
        gallog.add("posting", "2", "싱글벙글", "singlebungle", 5)
        onlyPagesBlank = true
        val read = page(1)
        // 첫 화면이 정상이면 그 쪽만의 실패: 20분 막지 않고, 이번 실행은 예전 간격으로 늦춘다(파일엔 안 남김).
        assertFalse(read.gallogBlocked)
        assertTrue(read.result is PostListResult.Failed)
        assertFalse(GallogWork.isBlocked)
        assertTrue(GallogWork.slowed)
        onlyPagesBlank = false
        assertTrue(page(1).result is PostListResult.Success)
    }
}

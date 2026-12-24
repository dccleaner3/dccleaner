package com.dccleaner.app.network

import com.dccleaner.app.runtime.GALLOG_BLOCK_WAITS
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.runtime.GuestbookExecutionRunner
import com.dccleaner.app.userposts.UserPostSearchCrawler
import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.ranking.RankingGallery
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 갤러리 쪽(글 목록·검색·글 보기)과 방명록이 막힘(200·빈 본문)을 만나면 기다렸다 이어서 한다. 디시는 가짜. */
class BlockedPagesTest {
    @AfterTest fun reset() {
        GallogWork.resetForTest()
        FakeDc.noCommentListPace()
    }

    private class Clock { var t = 0L }
    private fun pace(clock: Clock) = CommentListPace(gapMillis = 84, now = { clock.t }, sleep = { clock.t += it }, wallClock = { clock.t })

    @Test fun afterABlockPagesGoOutAtHalfSpeed() = runBlocking {
        val clock = Clock()
        val pages = pace(clock)
        val sent = mutableListOf<Long>()
        var blanks = 3
        repeat(4) {
            assertEquals("쪽", pages.whenOpen(blank = { it.isEmpty() }) { sent += clock.t; if (blanks-- > 0) "" else "쪽" })
        }
        // 막힌 동안은 1분에 하나, 풀린 뒤엔 84ms의 두 배.
        assertEquals(listOf(0L, 60_000L, 120_000L, 180_000L, 180_168L, 180_336L, 180_504L), sent)
        assertNull(pages.blockedMillis())
    }

    @Test fun aLongBlockGivesUpAndTroubleDuringABlockIsAskedAgain() = runBlocking {
        val clock = Clock()
        assertNull(pace(clock).whenOpen(blank = { it.isEmpty() }) { "" })
        assertEquals(CommentListPace.GIVE_UP_MILLIS, clock.t)
        val answers = ArrayDeque(listOf("", "?", "?", "쪽"))
        assertEquals("쪽", pace(Clock()).whenOpen(blank = { if (it == "?") null else it.isEmpty() }) { answers.removeFirst() })
        // 막히지 않았을 때의 모름은 부른 쪽이 정한다(그대로 돌려준다).
        assertEquals("?", pace(Clock()).whenOpen(blank = { null }) { "?" })
        assertFailsWith<IllegalStateException> { pace(Clock()).whenOpen<String>(blank = { null }) { error("끊김") } }
        Unit
    }

    /** 여럿이 같은 문을 쓸 때도 막힌 동안 쉬는 시간마다 하나만 묻고, 풀리면 모두 이어진다. */
    @Test fun manyWorkersShareOneQuestionPerPause() = runBlocking {
        val pages = CommentListPace(gapMillis = 0, pauseMillis = 100, giveUpMillis = 10_000)
        val started = System.nanoTime()
        fun passed() = (System.nanoTime() - started) / 1_000_000
        val sent = java.util.concurrent.ConcurrentLinkedQueue<Long>()
        val answers = List(5) { async { pages.whenOpen(blank = { it.isEmpty() }) { val t = passed(); sent += t; if (t < 600) "" else "쪽" } } }.awaitAll()
        assertEquals(List(5) { "쪽" }, answers)
        // 처음에 함께 나간 5개까지 + 600ms 동안 100ms마다 하나.
        assertTrue(sent.count { it < 600 } <= 5 + 6, "$sent")
    }

    /** 막힌 중에 그만두고 한참 뒤 다시 막히면 옛 시각부터 세지 않는다. */
    @Test fun anAbandonedBlockIsForgotten() = runBlocking {
        val clock = Clock()
        val pages = pace(clock)
        pages.blocked()
        clock.t += 60_000
        assertEquals(60_000L, pages.blockedMillis())
        clock.t += 3 * 3_600_000L
        assertNull(pages.blockedMillis())
        pages.blocked()
        assertEquals(0L, pages.blockedMillis())
    }

    @Test fun postSearchWaitsOutABlock() = runBlocking {
        var blanks = 5
        val dc = FakeDc { if (blanks-- > 0) FakeDc.ok("") else FakeDc.ok("<table class=\"gall_list\"><tbody></tbody></table>") }
        try {
            withTimeout(10_000) {
                val page = UserPostSearchCrawler(dc.client).searchPage(RankingGallery("g", GalleryKind.MAJOR, "g"), "닉", "", 1)
                assertEquals(0, page.posts.size)
            }
            assertEquals(6, dc.requests.size)
        } finally { FakeDc.close(dc) }
    }

    @Test fun postPagesWaitOutABlockInsteadOfFailing() = runBlocking {
        var blanks = 4
        val dc = FakeDc {
            if (blanks-- > 0) FakeDc.ok("") else FakeDc.ok("""<div class="fr"><span class="gall_count">조회 7</span></div><div class="gall_writer" data-uid="me"></div>""")
        }
        val cleaner = Cleaner().also { FakeDc.attach(it, dc, "tester") }
        try {
            withTimeout(10_000) {
                assertEquals(7, cleaner.getPostDetails("https://gall.dcinside.com/board/view/?id=g&no=1")?.viewCount)
                blanks = 4
                assertEquals("me", cleaner.getPostWriterUid("https://gall.dcinside.com/board/view/?id=g&no=1"))
            }
        } finally { FakeDc.close(dc) }
    }

    /** 갤로그가 [blocks]번 막히는 동안 다섯 명에게 보낸다. (결과, 쓰기를 받은 사람 순서) */
    private fun sendDuringBlocks(blocks: Int): Pair<com.dccleaner.app.runtime.GuestbookExecutionProgress, List<String>> = runBlocking {
        var left = blocks
        val writes = mutableListOf<String>()
        val dc = FakeDc { request ->
            if (request.method == "POST") {
                writes += request.url.pathSegments.first()
                if (writes.size >= 2 && left > 0) FakeDc.ok("") else FakeDc.ok("""{"result":"success"}""")
            } else {
                // 첫 화면은 막힘마다 두 번 읽힌다(막힘 알아채기 + 확인).
                if (left > 0) FakeDc.ok("") else FakeDc.ok("<html>갤로그</html>")
            }
        }
        val cleaner = Cleaner().also { FakeDc.attach(it, dc, "tester") }
        GallogWork.blockMillis = 300
        try {
            withTimeout(30_000) {
                GuestbookExecutionRunner.run((1..8).map { "u$it" }, "안녕", { id, text ->
                    cleaner.writeGuestbook(id, text).also { if (GallogWork.isBlocked) left-- }
                }, checkOpen = cleaner::checkGallogOpen)
            } to writes
        } finally { FakeDc.close(dc) }
    }

    @Test fun guestbookWaitsOutABlockAndNeverSendsTwice() {
        val (result, writes) = sendDuringBlocks(1)
        assertEquals((1..8).map { "u$it" }, writes)
        assertEquals(7, result.successCount)
        assertEquals(listOf("u2"), result.failedIds)
        assertNull(result.autoStopReason)
    }

    @Test fun guestbookStopsWhenItIsBlockedAgainAndAgain() {
        val (result, writes) = sendDuringBlocks(100)
        // 풀렸는지 먼저 읽어 보므로, 막힌 채로는 한 명도 더 보내지 않는다.
        assertEquals(listOf("u1", "u2"), writes)
        assertEquals(GuestbookExecutionRunner.GALLOG_BLOCKED_REASON, result.autoStopReason)
        assertEquals(2, result.done)
    }

    /** 방명록만 보내도 막힘이 풀린 것을 알아, 다시 막힐 때마다 한 단계씩 더 늦춘다. */
    @Test fun guestbookSlowsDownMoreWithEveryNewBlock() = runBlocking {
        var blanksLeft = 0
        var writes = 0
        val dc = FakeDc { request ->
            if (request.method == "POST") {
                if (++writes % 2 == 0) { blanksLeft = 2; FakeDc.ok("") } else FakeDc.ok("""{"result":"success"}""")
            } else if (blanksLeft > 0) { blanksLeft--; FakeDc.ok("") } else FakeDc.ok("<html>갤로그</html>")
        }
        val cleaner = Cleaner().also { FakeDc.attach(it, dc, "tester") }
        GallogWork.blockMillis = 300
        GallogWork.startGapMillis = 1
        try {
            val gaps = mutableListOf<Long>()
            val result = withTimeout(30_000) {
                GuestbookExecutionRunner.run((1..6).map { "u$it" }, "안녕", { id, text ->
                    cleaner.writeGuestbook(id, text).also { gaps += GallogWork.currentGapMillis }
                }, checkOpen = cleaner::checkGallogOpen)
            }
            assertEquals(listOf(1L, 2L, 2L, 4L, 4L, 8L), gaps)
            assertEquals(6, writes)
            assertEquals(3, result.successCount)
        } finally {
            GallogWork.startGapMillis = 0
            FakeDc.close(dc)
        }
    }
}

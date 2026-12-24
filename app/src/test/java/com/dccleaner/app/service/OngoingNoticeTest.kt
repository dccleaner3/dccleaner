package com.dccleaner.app.service

import com.dccleaner.app.model.DeleteItemCounts
import com.dccleaner.app.ranking.CrawlProgress
import com.dccleaner.app.ranking.progressNotifyDelay
import com.dccleaner.app.ranking.rankingProgressPercent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlinx.datetime.LocalDate

class OngoingNoticeTest {
    private val deleting = RunningWork(deleting = true, deleteType = "comment", galleriesDone = 1, galleriesTotal = 4, engineProgress = 0.25f)

    @Test fun nothingRunningHasNoNotice() {
        assertNull(ongoingNotice(RunningWork()))
    }

    @Test fun deletionLeadsAndOthersAreAppended() {
        val notice = ongoingNotice(deleting.copy(guestbookSending = true, guestbookTotal = 10, commentCleaner = true))!!
        assertEquals("댓글 삭제 중", notice.title)
        assertEquals("1 / 4 갤러리 완료 · 방명록 보내는 중 · 댓글 자동 정리 켜짐", notice.text)
        assertEquals(25, notice.percent)
    }

    /** 삭제·방명록이 끝나 댓글 자동 정리만 남으면 번호가 바뀌고(옛 "삭제 중" 알림을 지울 수 있게), 다시 삭제하면 원래 번호로 돌아온다. */
    @Test fun commentCleanerAloneUsesItsOwnNotificationId() {
        val withCleaner = deleting.copy(commentCleaner = true)
        val ids = listOf(
            withCleaner,
            withCleaner.copy(deleting = false),
            withCleaner.copy(deleting = false, guestbookSending = true),
            withCleaner.copy(deleting = false, commentFailing = true),
            withCleaner
        ).map { ongoingNotificationId(ongoingNotice(it)!!) }
        val main = DcCleanerService.NOTIFICATION_ID
        val alone = DcCleanerNotifier.COMMENT_CLEANER_NOTIFICATION_ID
        assertEquals(listOf(main, alone, main, alone, main), ids)
        assertNotEquals(main, alone)
    }

    @Test fun itemCountsWinOverGalleries() {
        val notice = ongoingNotice(deleting.copy(deleteType = "posting", counts = DeleteItemCounts(deleted = 300, skipped = 100),
            accountTotals = mapOf("posting" to 1_000)))!!
        assertEquals("게시글 삭제 중", notice.title)
        assertEquals("약 400 / 1,000개", notice.text)
        assertEquals(40, notice.percent)
    }

    @Test fun unknownTotalIsIndeterminateAndCaptchaPrefixesBody() {
        val notice = ongoingNotice(RunningWork(deleting = true, waitingCaptcha = true))!!
        assertEquals("삭제 중", notice.title)
        assertEquals("캡챠를 풀면 이어서 지워요 · 갤러리 목록을 모으는 중", notice.text)
        assertEquals(OngoingNotice.INDETERMINATE, notice.percent)
    }

    @Test fun captchaChangesStateSoItShowsAtOnce() {
        val before = ongoingNotice(deleting)!!.state
        assertEquals(false, before == ongoingNotice(deleting.copy(waitingCaptcha = true))!!.state)
        assertEquals(before, ongoingNotice(deleting.copy(galleriesDone = 2, engineProgress = 0.5f))!!.state)
    }

    @Test fun guestbookBarAndCommentCleanerText() {
        val guestbook = ongoingNotice(RunningWork(guestbookSending = true, guestbookDone = 1_250, guestbookTotal = 5_000, commentCleaner = true))!!
        assertEquals("방명록 보내는 중", guestbook.title)
        assertEquals("1,250 / 5,000명 보냄 · 댓글 자동 정리 켜짐", guestbook.text)
        assertEquals(25, guestbook.percent)
        assertEquals(OngoingNotice.INDETERMINATE, ongoingNotice(RunningWork(guestbookSending = true))!!.percent)

        val comment = ongoingNotice(RunningWork(commentCleaner = true))!!
        assertEquals("댓글 자동 정리 중" to "차단할 댓글이 달리면 지워요", comment.title to comment.text)
        assertNull(comment.percent)
        assertEquals(true, comment.compact)
        assertEquals(false, guestbook.compact)
        assertEquals("지우지 못하고 있어요 · 로그인이 풀렸을 수 있어요",
            ongoingNotice(RunningWork(commentCleaner = true, commentFailing = true))!!.text)
    }

    @Test fun notifyDelayWaitsOnlyForSameState() {
        assertEquals(0L, progressNotifyDelay(nowMillis = 1_000, lastShownAtMillis = null, stateChanged = false))
        assertEquals(1_500L, progressNotifyDelay(nowMillis = 1_500, lastShownAtMillis = 1_000, stateChanged = false))
        assertEquals(0L, progressNotifyDelay(nowMillis = 1_500, lastShownAtMillis = 1_000, stateChanged = true))
        assertEquals(0L, progressNotifyDelay(nowMillis = 9_000, lastShownAtMillis = 1_000, stateChanged = false))
    }

    @Test fun rankingBarSplitsPostsAndComments() {
        val posts = CrawlProgress(CrawlProgress.Stage.POSTS, listFraction = 0.5f, reachedDate = LocalDate(2026, 12, 1))
        assertEquals(20, rankingProgressPercent(posts))
        assertNull(rankingProgressPercent(posts.copy(seeking = true)))
        assertNull(rankingProgressPercent(CrawlProgress(CrawlProgress.Stage.RESOLVING)))
        val comments = CrawlProgress(CrawlProgress.Stage.COMMENTS, commentRequestsDone = 50, commentRequestsTotal = 100)
        assertEquals(70, rankingProgressPercent(comments))
        assertNull(rankingProgressPercent(comments.copy(skipping = true)))
        assertNull(rankingProgressPercent(comments.copy(commentRequestsDone = 100)))
    }
}

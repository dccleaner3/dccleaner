package com.dccleaner.app.runtime

import com.dccleaner.app.network.COMMENT_CLEANER_DCCON_PREFIX
import com.dccleaner.app.network.COMMENT_CLEANER_USER_PREFIX
import com.dccleaner.app.network.CommentMonitorPort
import com.dccleaner.app.network.DcconRef
import com.dccleaner.app.network.MonitoredPostComment
import com.dccleaner.app.network.MonitoredWrittenPost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommentCleanerActivityTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private fun at(day: Int, hour: Int, minute: Int = 0) =
        LocalDateTime.of(2026, 11, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test fun countsTodayAndResetsOnTheNextDay() {
        var a = CommentCleanerActivity()
        a = a.deleted("광고", CommentMatch.WORD, at(22, 9), zone)
        a = a.deleted("홍보", CommentMatch.PERSON, at(22, 14, 2), zone)
        assertEquals(2, a.deletedToday(at(22, 23), zone))
        assertEquals(at(22, 14, 2), a.lastDeletedAt)
        // 자정이 지나면 0개로 보이고, 다음 날 첫 삭제는 1부터 센다.
        assertEquals(0, a.deletedToday(at(23, 0, 1), zone))
        a = a.deleted("또 광고", CommentMatch.DCCON, at(23, 8), zone)
        assertEquals(1, a.deletedToday(at(23, 8), zone))
    }

    @Test fun keepsTheLastFiveNewestFirstAndCutsLongText() {
        var a = CommentCleanerActivity()
        (1..7).forEach { a = a.deleted("댓글 $it", CommentMatch.WORD, at(22, 10, it), zone) }
        assertEquals(listOf("댓글 7", "댓글 6", "댓글 5", "댓글 4", "댓글 3"), a.recent.map { it.text })
        val long = a.deleted("가".repeat(40) + "\n줄", CommentMatch.WORD, at(22, 11), zone).recent.first().text
        assertEquals("가".repeat(30) + "…", long)
        assertEquals("두 줄 댓글", a.deleted("두\n  줄 댓글", CommentMatch.WORD, at(22, 11), zone).recent.first().text)
    }

    @Test fun warnsAfterThreeFailedChecksInARow() {
        var a = CommentCleanerActivity()
        a = a.checked(false).checked(false)
        assertFalse(a.failing)
        a = a.checked(false)
        assertTrue(a.failing)
        // 한 번이라도 되면 다시 센다.
        assertFalse(a.checked(true).failing)
        val stopped = a.stopped("예상 못 한 오류로 멈췄어요")
        assertEquals("예상 못 한 오류로 멈췄어요", stopped.stopReason)
        val restarted = stopped.started()
        assertNull(restarted.stopReason)
        assertEquals(0, restarted.failStreak)
        assertTrue(restarted.hasRules)
    }

    @Test fun failingNoticeShowsOnceAndClearsOnlyWhenChecksProveToWork() {
        val almost = CommentCleanerActivity().checked(false).checked(false)
        val failing = almost.checked(false)
        // 처음 못 하게 됐을 때만 띄운다. 화면을 보고 있으면 띄우지 않는다.
        assertEquals(FailingNotice.SHOW, failingNotice(almost, failing, screenShown = false, proved = false))
        assertNull(failingNotice(almost, failing, screenShown = true, proved = false))
        assertNull(failingNotice(failing, failing.checked(false), screenShown = false, proved = false))
        // 성공한 확인이라도 센 요청이 없었으면(지켜볼 글이 끝남) 그대로 둔다. 실제로 지웠거나 새로 켠 첫 확인이면 지운다.
        assertNull(failingNotice(failing, failing.checked(true), screenShown = false, proved = false))
        assertEquals(FailingNotice.CLEAR, failingNotice(failing, failing.checked(true), screenShown = false, proved = true))
        assertNull(failingNotice(failing, failing.checked(false), screenShown = false, proved = true))
    }

    @Test fun monitorKeepsTheNoticeUntilADeleteWorksAgain() {
        CommentCleanerLog.state.value = CommentCleanerActivity()
        var now = 0L
        var round = 0
        val failingAt = mutableListOf<Int>()
        val recoveredAt = mutableListOf<Int>()
        val old = MonitoredWrittenPost(1, "g", "1", "minor", "https://example.invalid/1")
        val first = MonitoredWrittenPost(2, "g", "2", "minor", "https://example.invalid/2")
        val later = MonitoredWrittenPost(3, "g", "3", "minor", "https://example.invalid/3")
        // 1: 기준 · 2~4: 삭제 실패(로그인 풀림) → 알림 · 5: 10분 지나 지켜볼 글 끝남(센 요청 없음) · 6: 새 글의 댓글을 지움 · 7: 멈춤
        val dc = object : CommentMonitorPort {
            override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost> {
                if (page == 1 && ++round > 6) throw Stop()
                if (round >= 5) now = 10 * 60_000L
                return when {
                    round == 1 -> listOf(old)
                    round < 6 -> listOf(first, old)
                    else -> listOf(later, first, old)
                }
            }
            override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost) = listOf(MonitoredPostComment("c${post.gallogNo}", "광고"))
            override suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String) = round >= 6
        }
        runBlocking {
            runCatching {
                runCommentMonitor({ CommentMonitorConfig(dc, listOf("광고"), 0, 10) }, { now },
                    onFailing = { failingAt += round }, onRecovered = { recoveredAt += round })
            }
        }
        assertEquals(listOf(4), failingAt)
        // 새로 켠 첫 확인(1)과 실제로 지운 확인(6)에서만 지운다. 글이 끝나기만 한 5에서는 남긴다.
        assertEquals(listOf(1, 6), recoveredAt)
        CommentCleanerLog.state.value = CommentCleanerActivity()
    }

    @Test fun noticeFromALostConnectionClearsWhenTheListComesBack() {
        CommentCleanerLog.state.value = CommentCleanerActivity()
        var round = 0
        val failingAt = mutableListOf<Int>()
        val recoveredAt = mutableListOf<Int>()
        // 1: 기준 · 2~4: 목록 못 받음(통신 끊김) → 알림 · 5: 다시 받음(지울 것 없음) → 지움 · 6: 멈춤
        val dc = object : CommentMonitorPort {
            override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost>? {
                if (++round > 5) throw Stop()
                return if (round in 2..4) null else listOf(MonitoredWrittenPost(1, "g", "1", "minor", "https://example.invalid/1"))
            }
            override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost) = emptyList<MonitoredPostComment>()
            override suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String) = false
        }
        runBlocking {
            runCatching {
                runCommentMonitor({ CommentMonitorConfig(dc, listOf("광고"), 0, 10) }, { 0L },
                    onFailing = { failingAt += round }, onRecovered = { recoveredAt += round })
            }
        }
        assertEquals(listOf(4), failingAt)
        assertEquals(listOf(1, 5), recoveredAt)
        CommentCleanerLog.state.value = CommentCleanerActivity()
    }

    private class Stop : CancellationException()

    @Test fun monitorRecordsWhatMatchedAndFailedDeletes() {
        CommentCleanerLog.state.value = CommentCleanerActivity()
        val old = MonitoredWrittenPost(1, "g", "1", "minor", "https://example.invalid/1")
        val new = MonitoredWrittenPost(2, "g", "2", "minor", "https://example.invalid/2")
        var round = 0
        val dc = object : CommentMonitorPort {
            override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost> {
                if (page == 1 && ++round > 3) throw Stop()
                return if (round == 1) listOf(old) else listOf(new, old)
            }
            override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost) = listOf(
                MonitoredPostComment("c1", "광고 링크"),
                MonitoredPostComment("c2", "안녕", userId = "spammer"),
                MonitoredPostComment("c3", "", dccons = listOf(DcconRef("con1"))),
                MonitoredPostComment("c4", "좋은 글"),
                MonitoredPostComment("c5", "광고 또", userId = "x")
            )
            // c5는 지우지 못한다(로그인 풀림 등).
            override suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String) = commentId != "c5"
        }
        val config = CommentMonitorConfig(dc, listOf("광고", COMMENT_CLEANER_USER_PREFIX + "spammer", COMMENT_CLEANER_DCCON_PREFIX + "con1"),
            intervalSeconds = 0, monitorMinutes = 10)
        runBlocking { runCatching { runCommentMonitor(config, { 0L }) } }
        val log = CommentCleanerLog.state.value
        assertEquals(listOf(CommentMatch.DCCON, CommentMatch.PERSON, CommentMatch.WORD), log.recent.map { it.match })
        assertEquals(3, log.deletedOnDay)
        // 2번째 확인은 다른 댓글이 지워져 실패가 아니고, 3번째 확인은 c5만 남아 또 못 지워 실패 1번이다.
        assertEquals(1, log.failStreak)
        // 취소(그만둠)는 오류로 멈춘 것이 아니다.
        assertNull(log.stopReason)
    }

    /** 확인 [checks]번을 돌린 뒤의 기록. 글 목록은 [listed]가 돌려준다(null이면 실패). */
    private fun runChecks(
        checks: Int,
        listed: (Int) -> List<MonitoredWrittenPost>?,
        comments: (round: Int) -> List<MonitoredPostComment>?,
        delete: (String) -> Boolean
    ): CommentCleanerActivity {
        CommentCleanerLog.state.value = CommentCleanerActivity()
        var round = 0
        val dc = object : CommentMonitorPort {
            override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost>? {
                if (page > 1) return emptyList()
                if (++round > checks) throw Stop()
                return listed(round)
            }
            override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost) = comments(round)
            override suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String) = delete(commentId)
        }
        runBlocking { runCatching { runCommentMonitor(CommentMonitorConfig(dc, listOf("광고"), 0, 10), { 0L }) } }
        return CommentCleanerLog.state.value
    }

    private val base = MonitoredWrittenPost(1, "g", "1", "minor", "https://example.invalid/1")
    private val watched = MonitoredWrittenPost(2, "g", "2", "minor", "https://example.invalid/2")
    /** 첫 확인은 기준 글만(지켜볼 새 글 없음), 그다음부터 새 글이 하나 있다. */
    private fun listing(round: Int) = if (round == 1) listOf(base) else listOf(watched, base)

    private val watched2 = MonitoredWrittenPost(3, "g", "3", "minor", "https://example.invalid/3")

    /** 댓글 목록 간격은 앱 전체 제한이 맡지만, 삭제 요청 사이 1초는 다른 글끼리도 지킨다(사용자 2026-11-12). */
    @Test fun deletesOnDifferentPostsStayOneSecondApart() {
        val deletedAt = mutableListOf<Long>()
        runChecks(2, { round -> if (round == 1) listOf(base) else listOf(watched, watched2, base) },
            { listOf(MonitoredPostComment("c1", "광고")) }, { deletedAt += System.nanoTime() / 1_000_000; true })
        assertEquals(2, deletedAt.size)
        assertTrue(deletedAt[1] - deletedAt[0] >= 1_000, "글이 달라도 삭제 사이 1초: ${deletedAt[1] - deletedAt[0]}ms")
    }

    /** 디시가 댓글 목록을 막아 앱 전체가 쉬는 중이면 그 회차는 묻지 않고 끝내고, 실패(로그인 풀림 안내)로 세지 않는다. */
    @Test fun blockedCommentListEndsTheRoundWithoutCountingFailures() {
        val saved = com.dccleaner.app.network.CommentListPace.shared
        val blocked = com.dccleaner.app.network.CommentListPace(gapMillis = 0, pauseMillis = 600_000)
        runBlocking { blocked.blocked() }
        com.dccleaner.app.network.CommentListPace.shared = blocked
        var asked = 0
        try {
            val log = runChecks(5, { round -> if (round == 1) listOf(base) else listOf(watched, watched2, base) },
                { asked++; null }, { true })
            assertEquals(0, log.failStreak)
            assertEquals(0, asked, "막혀 쉬는 동안에는 묻지 않아야 함")
        } finally {
            com.dccleaner.app.network.CommentListPace.shared = saved
        }
    }

    @Test fun deletedWatchedPostIsNotAFailure() {
        // 지켜보던 글을 내가 지웠다: 3번째 확인부터 목록에서 사라지고 댓글도 못 받는다. 로그인 문제가 아니다.
        val log = runChecks(6, { round -> if (round == 2) listOf(watched, base) else listOf(base) },
            { round -> if (round <= 2) emptyList() else null }, { true })
        assertEquals(0, log.failStreak)
    }

    @Test fun failsWhenListingFails() {
        assertEquals(4, runChecks(4, { null }, { emptyList() }, { true }).failStreak)
    }

    @Test fun failsWhenEveryNewDeleteFails() {
        // 로그인이 풀리면 댓글은 보여도 새로 지울 댓글이 모두 실패한다.
        var n = 0
        val log = runChecks(5, ::listing, { listOf(MonitoredPostComment("c${++n}", "광고")) }, { false })
        assertEquals(4, log.failStreak)
        assertTrue(log.failing)
    }

    @Test fun failsWhenTheSameCommentKeepsFailing() {
        // 로그인이 풀린 뒤 새 댓글은 없고 이미 못 지운 댓글만 남은 경우도 연속 실패로 센다(재검증 2026-11-22).
        val log = runChecks(5, ::listing, { listOf(MonitoredPostComment("c1", "광고")) }, { false })
        assertEquals(4, log.failStreak)
        assertTrue(log.failing)
    }

    @Test fun failsWhenEveryCommentFetchOfListedPostsFails() {
        assertEquals(4, runChecks(5, ::listing, { null }, { true }).failStreak)
    }

    @Test fun lastCheckCountsOnlyWhatWasRead() {
        // 지켜볼 글이 없거나 지켜보던 글을 내가 지웠으면(세지 않음) 목록을 읽은 것으로 확인이다.
        assertTrue(CheckTally().reallyChecked(listed = true, commentsPaused = false))
        // 디시가 댓글을 막은 동안·목록도 댓글도 못 읽은 때는 아니다.
        assertFalse(CheckTally().reallyChecked(listed = true, commentsPaused = true))
        assertFalse(CheckTally().reallyChecked(listed = false, commentsPaused = false))
        assertFalse(CheckTally().apply { fetches++ }.reallyChecked(listed = true, commentsPaused = false))
        // 갤로그만 막혔으면 댓글을 읽은 것으로 확인이다.
        assertTrue(CheckTally().apply { fetches++; fetchesOk++ }.reallyChecked(listed = false, commentsPaused = false))
    }
}

package com.dccleaner.app.runtime

import com.dccleaner.app.network.CommentMonitorPort
import com.dccleaner.app.network.MonitoredPostComment
import com.dccleaner.app.network.MonitoredWrittenPost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommentMonitorWakeTest {
    @Test fun wakeOnlyForWorkThatNeedsIt() {
        // 댓글 자동 정리만 켜져 있고 지켜볼 글이 없으면 폰을 재운다.
        assertFalse(serviceNeedsWakeLock(deleting = false, captchaShown = false, guestbookSending = false, commentWatching = false))
        assertTrue(serviceNeedsWakeLock(deleting = false, captchaShown = false, guestbookSending = false, commentWatching = true))
        // 삭제는 캡챠 창을 기다리는 동안만 재운다. 다른 일이 깨어 있어야 하면 그대로 깨운다.
        assertTrue(serviceNeedsWakeLock(deleting = true, captchaShown = false, guestbookSending = false, commentWatching = false))
        assertFalse(serviceNeedsWakeLock(deleting = true, captchaShown = true, guestbookSending = false, commentWatching = false))
        assertTrue(serviceNeedsWakeLock(deleting = true, captchaShown = true, guestbookSending = false, commentWatching = true))
        assertTrue(serviceNeedsWakeLock(deleting = false, captchaShown = false, guestbookSending = true, commentWatching = false))
    }

    private class Stop : CancellationException()

    /** 가짜 디시: 둘째 확인부터 새 글 하나가 보인다. 정해 둔 횟수만큼 확인하면 멈춘다. */
    private class FakeDc(private val rounds: Int, private val onRound: (Int) -> Unit) : CommentMonitorPort {
        private val old = MonitoredWrittenPost(1, "g", "1", "minor", "https://example.invalid/1")
        private val new = MonitoredWrittenPost(2, "g", "2", "minor", "https://example.invalid/2")
        var round = 0
        val deleted = mutableListOf<String>()

        override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost> {
            if (page == 1) {
                round++
                onRound(round)
                if (round > rounds) throw Stop()
            }
            return if (round == 1) listOf(old) else listOf(new, old)
        }

        override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost) =
            listOf(MonitoredPostComment("c1", "광고 링크"), MonitoredPostComment("c2", "좋은 글"))

        override suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String): Boolean {
            deleted += commentId
            return true
        }
    }

    @Test fun watchingEndsEvenWhenTheListKeepsFailing() {
        var now = 0L
        var calls = 0
        val old = MonitoredWrittenPost(1, "g", "1", "minor", "https://example.invalid/1")
        val new = MonitoredWrittenPost(2, "g", "2", "minor", "https://example.invalid/2")
        // 1: 기준 · 2: 새 글 → 지켜봄 · 3~: 목록 요청 실패(네트워크 끊김)인데 10분이 지나면 끝나야 한다.
        val dc = object : CommentMonitorPort {
            override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost>? {
                calls++
                if (calls >= 3) now = 10 * 60_000L
                if (calls > 4) throw Stop()
                return when (calls) { 1 -> listOf(old); 2 -> listOf(new, old); else -> null }
            }
            override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost) = emptyList<MonitoredPostComment>()
            override suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String) = false
        }
        val signals = mutableListOf<Boolean>()
        val config = CommentMonitorConfig(dc, listOf("광고"), intervalSeconds = 0, monitorMinutes = 10)
        runBlocking { runCatching { runCommentMonitor(config, { now }) { signals += it } } }
        assertEquals(listOf(true, false), signals)
    }

    @Test fun signalsWatchingOnlyWhileANewPostIsWatched() {
        var now = 0L
        // 확인 1: 기준만 잡음 · 2: 새 글 → 지켜봄 · 3: 9분 · 4: 10분 지나 끝남 · 5에서 멈춤
        val dc = FakeDc(rounds = 4) { round -> now = when (round) { 3 -> 9 * 60_000L; 4, 5 -> 10 * 60_000L; else -> 0L } }
        val signals = mutableListOf<Boolean>()
        // 간격 0초로 기다리지 않고 돈다(of()는 5초 아래로 못 내리지만 테스트는 생성자를 바로 쓴다).
        val config = CommentMonitorConfig(dc, listOf("광고"), intervalSeconds = 0, monitorMinutes = 10)
        runBlocking { runCatching { runCommentMonitor(config, { now }) { signals += it } } }
        assertEquals(5, dc.round)
        assertEquals(listOf(true, false), signals)
        assertEquals(listOf("c1"), dc.deleted)   // 차단 단어가 든 댓글만, 한 번만 지운다
    }

    @Test fun longWatchWakesOnlyForTheFirstTenMinutesButKeepsDeleting() {
        var now = 0L
        // 지켜볼 시간 600분. 확인 2: 새 글 → 깨움 · 3: 10분 지나 깨우기만 멈춤(지켜보기는 계속) · 4: 599분 · 5: 600분 끝남
        val old = MonitoredWrittenPost(1, "g", "1", "minor", "https://example.invalid/1")
        val new = MonitoredWrittenPost(2, "g", "2", "minor", "https://example.invalid/2")
        var round = 0
        val deleted = mutableListOf<String>()
        val dc = object : CommentMonitorPort {
            override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost> {
                round++
                now = when (round) { 3 -> 10 * 60_000L; 4 -> 599 * 60_000L; else -> if (round >= 5) 600 * 60_000L else 0L }
                if (round > 5) throw Stop()
                return if (round == 1) listOf(old) else listOf(new, old)
            }
            // 깨우기가 끝난 뒤(599분)에 달린 광고 댓글도 지운다.
            override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost) =
                listOf(MonitoredPostComment("c1", "광고")) + if (round >= 4) listOf(MonitoredPostComment("c3", "늦은 광고")) else emptyList()
            override suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String): Boolean {
                deleted += commentId
                return true
            }
        }
        val signals = mutableListOf<Boolean>()
        val config = CommentMonitorConfig(dc, listOf("광고"), intervalSeconds = 0, monitorMinutes = 600)
        runBlocking { runCatching { runCommentMonitor(config, { now }) { signals += it } } }
        assertEquals(listOf(true, false), signals)
        assertEquals(listOf("c1", "c3"), deleted)
        assertTrue(commentWatchNeedsWake(listOf(0L), COMMENT_WAKE_MILLIS - 1))
        assertFalse(commentWatchNeedsWake(listOf(0L), COMMENT_WAKE_MILLIS))
        assertTrue(commentWatchNeedsWake(listOf(0L, 5 * 60_000L), COMMENT_WAKE_MILLIS))
    }

    @Test fun wakeEndsAtTenMinutesEvenWhileWaitingForALongInterval() = runBlocking {
        var now = 0L
        val signals = mutableListOf<Pair<Boolean, Int>>()
        // 확인 2에서 새 글을 찾고 간격(3초)을 기다리는 동안 10분이 지나면, 다음 확인 전에 깨우기를 멈춘다.
        val dc = FakeDc(rounds = 2) { round -> if (round == 2) launch { delay(1_200L); now = COMMENT_WAKE_MILLIS } }
        withTimeout(15_000L) {
            try {
                runCommentMonitor(CommentMonitorConfig(dc, listOf("광고"), intervalSeconds = 3, monitorMinutes = 600), { now }) { signals += it to dc.round }
            } catch (_: Stop) {}
        }
        assertEquals(listOf(true to 2, false to 2), signals)
    }

    @Test fun rulesChangedWhileRunningApplyWithoutLosingTheWatchedPost() {
        // 확인 2에서 새 글을 찾고, 확인 3 동안 화면에서 "좋은"을 더한다. 다시 켜지 않으므로 지켜보던 글이 이어지고 확인 4에서 지운다.
        var keywords = listOf("광고")
        val dc = FakeDc(rounds = 4) { round -> if (round == 3) keywords = listOf("광고", "좋은") }
        runBlocking { runCatching { runCommentMonitor({ CommentMonitorConfig(dc, keywords, 0, 10) }, { 0L }) } }
        assertEquals(listOf("c1", "c2"), dc.deleted)
    }

    @Test fun shorterIntervalAppliesWhileWaiting() = runBlocking {
        // 10분 기다리는 중에 간격을 줄이면 그 10분을 다 채우지 않고 바로 다음 확인을 한다.
        var interval = 600
        val dc = FakeDc(rounds = 1) {}
        launch { delay(1_500L); interval = 0 }
        withTimeout(5_000L) {
            try { runCommentMonitor({ CommentMonitorConfig(dc, listOf("광고"), interval, 10) }, { 0L }) } catch (_: Stop) {}
        }
        assertEquals(2, dc.round)
    }
}

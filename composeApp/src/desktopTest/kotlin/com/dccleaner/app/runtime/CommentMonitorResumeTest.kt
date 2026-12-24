package com.dccleaner.app.runtime

import com.dccleaner.app.network.COMMENT_CLEANER_DCCON_PREFIX
import com.dccleaner.app.network.COMMENT_CLEANER_NICK_PREFIX
import com.dccleaner.app.network.CommentMonitorPort
import com.dccleaner.app.network.DcconRef
import com.dccleaner.app.network.MonitoredPostComment
import com.dccleaner.app.network.MonitoredWrittenPost
import com.dccleaner.app.ui.screen.KeyValueStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CommentMonitorResumeTest {
    private class Stop : CancellationException()

    private class MemoryStore : KeyValueStore {
        val values = HashMap<String, Any>()
        override fun getString(key: String, default: String) = values[key] as? String ?: default
        override fun putString(key: String, value: String) { values[key] = value }
        override fun getInt(key: String, default: Int) = values[key] as? Int ?: default
        override fun putInt(key: String, value: Int) { values[key] = value }
        override fun getBoolean(key: String, default: Boolean) = values[key] as? Boolean ?: default
        override fun putBoolean(key: String, value: Boolean) { values[key] = value }
    }

    @Test fun myOwnCommentsAreKeptExceptForDccons() {
        val rules = SplitRules(listOf("광고", COMMENT_CLEANER_NICK_PREFIX + "나", COMMENT_CLEANER_DCCON_PREFIX + "con1"))
        val mine = MonitoredPostComment("1", "광고 아님", userId = "Me1", nick = "나")
        assertNull(rules.match(mine, myUserId = "me1"))                                  // 단어·닉에 걸려도 내 댓글은 남김
        assertEquals(CommentMatch.DCCON, rules.match(mine.copy(dccons = listOf(DcconRef("con1"))), "me1"))
        assertEquals(CommentMatch.WORD, rules.match(mine.copy(userId = "other"), "me1")) // 남의 댓글은 그대로
        assertEquals(CommentMatch.WORD, rules.match(mine.copy(userId = "", ip = "1.2"), "me1")) // 유동은 구분 못 함
        assertEquals(CommentMatch.WORD, rules.match(mine, myUserId = ""))                 // 로그인 아이디를 모르면 예전처럼
    }

    @Test fun aLookaroundLineSavedByAnOlderVersionDoesNotDropTheOtherPatterns() {
        // 예전 판(자바 정규식)에서 저장된 앞뒤 확인 줄은 RE2로 못 읽어 그 줄만 빠지고, 다른 정규식 줄은 계속 지킨다.
        val rules = SplitRules(listOf("정규식:광고(?=\\d)", "정규식:홍보\\d+"))
        assertEquals(CommentMatch.WORD, rules.match(MonitoredPostComment("1", "홍보12")))
        assertNull(rules.match(MonitoredPostComment("1", "광고1")))
    }

    @Test fun resumesOnlyWithinTheWatchWindow() {
        val window = 10 * 60_000L
        assertEquals(SeenPost(5, 0), resumable(SeenPost(5, 0), wallNow = 9 * 60_000L, windowMillis = window))
        assertNull(resumable(SeenPost(5, 0), wallNow = window, windowMillis = window))
        assertNull(resumable(SeenPost(5, 10_000), wallNow = 0, windowMillis = window)) // 시계가 거꾸로 가면 새로
        assertNull(resumable(SeenPost(0, 0), wallNow = 1, windowMillis = window))      // 기준 글이 없으면 새로
        assertNull(resumable(null, 0, window))
    }

    @Test fun resumedPostsKeepTheirOriginalWatchStart() {
        val seen = SeenPost(latestNo = 5, atMillis = 100, watched = mapOf(4L to 30L))
        assertEquals(500L, resumedSince(6, seen, wallNow = 500))  // 꺼진 사이에 쓴 글은 지금부터
        assertEquals(40L, resumedSince(7, seen.copy(watched = mapOf(7L to 40L)), wallNow = 500)) // 기준을 못 올린 채 지켜보던 글
        assertEquals(30L, resumedSince(4, seen, wallNow = 500))   // 지켜보던 글은 원래 시작 시각
        assertNull(resumedSince(3, seen, wallNow = 500))          // 이미 다 지켜본 글은 다시 안 봄
    }

    @Test fun checkpointIsPerAccount() {
        val store = MemoryStore()
        val checkpoint = storedCommentCheckpoint(store)
        checkpoint.save("Me1", SeenPost(42, 1_000))
        assertEquals(SeenPost(42, 1_000), checkpoint.load("me1"))
        checkpoint.save("Me1", SeenPost(42, 1_000, mapOf(40L to 900L, 41L to 950L)))
        assertEquals(SeenPost(42, 1_000, mapOf(40L to 900L, 41L to 950L)), checkpoint.load("me1"))
        assertNull(checkpoint.load("other"))
        store.putString("last_seen_post", "깨진 값")
        assertNull(checkpoint.load("me1"))
    }

    /** 가짜 디시: 글 1(예전)과 글 2(앱이 꺼진 사이에 씀)가 처음부터 보인다. [rounds]번 확인하면 멈춘다. */
    private class FakeDc(private val rounds: Int, private val listOk: Boolean = true, private val empty: Boolean = false) : CommentMonitorPort {
        val old = MonitoredWrittenPost(1, "g", "1", "minor", "https://example.invalid/1")
        val new = MonitoredWrittenPost(2, "g", "2", "minor", "https://example.invalid/2")
        var round = 0
        val deleted = mutableListOf<String>()
        override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost>? {
            if (page == 1 && ++round > rounds) throw Stop()
            return if (!listOk) null else if (empty) emptyList() else listOf(new, old)
        }
        override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost) =
            if (post == new) listOf(MonitoredPostComment("c1", "광고 링크")) else emptyList()
        override suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String): Boolean {
            deleted += commentId
            return true
        }
    }

    private fun run(dc: FakeDc, checkpoint: CommentMonitorCheckpoint?, wallNow: Long, onFailing: () -> Unit = {}) = runBlocking {
        runCatching {
            runCommentMonitor({ CommentMonitorConfig(dc, listOf("광고"), 0, 10, myUserId = "me1") }, { 0L },
                checkpoint = checkpoint, onFailing = onFailing, wallMillis = { wallNow })
        }
    }

    @Test fun postWrittenWhileOffIsWatchedWhenRestartedInTime() {
        val checkpoint = storedCommentCheckpoint(MemoryStore()).apply { save("me1", SeenPost(1, 0)) }
        val dc = FakeDc(rounds = 1)
        run(dc, checkpoint, wallNow = 5 * 60_000L)
        assertEquals(listOf("c1"), dc.deleted)
        // 글 2를 지켜보기 시작한 시각을 남긴다(지켜보다 꺼져도 다시 켜면 남은 시간만 이어 본다).
        assertEquals(SeenPost(2, 5 * 60_000L, mapOf(2L to 5 * 60_000L)), checkpoint.load("me1"))
    }

    @Test fun watchTimeDoesNotRestartWhenResumed() {
        // 글 2를 0분부터 지켜보다 9분에 꺼지고 10.5분에 켜짐: 감시 시간(10분)이 지났으니 다시 보지 않는다.
        val expired = FakeDc(rounds = 1)
        run(expired, storedCommentCheckpoint(MemoryStore()).apply { save("me1", SeenPost(2, 9 * 60_000L, mapOf(2L to 0L))) },
            wallNow = 10 * 60_000L + 30_000L)
        assertEquals(emptyList(), expired.deleted)
        // 5분부터 지켜봤으면 아직 남아 이어서 본다.
        val left = FakeDc(rounds = 1)
        run(left, storedCommentCheckpoint(MemoryStore()).apply { save("me1", SeenPost(2, 9 * 60_000L, mapOf(2L to 5 * 60_000L))) },
            wallNow = 10 * 60_000L + 30_000L)
        assertEquals(listOf("c1"), left.deleted)
    }

    @Test fun emptyFirstPageDoesNotSetABaseline() {
        val store = MemoryStore()
        run(FakeDc(rounds = 2, empty = true), storedCommentCheckpoint(store), wallNow = 0)
        assertNull(store.values["last_seen_post"])   // 0을 기준으로 남기면 다시 켤 때 옛 글 전부를 새 글로 본다
    }

    /** 첫 [emptyChecks]번은 빈 목록, 그 뒤엔 첫 글 하나. 그 글의 광고 댓글을 지웠는지 돌려준다. */
    private fun firstPostWatched(emptyChecks: Int, noPosts: Boolean): Boolean {
        var round = 0
        val post = MonitoredWrittenPost(1, "g", "1", "minor", "https://example.invalid/1")
        val deleted = mutableListOf<String>()
        val dc = object : CommentMonitorPort {
            override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost> {
                if (page == 1 && ++round > emptyChecks + 1) throw Stop()
                return if (round <= emptyChecks) emptyList() else listOf(post)
            }
            override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost) = listOf(MonitoredPostComment("c1", "광고"))
            override suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String) = deleted.add(commentId)
        }
        runBlocking { runCatching { runCommentMonitor({ CommentMonitorConfig(dc, listOf("광고"), 0, 10, myUserId = "me1", noPosts = noPosts) }, { 0L }) } }
        return deleted == listOf("c1")
    }

    @Test fun firstPostIsWatchedWhenTheGallogStartsEmpty() {
        // 글이 없는 계정(로그인 때 글 0개): 첫 확인은 빈 목록, 둘째 확인에 첫 글이 보이면 그 글을 지켜본다.
        assertEquals(true, firstPostWatched(emptyChecks = 1, noPosts = true))
    }

    @Test fun anAccountWithPostsWaitsOutOneEmptyList() {
        // 글이 있거나 글 수를 모르는 계정: 빈 목록 한 번은 기준으로 쓰지 않아 다음에 보인 글은 켜기 전 글로 본다.
        assertEquals(false, firstPostWatched(emptyChecks = 1, noPosts = false))
        // 빈 목록이 연달아 오면 정말 빈 갤로그로 보고 그다음 첫 글을 지켜본다.
        assertEquals(true, firstPostWatched(emptyChecks = 2, noPosts = false))
    }

    @Test fun oneEmptyListRightAfterTurningOnIsNotABaseline() {
        // 켠 직후 디시가 한 번 빈 목록을 주고, 다음 확인에 켜기 전 글 둘이 보인다: 그 글들은 지켜보지 않는다.
        var round = 0
        val old = listOf(2L, 1L).map { MonitoredWrittenPost(it, "g", "$it", "minor", "https://example.invalid/$it") }
        val deleted = mutableListOf<String>()
        val dc = object : CommentMonitorPort {
            override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost> {
                if (page == 1 && ++round > 2) throw Stop()
                return if (round == 1) emptyList() else old
            }
            override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost) = listOf(MonitoredPostComment("c${post.gallogNo}", "광고"))
            override suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String) = deleted.add(commentId)
        }
        runBlocking { runCatching { runCommentMonitor({ CommentMonitorConfig(dc, listOf("광고"), 0, 10, myUserId = "me1") }, { 0L }) } }
        assertEquals(emptyList(), deleted)
    }

    /** 글 0개로 켠 뒤 쓴 글 둘(1쪽 g2, 2쪽 g1). 2쪽을 [failing]번 못 받는다. 확인은 1분마다, 지켜보기는 3분. 회차마다 지켜본 글. */
    private fun watchedPerRound(failing: Int, rounds: Int, secondPage: List<MonitoredWrittenPost>): List<Set<Long>> {
        var round = 0; var failed = 0; var clock = 0L
        val newer = MonitoredWrittenPost(2, "g", "2", "G", "https://example.invalid/2")
        val seen = mutableListOf<MutableSet<Long>>()
        val dc = object : CommentMonitorPort {
            override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost>? {
                if (page == 1) { if (++round > rounds + 1) throw Stop(); clock = round * 60_000L; seen += mutableSetOf<Long>() }
                return when { round == 1 -> emptyList(); page == 1 -> listOf(newer)
                    page == 2 && failed++ < failing -> null; page == 2 -> secondPage; else -> emptyList() }
            }
            override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost) = emptyList<MonitoredPostComment>().also { seen.last() += post.gallogNo }
            override suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String) = false
        }
        runBlocking { runCatching { runCommentMonitor({ CommentMonitorConfig(dc, listOf("광고"), 0, 3, myUserId = "me1", noPosts = true) }, { clock }) } }
        return seen.drop(1)
    }

    @Test fun aPostWhoseWatchEndedIsNotWatchedAgain() {
        val once = listOf(setOf(2L), setOf(2L), setOf(2L), emptySet(), emptySet(), emptySet())
        // 옛 글이 하나도 없어 끝을 넘은 쪽까지 읽어도, 2쪽을 계속 못 받아도 끝난 글은 되살아나지 않는다.
        assertEquals(once, watchedPerRound(failing = 0, rounds = 6, secondPage = emptyList()))
        assertEquals(once, watchedPerRound(failing = 99, rounds = 6, secondPage = emptyList()))
    }

    @Test fun postsOnAPageThatFailedAreFoundNextTime() {
        val older = MonitoredWrittenPost(1, "g", "1", "G", "https://example.invalid/1")
        assertEquals(listOf(setOf(2L), setOf(1L, 2L)), watchedPerRound(failing = 1, rounds = 2, secondPage = listOf(older)))
    }

    @Test fun unexpectedErrorStopsOnlyTheMonitorAndCancellationStillPropagates() {
        val broken = object : CommentMonitorPort {
            override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost> = error("깨진 응답")
            override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost) = emptyList<MonitoredPostComment>()
            override suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String) = false
        }
        // 던지지 않고 끝나야 안드로이드 서비스(같이 도는 삭제·방명록)가 꺼지지 않는다.
        runBlocking { runCommentMonitor({ CommentMonitorConfig(broken, listOf("광고"), 0, 10) }, { 0L }) }
        assertEquals("예상 못 한 오류로 멈췄어요", CommentCleanerLog.state.value.stopReason)
        val cancelled = runBlocking { runCatching { runCommentMonitor({ CommentMonitorConfig(FakeDc(rounds = 0), listOf("광고"), 0, 10) }, { 0L }) } }
        kotlin.test.assertIs<Stop>(cancelled.exceptionOrNull())
    }

    @Test fun newPostScanStopsAtFivePages() {
        // 다시 켰는데 기록보다 새 글이 끝없이 이어지는 목록: 5쪽까지만 넘긴다.
        val pages = mutableListOf<Int>()
        val dc = object : CommentMonitorPort {
            var round = 0
            override suspend fun getRecentWrittenPosts(page: Int): List<MonitoredWrittenPost> {
                if (page == 1 && ++round > 1) throw Stop()
                pages += page
                val no = 1_000L - page
                return listOf(MonitoredWrittenPost(no, "g", "$no", "minor", "https://example.invalid/$no"))
            }
            override suspend fun getMonitoredPostComments(post: MonitoredWrittenPost) = emptyList<MonitoredPostComment>()
            override suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String) = false
        }
        val checkpoint = storedCommentCheckpoint(MemoryStore()).apply { save("me1", SeenPost(1, 0)) }
        runBlocking { runCatching { runCommentMonitor({ CommentMonitorConfig(dc, listOf("광고"), 0, 10, myUserId = "me1") }, { 0L },
            checkpoint = checkpoint, wallMillis = { 1L }) } }
        assertEquals(listOf(1, 2, 3, 4, 5), pages)
    }

    @Test fun postWrittenWhileOffIsIgnoredAfterTheWindowOrWithoutCheckpoint() {
        val late = FakeDc(rounds = 1)
        val checkpoint = storedCommentCheckpoint(MemoryStore()).apply { save("me1", SeenPost(1, 0)) }
        run(late, checkpoint, wallNow = 11 * 60_000L)
        assertEquals(emptyList(), late.deleted)
        assertEquals(SeenPost(2, 11 * 60_000L), checkpoint.load("me1"))   // 지금부터 새로: 가장 새 글이 기준

        val none = FakeDc(rounds = 1)
        run(none, checkpoint = null, wallNow = 0)
        assertEquals(emptyList(), none.deleted)
    }

    @Test fun failingAlertIsSentOnceWhenChecksStartFailing() {
        var alerts = 0
        // 목록 요청이 5번 연달아 실패: 3번째에 처음 "지우지 못하고 있어요"가 되고, 그 뒤로는 다시 알리지 않는다.
        run(FakeDc(rounds = 5, listOk = false), checkpoint = null, wallNow = 0) { alerts++ }
        assertEquals(1, alerts)
    }

    @Test fun noFailingAlertWhileTheScreenIsOpen() {
        var alerts = 0
        ScreenInView.screens = setOf(NoticeScreen.COMMENT_CLEANER)
        ScreenInView.foreground = true
        try {
            run(FakeDc(rounds = 4, listOk = false), checkpoint = null, wallNow = 0) { alerts++ }
        } finally {
            ScreenInView.foreground = false
            ScreenInView.screens = emptySet()
        }
        assertEquals(0, alerts)
    }
}

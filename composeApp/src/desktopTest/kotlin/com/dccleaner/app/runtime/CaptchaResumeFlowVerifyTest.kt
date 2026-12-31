package com.dccleaner.app.runtime

import com.dccleaner.app.model.CaptchaWaitAllowance
import com.dccleaner.app.model.CollectedPost
import com.dccleaner.app.model.DeleteItemCounts
import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.PostDetails
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.network.CleanerPort
import com.dccleaner.app.ui.cleaner.MethodSpeedBase
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 4단계 실행 검증: 캡챠 자동 재개(돌아올 때·보는 중 10초)와 3줄 속도 배수의 기준 속도(캡챠 대기 한 번당 2분까지).
 * 디시 요청만 가짜로 두고 실제 엔진(컨트롤러)을 돌린다. 시간은 엔진이 System.currentTimeMillis()를 쓰므로
 * 속도 검증은 엔진의 시작 시각·캡챠 대기 시작 시각을 리플렉션으로 과거로 옮겨 "오래 기다린 것"을 만든다.
 */
class CaptchaResumeFlowVerifyTest {
    /**
     * [captchaPost]를 처음 지우려는 순간부터 [script]의 답을 차례로 돌려준다(다 쓰면 지워짐). 그동안(캡챠가 막는 동안)
     * 다른 대상을 지우려 하면 캡챠로 답하고 [touchedWhileBlocked]에 적는다.
     */
    private class Dc(nos: List<String>, private val comment: Boolean, private val captchaPost: String, script: List<DeleteResult>) : CleanerPort {
        private val live = nos.toMutableSet()
        private val all = nos.sorted()
        private val script = ArrayDeque(script)
        @Volatile private var triggered = false
        val calls = CopyOnWriteArrayList<Pair<String, String>>() // 번호 to "delete"|"once"
        val successes = CopyOnWriteArrayList<String>()
        val touchedWhileBlocked = CopyOnWriteArrayList<String>()
        private val queue = ArrayDeque<String>()
        private val type get() = if (comment) "comment" else "posting"

        private fun answer(no: String, kind: String): DeleteResult = synchronized(this) {
            calls += no to kind
            if (no == captchaPost) triggered = true
            if (triggered && script.isNotEmpty()) {
                if (no != captchaPost) { touchedWhileBlocked += no; return DeleteResult.Error("captcha required") }
                return script.removeFirst()
            }
            live.remove(no)
            successes += no
            DeleteResult.Success(emptyMap())
        }

        override suspend fun deletePost(postNo: String, postType: String, solveCaptcha: Boolean, deleteQuestionPosts: Boolean) =
            answer(postNo, "delete")
        /** 다시 지워 보기 한 번이 걸리는 시간(느린 네트워크·느린 기계). 그동안 앱을 떠났다 돌아오는 경우를 만든다. */
        @Volatile var onceMillis = 0L
        override suspend fun deletePostOnce(postNo: String, postType: String, deleteQuestionPosts: Boolean): DeleteResult {
            val result = answer(postNo, "once")
            if (onceMillis > 0) delay(onceMillis)
            return result
        }

        override suspend fun getPageCount(gno: String, postType: String) = 1
        override suspend fun getPostList(gno: String, postType: String, page: Int, cachePostData: Boolean): PostListResult {
            val shown = if (page > 1 || postType != type) emptyList() else synchronized(this) { all.filter { it in live } }
            return PostListResult.Success(shown, true, shown.size, shown.map { CollectedPost(it, urlOf(it)) })
        }
        override suspend fun getPostDetails(postUrl: String): PostDetails? = PostDetails(0, 0, 0)
        override suspend fun getPostWriterUid(postUrl: String): String? = "tester"
        override suspend fun recordCleanerRunGuestbookLog(deletedPosts: Int, deletedComments: Int, onProgress: (String) -> Unit) = true
        @Synchronized override fun getPostListSize() = queue.size
        @Synchronized override fun getFirstPost() = queue.firstOrNull()
        @Synchronized override fun removeFirstPost() { queue.removeFirstOrNull() }
        @Synchronized override fun clearPostData() = queue.clear()
        override fun exportCollectedPosts(postNumbers: List<String>) = postNumbers.map { CollectedPost(it, urlOf(it)) }
        @Synchronized override fun importCollectedPosts(posts: List<CollectedPost>) { queue.clear(); posts.forEach { queue.addLast(it.postNo) } }
        private fun urlOf(no: String) = "https://gall.dcinside.com/board/view/?id=g&no=$no"
        override fun getPostUrl(postNo: String) = urlOf(postNo)
        override fun isPostDccon(postNo: String) = false
        override fun getPostText(postNo: String) = ""
        override fun getUserId() = "tester"
        override fun getPostAgeDays(postNo: String): Long? = 10
        override fun has2CaptchaKey() = false
        override fun restore2CaptchaKey(key: String) = Unit
    }

    @AfterTest fun cleanUp() {
        ScreenInView.foreground = false
    }

    private val captcha = DeleteResult.Error("captcha required")
    private val refused = DeleteResult.Error("""{"result":"fail","msg":"삭제할 수 없는 글입니다."}""")
    private fun nos(n: Int) = (1..n).map { it.toString().padStart(2, '0') }

    private fun controllerFor(dc: Dc) = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate).also { it.setCleaner(dc) }

    private fun DccleanerTaskController.start(comment: Boolean, newest: Boolean) = startDeletion(
        listOf("g"), if (comment) "comment" else "posting", mapOf("g" to "갤"), recordGuestbookLog = false, deleteNewestFirst = newest
    )

    /** 캡챠 창이 뜨고 엔진이 대기 고리에 들어갈 때까지(그 전에 앱으로 돌아오면 "돌아옴"으로 안 보인다). */
    private suspend fun awaitCaptcha(c: DccleanerTaskController) = withTimeout(10_000) {
        while (!c.showCaptchaDialog.value || !c.captchaWait().let { w -> synchronized(w) { w.waiting } }) delay(2)
    }

    private fun DccleanerTaskController.captchaWait(): CaptchaWaitAllowance = engine().let { e ->
        e.javaClass.getDeclaredField("methodSpeedCaptchaWait").apply { isAccessible = true }.get(e) as CaptchaWaitAllowance
    }
    private suspend fun awaitFinished(c: DccleanerTaskController) = withTimeout(30_000) { delay(20); while (c.isDeleting.value) delay(5) }

    /** 앱을 떠났다 돌아온다. 돌아온 순간 한 번 다시 지워 보는지 호출 수로 확인한다. */
    private suspend fun returnToApp(dc: Dc) {
        val before = dc.calls.size
        ScreenInView.foreground = true
        withTimeout(5_000) { while (dc.calls.size == before) delay(2) }
        delay(30)
        ScreenInView.foreground = false
        delay(10)
    }

    private fun DccleanerTaskController.engine(): DccleanerExecutionEngine =
        javaClass.getDeclaredField("engine").apply { isAccessible = true }.get(this) as DccleanerExecutionEngine

    /** 엔진의 이번 단계 시작을 [runMillis], 지금 캡챠 대기 시작을 [waitMillis]만큼 과거로 옮긴다(가상 시간). */
    private fun DccleanerTaskController.backdate(runMillis: Long, waitMillis: Long) {
        val engine = engine()
        val started = engine.javaClass.getDeclaredField("deletionSpeedStartedAt").apply { isAccessible = true }
        started.setLong(engine, started.getLong(engine) - runMillis)
        val wait = captchaWait()
        synchronized(wait) {
            assertTrue(wait.waiting, "캡챠 대기 중이 아님")
            val at = wait.javaClass.getDeclaredField("startedAt").apply { isAccessible = true }
            at.set(wait, (at.get(wait) as Long) - waitMillis)
        }
    }

    // ── 1. 캡챠 자동 재개 ──

    @Test fun captchaThreeTimesThenSolvedResumesByItselfInEveryOrderAndType() = runBlocking {
        for (comment in listOf(false, true)) for (newest in listOf(false, true)) {
            val case = "comment=$comment newest=$newest"
            ScreenInView.foreground = false
            val dc = Dc(nos(5), comment, captchaPost = "03", script = listOf(captcha, captcha, captcha))
            val c = controllerFor(dc)
            try {
                assertTrue(c.start(comment, newest), case)
                awaitCaptcha(c)
                val doneBefore = dc.successes.toList()
                // 아직 막혀 있다: 돌아올 때마다 같은 대상만 한 번 다시 지워 보고, 창·상태는 그대로, 아무것도 더 지우지 않는다.
                repeat(2) {
                    returnToApp(dc)
                    assertTrue(c.showCaptchaDialog.value, case)
                    assertEquals(doneBefore, dc.successes.toList(), "막힌 동안 지움: $case")
                    assertEquals(0, c.itemCounts.value.failed, case)
                }
                // 갤로그에서 풀었다: 다음 돌아옴에서 지워지고 버튼 없이 끝까지 이어 간다.
                returnToApp(dc)
                awaitFinished(c)
                assertTrue(c.isCompleted.value, "${c.deleteLog.value} $case")
                assertFalse(c.showCaptchaDialog.value, case)
                assertEquals(emptyList(), dc.touchedWhileBlocked.toList(), "막힌 동안 다른 대상을 지우려 함: $case")
                assertEquals(nos(5), dc.successes.sorted(), "빠지거나 두 번 지움: $case")
                val third = dc.calls.filter { it.first == "03" }
                assertEquals(listOf("03" to "delete", "03" to "once", "03" to "once", "03" to "once"), third, case)
                assertEquals(DeleteItemCounts(deleted = 5, skipped = 0, failed = 0), c.runResult.value?.counts, case)
            } finally { c.close() }
        }
    }

    /** 다시 지워 보는 도중에 앱을 떠났다 곧바로 돌아와도 그 돌아옴을 놓치지 않는다(전에는 10초 주기까지 기다렸다). */
    @Test fun returningWhileARecheckIsStillRunningIsNotMissed() = runBlocking {
        ScreenInView.foreground = false
        val dc = Dc(nos(3), comment = false, captchaPost = "02", script = listOf(captcha, captcha, captcha))
        dc.onceMillis = 300
        val c = controllerFor(dc)
        try {
            assertTrue(c.start(comment = false, newest = false))
            awaitCaptcha(c)
            returnToApp(dc) // 이 다시 지워 보기가 300ms 걸리는 동안 아래 돌아옴이 일어난다
            returnToApp(dc) // 놓치면 여기서 5초 안에 호출이 없어 실패한다
            assertEquals(2, dc.calls.count { it == "02" to "once" })
        } finally { c.close() }
    }

    @Test fun definiteRefusalOnRecheckIsFailedOnceAndTheRestContinuesInBothOrders() = runBlocking {
        for (newest in listOf(false, true)) {
            ScreenInView.foreground = false
            val dc = Dc(nos(4), comment = false, captchaPost = "02", script = listOf(captcha, DeleteResult.Failed, refused))
            val c = controllerFor(dc)
            try {
                assertTrue(c.start(comment = false, newest = newest))
                awaitCaptcha(c)
                returnToApp(dc) // 네트워크 끊김: 계속 기다린다
                assertTrue(c.showCaptchaDialog.value)
                assertEquals(0, c.itemCounts.value.failed)
                returnToApp(dc) // 디시가 이 글을 거절: 닫고 못 지움으로, 다음 대상으로
                awaitFinished(c)
                assertTrue(c.isCompleted.value, "newest=$newest")
                assertEquals(listOf("01", "03", "04"), dc.successes.sorted(), "newest=$newest")
                assertEquals(3, dc.calls.count { it.first == "02" }, "거절된 글을 또 지움: newest=$newest")
                val result = assertNotNull(c.runResult.value)
                assertEquals(DeleteItemCounts(deleted = 3, skipped = 1, failed = 1), result.counts, "newest=$newest")
                assertEquals(listOf("02"), result.failures.postNumbers)
            } finally { c.close() }
        }
    }

    /** 캡챠를 기다리는 중 로그인이 풀려 안 돌아오면 캡챠를 풀어도 못 이어 간다: 그 말로 멈춘다. 잠깐 풀린 것은 계속 기다린다. */
    @Test fun aLostLoginWhileWaitingForTheCaptchaStopsAndSaysSo() = runBlocking {
        val loggedOut = DeleteResult.Error("""{"result":"fail","msg":"로그인 후 이용해 주세요."}""")
        ScreenInView.foreground = false
        val gone = Dc(nos(3), comment = false, captchaPost = "02", script = listOf(captcha) + List(9) { loggedOut })
        val c = controllerFor(gone)
        try {
            assertTrue(c.start(comment = false, newest = true))
            awaitCaptcha(c)
            repeat(2) { returnToApp(gone); assertTrue(c.showCaptchaDialog.value) }
            returnToApp(gone)
            awaitFinished(c)
            assertFalse(c.showCaptchaDialog.value)
            assertFalse(c.isCompleted.value)
            assertEquals(LOGIN_LOST_STOP_MESSAGE, c.stopReason.value)
            assertEquals(listOf("03"), gone.successes.toList())
        } finally { c.close() }
        val back = Dc(nos(3), comment = false, captchaPost = "02", script = listOf(captcha, loggedOut, loggedOut, captcha, loggedOut, loggedOut))
        val c2 = controllerFor(back)
        try {
            assertTrue(c2.start(comment = false, newest = true))
            awaitCaptcha(c2)
            repeat(6) { returnToApp(back) }
            awaitFinished(c2)
            assertTrue(c2.isCompleted.value)
            assertEquals(nos(3), back.successes.sorted())
        } finally { c2.close() }
    }

    /** 캡챠마다 다른 회차 값을 낸다(화면이 "닫아 둔 캡챠"를 그 캡챠 하나에만 묶는다. 풀린 순간을 못 봐도 다음 캡챠는 다시 뜬다). */
    @Test fun eachCaptchaGetsItsOwnEpisode() = runBlocking {
        ScreenInView.foreground = false
        val first = Dc(nos(3), comment = false, captchaPost = "02", script = listOf(captcha))
        val c = controllerFor(first)
        try {
            assertEquals(0L, c.captchaEpisode.value)
            assertTrue(c.start(comment = false, newest = false))
            awaitCaptcha(c)
            val episode1 = c.captchaEpisode.value
            assertTrue(episode1 > 0L)
            returnToApp(first)
            awaitFinished(c)
            // 풀린 뒤에도 값은 남는다(화면은 새 값이 올 때만 다시 띄운다).
            assertEquals(episode1, c.captchaEpisode.value)
            val second = Dc(nos(3), comment = false, captchaPost = "03", script = listOf(captcha))
            c.setCleaner(second)
            assertTrue(c.start(comment = false, newest = false))
            awaitCaptcha(c)
            assertTrue(c.captchaEpisode.value > episode1)
            returnToApp(second)
            awaitFinished(c)
        } finally { c.close() }
    }

    /** 앱을 보고 있는 채로(돌아옴 없이) 10초 뒤 저절로 다시 지워 본다. 실제 시간으로 약 10초 걸린다. */
    @Test fun whileViewingItRechecksAfterTenSecondsWithoutAnyReturn() = runBlocking {
        ScreenInView.foreground = true
        val dc = Dc(nos(3), comment = false, captchaPost = "02", script = listOf(captcha))
        val c = controllerFor(dc)
        try {
            assertTrue(c.start(comment = false, newest = false))
            awaitCaptcha(c)
            val shownAt = System.currentTimeMillis()
            delay(8_000)
            assertEquals(1, dc.calls.count { it.first == "02" }, "10초 전에 다시 지워 봄")
            assertTrue(c.showCaptchaDialog.value)
            withTimeout(10_000) { while (c.isDeleting.value) delay(20) }
            val waited = System.currentTimeMillis() - shownAt
            assertTrue(waited in 9_500..14_000, "다시 확인까지 ${waited}ms")
            assertTrue(c.isCompleted.value)
            assertEquals(nos(3), dc.successes.sorted())
            assertEquals(listOf("02" to "delete", "02" to "once"), dc.calls.filter { it.first == "02" })
        } finally { c.close() }
    }

    // ── 2. 3줄 속도 배수의 기준 속도 ──

    /** 30개 중 [captchaAt]에서 캡챠. 그때 시작을 [runMillis], 대기를 [waitMillis] 과거로 옮긴 뒤 풀어 끝까지. 끝난 뒤 (배수용 속도, 처리 개수). */
    private suspend fun measuredRun(total: Int, captchaAt: String, runMillis: Long, waitMillis: Long,
                                    whileWaiting: suspend (DccleanerTaskController) -> Unit = {}): Pair<Int, Int> {
        ScreenInView.foreground = false
        val dc = Dc(nos(total), comment = false, captchaPost = captchaAt, script = listOf(captcha))
        val c = controllerFor(dc)
        try {
            assertTrue(c.start(comment = false, newest = false))
            awaitCaptcha(c)
            c.backdate(runMillis, waitMillis)
            whileWaiting(c)
            returnToApp(dc)
            awaitFinished(c)
            assertTrue(c.isCompleted.value)
            return c.methodSpeedPerHour.value to c.speedSampleCount.value
        } finally { c.close() }
    }

    private fun base(perHour: Int, processed: Int): Int? = MethodSpeedBase(0).run {
        update(0, perHour, processed, "posting")
        update(60_000, perHour, processed, "posting")
        this.perHour
    }

    @Test fun aThirtyMinuteCaptchaWaitCountsAsTwoMinutesAndIsFrozenWhileWaiting() = runBlocking {
        val minute = 60_000L
        // 5분 지우다 캡챠에서 30분 기다림: 배수용 시간 = 35분 - (30분 - 2분) = 7분 → 30개/7분 ≈ 257/h. 대기를 다 넣으면 약 51/h.
        val (speed, processed) = measuredRun(30, "25", runMillis = 35 * minute, waitMillis = 30 * minute) { c ->
            val frozen = c.methodSpeedPerHour.value
            delay(1_300) // 엔진의 1초 주기 갱신이 한 번 이상 돈다
            assertEquals(frozen, c.methodSpeedPerHour.value, "캡챠 대기 중에 배수용 속도가 바뀜")
            val card = c.currentDeletionSpeedPerHour.value
            assertTrue(card in 40..42, "진행 카드 속도는 대기를 다 넣는다(24개/35분≈41): $card")
        }
        assertEquals(30, processed)
        assertTrue(speed in 250..257, "배수용 속도 $speed")
        assertEquals(speed, base(speed, processed))
    }

    @Test fun aWaitUnderTwoMinutesCountsFully() = runBlocking {
        // 10분 중 캡챠 대기 90초: 2분 이하라 그대로 → 30개/10분 = 180/h.
        val (speed, processed) = measuredRun(30, "25", runMillis = 10 * 60_000L, waitMillis = 90_000L)
        assertEquals(30, processed)
        assertTrue(speed in 177..180, "배수용 속도 $speed")
        assertEquals(speed, base(speed, processed))
    }

    @Test fun slowOrTooFewSamplesFallBackToTheExpectedSpeed() = runBlocking {
        // 60분에 30개 = 30/h < 60/h: 기준으로 쓰지 않는다(null = 같은 조건의 예상 속도).
        val (slow, slowCount) = measuredRun(30, "25", runMillis = 60 * 60_000L, waitMillis = 0)
        assertTrue(slow in 29..30, "$slow")
        assertNull(base(slow, slowCount))
        // 10분에 15개 = 90/h로 빠르지만 20개 미만이라 쓰지 않는다.
        val (fewSpeed, few) = measuredRun(15, "10", runMillis = 10 * 60_000L, waitMillis = 0)
        assertEquals(15, few)
        assertTrue(fewSpeed in 88..90, "$fewSpeed")
        assertNull(base(fewSpeed, few))
    }
}

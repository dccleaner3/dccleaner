package com.dccleaner.app.proxy

import com.dccleaner.app.model.CreditLedgerEntry
import com.dccleaner.app.model.CreditPurchase
import com.dccleaner.app.model.ProxyCleanerException
import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.model.ProxyCleanerPricingTier
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.model.ProxyJobConfig
import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.platform.ProxyCleanerBackend
import com.dccleaner.app.platform.ProxyCleanerStorage
import com.dccleaner.app.ui.proxy.ProxyCleanerController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * QA(flow-b) 임시 테스트: 초고속·충전 흐름을 서버 흉내로 돌린다. 진짜 서버에는 보내지 않는다.
 * 서버 흉내는 Platform.kt 주석의 약속대로 움직인다: 끝난 작업에 답하면 그 갤러리를 대기 목록에서 지운다.
 */
class ProxyFlowTest {
    class FakeServer : ProxyCleanerBackend {
        var balance = 0L
        var ledger = emptyList<CreditLedgerEntry>()
        var job: ProxyJob? = null
        var jobReadFails = false
        var balanceReadFails = false
        var startFailure: String? = null
        val startConfigs = mutableListOf<ProxyJobConfig>()
        val answers = mutableListOf<Triple<String, String, Boolean>>()
        var answerFails = false
        /** 요청 ID → 신청. 같은 ID면 같은 신청을 돌려준다(서버 멱등). */
        val purchases = linkedMapOf<String, CreditPurchase>()
        val statuses = mutableMapOf<String, String>()
        /** 서버가 매기는 가격(원/개). */
        var wonPerItem = 1
        /** 다음 신청 응답을 잃는다(서버는 만들었다). */
        var loseNextPurchaseResponse = false

        override suspend fun ensureUserCode() = "CODE"
        override suspend fun createUserCode() = "CODE"
        override suspend fun balance(): Long { if (balanceReadFails) throw IOException("balance"); return balance }
        override suspend fun createPurchase(requestedCount: Int, requestId: String): CreditPurchase {
            val p = purchases.getOrPut(requestId) {
                CreditPurchase("p${purchases.size + 1}", requestedCount, requestedCount.toLong(), requestedCount * wonPerItem, "v",
                    expiresAtMillis = System.currentTimeMillis() + 24 * 3_600_000L).also { statuses[it.id] = "pending" }
            }
            if (loseNextPurchaseResponse) { loseNextPurchaseResponse = false; throw ProxyCleanerException("network") }
            return p.copy(expiresAtMillis = null)
        }
        override suspend fun purchaseProgress(purchaseId: String): Pair<String, Boolean>? = statuses[purchaseId]?.let { it to false }
        override suspend fun pendingPurchase(requestedCount: Int?, minRemainingMillis: Long): Pair<CreditPurchase, Boolean>? =
            purchases.values.reversed().firstOrNull {
                statuses[it.id] == "pending" && (requestedCount == null || it.requestedCount == requestedCount) &&
                    it.expiresAtMillis!! - System.currentTimeMillis() > minRemainingMillis
            }?.let { it to false }
        override suspend fun ledger() = ledger
        override suspend fun latestJob(accountId: String?): ProxyJob? { if (jobReadFails) throw IOException("job"); return job }
        override suspend fun startJob(deleteType: String, config: ProxyJobConfig, userId: String, password: String): String {
            startConfigs += config
            startFailure?.let { throw ProxyCleanerException(it) }
            return "new-job"
        }
        override suspend fun cancelJob(jobId: String) = Unit
        override suspend fun answerRestricted(jobId: String, gallery: String, delete: Boolean) {
            if (answerFails) throw IOException("answer")
            answers += Triple(jobId, gallery, delete)
            // 끝난 작업이면 서버가 그 갤러리(또는 전부)를 대기 목록에서 지운다.
            val j = job ?: return
            if (j.id == jobId && !j.isActive) {
                job = j.copy(restrictedPending = if (gallery == RESTRICTED_ALL_GALLERIES) emptyList()
                    else j.restrictedPending.filter { it.key != gallery })
            }
        }
        val pendingCount get() = statuses.values.count { it == "pending" }
        override fun logEvent(name: String, props: Map<String, String>) = Unit
    }

    object Store : ProxyCleanerStorage {
        override fun readRefreshToken(): String? = null
        override fun writeRefreshToken(token: String) = Unit
        override fun hasConsent() = true
        override fun saveConsent() = Unit
    }

    private fun job(id: String, status: String, pending: List<RestrictedGallery> = emptyList()) = ProxyJob(
        id, status, "posting", 100L, if (status == "running") null else 10L, 0, 0, 0f, 0, 0, "", 0, 0, 0L, "",
        emptyList(), false, null, restrictedPending = pending
    )

    private val g1 = RestrictedGallery("g1", "갤1", listOf("11", "12"))
    private val g2 = RestrictedGallery("g2", "갤2", listOf("21"))

    private fun restrictedConfig(numbers: List<String>) = ProxyJobConfig(
        emptyList(), false, true, false, 1, false, 1, false, 1, false, "", false, "", false, false, false, 5, emptyList(), false,
        restrictedPostNumbers = numbers
    )

    /**
     * 진행 중에 g1을 "삭제"로 답했는데 러너가 받기 전에 작업이 끝났다(서버 대기 목록에 g1이 남음).
     * 앱은 끝난 작업에서 g1을 다시 묻는다(의도). 그때 다시 "삭제"로 답하면 받아들여 글 번호를 돌려줘야 한다.
     */
    @Test
    fun answerGivenWhileRunningCanBeGivenAgainAfterTheJobEnds(): Unit = runBlocking {
        val server = FakeServer().apply { job = job("j1", "running", listOf(g1)) }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        assertEquals(listOf("g1"), c.restrictedPending.map { it.key })
        c.answerRestricted("g1", true)
        assertEquals(emptyList(), c.restrictedPending.map { it.key })
        // 러너가 받기 전에 끝났다.
        server.job = job("j1", "completed", listOf(g1))
        c.refresh()
        assertEquals(listOf("g1"), c.restrictedPending.map { it.key }, "끝난 작업에서 다시 묻는다")
        val (numbers, error) = c.answerRestricted("g1", true)
        assertEquals(null, error)
        assertEquals(emptyList(), c.restrictedPending.map { it.key }, "다시 답한 갤러리는 더 묻지 않아야 한다")
        assertEquals(listOf("11", "12"), numbers, "모두 답했으니 지울 글 번호를 돌려줘야 한다")
    }

    /** 진행 중 "삭제"로 답한 갤러리를 끝난 뒤 "건너뛰기"로 바꿨는데 보내기가 실패했다. 옛 "삭제"가 되살아나면 안 된다(리뷰 12-20). */
    @Test
    fun failedSkipAfterTheJobEndsDoesNotRevivesTheOldDelete(): Unit = runBlocking {
        val server = FakeServer().apply { job = job("j1", "running", listOf(g1, g2)) }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        c.answerRestricted("g1", true)
        server.job = job("j1", "completed", listOf(g1, g2))
        c.refresh()
        server.answerFails = true
        val (_, error) = c.answerRestricted("g1", false)
        assertTrue(error != null)
        assertEquals(listOf("g1", "g2"), c.restrictedPending.map { it.key }, "보내지 못한 갤러리는 다시 물어야 한다")
        server.answerFails = false
        val (numbers, _) = c.answerRestricted("g2", true)
        assertTrue(numbers.none { it in listOf("11", "12") }, "건너뛰려던 g1 글을 지울 번호로 돌려주면 안 된다: $numbers")
    }

    /** 진행 중 갤러리 하나에 답한 뒤 끝난 작업에서 "다시 묻지 않기"(모든 갤러리)로 답하면 모두 닫혀야 한다(리뷰 12-20). */
    @Test
    fun oneGalleryWhileRunningThenAllGalleriesAfterTheJobEndsCloses(): Unit = runBlocking {
        val server = FakeServer().apply { job = job("j1", "running", listOf(g1, g2)) }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        c.answerRestricted("g1", true)
        server.job = job("j1", "completed", listOf(g1, g2))
        c.refresh()
        val (numbers, _) = c.answerRestricted(RESTRICTED_ALL_GALLERIES, true)
        assertEquals(emptyList(), c.restrictedPending.map { it.key })
        assertTrue(numbers.containsAll(listOf("11", "12")), "g1 글도 지울 번호에 들어가야 한다: $numbers")
    }

    /** 끝난 작업의 질문은 새 작업을 시작할 수 있을 때만 띄운다. 남은 개수 0·정산 대기면 "삭제"를 눌러도 같은 창이 계속 떴다. */
    @Test
    fun restrictedQuestionWaitsUntilANewJobCanStart(): Unit = runBlocking {
        val server = FakeServer().apply { job = job("j1", "completed", listOf(g1)); balance = 0 }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        assertEquals(false, c.canAskRestricted)
        server.balance = 5
        c.refresh()
        assertEquals(true, c.canAskRestricted)
        server.job = job("j1", "cancelled", listOf(g1)).copy(consumedCount = null)
        c.refresh()
        assertEquals(false, c.canAskRestricted, "정산 대기")
        server.job = job("j1", "running", listOf(g1)); server.balance = 0
        c.refresh()
        assertEquals(true, c.canAskRestricted, "도는 작업은 잔고를 떼어 가 0으로 보인다")
    }

    /** 진행 중에 "다시 묻지 않기"(모든 갤러리)로 답했는데 러너가 받기 전에 끝났다. 끝난 뒤 어떤 답으로도 질문이 닫히는지. */
    @Test
    fun allGalleriesAnswerWhileRunningThenFinishedCanStillBeClosed(): Unit = runBlocking {
        val server = FakeServer().apply { job = job("j1", "running", listOf(g1, g2)) }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        c.answerRestricted(RESTRICTED_ALL_GALLERIES, true)
        server.job = job("j1", "completed", listOf(g1, g2))
        c.refresh()
        assertEquals(listOf("g1", "g2"), c.restrictedPending.map { it.key })
        // 끝난 뒤 "다시 묻지 않기 + 삭제"를 눌러도 닫히지 않으면 닫을 수 없는 창이 계속 뜬다.
        val (numbers, _) = c.answerRestricted(RESTRICTED_ALL_GALLERIES, true)
        assertEquals(emptyList(), c.restrictedPending.map { it.key }, "닫을 수 없는 질문 창이 계속 뜬다")
        assertEquals(listOf("11", "12", "21"), numbers)
    }

    /** 위와 같지만 "건너뛰기"로 다시 답한 경우(서버에는 보내지만 화면은?). */
    @Test
    fun skipGivenAgainAfterTheJobEndsClosesTheQuestion(): Unit = runBlocking {
        val server = FakeServer().apply { job = job("j1", "running", listOf(g1)) }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        c.answerRestricted("g1", false)
        server.job = job("j1", "completed", listOf(g1))
        c.refresh()
        assertEquals(listOf("g1"), c.restrictedPending.map { it.key })
        c.answerRestricted("g1", false)
        // 서버는 지웠지만 화면의 작업 행은 새로 읽기 전까지 g1을 갖고 있다. 답을 기억해 다시 묻지 않아야 한다.
        assertEquals(emptyList(), c.restrictedPending.map { it.key }, "건너뛴 갤러리를 곧바로 다시 묻는다")
    }

    /**
     * 끝난 작업: g1 "삭제", g2에서 "모든 갤러리 건너뛰기". 그 글로 새 작업을 시작하지 못하면(retryRestrictedAnswers)
     * 삭제 답만 지워 g1을 다시 물어야 한다(주석: "삭제하기로 한 글로 새 작업을 시작하지 못했을 때 삭제 답을 지워 다시 묻는다").
     */
    @Test
    fun deleteThenSkipAllThenFailedStartAsksAgain(): Unit = runBlocking {
        val server = FakeServer().apply { job = job("j1", "completed", listOf(g1, g2)) }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        assertEquals(emptyList<String>() to null, c.answerRestricted("g1", true))
        val (numbers, _) = c.answerRestricted(RESTRICTED_ALL_GALLERIES, false)
        assertEquals(listOf("11", "12"), numbers)
        // 화면은 이 번호로 시작하다 실패해 retryRestrictedAnswers를 부른다.
        server.startFailure = "job_rate_limit"
        val err = c.start("posting", restrictedConfig(numbers), "a", "pw")
        assertTrue(err != null)
        c.retryRestrictedAnswers()
        assertEquals(listOf("g1"), c.restrictedPending.map { it.key }, "지우기로 한 g1을 다시 물어야 하는데 질문이 사라졌다")
    }

    /** 끝난 작업의 삭제분으로 새 작업을 시작했는데 시작 뒤 작업 읽기만 실패: 원래 작업에 삭제 답이 가야 한다. */
    @Test
    fun deleteAnswersReachTheOldJobEvenIfTheFollowUpReadFails(): Unit = runBlocking {
        val server = FakeServer().apply { job = job("j1", "completed", listOf(g1)); balance = 100 }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        val (numbers, _) = c.answerRestricted("g1", true)
        server.jobReadFails = true
        assertEquals(null, c.start("posting", restrictedConfig(numbers), "a", "pw"))
        assertTrue(Triple("j1", "g1", true) in server.answers, "시작 뒤 읽기 실패로 원래 작업에 삭제 답을 보내지 않았다: ${server.answers}")
    }

    /** 시작 응답을 잃었고 도는 작업도 못 찾음 → 다시 시작: 두 번 다 서버에 시작 요청이 간다(서버의 job_already_active에 맡김). */
    @Test
    fun startNetworkFailureThenRetryRecoversTheServerJob(): Unit = runBlocking {
        val server = FakeServer().apply { balance = 100; startFailure = "network" }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        val config = restrictedConfig(emptyList()).copy(galleries = listOf("g"))
        assertTrue(c.start("posting", config, "a", "pw") != null)
        // 실제로는 서버가 받았다: 다시 누르면 서버가 job_already_active, 앱은 그 작업을 찾아 보여 준다.
        server.startFailure = "job_already_active"
        server.job = job("server-job", "running")
        assertEquals(null, c.start("posting", config, "a", "pw"))
        assertEquals("server-job", c.job?.id)
        assertTrue(c.hasActiveJob && c.showProgress)
    }

    /** 앱을 끈 사이 작업이 끝났다: 다시 켜면 결과·말머리 질문이 이어지고, 진행 창은 자동으로 열지 않는다. */
    @Test
    fun jobFinishedWhileAppClosedIsShownOnRestart(): Unit = runBlocking {
        val server = FakeServer().apply { job = job("j1", "completed", listOf(g1)); balance = 90 }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        assertTrue(!c.hasActiveJob && !c.jobBusy)
        assertEquals(listOf("g1"), c.restrictedPending.map { it.key })
        assertEquals(90L, c.balance)
    }

    /** 폴링 중 읽기 실패 두 번 → 오류 표시 → 다시 읽히면 표시가 풀리고 끝난 작업에서 멈춘다. */
    @Test
    fun pollingSurvivesReadErrors(): Unit = runBlocking {
        val server = FakeServer().apply { job = job("j1", "running") }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        server.jobReadFails = true
        val poll = launch { c.pollActiveJob() }
        while (!c.syncFailed) delay(100)
        server.jobReadFails = false
        server.job = job("j1", "completed")
        server.balance = 7
        withTimeout(10_000) { poll.join() }
        assertTrue(!c.syncFailed && !c.hasActiveJob)
        assertEquals(7L, c.balance)
    }

    /** 계정 A 작업이 도는 중 계정 B로 바꿨고 B 새로고침이 실패: A 작업을 B 작업으로 보지 않는다. B를 읽으면 바뀐다. */
    @Test
    fun switchingAccountsWhileAJobRuns(): Unit = runBlocking {
        val server = FakeServer().apply { job = job("jA", "running", listOf(g1)) }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        assertTrue(c.hasActiveJob && c.runOnServer)
        c.accountId = "b"
        server.balanceReadFails = true
        c.refresh()
        assertTrue(!c.hasActiveJob && !c.jobBusy && !c.runOnServer && !c.jobForCurrentAccount)
        server.balanceReadFails = false
        server.job = null
        c.refresh()
        assertTrue(c.jobForCurrentAccount && c.job == null)
        assertEquals(emptyList(), c.restrictedPending)
    }

    /** 잔고를 다 써서 멈춤(완료): 폴링이 끝나고 잔고 0, 초고속으로 시작할 수 없다(충전 또는 일반으로). */
    @Test
    fun balanceRunsOut(): Unit = runBlocking {
        val server = FakeServer().apply { job = job("j1", "running"); balance = 0 }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        assertTrue(c.runOnServer)
        server.job = job("j1", "completed").copy(statusMessage = com.dccleaner.app.model.PROXY_BALANCE_EXHAUSTED_MESSAGE)
        withTimeout(10_000) { c.pollActiveJob() }
        assertTrue(c.job!!.stoppedByBalance && !c.runOnServer && !c.jobBusy)
    }

    /** 중단 → 정산 대기 → 정산 끝: 폴링이 끝나고 잔고가 새로 읽힌다. */
    @Test
    fun cancelThenSettlementEndsPolling(): Unit = runBlocking {
        val server = FakeServer().apply { job = job("j1", "running"); balance = 0 }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        server.job = job("j1", "cancelled").copy(consumedCount = null)
        c.cancel()
        assertTrue(c.jobSettling && c.jobBusy)
        server.job = job("j1", "cancelled").copy(consumedCount = 40L)
        server.balance = 60
        withTimeout(10_000) { c.pollActiveJob() }
        assertTrue(!c.jobBusy)
        assertEquals(60L, c.balance)
    }

    /**
     * 충전: 응답을 잃은 신청(서버는 만듦) → 새로고침이 그 신청을 되살림 → 같은 개수로 다시 충전.
     * 앱의 가격 파일이 서버 가격과 다르면(앱을 켜 둔 채 가격이 바뀜) 되살린 신청을 "이어 쓸 수 없음"으로 보고 새 신청을 만든다.
     * 서버에 같은 개수의 대기 신청이 둘 생기면 운영자 폰 자동 충전이 멈춘다(SupabaseProxyBackendCore.kt:103 주석).
     */
    @Test
    fun lostPurchaseResponseThenRefreshThenRetryDoesNotDuplicate(): Unit = runBlocking {
        val server = FakeServer().apply { wonPerItem = 2; loseNextPurchaseResponse = true }
        val oldPrice = ProxyCleanerPricing(1.0, 0, 3.0, listOf(ProxyCleanerPricingTier(1, null, 1.0)), "")
        val newPrice = ProxyCleanerPricing(2.0, 0, 3.0, listOf(ProxyCleanerPricingTier(1, null, 1.0)), "")
        val c = ProxyCleanerController(server, Store) { newPrice }.apply { pricing = oldPrice; accountId = "a" }
        c.refresh()
        assertEquals(null, c.createPurchase(5_000).first)
        c.refresh()
        assertEquals("p1", c.purchase?.id, "새로고침이 서버의 대기 신청을 되살린다")
        val (again, _) = c.createPurchase(5_000)
        assertEquals(1, server.pendingCount, "같은 개수의 대기 신청이 둘 생겼다: ${server.purchases.values.map { it.id to it.amountWon }} → 이번에 ${again?.id}")
    }

    /** 같은 상황에서 가격이 같으면 되살린 신청을 이어 쓴다(대조군). */
    @Test
    fun lostPurchaseResponseThenRefreshThenRetrySamePriceReuses(): Unit = runBlocking {
        val server = FakeServer().apply { wonPerItem = 1; loseNextPurchaseResponse = true }
        val price = ProxyCleanerPricing(1.0, 0, 3.0, listOf(ProxyCleanerPricingTier(1, null, 1.0)), "")
        val c = ProxyCleanerController(server, Store) { price }.apply { pricing = price; accountId = "a" }
        c.refresh()
        assertEquals(null, c.createPurchase(5_000).first)
        c.refresh()
        assertEquals("p1", c.createPurchase(5_000).first?.id)
        assertEquals(1, server.pendingCount)
    }

    /** 응답을 잃고(새로고침 없이) 앱을 다시 켠 뒤 같은 개수로 충전: 서버 대기 신청을 이어 쓴다. */
    @Test
    fun lostPurchaseResponseThenRestartReuses(): Unit = runBlocking {
        val server = FakeServer().apply { loseNextPurchaseResponse = true }
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        assertEquals(null, c.createPurchase(5_000).first)
        val restarted = ProxyCleanerController(server, Store).apply { accountId = "a" }
        assertEquals("p1", restarted.createPurchase(5_000).first?.id)
        assertEquals(1, server.pendingCount)
    }

    /** 다른 개수로 충전하면 서버 대기 신청이 둘(이전 것 + 새 것)이 된다. 이게 의도인지 기록용. */
    @Test
    fun differentCountWhilePendingCreatesSecondPending(): Unit = runBlocking {
        val server = FakeServer()
        val c = ProxyCleanerController(server, Store).apply { accountId = "a" }
        c.refresh()
        c.createPurchase(5_000)
        c.createPurchase(6_000)
        assertEquals(2, server.pendingCount)
    }
}

package com.dccleaner.app.proxy

import com.dccleaner.app.model.CreditLedgerEntry
import com.dccleaner.app.model.CreditPurchase
import com.dccleaner.app.model.ProxyCleanerException
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.model.ProxyJobConfig
import com.dccleaner.app.platform.FunnelStep
import com.dccleaner.app.platform.ProxyCleanerBackend
import com.dccleaner.app.platform.ProxyCleanerStorage
import com.dccleaner.app.ui.proxy.ProxyCleanerController
import com.dccleaner.app.ui.proxy.ProxyStartResult
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProxyCleanerControllerTest {
    private class FakeBackend : ProxyCleanerBackend {
        var balance = 0L
        var purchaseExpiresAt: Long? = null
        val purchaseRequests = mutableListOf<Pair<Int, String>>()
        var purchaseFailure: String? = null
        var purchaseException: Exception? = null
        var purchaseGate: CompletableDeferred<Unit>? = null
        var ledger = emptyList<CreditLedgerEntry>()
        var job: ProxyJob? = null
        var jobReadFails = false
        /** 작업 읽기가 응답을 기다리는 사이 할 일. */
        var duringJobRead: () -> Unit = {}
        var balanceReadFails = false
        var startRequests = 0
        var startFailure: String? = null
        var startException: Exception? = null
        val seenIds = mutableSetOf<String>()
        var pending: CreditPurchase? = null
        var pendingReadFails = false
        val pendingMargins = mutableListOf<Long>()
        override suspend fun pendingPurchase(requestedCount: Int?, minRemainingMillis: Long): Pair<CreditPurchase, Boolean>? {
            pendingMargins += minRemainingMillis
            if (pendingReadFails) throw IOException("test pending read failure")
            return pending?.takeIf { requestedCount == null || it.requestedCount == requestedCount }?.let { it to (it.id in seenIds) }
        }
        var seenReadFails = false
        override suspend fun purchaseRequestSeen(purchaseId: String): Boolean {
            if (seenReadFails) throw IOException("test seen read failure")
            return purchaseId in seenIds
        }
        /** 신청 ID → 서버 상태(pending/credited/cancelled). 없으면 못 찾음. */
        val statuses = mutableMapOf<String, String>()
        override suspend fun purchaseProgress(purchaseId: String): Pair<String, Boolean>? =
            statuses[purchaseId]?.let { it to (purchaseId in seenIds) }
        override suspend fun ensureUserCode() = "CODE"
        override suspend fun createUserCode() = "CODE"
        override suspend fun balance(): Long {
            if (balanceReadFails) throw IOException("test balance read failure")
            return balance
        }
        override suspend fun createPurchase(requestedCount: Int, requestId: String): CreditPurchase {
            purchaseRequests += requestedCount to requestId
            purchaseGate?.await()
            purchaseException?.let { throw it }
            purchaseFailure?.let { throw ProxyCleanerException(it) }
            return CreditPurchase("purchase", requestedCount, 20_000L, 5_999, "v1", expiresAtMillis = purchaseExpiresAt)
        }
        /** 있으면 다음 장부 읽기 한 번을 붙잡는다(읽기에 들어오면 [ledgerReached]를 채운다). */
        var ledgerGate: CompletableDeferred<Unit>? = null
        val ledgerReached = CompletableDeferred<Unit>()
        override suspend fun ledger(): List<CreditLedgerEntry> {
            ledgerGate?.let { gate -> ledgerGate = null; ledgerReached.complete(Unit); gate.await() }
            return ledger
        }
        override suspend fun latestJob(accountId: String?): ProxyJob? {
            if (jobReadFails) throw IOException("test job read failure")
            return job.also { duringJobRead() }
        }
        override suspend fun startJob(deleteType: String, config: ProxyJobConfig, userId: String, password: String): String {
            startRequests++
            startException?.let { throw it }
            startFailure?.let { throw ProxyCleanerException(it) }
            return "j"
        }
        var cancelFailure: String? = null
        override suspend fun cancelJob(jobId: String) { cancelFailure?.let { throw ProxyCleanerException(it) } }
        override suspend fun answerRestricted(jobId: String, gallery: String, delete: Boolean) = Unit
        override fun logEvent(name: String, props: Map<String, String>) = Unit
        val steps = mutableListOf<FunnelStep>()
        override fun countStep(step: FunnelStep) { steps += step }
    }

    private object NoStorage : ProxyCleanerStorage {
        override fun readRefreshToken(): String? = null
        override fun writeRefreshToken(token: String) = Unit
        override fun hasConsent() = true
        override fun saveConsent() = Unit
    }

    /** 기기에 남는 저장값만 흉내 낸다(앱을 다시 켜면 같은 저장소로 새 컨트롤러를 만든다). */
    private class PrefsStorage : ProxyCleanerStorage {
        var optOut: Boolean? = null
        override fun readRefreshToken(): String? = null
        override fun writeRefreshToken(token: String) = Unit
        override fun hasConsent() = true
        override fun saveConsent() = Unit
        override fun fastOptOut() = optOut ?: false
        override fun saveFastOptOut(off: Boolean) { optOut = off }
        var requestId: String? = null
        override fun chargeRequestId() = requestId
        override fun saveChargeRequestId(id: String?) { requestId = id }
    }

    @Test
    fun pickedMethodSurvivesRestartAndPaidFastIsNotTurnedBackOn(): Unit = runBlocking {
        val backend = FakeBackend().apply { balance = 5_000L }
        val prefs = PrefsStorage()
        suspend fun launch() = ProxyCleanerController(backend, prefs).also { it.refresh() }
        // 고른 적 없으면 지금처럼 남은 개수가 있을 때 초고속.
        assertTrue(launch().runOnServer)
        assertEquals(null, prefs.optOut)
        // 일반(또는 2Captcha)을 고르면 다시 켜도 초고속(유료)으로 시작하지 않는다.
        launch().serverOptOut = true
        assertFalse(launch().runOnServer)
        // 다시 초고속을 고르면 다시 켜도 초고속.
        launch().serverOptOut = false
        assertTrue(launch().runOnServer)
    }

    @Test
    fun aCompletedChargeSwitchesToFastWhicheverWayTheUserCame(): Unit = runBlocking {
        val backend = FakeBackend().apply { balance = 100L }
        val prefs = PrefsStorage()
        val controller = ProxyCleanerController(backend, prefs).also { it.refresh() }
        controller.serverOptOut = true
        // 운영자 충전이 들어오면(신청 창을 닫았어도) 초고속. 반환(작업 정산)은 바꾸지 않는다.
        backend.balance = 300L
        backend.ledger = listOf(CreditLedgerEntry(200L, "refund", "", ""))
        controller.refreshBalance()
        assertFalse(controller.runOnServer)
        backend.balance = 5_300L
        backend.ledger = listOf(CreditLedgerEntry(5_000L, "charge", "", "")) + backend.ledger
        controller.refreshBalance()
        assertTrue(controller.runOnServer)
        assertEquals(false, prefs.optOut)
    }

    @Test
    fun openingAChargeRequestWithoutPayingKeepsThePickedMethod(): Unit = runBlocking {
        // 남은 개수가 있는데 일반을 고른 사람이 신청만 열고 송금하지 않으면 유료 초고속으로 바뀌면 안 된다(다시 켜도).
        val backend = FakeBackend().apply { balance = 5_000L }
        val prefs = PrefsStorage()
        val controller = ProxyCleanerController(backend, prefs).also { it.refresh() }
        controller.serverOptOut = true
        assertEquals("purchase", controller.createPurchase(1_000).first?.id)
        assertEquals(true, prefs.optOut)
        assertFalse(controller.runOnServer)
        backend.statuses["purchase"] = "pending"
        assertFalse(ProxyCleanerController(backend, prefs).also { it.refresh() }.runOnServer)
        assertEquals("purchase", prefs.requestId)
        // 신청이 취소되면 기억도 지운다.
        backend.statuses["purchase"] = "cancelled"
        assertFalse(ProxyCleanerController(backend, prefs).also { it.refresh() }.runOnServer)
        assertEquals(null, prefs.requestId)
    }

    @Test
    fun aRequestCreditedWhileTheAppIsOpenSwitchesToFast(): Unit = runBlocking {
        val backend = FakeBackend().apply { balance = 5_000L }
        val prefs = PrefsStorage()
        val controller = ProxyCleanerController(backend, prefs).also { it.refresh() }
        controller.serverOptOut = true
        controller.createPurchase(1_000)
        backend.balance = 10_000L
        backend.ledger = listOf(CreditLedgerEntry(5_000L, "charge", "", ""))
        assertEquals(5_000L, controller.refreshBalance())
        assertTrue(controller.runOnServer)
        assertEquals(false, prefs.optOut)
        assertEquals(null, prefs.requestId)
    }

    @Test
    fun aRequestCreditedWhileTheAppWasClosedSwitchesToFastOnRestart(): Unit = runBlocking {
        // 카톡에 간 사이 휴대폰이 앱을 닫았고 그사이 충전됐다. 다시 켜면 처음 읽는 잔고라 차이로는 모른다.
        val backend = FakeBackend().apply { balance = 5_000L }
        val prefs = PrefsStorage()
        ProxyCleanerController(backend, prefs).also { it.refresh() }.apply {
            serverOptOut = true
            createPurchase(1_000)
        }
        backend.balance = 10_000L
        backend.statuses["purchase"] = "credited"
        val restarted = ProxyCleanerController(backend, prefs).also { it.refresh() }
        assertTrue(restarted.runOnServer)
        assertEquals(false, prefs.optOut)
        assertEquals(null, prefs.requestId)
        // 앱을 켤 때 잔고를 못 읽었어도 주기 확인의 첫 잔고에서 같은 확인을 한다.
        val other = PrefsStorage().apply { optOut = true; requestId = "purchase" }
        backend.balanceReadFails = true
        val late = ProxyCleanerController(backend, other).also { it.refresh() }
        backend.balanceReadFails = false
        assertEquals(0L, late.refreshBalance())
        assertTrue(late.runOnServer)
        assertEquals(null, other.requestId)
    }

    @Test
    fun aFailedFirstBalanceReadIsNotMistakenForACharge(): Unit = runBlocking {
        // 앱을 켤 때 사용자 코드는 받았는데 잔고만 못 읽었다. 그 뒤 주기 확인이 남은 개수 전부를 충전으로 보면 안 된다.
        val backend = FakeBackend().apply {
            balance = 5_000L
            ledger = listOf(CreditLedgerEntry(5_000L, "charge", "", ""))
            balanceReadFails = true
        }
        val prefs = PrefsStorage().apply { optOut = true }
        val controller = ProxyCleanerController(backend, prefs)
        controller.refresh()
        assertEquals("CODE", controller.userCode)
        assertEquals(null, controller.balance)
        backend.balanceReadFails = false
        assertEquals(0L, controller.refreshBalance())
        assertEquals(5_000L, controller.balance)
        assertEquals(null, controller.justCharged)
        // 고른 일반은 그대로.
        assertEquals(true, prefs.optOut)
        assertFalse(controller.runOnServer)
        // 그 뒤 진짜 충전은 알아챈다.
        backend.balance = 8_000L
        backend.ledger = listOf(CreditLedgerEntry(3_000L, "charge", "", "")) + backend.ledger
        assertEquals(3_000L, controller.refreshBalance())
    }

    @Test
    fun reportsOperatorChargesButNotRefunds(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        assertFalse(controller.runOnServer)

        backend.balance = 5_000L
        backend.ledger = listOf(CreditLedgerEntry(5_000L, "charge", "", ""))
        assertEquals(5_000L, controller.refreshBalance())
        assertTrue(controller.runOnServer)

        backend.balance = 5_200L
        backend.ledger = listOf(CreditLedgerEntry(200L, "refund", "", "")) + backend.ledger
        assertEquals(0L, controller.refreshBalance())

        controller.serverOptOut = true
        assertFalse(controller.runOnServer)
    }

    @Test
    fun remembersJustChargedUntilNewRequestOrStart(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        assertEquals(null, controller.justCharged)
        // 운영자 충전이 보이면 "충전 완료 · 삭제 시작" 안내를 띄울 개수를 기억한다. 반환(작업 정산)은 아니다.
        backend.balance = 5_000L
        backend.ledger = listOf(CreditLedgerEntry(5_000L, "charge", "", ""))
        controller.refreshBalance()
        assertEquals(5_000L, controller.justCharged)
        backend.balance = 5_200L
        backend.ledger = listOf(CreditLedgerEntry(200L, "refund", "", "")) + backend.ledger
        controller.refreshBalance()
        assertEquals(5_000L, controller.justCharged)
        // 연달아 충전하면 합친다.
        backend.balance = 10_200L
        backend.ledger = listOf(CreditLedgerEntry(5_000L, "charge", "", "")) + backend.ledger
        controller.refreshBalance()
        assertEquals(10_000L, controller.justCharged)
        // 더 충전하려고 새 신청을 만들면 안내는 끝난다.
        controller.createPurchase(100)
        assertEquals(null, controller.justCharged)
    }

    @Test
    fun refreshButtonAlsoNoticesTheChargeAndEndsTheRequest(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        controller.createPurchase(100)
        // 주기 확인보다 "새로고침"이 먼저 충전을 읽어도 충전으로 처리하고 진행 중이던 신청을 끝낸다.
        backend.balance = 5_000L
        backend.ledger = listOf(CreditLedgerEntry(5_000L, "charge", "", ""))
        controller.refresh()
        assertEquals(5_000L, controller.justCharged)
        assertEquals(null, controller.purchase)
        // 그 뒤 주기 확인은 잔고가 그대로라 다시 더하지 않는다.
        assertEquals(0L, controller.refreshBalance())
        assertEquals(5_000L, controller.justCharged)
    }

    @Test
    fun aChargeDuringARunningJobShowsTheRequestedCount(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        val purchase = controller.createPurchase(20_000).first!!
        backend.statuses[purchase.id] = "pending"
        assertEquals(0L, controller.refreshBalance())
        // 도는 작업이 충전분 대부분을 바로 떼어 가 잔고는 조금만 늘었다. 장부 맨 앞도 충전이 아니다.
        backend.statuses[purchase.id] = "credited"
        backend.balance = 300L
        backend.ledger = listOf(CreditLedgerEntry(-19_700L, "reserve", "", ""), CreditLedgerEntry(20_000L, "charge", "", ""))
        assertEquals(purchase.creditedCount, controller.refreshBalance())
        assertEquals(purchase.creditedCount, controller.justCharged)
        assertEquals(null, controller.purchase)
        // 다음 확인·새로고침이 같은 충전을 또 세지 않는다.
        backend.balance = 400L
        assertEquals(0L, controller.refreshBalance())
        controller.refresh()
        assertEquals(purchase.creditedCount, controller.justCharged)
    }

    @Test
    fun aChargeHiddenBySettlementIsStillNoticedFromTheRequestStatus(): Unit = runBlocking {
        val backend = FakeBackend().apply { balance = 1_000L }
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        val purchase = controller.createPurchase(20_000).first!!
        backend.statuses[purchase.id] = "pending"
        backend.seenIds += purchase.id
        controller.refreshBalance()
        assertTrue(controller.requestSeen, "확인 표시도 신청 상태에서 읽는다")
        // 충전 직후 작업이 끝나 정산이 겹쳤다: 작업 끝 처리가 잔고를 먼저 다시 읽어(장부 맨 앞은 반환) 다음 확인에는 잔고 차이가 없다.
        backend.statuses[purchase.id] = "credited"
        backend.balance = 21_500L
        backend.ledger = listOf(CreditLedgerEntry(500L, "refund", "", ""), CreditLedgerEntry(20_000L, "charge", "", ""))
        controller.refresh()
        assertEquals(purchase.creditedCount, controller.justCharged)
        assertEquals(null, controller.purchase)
        assertFalse(controller.requestSeen)
        assertEquals(0L, controller.refreshBalance())
    }

    @Test
    fun aChargeSeenFromTheStatusBeforeTheBalanceIsNotCountedTwice(): Unit = runBlocking {
        val backend = FakeBackend().apply { balance = 100L }
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        val purchase = controller.createPurchase(5_000).first!!
        // 잔고를 읽은 직후 충전돼 상태만 credited로 보였다(이번 확인의 잔고는 그대로).
        backend.statuses[purchase.id] = "credited"
        backend.ledger = listOf(CreditLedgerEntry(purchase.creditedCount, "charge", "", "t1"))
        assertEquals(purchase.creditedCount, controller.refreshBalance())
        // 다음 확인은 잔고가 늘어 보이지만 같은 충전이다.
        backend.balance = 100L + purchase.creditedCount
        assertEquals(0L, controller.refreshBalance())
        assertEquals(purchase.creditedCount, controller.justCharged)
        // 그 뒤 새 충전은 다시 센다.
        backend.balance += 300L
        backend.ledger = listOf(CreditLedgerEntry(300L, "charge", "", "t2")) + backend.ledger
        assertEquals(300L, controller.refreshBalance())
    }

    @Test
    fun aCheckThatOverlapsTheLedgerReadAfterAStatusChargeDoesNotCountItAgain(): Unit = runBlocking {
        val backend = FakeBackend().apply { balance = 100L }
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        val purchase = controller.createPurchase(5_000).first!!
        // 주기 확인 A: 잔고는 충전 전 값으로 읽고, 상태는 credited라 충전을 끝낸 뒤 장부 읽기에서 멈춘다.
        backend.statuses[purchase.id] = "credited"
        val gate = CompletableDeferred<Unit>()
        backend.ledgerGate = gate
        val first = async { controller.refreshBalance() }
        backend.ledgerReached.await()
        // 그 사이 확인 B: 잔고가 늘었고 장부 맨 앞이 그 충전이다(신청은 이미 비었다).
        backend.balance = 100L + purchase.creditedCount
        backend.ledger = listOf(CreditLedgerEntry(purchase.creditedCount, "charge", "", "t1"))
        assertEquals(0L, controller.refreshBalance())
        gate.complete(Unit)
        assertEquals(purchase.creditedCount, first.await())
        assertEquals(purchase.creditedCount, controller.justCharged)
        // 장부 읽기가 실패한 겹침도 같다: 다음 잔고 차이로 또 세지 않는다.
        val second = controller.createPurchase(7_000).first!!
        backend.statuses[second.id] = "credited"
        val failing = CompletableDeferred<Unit>()
        backend.ledgerGate = failing
        val third = async { controller.refreshBalance() }
        while (backend.ledgerGate != null) kotlinx.coroutines.yield()
        backend.balance += second.creditedCount
        backend.ledger = listOf(CreditLedgerEntry(second.creditedCount, "charge", "", "t2")) + backend.ledger
        assertEquals(0L, controller.refreshBalance())
        failing.completeExceptionally(IOException("ledger"))
        assertEquals(second.creditedCount, third.await())
        // 새 신청을 만들 때 충전 안내를 비우므로 두 번째 충전 한 번만 남는다.
        assertEquals(second.creditedCount, controller.justCharged)
    }

    @Test
    fun anotherChargeIsNoticedWhileTheCurrentRequestIsStillPending(): Unit = runBlocking {
        val backend = FakeBackend().apply { balance = 100L }
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        val purchase = controller.createPurchase(5_000).first!!
        backend.statuses[purchase.id] = "pending"
        // 운영자가 이전 신청(또는 직접 지급)을 충전했다. 지금 신청은 대기 그대로.
        backend.balance = 3_100L
        backend.ledger = listOf(CreditLedgerEntry(3_000L, "charge", "", ""))
        assertEquals(3_000L, controller.refreshBalance())
        assertEquals(null, controller.purchase)
    }

    @Test
    fun anOldServerWithoutRequestStatusStillUsesTheBalanceDifference(): Unit = runBlocking {
        val backend = FakeBackend().apply { balance = 100L }
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        controller.createPurchase(5_000)
        backend.seenIds += "purchase"
        controller.refreshBalance()
        assertTrue(controller.requestSeen)
        backend.balance = 5_100L
        backend.ledger = listOf(CreditLedgerEntry(5_000L, "charge", "", ""))
        assertEquals(5_000L, controller.refreshBalance())
        assertEquals(null, controller.purchase)
    }

    @Test
    fun ensureBalanceReadsBeforeOpeningTheChargeSheet(): Unit = runBlocking {
        val backend = FakeBackend().apply { balance = 40_000L; balanceReadFails = true }
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        assertEquals(null, controller.balance)
        assertFalse(controller.ensureBalance())
        backend.balanceReadFails = false
        assertTrue(controller.ensureBalance())
        assertEquals(40_000L, controller.balance)
        // 이미 읽었으면 다시 묻지 않는다.
        backend.balanceReadFails = true
        assertTrue(controller.ensureBalance())
    }

    @Test
    fun aStopRequestedJobIsStopping(): Unit = runBlocking {
        val backend = FakeBackend()
        backend.job = ProxyJob("j", "running", "posting", 100L, null, 0, 0, 0f, 0, 0, "", 0, 0, 0L, "", emptyList(), false, null)
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        assertFalse(controller.jobStopping)
        backend.job = backend.job!!.copy(cancelRequested = true)
        controller.cancel()
        assertTrue(controller.jobStopping)
        assertTrue(controller.jobBusy)
    }

    @Test
    fun startingOrRecoveringAJobEndsTheJustChargedNotice(): Unit = runBlocking {
        val config = ProxyJobConfig(
            listOf("g"), false, false, false, 1, false, 1, false, 1,
            false, "", false, "", false, false, false, 5, emptyList(), false
        )
        suspend fun chargedThenSubmit(beforeStart: FakeBackend.() -> Unit = {}): ProxyCleanerController {
            val backend = FakeBackend()
            val controller = ProxyCleanerController(backend, NoStorage)
            controller.refresh()
            backend.balance = 5_000L
            backend.ledger = listOf(CreditLedgerEntry(5_000L, "charge", "", ""))
            controller.refreshBalance()
            assertEquals(5_000L, controller.justCharged)
            backend.beforeStart()
            controller.submit("posting", config, "user", "password")
            return controller
        }
        assertEquals(null, chargedThenSubmit().justCharged)
        // 시작 응답이 끊겨 진행 중인 작업을 찾아 이어 보여 줘도 시작한 것이다.
        assertEquals(null, chargedThenSubmit {
            startFailure = "job_already_active"
            job = ProxyJob("other-job", "running", "comment", 100L, null, 0, 0, 0f, 0, 0, "", 0, 0, 0L, "", emptyList(), false, null)
        }.justCharged)
        // 서버가 거절했으면 아직 시작하지 않았으니 안내를 남긴다.
        assertEquals(5_000L, chargedThenSubmit { startFailure = "insufficient_credits" }.justCharged)
    }

    @Test
    fun reusesPendingRequestAfterRestartAndRestoresIt(): Unit = runBlocking {
        val backend = FakeBackend()
        backend.pending = CreditPurchase("old", 100, 20_000L, 5_999, "v1", "K7Q3")
        backend.seenIds += "old"
        // 앱을 다시 켜면 진행 중인 신청과 확인 상태를 그대로 보여 준다.
        val restarted = ProxyCleanerController(backend, NoStorage)
        restarted.refresh()
        assertEquals("old", restarted.purchase?.id)
        assertTrue(restarted.requestSeen)
        // 같은 개수로 다시 충전하기를 눌러도 새로 만들지 않는다. 다른 개수면 새로 만든다.
        assertEquals("old", restarted.createPurchase(100).first?.id)
        assertTrue(backend.purchaseRequests.isEmpty())
        // 화면 복원은 만료 전이면 되고, 다시 쓸 신청은 서버에서 만료 10분 넘게 남은 것만 받아 화면과 같은 기준으로 고른다.
        assertEquals(listOf(0L, 10 * 60_000L), backend.pendingMargins)
        assertEquals("purchase", restarted.createPurchase(200).first?.id)
        assertFalse(restarted.requestSeen)
        assertEquals(listOf(200), backend.purchaseRequests.map { it.first })
        // 대기 신청을 읽지 못하면(이전 서버 등) 지금처럼 새로 만든다.
        val fresh = ProxyCleanerController(backend, NoStorage)
        backend.pendingReadFails = true
        fresh.refresh()
        assertEquals(null, fresh.purchase)
        assertEquals("purchase", fresh.createPurchase(100).first?.id)
    }

    @Test
    fun countsOnlyNewPurchasesAndKeepsTheirExpiry(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        val before = System.currentTimeMillis()
        val first = controller.createPurchase(100).first!!
        // 새 신청 응답에는 만료 시각이 없어 만든 때 + 24시간으로 채운다.
        assertTrue(first.expiresAtMillis!! - before in 24 * 3_600_000L..24 * 3_600_000L + 60_000L)
        // 같은 요청을 다시 보내 같은 신청을 받으면 다시 세지 않고, 처음 만료 시각을 지킨다.
        val again = controller.createPurchase(100).first!!
        assertEquals(first.expiresAtMillis, again.expiresAtMillis)
        assertEquals(listOf(FunnelStep.PURCHASE_CREATED), backend.steps)
        // 앱을 다시 켜 서버의 대기 신청을 이어 쓰면 새로 만든 게 아니다.
        // 서버는 이어 쓸 만큼 남은 신청만 돌려준다(만료 2시간 전).
        val pendingExpiry = System.currentTimeMillis() + 2 * 3_600_000L
        backend.pending = CreditPurchase("old", 300, 300L, 1_000, "v1", "K7Q3", expiresAtMillis = pendingExpiry)
        val restarted = ProxyCleanerController(backend, NoStorage)
        assertEquals(pendingExpiry, restarted.createPurchase(300).first?.expiresAtMillis)
        assertEquals(listOf(FunnelStep.PURCHASE_CREATED), backend.steps)
    }

    @Test
    fun aRequestThatCanNoLongerBeReusedGetsANewRequestId(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        // 만료까지 1시간이 안 남은 신청(충전 탭·3줄 모두 "새로 충전"으로 본다).
        backend.purchaseExpiresAt = System.currentTimeMillis() + 30 * 60_000L
        controller.createPurchase(100)
        assertEquals(null, controller.reusablePurchase())
        backend.purchaseExpiresAt = null
        // 같은 개수로 다시 충전해도 그 신청의 요청 ID를 다시 보내지 않는다(보내면 서버가 같은 신청을 돌려준다).
        controller.createPurchase(100)
        assertTrue(backend.purchaseRequests[0].second != backend.purchaseRequests[1].second)
        // 이어 쓸 수 있는 신청의 같은 요청 ID 재사용은 countsOnlyNewPurchasesAndKeepsTheirExpiry가 본다.
    }

    @Test
    fun aSeenRequestNearExpiryIsContinuedAfterARestart(): Unit = runBlocking {
        val backend = FakeBackend()
        // 앱을 다시 켜 요청 ID를 잊었고, 운영자가 확인한 신청이 만료 30분 전이다(확인 안 된 신청이면 새로 만들 때).
        backend.pending = CreditPurchase("old", 300, 300L, 1_000, "v1", "K7Q3",
            expiresAtMillis = System.currentTimeMillis() + 30 * 60_000L)
        backend.seenIds += "old"
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        assertTrue(controller.requestSeen)
        assertEquals("old", controller.createPurchase(300).first?.id)
        assertTrue(backend.purchaseRequests.isEmpty())
    }

    @Test
    fun anUnseenRequestNearExpiryIsNotContinuedAfterARestart(): Unit = runBlocking {
        val backend = FakeBackend()
        // 서버는 만료 10분 넘게 남은 대기 신청을 돌려주지만, 확인 안 된 신청은 1시간 넘게 남아야 이어 쓴다.
        backend.pending = CreditPurchase("old", 300, 300L, 1_000, "v1", "K7Q3",
            expiresAtMillis = System.currentTimeMillis() + 30 * 60_000L)
        val controller = ProxyCleanerController(backend, NoStorage)
        assertEquals("purchase", controller.createPurchase(300).first?.id)
        assertEquals(listOf(300), backend.purchaseRequests.map { it.first })
        // 확인된 신청도 만료 10분 안이면 새로 만든다.
        backend.pending = CreditPurchase("old2", 400, 400L, 1_000, "v1", "K7Q4",
            expiresAtMillis = System.currentTimeMillis() + 5 * 60_000L)
        backend.seenIds += "old2"
        val restarted = ProxyCleanerController(backend, NoStorage)
        assertEquals("purchase", restarted.createPurchase(400).first?.id)
    }

    @Test
    fun aLostResponseAfterDroppingAStaleRequestReusesTheNewId(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        backend.purchaseExpiresAt = System.currentTimeMillis() + 30 * 60_000L
        controller.createPurchase(100)
        backend.purchaseExpiresAt = null
        // 새 신청의 응답을 놓치면(purchase는 여전히 옛 신청) 다시 누를 때 방금 만든 요청 ID를 그대로 보낸다(중복 신청 방지).
        backend.purchaseFailure = "network"
        assertEquals(null, controller.createPurchase(100).first)
        backend.purchaseFailure = null
        controller.createPurchase(100)
        assertTrue(backend.purchaseRequests[0].second != backend.purchaseRequests[1].second)
        assertEquals(backend.purchaseRequests[1].second, backend.purchaseRequests[2].second)
    }

    @Test
    fun startsAFreshRequestAfterThePendingOneExpired(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        backend.purchaseExpiresAt = 1L // 이미 지난 시각
        controller.createPurchase(100)
        backend.purchaseExpiresAt = null
        // 같은 개수로 다시 눌러도 만료된 신청의 요청 ID(서버가 purchase_expired로 거절)를 다시 쓰지 않는다.
        controller.createPurchase(100)
        assertTrue(backend.purchaseRequests[0].second != backend.purchaseRequests[1].second)
        assertTrue(controller.purchase!!.expiresAtMillis!! > System.currentTimeMillis())
    }

    @Test
    fun marksTheAccountCheckedOnlyAfterARefreshForIt(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.accountId = "a"
        assertEquals(null, controller.checkedAccountId)
        backend.balanceReadFails = true
        controller.refresh()
        assertEquals(null, controller.checkedAccountId, "잔고를 못 읽으면 기존 구매자인지 모른다")
        backend.balanceReadFails = false
        controller.refresh()
        assertEquals("a", controller.checkedAccountId)
        controller.accountId = "b"
        assertEquals("a", controller.checkedAccountId)
        controller.refresh()
        assertEquals("b", controller.checkedAccountId)
    }

    @Test
    fun refreshDropsAnExpiredRequestAndReadsTheServerAgain(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        backend.purchaseExpiresAt = 1L // 앱을 켜 둔 채 만료됐다.
        controller.createPurchase(100)
        assertEquals("purchase", controller.purchase?.id)
        controller.refresh()
        assertEquals(null, controller.purchase, "만료된 신청은 새로고침하면 사라진다")
        // 서버에 다른 대기 신청이 있으면 그걸 보여 준다.
        backend.purchaseExpiresAt = 1L
        controller.createPurchase(100)
        backend.pending = CreditPurchase("other", 300, 300L, 1_000, "v1", "K7Q3", expiresAtMillis = Long.MAX_VALUE)
        controller.refresh()
        assertEquals("other", controller.purchase?.id)
        // 만료 전 신청은 닫기(clearExpiredPurchase)로 지워지지 않는다.
        controller.clearExpiredPurchase()
        assertEquals("other", controller.purchase?.id)
    }

    @Test
    fun balancePollMarksTheAccountCheckedAfterAFailedRefresh(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.accountId = "a"
        backend.balanceReadFails = true
        controller.refresh()
        assertEquals(null, controller.checkedAccountId)
        backend.balanceReadFails = false
        backend.job = ProxyJob(
            id = "j", status = "running", deleteType = "posting", reservedCount = 0L, consumedCount = null,
            deletedCount = 0, skippedCount = 0, progress = 0f, galleriesDone = 0, galleriesTotal = 0, currentGallery = "",
            speedPerHour = 0, recentSpeedPerHour = 0, etaSeconds = 0L, statusMessage = "", logTail = emptyList(),
            cancelRequested = false, error = null
        )
        controller.refreshBalance()
        assertEquals("a", controller.checkedAccountId)
        // 작업도 같이 읽어, 초고속이 도는 계정에서 초고속 줄이 충전으로 보내지 않는다.
        assertTrue(controller.hasActiveJob)
    }

    @Test
    fun aJobReadForTheOldAccountIsNotTakenAsTheNewAccounts(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.accountId = "a"
        backend.job = ProxyJob(
            id = "j", status = "running", deleteType = "posting", reservedCount = 100L, consumedCount = null,
            deletedCount = 0, skippedCount = 0, progress = 0f, galleriesDone = 0, galleriesTotal = 0, currentGallery = "",
            speedPerHour = 0, recentSpeedPerHour = 0, etaSeconds = 0L, statusMessage = "", logTail = emptyList(),
            cancelRequested = false, error = null
        )
        controller.refresh()
        assertTrue(controller.hasActiveJob)
        // a의 작업을 읽는 사이 b로 바꿨다.
        backend.duringJobRead = { controller.accountId = "b" }
        controller.refresh()
        assertFalse(controller.jobForCurrentAccount, "a의 작업이 b의 것으로 붙지 않는다")
        controller.accountId = "a"
        controller.cancel()
        assertFalse(controller.jobForCurrentAccount)
    }

    @Test
    fun jobStateIsOnlyForTheCurrentAccountAndSettlementBlocksAStart(): Unit = runBlocking {
        val config = ProxyJobConfig(
            emptyList(), false, false, false, 1, false, 1, false, 1,
            false, "", false, "", false, false, false, 5, emptyList(), false
        )
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.accountId = "a"
        backend.job = ProxyJob(
            id = "j", status = "running", deleteType = "posting", reservedCount = 100L, consumedCount = null,
            deletedCount = 0, skippedCount = 0, progress = 0f, galleriesDone = 0, galleriesTotal = 0, currentGallery = "",
            speedPerHour = 0, recentSpeedPerHour = 0, etaSeconds = 0L, statusMessage = "", logTail = emptyList(),
            cancelRequested = false, error = null
        )
        controller.refresh()
        assertTrue(controller.hasActiveJob && controller.jobBusy && controller.runOnServer)
        // 계정을 바꾸고 아직 읽지 않았으면 예전 계정 작업은 이 계정 작업이 아니다(잔고 풀이용 anyJobActive만 본다).
        controller.accountId = "b"
        assertFalse(controller.hasActiveJob)
        assertFalse(controller.jobBusy)
        assertFalse(controller.runOnServer, "잔고 0 + 예전 계정 작업이면 초고속으로 시작하지 않는다")
        assertTrue(controller.anyJobActive)
        // 중단 뒤 정산을 기다리면 도는 것과 같게 막는다(서버도 job_already_active로 거절한다).
        controller.accountId = "a"
        backend.job = backend.job!!.copy(status = "cancelled")
        controller.refresh()
        assertFalse(controller.hasActiveJob)
        assertTrue(controller.jobSettling && controller.jobBusy)
        assertTrue(controller.start("posting", config, "a", "pw") != null)
        assertEquals(0, backend.startRequests)
    }

    @Test
    fun balancePollKeepsAChargeWhenTheJobReadFails(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.accountId = "a"
        backend.balanceReadFails = true
        controller.refresh()
        backend.balanceReadFails = false
        // 운영자가 충전했는데 그 회차에 작업 읽기만 실패해도 충전은 잡아야 한다.
        backend.jobReadFails = true
        // 잔고를 처음 읽는 회차는 충전으로 보지 않는다(이전 잔고를 모른다).
        assertEquals(0L, controller.refreshBalance())
        backend.balance = 5_000L
        backend.ledger = listOf(CreditLedgerEntry(5_000L, "charge", "", ""))
        assertEquals(5_000L, controller.refreshBalance())
        assertEquals(null, controller.checkedAccountId)
        backend.jobReadFails = false
        controller.refreshBalance()
        assertEquals("a", controller.checkedAccountId)
    }

    @Test
    fun doesNotReusePendingRequestAfterPriceChange(): Unit = runBlocking {
        val backend = FakeBackend()
        backend.pending = CreditPurchase("old", 100, 20_000L, 3_000, "v1", "K7Q3")
        val price = com.dccleaner.app.model.ProxyCleanerPricing(0.2, 2_000, 3.0,
            listOf(com.dccleaner.app.model.ProxyCleanerPricingTier(1, null, 1.0)), "")
        val controller = ProxyCleanerController(backend, NoStorage) { price }
        controller.pricing = price
        controller.refresh()
        // 최소 금액이 3,000원에서 2,000원으로 바뀌었다. 3,000원짜리 옛 신청 대신 새로 만든다.
        assertEquals("purchase", controller.createPurchase(100).first?.id)
        assertEquals(listOf(100), backend.purchaseRequests.map { it.first })
        // 금액이 같으면 다시 쓴다.
        backend.pending = CreditPurchase("same", 200, 20_000L, 2_000, "v2", "A3C4")
        assertEquals("same", controller.createPurchase(200).first?.id)
    }

    @Test
    fun showsRequestSeenUntilChargedAndResetsForANewRequest(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        controller.createPurchase(100)
        controller.refreshBalance()
        assertFalse(controller.requestSeen)
        // 확인 표시를 못 읽어도 충전 흐름은 그대로다.
        backend.seenReadFails = true
        controller.refreshBalance()
        assertFalse(controller.requestSeen)
        backend.seenReadFails = false
        backend.seenIds += "purchase"
        controller.refreshBalance()
        assertTrue(controller.requestSeen)
        // 충전되면 신청 안내가 사라지고, 새 신청은 다시 1단계부터다.
        backend.balance = 20_000L
        backend.ledger = listOf(CreditLedgerEntry(20_000L, "charge", "", ""))
        assertEquals(20_000L, controller.refreshBalance())
        assertEquals(null, controller.purchase)
        backend.seenIds.clear()
        controller.createPurchase(100)
        controller.refreshBalance()
        assertFalse(controller.requestSeen)
    }

    @Test
    fun purchaseUsesServerQuoteAndReusesIdAfterLostResponse(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        backend.purchaseFailure = "network"
        assertEquals(null, controller.createPurchase(1_000).first)
        backend.purchaseFailure = null
        val confirmed = controller.createPurchase(1_000).first!!
        assertEquals(20_000L, confirmed.creditedCount)
        assertEquals(5_999, confirmed.amountWon)
        assertEquals(backend.purchaseRequests[0], backend.purchaseRequests[1])
        controller.createPurchase(2_000)
        assertTrue(backend.purchaseRequests[2].second != backend.purchaseRequests[1].second)
        backend.purchaseFailure = "purchase_already_credited"
        assertEquals(null, controller.createPurchase(2_000).first)
        backend.purchaseFailure = null
        controller.createPurchase(2_000)
        assertTrue(backend.purchaseRequests.last().second != backend.purchaseRequests[2].second)
        assertFalse(controller.isCreatingPurchase)
    }

    @Test
    fun repeatedClickDoesNotCreateConcurrentPurchases(): Unit = runBlocking {
        val backend = FakeBackend()
        val gate = CompletableDeferred<Unit>()
        backend.purchaseGate = gate
        val controller = ProxyCleanerController(backend, NoStorage)
        val first = launch(start = CoroutineStart.UNDISPATCHED) { controller.createPurchase(1_000) }
        assertTrue(controller.isCreatingPurchase)
        assertEquals(null, controller.createPurchase(1_000).first)
        assertEquals(1, backend.purchaseRequests.size)
        gate.complete(Unit)
        first.join()
        assertFalse(controller.isCreatingPurchase)
    }

    @Test
    fun internalExceptionMessagesAreNotShownToUsers(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        backend.purchaseException = IllegalArgumentException("internal provider detail")
        assertEquals("삭제 조건을 확인해 주세요.", controller.createPurchase(1_000).second)
        backend.purchaseException = ProxyCleanerException("java.lang.IllegalStateException: internal provider detail")
        assertEquals("초고속 삭제 요청에 실패했어요. 잠시 후 다시 시도해 주세요.", controller.createPurchase(1_000).second)
        backend.purchaseException = ProxyCleanerException("pricing_unavailable")
        assertEquals("가격 정보를 불러올 수 없어요. 잠시 후 다시 시도해 주세요. (pricing_unavailable)",
            controller.createPurchase(1_000).second)
    }

    @Test
    fun lostStartResponseShowsTheServerSideJob(): Unit = runBlocking {
        val config = ProxyJobConfig(
            emptyList(), false, false, false, 1, false, 1, false, 1,
            false, "", false, "", false, false, false, 5, emptyList(), false
        )
        val backend = FakeBackend().apply { balance = 100L }
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        backend.startFailure = "network"
        backend.job = ProxyJob(
            "server-job", "queued", "posting", 100L, null, 0, 0, 0f, 0, 0, "", 0, 0, 0L, "", emptyList(), false, null
        )
        assertEquals(null, controller.start("posting", config, "user", "password"))
        assertEquals("server-job", controller.job?.id)
        assertTrue(controller.showProgress)

        val none = FakeBackend().apply { balance = 100L; startFailure = "network" }
        val other = ProxyCleanerController(none, NoStorage)
        other.refresh()
        assertTrue(other.start("posting", config, "user", "password") != null)
        assertEquals(null, other.job)
    }

    @Test
    fun aServerErrorAfterTheJobWasAcceptedShowsThatJobInsteadOfStartingTwice(): Unit = runBlocking {
        val config = ProxyJobConfig(
            listOf("g"), false, false, false, 1, false, 1, false, 1,
            false, "", false, "", false, false, false, 5, emptyList(), false
        )
        val accepted = ProxyJob("server-job", "queued", "posting", 100L, null, 0, 0, 0f, 0, 0, "", 0, 0, 0L, "", emptyList(), false, null)
        val failures = listOf(
            ProxyCleanerException("http_502"), ProxyCleanerException("http_504"), ProxyCleanerException("invalid_server_response"),
            // 게이트웨이가 message가 든 JSON으로 답하면 코드가 그 문장이 된다.
            ProxyCleanerException("The upstream server is timing out"),
            // 200인데 답 모양이 깨지면 JSON 읽기가 던진다.
            IllegalArgumentException("Element class JsonObject is not a JsonPrimitive")
        )
        for (failure in failures) {
            val backend = FakeBackend().apply { balance = 100L }
            val controller = ProxyCleanerController(backend, NoStorage)
            controller.refresh()
            backend.startException = failure
            backend.job = accepted
            assertEquals(ProxyStartResult.Recovered, controller.submit("posting", config, "user", "password"), "$failure")
            assertEquals("server-job", controller.job?.id)
            assertTrue(controller.showProgress)
            // 찾은 작업이 도는 동안 다시 눌러도 서버에 또 보내지 않는다.
            assertTrue(controller.submit("posting", config, "user", "password") is ProxyStartResult.Failed)
            assertEquals(1, backend.startRequests)

            // 들어간 작업이 없거나 찾지 못하면 실패 그대로이고, 앱이 스스로 다시 보내지 않는다.
            for (readFails in listOf(false, true)) {
                val none = FakeBackend().apply { balance = 100L }
                val other = ProxyCleanerController(none, NoStorage)
                other.refresh()
                none.startException = failure
                none.jobReadFails = readFails
                assertTrue(other.submit("posting", config, "user", "password") is ProxyStartResult.Failed)
                assertEquals(null, other.job)
                assertEquals(1, none.startRequests)
            }
        }
    }

    @Test
    fun anAcceptedCancelIsNotReportedAsFailedWhenTheNextReadFails(): Unit = runBlocking {
        val running = ProxyJob("j", "running", "posting", 100L, null, 0, 0, 0f, 0, 0, "", 0, 0, 0L, "", emptyList(), false, null)
        val backend = FakeBackend().apply { job = running }
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.refresh()
        backend.jobReadFails = true
        assertEquals(null, controller.cancel())
        assertEquals("j", controller.job?.id)
        assertFalse(controller.isCancelling)
        // 다음 읽기까지 "삭제 중"으로 돌아가지 않고 "중단하는 중"으로 남는다.
        assertTrue(controller.jobStopping)
        assertEquals("running", controller.job?.status)
        // 중단 요청 자체가 실패하면 그대로 알린다.
        val refused = ProxyCleanerController(FakeBackend().apply { job = running; cancelFailure = "network" }, NoStorage)
        refused.refresh()
        assertTrue(refused.cancel() != null)
        assertFalse(refused.jobStopping)
    }

    @Test
    fun onlyAJobThisRequestStartedCountsAsStarted(): Unit = runBlocking {
        // 일반 삭제를 넘길 때 기록은 Started일 때만 지운다. 이미 돌던 작업을 찾은 것은 이번 요청이 받아졌다는 뜻이 아니다.
        val config = ProxyJobConfig(
            listOf("g"), false, false, false, 1, false, 1, false, 1,
            false, "", false, "", false, false, false, 5, emptyList(), false
        )
        suspend fun submitWith(backend: FakeBackend, beforeStart: FakeBackend.() -> Unit = {}): ProxyStartResult {
            val controller = ProxyCleanerController(backend.apply { balance = 100L }, NoStorage)
            controller.refresh()
            backend.beforeStart()
            return controller.submit("posting", config, "user", "password")
        }

        assertEquals(ProxyStartResult.Started, submitWith(FakeBackend()))
        assertEquals(ProxyStartResult.Recovered, submitWith(FakeBackend()) {
            startFailure = "job_already_active"
            job = ProxyJob("other-job", "running", "comment", 100L, null, 0, 0, 0f, 0, 0, "", 0, 0, 0L, "", emptyList(), false, null)
        })
        // 서버가 분명히 거절했을 때만 일반 삭제를 다시 켤 수 있다. 응답이 끊기거나 서버 오류면 받았을 수도 있다.
        val refused = submitWith(FakeBackend()) { startFailure = "insufficient_credits" }
        assertTrue(refused is ProxyStartResult.Failed && refused.message != null && !refused.maybeStarted)
        for (code in listOf("network", "http_502", "invalid_server_response")) {
            val unknown = submitWith(FakeBackend()) { startFailure = code }
            assertTrue(unknown is ProxyStartResult.Failed && unknown.maybeStarted, code)
        }
    }

    @Test
    fun purchaseAboveServerLimitIsRejectedLocally(): Unit = runBlocking {
        val backend = FakeBackend()
        val controller = ProxyCleanerController(backend, NoStorage)
        assertEquals(null, controller.createPurchase(10_000_001).first)
        assertTrue(backend.purchaseRequests.isEmpty())
    }

    @Test
    fun acceptedStartSurvivesFollowUpReadFailuresAndPollingRecovers(): Unit = runBlocking {
        val config = ProxyJobConfig(
            emptyList(), false, false, false, 1, false, 1, false, 1,
            false, "", false, "", false, false, false, 5, emptyList(), false
        )
        for (failJobRead in listOf(true, false)) {
            val backend = FakeBackend().apply { balance = 100L }
            val controller = ProxyCleanerController(backend, NoStorage)
            controller.refresh()
            backend.jobReadFails = failJobRead
            backend.balanceReadFails = !failJobRead

            assertEquals(null, controller.start("posting", config, "user", "password"))
            assertEquals("j", controller.job?.id)
            assertTrue(controller.hasActiveJob)
            assertTrue(controller.runOnServer)
            assertTrue(controller.showProgress)
            assertFalse(controller.isStarting)
            assertTrue(controller.start("posting", config, "user", "password") != null)
            assertEquals(1, backend.startRequests)

            backend.jobReadFails = false
            backend.balanceReadFails = false
            backend.balance = 0L
            controller.refreshBalance()
            assertEquals(0L, controller.balance)
            assertTrue(controller.runOnServer)
            backend.job = controller.job!!.copy(status = "completed", consumedCount = 2, deletedCount = 2)
            backend.balance = 98L
            withTimeout(5_000) { controller.pollActiveJob() }
            assertFalse(controller.hasActiveJob)
            assertEquals(2, controller.job?.deletedCount)
            assertEquals(98L, controller.balance)
        }
    }

    @Test
    fun aLoginFailureAsksForThePasswordOnTheNextStart(): Unit = runBlocking {
        val failed = ProxyJob("j", "failed", "posting", 0L, 0L, 0, 0, 0f, 0, 0, "", 0, 0, 0L, "", emptyList(), false,
            com.dccleaner.app.model.PROXY_LOGIN_FAILED_MESSAGE)
        val backend = FakeBackend().apply { job = failed }
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.accountId = "a"
        controller.refresh()
        assertTrue(controller.lastJobLoginFailed)
        // 다른 이유로 끝났거나, 다른 계정의 작업이면 묻지 않는다.
        backend.job = failed.copy(error = "서버 오류로 중단되었습니다.")
        controller.refresh()
        assertFalse(controller.lastJobLoginFailed)
        backend.job = failed
        controller.refresh()
        controller.accountId = "b"
        assertFalse(controller.lastJobLoginFailed)
    }

    @Test
    fun finishedNoticeOpensThatJobsResultOnceTheAccountIsRead(): Unit = runBlocking {
        val done = ProxyJob("done-job", "completed", "posting", 0L, 5L, 5, 0, 1f, 1, 1, "", 0, 0, 0L, "", emptyList(), false, null)
        // 앱을 새로 켜 알림으로 들어옴: 로그인 전엔 기다리고, 로그인해 그 작업을 읽으면 결과 창을 연다.
        val backend = FakeBackend().apply { job = done }
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.requestJobResult("done-job")
        assertFalse(controller.showProgress)
        assertEquals("done-job", controller.jobResultRequest)
        controller.accountId = "a"
        controller.openRequestedJobResult()
        assertEquals("done-job", controller.jobResultRequest) // 아직 이 계정 작업을 읽지 않았다
        controller.refresh()
        controller.openRequestedJobResult()
        assertTrue(controller.showProgress)
        assertEquals(null, controller.jobResultRequest)

        // 읽어 보니 다른 작업이면(다른 계정·새 작업) 열지 않고 요청을 버린다.
        val other = ProxyCleanerController(FakeBackend().apply { job = done.copy(id = "newer-job") }, NoStorage)
        other.accountId = "a"
        other.refresh()
        other.requestJobResult("done-job")
        assertFalse(other.showProgress)
        assertEquals(null, other.jobResultRequest)

        // 누른 지 2분이 지나서야 작업을 읽었으면 뜻밖에 띄우지 않고 버린다.
        val late = ProxyCleanerController(FakeBackend().apply { job = done }, NoStorage)
        late.requestJobResult("done-job", nowMillis = 0L)
        late.accountId = "a"
        late.refresh()
        late.openRequestedJobResult(nowMillis = 2 * 60_000L + 1)
        assertFalse(late.showProgress)
        assertEquals(null, late.jobResultRequest)
    }

    @Test
    fun reloadsPricingWhenServerPricedTheNewRequestDifferently(): Unit = runBlocking {
        // 앱을 켜 둔 채 운영자가 가격을 바꿨다. 서버는 새 가격(5,999원)으로 만든다.
        val newPrice = com.dccleaner.app.model.ProxyCleanerPricing(59.99, 1_000, 3.0,
            listOf(com.dccleaner.app.model.ProxyCleanerPricingTier(1, null, 1.0)), "")
        val controller = ProxyCleanerController(FakeBackend(), NoStorage) { newPrice }
        controller.pricing = com.dccleaner.app.model.ProxyCleanerPricing(0.2, 2_000, 3.0,
            listOf(com.dccleaner.app.model.ProxyCleanerPricingTier(1, null, 1.0)), "")
        assertEquals("purchase", controller.createPurchase(100).first?.id)
        // 옛 가격과 서버 금액이 달라 가격을 다시 읽었다(방금 만든 신청을 "가격이 바뀌어 새로 충전"으로 안내하지 않게).
        assertEquals(newPrice, controller.pricing)
    }

    @Test
    fun doesNotFetchPricingWhenUnknownOrSame(): Unit = runBlocking {
        var fetches = 0
        val controller = ProxyCleanerController(FakeBackend(), NoStorage) { fetches++; null }
        controller.createPurchase(100)
        assertEquals(0, fetches)
    }
}

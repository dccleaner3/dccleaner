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
        var balanceReadFails = false
        var startRequests = 0
        var startFailure: String? = null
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
        override suspend fun ledger() = ledger
        override suspend fun latestJob(accountId: String?): ProxyJob? {
            if (jobReadFails) throw IOException("test job read failure")
            return job
        }
        override suspend fun startJob(deleteType: String, config: ProxyJobConfig, userId: String, password: String): String {
            startRequests++
            startFailure?.let { throw ProxyCleanerException(it) }
            return "j"
        }
        override suspend fun cancelJob(jobId: String) = Unit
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
        // 화면 복원은 만료 전이면 되고, 다시 쓸 신청은 만료까지 1시간 넘게 남아야 한다.
        assertEquals(listOf(0L, 60 * 60_000L), backend.pendingMargins)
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
        backend.pending = CreditPurchase("old", 300, 300L, 1_000, "v1", "K7Q3", expiresAtMillis = 123L)
        val restarted = ProxyCleanerController(backend, NoStorage)
        assertEquals(123L, restarted.createPurchase(300).first?.expiresAtMillis)
        assertEquals(listOf(FunnelStep.PURCHASE_CREATED), backend.steps)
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
        val controller = ProxyCleanerController(backend, NoStorage)
        controller.pricing = com.dccleaner.app.model.ProxyCleanerPricing(0.2, 2_000, 3.0,
            listOf(com.dccleaner.app.model.ProxyCleanerPricingTier(1, null, 1.0)), "")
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
}

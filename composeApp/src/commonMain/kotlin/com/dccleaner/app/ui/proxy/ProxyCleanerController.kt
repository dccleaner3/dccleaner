package com.dccleaner.app.ui.proxy

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dccleaner.app.model.CreditLedgerEntry
import com.dccleaner.app.model.CreditPurchase
import com.dccleaner.app.model.ProxyCleanerException
import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.model.calculateQuote
import com.dccleaner.app.platform.fetchProxyCleanerPricing
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.model.ProxyJobConfig
import com.dccleaner.app.model.PurchaseActivity
import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.model.addSeenJobId
import com.dccleaner.app.model.parseSeenJobIds
import com.dccleaner.app.model.proxyCleanerErrorMessage
import com.dccleaner.app.platform.FastReviewSummary
import com.dccleaner.app.platform.FunnelStep
import com.dccleaner.app.platform.ProxyCleanerBackend
import com.dccleaner.app.platform.ProxyCleanerStorage
import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.platform.generateDeleteTaskId
import com.dccleaner.app.ui.dialog.formatNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val JOB_POLL_INTERVAL_MILLIS = 3_000L
private const val STALLED_POLL_INTERVAL_MILLIS = 30_000L
private const val JOB_STALL_MILLIS = 5 * 60_000L
/** 중단 뒤 러너는 보통 몇 초 안에 정산한다. 이 시간 동안은 자주 보고, 넘기면(러너가 죽음) 느리게 본다. */
private const val SETTLE_FAST_POLL_MILLIS = 2 * 60_000L
private const val MAX_PURCHASE_COUNT = 10_000_000
/** 서버가 한 작업에 받는 restricted_post_numbers 최대 개수. */
private const val MAX_RESTRICTED_POST_NUMBERS = 1_000
/** 다시 쓸 대기 신청은 만료까지 이만큼은 남아야 한다. 신청서를 보내고 송금할 시간, 기기 시계 오차를 감안한다. */
private const val REUSE_MIN_REMAINING_MILLIS = 60 * 60_000L
/** 서버(credit_purchases.expires_at 기본값)가 신청을 받아 두는 시간. */
private const val PURCHASE_VALID_MILLIS = 24 * 60 * 60_000L

/** UI state for credits and the server-side proxy job. Deletion never runs in this app. */
@Stable
class ProxyCleanerController(
    private val backend: ProxyCleanerBackend,
    private val storage: ProxyCleanerStorage
) {
    var userCode by mutableStateOf<String?>(null)
        private set
    /** Available deletion count. */
    var balance by mutableStateOf<Long?>(null)
        private set
    var purchase by mutableStateOf<CreditPurchase?>(null)
        private set
    var isCreatingPurchase by mutableStateOf(false)
        private set
    /** 운영자가 오픈채팅에서 [purchase]의 신청서를 확인했다. 이제 송금하라고 안내한다. */
    var requestSeen by mutableStateOf(false)
        private set
    /**
     * 이 앱에서 방금 확인한 충전 개수(여러 번이면 합). 충전 탭 맨 위에 "충전 완료 · 삭제 시작"을 보여 준다.
     * 충전을 마친 사람이 큰 "충전하기" 버튼을 다음 단계로 알고 다시 눌러 같은 금액 신청이 또 생겼다(2026-11-13~18, 6건).
     * 새 신청을 만들거나 삭제를 시작하면 비운다.
     */
    var justCharged by mutableStateOf<Long?>(null)
    private var purchaseRequest: Pair<Int, String>? = null
    var pricing by mutableStateOf<ProxyCleanerPricing?>(null)
        internal set
    /** 가격 파일을 받지 못했다. 다시 받을 때까지 가격을 보여 주지 않는다. */
    var pricingFailed by mutableStateOf(false)
        private set
    var ledger by mutableStateOf<List<CreditLedgerEntry>>(emptyList())
        private set
    /** 모든 사용자의 최근 실제 충전 활동. 모르거나 보여 줄 게 없으면 화면에서 숨긴다. */
    var purchaseActivity by mutableStateOf<PurchaseActivity?>(null)
        private set
    // 작업과 그 작업을 읽을 때의 계정. 계정을 바꾼 뒤 새 작업을 읽기 전까지 예전 계정의 작업이 남아 있다.
    private var jobRow by mutableStateOf<Pair<String?, ProxyJob?>>(null to null)
    var job: ProxyJob?
        get() = jobRow.second
        private set(value) { jobRow = accountId to value }
    /** [job]이 지금 [accountId]의 작업이다(계정을 바꾸고 아직 새로 읽지 못했으면 false). */
    val jobForCurrentAccount: Boolean
        get() = jobRow.first == accountId
    var loadError by mutableStateOf<String?>(null)
        private set
    var isRefreshing by mutableStateOf(false)
        private set
    /** 잔고·작업 확인([refresh])을 마지막으로 마친 계정. 그 전에는 기존 구매자인지 몰라 "어떻게 지울까요" 초고속 줄이 금액 대신 "—"를 보이고 누르면 먼저 확인한다. */
    var checkedAccountId by mutableStateOf<String?>(null)
        private set
    var isStarting by mutableStateOf(false)
        private set
    var isCancelling by mutableStateOf(false)
        private set
    /** When the wait before the next job sync began; with [syncIntervalMillis] it drives the countdown bar. */
    var syncWaitStartedAt by mutableStateOf(0L)
        private set
    var syncIntervalMillis by mutableStateOf(JOB_POLL_INTERVAL_MILLIS)
        private set
    var isSyncing by mutableStateOf(false)
        private set
    /** The last job sync failed; the next poll retries. */
    var syncFailed by mutableStateOf(false)
        private set
    /** A running job whose server heartbeat hasn't changed for several minutes. */
    var jobStalled by mutableStateOf(false)
        private set
    private var observedJobId: String? = null
    private var observedHeartbeat: Long? = null
    private var heartbeatChangedAt = 0L

    /** The logged-in DC account. Each account has its own server job, so several accounts can delete at once. */
    var accountId by mutableStateOf<String?>(null)

    private var optOut by mutableStateOf(runCatching { storage.fastOptOut() }.getOrDefault(false))
    /**
     * 초고속을 끄고 일반·2Captcha를 골랐다(3줄·시작 창 스위치). 앱을 다시 켜도 그대로라 남은 개수가 있어도 고른 방식으로 시작한다.
     * 고른 적 없으면 초고속 기본. 충전이 들어오면 초고속으로 되돌린다(충전 = 초고속을 쓰겠다는 뜻). 신청만 만들고 송금하지 않았으면 그대로다.
     */
    var serverOptOut: Boolean
        get() = optOut
        set(value) {
            if (value == optOut) return
            optOut = value
            runCatching { storage.saveFastOptOut(value) }
        }

    // An active job holds the whole balance in reserve, so the balance reads 0 meanwhile.
    val canRunOnServer: Boolean
        get() = hasActiveJob || (balance ?: 0L) >= 1L

    val runOnServer: Boolean
        get() = canRunOnServer && !serverOptOut
    var showProgress by mutableStateOf(false)

    val hasActiveJob: Boolean
        get() = job?.isActive == true

    // 이 화면에서 답한 삭제 제한 말머리 글 갤러리(작업 ID, 갤러리 또는 "*" → 삭제 여부).
    // 러너·서버가 반영하기 전에도 다시 묻지 않고, 끝난 작업은 모두 답할 때까지 삭제분을 모은다.
    private var restrictedAnswers by mutableStateOf<Pair<String, Map<String, Boolean>>?>(null)

    // 진행 중에 보낸 답. 러너가 받기 전에 작업이 끝나면 서버 대기 목록에 그대로 남으므로, 끝난 작업에서는 다시 묻는다.
    private var answeredWhileRunning by mutableStateOf<Pair<String, Set<String>>?>(null)

    private fun answersFor(current: ProxyJob): Map<String, Boolean> {
        val answers = restrictedAnswers?.takeIf { it.first == current.id }?.second.orEmpty()
        if (current.isActive) return answers
        return answers - answeredWhileRunning?.takeIf { it.first == current.id }?.second.orEmpty()
    }

    /** 삭제 제한 말머리 글 답을 기다리는 갤러리(만난 순서). */
    val restrictedPending: List<RestrictedGallery>
        get() {
            val current = job ?: return emptyList()
            val answers = answersFor(current)
            if (RESTRICTED_ALL_GALLERIES in answers) return emptyList()
            return current.restrictedPending.filter { it.key !in answers }
        }

    /**
     * 삭제 제한 말머리 글 답. [gallery]가 [RESTRICTED_ALL_GALLERIES]면 모든 갤러리.
     * 진행 중인 작업은 러너에 바로 보낸다. 끝난 작업은 건너뛰기만 바로 보내고, 모든 갤러리에 답하면
     * 삭제하기로 한 글 번호를 돌려준다. 화면이 그 번호로 새 작업을 시작하고, 시작되면 [start]가 삭제 답을 보낸다.
     * 보내지 못하면 다시 물을 수 있게 답을 되돌리고 오류 문구를 돌려준다.
     */
    suspend fun answerRestricted(gallery: String, delete: Boolean): Pair<List<String>, String?> {
        // 화면의 상태는 몇 초 늦을 수 있다. 진행 중으로 보이면 한 번 새로 읽어, 이미 끝났으면 끝난 작업 흐름으로 처리한다.
        val current = (job ?: return emptyList<String>() to null).let { seen ->
            if (!seen.isActive) seen
            else try {
                backend.latestJob(accountId)?.takeIf { it.id == seen.id }?.also { job = it } ?: seen
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                seen
            }
        }
        val answers = answersFor(current)
        restrictedAnswers = current.id to answers + (gallery to delete)
        if (current.isActive) {
            answeredWhileRunning = current.id to
                (answeredWhileRunning?.takeIf { it.first == current.id }?.second.orEmpty() + gallery)
        }
        if (current.isActive || !delete) {
            try {
                backend.answerRestricted(current.id, gallery, delete)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                restrictedAnswers = current.id to answers
                return emptyList<String>() to e.toProxyMessage()
            }
        }
        if (current.isActive || restrictedPending.isNotEmpty()) return emptyList<String>() to null
        val all = answersFor(current)
        // ponytail: 서버가 한 작업에 1,000개까지 받으므로 넘는 글은 빠진다. 넘는 일이 생기면 나눠 시작한다.
        val numbers = current.restrictedPending
            .filter { all[it.key] ?: all[RESTRICTED_ALL_GALLERIES] ?: false }
            .flatMap { it.postNumbers }
            .distinct()
            .take(MAX_RESTRICTED_POST_NUMBERS)
        return numbers to null
    }

    /** 삭제하기로 한 글로 새 작업을 시작하지 못했을 때 삭제 답을 지워 다시 묻는다(건너뛰기는 서버에 이미 반영됐다). */
    fun retryRestrictedAnswers() {
        restrictedAnswers = restrictedAnswers?.let { (jobId, answers) -> jobId to answers.filterValues { !it } }
    }

    suspend fun loadPricing() {
        pricing = fetchProxyCleanerPricing()
        pricingFailed = pricing == null
    }

    suspend fun refresh() {
        isRefreshing = true
        val account = accountId
        try {
            userCode = backend.ensureUserCode()
            // 이전 잔고는 응답을 받은 직후에 읽고 바로 바꾼다. 기다리기 전에 읽어 두면 주기 확인과 겹칠 때 같은 충전을 두 번 센다.
            val current = backend.balance()
            val previous = balance
            balance = current
            ledger = backend.ledger()
            // "새로고침"이 주기 확인보다 먼저 충전을 읽으면 주기 확인은 잔고가 그대로라 충전을 놓친다. 여기서도 같이 처리한다.
            // 처음 읽을 때(이전 잔고 없음)는 충전으로 보지 않는다.
            if (previous != null) noteCharge(previous, current) else settleChargeRequest()
            job = backend.latestJob(accountId)
            // 앱을 켜 둔 채 만료된 신청은 비우고, 서버에 남은 대기 신청을 다시 읽는다(앱을 다시 켜도 진행 중인 신청을 이어서 보여 준다).
            clearExpiredPurchase()
            if (purchase == null) restorePendingPurchase(null, 0L)
            loadError = null
            checkedAccountId = account
        } catch (e: CancellationException) {
            throw e
        } catch (e: ProxyCleanerException) {
            if (e.code == "no_account") {
                // Nothing was ever charged on this device, so there is nothing to look up.
                userCode = null
                balance = 0L
                ledger = emptyList()
                job = null
                loadError = null
                checkedAccountId = account
            } else {
                loadError = e.toProxyMessage()
            }
        } catch (e: Exception) {
            loadError = e.toProxyMessage()
        } finally {
            isRefreshing = false
        }
    }

    /** 최근 충전 활동을 다시 읽는다. 보여 주기용이라 실패하면 마지막 값을 그대로 둔다. */
    suspend fun loadPurchaseActivity() {
        try {
            purchaseActivity = backend.purchaseActivity()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    /** Reuses the request ID after a lost response; the server owns pricing and issuance. */
    suspend fun createPurchase(requestedCount: Int): Pair<CreditPurchase?, String?> {
        if (isCreatingPurchase) return null to "충전 금액을 확인하고 있어요."
        justCharged = null
        if (requestedCount <= 0) return null to "삭제할 개수를 입력해 주세요."
        if (requestedCount > MAX_PURCHASE_COUNT) return null to proxyCleanerErrorMessage("invalid_requested_count")
        // 만료된 신청은 서버가 같은 요청 ID를 거절한다(purchase_expired). 미리 비워 처음부터 새 신청을 만든다.
        clearExpiredPurchase()
        isCreatingPurchase = true
        return try {
            userCode = userCode ?: backend.createUserCode()
            // 앱을 다시 켰어도 같은 개수·같은 금액으로 만들어 둔 대기 신청이 있으면 새로 만들지 않고 그걸 쓴다.
            // 가격이 바뀐 뒤의 옛 신청은 화면 견적과 금액이 달라지므로 다시 쓰지 않는다.
            val expectedAmount = pricing?.calculateQuote(requestedCount, 0)?.finalPrice
            if (purchaseRequest?.first != requestedCount &&
                restorePendingPurchase(requestedCount, REUSE_MIN_REMAINING_MILLIS) { expectedAmount == null || it.amountWon == expectedAmount }) {
                backend.logEvent("charge_click")
                rememberChargeRequest(purchase)
                return purchase to null
            }
            val request = purchaseRequest?.takeIf { it.first == requestedCount }
                ?: (requestedCount to generateDeleteTaskId()).also { purchaseRequest = it }
            val created = backend.createPurchase(requestedCount, request.second)
            val previous = purchase?.takeIf { it.id == created.id }
            if (previous == null) {
                requestSeen = false
                countStep(FunnelStep.PURCHASE_CREATED)
            }
            // 새로 만든 신청 응답에는 만료 시각이 없다. 서버는 만든 때부터 24시간 유효하다. 같은 신청을 다시 받으면 처음 시각을 지킨다.
            val confirmed = if (created.expiresAtMillis != null) created
                else created.copy(expiresAtMillis = previous?.expiresAtMillis ?: (currentTimeMillis() + PURCHASE_VALID_MILLIS))
            purchase = confirmed
            backend.logEvent("charge_click")
            rememberChargeRequest(confirmed)
            confirmed to null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is ProxyCleanerException && e.code in setOf("purchase_already_credited", "purchase_expired")) {
                purchaseRequest = null
                purchase = null
            }
            null to e.toProxyMessage()
        } finally {
            isCreatingPurchase = false
        }
    }

    /**
     * 만료된 신청을 비운다(충전 탭 만료 카드의 닫기도 이걸 부른다). 서버는 그대로 둔다.
     * 만료 시각은 기기 시계라 서버에서 되살린 신청도 백엔드가 서버와의 시계 차이를 보정해 넘긴다.
     */
    fun clearExpiredPurchase(nowMillis: Long = currentTimeMillis()) {
        if (purchase?.expiresAtMillis?.let { it <= nowMillis } != true) return
        purchase = null
        purchaseRequest = null
        requestSeen = false
    }

    /** 서버의 대기 신청을 [purchase]로 불러온다. 찾았으면 true. 읽지 못하면(이전 서버 등) 없는 것으로 본다. */
    private suspend fun restorePendingPurchase(
        requestedCount: Int?, minRemainingMillis: Long, accept: (CreditPurchase) -> Boolean = { true }
    ): Boolean {
        val (pending, seen) = try { backend.pendingPurchase(requestedCount, minRemainingMillis) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return false
        if (!accept(pending)) return false
        if (pending.id != purchase?.id) purchaseRequest = null
        purchase = pending
        requestSeen = seen
        return true
    }

    /** 같은 개수로 충전하면 [createPurchase]가 다시 쓸 대기 신청. 충전 시트는 이것만 이어 쓴다고 알린다. */
    fun reusablePurchase(nowMillis: Long = currentTimeMillis()): CreditPurchase? = reusablePendingPurchase(purchase, pricing, nowMillis)

    /** Re-reads the balance; returns the amount just charged by the operator, or 0. */
    suspend fun refreshBalance(): Long {
        if (userCode == null) return 0L
        val account = accountId
        purchase?.takeIf { !requestSeen }?.let { pending ->
            // 확인 표시는 안내용이라 실패해도 다음 갱신 때 다시 본다.
            try { if (backend.purchaseRequestSeen(pending.id) && purchase?.id == pending.id) requestSeen = true }
            catch (e: CancellationException) { throw e } catch (_: Exception) {}
        }
        return try {
            val current = backend.balance()
            // 이전 잔고는 응답 직후에 읽는다("새로고침"과 겹쳐도 같은 충전을 두 번 세지 않게).
            // 이전 잔고를 모르면(앱을 켤 때 잔고만 못 읽음) 처음 읽는 것이라 충전으로 보지 않는다([refresh]와 같음).
            // 0으로 보면 남은 개수 전부를 방금 충전으로 알고 고른 일반을 초고속으로 바꿨다.
            val previous = balance
            balance = current
            if (previous == null) settleChargeRequest()
            val charged = if (previous == null || current == previous) 0L else {
                ledger = backend.ledger()
                noteCharge(previous, current)
            }
            // 충전 처리 뒤에 둔다: 여기 작업 읽기가 실패해도 방금 들어온 충전을 놓치지 않는다.
            markCheckedAfterPoll(account)
            charged
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            0L
        }
    }

    /**
     * 로그인 직후 [refresh]가 실패했어도 주기 확인에서 이 계정의 잔고·작업을 읽었으면 확인한 것으로 본다("어떻게 지울까요" 초고속 줄).
     * 작업을 아직 이 계정으로 읽지 못했으면 같이 읽고, 기다리는 사이 시작 등으로 이 계정 작업이 생겼으면 덮지 않는다.
     */
    private suspend fun markCheckedAfterPoll(account: String?) {
        if (checkedAccountId == account) return
        if (!jobForCurrentAccount) {
            val latest = try { backend.latestJob(account) }
                catch (e: CancellationException) { throw e } catch (_: Exception) { return }
            if (accountId != account) return
            if (!jobForCurrentAccount) job = latest
        }
        if (accountId == account) checkedAccountId = account
    }

    /**
     * 잔고가 늘었고 최근 장부 맨 앞이 충전이면 운영자 충전으로 보고 신청을 끝낸다. 충전된 개수, 아니면 0.
     * Refunds also raise the balance; only report operator charges.
     */
    private fun noteCharge(previous: Long, current: Long): Long {
        if (current <= previous || ledger.firstOrNull()?.kind != "charge") return 0L
        purchaseRequest = null
        purchase = null
        requestSeen = false
        justCharged = (justCharged ?: 0L) + (current - previous)
        // 충전을 마쳤으면 어느 길로 왔든 초고속으로 바꾼다(신청 창을 닫았어도, 전에 일반을 골랐어도).
        switchToFastAfterCharge()
        return current - previous
    }

    /**
     * 만든 충전 신청을 기기에 남긴다. 신청만으로는 초고속으로 바꾸지 않는다(남은 개수가 있는데 일반을 고른 사람이 신청만 열고
     * 송금하지 않으면 유료 초고속이 되면 안 된다). 앱이 꺼진 사이(카톡에 간 사이 휴대폰이 앱을 닫는다) 충전되면 다시 켤 때 [settleChargeRequest]가 바꾼다.
     */
    private fun rememberChargeRequest(purchase: CreditPurchase?) {
        purchase?.let { runCatching { storage.saveChargeRequestId(it.id) } }
    }

    private fun switchToFastAfterCharge() {
        serverOptOut = false
        runCatching { storage.saveChargeRequestId(null) }
    }

    /**
     * 잔고를 처음 읽을 때(이전 잔고를 몰라 충전을 잔고 차이로 알 수 없다) 남겨 둔 신청이 그사이 충전됐으면 초고속으로 바꾼다.
     * 대기 중이면 그대로 두고, 취소됐거나 찾을 수 없으면 잊는다. 읽지 못하면 다음에 다시 본다.
     */
    private suspend fun settleChargeRequest() {
        val id = runCatching { storage.chargeRequestId() }.getOrNull() ?: return
        val status = try { backend.purchaseProgress(id)?.first }
            catch (e: CancellationException) { throw e } catch (_: Exception) { return }
        when (status) {
            "credited" -> switchToFastAfterCharge()
            "pending" -> Unit
            else -> runCatching { storage.saveChargeRequestId(null) }
        }
    }

    /** Polls the job row until it settles, then reloads the balance the server refunded. */
    suspend fun pollActiveJob() {
        var settlingSince = 0L
        while (job?.isActive == true || job?.needsSettlement == true) {
            if (job?.needsSettlement != true) settlingSince = 0L
            else if (settlingSince == 0L) settlingSince = currentTimeMillis()
            val slow = jobStalled || (settlingSince != 0L && currentTimeMillis() - settlingSince > SETTLE_FAST_POLL_MILLIS)
            syncIntervalMillis = if (slow) STALLED_POLL_INTERVAL_MILLIS else JOB_POLL_INTERVAL_MILLIS
            syncWaitStartedAt = currentTimeMillis()
            delay(syncIntervalMillis)
            isSyncing = true
            try {
                // 잔고 조회가 서버에서 멈춘 작업을 정산한다(heartbeat 30분 기준).
                if (jobStalled || job?.needsSettlement == true) backend.balance()
                backend.latestJob(accountId)?.takeIf { it.id == job?.id }?.let { job = it; observeHeartbeat(it) }
                syncFailed = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep showing the last known row; the next poll retries.
                syncFailed = true
            } finally {
                isSyncing = false
            }
        }
        jobStalled = false
        syncFailed = false
        try {
            balance = backend.balance()
            ledger = backend.ledger()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun observeHeartbeat(row: ProxyJob) {
        val now = currentTimeMillis()
        if (row.id != observedJobId || row.heartbeatAtMillis != observedHeartbeat) {
            observedJobId = row.id
            observedHeartbeat = row.heartbeatAtMillis
            heartbeatChangedAt = now
        }
        jobStalled = row.status == "running" && now - heartbeatChangedAt > JOB_STALL_MILLIS
    }

    /** After a lost start response the job may exist server-side; show it instead of hiding it. */
    private suspend fun recoverActiveJob(): Boolean = try {
        backend.latestJob(accountId)?.takeIf { it.isActive }?.let {
            job = it
            showProgress = true
            // 시작 응답이 끊겼어도 작업은 시작됐다. 충전 탭의 "충전 완료 · 삭제 시작" 안내는 끝났다.
            justCharged = null
            true
        } ?: false
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /** 결과를 본 최근 작업 ID들. 기기에 남겨 앱을 다시 켜거나 계정을 오가도 같은 작업을 또 알리지 않는다. */
    var seenFinishedJobIds by mutableStateOf(parseSeenJobIds(runCatching { storage.seenFinishedJobId() }.getOrNull()))
        private set

    fun markJobSeen(jobId: String) {
        if (jobId in seenFinishedJobIds) return
        seenFinishedJobIds = addSeenJobId(seenFinishedJobIds, jobId)
        runCatching { storage.saveSeenFinishedJobId(seenFinishedJobIds.joinToString(",")) }
    }

    /** 초고속 후기를 이미 물었는지(보냈거나 건너뜀). 기기에 남겨 한 번만 묻는다. */
    var reviewAsked by mutableStateOf(runCatching { storage.fastReviewAsked() }.getOrDefault(true))
        private set

    /** 공개 후기 요약. 아직 못 읽었거나 이전 서버면 null. */
    var reviewSummary by mutableStateOf<FastReviewSummary?>(null)
        private set

    /** 첫 완료 작업 뒤 한 번만: 끝났고(잔고를 다 써서 멈춘 것도 완료) 실제로 지운 게 있을 때. */
    fun shouldAskReview(job: ProxyJob?): Boolean =
        job != null && shouldAskFastReview(reviewAsked, job.status, job.deletedCount)

    fun skipReview() = markReviewAsked()

    /**
     * 별점을 바로 저장한다. 저장됐거나(이미 남긴 사람 포함) 서버가 받지 않기로 확정했으면 다시 묻지 않는다.
     * 연결 실패처럼 다시 누르면 될 때만 오류 문구와 함께 별 고르기로 돌아간다.
     */
    suspend fun rateReview(jobId: String, rating: Int): Pair<FastReviewStep, String?> =
        reviewCall({ backend.submitFastReview(jobId, rating, "") }, ::stepAfterRating).also { (step, _) ->
            if (step != FastReviewStep.Stars) markReviewAsked()
        }

    /** 저장한 별점에 한마디를 붙인다. 다시 보내면 될 실패면 칸을 남긴다. */
    suspend fun addReviewBody(body: String): Pair<FastReviewStep, String?> =
        reviewCall({ backend.addFastReviewBody(body) }, ::stepAfterReviewBody)

    private suspend fun reviewCall(call: suspend () -> Unit, next: (String?) -> FastReviewStep): Pair<FastReviewStep, String?> = try {
        call()
        next(null) to null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val step = next((e as? ProxyCleanerException)?.code ?: "network")
        // 끝난 게 아니면(다시 누르면 될 때) 문구를 보여 준다.
        step to e.toProxyMessage().takeIf { step != FastReviewStep.Thanks }
    }

    /** 공개 후기 요약을 다시 읽는다. 보여 주기용이라 실패하면 마지막 값을 그대로 둔다. */
    suspend fun loadReviewSummary() {
        try {
            reviewSummary = backend.fetchFastReviewSummary()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun markReviewAsked() {
        reviewAsked = true
        runCatching { storage.saveFastReviewAsked() }
    }

    fun hasConsent(): Boolean = runCatching { storage.hasConsent() }.getOrDefault(false)

    fun saveConsent(): Boolean = runCatching { storage.saveConsent() }.isSuccess

    /** Returns a Korean error message, or null when the job was queued. */
    suspend fun start(deleteType: String, config: ProxyJobConfig, userId: String, password: String): String? =
        (submit(deleteType, config, userId, password) as? ProxyStartResult.Failed)?.message

    /** [start]와 같지만, 이번 요청을 서버가 받았는지와 이미 있던 작업을 찾아 보여 주는 것을 구분한다. */
    suspend fun submit(deleteType: String, config: ProxyJobConfig, userId: String, password: String): ProxyStartResult {
        if (isStarting) return ProxyStartResult.Failed(null)
        if (hasActiveJob) return ProxyStartResult.Failed(proxyCleanerErrorMessage("job_already_active"))
        isStarting = true
        accountId = userId
        // 끝난 작업의 삭제 제한 말머리 글을 지우는 시작이면, 시작된 뒤 원래 작업에 삭제 답을 보낸다.
        val restrictedSource = job?.takeIf { config.restrictedPostNumbers.isNotEmpty() }
            ?.let { previous -> previous.id to answersFor(previous).filterValues { it }.keys }
        backend.logEvent("proxy_start_click", mapOf("delete_type" to deleteType))
        return try {
            userCode = backend.ensureUserCode()
            val jobId = backend.startJob(deleteType, config, userId, password)
            // 충전 뒤 삭제를 시작했으니 충전 탭의 "충전 완료 · 삭제 시작" 안내는 끝났다.
            justCharged = null
            // Acceptance must survive a failed follow-up read so polling and cancellation retain the ID.
            job = ProxyJob(
                id = jobId, status = "queued", deleteType = deleteType,
                // 떼어 둔 개수는 서버 행을 읽어야 안다. 잔고를 넣으면 "남은 삭제 개수"가 잔고+잔고로 두 배가 된다.
                reservedCount = 0L, consumedCount = null,
                deletedCount = 0, skippedCount = 0, progress = 0f,
                galleriesDone = 0, galleriesTotal = 0, currentGallery = "",
                speedPerHour = 0, recentSpeedPerHour = 0, etaSeconds = 0L,
                statusMessage = "작업이 접수되었습니다. 진행 상태를 확인하고 있습니다.",
                logTail = emptyList(), cancelRequested = false, error = null
            )
            showProgress = true
            try {
                backend.logEvent("proxy_start_success", mapOf("delete_type" to deleteType))
                backend.latestJob(accountId)?.takeIf { it.id == jobId }?.let { job = it }
                balance = backend.balance()
                restrictedSource?.let { (previousId, galleries) ->
                    galleries.forEach { backend.answerRestricted(previousId, it, true) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The job is already queued; pollActiveJob retries without submitting it again.
            }
            ProxyStartResult.Started
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is ProxyCleanerException && e.code in setOf("network", "job_already_active") && recoverActiveJob()) ProxyStartResult.Recovered
            else ProxyStartResult.Failed(e.toProxyMessage(), maybeStarted = !(e is ProxyCleanerException && e.isDefiniteRefusal()))
        } finally {
            isStarting = false
        }
    }

    suspend fun cancel(): String? {
        val jobId = job?.id ?: return null
        if (isCancelling) return null
        isCancelling = true
        return try {
            backend.cancelJob(jobId)
            job = backend.latestJob(accountId) ?: job
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.toProxyMessage()
        } finally {
            isCancelling = false
        }
    }

    fun logEvent(name: String) = backend.logEvent(name)

    fun countStep(step: FunnelStep) = backend.countStep(step)
}

sealed interface ProxyStartResult {
    /** 서버가 이번 요청으로 새 작업을 받았다. */
    data object Started : ProxyStartResult
    /** 응답을 놓쳤거나 이미 돌던 작업을 찾아 보여 준다. 이번 요청이 받아졌는지는 모른다. */
    data object Recovered : ProxyStartResult
    /**
     * 시작하지 못했다. 이미 시작하는 중이면 [message]가 null이다.
     * [maybeStarted]면 응답이 끊기거나 서버 오류라, 서버가 이미 받았거나 다른 작업이 돌고 있을 수 있다.
     */
    data class Failed(val message: String?, val maybeStarted: Boolean = false) : ProxyStartResult
}

/** 서버가 요청을 분명히 거절했다(받지 않았다). 응답이 끊겼거나 서버 오류·이미 진행 중인 작업이면 받았을 수도 있다. */
private fun ProxyCleanerException.isDefiniteRefusal(): Boolean =
    code !in setOf("network", "invalid_server_response", "job_already_active") && !code.startsWith("http_5")

private fun Exception.toProxyMessage(): String = when (this) {
    is ProxyCleanerException -> proxyCleanerErrorMessage(code)
    is IllegalArgumentException -> "삭제 조건을 확인해 주세요."
    else -> proxyCleanerErrorMessage("unknown")
}

/**
 * [createPurchase][ProxyCleanerController.createPurchase]가 대기 신청을 다시 쓰는 조건: 만료까지 [REUSE_MIN_REMAINING_MILLIS] 넘게 남았고
 * 지금 가격으로 같은 금액(가격을 모르면 금액은 보지 않는다). 아니면 null — 같은 개수로 충전해도 새 신청이 생기므로 시트는 신청이 없는 것처럼 연다.
 */
internal fun reusablePendingPurchase(purchase: CreditPurchase?, pricing: ProxyCleanerPricing?, nowMillis: Long): CreditPurchase? =
    purchase?.takeIf { p ->
        (p.expiresAtMillis?.let { it - nowMillis >= REUSE_MIN_REMAINING_MILLIS } ?: true) &&
            (pricing == null || pricing.calculateQuote(p.requestedCount, 0).finalPrice == p.amountWon)
    }

/** 초고속 삭제가 끝났을 때 알림 문구. Android 백그라운드 확인과 PC 트레이 알림이 같이 쓴다. */
fun proxyJobFinishedMessage(job: ProxyJob): String {
    val deleted = "${formatNumber(job.deletedCount.toLong())}개"
    return when (job.status) {
        "completed" -> "초고속 삭제 완료 · $deleted 삭제했어요"
        "cancelled" -> "초고속 삭제를 중단했어요 · $deleted 삭제했어요"
        else -> "초고속 삭제가 멈췄어요 · $deleted 삭제했어요. 앱에서 확인해 주세요."
    }
}

/**
 * "문의하기"가 오픈채팅을 열기 전에 복사하는 양식. 운영자가 사용자 코드·버전·기기를 다시 묻지 않게 한다.
 * 로그인 정보·쿠키·디시 아이디·갤러리·삭제 조건은 넣지 않는다. [job]의 오류 문구는 앱이 아는 문구로만 바꿔 받은 것이다.
 */
fun contactForm(userCode: String?, appVersion: String, device: String, job: ProxyJob?, stalled: Boolean): String = buildString {
    appendLine("디시클리너 문의")
    appendLine("문의용 내 번호 ${userCode ?: "없음"} · v$appVersion · $device")
    job?.let {
        val status = when {
            it.isActive && stalled -> "멈춤"
            it.status == "queued" -> "대기 중"
            it.status == "running" -> "삭제 중"
            it.stoppedByBalance -> "충전한 개수를 다 씀"
            it.status == "completed" -> "완료"
            it.status == "failed" -> "실패"
            it.status == "cancelled" -> "중단"
            else -> "알 수 없음"
        }
        appendLine(listOfNotNull("마지막 초고속 작업: $status", "${formatNumber(it.deletedCount.toLong())}개 지움", it.error).joinToString(" · "))
    }
    append("(문의 내용)")
}

/** 첫 완료 작업 뒤 한 번만: 아직 안 물었고, 끝났고(잔고를 다 써서 멈춘 것도 완료), 실제로 지운 게 있을 때. */
internal fun shouldAskFastReview(asked: Boolean, status: String, deletedCount: Int): Boolean =
    !asked && status == "completed" && deletedCount > 0

/**
 * 서버가 이 후기를 받지 않기로 확정한 거절이면 true(다시 묻지 않음). 연결 실패·서버 오류·후기 함수가 아직 없는 서버
 * (앱이 서버보다 먼저 나간 경우)·로그인 풀림 등 나머지는 묻기를 남겨 다음에 다시 보낼 수 있게 한다.
 * 이미 남긴 사람은 서버가 오류 없이 already_reviewed를 준다.
 */
internal fun reviewRejectedForGood(code: String): Boolean = code == "review_not_allowed" || code == "invalid_rating"

/** 후기 카드 단계: 별 고르기 → (별 저장됨) 한마디 남기기 → 고마워요. */
enum class FastReviewStep { Stars, Body, Thanks }

/** 별 저장 뒤 단계. [errorCode]가 null이면 저장됨(이미 남긴 사람 포함). 확정 거절은 끝, 나머지 실패는 별을 다시 누르게. */
internal fun stepAfterRating(errorCode: String?): FastReviewStep = when {
    errorCode == null -> FastReviewStep.Body
    reviewRejectedForGood(errorCode) -> FastReviewStep.Thanks
    else -> FastReviewStep.Stars
}

/** 한마디 붙인 뒤 단계. 붙일 곳이 없는 서버(이전 서버·후기 없음)면 그냥 끝내고, 나머지 실패는 칸을 남긴다. */
internal fun stepAfterReviewBody(errorCode: String?): FastReviewStep = when (errorCode) {
    null, "server_upgrade_required", "review_not_found" -> FastReviewStep.Thanks
    else -> FastReviewStep.Body
}

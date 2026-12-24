package com.dccleaner.app.ui.proxy

import com.dccleaner.app.model.formatWon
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
import com.dccleaner.app.model.PROXY_LOGIN_FAILED_MESSAGE
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.model.ProxyJobConfig
import com.dccleaner.app.model.PurchaseActivity
import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.model.addSeenJobId
import com.dccleaner.app.model.parseSeenJobIds
import com.dccleaner.app.model.proxyCleanerErrorMessage
import com.dccleaner.app.model.proxyStartErrorMessage
import com.dccleaner.app.platform.FastReviewSummary
import com.dccleaner.app.platform.FunnelStep
import com.dccleaner.app.platform.ProxyCleanerBackend
import com.dccleaner.app.platform.ProxyCleanerStorage
import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.platform.generateDeleteTaskId
import com.dccleaner.app.ui.dialog.formatNumber
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

private const val JOB_POLL_INTERVAL_MILLIS = 3_000L
private const val STALLED_POLL_INTERVAL_MILLIS = 30_000L
private const val JOB_STALL_MILLIS = 5 * 60_000L
/** 끝남 알림을 누른 뒤 결과 창을 열어 줄 때까지 기다리는 최대 시간(로그인·작업 읽기). */
private const val JOB_RESULT_REQUEST_MILLIS = 2 * 60_000L
/** 중단 뒤 러너는 보통 몇 초 안에 정산한다. 이 시간 동안은 자주 보고, 넘기면(러너가 죽음) 느리게 본다. */
private const val SETTLE_FAST_POLL_MILLIS = 2 * 60_000L
private const val MAX_PURCHASE_COUNT = 10_000_000
/** 서버가 한 작업에 받는 restricted_post_numbers 최대 개수. */
private const val MAX_RESTRICTED_POST_NUMBERS = 1_000
/** 다시 쓸 대기 신청은 만료까지 이만큼은 남아야 한다. 신청서를 보내고 송금할 시간, 기기 시계 오차를 감안한다. */
internal const val REUSE_MIN_REMAINING_MILLIS = 60 * 60_000L
/** 서버(credit_purchases.expires_at 기본값)가 신청을 받아 두는 시간. */
private const val PURCHASE_VALID_MILLIS = 24 * 60 * 60_000L
/** 충전하기를 눌렀는데 잔고를 모를 때 읽기를 기다리는 최대 시간. */
private const val BALANCE_WAIT_MILLIS = 5_000L

/** UI state for credits and the server-side proxy job. Deletion never runs in this app. */
@Stable
class ProxyCleanerController(
    private val backend: ProxyCleanerBackend,
    private val storage: ProxyCleanerStorage,
    private val fetchPricing: suspend () -> ProxyCleanerPricing? = { fetchProxyCleanerPricing() }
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

    // 도는 작업은 잔고에서 조금씩 떼어 두고 지우는 만큼 다시 떼어 간다. 그동안 잔고가 0으로 보여도 작업은 남은 몫을 지운다(정산을 기다리는 동안도 같다).
    val canRunOnServer: Boolean
        get() = jobBusy || (balance ?: 0L) >= 1L

    /**
     * 말머리 질문을 물어도 되는지. 끝난 작업의 글은 새 작업으로 지우므로, 남은 개수가 없거나 정산을 기다리는 동안에는
     * "삭제"를 눌러도 시작하지 못해 닫을 수 없는 같은 창이 계속 뜬다. 충전·정산 뒤에 묻는다.
     */
    val canAskRestricted: Boolean
        get() = jobForCurrentAccount && (hasActiveJob || (!jobSettling && (balance ?: 0L) >= 1L))

    val runOnServer: Boolean
        get() = canRunOnServer && !serverOptOut
    var showProgress by mutableStateOf(false)

    /** 끝남 알림을 눌러 결과를 보려는 작업 ID. 이 계정 작업을 읽어 같은 작업이면 진행 창(결과)을 연다([openRequestedJobResult]). */
    var jobResultRequest by mutableStateOf<String?>(null)
        private set
    private var jobResultRequestedAt = 0L

    fun requestJobResult(jobId: String, nowMillis: Long = currentTimeMillis()) {
        jobResultRequest = jobId
        jobResultRequestedAt = nowMillis
        openRequestedJobResult(nowMillis)
    }

    /**
     * 요청한 작업의 결과 창을 열 때가 됐으면 연다. 로그인 전이거나 이 계정 작업을 아직 읽는 중이면 기다리고(앱을 새로 켜 들어온 경우),
     * 읽었는데 다른 작업이면(다른 계정·새 작업) 요청을 버린다. 누른 지 [JOB_RESULT_REQUEST_MILLIS]가 지났으면 열지 않고 버린다
     * (한참 뒤 읽기가 성공하는 순간 뜻밖에 뜨지 않게). 화면이 계정·작업·읽기 상태가 바뀔 때 부른다.
     */
    fun openRequestedJobResult(nowMillis: Long = currentTimeMillis()) {
        val request = jobResultRequest ?: return
        if (nowMillis - jobResultRequestedAt > JOB_RESULT_REQUEST_MILLIS) {
            jobResultRequest = null
            return
        }
        if (accountId == null || isRefreshing || !jobForCurrentAccount || checkedAccountId != accountId) return
        if (job?.id == request) showProgress = true
        jobResultRequest = null
    }

    /** 이 계정의 초고속 작업이 돈다(queued·running). 계정을 바꾸고 아직 새로 읽지 못한 예전 계정 작업은 보지 않는다. */
    val hasActiveJob: Boolean
        get() = jobForCurrentAccount && job?.isActive == true

    /**
     * 마지막으로 읽은 작업이 돈다(계정 상관없이). 잔고는 계정 여러 개가 함께 쓰고 도는 작업이 잔고를 떼어 가므로,
     * 잔고 0을 풀이할 때와 원격 삭제가 끝났는지 볼 때만 쓴다.
     */
    val anyJobActive: Boolean
        get() = job?.isActive == true

    /** 이 계정 작업이 중단 뒤 정산을 기다린다. 서버는 이때도 새 시작을 받지 않는다(job_already_active). */
    val jobSettling: Boolean
        get() = jobForCurrentAccount && job?.needsSettlement == true

    /** 이 계정 작업에 중단을 요청했고 아직 돈다(러너가 멈추는 중). 진행 창처럼 클리너 탭도 "중단하는 중"으로 보이고 다른 방식으로 바꾸지 않는다. */
    val jobStopping: Boolean
        get() = hasActiveJob && (isCancelling || job?.cancelRequested == true)

    /** 이 계정의 직전 작업이 로그인 실패로 끝났다. 비밀번호를 바꾼 사람이 로그인 때 비밀번호로 다시 시작하지 않게 다음 시작에서 묻는다. */
    val lastJobLoginFailed: Boolean
        get() = jobForCurrentAccount && job?.let { !it.isActive && it.error == PROXY_LOGIN_FAILED_MESSAGE } == true

    /** 이 계정 작업이 돌거나 정산을 기다린다. 화면은 이 동안 새 시작을 막고 "진행 중"·"마무리 중"을 보인다. */
    val jobBusy: Boolean
        get() = hasActiveJob || jobSettling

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

    /** 서버가 보낸 말머리 글이 한도만큼 찼다: 더 있었을 수 있고, 지우기로 해도 이만큼만 지운다. */
    val restrictedCapped: Boolean
        get() = (job?.restrictedPending?.sumOf { it.postNumbers.size } ?: 0) >= MAX_RESTRICTED_POST_NUMBERS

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
                val account = accountId
                backend.latestJob(account)?.takeIf { it.id == seen.id }?.also { if (accountId == account) job = it } ?: seen
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                seen
            }
        }
        val answers = answersFor(current)
        // 끝난 작업의 "모든 갤러리"는 아직 답하지 않은 갤러리마다 따로 답한다. 하나로 보내면 이미 "삭제"로 답한 갤러리까지
        // 서버가 건너뛰기로 지우고, 삭제 작업 시작에 실패했을 때 그 갤러리를 다시 묻지 못한다.
        val targets = if (!current.isActive && gallery == RESTRICTED_ALL_GALLERIES)
            current.restrictedPending.map { it.key }.filter { it !in answers } else listOf(gallery)
        // 끝난 작업에서 다시 답하면 진행 중에 보낸 답(러너가 못 받음)은 이 답으로 바뀐다. 빼지 않으면 새 답도 걸러져 같은 질문이 계속 뜬다.
        if (!current.isActive) answeredWhileRunning = answeredWhileRunning?.let { (id, galleries) -> id to (galleries - targets.toSet() - gallery) }
        restrictedAnswers = current.id to answers + targets.associateWith { delete }
        if (current.isActive) {
            answeredWhileRunning = current.id to
                (answeredWhileRunning?.takeIf { it.first == current.id }?.second.orEmpty() + gallery)
        }
        if (current.isActive || !delete) {
            try {
                targets.forEach { backend.answerRestricted(current.id, it, delete) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 답한 갤러리는 답 없음으로 되돌려 다시 묻는다(진행 중에 한 옛 답이 되살아나 지우지 않게).
                restrictedAnswers = current.id to (answers - targets.toSet())
                return emptyList<String>() to e.toProxyMessage()
            }
        }
        if (current.isActive || restrictedPending.isNotEmpty()) return emptyList<String>() to null
        val all = answersFor(current)
        // 서버가 한 작업에 1,000개까지 받으므로 넘는 글은 빠진다(확인 창이 [restrictedCapped]로 알린다, 다시 지우면 또 묻는다).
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
        pricing = fetchPricing()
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
            // 진행 중인 신청은 서버의 신청 상태로 본다(잔고 차이는 도는 작업·정산과 겹치면 틀린다). 모를 때만 잔고 차이로.
            if (purchaseCharge() == null) { if (previous != null) noteCharge(previous, current) else settleChargeRequest() }
            // 기다리는 사이 계정이 바뀌었으면 앞 계정의 작업을 새 계정 것으로 붙이지 않는다.
            val latest = backend.latestJob(account)
            if (accountId == account) job = latest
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

    /**
     * 남은 삭제 개수를 아직 못 읽었으면 읽는다(도는 새로고침이 있으면 그걸 기다린다). [timeoutMillis] 안에 읽었으면 true.
     * 잔고를 모른 채 충전 시트를 열면 이미 남은 개수가 있어도 계정 전체를 충전하라고 보여서, 시트를 열기 전에 부른다.
     */
    suspend fun ensureBalance(timeoutMillis: Long = BALANCE_WAIT_MILLIS): Boolean {
        if (balance != null) return true
        withTimeoutOrNull(timeoutMillis) {
            while (isRefreshing) delay(100)
            if (balance == null) refresh()
        }
        return balance != null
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
    // 이어 쓸 수 없는 신청 때문에 요청 ID를 버린 그 신청의 ID([createPurchase]).
    private var droppedRequestFor: String? = null

    suspend fun createPurchase(requestedCount: Int): Pair<CreditPurchase?, String?> {
        if (isCreatingPurchase) return null to "충전 금액을 확인하고 있어요."
        justCharged = null
        // 새 신청은 상태로 알아챈다. 남은 표시가 나중의 다른 충전을 잘못 건너뛰지 않게 지운다.
        statusCharge = null
        if (requestedCount <= 0) return null to "삭제할 개수를 입력해 주세요."
        if (requestedCount > MAX_PURCHASE_COUNT) return null to proxyCleanerErrorMessage("invalid_requested_count")
        // 만료된 신청은 서버가 같은 요청 ID를 거절한다(purchase_expired). 미리 비워 처음부터 새 신청을 만든다.
        clearExpiredPurchase()
        // 이어 쓸 수 없는 신청(만료가 가깝거나 가격이 바뀜)의 요청 ID를 다시 보내면 서버가 그 신청을 그대로 돌려준다.
        // 화면은 이때 "새로 충전"으로 보내므로 새 ID로 새 신청을 만든다(응답을 놓쳐 신청이 없을 때만 같은 ID를 다시 쓴다).
        // 그 신청마다 한 번만 버린다. 새 신청의 응답을 놓쳐 다시 누르면 방금 만든 요청 ID를 다시 보내 중복 신청을 막는다.
        val stale = purchase?.takeIf { reusablePurchase() == null }
        if (stale != null && droppedRequestFor != stale.id) { purchaseRequest = null; droppedRequestFor = stale.id }
        isCreatingPurchase = true
        return try {
            userCode = userCode ?: backend.createUserCode()
            // 앱을 다시 켰어도 같은 개수로 만들어 둔 대기 신청이 화면과 같은 기준([reusablePendingPurchase])으로 이어 쓸 만하면 그걸 쓴다.
            // 확인 안 된 신청은 1시간 넘게 남고 지금 가격과 같은 금액일 때만, 운영자가 확인한 신청은 만료 10분 전까지.
            if (purchaseRequest?.first != requestedCount &&
                restorePendingPurchase(requestedCount, SEEN_REUSE_MIN_REMAINING_MILLIS) { p, seen ->
                    reusablePendingPurchase(p, pricing, currentTimeMillis(), seen) != null
                }) {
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
            // 앱을 켜 둔 채 가격이 바뀌면 서버는 새 가격으로 만든다. 가격을 다시 읽지 않으면 방금 만든 신청을 "가격이 바뀌어 새로 충전"으로 거꾸로 안내한다.
            // 신청을 기억한 뒤에 읽는다(읽는 동안 취소돼도 신청을 잃지 않게). 가격을 모르면 금액을 견주지 않으니 읽지 않는다.
            val shown = pricing
            if (shown != null && shown.calculateQuote(confirmed.requestedCount, 0).finalPrice != confirmed.amountWon) {
                fetchPricing()?.let { pricing = it; pricingFailed = false }
            }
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
        requestedCount: Int?, minRemainingMillis: Long, accept: (CreditPurchase, Boolean) -> Boolean = { _, _ -> true }
    ): Boolean {
        val (pending, seen) = try { backend.pendingPurchase(requestedCount, minRemainingMillis) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: return false
        // 앱을 켜 둔 사이 가격이 바뀌면 서버 신청 금액이 앱 가격과 달라, 같은 개수로 다시 눌러도 "이어 쓸 수 없음"으로 보고
        // 대기 신청을 하나 더 만든다(둘이면 자동 충전이 멈춘다). 금액이 다르면 가격부터 다시 읽는다.
        pricing?.let { shown ->
            if (shown.calculateQuote(pending.requestedCount, 0).finalPrice != pending.amountWon) fetchPricing()?.let { pricing = it; pricingFailed = false }
        }
        if (!accept(pending, seen)) return false
        if (pending.id != purchase?.id) purchaseRequest = null
        purchase = pending
        requestSeen = seen
        return true
    }

    /** 같은 개수로 충전하면 [createPurchase]가 다시 쓸 대기 신청. 충전 시트는 이것만 이어 쓴다고 알린다. */
    fun reusablePurchase(nowMillis: Long = currentTimeMillis()): CreditPurchase? = reusablePendingPurchase(purchase, pricing, nowMillis, requestSeen)

    /** Re-reads the balance; returns the amount just charged by the operator, or 0. */
    suspend fun refreshBalance(): Long {
        if (userCode == null) return 0L
        val account = accountId
        return try {
            val current = backend.balance()
            // 이전 잔고는 응답 직후에 읽는다("새로고침"과 겹쳐도 같은 충전을 두 번 세지 않게).
            // 이전 잔고를 모르면(앱을 켤 때 잔고만 못 읽음) 처음 읽는 것이라 충전으로 보지 않는다([refresh]와 같음).
            // 0으로 보면 남은 개수 전부를 방금 충전으로 알고 고른 일반을 초고속으로 바꿨다.
            val previous = balance
            balance = current
            if (previous == null) settleChargeRequest()
            // 진행 중인 신청은 서버의 신청 상태로 본다(확인 표시도 같이). 초고속이 돌며 충전분을 떼어 가거나 정산과 겹치면
            // 잔고 차이·장부 맨 앞으로는 충전을 적게 세거나 놓쳤다. 상태를 모를 때(신청 없음·이전 서버·읽기 실패)만 잔고 차이로 본다.
            val credited = purchaseCharge()
            val charged = when {
                credited != null -> credited
                previous == null || current == previous -> 0L
                else -> {
                    ledger = backend.ledger()
                    noteCharge(previous, current)
                }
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
        val top = ledger.firstOrNull()
        if (current <= previous || top?.kind != "charge") return 0L
        // 신청 상태로 이미 센 충전이 잔고 차이로 다시 보이면(상태를 먼저 보고 잔고를 늦게 읽음) 또 세지 않는다.
        if (top == countedCharge) return 0L
        // 상태로 세고 그 장부 줄을 아직 모른다(장부를 읽는 중·읽기 실패). 같은 개수의 충전이면 그 충전으로 보고 한 번 건너뛴다.
        statusCharge?.let { counted ->
            if (current - previous == counted || top.delta == counted) {
                statusCharge = null
                countedCharge = top
                return 0L
            }
        }
        return finishCharge(current - previous)
    }

    /** 신청 상태로 센 충전의 장부 줄. 다음 확인의 잔고 차이가 같은 충전을 또 세지 않게 한다. */
    private var countedCharge: CreditLedgerEntry? = null
    /** 신청 상태로 센 충전 개수 중 장부 줄([countedCharge])을 아직 모르는 것. 장부를 기다리기 전에 세운다. */
    private var statusCharge: Long? = null

    /**
     * 진행 중인 신청([purchase])의 서버 상태를 읽는다(운영자 확인 표시도 함께 갱신). 충전됐으면 신청을 끝내고 신청한 개수를,
     * 기다리는 사이 다른 확인이 이 신청을 끝냈으면 0을 돌려준다. 그 밖(신청 없음·아직 대기·상태 모름)은 null이라 부르는 쪽이
     * 잔고 차이로 본다: 이 신청이 대기 중이어도 이전 신청·직접 지급 같은 다른 충전은 잔고 차이로만 알 수 있다.
     */
    private suspend fun purchaseCharge(): Long? {
        val pending = purchase ?: return null
        val progress = try { backend.purchaseProgress(pending.id) }
            catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        // 기다리는 사이 다른 확인이 이 신청을 끝냈거나 새 신청으로 바뀌었다(같은 충전을 두 번 세지 않는다).
        if (purchase?.id != pending.id) return 0L
        if (progress == null) {
            // 상태를 모르는 서버: 확인 표시만 예전처럼 읽는다. 안내용이라 실패해도 다음 갱신 때 다시 본다.
            if (!requestSeen) try { if (backend.purchaseRequestSeen(pending.id) && purchase?.id == pending.id) requestSeen = true }
                catch (e: CancellationException) { throw e } catch (_: Exception) {}
            return null
        }
        val (status, seen) = progress
        if (status != "credited") {
            if (seen) requestSeen = true
            return null
        }
        finishCharge(pending.creditedCount)
        // 장부를 기다리기 전에 표시를 세운다: 그 사이 다른 확인(신청은 이미 비었다)이 잔고 차이로 같은 충전을 또 세지 않게.
        statusCharge = pending.creditedCount
        // 장부를 다시 읽어 이 충전 줄을 기억한다. 실패·취소면 표시가 남아 다음 잔고 차이 한 번을 건너뛴다.
        try {
            val read = backend.ledger()
            ledger = read
            read.firstOrNull { it.kind == "charge" }?.let { line ->
                // 기다리는 사이 다른 확인이 표시로 건너뛰며 이미 기억했으면 그대로 둔다.
                if (statusCharge != null) { countedCharge = line; statusCharge = null }
            }
        } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        return pending.creditedCount
    }

    /** 충전을 확인했다: 신청을 끝내고 충전 탭 안내에 [count]를 더한다. */
    private fun finishCharge(count: Long): Long {
        purchaseRequest = null
        purchase = null
        requestSeen = false
        justCharged = (justCharged ?: 0L) + count
        // 충전을 마쳤으면 어느 길로 왔든 초고속으로 바꾼다(신청 창을 닫았어도, 전에 일반을 골랐어도).
        switchToFastAfterCharge()
        return count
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
            delay(if (slow) STALLED_POLL_INTERVAL_MILLIS else JOB_POLL_INTERVAL_MILLIS)
            try {
                // 잔고 조회가 서버에서 멈춘 작업을 정산한다(heartbeat 30분 기준).
                if (jobStalled || job?.needsSettlement == true) backend.balance()
                val account = accountId
                backend.latestJob(account)?.takeIf { it.id == job?.id && accountId == account }?.let { job = it; observeHeartbeat(it) }
                syncFailed = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep showing the last known row; the next poll retries.
                syncFailed = true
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
        val account = accountId
        backend.latestJob(account)?.takeIf { it.isActive && accountId == account }?.let {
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
        if (jobBusy) return ProxyStartResult.Failed(proxyCleanerErrorMessage("job_already_active"))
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
            // 기다리는 사이 계정이 바뀌었어도 이 작업은 시작한 계정의 것이다.
            jobRow = userId to ProxyJob(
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
            // 원래 작업에 삭제 답을 먼저 보낸다(아래 읽기가 실패해도 서버 대기 목록에 남지 않게).
            try {
                restrictedSource?.let { (previousId, galleries) ->
                    galleries.forEach { backend.answerRestricted(previousId, it, true) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
            try {
                backend.logEvent("proxy_start_success", mapOf("delete_type" to deleteType))
                val account = accountId
                backend.latestJob(account)?.takeIf { it.id == jobId && accountId == account }?.let { job = it }
                balance = backend.balance()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The job is already queued; pollActiveJob retries without submitting it again.
            }
            ProxyStartResult.Started
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 게이트웨이 오류(코드가 제각각)나 깨진 응답은 거절과 구분되지 않아, 어떤 실패든 서버에 들어간 작업부터 찾는다.
            if (recoverActiveJob()) ProxyStartResult.Recovered
            else ProxyStartResult.Failed(if (e is ProxyCleanerException) proxyStartErrorMessage(e.code, config) else e.toProxyMessage(),
                maybeStarted = !(e is ProxyCleanerException && e.isDefiniteRefusal()))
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
            // 아래 읽기가 실패해도 "삭제 중"으로 돌아가 보이지 않게 먼저 반영한다. 그사이 계정이 바뀌었어도 붙은 계정은 그대로 둔다.
            jobRow = jobRow.let { (account, row) -> account to if (row?.id == jobId) row.copy(cancelRequested = true) else row }
            try {
                val account = accountId
                backend.latestJob(account)?.let { if (accountId == account) job = it }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // 서버가 중단을 받았다. 상태는 다음 주기 확인(pollActiveJob)이 읽는다.
            }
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
/** 운영자가 확인한 신청을 이어 쓰려면 만료까지 남아야 하는 시간(송금·승인 여유). */
internal const val SEEN_REUSE_MIN_REMAINING_MILLIS = 10 * 60_000L

internal fun reusablePendingPurchase(purchase: CreditPurchase?, pricing: ProxyCleanerPricing?, nowMillis: Long,
                                     seen: Boolean = false): CreditPurchase? =
    purchase?.takeIf { p ->
        // 운영자가 메시지를 확인해 송금만 남았으면(seen) 만료 전까지 그 금액으로 승인된다. 송금 직전인 사람을 새 충전으로 보내지 않는다.
        // 그래도 만료 직전 송금은 승인 전에 만료될 수 있어 몇 분은 남긴다.
        if (seen) return@takeIf p.expiresAtMillis?.let { it - nowMillis >= SEEN_REUSE_MIN_REMAINING_MILLIS } ?: true
        (p.expiresAtMillis?.let { it - nowMillis >= REUSE_MIN_REMAINING_MILLIS } ?: true) &&
            (pricing == null || pricing.calculateQuote(p.requestedCount, 0).finalPrice == p.amountWon)
    }

/** 이어 쓸 수 없는 신청 카드의 제목·이유 줄. [warn]이면 이유 줄을 경고 색으로(가격이 내린 건 나쁜 소식이 아니다). */
internal data class StaleRequestNote(val title: String, val reason: String, val warn: Boolean, val priceChanged: Boolean = false)

/**
 * 만료 전인데 이어 쓸 수 없는 신청([reusablePendingPurchase]가 null)의 충전 탭 카드 제목·이유. 충전 탭도 3줄·충전 시트와 같은 기준으로
 * "충전 이어서 하기" 대신 새 충전으로 보낸다. 이어 쓸 수 있거나 신청이 없거나 이미 만료됐으면 null.
 */
internal fun pendingNotReusableNote(purchase: CreditPurchase?, pricing: ProxyCleanerPricing?, nowMillis: Long,
                                    seen: Boolean = false): StaleRequestNote? {
    if (purchase == null || reusablePendingPurchase(purchase, pricing, nowMillis, seen) != null) return null
    if (purchase.expiresAtMillis?.let { it <= nowMillis } == true) return null
    // 확인된 신청은 가격과 상관없이 이어 쓰므로, 못 쓰게 된 까닭은 만료뿐이다.
    val newWon = pricing?.calculateQuote(purchase.requestedCount, 0)?.finalPrice
    if (!seen && newWon != null && newWon != purchase.amountWon) {
        // 새 금액을 같이 말해야 이전 금액과 견줄 수 있다. 내렸으면 좋은 소식을 제목으로.
        val reason = "같은 ${formatNumber(purchase.requestedCount.toLong())}개가 이제 ${formatWon(newWon.toDouble())}이에요"
        return if (newWon < purchase.amountWon) StaleRequestNote("더 싸게 새로 충전할 수 있어요", reason, warn = false, priceChanged = true)
        else StaleRequestNote("가격이 바뀌어 새로 충전해야 해요", reason, warn = true, priceChanged = true)
    }
    // 남은 분을 말하면 "그 안에 보내면 되겠다"로 읽혀(채점 여러 번) "곧"으로 쓴다. 할 일이 아니라 사정이라 경고 색을 쓰지 않는다.
    return StaleRequestNote("이전 신청이 곧 자동 취소돼요", "운영자 확인까지 시간이 모자라 이어서 송금할 수 없어요", warn = false)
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
        appendLine(listOfNotNull("마지막 초고속 작업: $status", "${formatNumber(it.deletedCount.toLong())}개 지움", it.shownError).joinToString(" · "))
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

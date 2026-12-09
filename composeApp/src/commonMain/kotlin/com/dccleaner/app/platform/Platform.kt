package com.dccleaner.app.platform

import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.CreditLedgerEntry
import com.dccleaner.app.model.CreditPurchase
import com.dccleaner.app.model.ProxyCleanerException
import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.model.ProxyJobConfig
import com.dccleaner.app.model.PurchaseActivity
import com.dccleaner.app.model.RemoteBannerConfig

enum class PlatformFamily {
    Android,
    Desktop
}

data class RuntimePlatform(
    val family: PlatformFamily,
    val name: String,
    val appDataDescription: String
)

interface ExternalNavigator {
    fun openUrl(url: String): Boolean
}

interface SecureAccountRepository {
    fun getSavedAccountIds(): List<String>
}

interface ProxyCleanerStorage {
    /** Returns null only when no token was ever saved; throws when secure storage can't be read. */
    fun readRefreshToken(): String?
    fun writeRefreshToken(token: String)
    fun hasConsent(): Boolean
    fun saveConsent()
    /** 결과를 본 초고속 작업 ID들을 쉼표로 이은 값(클리너 탭 "지난 초고속 삭제" 안내를 한 번만 띄운다). 예전 판은 ID 하나. 저장 못 하는 곳은 늘 null. */
    fun seenFinishedJobId(): String? = null
    fun saveSeenFinishedJobId(jobId: String) = Unit
    /** 초고속 후기를 이미 물었는지(보냈거나 건너뜀). 한 기기에 한 번만 묻는다. 저장 못 하는 곳은 묻지 않게 true. */
    fun fastReviewAsked(): Boolean = true
    fun saveFastReviewAsked() = Unit
    /** "어떻게 지울까요"·시작 창에서 초고속을 끄고 다른 방식을 골랐는지. 고른 적 없거나 저장 못 하는 곳은 false(초고속 기본). */
    fun fastOptOut(): Boolean = false
    fun saveFastOptOut(off: Boolean) = Unit
    /** 이 기기에서 만든 충전 신청 중 아직 충전 여부를 모르는 것. 충전되면 초고속으로 바꾼다(앱이 꺼진 사이 충전돼도). 저장 못 하는 곳은 null. */
    fun chargeRequestId(): String? = null
    fun saveChargeRequestId(id: String?) = Unit
}

interface ProxyCleanerBackend {
    /** Reads require an existing account and throw ProxyCleanerException("no_account") otherwise. */
    suspend fun ensureUserCode(): String
    /** Creates the anonymous account if needed; only called when the user starts charging. */
    suspend fun createUserCode(): String
    /** Available deletion count. Never falls back to the legacy won balance RPC. */
    suspend fun balance(): Long
    suspend fun createPurchase(requestedCount: Int, requestId: String): CreditPurchase
    /** 운영자가 오픈채팅에서 이 신청서를 확인했는지. 이전 서버처럼 알 수 없으면 false. */
    suspend fun purchaseRequestSeen(purchaseId: String): Boolean = false
    /** 신청의 상태(pending/credited/cancelled)와 운영자가 신청서를 확인했는지. 신청을 못 찾거나 이전 서버처럼 알 수 없으면 null. */
    suspend fun purchaseProgress(purchaseId: String): Pair<String, Boolean>? = null
    /**
     * 아직 대기 중인(만료까지 [minRemainingMillis] 넘게 남은·미충전) 가장 최근 신청과 운영자가 신청서를 확인했는지.
     * [requestedCount]가 있으면 그 개수의 신청만. 앱을 다시 켜도 만들어 둔 신청을 이어 쓴다. 이전 서버처럼 알 수 없으면 null.
     */
    suspend fun pendingPurchase(requestedCount: Int? = null, minRemainingMillis: Long = 0L): Pair<CreditPurchase, Boolean>? = null
    suspend fun ledger(): List<CreditLedgerEntry>
    /** 모든 사용자의 최근 실제 충전 활동. 계정이 없어도 읽는다. 이전 서버처럼 알 수 없으면 null. */
    suspend fun purchaseActivity(): PurchaseActivity? = null
    /** The newest job of this device user, limited to one DC account when [accountId] is given. */
    suspend fun latestJob(accountId: String? = null): ProxyJob?
    suspend fun startJob(deleteType: String, config: ProxyJobConfig, userId: String, password: String): String
    suspend fun cancelJob(jobId: String)
    /**
     * 삭제 제한 말머리 글 답. [gallery]가 [RESTRICTED_ALL_GALLERIES]면 모든 갤러리.
     * 진행 중이면 러너가 받아 적용하고, 끝난 작업이면 서버가 그 갤러리를 대기 목록에서 지운다.
     */
    suspend fun answerRestricted(jobId: String, gallery: String, delete: Boolean)
    fun logEvent(name: String, props: Map<String, String> = emptyMap())
    /**
     * 끝난 초고속 작업([jobId])의 후기. 새로 저장했으면 true, 이 사람이 이미 남겼으면 false(서버는 바꾸지 않는다).
     * 서버가 받지 않으면(완료 아님·지운 것 없음) ProxyCleanerException("review_not_allowed").
     */
    suspend fun submitFastReview(jobId: String, rating: Int, body: String): Boolean =
        throw ProxyCleanerException("server_upgrade_required")
    /**
     * 별만 저장한 내 후기에 한마디를 한 번 붙인다(바로 공개, 운영자가 숨길 수 있음). 붙였으면 true,
     * 빈 글·이미 글 있음·숨긴 후기라 안 붙였으면 false. 내 후기가 없으면 ProxyCleanerException("review_not_found").
     */
    suspend fun addFastReviewBody(body: String): Boolean = throw ProxyCleanerException("server_upgrade_required")
    /** 공개 후기 요약. 계정 없이 읽는다. 이전 서버처럼 알 수 없으면 null. */
    suspend fun fetchFastReviewSummary(): FastReviewSummary? = null
    /** 초고속 구매 단계의 하루 횟수를 하나 올린다. 계정·기기 정보 없이 날짜·단계·플랫폼만 센다. 실패해도 조용히 넘어간다. */
    fun countStep(step: FunnelStep) = Unit
}

/** 서버 `fast_review_summary`. [average]는 숨긴 것만 뺀 전체 별점 평균(소수 한 자리), [recent]는 숨기지 않은 글 있는 후기 최신순 최대 3개. */
data class FastReviewSummary(val average: Double, val count: Int, val recent: List<FastReview>)

/** 후기 한 줄 최대 글자 수. 서버도 60자에서 자른다(글자 = 코드 포인트, 이모지 하나가 1자). */
const val FAST_REVIEW_MAX_LENGTH = 60

/** 서버와 같은 글자(코드 포인트) 수. UTF-16 대리쌍 하나를 1자로 센다. */
fun String.codePointLength(): Int = length - (1 until length).count { this[it].isLowSurrogate() && this[it - 1].isHighSurrogate() }

/** 앞에서 [max]글자(코드 포인트)만. 이모지를 반쪽으로 자르지 않는다. */
fun String.takeCodePoints(max: Int = FAST_REVIEW_MAX_LENGTH): String {
    var end = 0
    repeat(max) {
        if (end >= length) return this
        end += if (this[end].isHighSurrogate() && end + 1 < length && this[end + 1].isLowSurrogate()) 2 else 1
    }
    return substring(0, end)
}

/** [deletedFloor]는 서버가 첫 자리 단위로 내린 지운 개수(34,567 → 30,000), [day]는 한국 날짜 "2026-11-28". */
data class FastReview(val rating: Int, val body: String, val deletedFloor: Long, val day: String)

/**
 * 초고속 구매 단계. 서버(`bump_funnel`)는 이 [key]만 받는다 — 바꾸거나 더하면 fast `runner/supabase` 허용 목록도 같이 고친다.
 * 사람이 아니라 횟수라서, 한 사람이 여러 번 하면 여러 번 센다.
 */
enum class FunnelStep(val key: String) {
    /** 충전 탭을 열었다. */
    CHARGE_TAB_OPEN("charge_tab_open"),
    /** 충전하기를 눌러 서버가 신청을 만들었다. */
    PURCHASE_CREATED("purchase_created"),
    /** 충전 창에서 카카오톡 열기를 눌렀다. */
    KAKAO_OPEN("kakao_open"),
    /** 신청서가 확인되기 전에 충전 창을 닫았다. */
    CHARGE_CLOSED_UNSENT("charge_closed_unsent"),
    /** 충전 탭 "이어서 하기"를 눌렀다. */
    CHARGE_RESUME("charge_resume"),
    /** 신청서를 안 보낸 채 닫은 사람에게 알림을 한 번 보냈다. */
    CHARGE_REMINDER("charge_reminder"),
    /** "어떻게 지울까요" 3줄(클리너 탭·삭제 중·캡챠 화면)에서 일반을 눌렀다. */
    METHOD_GENERAL("method_general"),
    /** 3줄에서 초고속을 눌렀다. */
    METHOD_FAST("method_fast"),
    /** 3줄에서 2Captcha를 눌렀다. */
    METHOD_TWOCAPTCHA("method_twocaptcha"),
}

expect val currentPlatform: RuntimePlatform

expect fun generateDeleteTaskId(): String

expect fun currentTimeMillis(): Long

expect suspend fun fetchRemoteBannerConfig(localJson: String?): RemoteBannerConfig?

expect suspend fun fetchProxyCleanerPricing(): ProxyCleanerPricing?

/**
 * 앱이 맨 앞인지(PC는 창이 활성인지). 공통 화면이 읽는다. 플랫폼은 `ScreenInView.foreground`를 바꿀 때 같이 바꾼다.
 * 모르면 앞에 있는 것으로 본다.
 */
object AppForeground {
    val state = kotlinx.coroutines.flow.MutableStateFlow(true)
}

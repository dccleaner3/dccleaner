package com.dccleaner.app.model

import androidx.compose.runtime.Immutable
import com.dccleaner.app.platform.currentPlatform
import com.dccleaner.app.proxy.toJson

const val PROXY_BALANCE_EXHAUSTED_MESSAGE = "충전된 삭제 개수를 모두 사용해 작업을 멈췄습니다"
const val PROXY_LOGIN_FAILED_MESSAGE = "로그인에 실패했습니다. 아이디와 비밀번호를 확인해 주세요."
/** 비밀번호가 아니라 디시의 추가 확인(2단계 인증 등)으로 로그인이 막혔을 때 서버가 보내는 상태 문구. 오류 칸은 [PROXY_LOGIN_FAILED_MESSAGE] 그대로다. */
const val PROXY_LOGIN_VERIFICATION_MESSAGE = "디시에서 추가 확인을 요구해 로그인하지 못했어요. 2단계 인증을 끄거나 디시에 직접 로그인해 확인한 뒤 다시 시작해 주세요."
/** 완료했지만 폐쇄된 갤러리라 조건을 확인하지 못해 못 지운 것이 있을 때 서버가 보내는 문구(서버와 글자 그대로 같아야 한다). */
const val PROXY_CLOSED_GALLERY_MESSAGE = "일부는 폐쇄된 갤러리라 조건을 확인할 수 없었어요."
/** 러너가 글·댓글을 함께(동시에) 지울 때 current_gallery에 보내는 세부 상태. 화면은 이 문구로 합친 진행인지 안다. */
const val PROXY_CONCURRENT_DETAIL = "게시글·댓글 함께 삭제 중"
const val PROXY_CONCURRENT_COMMENTS_LEFT_DETAIL = "게시글 완료 · 남은 댓글 삭제 중"
const val PRIVACY_POLICY_URL = "https://github.com/dccleaner3/dccleaner/blob/main/PRIVACY.md"

@Immutable
data class ProxyJob(
    val id: String,
    val status: String,
    val deleteType: String,
    val reservedCount: Long,
    /** Successful deletions settled by the server; null until settlement. */
    val consumedCount: Long?,
    val deletedCount: Int,
    val skippedCount: Int,
    val progress: Float,
    val galleriesDone: Int,
    val galleriesTotal: Int,
    val currentGallery: String,
    val speedPerHour: Int,
    val recentSpeedPerHour: Int,
    val etaSeconds: Long,
    val statusMessage: String,
    val logTail: List<String>,
    val cancelRequested: Boolean,
    val error: String?,
    /** Last server update; a running job whose value stops changing is treated as stalled. */
    val heartbeatAtMillis: Long? = null,
    /** 진행 중인 갤러리에서 처리한 개수와 전체 개수. 전체를 모르거나 갤러리 사이면 null. */
    val galleryProcessed: Int? = null,
    val galleryTotal: Int? = null,
    /** 글+댓글 이어 삭제면 지금 단계(1부터)와 전체 단계 수. 한 종류만 지우면 1/1. */
    val phaseIndex: Int = 1,
    val phaseCount: Int = 1,
    /** 이어 삭제 1단계일 때 다음에 지울 종류("posting"·"comment"). 아니면 null. */
    val nextDeleteType: String? = null,
    /** 삭제 제한 말머리 글을 만나 답을 기다리는 갤러리. 작업이 끝난 뒤에도 답할 때까지 남는다. */
    val restrictedPending: List<RestrictedGallery> = emptyList(),
    /** [skippedCount] 중 못 지운 것. 예전 서버(열 없음)·예전 러너는 0이라 건너뜀이 모두 '남김'으로 보인다. */
    val failedCount: Int = 0
) {
    val isActive: Boolean
        get() = status == "queued" || status == "running"

    val needsSettlement: Boolean
        get() = status == "cancelled" && consumedCount == null

    /** The server finishes normally but stops early when the reserved balance runs out. */
    val stoppedByBalance: Boolean
        get() = status == "completed" && statusMessage.trim() == PROXY_BALANCE_EXHAUSTED_MESSAGE

    /** 폐쇄된 갤러리라 못 지운 것이 있으면 그 안내. */
    val closedGalleryNotice: String?
        get() = PROXY_CLOSED_GALLERY_MESSAGE.takeIf { status == "completed" && statusMessage.trim() == it }

    val returnedCount: Long?
        get() = consumedCount?.let { (reservedCount - it).coerceAtLeast(0L) }

    /** 화면에 보일 오류. 로그인 실패가 비밀번호 탓이 아니면 서버가 상태 문구로 알린 이유를 보인다. */
    val shownError: String?
        get() = if (error == PROXY_LOGIN_FAILED_MESSAGE && statusMessage.trim() == PROXY_LOGIN_VERIFICATION_MESSAGE)
            PROXY_LOGIN_VERIFICATION_MESSAGE else error
}

@Immutable
data class CreditLedgerEntry(
    /** Deletion count; positive for purchases and returns. */
    val delta: Long,
    val kind: String,
    val note: String,
    val createdAt: String
)

@Immutable
data class CreditPurchase(
    val id: String,
    val requestedCount: Int,
    val creditedCount: Long,
    val amountWon: Int,
    val pricingVersion: String,
    /** 휴대폰 채팅방에 손으로 칠 수 있는 짧은 신청 코드(예: K7Q3). 이전 서버는 주지 않는다. */
    val code: String? = null,
    /** 신청이 끝나는 시각(기기 시계). 서버가 주지 않으면(새로 만든 신청 응답) 컨트롤러가 만든 시각 + 24시간으로 채운다. */
    val expiresAtMillis: Long? = null
)

/**
 * 초고속 삭제를 충전한 사람들의 최근 활동. 실제로 지급된 충전만 세고, 누가 얼마를 냈는지는 서버가 주지 않는다.
 * 사람 수는 계정 기준이다.
 */
@Immutable
data class PurchaseActivity(
    val buyers24h: Int,
    val buyers7d: Int,
    /** 최근 7일 안의 지급, 최신순 최대 5건. */
    val recent: List<RecentCreditPurchase>,
    /** 지금까지 초고속으로 지운 개수(서버가 10만 단위로 내린 값, 운영자 대리 작업 포함). 예전 서버면 0. */
    val deletedTotalFloor: Long = 0
)

/** 사람 수가 이보다 적으면 오히려 '사는 사람이 없다'로 읽혀 요약을 띄우지 않는다. */
private const val MIN_BUYERS_FOR_SUMMARY = 3

/** 요약을 띄울 만큼 활동이 있는지. 시각과 상관없이 사람 수로만 정해진다. */
val PurchaseActivity.hasSummary: Boolean
    get() = deletedTotalFloor >= MIN_DELETED_TOTAL_FOR_SUMMARY ||
        buyers24h >= MIN_BUYERS_FOR_SUMMARY || buyers7d >= MIN_BUYERS_FOR_SUMMARY

/** 누적 개수가 이보다 작으면 큰 숫자의 힘이 없어 예전 사람 수 요약을 쓴다. */
private const val MIN_DELETED_TOTAL_FOR_SUMMARY = 1_000_000L

/** 누적 개수 뒤에 붙이는 최근 7일 충전자 수는 이만큼은 돼야 붙인다(작은 수는 오히려 적어 보인다). */
private const val MIN_WEEK_BUYERS_WITH_TOTAL = 10

/** 10만 단위로 내린 개수를 "520만"·"1,230만"·"1억 200만"처럼 쓴다(만 앞 숫자에도 쉼표). */
internal fun formatTenThousands(count: Long): String {
    val man = count / 10_000
    val eok = man / 10_000
    val rest = man % 10_000
    val restText = if (rest >= 1_000) "${rest / 1_000},${(rest % 1_000).toString().padStart(3, '0')}" else "$rest"
    return when {
        eok == 0L -> "${restText}만"
        rest == 0L -> "${eok}억"
        else -> "${eok}억 ${restText}만"
    }
}

/**
 * 견적·충전 화면에 보여 줄 요약: 사람 수와(있으면) 마지막 충전 시각. 좁은 화면에서 둘을 따로 줄바꿈할 수 있게 나눠 준다.
 * 보여 줄 만큼 활동이 없으면 null(아무것도 띄우지 않는다).
 */
fun PurchaseActivity.summary(nowMillis: Long): List<String>? {
    // 사용자 2026-11-25: 누적 지운 개수가 있으면 "지금까지 초고속으로 N만 개 넘게 지웠어요 · 최근 7일 N명 충전"(작으면 뒷부분 숨김).
    // 24시간 문구와 마지막 충전 시각은 들쭉날쭉해서 쓰지 않는다. 예전 서버(누적 없음)면 아래 예전 요약.
    if (deletedTotalFloor >= MIN_DELETED_TOTAL_FOR_SUMMARY) {
        val total = "지금까지 초고속으로 ${formatTenThousands(deletedTotalFloor)} 개 넘게 지웠어요"
        return if (buyers7d >= MIN_WEEK_BUYERS_WITH_TOTAL) listOf(total, "최근 7일 ${buyers7d}명 충전") else listOf(total)
    }
    val people = when {
        buyers24h >= MIN_BUYERS_FOR_SUMMARY -> "24시간 동안 ${buyers24h}명 충전"
        buyers7d >= MIN_BUYERS_FOR_SUMMARY -> "7일 동안 ${buyers7d}명 충전"
        else -> return null
    }
    // 한 시간 안에 충전이 있었을 때만 덧붙인다. 오래된 시각은 활동이 뜸해 보이게만 한다. 1분 안은 초를 세지 않고 '방금'이다.
    // 기기 시계를 되돌려 경과 시간이 음수면 시각을 알 수 없으니 붙이지 않는다('방금'으로 부풀리지 않는다).
    val latestSeconds = recent.firstOrNull()?.let { (nowMillis - it.creditedAtMillis) / 1_000 }
        ?.takeIf { it in 0 until 3_600 } ?: return listOf(people)
    return listOf(people, if (latestSeconds < 60) "방금" else "${latestSeconds / 60}분 전")
}

/** 충전 탭 '최근 충전' 한 줄. 누가 얼마를, 몇 개를 충전했는지는 서버가 주지 않는다(가격표가 공개라 개수로 매출을 셀 수 있다). */
@Immutable
data class RecentCreditPurchase(
    /** 기기 시계로 환산한 지급 시각. 서버가 계산한 경과 초에서 구해 기기·서버 시계가 달라도 'n분 전'이 맞다. */
    val creditedAtMillis: Long
)

/** Mirrors start_deletion_job.p_config; field meanings match startDeletion arguments. */
@Immutable
data class ProxyJobConfig(
    val galleries: List<String>,
    val deleteNewestFirst: Boolean,
    val deleteQuestionPosts: Boolean,
    val recommendFilterEnabled: Boolean,
    val minRecommendToKeep: Int,
    val commentFilterEnabled: Boolean,
    val minCommentToKeep: Int,
    val viewFilterEnabled: Boolean,
    val minViewToKeep: Int,
    val postContentFilterEnabled: Boolean,
    val postContentRegex: String,
    val commentContentFilterEnabled: Boolean,
    val commentContentRegex: String,
    val myPostFilterEnabled: Boolean,
    val dcconOnlyFilterEnabled: Boolean,
    val dateFilterEnabled: Boolean,
    val minPostAgeDays: Int,
    val excludedPostNumbers: List<String>,
    val recordGuestbookLog: Boolean,
    /** true면 최근 [minPostAgeDays]일 안에 쓴 것만, false면 그만큼 지난 것만 지운다. */
    val dateRecentOnly: Boolean = false,
    /** 초고속 이어 삭제: 이 단계가 끝나면 서버가 같은 작업에서 이어 지울 두 번째 단계. */
    val followUp: ProxyFollowUp? = null,
    /** 비어 있지 않으면 이 갤로그 글 번호만 삭제 제한 말머리 확인을 넣어 지운다(끝난 작업의 저장분, 최대 1000개). */
    val restrictedPostNumbers: List<String> = emptyList(),
    /** true면 정규식과 "맞지 않는" 것만 지운다. 정규식 조건이 켜졌을 때만 뜻이 있다. */
    val postContentRegexNegate: Boolean = false,
    val commentContentRegexNegate: Boolean = false
)

/** 초고속 이어 삭제의 두 번째 단계. 나머지 조건은 위 설정을 같이 쓰고, 종류별로 따로인 것만 담는다. */
@Immutable
data class ProxyFollowUp(
    val deleteType: String,
    val galleries: List<String>,
    val dateFilterEnabled: Boolean,
    val minPostAgeDays: Int,
    val dateRecentOnly: Boolean = false,
    val deleteNewestFirst: Boolean = false
)

class ProxyCleanerException(val code: String) : Exception(code)

/** 클리너 탭의 초고속 진행 띠 한 줄. */
fun proxyBandText(job: ProxyJob): String =
    // 중단을 요청하면 진행 창 제목과 같은 "중단하는 중"(대기 중에 중단해도 같다).
    if (job.isActive && job.cancelRequested) "초고속 삭제 중단하는 중 ›"
    else if (job.status == "queued") "초고속 삭제 대기 중 ›"
    else if (job.needsSettlement) "초고속 삭제 마무리 중 ›"
    else "초고속 삭제 ${(job.progress.coerceIn(0f, 1f) * 100).toInt()}% · ${formatCount(job.deletedCount.toLong())}개 지움 ›"

/** 이보다 오래전에 끝난 작업은 "지난 초고속 삭제"로 띄우지 않는다(업데이트 직후 몇 주 전 작업이 뜨지 않게). */
private const val FINISHED_JOB_NOTICE_MILLIS = 7 * 24 * 60 * 60_000L

/**
 * 앱을 꺼 둔 사이 끝난 초고속 작업을 클리너 탭에 한 번 띄울지. 정산까지 끝났고, 아직 결과를 본 적 없고([seenJobId]), 최근에 끝났을 때만.
 * 서버 마지막 갱신 시각을 모르면 띄운다.
 */
fun shouldShowFinishedJob(job: ProxyJob?, seenJobIds: Collection<String>, nowMillis: Long): Boolean =
    job != null && !job.isActive && !job.needsSettlement && job.id !in seenJobIds &&
        (job.heartbeatAtMillis == null || nowMillis - job.heartbeatAtMillis <= FINISHED_JOB_NOTICE_MILLIS)

/** 결과를 본 작업 ID를 이만큼 기억한다. 계정 여러 개를 오가도 다른 계정의 지난 작업이 다시 뜨지 않게. */
private const val SEEN_JOB_IDS_KEEP = 20

/** 기기에 쉼표로 이어 둔 본 작업 ID들. 예전 판이 남긴 ID 하나도 그대로 읽는다. */
fun parseSeenJobIds(stored: String?): List<String> =
    stored?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

/** [jobId]를 맨 뒤에 넣고 최근 [SEEN_JOB_IDS_KEEP]개만 남긴다. */
fun addSeenJobId(ids: List<String>, jobId: String): List<String> = (ids - jobId + jobId).takeLast(SEEN_JOB_IDS_KEEP)

private fun formatCount(value: Long): String = value.toString().reversed().chunked(3).joinToString(",").reversed()

/** Whole won, rounded half up, with thousands separators: 29894.0 -> "29,894원". */
fun formatWon(value: Double): String {
    val rounded = kotlin.math.floor(kotlin.math.abs(value) + 0.5).toLong()
    val digits = rounded.toString().reversed().chunked(3).joinToString(",").reversed()
    return (if (value < 0 && rounded != 0L) "-" else "") + digits + "원"
}

/** Per-deletion price, which is below one won and so keeps its decimals: 0.3 -> "0.3원". */
fun formatUnitPrice(value: Double): String {
    val hundredths = kotlin.math.floor(kotlin.math.abs(value) * 100 + 0.5).toLong()
    val fraction = when {
        hundredths % 100 == 0L -> ""
        hundredths % 10 == 0L -> ".${hundredths % 100 / 10}"
        else -> ".${(hundredths % 100).toString().padStart(2, '0')}"
    }
    return "${hundredths / 100}${fraction}원"
}

/** The server treats an empty gallery list as "every gallery". */
fun proxyGalleryScope(selectedGalleries: List<String>, availableGalleries: Collection<String>): List<String> =
    if (availableGalleries.isNotEmpty() && selectedGalleries.toSet() == availableGalleries.toSet()) emptyList()
    else selectedGalleries

/** 초고속 작업이 받는 갤러리 이름 수 한도. 빈 목록(전체)은 제한 없음. */
const val PROXY_MAX_GALLERIES = 2_000
/** 개수([PROXY_MAX_GALLERIES])·크기([PROXY_MAX_CONFIG_BYTES]) 어느 쪽에 걸려도 같은 안내라 숫자를 약속하지 않는다. */
const val PROXY_TOO_MANY_GALLERIES_MESSAGE = "갤러리를 너무 많이 골랐어요\n전부 고르면 제한이 없어요"
/**
 * 서버 설정 크기 한도(60,000)보다 낮춰 둔 값. 글·댓글 함께 지우면 갤러리 목록이 두 번 들어가 이름이 길면 개수보다 먼저 걸린다.
 * 서버는 jsonb 크기로 재서 글자 바이트보다 조금 클 수 있어, 앱이 통과시킨 것을 서버가 거절하지 않게 여유를 둔다.
 */
const val PROXY_MAX_CONFIG_BYTES = 50_000
/** 한도를 올리기 전 서버가 받던 갤러리 수·설정 크기. 그 서버는 넘으면 invalid_config로 거절한다. */
private const val OLD_SERVER_MAX_GALLERIES = 500
private const val OLD_SERVER_MAX_CONFIG_BYTES = 20_000
/** 갤러리를 이만큼 넘게 골라 일부만 지우면 시작 창에 "전부 고르면 더 빨리 지워요"를 띄운다. */
private const val SUGGEST_ALL_GALLERIES_FROM = 50

private val ProxyJobConfig.galleryScopes: List<List<String>> get() = listOfNotNull(galleries, followUp?.galleries)

// shortcut: 서버는 jsonb 크기(pg_column_size)로 재서 보내는 JSON 글자 바이트와 조금 다를 수 있다. 한도 근처에서 거절되면 여유를 둔다.
private val ProxyJobConfig.jsonBytes: Int get() = toJson().toString().encodeToByteArray().size

enum class ProxyGalleryHint { TooMany, SuggestAll }

/** 시작 창의 갤러리 안내. 보내는 목록이 비면 전체라 안내가 없다. [TooMany]면 시작하지 않는다. */
fun ProxyJobConfig.galleryHint(): ProxyGalleryHint? = when {
    galleryScopes.any { it.size > PROXY_MAX_GALLERIES } || jsonBytes > PROXY_MAX_CONFIG_BYTES -> ProxyGalleryHint.TooMany
    galleryScopes.any { it.size >= SUGGEST_ALL_GALLERIES_FROM } -> ProxyGalleryHint.SuggestAll
    else -> null
}

/** 시작 거절 문구. 한도를 올리기 전 서버는 갤러리가 많으면 invalid_config만 보내 그때를 따로 알린다. */
fun proxyStartErrorMessage(code: String, config: ProxyJobConfig): String =
    if (code == "invalid_config" &&
        (config.galleryScopes.any { it.size > OLD_SERVER_MAX_GALLERIES } || config.jsonBytes > OLD_SERVER_MAX_CONFIG_BYTES))
        "갤러리를 너무 많이 골랐어요 · 전부 고르면 제한이 없어요"
    else proxyCleanerErrorMessage(code)

fun proxyCleanerErrorMessage(code: String): String = knownProxyCleanerErrorMessage(code)
    ?: if (code.startsWith("permission denied")) "초고속 삭제 서버가 아직 준비 중이에요. 잠시 후 다시 시도해 주세요."
    else "초고속 삭제 요청에 실패했어요. 잠시 후 다시 시도해 주세요."

private fun knownProxyCleanerErrorMessage(code: String): String? = when (code) {
    "insufficient_credits" -> "남은 삭제 개수가 부족해요. 충전한 뒤 다시 시도해 주세요."
    "server_upgrade_required", "invalid_server_response" -> "초고속 삭제 서버 업데이트가 필요해요. 잠시 후 다시 시도해 주세요."
    "purchase_already_credited" -> "이미 충전이 끝난 신청이에요. 새로고침해 주세요."
    "purchase_expired" -> "충전 신청이 만료됐어요. 다시 눌러 새로 충전해 주세요."
    "pricing_unavailable" -> "가격 정보를 불러올 수 없어요. 잠시 후 다시 시도해 주세요. (pricing_unavailable)"
    "purchase_pending_limit" ->
        "결제 대기 중인 충전 신청이 너무 많아요(최대 5개). 신청은 24시간 뒤 만료되고, 급하면 문의용 내 번호와 함께 문의해 주세요."
    "purchase_rate_limit" -> "충전 신청을 너무 자주 했어요. 잠시 후 다시 시도해 주세요."
    "job_rate_limit" -> "작업은 1분에 3번까지 시작할 수 있어요. 잠시 후 다시 시도해 주세요."
    "job_limit_reached" -> "초고속 삭제는 계정 5개까지 동시에 할 수 있어요. 진행 중인 작업이 끝난 뒤 시작해 주세요."
    "event_rate_limit" -> "요청이 너무 많아요. 잠시 후 다시 시도해 주세요."
    "invalid_requested_count" -> "충전 개수는 1개 이상 10,000,000개 이하로 입력해 주세요."
    "purchase_request_conflict" -> "같은 신청에 다른 개수가 들어갔어요. 새로고침한 뒤 다시 시도해 주세요."
    "balance_exceeds_engine_limit" -> "한 번에 가질 수 있는 개수(2,147,483,647개)를 넘었어요."
    "negative_balance_requires_review" -> "남은 삭제 개수 확인이 필요해요. 문의용 내 번호와 함께 문의해 주세요."
    "accounting_upgrade_required" -> "초고속 삭제 서버가 아직 준비 중이에요. 잠시 후 다시 시도해 주세요."
    "job_already_active" -> "이 계정은 이미 초고속 삭제가 진행 중이에요. 끝난 뒤 다시 시도해 주세요."
    "invalid_config" -> "서버가 삭제 설정을 받지 않았어요. 조건을 확인해 주세요."
    "invalid_delete_type" -> "삭제 대상을 확인해 주세요. 게시글 또는 댓글을 선택해 주세요."
    "unsupported_option" -> "초고속 삭제에서 쓸 수 없는 조건이에요. 삭제 조건을 확인해 주세요."
    "invalid_regex_filter" -> "정규식을 쓸 수 없어요. 200자 이하로, 아무 글자 없이도 맞지 않게 바꿔 주세요."
    "unsupported_regex_filter" -> "서버가 아직 이 조건을 받지 못해요. 잠시 후 다시 시도해 주세요."
    "invalid_credentials" -> "계정 정보를 암호화하지 못했어요. 앱을 최신 버전으로 업데이트해 주세요."
    "profile_missing" -> "문의용 내 번호를 확인하지 못했어요. 충전 탭을 열어 새로고침해 주세요."
    "job_not_found" -> "작업을 찾지 못했어요. 이미 끝났을 수 있어요."
    "not_authenticated", "session_invalid" ->
        "초고속 삭제 계정 정보가 만료됐어요. 문의용 내 번호와 함께 문의해 주세요."
    "no_account" -> "남은 삭제 개수가 없어요. 충전 탭에서 먼저 충전해 주세요."
    "anonymous_provider_disabled" -> "초고속 삭제 서버가 아직 준비 중이에요(익명 로그인 꺼짐). 잠시 후 다시 시도해 주세요."
    "signup_failed" -> "문의용 내 번호를 만들지 못했어요. 잠시 후 다시 시도해 주세요."
    "token_read_failed" ->
        "기기에 저장된 문의용 내 번호를 읽지 못했어요. 남은 삭제 개수를 지키려고 진행을 멈췄어요. ${currentPlatform.restartHint}"
    "token_storage_failed" ->
        "문의용 내 번호를 기기에 저장하지 못했어요. 남은 삭제 개수가 사라질 수 있어 진행을 멈췄어요."
    "network" -> "서버에 연결하지 못했어요. 인터넷 연결을 확인해 주세요."
    "payment_hold" -> "결제 확인 전까지 초고속 삭제를 쓸 수 없어요. 문의용 내 번호와 함께 문의해 주세요."
    else -> null
}

/** Public server messages only. Old rows may contain internal details or raw exceptions. */
fun proxyJobMessage(message: String, error: Boolean = false): String = when (val value = message.trim()) {
    "", "작업 준비 중", "로그인 중", "갤러리 목록 확인 중", "삭제 진행 중", "삭제 중", "삭제 완료",
    "캡챠 해결 중", "작업을 잠시 멈췄습니다.", "작업 상태를 확인하고 있습니다.",
    "작업이 접수되었습니다. 진행 상태를 확인하고 있습니다.",
    "작업 소유권이 변경되어 중단했습니다.", "사용자가 중단했습니다.", "사용자 취소",
    "서버 연결이 불안정해 작업을 잠시 멈췄습니다.", "작업 시간 한도를 초과했습니다.",
    "삭제 조건 또는 암호화된 계정 정보가 올바르지 않습니다.", "서버 오류로 중단되었습니다.",
    PROXY_LOGIN_FAILED_MESSAGE, PROXY_LOGIN_VERIFICATION_MESSAGE, PROXY_CLOSED_GALLERY_MESSAGE,
    "서버 캡챠 설정 오류입니다.", "서버 캡챠 설정 오류입니다. 운영자에게 문의해 주세요.",
    "갤러리 목록을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요.",
    "삭제 응답을 확인하지 못했습니다.", "삭제 작업이 중단되었습니다.", "캡챠 재시도 한도를 초과했습니다.",
    "삭제를 계속할 수 없어 작업을 멈췄습니다.",
    "30분 동안 지울 항목을 찾지 못해 작업을 멈췄습니다. 삭제 조건을 확인해 주세요.",
    "이 정규식으로는 지울 수 없어요. 앱에서 정규식을 고친 뒤 다시 시작해 주세요.", "로그인 서버 연결이 불안정합니다. 잠시 후 다시 시도해 주세요.",
    "결제 확인 전까지 작업을 멈췄습니다.",
    PROXY_BALANCE_EXHAUSTED_MESSAGE -> value
    // 서버·DB 허용 목록은 예전 이름 그대로 두고(예전 앱이 계속 알아봄), 화면만 지금 이름으로 부른다(사용자 2026-12-05).
    "삭제 응답을 확인하고 있습니다. 사용자 코드와 함께 문의해 주세요." -> "삭제 응답을 확인하고 있습니다. 문의용 내 번호와 함께 문의해 주세요."
    else -> knownProxyCleanerErrorMessage(value)
        ?: if (error) "서버 오류로 중단되었습니다." else "작업 상태를 확인하고 있습니다."
}

fun creditLedgerKindLabel(kind: String): String = when (kind) {
    "charge" -> "충전"
    "reserve" -> "삭제에 씀"
    "refund" -> "돌려받음"
    "adjust" -> "조정"
    else -> kind
}

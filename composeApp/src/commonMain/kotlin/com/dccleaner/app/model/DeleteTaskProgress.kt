package com.dccleaner.app.model

import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.platform.generateDeleteTaskId

/**
 * 일반 삭제 개수. [skipped]는 지우지 않은 전부(조건으로 남김 + 못 지움)라 진행률·남은 시간 계산에 그대로 쓴다.
 * [failed]는 그중 못 지운 것(네트워크·디시 거절·캡챠). 예전 기록엔 없어 0이라 예전 건너뜀은 모두 '조건으로 남김'으로 보인다.
 * [deletedThisRun]은 이번 실행(이어 하기면 다시 시작한 뒤)에 지운 수. 이어 하기 전 지운 것은 로그인 정보의 글·댓글 수에 이미 빠져 있어
 * 남은 개수를 셀 때 이것만 뺀다.
 */
data class DeleteItemCounts(
    val deleted: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    val deletedThisRun: Int = deleted,
    /** 함께 지우기에서 앞 단계가 지운 수. [deleted]는 지금 단계 수라 전체는 둘을 더한다. */
    val earlierPhasesDeleted: Int = 0
) {
    val kept: Int get() = (skipped - failed).coerceAtLeast(0)
}

/**
 * 일반 삭제에서 못 지운 것. 다시 시도할 갤로그 번호(종류별)와 이유별 수. 작업 기록에 같이 저장돼 이어하기·다음 단계로 이어진다.
 * 같은 번호는 한 번만 센다. 조건을 모두 통과한 뒤 삭제 요청만 실패한 것이라 다시 지워도 조건을 어기지 않는다.
 */
data class DeleteFailures(
    val postNumbers: List<String> = emptyList(),
    val commentNumbers: List<String> = emptyList(),
    val network: Int = 0,
    val refused: Int = 0,
    val captcha: Int = 0,
    /** 글을 다시 지울 때 삭제 제한 말머리 확인을 넣을지(작업의 "삭제 제한 말머리 글도 지우기" 옵션). 갤러리별 답은 넣지 않는다. */
    val confirmRestricted: Boolean = false,
    /** 번호마다 이유("종류:번호" → NETWORK·REFUSED·CAPTCHA). 나중에 지운 번호를 뺄 때 그 이유 수에서 뺀다. */
    val reasons: Map<String, String> = emptyMap(),
    /** 못 지운 글 번호 → 게시판 갤러리 ID. 다시 시도할 때 그 갤러리를 삭제 제한 말머리 "삭제"로 답했으면 확인을 넣는다. */
    val galleries: Map<String, String> = emptyMap(),
    /**
     * "원글 확인 필요": "내 글에 단 댓글만"에서 원글을 못 읽어 못 지운 댓글 번호 → 원글 주소.
     * 다시 시도는 이 댓글만 원글을 다시 읽어 내 글(또는 지워진 글)일 때만 지운다. 예전 기록엔 없어 빈 값.
     */
    val postChecks: Map<String, String> = emptyMap()
) {
    val total: Int get() = network + refused + captcha
    fun numbersOf(type: String): List<String> = if (type == "posting") postNumbers else commentNumbers
}

/** 끝난 일반 삭제 작업(함께 지우기면 두 단계 합)의 결과. 완료 화면과 "못 지운 것 다시 시도"에 쓴다. */
data class DeleteRunResult(val loginId: String, val counts: DeleteItemCounts, val failures: DeleteFailures)

/** 일반 삭제가 멈춘 까닭([com.dccleaner.app.runtime.DccleanerExecutionEngine.stopReason])에서 사용자가 중단한 경우. */
const val USER_STOPPED_REASON = "user_stopped"

/** 저장분만 지우는 작업(삭제 제한 말머리 글)의 진행 창 이름. */
const val RESTRICTED_JOB_NAME = "삭제 제한 말머리 글"

/** 못 지운 번호만 다시 지우는 작업의 진행 창 이름. */
fun retryJobName(type: String): String = "못 지운 ${if (type == "posting") "글" else "댓글"} 다시 시도"

/** 진행 창 이름이 번호만 지우는 작업(다시 시도·삭제 제한 말머리 저장분)이면 true. 이때는 계정 전체 개수로 진행률·남은 시간을 내지 않는다. */
fun isNumbersOnlyJob(galleryName: String): Boolean =
    galleryName == RESTRICTED_JOB_NAME || galleryName == retryJobName("posting") || galleryName == retryJobName("comment")

/** 못 지운 것만 다시 지우는 작업의 갤러리 자리. 실제 갤러리가 아니라, 엔진은 이 값이 있으면 목록을 보지 않는다. */
const val RETRY_FAILED_GALLERY = "@retry-failed"

/** 못 지운 번호만 다시 지우는 작업(글·댓글이 다 있으면 글 다음 댓글). 다시 할 것이 없으면 null. 방명록은 원래 작업에서 남겼다. */
fun DeleteRunResult.retryTask(twoCaptchaApiKey: String): DeleteTaskProgress? {
    val phases = listOf("posting", "comment").map { it to failures.numbersOf(it) }.filter { it.second.isNotEmpty() }
    if (phases.isEmpty()) return null
    fun task(type: String, numbers: List<String>) = DeleteTaskProgress(
        loginId = loginId,
        deleteType = type,
        selectedGalleries = listOf(RETRY_FAILED_GALLERY),
        galleryMap = mapOf(RETRY_FAILED_GALLERY to retryJobName(type)),
        twoCaptchaApiKey = twoCaptchaApiKey,
        deleteQuestionPosts = type == "posting" && failures.confirmRestricted,
        recordGuestbookLog = false,
        retryPostNumbers = numbers,
        // 원글 확인 필요 표시도 넘겨, 다시 시도가 그 댓글은 원글부터 다시 본다(번호만으로 지우지 않게).
        failures = DeleteFailures(galleries = failures.galleries, postChecks = failures.postChecks)
    )
    return task(phases[0].first, phases[0].second).copy(followUp = phases.getOrNull(1)?.let { task(it.first, it.second) })
}

/**
 * 글+댓글 순서대로 지울 때 두 번째 단계 설정. 나머지 조건(추천·정규식 등)은 종류별로 이미 따로라 첫 단계 작업에서 그대로 가져가고,
 * 종류마다 따로 정하는 갤러리·날짜 조건·최근부터 삭제만 여기에 담는다.
 */
data class DeletePhase(
    val deleteType: String,
    val selectedGalleries: List<String>,
    val galleryMap: Map<String, String>,
    val dateFilterEnabled: Boolean,
    val deleteNewestFirst: Boolean,
    val minPostAgeDaysToDelete: Int,
    val dateRecentOnly: Boolean = false
)

enum class DeleteTaskState {
    RUNNING,
    PAUSED_BY_USER,
    CAPTCHA_REQUIRED,
    NETWORK_ERROR,
    SERVICE_TIMEOUT,
    INTERRUPTED
}

fun DeleteTaskState.isEligibleForResume(): Boolean =
    this != DeleteTaskState.PAUSED_BY_USER

data class DeleteTaskProgress(
    val id: String = generateDeleteTaskId(),
    val loginId: String,
    val deleteType: String,
    val selectedGalleries: List<String>,
    val galleryMap: Map<String, String>,
    @Transient val twoCaptchaApiKey: String = "",
    /** 이번 실행을 시작할 때의 [totalDeleted](이어 하기 전 지운 수). 저장하지 않는다. */
    @Transient val runStartDeleted: Int = 0,
    val recommendFilterEnabled: Boolean = false,
    val commentFilterEnabled: Boolean = false,
    val viewFilterEnabled: Boolean = false,
    val postContentFilterEnabled: Boolean = false,
    val commentContentFilterEnabled: Boolean = false,
    val dateFilterEnabled: Boolean = false,
    val deleteNewestFirst: Boolean = false,
    val deleteQuestionPosts: Boolean = false,
    val minRecommendToKeep: Int = -1,
    val minCommentToKeep: Int = -1,
    val minViewToKeep: Int = -1,
    val myPostFilterEnabled: Boolean = false,
    val dcconOnlyFilterEnabled: Boolean = false,
    val postContentRegex: String = "",
    val commentRegexFilter: String = "",
    /** true면 정규식과 "맞지 않는" 것만 지운다. 예전 기록엔 없어 false(맞는 것만)로 읽힌다. */
    val postContentRegexNegate: Boolean = false,
    val commentContentRegexNegate: Boolean = false,
    val minPostAgeDaysToDelete: Int = -1,
    /** true면 쓴 지 [minPostAgeDaysToDelete]일 안 된 것만, false면 그만큼 지난 것만 지운다. 예전 기록엔 없어 false(지난 것만)로 읽힌다. */
    val dateRecentOnly: Boolean = false,
    val recordGuestbookLog: Boolean = true,
    /** 글+댓글을 함께 고르면 이 작업이 끝난 뒤 이어서 할 두 번째 단계. 작업 기록에 같이 저장돼 중간에 끊겨도 이어진다. */
    val followUp: DeleteTaskProgress? = null,
    /** 앞 단계에서 지운 글·댓글 수. 마지막 단계가 끝날 때 방명록 기록·완료 알림에 합쳐 쓴다. */
    val carriedDeletedPosts: Int = 0,
    val carriedDeletedComments: Int = 0,
    /** 비어 있지 않으면 목록을 보지 않고 이 갤로그 글 번호만 삭제 제한 말머리 확인을 넣어 지운다(답을 늦게 받은 저장분). */
    val restrictedPostNumbers: List<String> = emptyList(),
    /** 비어 있지 않으면 목록을 보지 않고 이 갤로그 번호만 다시 지운다(못 지운 것 다시 시도). 갤러리 자리는 [RETRY_FAILED_GALLERY]. */
    val retryPostNumbers: List<String> = emptyList(),
    /** 이 작업(앞 단계 포함)에서 못 지운 것. */
    val failures: DeleteFailures = DeleteFailures(),
    /** 앞 단계에서 조건으로 남긴 수. 마지막 단계가 끝날 때 결과에 합친다. */
    val carriedKept: Int = 0,
    val currentGalleryIndex: Int = 0,
    val currentGalleryName: String = "",
    val completedGalleries: Int = 0,
    val currentGalleryDeleted: Int = 0,
    val currentGallerySkipped: Int = 0,
    val currentGalleryCaptchaSolved: Int = 0,
    val currentGalleryFailed: Int = 0,
    val totalDeleted: Int = 0,
    val totalSkipped: Int = 0,
    val queueGalleryIndex: Int = -1,
    val queueSize: Int = 0,
    val queueCursor: Int = 0,
    val hasPersistedQueue: Boolean = false,
    val collectionTotalPages: Int = 0,
    val collectionNextPage: Int = -1,
    /** 목록을 1쪽부터 읽는 중(최근 N일만). 이어할 때 잇지 않고 1쪽부터 다시 읽는다. 예전 기록은 false(끝 쪽부터 읽어 저장분을 잇는다). */
    val collectionForward: Boolean = false,
    val newestFirstPage: Int = 1,
    val newestFirstBatchStartDeleted: Int = 0,
    val newestFirstTotalCount: Int = -1,
    /** 최근 글부터 지우기에서 지금 쪽에서 이미 끝낸(지움·남김·못 지움) 번호. 이어할 때 다시 세지 않는다. 예전 기록엔 없어 null로 읽힌다. */
    val newestFirstDonePosts: List<String> = emptyList(),
    val state: DeleteTaskState = DeleteTaskState.RUNNING,
    val statusMessage: String = "",
    val captchaRequired: Boolean = false,
    val createdAt: Long = currentTimeMillis(),
    val updatedAt: Long = createdAt
) {
    /** 이 단계 개수. 못 지운 수는 이 단계 종류의 번호 수다(단계마다 종류가 다르다). */
    fun itemCounts(): DeleteItemCounts = DeleteItemCounts(totalDeleted, totalSkipped, failures.numbersOf(deleteType).size,
        deletedThisRun = (totalDeleted - runStartDeleted).coerceAtLeast(0),
        earlierPhasesDeleted = carriedDeletedPosts + carriedDeletedComments)

    /**
     * Gson은 기록에 없는 목록·객체를 기본값 대신 null로 둔다(예전 기록). copy가 null 검사에 걸리지 않게 채운다.
     * 키는 @Transient라 저장되지 않으니 [twoCaptchaApiKey]로 채운다. 이어서 할 단계(followUp)도 같이 맞춘다.
     */
    @Suppress("USELESS_ELVIS", "SENSELESS_COMPARISON")
    fun withStoredDefaults(twoCaptchaApiKey: String = ""): DeleteTaskProgress = copy(
        twoCaptchaApiKey = twoCaptchaApiKey,
        restrictedPostNumbers = restrictedPostNumbers ?: emptyList(),
        retryPostNumbers = retryPostNumbers ?: emptyList(),
        newestFirstDonePosts = newestFirstDonePosts ?: emptyList(),
        failures = failures?.let {
            it.copy(postNumbers = it.postNumbers ?: emptyList(), commentNumbers = it.commentNumbers ?: emptyList(), reasons = it.reasons ?: emptyMap(),
                galleries = it.galleries ?: emptyMap(), postChecks = it.postChecks ?: emptyMap())
        } ?: DeleteFailures(),
        followUp = followUp?.withStoredDefaults()
    )

    fun normalizedForExecution(): DeleteTaskProgress {
        val effectiveRecommendFilter = recommendFilterEnabled || minRecommendToKeep >= 0
        val effectiveCommentFilter = commentFilterEnabled || minCommentToKeep >= 0
        val effectiveViewFilter = viewFilterEnabled
        val effectivePostContentFilter =
            postContentFilterEnabled || postContentRegex.isNotEmpty()
        val effectiveCommentContentFilter =
            commentContentFilterEnabled || commentRegexFilter.isNotEmpty()
        val effectiveDateFilter = dateFilterEnabled || minPostAgeDaysToDelete >= 0

        return copy(
            totalSkipped = maxOf(totalSkipped, currentGallerySkipped),
            recommendFilterEnabled = effectiveRecommendFilter,
            commentFilterEnabled = effectiveCommentFilter,
            viewFilterEnabled = effectiveViewFilter,
            postContentFilterEnabled = effectivePostContentFilter,
            commentContentFilterEnabled = effectiveCommentContentFilter,
            dateFilterEnabled = effectiveDateFilter,
            deleteNewestFirst =
                (deleteType == "posting" || deleteType == "comment") && deleteNewestFirst,
            deleteQuestionPosts = deleteType == "posting" && deleteQuestionPosts,
            minRecommendToKeep = when {
                minRecommendToKeep >= 0 -> minRecommendToKeep
                effectiveRecommendFilter -> 1
                else -> -1
            },
            minCommentToKeep = when {
                minCommentToKeep >= 0 -> minCommentToKeep
                effectiveCommentFilter -> 1
                else -> -1
            },
            minViewToKeep = when {
                minViewToKeep >= 0 && effectiveViewFilter -> minViewToKeep
                effectiveViewFilter -> 1
                else -> -1
            },
            minPostAgeDaysToDelete = when {
                minPostAgeDaysToDelete >= 0 -> minPostAgeDaysToDelete
                effectiveDateFilter -> 5
                else -> -1
            }
        )
    }
}

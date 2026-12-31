package com.dccleaner.app.model

import com.dccleaner.app.platform.generateDeleteTaskId

/**
 * 일반 삭제 개수. [skipped]는 지우지 않은 전부(조건으로 남김 + 못 지움)라 진행률·남은 시간 계산에 그대로 쓴다.
 * [failed]는 그중 못 지운 것(네트워크·디시 거절·캡챠).
 */
data class DeleteItemCounts(
    val deleted: Int = 0,
    val skipped: Int = 0,
    val failed: Int = 0,
    /** 함께 지우기에서 앞 단계가 지운 수. [deleted]는 지금 단계 수라 전체는 둘을 더한다. */
    val earlierPhasesDeleted: Int = 0
) {
    val kept: Int get() = (skipped - failed).coerceAtLeast(0)
}

/**
 * 일반 삭제에서 못 지운 것. 다시 시도할 갤로그 번호(종류별)와 이유별 수. 함께 지우기면 다음 단계로 이어진다.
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
     * 다시 시도는 이 댓글만 원글을 다시 읽어 내 글(또는 지워진 글)일 때만 지운다.
     */
    val postChecks: Map<String, String> = emptyMap(),
    /**
     * "조건 확인 필요": 추천·댓글·조회 조건을 보려고 글을 열지 못해 못 지운 글 번호 → 글 주소.
     * 다시 시도는 이 글만 글을 다시 열어 [keepCounts] 조건으로 지울 글일 때만 지운다.
     */
    val countChecks: Map<String, String> = emptyMap(),
    /** [countChecks]를 적을 때의 남길 기준(추천·댓글·조회 순, -1 = 안 봄). */
    val keepCounts: List<Int> = emptyList()
) {
    val total: Int get() = network + refused + captcha
    fun numbersOf(type: String): List<String> = if (type == "posting") postNumbers else commentNumbers
}

/** 끝난 일반 삭제 작업(함께 지우기면 두 단계 합)의 결과. 완료 화면과 "못 지운 것 다시 시도"에 쓴다. */
data class DeleteRunResult(
    val loginId: String, val counts: DeleteItemCounts, val failures: DeleteFailures,
    /** 목록 줄을 읽지 못해 건너뛴 갤러리 수(끝 요약·알림에 알린다). */
    val unreadGalleries: Int = 0,
    /** 추천·댓글·조회 수를 볼 수 없어(폐쇄된 갤러리 등) 남긴 글 수. */
    val uncheckedKept: Int = 0
)

/** 건너뛴 갤러리 안내(끝 요약 줄·완료 알림 공통). */
fun unreadGalleriesNote(count: Int): String = "갤러리 ${count}개는 목록을 읽지 못해 건너뜀"

/** 조건을 확인할 수 없어 남긴 글 안내(완료 알림). */
fun uncheckedKeptNote(count: Int): String = "확인 못 한 글 ${count}개는 남김"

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
    // 조건 확인 필요 글은 다시 시도가 같은 기준으로 글을 다시 열어 본다.
    fun keep(i: Int) = failures.keepCounts.getOrNull(i) ?: -1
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
        failures = DeleteFailures(galleries = failures.galleries, postChecks = failures.postChecks,
            countChecks = failures.countChecks, keepCounts = failures.keepCounts),
        recommendFilterEnabled = type == "posting" && keep(0) >= 0,
        commentFilterEnabled = type == "posting" && keep(1) >= 0,
        viewFilterEnabled = type == "posting" && keep(2) >= 0,
        minRecommendToKeep = if (type == "posting") keep(0) else -1,
        minCommentToKeep = if (type == "posting") keep(1) else -1,
        minViewToKeep = if (type == "posting") keep(2) else -1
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
    CAPTCHA_REQUIRED,
    NETWORK_ERROR,
    SERVICE_TIMEOUT,
    INTERRUPTED
}

data class DeleteTaskProgress(
    val id: String = generateDeleteTaskId(),
    val loginId: String,
    val deleteType: String,
    val selectedGalleries: List<String>,
    val galleryMap: Map<String, String>,
    // 지금은 이 객체를 저장하지 않지만, 나중에 저장·직렬화해도 키가 평문으로 남지 않게 둔다.
    @kotlin.jvm.Transient val twoCaptchaApiKey: String = "",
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
    /** true면 정규식과 "맞지 않는" 것만 지운다. */
    val postContentRegexNegate: Boolean = false,
    val commentContentRegexNegate: Boolean = false,
    val minPostAgeDaysToDelete: Int = -1,
    /** true면 쓴 지 [minPostAgeDaysToDelete]일 안 된 것만, false면 그만큼 지난 것만 지운다. */
    val dateRecentOnly: Boolean = false,
    val recordGuestbookLog: Boolean = true,
    /** 글+댓글을 함께 고르면 이 작업이 끝난 뒤 이어서 할 두 번째 단계. */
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
    /**
     * 작업을 시작할 때 갤로그에 있던 가장 큰 번호(종류별). 갤로그 번호는 갤러리와 상관없이 쓴 순서대로 커져서,
     * 이보다 크면 삭제를 시작한 뒤에 쓴 것이라 지우지 않는다. 그 종류가 없으면 아직 읽지 않은 것.
     */
    val newestAtStart: Map<String, Long> = emptyMap(),
    val totalDeleted: Int = 0,
    /** 지우지 않은 전부(조건으로 남김 + 못 지움). 못 지움을 나중에 지우면 여기서도 뺀다. */
    val totalSkipped: Int = 0,
    val state: DeleteTaskState = DeleteTaskState.RUNNING
) {
    /** 이 단계 개수. 못 지운 수는 이 단계 종류의 번호 수다(단계마다 종류가 다르다). */
    fun itemCounts(): DeleteItemCounts = DeleteItemCounts(totalDeleted, totalSkipped, failures.numbersOf(deleteType).size,
        earlierPhasesDeleted = carriedDeletedPosts + carriedDeletedComments)

    /** 시작할 때 이 종류의 목록이 비어 있었다. 그런데 목록에 글이 보이면 기준을 모르는 것이라, 조용히 거르고 "완료"하지 않는다. */
    val startedEmpty: Boolean get() = newestAtStart[deleteType] == 0L

    /** 삭제를 시작한 뒤에 쓴 것인지. 기준을 아는데 번호를 못 읽으면 지우지 않는 쪽으로 본다. */
    fun writtenAfterStart(postNo: String): Boolean =
        newestAtStart[deleteType]?.let { newest -> (postNo.toLongOrNull() ?: Long.MAX_VALUE) > newest } ?: false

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

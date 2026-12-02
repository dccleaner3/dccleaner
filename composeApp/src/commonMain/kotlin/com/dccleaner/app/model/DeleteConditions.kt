package com.dccleaner.app.model

/**
 * 앱을 다시 켜도 남겨 두는 글·댓글 삭제 조건. 계정과 상관없이 하나만 둔다.
 * "삭제 제한 말머리 글도 삭제하기"는 켜 둔 걸 잊으면 갤러리에서 차단될 수 있어 넣지 않는다.
 */
data class DeleteConditions(
    val minRecommendToKeep: String = "1",
    val minCommentToKeep: String = "1",
    val minViewToKeep: String = "1",
    val recommendFilterEnabled: Boolean = false,
    val commentFilterEnabled: Boolean = false,
    val viewFilterEnabled: Boolean = false,
    val postContentFilterEnabled: Boolean = false,
    val postContentRegex: String = "",
    val myPostFilterEnabled: Boolean = false,
    val dcconOnlyFilterEnabled: Boolean = false,
    val commentContentFilterEnabled: Boolean = false,
    val commentContentRegex: String = "",
    val dateFilterEnabled: Boolean = false,
    val deleteNewestFirst: Boolean = false,
    val minPostAgeDaysToDelete: String = "5",
    // 작성일·최근부터는 글·댓글이 따로 가진다. 위 넷은 [editedType] 것, 아래 넷은 다른 종류 것이다.
    val otherDateFilterEnabled: Boolean = false,
    val otherDeleteNewestFirst: Boolean = false,
    val otherMinPostAgeDaysToDelete: String = "5",
    val editedType: String = "posting",
    /** true면 "최근 N일 안에 쓴 것만", false면 "N일 지난 것만"(예전 동작). */
    val dateRecentOnly: Boolean = false,
    val otherDateRecentOnly: Boolean = false,
    // 아래는 위치 인자로 만드는 곳(탭·PC·안드로이드)이 순서를 잘못 넣지 않게 맨 끝에 둔다.
    /** true면 제목이 정규식과 "맞지 않는" 글만 지운다. */
    val postContentRegexNegate: Boolean = false,
    /** true면 내용이 정규식과 "맞지 않는" 댓글만 지운다. */
    val commentContentRegexNegate: Boolean = false
) {
    /** [type]을 설정 중인 종류로 보고 작성일·최근부터 값을 맞바꾼 사본. */
    fun editing(type: String): DeleteConditions = if (type == editedType) this else copy(
        dateFilterEnabled = otherDateFilterEnabled, deleteNewestFirst = otherDeleteNewestFirst, minPostAgeDaysToDelete = otherMinPostAgeDaysToDelete,
        otherDateFilterEnabled = dateFilterEnabled, otherDeleteNewestFirst = deleteNewestFirst, otherMinPostAgeDaysToDelete = minPostAgeDaysToDelete,
        dateRecentOnly = otherDateRecentOnly, otherDateRecentOnly = dateRecentOnly,
        editedType = type
    )

    /** [type]("posting"·"comment") 설정 시트에 보이는 조건을 기본값으로 돌린다. 작성일·최근부터는 지금 설정 중인 종류 값이다. */
    fun resetFor(type: String): DeleteConditions {
        val d = DeleteConditions()
        val shared = copy(dateFilterEnabled = d.dateFilterEnabled, minPostAgeDaysToDelete = d.minPostAgeDaysToDelete, deleteNewestFirst = d.deleteNewestFirst,
            dateRecentOnly = d.dateRecentOnly)
        return if (type == "posting") shared.copy(
            minRecommendToKeep = d.minRecommendToKeep, minCommentToKeep = d.minCommentToKeep, minViewToKeep = d.minViewToKeep,
            recommendFilterEnabled = false, commentFilterEnabled = false, viewFilterEnabled = false,
            postContentFilterEnabled = false, postContentRegex = d.postContentRegex, postContentRegexNegate = d.postContentRegexNegate
        ) else shared.copy(
            myPostFilterEnabled = false, dcconOnlyFilterEnabled = false,
            commentContentFilterEnabled = false, commentContentRegex = d.commentContentRegex, commentContentRegexNegate = d.commentContentRegexNegate
        )
    }

    /** [type] 시트에 켜진 조건이 하나라도 있으면 true(초기화 버튼을 보인다). 꺼진 조건에 남은 값은 보지 않는다. */
    fun hasAnyFor(type: String): Boolean = dateFilterEnabled || deleteNewestFirst || if (type == "posting") {
        recommendFilterEnabled || commentFilterEnabled || viewFilterEnabled || postContentFilterEnabled
    } else {
        myPostFilterEnabled || dcconOnlyFilterEnabled || commentContentFilterEnabled
    }
}

/** 작성일 조건 한 문장. 시트·탭 요약·시작 확인 창이 같은 말을 쓴다. [item]은 "글"·"댓글". */
fun dateConditionText(days: String, recentOnly: Boolean, item: String): String =
    if (recentOnly) "최근 ${days}일 안에 쓴 ${item}만 지워요" else "작성 후 ${days}일 지난 ${item}만 지워요"

/** 정규식 조건 한 문장. 시트·탭 요약·시작 확인 창이 같은 말을 쓴다. [type]은 "posting"·"comment". */
fun regexConditionText(regex: String, negate: Boolean, type: String, separator: String = "\u00A0· "): String {
    val (field, item) = if (type == "posting") "제목" to "글" else "내용" to "댓글"
    // 방향을 앞에 두고 정규식을 맨 뒤에 둔다. 긴 정규식이 줄임표로 잘려도 "맞지 않는"은 보이게(줄바꿈 없는 공백으로 붙임).
    return "${field}이 정규식과 ${if (negate) "맞지\u00A0않는" else "맞는"} ${item}만 지워요$separator‘$regex’"
}

/**
 * [type]("posting"·"comment")에 켜진 조건을 "~만 지워요" 문장으로. 탭 요약과 시작 확인 창이 쓴다(PC·안드로이드 같은 말).
 * 비면 조건이 없는 것이다. 작성일·최근부터는 [type] 것을 쓴다.
 */
fun DeleteConditions.conditionLines(type: String, deleteQuestionPosts: Boolean): List<String> = with(editing(type)) {
    buildList {
        if (type == "posting") {
            if (recommendFilterEnabled) add("추천 ${minRecommendToKeep.ifBlank { "1" }}개 미만인 글만 지워요")
            if (commentFilterEnabled) add("댓글 ${minCommentToKeep.ifBlank { "1" }}개 미만인 글만 지워요")
            if (viewFilterEnabled) add("조회 ${minViewToKeep.ifBlank { "1" }}회 미만인 글만 지워요")
            if (postContentFilterEnabled) add(regexConditionText(postContentRegex, postContentRegexNegate, "posting"))
        } else {
            when {
                myPostFilterEnabled && dcconOnlyFilterEnabled -> add("내 글에 단 댓글 또는 디시콘 댓글만 지워요")
                myPostFilterEnabled -> add("내 글에 단 댓글만 지워요")
                dcconOnlyFilterEnabled -> add("디시콘 댓글만 지워요")
            }
            if (commentContentFilterEnabled) add(regexConditionText(commentContentRegex, commentContentRegexNegate, "comment"))
        }
        val item = if (type == "posting") "글" else "댓글"
        if (dateFilterEnabled) add(dateConditionText(minPostAgeDaysToDelete.ifBlank { "5" }, dateRecentOnly, item))
        if (deleteNewestFirst) add("최근 ${item}부터 지워요")
        if (type == "posting" && deleteQuestionPosts) add("삭제 제한 말머리 글도 묻지 않고 지워요")
    }
}

/** 작업 기록 한 단계에 저장된 조건 문장(그 단계 종류 것만). 이어하기는 화면 조건이 아니라 이 조건으로 지운다. */
fun DeleteTaskProgress.savedConditionLines(): List<String> = normalizedForExecution().run {
    DeleteConditions(
        minRecommendToKeep = "$minRecommendToKeep", minCommentToKeep = "$minCommentToKeep", minViewToKeep = "$minViewToKeep",
        recommendFilterEnabled = recommendFilterEnabled, commentFilterEnabled = commentFilterEnabled, viewFilterEnabled = viewFilterEnabled,
        postContentFilterEnabled = postContentFilterEnabled, postContentRegex = postContentRegex,
        myPostFilterEnabled = myPostFilterEnabled, dcconOnlyFilterEnabled = dcconOnlyFilterEnabled,
        commentContentFilterEnabled = commentContentFilterEnabled, commentContentRegex = commentRegexFilter,
        dateFilterEnabled = dateFilterEnabled, deleteNewestFirst = deleteNewestFirst, minPostAgeDaysToDelete = "$minPostAgeDaysToDelete",
        editedType = deleteType, dateRecentOnly = dateRecentOnly,
        postContentRegexNegate = postContentRegexNegate, commentContentRegexNegate = commentContentRegexNegate
    ).conditionLines(deleteType, deleteQuestionPosts)
}

/** 번호만 지우는 작업(못 지운 것 다시 시도·삭제 제한 말머리 저장분)이면 그 설명, 아니면 null. 이런 작업엔 조건이 없다. */
private fun DeleteTaskProgress.numbersOnlyText(): String? = when {
    RETRY_FAILED_GALLERY in selectedGalleries || retryPostNumbers.isNotEmpty() -> "못 지운 것만 다시 지워요"
    restrictedPostNumbers.isNotEmpty() -> "삭제 제한 말머리 글만 지워요"
    else -> null
}

/**
 * 이어할 작업 카드의 조건 한 줄: (첫 조건, 나머지 조건 수). 함께 지우기면 두 단계 조건을 이어 센다.
 * 카드는 첫 조건이 길면 줄이고 " 외 N개"는 늘 보이게 따로 붙인다.
 */
fun DeleteTaskProgress.savedConditionSummary(): Pair<String, Int> {
    numbersOnlyText()?.let { return it to 0 }
    val lines = listOfNotNull(this, followUp).flatMap { it.savedConditionLines() }
    return (lines.firstOrNull() ?: "조건 없이 모두 지워요") to (lines.size - 1).coerceAtLeast(0)
}

/**
 * 이어할 작업의 저장된 조건이 지금 화면 조건([current]·[deleteQuestionPosts])과 다르면 true. 단계마다 그 종류 조건만 비교한다.
 * 화면 값은 시작할 때처럼 숫자로 읽는다(빈 칸은 기본값). 번호만 지우는 작업은 조건을 쓰지 않아 false.
 */
fun DeleteTaskProgress.conditionsDifferFrom(current: DeleteConditions, deleteQuestionPosts: Boolean): Boolean {
    fun String.num(default: Int) = (toIntOrNull() ?: default).toString()
    val screen = current.copy(
        minRecommendToKeep = current.minRecommendToKeep.num(1), minCommentToKeep = current.minCommentToKeep.num(1),
        minViewToKeep = current.minViewToKeep.num(1),
        minPostAgeDaysToDelete = current.minPostAgeDaysToDelete.num(5), otherMinPostAgeDaysToDelete = current.otherMinPostAgeDaysToDelete.num(5)
    )
    // 단계마다 따로 본다: 번호만 지우는 단계는 조건이 없어 건너뛴다.
    return listOfNotNull(this, followUp).filter { it.numbersOnlyText() == null }
        .any { it.savedConditionLines() != screen.conditionLines(it.deleteType, deleteQuestionPosts) }
}

/** 이어하기를 삭제 시작 창 없이 바로 이어 가는 작업: 번호만 지우는 작업(조건·갤러리 선택이 없어 창에 보일 것도, 초고속으로 바꿀 것도 없다). */
fun DeleteTaskProgress.resumesWithoutStartDialog(): Boolean = numbersOnlyText() != null

/**
 * 이어할 작업의 저장된 조건을 화면 조건에 덮은 값(설정 중인 종류는 [task]의 첫 단계). 이어하기는 이 값을 화면에 넣고 삭제 시작 창을 연다.
 * 작업에 있는 종류의 조건만 바꾸고, 작업에 없는 종류 조건과 꺼진 조건의 숫자·정규식 칸은 화면 값을 둔다.
 */
fun DeleteConditions.withSavedTask(task: DeleteTaskProgress): DeleteConditions =
    listOfNotNull(task, task.followUp).map { it.normalizedForExecution() }.fold(editing(task.deleteType)) { c, p ->
        fun Int.or(screen: String) = if (this >= 0) toString() else screen
        val typed = if (p.deleteType == "posting") c.copy(
            recommendFilterEnabled = p.recommendFilterEnabled, minRecommendToKeep = p.minRecommendToKeep.or(c.minRecommendToKeep),
            commentFilterEnabled = p.commentFilterEnabled, minCommentToKeep = p.minCommentToKeep.or(c.minCommentToKeep),
            viewFilterEnabled = p.viewFilterEnabled, minViewToKeep = p.minViewToKeep.or(c.minViewToKeep),
            postContentFilterEnabled = p.postContentFilterEnabled,
            postContentRegex = if (p.postContentFilterEnabled) p.postContentRegex else c.postContentRegex,
            postContentRegexNegate = p.postContentFilterEnabled && p.postContentRegexNegate
        ) else c.copy(
            myPostFilterEnabled = p.myPostFilterEnabled, dcconOnlyFilterEnabled = p.dcconOnlyFilterEnabled,
            commentContentFilterEnabled = p.commentContentFilterEnabled,
            commentContentRegex = if (p.commentContentFilterEnabled) p.commentRegexFilter else c.commentContentRegex,
            commentContentRegexNegate = p.commentContentFilterEnabled && p.commentContentRegexNegate
        )
        if (p.deleteType == task.deleteType) typed.copy(
            dateFilterEnabled = p.dateFilterEnabled, minPostAgeDaysToDelete = p.minPostAgeDaysToDelete.or(c.minPostAgeDaysToDelete),
            dateRecentOnly = p.dateFilterEnabled && p.dateRecentOnly, deleteNewestFirst = p.deleteNewestFirst
        ) else typed.copy(
            otherDateFilterEnabled = p.dateFilterEnabled, otherMinPostAgeDaysToDelete = p.minPostAgeDaysToDelete.or(c.otherMinPostAgeDaysToDelete),
            otherDateRecentOnly = p.dateFilterEnabled && p.dateRecentOnly, otherDeleteNewestFirst = p.deleteNewestFirst
        )
    }

/** 작업에 게시글 단계가 있으면 그 "삭제 제한 말머리 글도 삭제" 값, 없으면 null(화면 값을 둔다). */
fun DeleteTaskProgress.savedDeleteQuestionPosts(): Boolean? =
    listOfNotNull(this, followUp).firstOrNull { it.deleteType == "posting" }?.deleteQuestionPosts

/**
 * 이어하기로 연 삭제 시작 창의 갤러리 검사에 쓸 id → 이름: 지금 목록([listed])에 이 작업의 [type] 단계에 저장된 갤러리 정보를 더한다.
 * 이미 다 지워 목록에서 빠진 갤러리가 있어도 "갤러리 목록을 불러온 뒤 다시 시도"에 막히지 않고 저장된 진행에서 이어 간다.
 */
fun DeleteTaskProgress.resumeGalleryMap(type: String, listed: Map<String, String>): Map<String, String> =
    listOfNotNull(this, followUp).firstOrNull { it.deleteType == type }?.galleryMap.orEmpty() + listed

/**
 * 이어하기로 연 삭제 시작 창에서 일반·2Captcha로 시작을 눌렀을 때, 저장된 진행에서 이어 가도 되면 true.
 * 창이 보여 준 화면 조건·갤러리([selections]: 종류 → 고른 갤러리)가 작업과 그대로일 때만이다. 창에서 무엇이 바뀌었으면
 * false이고, 그때는 창에 보인 조건으로 새로 시작한다(보이지 않은 옛 조건으로 지우지 않게).
 * 갤러리는 지금 목록([listed]: 종류 → 목록의 갤러리)에서 빠진 저장 갤러리를 빼고 비교한다(목록을 다시 받으면 화면 선택에서 빠진다).
 * 화면 선택이 비었거나 작업에 없는 갤러리가 있으면 이어 가지 않는다(지우는 범위를 넓히지 않는다).
 */
fun DeleteTaskProgress.resumableFrom(
    current: DeleteConditions, deleteQuestionPosts: Boolean, selections: Map<String, List<String>>, listed: Map<String, Set<String>>
): Boolean {
    val phases = listOfNotNull(this, followUp)
    return !conditionsDifferFrom(current, deleteQuestionPosts) &&
        phases.map { it.deleteType }.toSet() == selections.keys &&
        phases.all { phase ->
            val selection = selections[phase.deleteType].orEmpty()
            val present = listed[phase.deleteType].orEmpty()
            val vanished = phase.selectedGalleries.filterNot { it in present }.toSet()
            selection.isNotEmpty() && selection.all { it in phase.selectedGalleries } &&
                selection.filterNot { it in vanished } == phase.selectedGalleries.filterNot { it in vanished }
        }
}

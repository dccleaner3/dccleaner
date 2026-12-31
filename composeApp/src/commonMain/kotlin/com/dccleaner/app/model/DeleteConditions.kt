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

private const val REGEX_SYMBOLS = "\\^$.?*+()[]{}/"

/**
 * 정규식 기호가 없는 짧은 말(또는 "광고|홍보"처럼 그런 말을 이은 것). 그 말이 든 것을 찾을 뿐이라 화면에 "정규식"이라고 하지 않는다.
 * 길면 문장이 잘려 "안 들어간"이 안 보일 수 있어 뺀다.
 */
fun isPlainWord(regex: String): Boolean = regex.replace(ESCAPED_SYMBOL, "가").let { bare ->
    bare.length <= 10 && "\\|" !in regex && bare.none { it in REGEX_SYMBOLS } && bare.split('|').none { it.isBlank() }
}

/** `\[`처럼 막아 글자 그대로 찾는 기호. */
private val ESCAPED_SYMBOL = Regex("""\\([^A-Za-z0-9])""")

/** "제목에 ‘광고’ 글자가 들어간", "제목에 ‘광고’ 또는 ‘홍보’ 글자가 들어간", "제목이 ‘^광고’ 정규식과 맞는". [field]는 "제목"·"내용". */
fun regexPhrase(field: String, regex: String, negate: Boolean): String {
    if (!isPlainWord(regex)) return "${field}이 ‘$regex’ 정규식과 ${if (negate) "맞지\u00A0않는" else "맞는"}"
    val words = regex.split('|').map { "‘${it.replace(ESCAPED_SYMBOL, "$1")}’" }
    return "${field}에 ${words.joinToString(if (negate) "·" else " 또는 ")} 글자가 ${if (!negate) "들어간" else if (words.size > 1) "하나도 안\u00A0들어간" else "안\u00A0들어간"}"
}

/** `/…/i` 모양이면 "/"도 기호다. */
private val SLASH_FORM = Regex("^/.+/[a-zA-Z]*$")

/** 기호까지 글자 그대로 찾게 막은 식(`[공지]` → `\[공지\]`). 일부러 쓴 정규식 같으면(`(?`·막은 기호·`|`·`/…/i`·긴 식) null. */
fun literalRegex(regex: String): String? =
    if (regex.length > 20 || "(?" in regex || '\\' in regex || '|' in regex || regex.matches(SLASH_FORM) || regex.none { it in REGEX_SYMBOLS }) null
    else regex.map { if (it in REGEX_SYMBOLS) "\\$it" else "$it" }.joinToString("")

/** 글자 그대로 찾는 줄 알고 더(덜) 지우지 않게 입력 칸 아래에 알릴 말. `[공지]`는 "공"이나 "지" 한 글자만 있어도 맞는다. */
fun regexInputNote(regex: String, negate: Boolean): String? {
    val bare = regex.replace(ESCAPED_SYMBOL, "")
    // 짝이 없는 `]`·`}`와 반복이 아닌 `{`는 엔진도 글자로 읽는다.
    val symbols = bare.toSet().filter {
        when (it) {
            '/' -> regex.matches(SLASH_FORM)
            ']' -> '[' in bare
            '{', '}' -> bare.contains(Regex("\\{\\d+(,\\d*)?\\}"))
            else -> it in REGEX_SYMBOLS
        }
    }
    return when {
        symbols.isNotEmpty() -> "${symbols.joinToString(" ")} 기호가 있어 ${if (negate) "다르게" else "더"} 지워질 수 있어요" +
            literalRegex(regex)?.let { "\n‘$regex’만 찾으려면 이렇게 써요: $it" }.orEmpty()
        regex.any { it in 'a'..'z' || it in 'A'..'Z' } -> "영문은 대소문자를 구분해요"
        else -> null
    }
}

/** 정규식 조건 한 문장. 시트·탭 요약·시작 확인 창이 같은 말을 쓴다. [type]은 "posting"·"comment". */
fun regexConditionText(regex: String, negate: Boolean, type: String, separator: String = "\u00A0· "): String {
    val (field, item) = if (type == "posting") "제목" to "글" else "내용" to "댓글"
    if (isPlainWord(regex)) return "${regexPhrase(field, regex, negate)} ${item}만 지워요"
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

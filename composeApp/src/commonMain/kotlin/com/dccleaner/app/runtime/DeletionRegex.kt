package com.dccleaner.app.runtime

/**
 * 삭제 조건 정규식을 쓸 수 없는 이유("syntax"·"too_large"·"matches_empty"), 쓸 수 있으면 null.
 * 앱과 초고속 삭제 서버가 같은 엔진(RE2)과 같은 규칙으로 판정한다. 빈칸·길이는 따로 본다.
 */
expect fun deletionRegexProblemCode(text: String): String?

/** 정규식 조건 길이 한도. 초고속 삭제 서버와 같은 값이라 일반 삭제도 같이 묶는다. */
const val MAX_DELETION_REGEX_LENGTH = 200

/**
 * 삭제 조건의 글 제목·댓글 내용 정규식을 검사한다. `/패턴/플래그`도 받는다. 시작할 때·조건 시트가 이걸로 본다.
 * 못 쓰면 사용자 문구를 담은 [IllegalArgumentException]. [label]이 "댓글"로 시작하면 오류 문구가 댓글 기준이다.
 */
fun String.validateDeletionRegex(enabled: Boolean, label: String) {
    if (!enabled) return
    if (isBlank()) throw IllegalArgumentException("$label 정규식을 입력해 주세요.")
    if (length > MAX_DELETION_REGEX_LENGTH) throw IllegalArgumentException("$label 정규식은 ${MAX_DELETION_REGEX_LENGTH}자까지 입력할 수 있어요.")
    when (deletionRegexProblemCode(this)) {
        null -> Unit
        "too_large" -> throw IllegalArgumentException("$label 정규식의 반복이 너무 많아요. 더 짧게 바꿔 주세요.")
        // `광고|`·`a*`처럼 빈 글자에도 맞으면 모든 글에 걸린다(쓰다 만 채로 시작하면 전부 지운다). 댓글 자동 정리와 같은 규칙.
        "matches_empty" -> {
            val target = if (label.startsWith("댓글")) "댓글" else "글"
            val hint = if (".*" in this) " · .*는 .+로 바꿔 주세요" else ""
            throw IllegalArgumentException("아무 글자 없이도 맞아 모든 ${target}에 걸려요$hint")
        }
        else -> throw IllegalArgumentException("$label 정규식이 올바르지 않아요. 전후방 탐색 (?=…)·(?!…)과 역참조 \\1은 쓸 수 없어요. ‘~가 없는 것’은 그 말만 쓰고 ‘맞지 않는 것만’을 골라 주세요.")
    }
}

package com.dccleaner.app.runtime

/**
 * 삭제 조건 정규식을 쓸 수 없는 이유("syntax"·"too_large"·"matches_empty"·"ambiguous_flags"), 쓸 수 있으면 null.
 * 앱과 초고속 삭제 서버가 같은 엔진(RE2)과 같은 규칙으로 판정한다. 빈칸·길이는 따로 본다.
 */
expect fun deletionRegexProblemCode(text: String): String?

/** 줄바꿈·줄 구분 글자(워드·웹에서 복사한 여러 줄에 섞임). 갤로그 글자를 읽을 때 빈칸이 되거나 거의 안 나와 식에 들면 사실상 안 맞는다. */
fun String.hasRegexLineBreak(): Boolean = any { it in "\n\r\u000B\u000C\u0085\u2028\u2029" }

/** 탭·줄 바꿈 없는 빈칸·폭 없는 빈칸·소프트 하이픈. 갤로그 글자를 읽을 때 보통 빈칸으로 바뀌거나 빠져서 식에 들면 아무 데도 안 맞는다. */
fun String.hasRegexInvisibleChar(): Boolean = any { it in "\t\u00A0\u200B\u00AD\uFEFF" }

/** 정규식 조건 길이 한도. 초고속 삭제 서버와 같은 값이라 일반 삭제도 같이 묶는다. */
const val MAX_DELETION_REGEX_LENGTH = 200

/**
 * `/board/view`처럼 끝 `/꼬리`가 설정(플래그)인지 글자인지 애매할 때("ambiguous_flags") 안내. 조건 시트는 그대로, 시작 창은 앞에 이름을 붙인다.
 * 고침법 둘: 지금까지와 같은 뜻(예전엔 꼬리의 i·m·s만 설정으로 썼다 → `/board/i`)과 글자 그대로(앞 `/`를 뺀 `board/view`).
 * "꼬리만 지우기"나 `\/`는 권하지 않는다: `/board`는 "/board" 글자가 되고 `\/`는 뜻이 바뀌어 "맞지 않는 것만"에서 넓게 지운다(리뷰 12-09).
 */
fun ambiguousFlagsHint(text: String): String {
    val tail = text.substringAfterLast('/')
    val pattern = text.substring(1, text.length - tail.length - 1)
    val flags = "ims".filter { it in tail }
    fun short(s: String) = if (s.length > 24) "…" + s.takeLast(16) else s
    val same = short("/$pattern/$flags")
    val literal = short(text.drop(1))
    return "끝의 ‘/$tail’ 부분이 설정인지 글자인지 애매해요. 지금처럼 지우려면 ‘$same’, 글자 그대로 찾으려면 ‘$literal’처럼 써\u00A0주세요"
}

/**
 * 삭제 조건의 글 제목·댓글 내용 정규식을 검사한다. `/패턴/플래그`도 받는다. 시작할 때·조건 시트가 이걸로 본다.
 * 못 쓰면 사용자 문구를 담은 [IllegalArgumentException]. [label]이 "댓글"로 시작하면 오류 문구가 댓글 기준이다.
 */
fun String.validateDeletionRegex(enabled: Boolean, label: String) {
    if (!enabled) return
    if (isBlank()) throw IllegalArgumentException("$label 정규식을 입력해 주세요.")
    if (length > MAX_DELETION_REGEX_LENGTH) throw IllegalArgumentException("$label 정규식은 ${MAX_DELETION_REGEX_LENGTH}자까지 입력할 수 있어요.")
    // 갤로그 글자는 앞뒤 공백이 없어서 `공지 `는 "…공지"로 끝나는 글에 안 맞는다("맞지 않는 것만"이면 남길 글을 지운다).
    // 자동완성이 붙인 빈칸이 흔하다. 예전에 저장한 식도 고칠 때까지 막는다(일부러 쓴 빈칸은 [ ]로 쓸 수 있다).
    if (this != trim()) throw IllegalArgumentException("$label 정규식 앞뒤에 빈칸이나 줄바꿈이 있어요. 지워 주세요(빈칸을 찾으려면 [ ]로 써요).")
    // 한 줄 칸에 여러 줄을 붙여 넣으면 첫 줄만 보이고, 줄바꿈이 든 식은 어떤 제목·댓글에도 안 맞아 "맞지 않는 것만"이면 전부 지운다.
    if (hasRegexLineBreak()) throw IllegalArgumentException("$label 정규식에 줄바꿈이 있어요. 한 줄로 써 주세요(여러 개는 광고|홍보처럼 |로 이어요).")
    if (hasRegexInvisibleChar()) throw IllegalArgumentException("$label 정규식에 탭이나 눈에 안 보이는 글자가 있어요. 지우고 다시 써 주세요(빈칸이 필요하면 보통 빈칸으로).")
    when (deletionRegexProblemCode(this)) {
        null -> Unit
        "too_large" -> throw IllegalArgumentException("$label 정규식의 반복이 너무 많아요. 더 짧게 바꿔 주세요.")
        // `광고|`·`a*`처럼 빈 글자에도 맞으면 모든 글에 걸린다(쓰다 만 채로 시작하면 전부 지운다). 댓글 자동 정리와 같은 규칙.
        "matches_empty" -> {
            val target = if (label.startsWith("댓글")) "댓글" else "글"
            val hint = if (".*" in this) " · .*는 .+로 바꿔 주세요" else ""
            throw IllegalArgumentException("아무 글자 없이도 맞아 모든 ${target}에 걸려요$hint")
        }
        // 예전에 저장한 `/공지|일기/x`가 업데이트로 뜻이 바뀌어 "맞지 않는 것만"에서 거의 다 지우지 않게, 고칠 때까지 막는다.
        "ambiguous_flags" -> throw IllegalArgumentException("$label 정규식 ${ambiguousFlagsHint(this)}.")
        else -> throw IllegalArgumentException("$label 정규식이 올바르지 않아요. 전후방 탐색 (?=…)·(?!…)과 역참조 \\1은 쓸 수 없어요. ‘~가 없는 것’은 그 말만 쓰고 ‘맞지 않는 것만’을 골라 주세요.")
    }
}

package com.dccleaner.app.runtime

import com.dccleaner.re2j.DeletionRegexSize
import com.dccleaner.re2j.Pattern

// ===== 공유 규칙 시작: dccleaner `composeApp/src/jvmMain/.../runtime/Re2DeletionRegex.kt`와
// dccleaner-fast `composeApp/src/jvmMain/.../runtime/DeletionRegex.kt`에 글자 그대로 같게 둔다(앱과 서버가 같은 판정).
// 정규식은 RE2(되돌아가지 않아 글자 수 × 식 크기만큼만 걸리는 엔진)로 읽는다. 앞뒤 확인 (?=…)(?!…)·되돌려 쓰기 \1은 없다.

// 끝 `/` 뒤가 영문자로만 돼 있으면 `/패턴/플래그` 모양이다. 흔한 플래그 글자(i·m·s, 뜻 없는 g·u·y, 대문자 포함)만이면 플래그로 읽고,
// 다른 영문자가 섞이면(`/board/view`, `/공지|일기/x`) 설정인지 글자인지 애매해 [REGEX_AMBIGUOUS_FLAGS]로 막는다(사용자 2026-12-09).
// 예전엔 꼬리를 플래그로 읽어 저장된 식의 뜻이 업데이트로 조용히 바뀌지 않게 하려는 것이다. `\/`도 예전처럼 특별히 보지 않는다
// (`/광고\/i`는 패턴이 `\`로 끝나 문법 오류로 막힌다. 글자로 받으면 "맞지 않는 것만"에서 넓게 지울 수 있다, 리뷰 12-09).
private val SLASH_FORM = Regex("^/(.+)/([a-zA-Z]*)$")
private const val FLAG_LETTERS = "imsguyIMSGUY"

/** `/패턴/꼬리` 모양이면 (패턴, 꼬리), 아니면 null. */
private fun slashForm(text: String): Pair<String, String>? {
    val (pattern, tail) = SLASH_FORM.find(text)?.destructured ?: return null
    return pattern to tail
}

/** 끝 `/꼬리`가 플래그인지 글자인지 애매하면 그 꼬리(`view`), 아니면 null. */
fun ambiguousRegexFlags(text: String): String? = slashForm(text)?.second?.takeIf { tail -> tail.any { it !in FLAG_LETTERS } }

/** `/패턴/플래그`(소문자 i·m·s만 뜻이 있다)를 패턴과 RE2 플래그로. 아니면 통째로 패턴. */
private fun splitFlags(text: String): Pair<String, Int> {
    val (pattern, flags) = slashForm(text) ?: return text to 0
    var bits = 0
    if ('i' in flags) bits = bits or Pattern.CASE_INSENSITIVE
    if ('m' in flags) bits = bits or Pattern.MULTILINE
    if ('s' in flags) bits = bits or Pattern.DOTALL
    return pattern to bits
}

/**
 * 식 크기 한도(파서 트리 기준, [DeletionRegexSize]). 겹친 반복은 컴파일만으로 메모리를 다 쓰고(`(((a{1000}){1000}){1000})`),
 * 없어도 되는 반복이 길게 이어지면 판정 중 스택이 넘친다. 트리 크기는 실제 명령 수와 거의 같다(리뷰 무작위 2,000만 식).
 * 사용자 2026-11-22 "1,000"은 예전 글자 세기 단위였고, 같은 예(`(a{100}){100}` 막힘, `ㅋ{3,}`·`.{1,100}` 됨)를 지키는 트리 단위 값이 2,000이다.
 */
const val MAX_DELETION_REGEX_SIZE = 2_000L

/** [deletionRegexProblem]이 돌려주는 값. */
const val REGEX_SYNTAX = "syntax"
const val REGEX_TOO_LARGE = "too_large"
const val REGEX_MATCHES_EMPTY = "matches_empty"
const val REGEX_AMBIGUOUS_FLAGS = "ambiguous_flags"

/**
 * 쓸 수 없는 정규식이면 이유([REGEX_SYNTAX]·[REGEX_TOO_LARGE]·[REGEX_MATCHES_EMPTY]·[REGEX_AMBIGUOUS_FLAGS]), 쓸 수 있으면 null.
 * 빈칸·길이는 따로 본다.
 */
fun deletionRegexProblem(text: String): String? {
    if (ambiguousRegexFlags(text) != null) return REGEX_AMBIGUOUS_FLAGS
    val (pattern, flags) = splitFlags(text)
    return try {
        if (DeletionRegexSize.of(pattern) > MAX_DELETION_REGEX_SIZE) return REGEX_TOO_LARGE
        // `광고|`·`a*`처럼 빈 글자에도 맞으면 모든 글에 걸린다(쓰다 만 채로 시작하면 전부 지운다).
        if (Pattern.compile(pattern, flags).matcher("").find()) REGEX_MATCHES_EMPTY else null
    } catch (_: StackOverflowError) {
        REGEX_TOO_LARGE
    } catch (_: Exception) {
        REGEX_SYNTAX
    }
}

/** 삭제 조건 정규식. 쓸 수 없으면 null. */
fun compileDeletionRegex(text: String): Pattern? =
    if (text.isBlank() || deletionRegexProblem(text) != null) null
    else splitFlags(text).let { (pattern, flags) -> Pattern.compile(pattern, flags) }

/** 글 하나에 정규식을 맞춰 보는 시간 한도. */
const val DELETION_REGEX_TIMEOUT_MILLIS = 50L

private class RegexTimeout : RuntimeException(null, null, false, false)

/**
 * RE2는 글자 위치마다 charAt으로 읽고, 한 위치에서 하는 일은 식 크기에 묶인다.
 * 그래서 읽을 때마다 시간을 보면 오래 걸리는 식도 한도 근처에서 끊긴다.
 */
private class DeadlineChars(private val text: CharSequence, private val deadline: Long) : CharSequence {
    override val length: Int get() = text.length
    override fun get(index: Int): Char {
        if (System.nanoTime() - deadline > 0) throw RegexTimeout()
        return text[index]
    }
    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
        DeadlineChars(text.subSequence(startIndex, endIndex), deadline)
    override fun toString(): String = text.toString()
}

/** 맞으면 true, 안 맞으면 false, [timeoutMillis] 안에 못 끝내면(또는 스택이 넘치면) null. */
fun Pattern.containsMatchWithin(text: String, timeoutMillis: Long = DELETION_REGEX_TIMEOUT_MILLIS): Boolean? = try {
    matcher(DeadlineChars(text, System.nanoTime() + timeoutMillis * 1_000_000)).find()
} catch (_: RegexTimeout) {
    null
} catch (_: StackOverflowError) {
    null
}

/**
 * 갤로그 목록은 긴 댓글을 앞 200자 안팎만 보여 준다(2026-11-22 공개 갤로그 댓글 132개 표본: 최대 199자, 191~199자에 몰림).
 * 잘린 댓글은 뒤쪽 내용을 모르므로 "맞지 않는 것만"에서는 이 길이 이상이면 남긴다. 표본 기준이라 여유를 두었다.
 */
const val COMMENT_MAY_BE_CUT_LENGTH = 180

/**
 * 정규식 조건으로 이 글·댓글을 지울지. [negate]면 "맞지 않는 것만 지우기".
 * 내용을 모르거나(빈 글자) 시간 안에 판정하지 못하면(null을 [onTimeout]에 알림) 어느 쪽이든 남긴다.
 * [mayBeCut](댓글)이면 [COMMENT_MAY_BE_CUT_LENGTH]자 이상은 뒤가 잘렸을 수 있어 "맞지 않는 것만"에서 남기고,
 * "맞는 것만"에서도 끝에 붙는 식(`$`, `\z`)이면 남긴다(잘린 앞부분만 식에 맞을 수 있어서).
 */
fun Pattern.selectsForDeletion(text: String, negate: Boolean, mayBeCut: Boolean = false, onTimeout: () -> Unit = {}): Boolean {
    if (text.isEmpty()) return false
    if (mayBeCut && text.length >= COMMENT_MAY_BE_CUT_LENGTH && (negate || anchorsAtEnd(pattern()))) return false
    val matched = containsMatchWithin(text) ?: return false.also { onTimeout() }
    return matched != negate
}

/** 식에 글 끝 고정(글자 모음 밖의 `$`, 또는 `\z`)이 있는지. */
internal fun anchorsAtEnd(regex: String): Boolean {
    var inClass = false
    var i = 0
    while (i < regex.length) {
        val c = regex[i]
        when {
            c == '\\' -> { if (!inClass && regex.getOrNull(i + 1) == 'z') return true; i++ }
            inClass -> if (c == ']') inClass = false
            c == '[' -> inClass = true
            c == '$' -> return true
        }
        i++
    }
    return false
}
// ===== 공유 규칙 끝

actual fun deletionRegexProblemCode(text: String): String? = deletionRegexProblem(text)

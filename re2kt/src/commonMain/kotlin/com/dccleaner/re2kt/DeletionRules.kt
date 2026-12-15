package com.dccleaner.re2kt

import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

// 앱 `composeApp/src/jvmMain/.../runtime/Re2DeletionRegex.kt`의 "공유 규칙" 구역을 웹(Wasm)용으로 옮긴 판.
// 다른 곳은 플랫폼 차이 셋뿐이다: 시간(System.nanoTime → TimeSource.Monotonic), 스택 넘침(StackOverflowError는 공용 코틀린에 없다 →
// Exception이 아닌 Error), RegexTimeout의 부모. 그 밖의 줄은 앱 구역과 같게 둔다. 앱 구역을 고치면 여기도 고치고
// 앱 desktopTest(WebDeletionRegexParityTest)가 두 판을 대조한다.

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

/** 식 크기 한도(파서 트리 기준, [DeletionRegexSize]). 앱과 같은 값. */
const val MAX_DELETION_REGEX_SIZE = 2_000L

const val REGEX_SYNTAX = "syntax"
const val REGEX_TOO_LARGE = "too_large"
const val REGEX_MATCHES_EMPTY = "matches_empty"
const val REGEX_AMBIGUOUS_FLAGS = "ambiguous_flags"

/** 쓸 수 없는 정규식이면 이유, 쓸 수 있으면 null. 빈칸·길이는 따로 본다. */
fun deletionRegexProblem(text: String): String? {
    if (ambiguousRegexFlags(text) != null) return REGEX_AMBIGUOUS_FLAGS
    val (pattern, flags) = splitFlags(text)
    return try {
        if (DeletionRegexSize.of(pattern) > MAX_DELETION_REGEX_SIZE) return REGEX_TOO_LARGE
        if (Pattern.compile(pattern, flags).matcher("").find()) REGEX_MATCHES_EMPTY else null
    } catch (e: Exception) {
        REGEX_SYNTAX
    } catch (_: Error) {
        // 앱의 StackOverflowError 자리. Wasm은 스택 넘침을 잡지 못하지만 크기 한도가 먼저 막는다.
        REGEX_TOO_LARGE
    }
}

/** 삭제 조건 정규식. 쓸 수 없으면 null. */
fun compileDeletionRegex(text: String): Pattern? =
    if (text.isBlank() || deletionRegexProblem(text) != null) null
    else splitFlags(text).let { (pattern, flags) -> Pattern.compile(pattern, flags) }

/** 글 하나에 정규식을 맞춰 보는 시간 한도. */
const val DELETION_REGEX_TIMEOUT_MILLIS = 50L

private class RegexTimeout : RuntimeException()

/** RE2는 글자 위치마다 get으로 읽고, 한 위치에서 하는 일은 식 크기에 묶인다. 읽을 때마다 시간을 본다. */
private class DeadlineChars(private val text: CharSequence, private val deadline: TimeSource.Monotonic.ValueTimeMark) : CharSequence {
    override val length: Int get() = text.length
    override fun get(index: Int): Char {
        if (deadline.hasPassedNow()) throw RegexTimeout()
        return text[index]
    }
    override fun subSequence(startIndex: Int, endIndex: Int): CharSequence =
        DeadlineChars(text.subSequence(startIndex, endIndex), deadline)
    override fun toString(): String = text.toString()
}

/** 맞으면 true, 안 맞으면 false, [timeoutMillis] 안에 못 끝내면 null. */
fun Pattern.containsMatchWithin(text: String, timeoutMillis: Long = DELETION_REGEX_TIMEOUT_MILLIS): Boolean? = try {
    matcher(DeadlineChars(text, TimeSource.Monotonic.markNow() + timeoutMillis.milliseconds)).find()
} catch (_: RegexTimeout) {
    null
}

/** 갤로그 목록이 긴 댓글을 자르는 길이(앱과 같은 값). */
const val COMMENT_MAY_BE_CUT_LENGTH = 180

/** 정규식 조건으로 이 글·댓글을 지울지(앱 [selectsForDeletion]과 같은 규칙). */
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

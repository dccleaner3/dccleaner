package com.dccleaner.app.runtime

import com.dccleaner.app.ui.cleaner.DeleteFilterOption
import com.dccleaner.app.ui.cleaner.DeleteFilterType
import com.dccleaner.app.ui.cleaner.DeleteFilterType.*
import com.dccleaner.app.ui.cleaner.inputError
import kotlin.test.Test
import kotlin.test.assertFailsWith

class DeletionRegexTest {
    private fun error(regex: String, label: String = "글 제목") =
        assertFailsWith<IllegalArgumentException>(regex) { regex.validateDeletionRegex(enabled = true, label = label) }.message

    @Test
    fun validatesDeletionRegexBeforeStarting() {
        "/test/i".validateDeletionRegex(enabled = true, label = "글 제목")
        kotlin.test.assertEquals("글 제목 정규식을 입력해 주세요.", error(" "))
        val syntax = "글 제목 정규식이 올바르지 않아요. 전후방 탐색 (?=…)·(?!…)과 역참조 \\1은 쓸 수 없어요. ‘~가 없는 것’은 그 말만 쓰고 ‘맞지 않는 것만’을 골라 주세요."
        kotlin.test.assertEquals(syntax, error("["))
        kotlin.test.assertEquals(syntax, error("^(?!공지).+"))
        kotlin.test.assertEquals(syntax, error("(.)\\1"))
        kotlin.test.assertEquals("댓글 내용 정규식의 반복이 너무 많아요. 더 짧게 바꿔 주세요.", error("(a{100}){100}", "댓글 내용"))
    }

    @Test
    fun rejectsPatternsThatMatchEverything() {
        for (pattern in listOf("광고|", "a*", "/(x)?/i", "^.{0,2}$")) {
            kotlin.test.assertEquals("아무 글자 없이도 맞아 모든 글에 걸려요", error(pattern))
        }
        kotlin.test.assertEquals("아무 글자 없이도 맞아 모든 댓글에 걸려요", error("a*", "댓글 내용"))
        kotlin.test.assertEquals("아무 글자 없이도 맞아 모든 글에 걸려요 · .*는 .+로 바꿔 주세요", error("^.*$"))
        "a*".validateDeletionRegex(enabled = false, label = "글 제목")
    }
}

/** 조건 시트가 적용 전에 막는 값. */
class DeletionRegexSheetInputTest {
    private fun err(type: DeleteFilterType, value: String, recentOnly: Boolean = false) =
        DeleteFilterOption(type, value, recentOnly).inputError()

    @Test
    fun sheetBlocksTooManyDigitsZeroAndEverythingRegex() {
        kotlin.test.assertNull(err(RECOMMEND, "999999"))
        kotlin.test.assertEquals("6자리까지 입력할 수 있어요", err(VIEW_COUNT, "1000000"))
        kotlin.test.assertNull(err(AGE_DAYS, "9999"))
        kotlin.test.assertEquals("4자리까지 입력할 수 있어요", err(AGE_DAYS, "10000"))
        kotlin.test.assertNull(err(AGE_DAYS, "0"))
        kotlin.test.assertEquals("1 이상으로 입력해 주세요", err(AGE_DAYS, "0", recentOnly = true))
        kotlin.test.assertEquals("아무 글자 없이도 맞아 모든 글에 걸려요", err(POST_TITLE_REGEX, "광고|"))
        kotlin.test.assertEquals("정규식 문법이 맞지 않아요 (전후방 탐색·역참조는 쓸 수 없어요)", err(COMMENT_CONTENT_REGEX, "["))
        kotlin.test.assertEquals("정규식 문법이 맞지 않아요 (전후방 탐색·역참조는 쓸 수 없어요)", err(POST_TITLE_REGEX, "(?<=a)b"))
        // (?!…)로 "~가 없는 것"을 쓰려 하면 위의 "맞지 않는 것만"을 알려 준다.
        kotlin.test.assertEquals("(?!…)는 쓸 수 없어요. ‘~가 없는 글’은 그 말만 쓰고 위에서 ‘맞지 않는 글만’을 골라 주세요", err(POST_TITLE_REGEX, "^(?!.*중요)"))
        kotlin.test.assertEquals("반복이 너무 많아요", err(POST_TITLE_REGEX, "(a{100}){100}"))
        kotlin.test.assertEquals("아무 글자 없이도 맞아 모든 댓글에 걸려요", err(COMMENT_CONTENT_REGEX, "a*"))
        kotlin.test.assertNull(err(POST_TITLE_REGEX, "광고|홍보"))
    }

    @Test
    fun regexIsLimitedTo200Characters() {
        kotlin.test.assertNull(err(POST_TITLE_REGEX, "a".repeat(200)))
        kotlin.test.assertEquals("200자까지 입력할 수 있어요", err(POST_TITLE_REGEX, "a".repeat(201)))
        kotlin.test.assertEquals("200자까지 입력할 수 있어요", err(COMMENT_CONTENT_REGEX, "a".repeat(201)))
        // 시작할 때(직접·초고속 공통)도 같은 한도로 막는다.
        "a".repeat(200).validateDeletionRegex(enabled = true, label = "글 제목")
        val error = assertFailsWith<IllegalArgumentException> { "a".repeat(201).validateDeletionRegex(enabled = true, label = "댓글 내용") }
        kotlin.test.assertEquals("댓글 내용 정규식은 200자까지 입력할 수 있어요.", error.message)
    }
}

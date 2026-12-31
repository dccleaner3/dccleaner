package com.dccleaner.app.runtime

import com.dccleaner.app.ui.cleaner.DeleteFilterOption
import com.dccleaner.app.ui.cleaner.DeleteFilterType
import com.dccleaner.app.ui.cleaner.DeleteFilterType.*
import com.dccleaner.app.ui.cleaner.inputError
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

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

    /** 끝 `/꼬리`가 설정인지 글자인지 애매하면 시작을 막는다(저장된 옛 식도 시작 때 이 검사를 탄다). 허용 꼬리·슬래시 없음은 그대로. */
    @Test
    fun blocksAmbiguousSlashTail() {
        kotlin.test.assertEquals(
            "글 제목 정규식 끝의 ‘/view’ 부분이 설정인지 글자인지 애매해요. 지금처럼 지우려면 ‘/board/i’, 글자 그대로 찾으려면 ‘board/view’처럼 써\u00A0주세요.",
            error("/board/view"))
        kotlin.test.assertEquals(
            "댓글 내용 정규식 끝의 ‘/x’ 부분이 설정인지 글자인지 애매해요. 지금처럼 지우려면 ‘/공지|일기/’, 글자 그대로 찾으려면 ‘공지|일기/x’처럼 써\u00A0주세요.",
            error("/공지|일기/x", "댓글 내용"))
        kotlin.test.assertTrue("‘/d’" in error("/a/d")!!)
        // 고친 예는 식 전체로 보이되, 길면 앞을 줄인다.
        error("/" + "가".repeat(30) + "1234567890ab/view")!!.let { kotlin.test.assertTrue("1234567890ab/i’" in it && "‘…" in it, it) }
        for (ok in listOf("/광고/i", "/광고/g", "/광고/gi", "/광고/I", "/광고/", "광고", "board/view", "/board/i")) {
            ok.validateDeletionRegex(enabled = true, label = "글 제목")
        }
        "/board/view".validateDeletionRegex(enabled = false, label = "글 제목")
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
        kotlin.test.assertEquals("정규식 문법이 맞지 않아요\n글자 그대로 찾으려면 이렇게 써요: \\[", err(COMMENT_CONTENT_REGEX, "["))
        kotlin.test.assertEquals("정규식 문법이 맞지 않아요 (전후방 탐색·역참조는 쓸 수 없어요)", err(POST_TITLE_REGEX, "(?<=a)b"))
        // (?!…)로 "~가 없는 것"을 쓰려 하면 위의 "맞지 않는 것만"을 알려 준다.
        kotlin.test.assertEquals("(?!…)는 쓸 수 없어요. ‘~가 없는 글’은 그 말만 쓰고 위에서 ‘맞지 않는 글만’을 골라 주세요", err(POST_TITLE_REGEX, "^(?!.*중요)"))
        kotlin.test.assertEquals("반복이 너무 많아요", err(POST_TITLE_REGEX, "(a{100}){100}"))
        kotlin.test.assertEquals("아무 글자 없이도 맞아 모든 댓글에 걸려요", err(COMMENT_CONTENT_REGEX, "a*"))
        kotlin.test.assertNull(err(POST_TITLE_REGEX, "광고|홍보"))
        kotlin.test.assertEquals("끝의 ‘/view’ 부분이 설정인지 글자인지 애매해요. 지금처럼 지우려면 ‘/board/i’, 글자 그대로 찾으려면 ‘board/view’처럼 써\u00A0주세요",
            err(COMMENT_CONTENT_REGEX, "/board/view"))
        kotlin.test.assertNull(err(POST_TITLE_REGEX, "/광고/gi"))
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

    @Test
    fun rejectsRegexWithSurroundingWhitespace() {
        // `공지 `는 "…공지" 제목에 안 맞아 "맞지 않는 것만"이면 남길 글을 지운다.
        for (regex in listOf("공지 ", " 공지", "공지\n", "/공지/i ")) {
            val error = assertFailsWith<IllegalArgumentException>(regex) { regex.validateDeletionRegex(enabled = true, label = "글 제목") }
            assertTrue("빈칸" in error.message.orEmpty(), error.message)
        }
        "공지 일기".validateDeletionRegex(enabled = true, label = "글 제목")
        "[ ]광고".validateDeletionRegex(enabled = true, label = "글 제목")
        // 시트도 몰래 자르지 않고 알린다(` 광고`가 `광고`로 넓어지지 않게).
        assertTrue(DeleteFilterOption(POST_TITLE_REGEX, " 광고").inputError().orEmpty().contains("빈칸"))
    }

    @Test
    fun rejectsRegexSpanningLines() {
        // 한 줄 칸에 "광고⏎홍보"를 붙여 넣으면 첫 줄만 보이고, 어떤 제목에도 안 맞아 "맞지 않는 것만"이면 전부 지운다.
        for (regex in listOf("광고\n홍보", "광고\r\n홍보", "광고\r홍보", "/광고\n홍보/i", "광고\u2028홍보", "광고\u0085홍보", "광고\u000C홍보")) {
            val error = assertFailsWith<IllegalArgumentException>(regex) { regex.validateDeletionRegex(enabled = true, label = "글 제목") }
            assertTrue("한 줄" in error.message.orEmpty(), error.message)
            assertTrue(DeleteFilterOption(POST_TITLE_REGEX, regex).inputError().orEmpty().startsWith("한 줄"))
            assertTrue(DeleteFilterOption(COMMENT_CONTENT_REGEX, regex).inputError().orEmpty().startsWith("한 줄"))
        }
        "광고|홍보".validateDeletionRegex(enabled = true, label = "글 제목")
        // 역슬래시+n 글자 두 개로 쓴 식·[^\n]·\s는 막지 않는다.
        for (ok in listOf("광고\\n홍보", "[^\\n]+", "광고\\s홍보", "공지 일기")) ok.validateDeletionRegex(enabled = true, label = "글 제목")
        // 탭·눈에 안 보이는 빈칸도 갤로그 글자에는 없어 아무 데도 안 맞는다.
        for (regex in listOf("공지\t일기", "공지\u00A0일기", "공지\u200B일기", "공지\u00AD일기")) {
            val error = assertFailsWith<IllegalArgumentException>(regex) { regex.validateDeletionRegex(enabled = true, label = "글 제목") }
            assertTrue("눈에 안 보이는" in error.message.orEmpty(), error.message)
            assertTrue(DeleteFilterOption(POST_TITLE_REGEX, regex).inputError().orEmpty().startsWith("탭이나"))
        }
        // 숫자 조건은 칸이 숫자만 받으므로 상관없다.
        assertTrue(DeleteFilterOption(RECOMMEND, "5").inputError() == null)
    }
}

package com.dccleaner.re2kt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 앱 `composeApp/src/desktopTest/.../Re2DeletionRegexTest.kt`를 그대로 옮긴 것(웹 판 [DeletionRules]가 앱과 같은 답을 내는지).
 * JVM과 Wasm(Node) 둘 다에서 돈다. 앱 시험을 고치면 여기도 같이 고친다.
 */
class DeletionRulesTest {
    /** RE2J 1.8 원본은 대소문자 무시 + U+1C80 같은 글자에서 무한 루프였다(re2j 모듈 README). 고친 판은 바로 끝난다. */
    @Test fun caseFoldingNeverHangs() {
        for (regex in listOf("(?i)\u1C80", "(?i)[ -\u2800]", "(?i)[)-가]", "(?i)[\\x{1C80}-\\x{1C88}]", "/\u1C80/i")) {
            deletionRegexProblem(regex)
            compileDeletionRegex(regex)?.selectsForDeletion("가나다 вв ABC", negate = false)
        }
        // 평소 대소문자 무시는 그대로다(켈빈 기호·긴 s 포함).
        assertTrue(assertNotNull(compileDeletionRegex("(?i)k")).selectsForDeletion("\u212A", negate = false))
        assertTrue(assertNotNull(compileDeletionRegex("/é/i")).selectsForDeletion("É", negate = false))
    }

    @Test fun commonPatternsAreAccepted() {
        for (regex in listOf(
            "광고|홍보|토토", "^\\[공지\\]", "ㅋ{3,}", "(?i)test광고", "[가-힣]+", "https?://\\S+", "\\Q[펌]\\E",
            "(a{1,90}){10}", "\\x{AC00}", "/광고/ims", "(ㅋ{5,}|ㅎ{5,}|ㅠ{5,}|\\.{5,}|!{5,})", "\\w+", "\\d{3,}",
            "[^가-힣]+", "\\W", "(?i)тест", "[[:alpha:]]", "\\{99999}[{99999}]a"
        )) assertNull(deletionRegexProblem(regex), regex)
    }

    @Test fun lookaroundAndBackreferencesAreSyntaxErrors() {
        for (regex in listOf("^(?!.*중요).+$", "(?=광고)광고", "(?<=ㅇ)ㅇ", "(?<!ㅇ)ㅇ", "(.)\\1", "[")) {
            assertEquals(REGEX_SYNTAX, deletionRegexProblem(regex), regex)
        }
    }

    @Test fun hugeRepeatsAreTooLarge() {
        // 2026-11-22 리뷰: 플래그 묶음 뒤 반복·[[:alpha:][]로 글자 세기를 속여 OOM. 파서 트리로 세면 막힌다.
        for (regex in listOf("(a{100}){100}", "(((){1000}){1000}){1000}x", "\\Q[\\E(a{1000}){1000}", "((a?){100}){20}b",
            "a{500}(?i){166}", "a{250}(?i){83}(?i){83}(?i){83}", "[[:alpha:][]((a{1000}){200})]", "[[:alpha:][](((a{1000}){1000}){1000})]",
            "Q-[:^alpha:]{1000}(?i-s){1000}")) {
            assertEquals(REGEX_TOO_LARGE, deletionRegexProblem(regex), regex)
        }
    }

    @Test fun patternsMatchingNothingAtAllAreRejected() {
        for (regex in listOf("a*", "광고|", "/(x)?/i", "^.{0,2}$")) assertEquals(REGEX_MATCHES_EMPTY, deletionRegexProblem(regex), regex)
        assertNull(compileDeletionRegex("a*"))
        assertNull(compileDeletionRegex(""))
        assertNull(compileDeletionRegex("(.)\\1"))
    }

    @Test fun flagsWork() {
        assertTrue(assertNotNull(compileDeletionRegex("/AD/i")).selectsForDeletion("ad", negate = false))
        assertTrue(assertNotNull(compileDeletionRegex("/a.b/s")).selectsForDeletion("a\nb", negate = false))
        assertFalse(assertNotNull(compileDeletionRegex("/a.b/")).selectsForDeletion("a\nb", negate = false))
    }

    /**
     * 끝 `/` 뒤가 흔한 플래그 글자일 때만 `/패턴/플래그`. 다른 영문자가 섞인 꼬리는 설정인지 글자인지 애매해 막는다(사용자 2026-12-09):
     * 예전 판은 `/공지|일기/x`를 `공지|일기`로 읽었는데, 통째로 패턴이 되면 "맞지 않는 것만"에서 거의 전부를 지운다.
     */
    @Test fun slashFormOnlyWithCommonFlagLetters() {
        for (regex in listOf("/board/view", "/공지|일기/x", "/a/d", "/광고/ix", "/a/b/view")) {
            assertEquals(REGEX_AMBIGUOUS_FLAGS, deletionRegexProblem(regex), regex)
            assertNull(compileDeletionRegex(regex), regex)
        }
        assertEquals("view", ambiguousRegexFlags("/board/view"))
        assertEquals("x", ambiguousRegexFlags("/공지|일기/x"))
        // `\/`도 예전처럼 특별히 보지 않는다: `/board\/view`는 애매함으로 막히고, `/광고\/i`는 패턴이 `\`로 끝나 문법 오류로 막힌다
        // (글자로 받아 통째로 패턴이 되면 "맞지 않는 것만"에서 넓게 지울 수 있다, 리뷰 12-09).
        assertEquals(REGEX_AMBIGUOUS_FLAGS, deletionRegexProblem("/board\\/view"))
        assertEquals(REGEX_SYNTAX, deletionRegexProblem("/광고\\/i"))
        assertNull(compileDeletionRegex("/광고\\/i"))
        // 안내가 권하는 두 고침법: 지금까지와 같은 뜻(`/board/i`)과 글자 그대로(`board/view`).
        val same = assertNotNull(compileDeletionRegex("/board/i"))
        assertTrue(same.selectsForDeletion("BOARD 공지", negate = false))
        val literal = assertNotNull(compileDeletionRegex("board/view"))
        assertTrue(literal.selectsForDeletion("https://gall.dcinside.com/board/view/?id=g", negate = false))
        assertFalse(literal.selectsForDeletion("board", negate = false))
        // 꼬리에 영문자 밖이 섞이거나(숫자), 꼬리가 없거나, 슬래시 하나·없음은 예전처럼 통째로 패턴이거나 `/a/` 그대로.
        for (regex in listOf("/board/view2", "/board", "광고/view", "광고")) assertNull(deletionRegexProblem(regex), regex)
        assertTrue(assertNotNull(compileDeletionRegex("/board/view2")).selectsForDeletion("/board/view2", negate = false))
        assertTrue(assertNotNull(compileDeletionRegex("/a/")).selectsForDeletion("xa", negate = false))
        assertFalse(compileDeletionRegex("/a/")!!.selectsForDeletion("/a/", negate = true))
        for (regex in listOf("/광고/i", "/광고/g", "/광고/gi", "/광고/I")) {
            assertTrue(assertNotNull(compileDeletionRegex(regex)).selectsForDeletion("무료 광고", negate = false), regex)
            assertFalse(compileDeletionRegex(regex)!!.selectsForDeletion("공지", negate = false), regex)
        }
        assertTrue(assertNotNull(compileDeletionRegex("/AD/gi")).selectsForDeletion("ad", negate = false))
        // 대문자 플래그는 받기만 하고 뜻은 없다(예전과 같다).
        assertFalse(assertNotNull(compileDeletionRegex("/AD/I")).selectsForDeletion("ad", negate = false))
        // "맞지 않는 것만"과 같이: 허용 꼬리는 플래그를 빼고 판정, 슬래시 없는 식은 그대로.
        assertTrue(compileDeletionRegex("/공지|일기/i")!!.selectsForDeletion("오늘 점심", negate = true))
        assertFalse(compileDeletionRegex("/공지|일기/i")!!.selectsForDeletion("오늘 일기", negate = true))
        assertFalse(compileDeletionRegex("공지|일기")!!.selectsForDeletion("공지 사항", negate = true))
    }

    @Test fun selectsForDeletionTruthTable() {
        val p = assertNotNull(compileDeletionRegex("공지"))
        assertTrue(p.selectsForDeletion("오늘 공지", negate = false))
        assertFalse(p.selectsForDeletion("일반 글", negate = false))
        assertFalse(p.selectsForDeletion("오늘 공지", negate = true))
        assertTrue(p.selectsForDeletion("일반 글", negate = true))
        // 내용을 모르면(빈 글자) 어느 쪽이든 남긴다.
        assertFalse(p.selectsForDeletion("", negate = false))
        assertFalse(p.selectsForDeletion("", negate = true))
        // 갤로그에서 뒤가 잘렸을 수 있는 긴 댓글은 "맞지 않는 것만"에서 남긴다. 맞는 것만은 그대로.
        val long = "가".repeat(COMMENT_MAY_BE_CUT_LENGTH)
        assertFalse(p.selectsForDeletion(long, negate = true, mayBeCut = true))
        assertTrue(p.selectsForDeletion("가".repeat(COMMENT_MAY_BE_CUT_LENGTH - 1), negate = true, mayBeCut = true))
        assertTrue(p.selectsForDeletion(long, negate = true, mayBeCut = false))
        assertTrue(p.selectsForDeletion(long + "공지", negate = false, mayBeCut = true))
    }

    @Test fun timeoutKeepsTheItemEitherWay() {
        val p = assertNotNull(compileDeletionRegex("(a|aa){1,50}b"))
        val long = "a".repeat(2_000_000)
        assertNull(p.containsMatchWithin(long, timeoutMillis = 1))
        var timedOut = 0
        assertFalse(p.selectsForDeletion(long, negate = true) { timedOut++ })
        assertEquals(1, timedOut)
    }

    @Test fun endAnchoredPatternKeepsCommentsThatMayBeCut() {
        val long = "ㅋ".repeat(COMMENT_MAY_BE_CUT_LENGTH)
        val laugh = assertNotNull(compileDeletionRegex("^[ㅋㅎ\\s]+$"))
        assertFalse(laugh.selectsForDeletion(long, negate = false, mayBeCut = true))
        assertTrue(laugh.selectsForDeletion("ㅋㅋㅋ", negate = false, mayBeCut = true))
        assertTrue(laugh.selectsForDeletion(long, negate = false, mayBeCut = false))
        assertFalse(assertNotNull(compileDeletionRegex("ㅋ\\z")).selectsForDeletion(long, negate = false, mayBeCut = true))
        // 글자 모음 안의 $나 \$는 끝 고정이 아니다.
        assertTrue(assertNotNull(compileDeletionRegex("ㅋ[$]?")).selectsForDeletion(long, negate = false, mayBeCut = true))
        assertTrue(assertNotNull(compileDeletionRegex("ㅋ\\$?")).selectsForDeletion(long, negate = false, mayBeCut = true))
    }
}

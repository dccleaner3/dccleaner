package com.dccleaner.app.runtime

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 앱과 초고속 삭제 서버가 같이 쓰는 정규식 규칙(공유 규칙 구역). 러너 RecentDateAndRegexTest와 같은 목록을 본다. */
class Re2DeletionRegexTest {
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
}

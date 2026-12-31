package com.dccleaner.app.ui.cleaner

import kotlin.test.Test
import kotlin.test.assertEquals

class DeleteFilterOptionEditorTest {
    @Test
    fun postSummaryShowsTwoDeleteStages() {
        assertEquals(
            "작성 후 12일 지났고 제목에 ‘test’ 글자가 들어간 글 중 추천 10개 미만이고 댓글 20개 미만인 글만 지워요",
            postDeleteConditionSummary(
                listOf(
                    DeleteFilterOption(DeleteFilterType.RECOMMEND, "10"),
                    DeleteFilterOption(DeleteFilterType.COMMENT_COUNT, "20"),
                    DeleteFilterOption(DeleteFilterType.POST_TITLE_REGEX, "test"),
                    DeleteFilterOption(DeleteFilterType.AGE_DAYS, "12")
                )
            )
        )
        assertEquals(
            "작성 후 12일 지난 글만 지워요",
            postDeleteConditionSummary(
                listOf(DeleteFilterOption(DeleteFilterType.AGE_DAYS, "12"))
            )
        )
        assertEquals(
            "작성 후 12일 지났고 내용에 ‘spam’ 글자가 들어간 댓글 중 내 글에 단 댓글 또는 디시콘 댓글만 지워요",
            commentDeleteConditionSummary(
                listOf(
                    DeleteFilterOption(DeleteFilterType.COMMENT_CONTENT_REGEX, "spam"),
                    DeleteFilterOption(DeleteFilterType.AGE_DAYS, "12")
                ),
                myPostFilterEnabled = true,
                dcconOnlyFilterEnabled = true
            )
        )
        assertEquals(
            "작성 후 12일 지났고 제목에 ‘공지’ 글자가 안\u00A0들어간 글만 지워요",
            postDeleteConditionSummary(listOf(
                DeleteFilterOption(DeleteFilterType.POST_TITLE_REGEX, "공지", negate = true),
                DeleteFilterOption(DeleteFilterType.AGE_DAYS, "12")
            ))
        )
        assertEquals(
            "내용이 ‘ㅋ+’ 정규식과 맞지\u00A0않는 댓글 중 디시콘 댓글만 지워요",
            commentDeleteConditionSummary(
                listOf(DeleteFilterOption(DeleteFilterType.COMMENT_CONTENT_REGEX, "ㅋ+", negate = true)),
                myPostFilterEnabled = false,
                dcconOnlyFilterEnabled = true
            )
        )
    }

    @Test
    fun onlyPlainWordsReadAsWords() {
        for (word in listOf("ㅋㅋ", "광고 문의", "광고|홍보", "가".repeat(10))) assertEquals(true, com.dccleaner.app.model.isPlainWord(word), word)
        for (regex in listOf("[공지]", "뭐야?", "3.5", "/광고/i", "광고|", "", "가".repeat(11))) assertEquals(false, com.dccleaner.app.model.isPlainWord(regex), regex)
        assertEquals("[ ] 기호가 있어 더 지워질 수 있어요\n‘[공지]’만 찾으려면 이렇게 써요: \\[공지\\]", com.dccleaner.app.model.regexInputNote("[공지]", negate = false))
        assertEquals("+ 기호가 있어 더 지워질 수 있어요\n‘1+1’만 찾으려면 이렇게 써요: 1\\+1", com.dccleaner.app.model.regexInputNote("1+1", negate = false))
        assertEquals("\\ 기호가 있어 더 지워질 수 있어요", com.dccleaner.app.model.regexInputNote("\\d", negate = false))
        // "|"가 있으면 막아도 "또는"으로 읽혀 권하지 않는다.
        assertEquals("( ) 기호가 있어 더 지워질 수 있어요", com.dccleaner.app.model.regexInputNote("(광고|홍보)", negate = false))
        assertEquals("[ ] 기호가 있어 다르게 지워질 수 있어요\n‘[공지]’만 찾으려면 이렇게 써요: \\[공지\\]", com.dccleaner.app.model.regexInputNote("[공지]", negate = true))
        assertEquals(":\\)", com.dccleaner.app.model.literalRegex(":)"))
        // 막은 기호는 글자 그대로라 그 글자로 보인다.
        assertEquals("내용에 ‘[공지]’ 글자가 들어간", com.dccleaner.app.model.regexPhrase("내용", "\\[공지\\]", negate = false))
        for (regex in listOf("a\\|b", "\\d", "\\[공지]")) assertEquals(false, com.dccleaner.app.model.isPlainWord(regex), regex)
        for (literal in listOf("\\[공지\\]", "\\[공지]", "공지]", "{광고}", "{3월}", "1/2", "/광고", "1\\+1")) assertEquals(null, com.dccleaner.app.model.regexInputNote(literal, negate = false), literal)
        assertEquals("영문은 대소문자를 구분해요", com.dccleaner.app.model.regexInputNote("ad", negate = false))
        assertEquals(null, com.dccleaner.app.model.regexInputNote("광고|홍보", negate = false))
        assertEquals("제목에 ‘광고’·‘홍보’ 글자가 하나도 안\u00A0들어간", com.dccleaner.app.model.regexPhrase("제목", "광고|홍보", negate = true))
    }
}

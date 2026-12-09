package com.dccleaner.app.ui.cleaner

import kotlin.test.Test
import kotlin.test.assertEquals

class DeleteFilterOptionEditorTest {
    @Test
    fun postSummaryShowsTwoDeleteStages() {
        assertEquals(
            "작성 후 12일 지났고 제목이 ‘test’ 정규식과 맞는 글 중 추천 10개 미만이고 댓글 20개 미만인 글만 지워요",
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
            "작성 후 12일 지났고 내용이 ‘spam’ 정규식과 맞는 댓글 중 내 글에 단 댓글 또는 디시콘 댓글만 지워요",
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
            "작성 후 12일 지났고 제목이 ‘공지’ 정규식과 맞지\u00A0않는 글만 지워요",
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
    fun aiPromptNamesTheTargetAndTheNegateChoice() {
        val post = aiRegexPrompt(DeleteFilterType.POST_TITLE_REGEX)
        kotlin.test.assertTrue("대상: 디시인사이드 글 제목" in post && "‘맞지 않는 글만’" in post && "역참조 \\1" in post, post)
        val comment = aiRegexPrompt(DeleteFilterType.COMMENT_CONTENT_REGEX)
        kotlin.test.assertTrue(comment.endsWith("예: ‘ㅋㅋ’만 있는 짧은 댓글)") && "‘맞지 않는 댓글만’" in comment, comment)
        // 댓글 자동 정리용은 줄 머리 ‘정규식:’을 붙이게 하고, 없는 선택지(맞지 않는 것만)를 말하지 않는다.
        val auto = aiRegexPrompt(DeleteFilterType.COMMENT_CONTENT_REGEX, autoClean = true)
        kotlin.test.assertTrue("‘정규식:’" in auto && "역참조 \\1" in auto && "맞지 않는" !in auto && "내 글에 달린 댓글" in auto, auto)
    }
}

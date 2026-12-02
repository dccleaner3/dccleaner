package com.dccleaner.app.ui.cleaner

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors

@Composable
fun CommentDeleteConditionCard(
    uiColors: UiColors,
    myPostFilterEnabled: Boolean,
    onMyPostFilterEnabledChange: (Boolean) -> Unit,
    dcconOnlyFilterEnabled: Boolean,
    onDcconOnlyFilterEnabledChange: (Boolean) -> Unit,
    commentContentFilterEnabled: Boolean,
    onCommentContentFilterEnabledChange: (Boolean) -> Unit,
    commentContentRegex: String,
    onCommentContentRegexChange: (String) -> Unit,
    commentContentRegexNegate: Boolean,
    onCommentContentRegexNegateChange: (Boolean) -> Unit,
    dateFilterEnabled: Boolean,
    onDateFilterEnabledChange: (Boolean) -> Unit,
    deleteNewestFirst: Boolean,
    onDeleteNewestFirstChange: (Boolean) -> Unit,
    minPostAgeDaysToDelete: String,
    onMinPostAgeDaysToDeleteChange: (String) -> Unit,
    dateRecentOnly: Boolean,
    onDateRecentOnlyChange: (Boolean) -> Unit,
    proxySpeedPerHour: Int? = null,
    runOnServer: Boolean = false,
    onRequireLocal: (apply: () -> Unit) -> Unit = { it() }
) {
    val activeOptions = buildList {
        if (commentContentFilterEnabled) add(DeleteFilterOption(DeleteFilterType.COMMENT_CONTENT_REGEX, commentContentRegex, negate = commentContentRegexNegate))
        if (dateFilterEnabled) add(DeleteFilterOption(DeleteFilterType.AGE_DAYS, minPostAgeDaysToDelete.ifBlank { "5" }, dateRecentOnly))
    }

    // 삭제 설정 시트 안에 놓이므로 카드 바탕·옆 여백 없이 시트의 갤러리 버튼과 줄을 맞춘다.
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(vertical = 4.dp)) {
            DeleteFilterOptionEditor(
                uiColors = uiColors,
                allowedTypes = listOf(DeleteFilterType.COMMENT_CONTENT_REGEX, DeleteFilterType.AGE_DAYS),
                activeOptions = activeOptions,
                // 조건이 하나면 그 줄 설명이나 스위치와 같은 말이라 둘 이상일 때만 합친 문장을 보여 준다.
                summary = commentDeleteConditionSummary(
                    activeOptions,
                    myPostFilterEnabled,
                    dcconOnlyFilterEnabled
                ).takeIf { activeOptions.size + listOf(myPostFilterEnabled, dcconOnlyFilterEnabled).count { it } > 1 },
                item = "댓글",
                onApply = { (type, value, recentOnly, negate) ->
                    when (type) {
                        DeleteFilterType.COMMENT_CONTENT_REGEX -> {
                            onCommentContentRegexChange(value); onCommentContentRegexNegateChange(negate); onCommentContentFilterEnabledChange(true)
                        }
                        DeleteFilterType.AGE_DAYS -> {
                            onMinPostAgeDaysToDeleteChange(value); onDateRecentOnlyChange(recentOnly); onDateFilterEnabledChange(true)
                        }
                        else -> Unit
                    }
                },
                onRemove = { type ->
                    when (type) {
                        DeleteFilterType.COMMENT_CONTENT_REGEX -> onCommentContentFilterEnabledChange(false)
                        DeleteFilterType.AGE_DAYS -> onDateFilterEnabledChange(false)
                        else -> Unit
                    }
                }
            )
            DeleteSectionDivider(uiColors)
            AdvancedOptions(listOf(myPostFilterEnabled, dcconOnlyFilterEnabled, deleteNewestFirst).count { it }) {
                DeleteSwitchRow(
                    uiColors, "내 글에 단 댓글만", "내가 쓴 글 아래 댓글만 지워요", myPostFilterEnabled, onMyPostFilterEnabledChange
                )
                DeleteSwitchRow(
                    uiColors, "디시콘 댓글만", "디시콘(이미지) 댓글만 지워요", dcconOnlyFilterEnabled, onDcconOnlyFilterEnabledChange
                )
                DeleteSwitchRow(
                    uiColors, "최근 댓글부터 삭제", "최근 댓글부터 한 페이지씩 지워요", deleteNewestFirst
                ) { enabled ->
                    if (runOnServer && enabled) onRequireLocal { onDeleteNewestFirstChange(true) } else onDeleteNewestFirstChange(enabled)
                }
            }
            DeleteSectionDivider(uiColors)
            // The server is halved by the same filter that halves a local run.
            DeleteSpeedSummary(uiColors, myPostFilterEnabled, proxySpeedPerHour)
        }
    }
}

internal fun commentDeleteConditionSummary(
    options: List<DeleteFilterOption>,
    myPostFilterEnabled: Boolean,
    dcconOnlyFilterEnabled: Boolean
): String? {
    // 작성일·내용으로 먼저 고르고, 그중 "내 글에 단 댓글"과 "디시콘 댓글"은 하나만 맞아도 지운다.
    val age = options.firstOrNull { it.type == DeleteFilterType.AGE_DAYS }
    val regex = options.firstOrNull { it.type == DeleteFilterType.COMMENT_CONTENT_REGEX }
    val firstStage = buildList {
        if (age != null) add(agePhrase(age, joined = regex != null))
        if (regex != null) add("내용이 ‘${regex.value}’ 정규식과 ${if (regex.negate) "맞지\u00A0않는" else "맞는"}")
    }
    val secondStage = buildList {
        if (myPostFilterEnabled) add("내 글에 단 댓글")
        if (dcconOnlyFilterEnabled) add("디시콘 댓글")
    }
    val first = firstStage.joinToString(" ")
    val second = secondStage.joinToString(" 또는 ")
    return when {
        firstStage.isNotEmpty() && secondStage.isNotEmpty() -> "$first 댓글 중 ${second}만 지워요"
        firstStage.isNotEmpty() -> "$first 댓글만 지워요"
        secondStage.isNotEmpty() -> "${second}만 지워요"
        else -> null
    }
}

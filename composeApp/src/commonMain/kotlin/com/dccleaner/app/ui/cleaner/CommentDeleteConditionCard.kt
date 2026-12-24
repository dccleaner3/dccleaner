package com.dccleaner.app.ui.cleaner

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.screen.LocalScreenFeatures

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
    /** 초고속을 골랐다. 초고속에만 맞는 안내는 이때만 보인다. */
    fast: Boolean = false
) {
    val activeOptions = buildList {
        if (commentContentFilterEnabled) add(DeleteFilterOption(DeleteFilterType.COMMENT_CONTENT_REGEX, commentContentRegex, negate = commentContentRegexNegate))
        if (dateFilterEnabled) add(DeleteFilterOption(DeleteFilterType.AGE_DAYS, minPostAgeDaysToDelete.ifBlank { "5" }, dateRecentOnly))
    }

    Column(Modifier.fillMaxWidth()) {
        DeleteFilterOptionEditor(
            uiColors = uiColors,
            allowedTypes = listOf(DeleteFilterType.COMMENT_CONTENT_REGEX, DeleteFilterType.AGE_DAYS),
            activeOptions = activeOptions,
            summary = commentConditionHeadline(activeOptions, myPostFilterEnabled, dcconOnlyFilterEnabled),
            regexNote = commentKeepNote(activeOptions),
            item = "댓글",
            // 이 둘도 지울 댓글을 고르는 조건이라 위 문장·조건과 한 카드에 둔다.
            switches = {
                // 켜져 있으면 못 쓰는 곳에서도 보인다(위 문장이 센 조건은 모두 줄로 보여야 한다).
                if (LocalScreenFeatures.current.postDetailConditions || myPostFilterEnabled) DeleteSwitchRow(
                    uiColors, "내 글에 단 댓글만", null, myPostFilterEnabled, icon = Icons.AutoMirrored.Filled.Article, onCheckedChange = onMyPostFilterEnabledChange
                )
                DeleteSwitchRow(uiColors, "디시콘 댓글만", null, dcconOnlyFilterEnabled, icon = Icons.Filled.EmojiEmotions, onCheckedChange = onDcconOnlyFilterEnabledChange)
            },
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
        AdvancedOptions(uiColors) {
            DeleteSwitchRow(uiColors, "최근 댓글부터 삭제", NEWEST_FIRST_SLOW_HINT.takeIf { fast }, deleteNewestFirst,
                if (deleteNewestFirst) uiColors.warningText else uiColors.textSecondary, onCheckedChange = onDeleteNewestFirstChange)
        }
        // The server is halved by the same filter that halves a local run.
        DeleteSpeedSummary(uiColors, myPostFilterEnabled, proxySpeedPerHour)
    }
}

/** 카드 맨 위 문장([postConditionHeadline]과 같은 규칙). 스위치 둘은 하나만 맞아도 지우므로 "모두 맞는"에 넣지 않는다. */
internal fun commentConditionHeadline(options: List<DeleteFilterOption>, myPostFilterEnabled: Boolean, dcconOnlyFilterEnabled: Boolean): String? = when {
    options.size < 2 || !myPostFilterEnabled && !dcconOnlyFilterEnabled ->
        commentDeleteConditionSummary(options, myPostFilterEnabled, dcconOnlyFilterEnabled)?.withoutLongRegex(options)
    myPostFilterEnabled && dcconOnlyFilterEnabled -> "조건 ${options.size}개에 모두 맞고\n내 글에 단 댓글 또는 디시콘 댓글이면 지워요"
    else -> "조건 ${options.size + 1}개에 모두 맞는 댓글만 지워요"
}

/**
 * 댓글 정규식이 있으면 조건에 맞아 보여도 엔진이 남기는 댓글. 디시콘만 단 댓글은 목록에 글자가 없어 어느 방향이든 남는다.
 * 줄이 잘려도 반대로 읽히지 않게 "남겨요"를 앞에 둔다.
 */
internal fun commentKeepNote(options: List<DeleteFilterOption>): String? {
    val regex = options.firstOrNull { it.type == DeleteFilterType.COMMENT_CONTENT_REGEX } ?: return null
    return "남겨요 · " + (if (regex.leavesLongComments()) "180자 이상인 긴 댓글, " else "") + "글자 없는 디시콘 댓글"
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

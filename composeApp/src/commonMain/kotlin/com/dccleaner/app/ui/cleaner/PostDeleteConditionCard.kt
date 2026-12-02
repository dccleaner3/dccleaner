package com.dccleaner.app.ui.cleaner

import com.dccleaner.app.ui.proxy.ultraAccent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.directDeletionsPerHour
import com.dccleaner.app.ui.dialog.formatNumber
import com.dccleaner.app.ui.dialog.slowPostFilter
import com.dccleaner.app.ui.dialog.keepWords
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.dccleaner.app.ui.theme.dccleanerSwitchColors

@Composable
fun PostDeleteConditionCard(
    uiColors: UiColors,
    minRecommendToKeep: String,
    onMinRecommendToKeepChange: (String) -> Unit,
    minCommentToKeep: String,
    onMinCommentToKeepChange: (String) -> Unit,
    minViewToKeep: String,
    onMinViewToKeepChange: (String) -> Unit,
    recommendFilterEnabled: Boolean,
    onRecommendFilterEnabledChange: (Boolean) -> Unit,
    commentFilterEnabled: Boolean,
    onCommentFilterEnabledChange: (Boolean) -> Unit,
    viewFilterEnabled: Boolean,
    onViewFilterEnabledChange: (Boolean) -> Unit,
    postContentFilterEnabled: Boolean,
    onPostContentFilterEnabledChange: (Boolean) -> Unit,
    postContentRegex: String,
    onPostContentRegexChange: (String) -> Unit,
    postContentRegexNegate: Boolean,
    onPostContentRegexNegateChange: (Boolean) -> Unit,
    dateFilterEnabled: Boolean,
    onDateFilterEnabledChange: (Boolean) -> Unit,
    deleteNewestFirst: Boolean,
    onDeleteNewestFirstChange: (Boolean) -> Unit,
    deleteQuestionPosts: Boolean,
    onDeleteQuestionPostsChange: (Boolean) -> Unit,
    minPostAgeDaysToDelete: String,
    onMinPostAgeDaysToDeleteChange: (String) -> Unit,
    dateRecentOnly: Boolean,
    onDateRecentOnlyChange: (Boolean) -> Unit,
    proxySpeedPerHour: Int? = null,
    runOnServer: Boolean = false,
    onRequireLocal: (apply: () -> Unit) -> Unit = { it() }
) {
    val activeOptions = buildList {
        if (recommendFilterEnabled) add(DeleteFilterOption(DeleteFilterType.RECOMMEND, minRecommendToKeep.ifBlank { "1" }))
        if (commentFilterEnabled) add(DeleteFilterOption(DeleteFilterType.COMMENT_COUNT, minCommentToKeep.ifBlank { "1" }))
        if (viewFilterEnabled) add(DeleteFilterOption(DeleteFilterType.VIEW_COUNT, minViewToKeep.ifBlank { "1" }))
        if (postContentFilterEnabled) add(DeleteFilterOption(DeleteFilterType.POST_TITLE_REGEX, postContentRegex, negate = postContentRegexNegate))
        if (dateFilterEnabled) add(DeleteFilterOption(DeleteFilterType.AGE_DAYS, minPostAgeDaysToDelete.ifBlank { "5" }, dateRecentOnly))
    }
    val usesSlowFilter = slowPostFilter(recommendFilterEnabled, commentFilterEnabled, viewFilterEnabled)

    // 삭제 설정 시트 안에 놓이므로 카드 바탕·옆 여백 없이 시트의 갤러리 버튼과 줄을 맞춘다.
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(vertical = 4.dp)) {
            DeleteFilterOptionEditor(
                uiColors = uiColors,
                allowedTypes = listOf(
                    DeleteFilterType.RECOMMEND,
                    DeleteFilterType.COMMENT_COUNT,
                    DeleteFilterType.VIEW_COUNT,
                    DeleteFilterType.POST_TITLE_REGEX,
                    DeleteFilterType.AGE_DAYS
                ),
                activeOptions = activeOptions,
                // 조건이 하나면 그 줄 설명과 같은 말이라 둘 이상일 때만 합친 문장을 보여 준다.
                summary = postDeleteConditionSummary(activeOptions).takeIf { activeOptions.size > 1 },
                onApply = { (type, value, recentOnly, negate) ->
                    when (type) {
                        DeleteFilterType.RECOMMEND -> {
                            onMinRecommendToKeepChange(value); onRecommendFilterEnabledChange(true)
                        }
                        DeleteFilterType.COMMENT_COUNT -> {
                            onMinCommentToKeepChange(value); onCommentFilterEnabledChange(true)
                        }
                        DeleteFilterType.VIEW_COUNT -> {
                            onMinViewToKeepChange(value); onViewFilterEnabledChange(true)
                        }
                        DeleteFilterType.POST_TITLE_REGEX -> {
                            onPostContentRegexChange(value); onPostContentRegexNegateChange(negate); onPostContentFilterEnabledChange(true)
                        }
                        DeleteFilterType.COMMENT_CONTENT_REGEX -> Unit
                        DeleteFilterType.AGE_DAYS -> {
                            onMinPostAgeDaysToDeleteChange(value); onDateRecentOnlyChange(recentOnly); onDateFilterEnabledChange(true)
                        }
                    }
                },
                onRemove = { type ->
                    when (type) {
                        DeleteFilterType.RECOMMEND -> onRecommendFilterEnabledChange(false)
                        DeleteFilterType.COMMENT_COUNT -> onCommentFilterEnabledChange(false)
                        DeleteFilterType.VIEW_COUNT -> onViewFilterEnabledChange(false)
                        DeleteFilterType.POST_TITLE_REGEX -> onPostContentFilterEnabledChange(false)
                        DeleteFilterType.COMMENT_CONTENT_REGEX -> Unit
                        DeleteFilterType.AGE_DAYS -> onDateFilterEnabledChange(false)
                    }
                }
            )
            DeleteSectionDivider(uiColors)
            // "최근 … 부터 삭제"는 댓글 쪽처럼 맨 밑에 둔다.
            AdvancedOptions(listOf(deleteNewestFirst, deleteQuestionPosts).count { it }) {
                DeleteSwitchRow(
                    uiColors, "삭제 제한 말머리 글도 삭제하기", "켜면 묻지 않고 지워요 · 그 갤러리에서 차단돼요".keepWords(), deleteQuestionPosts,
                    if (deleteQuestionPosts) uiColors.warningText else uiColors.textSecondary, onDeleteQuestionPostsChange
                )
                DeleteSwitchRow(
                    uiColors, "최근 글부터 삭제", "최근 글부터 한 페이지씩 지워요", deleteNewestFirst
                ) { enabled ->
                    if (runOnServer && enabled) onRequireLocal { onDeleteNewestFirstChange(true) } else onDeleteNewestFirstChange(enabled)
                }
            }
            DeleteSectionDivider(uiColors)
            // The server is halved by the same filters that halve a local run.
            DeleteSpeedSummary(uiColors, usesSlowFilter, proxySpeedPerHour)
        }
    }
}

/** 작성일 조건 구절. 뒤에 정규식 구절이 이어지면([joined]) "지났고"·"썼고"로 잇는다. */
internal fun agePhrase(age: DeleteFilterOption, joined: Boolean): String = when {
    age.recentOnly -> "최근 ${age.value}일 안에 ${if (joined) "썼고" else "쓴"}"
    else -> "작성 후 ${age.value}일 ${if (joined) "지났고" else "지난"}"
}

internal fun postDeleteConditionSummary(options: List<DeleteFilterOption>): String? {
    // 엔진 순서대로 한 문장: 작성일·제목으로 먼저 고르고, 그중 추천·댓글·조회가 모두 기준 미만인 글만 지운다.
    val age = options.firstOrNull { it.type == DeleteFilterType.AGE_DAYS }
    val regex = options.firstOrNull { it.type == DeleteFilterType.POST_TITLE_REGEX }
    val firstStage = listOfNotNull(age?.let { agePhrase(it, joined = regex != null) },
        regex?.let { "제목이 ‘${it.value}’ 정규식과 ${if (it.negate) "맞지\u00A0않는" else "맞는"}" })
    val secondStage = options.mapNotNull {
        when (it.type) {
            DeleteFilterType.RECOMMEND -> "추천 ${it.value}개 미만"
            DeleteFilterType.COMMENT_COUNT -> "댓글 ${it.value}개 미만"
            DeleteFilterType.VIEW_COUNT -> "조회 ${it.value}회 미만"
            else -> null
        }
    }
    val first = firstStage.joinToString(" ")
    val second = secondStage.joinToString("이고 ")
    return when {
        firstStage.isNotEmpty() && secondStage.isNotEmpty() -> "$first 글 중 ${second}인 글만 지워요"
        firstStage.isNotEmpty() -> "$first 글만 지워요"
        secondStage.isNotEmpty() -> "${second}인 글만 지워요"
        else -> null
    }
}

@Composable
internal fun DeleteSectionDivider(uiColors: UiColors) {
    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = uiColors.outline)
}

/** 자주 안 쓰는 스위치를 접어 두는 줄. 켜진 게 있으면 처음부터 펼쳐 둔다. */
@Composable
internal fun AdvancedOptions(enabledCount: Int, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(enabledCount > 0) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { expanded = !expanded }
            .heightIn(min = 48.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (enabledCount > 0) "고급 옵션 · ${enabledCount}개 켜짐" else "고급 옵션",
            style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)
        )
        Icon(
            if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
            contentDescription = if (expanded) "고급 옵션 접기" else "고급 옵션 펼치기"
        )
    }
    AnimatedVisibility(expanded) { Column(content = content) }
}

/** 줄 전체를 눌러도 켜고 끌 수 있는 스위치 줄. */
@Composable
internal fun DeleteSwitchRow(
    uiColors: UiColors,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) = DeleteSwitchRow(uiColors, title, description, checked, null, onCheckedChange)

/** [descriptionColor]가 있으면 설명 줄을 그 색으로 그린다(켜면 위험한 옵션 강조용). */
@Composable
internal fun DeleteSwitchRow(
    uiColors: UiColors,
    title: String,
    description: String,
    checked: Boolean,
    descriptionColor: Color?,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (descriptionColor == null) DeleteOptionDescription(description)
            else Text(description, Modifier.padding(end = 8.dp), color = descriptionColor, style = MaterialTheme.typography.bodySmall)
        }
        Switch(
            checked, null, colors = dccleanerSwitchColors(uiColors),
            modifier = Modifier.semantics { contentDescription = title }
        )
    }
}

@Composable
internal fun DeleteSpeedSummary(uiColors: UiColors, halved: Boolean, proxySpeedPerHour: Int? = null) {
    // 초고속 삭제 runs on the server, so its own speed replaces the local 900/1,800 estimate.
    val proxy = proxySpeedPerHour != null
    val speed = proxySpeedPerHour?.let { formatNumber((if (halved) it / 2 else it).toLong()) }
        ?: formatNumber(directDeletionsPerHour(halved).toLong())
    // 한 문장으로 이어 써서 360dp에서 넘치면 낱말 사이에서 다음 줄로 간다(두 칸으로 나누면 오른쪽이 눌려 글자 단위로 끊겼다).
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = uiColors.textSecondary)) {
                append((if (proxy) "초고속 삭제 예상 속도 · " else "예상 속도 · ").keepWords())
            }
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = if (proxy) ultraAccent(uiColors) else uiColors.primary)) {
                append("시간당 약 ${speed}개".keepWords())
                if (halved) append(" " + "(조건 때문에 절반)".keepWords())
            }
        },
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        style = MaterialTheme.typography.bodyMedium
    )
}

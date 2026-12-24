package com.dccleaner.app.ui.cleaner

import com.dccleaner.app.ui.proxy.ultraAccent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.graphics.vector.ImageVector
import com.dccleaner.app.ui.screen.SheetSectionTitle
import com.dccleaner.app.ui.theme.AppCard
import com.dccleaner.app.ui.theme.IconChip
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
    /** 초고속을 골랐다. 초고속에만 맞는 안내는 이때만 보인다. */
    fast: Boolean = false
) {
    val activeOptions = buildList {
        if (recommendFilterEnabled) add(DeleteFilterOption(DeleteFilterType.RECOMMEND, minRecommendToKeep.ifBlank { "1" }))
        if (commentFilterEnabled) add(DeleteFilterOption(DeleteFilterType.COMMENT_COUNT, minCommentToKeep.ifBlank { "1" }))
        if (viewFilterEnabled) add(DeleteFilterOption(DeleteFilterType.VIEW_COUNT, minViewToKeep.ifBlank { "1" }))
        if (postContentFilterEnabled) add(DeleteFilterOption(DeleteFilterType.POST_TITLE_REGEX, postContentRegex, negate = postContentRegexNegate))
        if (dateFilterEnabled) add(DeleteFilterOption(DeleteFilterType.AGE_DAYS, minPostAgeDaysToDelete.ifBlank { "5" }, dateRecentOnly))
    }
    val usesSlowFilter = slowPostFilter(recommendFilterEnabled, commentFilterEnabled, viewFilterEnabled)

    Column(Modifier.fillMaxWidth()) {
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
            summary = postConditionHeadline(activeOptions),
            // 스위치는 맨 아래 고급 옵션에 있어 켜 둔 걸 잊기 쉽다.
            warning = if (!deleteQuestionPosts) null else (if (activeOptions.isEmpty()) "" else "조건에 맞으면 ") + "삭제 제한 말머리 글도 묻지 않고 지워요",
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
        // "최근 … 부터 삭제"는 댓글 쪽처럼 맨 밑에 둔다.
        AdvancedOptions(uiColors) {
            DeleteSwitchRow(
                uiColors, "삭제 제한 말머리 글도 삭제하기", "켜면 묻지 않고 지워요 · 그 갤러리에서 차단돼요", deleteQuestionPosts,
                if (deleteQuestionPosts) uiColors.warningText else uiColors.textSecondary, onCheckedChange = onDeleteQuestionPostsChange
            )
            DeleteSwitchRow(uiColors, "최근 글부터 삭제", NEWEST_FIRST_SLOW_HINT.takeIf { fast }, deleteNewestFirst,
                if (deleteNewestFirst) uiColors.warningText else uiColors.textSecondary, onCheckedChange = onDeleteNewestFirstChange)
        }
        // The server is halved by the same filters that halve a local run.
        DeleteSpeedSummary(uiColors, usesSlowFilter, proxySpeedPerHour)
    }
}

/** 카드 맨 위 문장. 셋부터는 한 문장이 너무 길어 개수만 말하고 뜻은 아래 조건 줄에 맡긴다. */
internal fun postConditionHeadline(options: List<DeleteFilterOption>): String? =
    if (options.size >= 3) "조건 ${options.size}개에 모두 맞는 글만 지워요"
    else postDeleteConditionSummary(options)?.withoutLongRegex(options)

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

/** 자주 안 쓰는 스위치 묶음. 늘 펼쳐 둔다(사용자 2026-12-07). */
@Composable
internal fun AdvancedOptions(uiColors: UiColors, content: @Composable ColumnScope.() -> Unit) {
    SheetSectionTitle("고급 옵션")
    AppCard(uiColors, padding = 0.dp) {
        Spacer(Modifier.height(8.dp))
        content()
        Spacer(Modifier.height(8.dp))
    }
}

/** "최근 글·댓글부터 삭제" 스위치 설명. 초고속을 골랐을 때만 보인다(사용자 2026-12-23). 다 지울 거면 결과는 같고 초고속만 느려진다(2026-12 실제 작업에서 댓글이 약 37% 느림). */
internal const val NEWEST_FIRST_SLOW_HINT = "초고속이 느려져요\n다 지울 거면 꺼 두세요"

/** 줄 전체를 눌러도 켜고 끌 수 있는 스위치 줄. [icon]은 조건 줄 사이에 놓일 때만 준다. */
@Composable
internal fun DeleteSwitchRow(
    uiColors: UiColors,
    title: String,
    /** null이면 제목만(제목과 같은 말을 되풀이하지 않는다). */
    description: String?,
    checked: Boolean,
    /** 켜면 위험한 옵션의 설명 줄을 강조할 때 쓴다. */
    descriptionColor: Color = uiColors.textSecondary,
    icon: ImageVector? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 52.dp).padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            IconChip(icon, if (checked) uiColors.primary else Color.Unspecified, size = 36.dp)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title.keepWords(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (description != null) DeleteOptionDescription(description, descriptionColor)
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
        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 20.dp),
        style = MaterialTheme.typography.bodyMedium
    )
}

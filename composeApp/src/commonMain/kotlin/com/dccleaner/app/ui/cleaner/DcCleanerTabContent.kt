package com.dccleaner.app.ui.cleaner

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.DeleteConditions
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.shared.LocalPinnedBottomBar

@Composable
fun DcCleanerTabContent(
    uiColors: UiColors,
    postingGallList: Map<String, String>,
    commentGallList: Map<String, String>,
    deleteType: String,
    onDeleteTypeChange: (String) -> Unit,
    onShowDeleteDialog: () -> Unit,
    selectedGallList: List<String>,
    onSelectedGallListChange: (List<String>) -> Unit,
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
    deleteQuestionPosts: Boolean,
    onDeleteQuestionPostsChange: (Boolean) -> Unit,
    minPostAgeDaysToDelete: String,
    onMinPostAgeDaysToDeleteChange: (String) -> Unit,
    dateRecentOnly: Boolean,
    onDateRecentOnlyChange: (Boolean) -> Unit,
    recordGuestbookLog: Boolean,
    onRecordGuestbookLogChange: (Boolean) -> Unit,
    captchaSectionMarker: Modifier = Modifier,
    deleteOptionsSectionMarker: Modifier = Modifier,
    filterOptionsSectionMarker: Modifier = Modifier,
    /** "어떻게 지울까요" 3줄([DeleteMethodPicker]). 삭제 시작 버튼 바로 위에 둔다. */
    methodPicker: @Composable () -> Unit = {},
    runOnServer: Boolean = false,
    /** 시작 버튼 대신 쓰는 초고속 버튼([DeleteStartControls]의 startOverride). */
    startOverride: Pair<String, () -> Unit>? = null,
    proxySpeedPerHour: Int? = null,
    deleteBoth: Boolean = false,
    /** 지울 대상을 하나도 안 골랐다. 시작 버튼이 꺼진다. */
    noDeleteTarget: Boolean = false,
    /** 조건이 너무 길어 저장하지 못했다(PC). 조건 카드 아래에 한 줄로 알린다. */
    conditionsNotSaved: Boolean = false,
    onDeleteTargetsChange: (Set<String>) -> Unit = {},
    commentFirst: Boolean = true,
    onCommentFirstChange: (Boolean) -> Unit = {},
    otherSelectedCount: Int = 0,
    /** 시트 밖 요약 줄에 쓰는 종류별 적용 조건. */
    activeFilters: List<String> = emptyList(),
    otherActiveFilters: List<String> = emptyList(),
    onResetConditions: ((type: String) -> Unit)? = null
) {
    // 지금 시트로 고치는 종류. null이면 시트가 닫혀 있다.
    var editingType by remember { mutableStateOf<String?>(null) }
    fun isChecked(type: String) = !noDeleteTarget && (deleteBoth || deleteType == type)
    val checkedTypes = listOf("posting", "comment").filter(::isChecked).toSet()
    fun gallListOf(type: String) = if (type == "posting") postingGallList else commentGallList

    val conditions = DeleteConditions(
        minRecommendToKeep, minCommentToKeep, minViewToKeep, recommendFilterEnabled, commentFilterEnabled, viewFilterEnabled,
        postContentFilterEnabled, postContentRegex, myPostFilterEnabled, dcconOnlyFilterEnabled, commentContentFilterEnabled,
        commentContentRegex, dateFilterEnabled, deleteNewestFirst, minPostAgeDaysToDelete,
        dateRecentOnly = dateRecentOnly,
        postContentRegexNegate = postContentRegexNegate, commentContentRegexNegate = commentContentRegexNegate
    )
    /** 되돌리기: [after]와 다른 값만 [before]로 돌린다. 그사이 고친 다른 값은 건드리지 않는다. */
    fun restoreConditions(before: DeleteConditions, after: DeleteConditions) {
        if (before.minRecommendToKeep != after.minRecommendToKeep) onMinRecommendToKeepChange(before.minRecommendToKeep)
        if (before.minCommentToKeep != after.minCommentToKeep) onMinCommentToKeepChange(before.minCommentToKeep)
        if (before.minViewToKeep != after.minViewToKeep) onMinViewToKeepChange(before.minViewToKeep)
        if (before.postContentRegex != after.postContentRegex) onPostContentRegexChange(before.postContentRegex)
        if (before.postContentRegexNegate != after.postContentRegexNegate) onPostContentRegexNegateChange(before.postContentRegexNegate)
        if (before.commentContentRegex != after.commentContentRegex) onCommentContentRegexChange(before.commentContentRegex)
        if (before.commentContentRegexNegate != after.commentContentRegexNegate) onCommentContentRegexNegateChange(before.commentContentRegexNegate)
        if (before.minPostAgeDaysToDelete != after.minPostAgeDaysToDelete) onMinPostAgeDaysToDeleteChange(before.minPostAgeDaysToDelete)
        if (before.dateRecentOnly != after.dateRecentOnly) onDateRecentOnlyChange(before.dateRecentOnly)
        if (before.recommendFilterEnabled != after.recommendFilterEnabled) onRecommendFilterEnabledChange(before.recommendFilterEnabled)
        if (before.commentFilterEnabled != after.commentFilterEnabled) onCommentFilterEnabledChange(before.commentFilterEnabled)
        if (before.viewFilterEnabled != after.viewFilterEnabled) onViewFilterEnabledChange(before.viewFilterEnabled)
        if (before.postContentFilterEnabled != after.postContentFilterEnabled) onPostContentFilterEnabledChange(before.postContentFilterEnabled)
        if (before.myPostFilterEnabled != after.myPostFilterEnabled) onMyPostFilterEnabledChange(before.myPostFilterEnabled)
        if (before.dcconOnlyFilterEnabled != after.dcconOnlyFilterEnabled) onDcconOnlyFilterEnabledChange(before.dcconOnlyFilterEnabled)
        if (before.commentContentFilterEnabled != after.commentContentFilterEnabled) onCommentContentFilterEnabledChange(before.commentContentFilterEnabled)
        if (before.dateFilterEnabled != after.dateFilterEnabled) onDateFilterEnabledChange(before.dateFilterEnabled)
        if (before.deleteNewestFirst != after.deleteNewestFirst) onDeleteNewestFirstChange(before.deleteNewestFirst)
    }
    Column {
        Spacer(Modifier.height(1.dp).then(deleteOptionsSectionMarker))

        CleanerSectionLabel("무엇을 지울까요", uiColors)
        Spacer(Modifier.height(8.dp))
        DeleteTargetCard(
            uiColors = uiColors,
            checked = ::isChecked,
            summaryOf = { type ->
                val editing = type == deleteType
                DeleteTargetSummary(
                    selectedCount = if (editing) selectedGallList.size else otherSelectedCount,
                    totalCount = gallListOf(type).size,
                    conditions = if (editing) activeFilters else otherActiveFilters
                )
            },
            onCheckedChange = { type, on -> onDeleteTargetsChange(if (on) checkedTypes + type else checkedTypes - type) },
            onOpen = { type ->
                if (deleteType != type) onDeleteTypeChange(type)
                editingType = type
            },
            commentFirst = commentFirst,
            onSwapOrder = { onCommentFirstChange(!commentFirst) },
            together = runOnServer,
            modifier = filterOptionsSectionMarker
        )
        if (conditionsNotSaved) Text(
            "조건이 너무 길어 다음에 앱을 켜면 이어지지 않아요".keepWords(),
            style = MaterialTheme.typography.bodySmall, color = uiColors.warningText,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp)
        )

        // 시트가 열린 사이 설정 중인 종류나 지울 대상이 밖에서 바뀌면(삭제 단계 전환 등) 닫는다.
        // 숨기기만 하면 나중에 그 종류로 돌아올 때 시트가 저절로 다시 열린다.
        val sheetType = editingType?.takeIf { it == deleteType && isChecked(it) }
        LaunchedEffect(sheetType == null) { if (sheetType == null) editingType = null }
        sheetType?.let { type ->
            DeleteTargetSheet(
                uiColors = uiColors,
                type = type,
                onDismiss = { editingType = null },
                onResetConditions = onResetConditions?.takeIf { conditions.hasAnyFor(type) || (type == "posting" && deleteQuestionPosts) }?.let { reset -> {
                    val before = conditions
                    val questionPosts = type == "posting" && deleteQuestionPosts
                    reset(type)
                    // 조건으로 남긴 글 기억은 되돌리지 않는다(다음 삭제에서 다시 확인할 뿐 지울 범위는 그대로다).
                    val undo: () -> Unit = {
                        restoreConditions(before, before.resetFor(type))
                        if (questionPosts) onDeleteQuestionPostsChange(true)
                    }
                    undo
                } },
                galleries = {
                    GallListSelectUI(
                        gallList = gallListOf(type),
                        primaryColor = uiColors.primary,
                        uiColors = uiColors,
                        deleteType = type,
                        selected = selectedGallList,
                        onSelectedChange = onSelectedGallListChange
                    )
                },
                conditions = {
                    if (type == "posting") PostDeleteConditionCard(
                        uiColors = uiColors,
                        minRecommendToKeep = minRecommendToKeep,
                        onMinRecommendToKeepChange = onMinRecommendToKeepChange,
                        minCommentToKeep = minCommentToKeep,
                        onMinCommentToKeepChange = onMinCommentToKeepChange,
                        minViewToKeep = minViewToKeep,
                        onMinViewToKeepChange = onMinViewToKeepChange,
                        recommendFilterEnabled = recommendFilterEnabled,
                        onRecommendFilterEnabledChange = onRecommendFilterEnabledChange,
                        commentFilterEnabled = commentFilterEnabled,
                        onCommentFilterEnabledChange = onCommentFilterEnabledChange,
                        viewFilterEnabled = viewFilterEnabled,
                        onViewFilterEnabledChange = onViewFilterEnabledChange,
                        postContentFilterEnabled = postContentFilterEnabled,
                        onPostContentFilterEnabledChange = onPostContentFilterEnabledChange,
                        postContentRegex = postContentRegex,
                        onPostContentRegexChange = onPostContentRegexChange,
                        postContentRegexNegate = postContentRegexNegate,
                        onPostContentRegexNegateChange = onPostContentRegexNegateChange,
                        dateFilterEnabled = dateFilterEnabled,
                        onDateFilterEnabledChange = onDateFilterEnabledChange,
                        deleteNewestFirst = deleteNewestFirst,
                        onDeleteNewestFirstChange = onDeleteNewestFirstChange,
                        deleteQuestionPosts = deleteQuestionPosts,
                        onDeleteQuestionPostsChange = onDeleteQuestionPostsChange,
                        minPostAgeDaysToDelete = minPostAgeDaysToDelete,
                        onMinPostAgeDaysToDeleteChange = onMinPostAgeDaysToDeleteChange,
                        dateRecentOnly = dateRecentOnly,
                        onDateRecentOnlyChange = onDateRecentOnlyChange,
                        proxySpeedPerHour = proxySpeedPerHour.takeIf { runOnServer }
                    ) else CommentDeleteConditionCard(
                        uiColors = uiColors,
                        myPostFilterEnabled = myPostFilterEnabled,
                        onMyPostFilterEnabledChange = onMyPostFilterEnabledChange,
                        dcconOnlyFilterEnabled = dcconOnlyFilterEnabled,
                        onDcconOnlyFilterEnabledChange = onDcconOnlyFilterEnabledChange,
                        commentContentFilterEnabled = commentContentFilterEnabled,
                        onCommentContentFilterEnabledChange = onCommentContentFilterEnabledChange,
                        commentContentRegex = commentContentRegex,
                        onCommentContentRegexChange = onCommentContentRegexChange,
                        commentContentRegexNegate = commentContentRegexNegate,
                        onCommentContentRegexNegateChange = onCommentContentRegexNegateChange,
                        dateFilterEnabled = dateFilterEnabled,
                        onDateFilterEnabledChange = onDateFilterEnabledChange,
                        deleteNewestFirst = deleteNewestFirst,
                        onDeleteNewestFirstChange = onDeleteNewestFirstChange,
                        minPostAgeDaysToDelete = minPostAgeDaysToDelete,
                        onMinPostAgeDaysToDeleteChange = onMinPostAgeDaysToDeleteChange,
                        dateRecentOnly = dateRecentOnly,
                        onDateRecentOnlyChange = onDateRecentOnlyChange,
                        proxySpeedPerHour = proxySpeedPerHour.takeIf { runOnServer }
                    )
                }
            )
        }

        // 시작 버튼이 고정되면 작은 화면에서 "어떻게 지울까요" 줄이 버튼에 덜 가리게 간격을 줄인다.
        val pinned = LocalPinnedBottomBar.current != null
        Spacer(Modifier.height(if (pinned) 12.dp else 20.dp))
        Box(captchaSectionMarker) { methodPicker() }
        // 고정되면 여기엔 방명록 체크 줄만 남는다. 삭제 중처럼 제자리에 그릴 때는 버튼과 원래 간격.
        Spacer(Modifier.height(if (pinned) 8.dp else 20.dp))
        // 갤러리를 하나도 안 고른 종류(함께 지우면 댓글부터 본다). 지울 것을 안 골랐을 때처럼 버튼을 끄고 버튼 글자로 알린다.
        val noGalleryType = when {
            noDeleteTarget -> null
            deleteBoth -> listOf("comment", "posting").firstOrNull { (if (it == deleteType) selectedGallList.size else otherSelectedCount) == 0 }
            else -> deleteType.takeIf { selectedGallList.isEmpty() }
        }
        DeleteStartControls(uiColors, recordGuestbookLog, onRecordGuestbookLogChange, onShowDeleteDialog, runOnServer,
            startLabel = when {
                noDeleteTarget -> "지울 것을 먼저 골라 주세요"
                // 목록을 다시 불러오는 동안은 아직 고를 수 없으니 고르라고 하지 않는다.
                noGalleryType != null && LocalGalleryListReload.current?.loading == true -> "갤러리 목록 불러오는 중"
                noGalleryType != null -> if (deleteBoth) "${if (noGalleryType == "posting") "게시글" else "댓글"} 갤러리를 먼저 골라 주세요"
                    else "갤러리를 먼저 골라 주세요"
                deleteBoth -> (if (commentFirst) "댓글 → 게시글" else "게시글 → 댓글") + " 삭제 시작"
                else -> "삭제 시작"
            },
            startEnabled = !noDeleteTarget && noGalleryType == null,
            ultraLabel = if (deleteBoth) "게시글·댓글 함께 초고속 삭제" else "초고속 삭제 시작",
            startOverride = startOverride)
        if (!pinned) Spacer(Modifier.height(20.dp))
    }
}

@Composable
internal fun CleanerSectionLabel(text: String, uiColors: UiColors) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
        color = uiColors.textSecondary, modifier = Modifier.padding(start = 4.dp, bottom = 2.dp))
}

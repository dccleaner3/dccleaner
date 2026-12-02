package com.dccleaner.app.ui.cleaner

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.theme.BusyIndicator
import com.dccleaner.app.ui.screen.SheetDoneBar
import com.dccleaner.app.ui.screen.SheetHeader
import com.dccleaner.app.ui.screen.SheetLayout
import com.dccleaner.app.ui.screen.SheetSectionTitle
import com.dccleaner.app.ui.screen.SheetTopSpacer

internal fun deleteTypeLabel(type: String) = if (type == "posting") "게시글" else "댓글"

/** 지울 대상 한 줄의 요약: 고른 갤러리 수와 적용 조건. */
data class DeleteTargetSummary(val selectedCount: Int, val totalCount: Int, val conditions: List<String>)

/**
 * 무엇을 지울지: 게시글·댓글 두 줄. 줄을 누르면 켜고 끄고, 켠 줄의 [설정 ›]을 누르면 그 종류의 갤러리·조건 시트가 열린다.
 * 둘 다 고르면 아래에 어떻게 지우는지 한 줄이 생긴다. 처음에는 아무것도 안 골라져 있다.
 */
@Composable
fun DeleteTargetCard(
    uiColors: UiColors,
    checked: (String) -> Boolean,
    summaryOf: (String) -> DeleteTargetSummary,
    onCheckedChange: (type: String, checked: Boolean) -> Unit,
    onOpen: (String) -> Unit,
    commentFirst: Boolean,
    onSwapOrder: () -> Unit,
    modifier: Modifier = Modifier,
    /** 초고속 삭제: 서버가 글·댓글을 동시에 지워 순서를 고를 일이 없다. */
    together: Boolean = false
) {
    val both = checked("posting") && checked("comment")
    val reload = LocalGalleryListReload.current
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = uiColors.card),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(vertical = 6.dp)) {
            listOf("posting", "comment").forEachIndexed { index, type ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 64.dp, end = 16.dp), color = uiColors.outline)
                val summary = summaryOf(type)
                TargetRow(
                    uiColors = uiColors,
                    label = deleteTypeLabel(type),
                    checked = checked(type),
                    summary = summary,
                    onCheckedChange = { onCheckedChange(type, it) },
                    onOpen = { onOpen(type) },
                    // 글·댓글이 있는데 갤러리가 0개면 목록을 못 받은 것이다("지울 게 없어요"로 보이지 않게).
                    reload = reload?.takeIf { summary.totalCount == 0 && (if (type == "posting") it.postCount else it.commentCount) > 0 }
                )
            }
            if (both) {
                HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = uiColors.outline)
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = if (together) 12.dp else 4.dp, bottom = if (together) 12.dp else 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        when {
                            together -> "게시글과 댓글을 함께 지워요"
                            commentFirst -> "댓글부터 지우고 이어서 게시글을 지워요"
                            else -> "게시글부터 지우고 이어서 댓글을 지워요"
                        }.keepWords(),
                        style = MaterialTheme.typography.bodySmall,
                        color = uiColors.textSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    if (!together) TextButton(onClick = onSwapOrder) {
                        Icon(Icons.Filled.SwapVert, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("순서 바꾸기")
                    }
                }
            }
        }
    }
}

@Composable
private fun TargetRow(
    uiColors: UiColors,
    label: String,
    checked: Boolean,
    summary: DeleteTargetSummary,
    onCheckedChange: (Boolean) -> Unit,
    onOpen: () -> Unit,
    /** 갤러리 목록을 못 받았을 때만 넘긴다. */
    reload: GalleryListReload? = null
) {
    // 지울 갤러리가 하나도 없는 종류는 고를 수 없다(골라도 시작할 때 막힌다). 이미 골라 둔 건 끌 수 있게 둔다.
    val available = summary.totalCount > 0 || checked
    val listFailed = reload != null
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).alpha(if (available || listFailed) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 왼쪽(체크·이름·요약)은 누를 때마다 켜고 끄기만 한다. 설정은 오른쪽 버튼으로 따로 연다.
        Row(
            Modifier
                .weight(1f)
                .toggleable(value = checked, enabled = available, role = Role.Checkbox, onValueChange = onCheckedChange)
                .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                enabled = available,
                colors = CheckboxDefaults.colors(checkedColor = uiColors.primary),
                modifier = Modifier.padding(12.dp)
            )
            Column(Modifier.padding(start = 4.dp)) {
                Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                // 켰는데 갤러리를 하나도 안 골랐으면 시작할 때 막히니 그 자리에서 주황으로 알린다.
                val noGallery = checked && !listFailed && summary.totalCount > 0 && summary.selectedCount == 0
                Text(
                    when {
                        listFailed && reload.loading -> "갤러리 목록을 다시 불러오고 있어요".keepWords()
                        listFailed -> "목록을 못 불러왔어요"
                        noGallery -> "갤러리를 골라 주세요"
                        checked -> summaryText(summary)
                        !available -> "지울 ${label}이 없어요"
                        else -> "지우지 않아요"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (noGallery) uiColors.warningText else uiColors.textSecondary,
                    // 큰 글씨에서도 조건이 잘리지 않게 두 줄까지 보여 준다.
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        // 켠 종류만 설정할 수 있다. 구분선으로 켜고 끄는 영역과 떼어 잘못 누르지 않게 한다.
        // 목록을 못 받았으면 고를 갤러리가 없으니 그 자리에 다시 불러오기를 둔다.
        // 불러오는 동안은 회색 버튼 대신 작은 진행 표시를 둔다(왼쪽 줄이 무엇을 하는지 말한다).
        if (listFailed && reload.loading) {
            BusyIndicator(Modifier.padding(horizontal = 16.dp).size(20.dp), color = uiColors.primary, strokeWidth = 2.dp)
        } else if (listFailed) {
            TextButton(
                onClick = reload.reload,
                modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 4.dp)
            ) {
                Text("다시 불러오기")
            }
        } else if (checked) {
            Box(Modifier.width(1.dp).height(32.dp).background(uiColors.outline))
            TextButton(
                onClick = onOpen,
                modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 4.dp)
                    .semantics { contentDescription = "$label 설정 열기" }
            ) {
                Text("설정")
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    }
}

internal fun summaryText(summary: DeleteTargetSummary): String {
    val galleries = when {
        summary.totalCount == 0 -> "갤러리 없음"
        summary.selectedCount == summary.totalCount -> "갤러리 전체 ${summary.totalCount}개"
        else -> "갤러리 ${summary.selectedCount}개"
    }
    // 조건 문장이 "~만 지워요"로 끝나 "외 N개"를 붙이면 지울 것이 더 있다는 뜻으로 읽힌다. 여럿이면 개수와 종류 이름만.
    val conditions = when (summary.conditions.size) {
        0 -> "조건 없음"
        1 -> summary.conditions.single()
        else -> "조건 ${summary.conditions.size}개 · ${conditionNames(summary.conditions)}"
    }
    return "$galleries · $conditions".keepWords()
}

/** 여러 조건을 종류 이름만 이어 쓴다("추천 수·작성일"). 길면 앞의 몇 개만 두고 "…". */
internal fun conditionNames(lines: List<String>, maxLength: Int = 10): String {
    val names = lines.map(::conditionName).distinct()
    val shown = mutableListOf<String>()
    for (name in names) {
        if (shown.isNotEmpty() && (shown + name).joinToString("·").length > maxLength) break
        shown += name
    }
    // 이름 안의 띄어쓰기는 줄바꿈 없는 공백으로("내 글 댓글"이 중간에서 갈라지지 않게).
    return shown.joinToString("·") { it.replace(' ', '\u00A0') } + if (shown.size < names.size) "…" else ""
}

/** [com.dccleaner.app.model.conditionLines]의 한 문장을 종류 이름으로. 모르는 문장은 첫 낱말. */
private fun conditionName(line: String): String = when {
    line.startsWith("추천 ") -> "추천 수"
    line.startsWith("댓글 ") && line.endsWith("미만인 글만 지워요") -> "댓글 수"
    line.startsWith("조회 ") -> "조회 수"
    line.startsWith("제목이 정규식") -> "제목 정규식"
    line.startsWith("내용이 정규식") -> "내용 정규식"
    line.startsWith("내 글에 단 댓글 또는 디시콘") -> "내 글·디시콘 댓글"
    line.startsWith("내 글에 단 댓글") -> "내 글 댓글"
    line.startsWith("디시콘 댓글") -> "디시콘 댓글"
    line.endsWith("부터 지워요") -> "최근부터"
    line.startsWith("최근 ") || line.startsWith("작성 후 ") -> "작성일"
    line.startsWith("삭제 제한 말머리") -> "말머리 글"
    else -> line.substringBefore(' ')
}

/** 한 종류의 갤러리와 조건을 고치는 시트. 내용은 기존 갤러리 선택·조건 카드를 그대로 쓴다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeleteTargetSheet(
    uiColors: UiColors,
    type: String,
    onDismiss: () -> Unit,
    galleries: @Composable () -> Unit,
    conditions: @Composable () -> Unit,
    /** 켜진 조건이 있을 때만 넘긴다. "조건" 제목 오른쪽에 초기화 버튼이 생긴다. */
    /** 조건을 모두 빼고 되돌리는 함수를 돌려준다. */
    onResetConditions: (() -> (() -> Unit))? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden })
    // 조건을 빼면 지울 범위가 넓어지므로 몇 초 동안 되돌릴 수 있게 한다. 시트가 닫히면 함께 사라진다.
    val undoHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val conditionUndo = remember { ConditionUndo(undoHost, scope) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, sheetGesturesEnabled = false, dragHandle = SheetTopSpacer) {
        SheetLayout(
            fixedTop = { SheetHeader("${deleteTypeLabel(type)} 삭제 설정", "어느 갤러리에서, 어떤 조건으로 지울지 정해요", onClose = onDismiss) },
            bottomBar = {
                SnackbarHost(undoHost, Modifier.padding(horizontal = 8.dp)) { Snackbar(it, actionColor = MaterialTheme.colorScheme.inversePrimary) }
                SheetDoneBar(uiColors, onDone = onDismiss)
            }
        ) {
            SheetSectionTitle("갤러리")
            galleries()
            SheetSectionTitle("조건", trailing = onResetConditions?.let { "초기화" },
                onTrailingClick = { onResetConditions?.invoke()?.let { undo -> conditionUndo.offer("조건을 모두 뺐어요", null, undo) } }, uiColors = uiColors)
            CompositionLocalProvider(LocalConditionUndo provides conditionUndo) { conditions() }
        }
    }
}

/**
 * 조건을 뺀 뒤 "되돌리기" 스낵바. 되돌리기 전에 같은 종류 조건을 다시 정하면 그 값을 옛 값으로 덮지 않게 되돌리기를 거둔다.
 * [DeleteTargetSheet] 밖(호스트 없음)에서는 아무것도 하지 않는다.
 */
internal class ConditionUndo(private val host: SnackbarHostState?, private val scope: CoroutineScope?) {
    /** 지금 되돌리기가 되살릴 조건 종류. null이면 모두(초기화). */
    private var types: Set<DeleteFilterType>? = null

    fun offer(message: String, types: Set<DeleteFilterType>?, undo: () -> Unit) {
        host ?: return
        host.currentSnackbarData?.dismiss()
        this.types = types
        scope?.launch {
            if (host.showSnackbar(message, actionLabel = "되돌리기", duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) undo()
        }
    }

    /** [type] 조건을 새로 정했다. 되돌리기가 그 종류를 되살리면 거둔다. */
    fun drop(type: DeleteFilterType) {
        if (types?.contains(type) != false) host?.currentSnackbarData?.dismiss()
    }
}

internal val LocalConditionUndo = staticCompositionLocalOf { ConditionUndo(null, null) }

/**
 * 갤러리 목록을 못 받았을 때 다시 불러오기. 글·댓글 수는 내 정보에서 읽는다.
 * ponytail: DccleanerScreenContent를 거치지 않으려고 DesktopApp·DcinsideScreen이 화면 둘레에 넣는다. 그 파일을 고칠 때 인자로 바꿔도 된다.
 */
class GalleryListReload(val postCount: Int, val commentCount: Int, val loading: Boolean, val reload: () -> Unit)

val LocalGalleryListReload = compositionLocalOf<GalleryListReload?> { null }

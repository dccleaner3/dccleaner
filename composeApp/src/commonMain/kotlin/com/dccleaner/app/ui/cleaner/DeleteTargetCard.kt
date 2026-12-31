package com.dccleaner.app.ui.cleaner

import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.luminance
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.theme.BusyIndicator
import com.dccleaner.app.ui.theme.IconChip
import com.dccleaner.app.ui.theme.PickMark
import com.dccleaner.app.ui.theme.pickedBackground
import com.dccleaner.app.ui.theme.tabularNums
import com.dccleaner.app.ui.screen.SheetDoneBar
import com.dccleaner.app.ui.screen.SheetHeader
import com.dccleaner.app.ui.screen.SheetLayout
import com.dccleaner.app.ui.screen.SheetSectionTitle
import com.dccleaner.app.ui.screen.SheetTopSpacer

internal fun deleteTypeLabel(type: String) = if (type == "posting") "게시글" else "댓글"

/** 지울 대상 한 줄의 요약: 고른 갤러리 수와 적용 조건. */
data class DeleteTargetSummary(val selectedCount: Int, val totalCount: Int, val conditions: List<String>,
    /** 갤러리를 하나만 골랐으면 그 이름. 잘 골랐는지 카드에서 바로 보인다. */
    val onlyGallery: String? = null)

/**
 * 무엇을 지울지: 게시글·댓글 두 타일. 타일을 누르면 켜고 끄고, 켠 타일의 [설정]을 누르면 그 종류의 갤러리·조건 시트가 열린다.
 * 둘 다 고르면 제목 옆에 어떻게 지우는지가 생긴다. 처음에는 아무것도 안 골라져 있다.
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
    itemCountOf: (String) -> String? = { null },
    /** 초고속 삭제: 서버가 글·댓글을 동시에 지워 순서를 고를 일이 없다. */
    together: Boolean = false
) {
    val both = checked("posting") && checked("comment")
    val reload = LocalGalleryListReload.current
    val fontScale = LocalDensity.current.fontScale
    Column(modifier.fillMaxWidth()) {
    // 큰 글씨에서 한 줄에 안 들어가면 순서 글이 다음 줄로 간다.
    // 순서 글이 생기거나 사라져도 아래가 밀리지 않게 높이를 잡아 둔다.
    FlowRow(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
        CleanerSectionLabel("무엇을 지울까요", Modifier.padding(vertical = 8.dp))
        // 둘 다 고르면 어떻게 이어 지우는지를 제목 옆에 둔다. 누르면 순서가 바뀐다.
        if (both && together) Text("함께 지워요", style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary, modifier = Modifier.padding(end = 4.dp))
        else if (both) Row(
            Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClickLabel = "순서 바꾸기", onClick = onSwapOrder)
                .heightIn(min = 44.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(if (commentFirst) "댓글부터 지워요" else "게시글부터 지워요", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.width(2.dp))
            Icon(Icons.Filled.SwapVert, contentDescription = null, tint = uiColors.primary, modifier = Modifier.size(18.dp))
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // 좁은 폰에서 글씨를 크게 쓰면 두 칸에 숫자·조건이 안 들어가 위아래로 쌓는다.
        val sideBySide = maxWidth / fontScale >= 240.dp
        @Composable
        fun tile(type: String, tileModifier: Modifier) {
            val summary = summaryOf(type)
            TargetTile(
                uiColors = uiColors,
                type = type,
                itemCount = itemCountOf(type),
                checked = checked(type),
                summary = summary,
                onCheckedChange = { onCheckedChange(type, it) },
                onOpen = { onOpen(type) },
                // 글·댓글이 있거나 몇 개인지 모르는데 갤러리가 0개면 목록을 못 받은 것이다("지울 게 없어요"로 보이지 않게).
                reload = reload?.takeIf { summary.totalCount == 0 && (itemCountOf(type)?.first()?.isDigit() == false ||
                    (if (type == "posting") it.postCount else it.commentCount) > 0) },
                loading = reload?.loading == true,
                modifier = tileModifier
            )
        }
        Column {
            if (sideBySide) Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                tile("posting", Modifier.weight(1f).fillMaxHeight())
                tile("comment", Modifier.weight(1f).fillMaxHeight())
            } else Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                tile("posting", Modifier.fillMaxWidth())
                tile("comment", Modifier.fillMaxWidth())
            }
        }
    }
    }
}

/** 종류 하나. 타일을 누르면 켜고 끄고, 켠 타일의 [설정]만 따로 눌러 갤러리·조건을 연다. */
@Composable
private fun TargetTile(
    uiColors: UiColors,
    type: String,
    itemCount: String?,
    checked: Boolean,
    summary: DeleteTargetSummary,
    onCheckedChange: (Boolean) -> Unit,
    onOpen: () -> Unit,
    /** 갤러리 목록을 못 받았을 때만 넘긴다. */
    reload: GalleryListReload?,
    /** 내 정보·갤러리 목록을 받는 중. 아직 모르는 것을 없다고 말하지 않는다. */
    loading: Boolean,
    modifier: Modifier
) {
    val label = deleteTypeLabel(type)
    // 지울 갤러리가 하나도 없는 종류는 고를 수 없다(골라도 시작할 때 막힌다). 이미 골라 둔 건 끌 수 있게 둔다.
    val available = summary.totalCount > 0 || checked
    val listFailed = reload != null
    val shape = MaterialTheme.shapes.large
    Column(
        modifier.alpha(if (available || listFailed) 1f else 0.5f)
            .clip(shape)
            .background(pickedBackground(uiColors, checked))
            .border(1.5.dp, if (checked) uiColors.primary else Color.Transparent, shape)
            .toggleable(value = checked, enabled = available, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = if (checked || listFailed) 4.dp else 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconChip(if (type == "posting") Icons.AutoMirrored.Filled.Article else Icons.AutoMirrored.Filled.Chat, uiColors.primary)
            Spacer(Modifier.width(8.dp))
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
            PickMark(uiColors, checked, multiple = true)
        }
        Spacer(Modifier.height(8.dp))
        val countLoading = loading && itemCount?.first()?.isDigit() != true
        // 조건이 있으면 계정 전체 수를 크게 두지 않는다(그만큼 다 지우는 것으로 읽힌다). 작성순(최근부터)은 거르는 조건이 아니다.
        val partial = summary.selectedCount in 1 until summary.totalCount
        val filtered = checked && !listFailed && !countLoading && itemCount?.first()?.isDigit() == true && (partial || summary.conditions.any { isFilter(it) })
        (if (countLoading) "불러오는 중" else itemCount)?.let {
            if (filtered) Text("전체 ${it}개 중", style = MaterialTheme.typography.bodySmall.tabularNums, color = uiColors.textSecondary, maxLines = 1)
            BasicText(when {
                    filtered && summary.conditions.none { c -> isFilter(c) } -> "고른 갤러리만"
                    filtered -> "조건에 맞는 ${if (type == "posting") "글" else "댓글"}만"
                    it.first().isDigit() -> "${it}개"
                    else -> it
                },
                style = MaterialTheme.typography.headlineSmall.tabularNums.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface),
                maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = if (filtered) 18.sp else 24.sp))
        }
        // 켰는데 갤러리를 하나도 안 골랐으면 시작할 때 막히니 그 자리에서 주황으로 알린다.
        val noGallery = checked && !listFailed && summary.totalCount > 0 && summary.selectedCount == 0
        when {
            countLoading && summary.totalCount == 0 -> null
            listFailed && loading -> "갤러리 목록을 불러오고 있어요".keepWords()
            listFailed -> "목록을 못 불러왔어요".keepWords()
            noGallery -> "갤러리를 골라 주세요".keepWords()
            checked -> galleriesText(summary)
            !available -> "지울 ${label}이 없어요".keepWords()
            else -> null
        }?.let { Text(
            it, Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            color = if (noGallery) uiColors.warningText else uiColors.textSecondary,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        ) }
        // 조건이 걸려 있으면 전체를 다 지우는 게 아니라는 것을 진하게 알린다.
        if (checked && !noGallery && !listFailed) Text(
            tileConditionText(summary),
            Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (summary.conditions.isEmpty()) null else FontWeight.SemiBold,
            color = if (summary.conditions.isEmpty()) uiColors.textSecondary else uiColors.primary,
            maxLines = 3, overflow = TextOverflow.Ellipsis
        )
        // 켠 종류만 설정할 수 있다. 목록을 못 받았으면 그 자리에 다시 불러오기를 둔다.
        val action = when {
            listFailed && reload.loading -> null
            listFailed -> "다시 불러오기" to reload.reload
            checked -> "설정" to onOpen
            else -> null
        }
        if (listFailed && reload.loading) BusyIndicator(Modifier.padding(top = 12.dp).size(20.dp), color = uiColors.primary, strokeWidth = 2.dp)
        action?.let { (text, onClick) ->
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick)
                    .semantics { contentDescription = if (listFailed) "$label $text" else "$label 설정 열기" }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = uiColors.primary)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = uiColors.primary, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** 지울 범위를 좁히는 조건인지. 최근부터 지우기(순서)와 삭제 제한 말머리(범위를 넓힘)는 아니다. */
internal fun isFilter(line: String) = !line.endsWith("부터 지워요") && !line.startsWith("삭제 제한 말머리")

/** 타일 안 조건 줄. 조건이 여럿이면 종류 이름만. */
internal fun tileConditionText(summary: DeleteTargetSummary): String = when (summary.conditions.size) {
    0 -> "조건 없음"
    1 -> summary.conditions.single().keepWords()
    // 이름이 잘리면 나머지가 몇 개인지 붙인다. 전체 개수는 시트의 "조건 N개에 모두 맞고"와 세는 법이 달라 쓰지 않는다.
    else -> shownConditionNames(summary.conditions).let { (names, rest) ->
        val shown = names.joinToString("·")
        if (rest > 0) "$shown 외\u00A0${rest}개" else "$shown 조건"
    }.keepWords()
}

private fun galleriesText(summary: DeleteTargetSummary): String = when {
    summary.totalCount == 0 -> "갤러리 없음"
    summary.selectedCount == summary.totalCount -> "갤러리 전체 ${summary.totalCount}개"
    summary.selectedCount == 1 && summary.onlyGallery != null -> summary.onlyGallery
    else -> "갤러리 ${summary.selectedCount}개"
}

internal fun summaryText(summary: DeleteTargetSummary): String {
    // 조건 문장이 "~만 지워요"로 끝나 "외 N개"를 붙이면 지울 것이 더 있다는 뜻으로 읽힌다. 여럿이면 개수와 종류 이름만.
    val conditions = when (summary.conditions.size) {
        0 -> "조건 없음"
        1 -> summary.conditions.single()
        // 설정 시트의 "조건 N개"와 같게 거르는 조건만 센다.
        else -> summary.conditions.count(::isFilter).let { if (it > 0) "조건 ${it}개 · " else "" } + conditionNames(summary.conditions)
    }
    return "${galleriesText(summary)} · $conditions".keepWords()
}

/** 여러 조건을 종류 이름만 이어 쓴다("추천 수·작성일"). 길면 앞의 몇 개만 두고 "…". */
internal fun conditionNames(lines: List<String>, maxLength: Int = 10): String =
    shownConditionNames(lines, maxLength).let { (names, rest) -> names.joinToString("·") + if (rest > 0) "…" else "" }

/** [maxLength]자에 들어가는 이름들과 못 보인 이름 수. 이름 안에도 "·"가 있어("내 글·디시콘 댓글") 합친 글로는 셀 수 없다. */
private fun shownConditionNames(lines: List<String>, maxLength: Int = 10): Pair<List<String>, Int> {
    val names = lines.map(::conditionName).distinct()
    val shown = mutableListOf<String>()
    for (name in names) {
        if (shown.isNotEmpty() && (shown + name).joinToString("·").length > maxLength) break
        shown += name
    }
    // 이름 안의 띄어쓰기는 줄바꿈 없는 공백으로("내 글 댓글"이 중간에서 갈라지지 않게).
    return shown.map { it.replace(' ', '\u00A0') } to names.size - shown.size
}

/** [com.dccleaner.app.model.conditionLines]의 한 문장을 종류 이름으로. 모르는 문장은 첫 낱말. */
private fun conditionName(line: String): String = when {
    line.startsWith("추천 ") -> "추천 수"
    line.startsWith("댓글 ") && line.endsWith("미만인 글만 지워요") -> "댓글 수"
    line.startsWith("조회 ") -> "조회 수"
    line.startsWith("제목이 정규식") -> "제목 정규식"
    line.startsWith("제목에 ") -> "제목"
    line.startsWith("내용에 ") -> "내용"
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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // 흰 카드가 떠 보이게 시트 바탕은 화면 바탕색으로 둔다.
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, sheetGesturesEnabled = false, dragHandle = SheetTopSpacer, containerColor = uiColors.background) {
        DeleteTargetSheetContent(uiColors, type, onDismiss, galleries, conditions, onResetConditions)
    }
}

/** [DeleteTargetSheet]의 내용. 시트 없이 화면 점검(캡처)에도 쓴다. */
@Composable
internal fun DeleteTargetSheetContent(
    uiColors: UiColors,
    type: String,
    onDismiss: () -> Unit,
    galleries: @Composable () -> Unit,
    conditions: @Composable () -> Unit,
    onResetConditions: (() -> (() -> Unit))?
) {
    // 조건을 빼면 지울 범위가 넓어지므로 몇 초 동안 되돌릴 수 있게 한다. 시트가 닫히면 함께 사라진다.
    val undoHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val conditionUndo = remember { ConditionUndo(undoHost, scope) }
    val nothingPicked = remember { mutableStateOf<String?>(null) }
    SheetLayout(
        fixedTop = { SheetHeader("${deleteTypeLabel(type)} 삭제 설정", subtitle = null, onClose = onDismiss) },
        bottomBar = {
            SnackbarHost(undoHost, Modifier.padding(horizontal = 8.dp)) { 
                // 스낵바는 화면과 밝기가 반대라 되돌리기 글자도 반대쪽 테마의 파랑을 쓴다.
                Snackbar(it, shape = MaterialTheme.shapes.small, actionColor = dccleanerUiColors(darkTheme = uiColors.card.luminance() > 0.5f).primary)
             }
            SheetDoneBar(uiColors, onDone = onDismiss)
        }
    ) {
        // 갤러리는 제목 바로 아래 첫 카드라 구역 제목 없이 카드 안에 이름을 쓴다.
        Spacer(Modifier.height(4.dp))
        CompositionLocalProvider(LocalNothingPicked provides nothingPicked) { galleries() }
        SheetSectionTitle("조건", trailing = onResetConditions?.let { "초기화" },
            onTrailingClick = { onResetConditions?.invoke()?.let { undo -> conditionUndo.offer("조건을 모두 뺐어요", null, undo) } }, uiColors = uiColors)
        CompositionLocalProvider(LocalConditionUndo provides conditionUndo, LocalNothingPicked provides nothingPicked) { conditions() }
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

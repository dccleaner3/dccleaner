package com.dccleaner.app.ui.cleaner

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.PaddingValues

import com.dccleaner.app.ui.screen.SheetTopSpacer
import com.dccleaner.app.ui.screen.sheetHeight
import com.dccleaner.app.model.*

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.state.ToggleableState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.Placeholder
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.material.icons.rounded.IndeterminateCheckBox
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.TextField
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.theme.AppCard
import com.dccleaner.app.ui.theme.PickMark
import com.dccleaner.app.ui.theme.PrimaryButton

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun GallListSelectUI(
    gallList: Map<String, String>,
    primaryColor: Color,
    uiColors: UiColors,
    deleteType: String,
    selected: List<String>,
    onSelectedChange: (List<String>) -> Unit
) {
    var showGallerySheet by remember { mutableStateOf(false) }
    val selectedSet = remember(selected) { selected.toSet() }
    val selectedNames = remember(gallList, selectedSet) {
        gallList.filterKeys { it in selectedSet }.values.toList()
    }

    // 글·댓글이 있는데 갤러리가 0개면 목록을 못 받은 것이다(타일의 [TargetTile]과 같은 기준).
    val reload = LocalGalleryListReload.current
    val unreadList = when {
        gallList.isNotEmpty() || reload == null -> null
        reload.loading -> "갤러리 목록 불러오는 중"
        (if (deleteType == "posting") reload.postCount else reload.commentCount) > 0 -> "목록을 못 불러왔어요"
        else -> null
    }
    val nothingPicked = LocalNothingPicked.current
    SideEffect {
        nothingPicked?.value = when {
            gallList.isEmpty() -> unreadList ?: if (deleteType == "posting") "지울 글이 없어요" else "지울 댓글이 없어요"
            selectedNames.isEmpty() -> "갤러리를 골라 주세요"
            else -> null
        }
    }

    // 시트를 연 사이 목록이 잠깐 비어도 카드만 바뀌고 시트는 그대로 둔다.
    if (gallList.isEmpty()) AppCard(uiColors) {
        Text("갤러리", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(unreadList ?: "선택한 타입의 갤러리가 없어요", style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
    } else AppCard(uiColors, padding = 0.dp) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { showGallerySheet = true }
                .padding(start = 20.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("갤러리", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold)) { append("${selectedNames.size}개") }
                        withStyle(SpanStyle(color = uiColors.textSecondary)) { append(" 선택 · 전체 ${gallList.size}개") }
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 30.sp)
                )
                // 하나도 안 고르면 시작할 때 막히니 주황으로 알린다.
                // 좁으면 이름만 줄이고 "외 N개"는 늘 다 보인다.
                Row {
                    Text(
                        selectedNames.take(2).joinToString(", ").ifEmpty { "선택된 갤러리가 없어요" }, Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selectedNames.isEmpty()) uiColors.warningText else uiColors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (selectedNames.size > 2) Text(" 외 ${selectedNames.size - 2}개", style = MaterialTheme.typography.bodySmall,
                        color = uiColors.textSecondary, maxLines = 1, softWrap = false)
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "갤러리 선택 열기", tint = uiColors.textSecondary)
        }
    }

    if (showGallerySheet) {
        GallerySelectBottomSheet(
            gallList = gallList,
            selected = selected,
            primaryColor = primaryColor,
            uiColors = uiColors,
            onSelectedChange = onSelectedChange,
            onDismiss = { showGallerySheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GallerySelectBottomSheet(
    gallList: Map<String, String>,
    selected: List<String>,
    primaryColor: Color,
    uiColors: UiColors,
    onSelectedChange: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { it != SheetValue.Hidden }
    )
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetGesturesEnabled = false,
        dragHandle = SheetTopSpacer,
        containerColor = uiColors.background
    ) {
        GallerySelectSheetContent(gallList, selected, primaryColor, uiColors, onSelectedChange, onDismiss, Modifier.sheetHeight())
    }
}

/** 갤러리 선택 시트의 내용. 시트 없이 화면 점검(캡처)에도 쓴다. */
@Composable
internal fun GallerySelectSheetContent(
    gallList: Map<String, String>,
    selected: List<String>,
    primaryColor: Color,
    uiColors: UiColors,
    onSelectedChange: (List<String>) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    val selectedSet = remember(selected) { selected.toSet() }
    // 마이너·미니 표시. 갤로그에서 하나씩 알아내는 중이라 열어 둔 사이에도 늘어난다.
    val badges by GalleryBadges.labels.collectAsState()
    val kindProgress by GalleryBadges.progress.collectAsState()
    val filteredGalleries = remember(gallList, searchQuery, badges) {
        val query = searchQuery.trim()
        if (query.isEmpty()) gallList.toList()
        else gallList.filter { (id, name) ->
            name.contains(query, ignoreCase = true) || id.contains(query, ignoreCase = true) || badges[id]?.contains(query) == true
        }.toList()
    }
    val allSelected = gallList.isNotEmpty() && gallList.keys.all { it in selectedSet }
    // 검색 중에는 전체 선택이 보이는 결과에만 적용된다.
    val searching = searchQuery.isNotBlank()
    val allFilteredSelected = filteredGalleries.all { it.first in selectedSet }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // 목록 줄의 누르는 바탕이 가로를 다 쓰므로 좌우 여백은 칸마다 준다.
        val side = Modifier.padding(horizontal = 20.dp)
        Row(
            modifier = side.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "갤러리 선택",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)) { append("${selectedSet.count { it in gallList }}개") }
                        append(" 선택됨 / 전체 ${gallList.size}개")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = uiColors.textSecondary
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, contentDescription = "닫기")
            }
        }

        Spacer(Modifier.height(12.dp))

        TextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = side.fillMaxWidth(),
            placeholder = { Text("갤러리 이름 또는 ID 검색", maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = MaterialTheme.typography.bodyLarge.fontSize)) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "검색어 지우기")
                    }
                }
            },
            singleLine = true,
            shape = MaterialTheme.shapes.small,
            colors = filledFieldColors(uiColors, uiColors.card)
        )

        // 전체 선택은 목록 줄과 같은 모양의 줄로 둔다(사용자 2026-12-09: 오른쪽 끝 글자 버튼만 있고 왼쪽이 비어 어색했음, 시안 채점 1등).
        // 체크박스가 목록 체크박스와 같은 세로줄에 서고(시트 여백 20), 일부만 골랐으면 "−". 누르면 모두 골라지고, 다 골라져 있으면 모두 풀린다.
        // 검색 중에는 보이는 결과에만 적용된다. 막대는 아래 구분선 자리에 둔다.
        val targets = if (searching) filteredGalleries.map { it.first } else gallList.keys.toList()
        val checkState = when {
            targets.isNotEmpty() && (if (searching) allFilteredSelected else allSelected) -> ToggleableState.On
            targets.any { it in selectedSet } -> ToggleableState.Indeterminate
            else -> ToggleableState.Off
        }
        val canToggle = !searching || filteredGalleries.isNotEmpty()
        Spacer(Modifier.height(12.dp))
        Box(side.fillMaxWidth().weight(1f)) { Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(uiColors.card)) {
            val status = kindProgress?.label()
            if (canToggle) Row(
                Modifier.fillMaxWidth()
                    .triStateToggleable(checkState, role = Role.Checkbox) {
                        onSelectedChange(if (searching) toggleGalleries(selected, targets) else if (allSelected) emptyList() else targets)
                    }
                    // 아래 진행 글 자리를 늘 비워 둔다. 글이 생기고 사라져도 목록이 움직이지 않는다.
                    .heightIn(min = maxOf(52.dp, 8.dp + with(LocalDensity.current) { (MaterialTheme.typography.bodyLarge.lineHeight.toPx() + MaterialTheme.typography.bodySmall.lineHeight.toPx()).toDp() }))
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        if (searching) "검색 결과 ${filteredGalleries.size}개 모두 선택" else "전체 선택",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold
                    )
                    if (status != null) Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.bodySmall.fontSize))
                }
                if (checkState == ToggleableState.Indeterminate) Icon(Icons.Rounded.IndeterminateCheckBox, contentDescription = null, tint = primaryColor, modifier = Modifier.size(24.dp))
                else PickMark(uiColors, checkState == ToggleableState.On, multiple = true)
            }

            val bar = kindProgress?.takeUnless { it.stopped }
            // 구분선과 막대가 같은 자리(높이 2dp)를 써서 막대가 생기고 사라져도 목록이 움직이지 않는다.
            if (canToggle) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(2.dp), contentAlignment = Alignment.Center) {
                if (bar == null) HorizontalDivider(color = uiColors.outline)
                else LinearProgressIndicator(
                    progress = { if (bar.total == 0) 0f else bar.done.toFloat() / bar.total },
                    // 쉬는 동안은 회색으로 멈춰 있게 보여 준다.
                    color = if (bar.paused) MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f) else primaryColor,
                    trackColor = uiColors.outline,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                    modifier = Modifier.fillMaxSize()
                )
            }

            if (filteredGalleries.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("검색 결과가 없어요", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    // "마이너"·"미니"로 찾는 중이면 아직 확인 중이라 없을 수 있다.
                    if (status != null) Text(status.keepWords(), Modifier.padding(top = 4.dp), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                val listState = rememberLazyListState()
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(vertical = 4.dp)
                    ) {
                        items(filteredGalleries, key = { it.first }) { (gno, name) ->
                            val isSelected = gno in selectedSet
                            Row(
                                // 줄 전체가 누르는 곳이다.
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(value = isSelected, role = Role.Checkbox) {
                                        onSelectedChange(
                                            if (it) selected + gno else selected - gno
                                        )
                                    }
                                    .heightIn(min = 52.dp)
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // 표시는 이름 마지막 글자 바로 뒤에 붙인다(이름이 두 줄이 돼도 떨어지지 않는다).
                                val badge = badges[gno]
                                Text(
                                    buildAnnotatedString {
                                        append(name)
                                        if (badge != null) {
                                            append("\u2002")
                                            appendInlineContent(BADGE_ID, badge)
                                        }
                                    },
                                    inlineContent = badge?.let { mapOf(BADGE_ID to galleryBadgeContent(it)) }.orEmpty(),
                                    style = MaterialTheme.typography.bodyLarge,
                                    // 고른 것은 체크와 굵기로 구별한다. 흐리게 하면 못 고르는 줄로 읽힌다.
                                    fontWeight = if (isSelected) FontWeight.SemiBold else null,
                                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                                )
                                PickMark(uiColors, isSelected, multiple = true)
                            }
                        }
                    }
                    // 아래로 더 있을 때만 끝을 흐려 줄이 뚝 끊겨 보이지 않게 한다. 두세 줄만 보이는 낮은 창에서는 줄을 가리니 두지 않는다.
                    if (maxHeight >= 160.dp && listState.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(24.dp)
                        .background(Brush.verticalGradient(listOf(uiColors.card.copy(alpha = 0f), uiColors.card))))
                }
            }
        } }

        // 검색하느라 키보드가 떠 있는 동안은 숨겨 목록 자리를 넓힌다(키보드를 내리면 다시 보인다, 시트 밖을 눌러도 닫힌다).
        // 다른 시트의 완료 칸(SheetDoneBar)과 같은 자리·크기.
        if (WindowInsets.ime.getBottom(LocalDensity.current) == 0) PrimaryButton(
            "선택 완료 (${selectedSet.count { it in gallList }})", onDismiss,
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)
        ) else Spacer(Modifier.height(8.dp))
    }
}

private const val BADGE_ID = "badge"

/** [galleries]가 모두 골라져 있으면 그것만 빼고, 아니면 빠진 것만 더한다. 그 밖의 선택은 그대로 둔다. */
internal fun toggleGalleries(selected: List<String>, galleries: List<String>): List<String> {
    val chosen = selected.toSet()
    return if (galleries.all { it in chosen }) selected - galleries.toSet()
    else selected + galleries.filterNot { it in chosen }
}

/** 이름 뒤에 붙는 "마이너"·"미니". 옅은 회색 바탕의 작은 이름표. */
@Composable
private fun galleryBadgeContent(label: String) = InlineTextContent(
    // 글자 12sp가 이름(16sp) 기준 0.75em이고 양옆 여백을 더한다.
    Placeholder(width = (label.length * 0.75 + 0.9).em, height = 1.35.em, placeholderVerticalAlign = PlaceholderVerticalAlign.Center)
) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f), RoundedCornerShape(50)),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

/** 갤러리 수 옆에 붙이는 종류 확인 진행 문구. 얼마나 했는지는 아래 막대가 보여 주니 폰 폭 한 줄에 들어가게 짧게 쓴다. */
private fun GalleryKindProgress.label(): String = when {
    stopped -> "종류 ${total - done}개는 다음에 확인해요"
    paused -> "종류 확인 잠시 멈춤"
    secondsLeft < 10 -> "종류 확인 중 · 곧 끝나요"
    secondsLeft < 60 -> "종류 확인 중 · 약 ${secondsLeft}초 남음"
    else -> "종류 확인 중 · 약 ${(secondsLeft + 59) / 60}분 남음"
}

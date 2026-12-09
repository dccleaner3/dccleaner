package com.dccleaner.app.ui.cleaner

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.PaddingValues

import com.dccleaner.app.ui.screen.SheetTopSpacer
import com.dccleaner.app.ui.screen.sheetHeight
import com.dccleaner.app.model.*

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TriStateCheckbox
import androidx.compose.ui.state.ToggleableState
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Modifier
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
import androidx.compose.foundation.border
import com.dccleaner.app.ui.theme.dccleanerOutlinedTextFieldColors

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

    Column {
        if (gallList.isEmpty()) {
            Text(
                "선택한 타입의 갤러리가 없어요",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp)
            )
            return@Column
        }

        OutlinedButton(
            onClick = { showGallerySheet = true },
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, uiColors.outline),
            contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    "${selectedNames.size}개 선택 · 전체 ${gallList.size}개",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = primaryColor
                )
                Text(
                    selectedNames.take(3).joinToString(", ").ifEmpty { "선택된 갤러리가 없어요" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "갤러리 선택 열기",
                tint = primaryColor
            )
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
        dragHandle = SheetTopSpacer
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
        // 아래 완료 칸의 경계선은 다른 시트처럼 가로를 다 쓰므로 좌우 여백은 칸마다 준다.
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
                    "${selectedSet.count { it in gallList }}개 선택됨 / 전체 ${gallList.size}개",
                    style = MaterialTheme.typography.bodyMedium,
                    color = primaryColor
                )
            }
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, contentDescription = "닫기")
            }
        }

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            modifier = side.fillMaxWidth(),
            placeholder = { Text("갤러리 이름 또는 ID 검색") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "검색어 지우기")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            colors = dccleanerOutlinedTextFieldColors(uiColors)
        )

        // 전체 선택은 목록 줄과 같은 모양의 줄로 둔다(사용자 2026-12-09: 오른쪽 끝 글자 버튼만 있고 왼쪽이 비어 어색했음, 시안 채점 1등).
        // 체크박스가 목록 체크박스와 같은 세로줄에 서고(시트 여백 20 + 카드 안 여백 12), 일부만 골랐으면 "−". 누르면 모두 골라지고, 다 골라져 있으면 모두 풀린다.
        // 검색 중에는 보이는 결과에만 적용된다. 막대는 아래 구분선 자리에 둔다.
        val targets = if (searching) filteredGalleries.map { it.first } else gallList.keys.toList()
        val checkState = when {
            targets.isNotEmpty() && (if (searching) allFilteredSelected else allSelected) -> ToggleableState.On
            targets.any { it in selectedSet } -> ToggleableState.Indeterminate
            else -> ToggleableState.Off
        }
        val canToggle = !searching || filteredGalleries.isNotEmpty()
        Spacer(Modifier.height(4.dp))
        Row(
            Modifier.fillMaxWidth()
                .then(if (canToggle) Modifier.toggleable(checkState == ToggleableState.On, role = Role.Checkbox) {
                    onSelectedChange(if (searching) toggleGalleries(selected, targets) else if (allSelected) emptyList() else targets)
                } else Modifier)
                .heightIn(min = 48.dp)
                .padding(horizontal = 32.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canToggle) Text(
                if (searching) "검색 결과 ${filteredGalleries.size}개 모두 선택" else "전체 선택",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(end = 8.dp)
            )
            // 진행 글은 같은 줄에 한 줄로 둔다. 확인이 끝나 글이 사라져도 줄 높이가 그대로라 목록이 움직이지 않는다.
            // 결과가 없으면 고를 것이 없어 결과 수만 둔다(아래 "검색 결과가 없어요").
            Text(
                listOfNotNull(if (canToggle) null else "검색 결과 0개", kindProgress?.label()).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = if (canToggle) TextAlign.End else TextAlign.Start,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 12.dp)
            )
            if (canToggle) TriStateCheckbox(state = checkState, onClick = null, colors = CheckboxDefaults.colors(checkedColor = primaryColor))
        }

        val bar = kindProgress?.takeUnless { it.stopped }
        // 구분선과 막대가 같은 자리(높이 2dp)를 써서 막대가 생기고 사라져도 목록이 움직이지 않는다.
        Box(side.fillMaxWidth().height(2.dp), contentAlignment = Alignment.Center) {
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
            Box(
                modifier = side
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text("검색 결과가 없어요", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                // 위 여백: 고른 첫 줄의 테두리가 구분선에 붙어 전체 선택 줄과 한 덩어리로 읽히지 않게.
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(filteredGalleries, key = { it.first }) { (gno, name) ->
                    val isSelected = gno in selectedSet
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(value = isSelected, role = Role.Checkbox) {
                                onSelectedChange(
                                    if (it) selected + gno else selected - gno
                                )
                            },
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                primaryColor.copy(alpha = 0.1f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            }
                        ),
                        border = if (isSelected) BorderStroke(1.dp, primaryColor) else null,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            // 줄 전체가 누르는 곳이라 높이를 48dp 이상으로 둔다(전에는 40dp).
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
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
                                inlineContent = badge?.let { mapOf(BADGE_ID to galleryBadgeContent(it, uiColors)) }.orEmpty(),
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.weight(1f).padding(end = 12.dp)
                            )
                            Checkbox(
                                checked = isSelected,
                                onCheckedChange = null,
                                colors = CheckboxDefaults.colors(checkedColor = primaryColor)
                            )
                        }
                    }
                }
            }
        }

        // 검색하느라 키보드가 떠 있는 동안은 숨겨 목록 자리를 넓힌다(키보드를 내리면 다시 보인다, 시트 밖을 눌러도 닫힌다).
        // 다른 시트의 완료 칸(SheetDoneBar)과 같이 경계선 아래 위아래 12dp.
        if (WindowInsets.ime.getBottom(LocalDensity.current) == 0) {
            HorizontalDivider(color = uiColors.outline)
            Button(
                onClick = onDismiss,
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = primaryColor),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("선택 완료 (${selectedSet.count { it in gallList }})")
            }
        } else Spacer(Modifier.height(8.dp))
    }
}

private const val BADGE_ID = "badge"

/** [galleries]가 모두 골라져 있으면 그것만 빼고, 아니면 빠진 것만 더한다. 그 밖의 선택은 그대로 둔다. */
internal fun toggleGalleries(selected: List<String>, galleries: List<String>): List<String> {
    val chosen = selected.toSet()
    return if (galleries.all { it in chosen }) selected - galleries.toSet()
    else selected + galleries.filterNot { it in chosen }
}

/** 이름 뒤에 붙는 "마이너"·"미니". 선택된 줄의 파란 바탕 위에서도 보이게 바탕 대신 테두리로 그린다. */
@Composable
private fun galleryBadgeContent(label: String, uiColors: UiColors) = InlineTextContent(
    // 글자 12sp가 이름(16sp) 기준 0.75em이고 양옆 여백을 더한다.
    Placeholder(width = (label.length * 0.75 + 0.9).em, height = 1.35.em, placeholderVerticalAlign = PlaceholderVerticalAlign.Center)
) {
    Box(
        Modifier.fillMaxSize().border(1.dp, uiColors.outline, RoundedCornerShape(6.dp)),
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

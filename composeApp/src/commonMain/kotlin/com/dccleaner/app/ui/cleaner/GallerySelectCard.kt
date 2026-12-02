package com.dccleaner.app.ui.cleaner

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
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.TextButton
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GallerySelectCard(
    uiColors: UiColors,
    gallList: Map<String, String>,
    deleteType: String,
    onDeleteTypeChange: (String) -> Unit,
    selected: List<String>,
    onSelectedChange: (List<String>) -> Unit
) {
    val primaryColor = uiColors.primary
    val cardColor = uiColors.card

    Card(
        modifier = Modifier
            .fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = cardColor),

        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(20.dp)
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("posting" to "게시글", "comment" to "댓글").forEachIndexed { index, (type, label) ->
                    SegmentedButton(
                        selected = deleteType == type,
                        onClick = { onDeleteTypeChange(type) },
                        shape = SegmentedButtonDefaults.itemShape(index, 2)
                    ) { Text(label) }
                }
            }
            Spacer(Modifier.height(16.dp))
            GallListSelectUI(
                gallList = gallList,
                primaryColor = primaryColor,
                uiColors = uiColors,
                deleteType = deleteType,
                selected = selected,
                onSelectedChange = onSelectedChange
            )
        }
    }
}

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
            .padding(horizontal = 20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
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
            modifier = Modifier.fillMaxWidth(),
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

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 종류 확인 진행은 이 줄에 붙이고 막대는 아래 구분선 자리에 둔다. 생기고 사라져도 목록이 밀리지 않는다.
            Text(
                (if (searchQuery.isEmpty()) "전체 ${gallList.size}개" else "검색 결과 ${filteredGalleries.size}개") +
                    kindProgress?.let { " · ${it.label()}" }.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
            )
            if (!searching) TextButton(
                onClick = {
                    onSelectedChange(if (allSelected) emptyList() else gallList.keys.toList())
                }
            ) {
                Text(if (allSelected) "전체 선택 해제" else "전체 선택", color = primaryColor)
            } else if (filteredGalleries.isNotEmpty()) TextButton(
                onClick = { onSelectedChange(toggleGalleries(selected, filteredGalleries.map { it.first })) }
            ) {
                Text(if (allFilteredSelected) "검색 결과 선택 해제" else "검색 결과 ${filteredGalleries.size}개 선택", color = primaryColor)
            }
        }

        val bar = kindProgress?.takeUnless { it.stopped }
        // 구분선과 막대가 같은 자리(높이 2dp)를 써서 막대가 생기고 사라져도 목록이 움직이지 않는다.
        Box(Modifier.fillMaxWidth().height(2.dp), contentAlignment = Alignment.Center) {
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
                modifier = Modifier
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
                            modifier = Modifier
                                .fillMaxWidth()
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

        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onDismiss,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = primaryColor),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("선택 완료 (${selectedSet.count { it in gallList }})")
        }
        Spacer(Modifier.height(8.dp))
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

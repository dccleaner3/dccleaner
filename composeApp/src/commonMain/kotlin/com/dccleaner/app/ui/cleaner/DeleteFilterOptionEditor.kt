package com.dccleaner.app.ui.cleaner

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.model.dateConditionText
import com.dccleaner.app.runtime.MAX_DELETION_REGEX_LENGTH
import com.dccleaner.app.model.regexConditionText
import com.dccleaner.app.runtime.ambiguousFlagsHint
import com.dccleaner.app.runtime.deletionRegexProblemCode
import com.dccleaner.app.runtime.validateDeletionRegex
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.screen.SheetDoneBar
import com.dccleaner.app.ui.screen.SheetHeader
import com.dccleaner.app.ui.screen.SheetLayout
import com.dccleaner.app.ui.screen.SheetTopSpacer
import com.dccleaner.app.ui.shared.HelpLinkLine
import com.dccleaner.app.ui.shared.helpPage
import com.dccleaner.app.ui.shared.textWithLink
import com.dccleaner.app.ui.theme.dccleanerOutlinedTextFieldColors

/** [maxDigits]: 숫자 칸 자릿수 한도. 넘는 값은 조용히 기본값으로 바뀌지 않게 시트에서 막는다. */
internal enum class DeleteFilterType(val label: String, val maxDigits: Int = 0) {
    RECOMMEND("추천 수", 6),
    COMMENT_COUNT("댓글 수", 6),
    VIEW_COUNT("조회 수", 6),
    POST_TITLE_REGEX("제목 정규식"),
    COMMENT_CONTENT_REGEX("댓글 정규식"),
    AGE_DAYS("작성일", 4);

    val numeric: Boolean get() = maxDigits > 0
}

/** 추천·댓글·조회 수 기준은 이 수 이상인 글을 남긴다. 0이면 모든 글이 남으니 1부터 받는다. */
internal val DeleteFilterType.keepsAtLeast: Boolean
    get() = this == DeleteFilterType.RECOMMEND || this == DeleteFilterType.COMMENT_COUNT || this == DeleteFilterType.VIEW_COUNT

internal val DeleteFilterType.isRegex: Boolean
    get() = this == DeleteFilterType.POST_TITLE_REGEX || this == DeleteFilterType.COMMENT_CONTENT_REGEX

/**
 * [recentOnly]는 작성일 조건만 쓴다: true면 "최근 N일 안에 쓴 것만", false면 "N일 지난 것만".
 * [negate]는 정규식 조건만 쓴다: true면 정규식과 맞지 않는 것만 지운다.
 */
internal data class DeleteFilterOption(
    val type: DeleteFilterType,
    val value: String,
    val recentOnly: Boolean = false,
    val negate: Boolean = false
)

/** 시트에서 고른 값의 오류 문구. 없으면 null(적용해도 된다). */
internal fun DeleteFilterOption.inputError(): String? = when {
    value.isBlank() -> "값을 입력해 주세요"
    type.numeric && value.length > type.maxDigits -> "${type.maxDigits}자리까지 입력할 수 있어요"
    !type.numeric && value.length > MAX_DELETION_REGEX_LENGTH -> "${MAX_DELETION_REGEX_LENGTH}자까지 입력할 수 있어요"
    // 몰래 잘라 저장하면 일부러 쓴 ` 광고`가 `광고`로 넓어진다. 고쳐 쓰게 알린다.
    type.isRegex && value != value.trim() -> "앞뒤 빈칸을 지워 주세요 · 빈칸을 찾으려면 [ ]로 써요"
    // 0개 이상 남기기는 모든 글을 남기고, 최근 0일 안은 아무것도 고르지 않아 지울 게 없다.
    (type.keepsAtLeast || (type == DeleteFilterType.AGE_DAYS && recentOnly)) && value.trimStart('0').isEmpty() -> "1 이상으로 입력해 주세요"
    type == DeleteFilterType.POST_TITLE_REGEX -> regexError("글 제목")
    type == DeleteFilterType.COMMENT_CONTENT_REGEX -> regexError("댓글 내용")
    else -> null
}

// 시작할 때 문구는 "~습니다."로 길어서 시트에서는 다른 오류처럼 짧게 "~요"로 보여 준다.
private fun DeleteFilterOption.regexError(label: String): String? = when (deletionRegexProblemCode(value)) {
    null -> null
    "too_large" -> "반복이 너무 많아요"
    "ambiguous_flags" -> ambiguousFlagsHint(value)
    "matches_empty" -> runCatching { value.validateDeletionRegex(enabled = true, label = label) }.exceptionOrNull()?.message
    // "~가 없는 것"을 (?!…)로 쓰려던 사람에게는 바로 위의 "맞지 않는 것만"을 알려 준다.
    else -> if ("(?!" in value || "(?<!" in value) "(?!…)는 쓸 수 없어요. ‘~가 없는 ${if (label.startsWith("댓글")) "댓글" else "글"}’은 그 말만 쓰고 위에서 ‘맞지 않는 ${if (label.startsWith("댓글")) "댓글" else "글"}만’을 골라 주세요"
        else "정규식 문법이 맞지 않아요 (전후방 탐색·역참조는 쓸 수 없어요)"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeleteFilterOptionEditor(
    uiColors: UiColors,
    allowedTypes: List<DeleteFilterType>,
    activeOptions: List<DeleteFilterOption>,
    summary: String? = null,
    /** 작성일 조건 문장에 쓰는 말("글"·"댓글"). */
    item: String = "글",
    onApply: (DeleteFilterOption) -> Unit,
    onRemove: (DeleteFilterType) -> Unit
) {
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var editingExisting by rememberSaveable { mutableStateOf(false) }
    var selectedType by rememberSaveable { mutableStateOf<DeleteFilterType?>(null) }
    var draftValue by rememberSaveable { mutableStateOf("") }
    var draftRecent by rememberSaveable { mutableStateOf(false) }
    var draftNegate by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    val conditionUndo = LocalConditionUndo.current
    val features = com.dccleaner.app.ui.screen.LocalScreenFeatures.current
    val availableTypes = allowedTypes.filter { type -> activeOptions.none { it.type == type } }
        .filter { (features.postDetailConditions || !it.keepsAtLeast) && (features.regexConditions || !it.isRegex) }

    Column {
        if (activeOptions.isEmpty()) {
            Text(
                "조건 없이 모두 지워요",
                style = MaterialTheme.typography.bodyMedium,
                color = uiColors.textSecondary,
                modifier = Modifier.padding(vertical = 8.dp)
            )
        } else {
            activeOptions.forEach { option ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .clickable {
                            editingExisting = true
                            selectedType = option.type
                            draftValue = option.value
                            draftRecent = option.recentOnly
                            draftNegate = option.negate
                            error = null
                            sheetOpen = true
                        }
                        .heightIn(min = 56.dp)
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TypeIcon(option.type, uiColors.primary)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(option.type.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            // 정규식(둘째 줄)은 낱말로 묶지 않는다. 묶으면 한 줄보다 긴 식이 아무 데서나 끊긴다.
                            option.description(item).lines().mapIndexed { i, line -> if (i == 0) line.keepWords() else line }.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall,
                            color = uiColors.textSecondary,
                            // 글씨를 키우면 첫 줄이 두 줄이 돼 정규식 줄이 통째로 빠졌다. 한 줄 더 둔다.
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    // 시트를 닫는 X와 헷갈리지 않게 빼기 아이콘을 쓰고, 뺀 뒤 잠깐 되돌릴 수 있게 한다.
                    IconButton(onClick = {
                        onRemove(option.type)
                        conditionUndo.offer("조건을 뺐어요", setOf(option.type)) { onApply(option) }
                    }) {
                        Icon(Icons.Default.RemoveCircleOutline, contentDescription = "조건 빼기", tint = uiColors.textSecondary)
                    }
                }
            }
        }

        if (availableTypes.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable {
                        editingExisting = false
                        selectedType = availableTypes.first()
                        draftValue = ""
                        draftRecent = false
                        draftNegate = false
                        error = null
                        sheetOpen = true
                    }
                    .heightIn(min = 48.dp)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(36.dp).background(uiColors.primary.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = uiColors.primary, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(14.dp))
                Text("조건 추가", color = uiColors.primary, fontWeight = FontWeight.SemiBold)
            }
        }

        if (summary != null) {
            Text(
                summary.keepWords(),
                style = MaterialTheme.typography.bodySmall,
                color = uiColors.textSecondary,
                modifier = Modifier.padding(top = 8.dp).fillMaxWidth()
                    .background(uiColors.surfaceVariant, RoundedCornerShape(12.dp))
                    .padding(12.dp)
            )
        }
    }

    val type = selectedType
    if (sheetOpen && type != null) {
        // 고치던 값이 있으면 닫기(X·바깥·뒤로 가기) 전에 한 번 묻는다. 아무것도 안 고쳤으면 그냥 닫는다.
        val original = if (editingExisting) activeOptions.firstOrNull { it.type == type } else null
        val edited = if (original != null) draftValue != original.value || draftRecent != original.recentOnly || draftNegate != original.negate
            else draftValue.isNotEmpty()
        val close = { if (edited) confirmDiscard = true else sheetOpen = false }
        val latestClose by rememberUpdatedState(close)
        val sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            // 바깥·뒤로 가기도 X와 같은 길로 닫는다(시트가 스스로 내려가지 않게 막고 대신 close를 부른다).
            confirmValueChange = { if (it == SheetValue.Hidden) { latestClose(); false } else true }
        )
        ModalBottomSheet(
            onDismissRequest = close, sheetState = sheetState,
            sheetGesturesEnabled = false, dragHandle = SheetTopSpacer
        ) {
            DeleteFilterSheetContent(
                uiColors, type, editingExisting, availableTypes, item, draftValue, draftRecent, error,
                draftNegate = draftNegate,
                onTypeChange = { selectedType = it; draftValue = ""; draftNegate = false; error = null },
                onValueChange = {
                    draftValue = if (type.numeric) it.filter(Char::isDigit) else it
                    // 자릿수를 넘으면 자르지 않고 바로 알린다(붙여 넣은 값이 몰래 바뀌지 않게).
                    error = if (type.numeric && draftValue.length > type.maxDigits) "${type.maxDigits}자리까지 입력할 수 있어요" else null
                },
                onRecentChange = { draftRecent = it; error = null },
                onNegateChange = { draftNegate = it },
                onClose = close,
                onDone = {
                    // "007"처럼 앞에 붙은 0은 떼고 저장한다(요약·확인 창에 그대로 보이지 않게).
                    val value = if (type.numeric) draftValue.trimStart('0').ifEmpty { draftValue.take(1) } else draftValue
                    val draft = DeleteFilterOption(type, value, draftRecent && type == DeleteFilterType.AGE_DAYS, draftNegate && type.isRegex)
                    error = draft.inputError()
                    if (error == null) {
                        // 뺀 조건을 되돌리기 전에 같은 종류를 다시 정했으면 되돌리기가 새 값을 덮지 않게 거둔다.
                        conditionUndo.drop(draft.type)
                        onApply(draft)
                        sheetOpen = false
                    }
                }
            )
        }
        if (confirmDiscard) AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("변경 내용을 버릴까요?") },
            confirmButton = {
                TextButton(onClick = { confirmDiscard = false; sheetOpen = false }) { Text("버리기", color = uiColors.danger) }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("계속 편집") } }
        )
    }
}

/** 조건 추가·수정 시트 안쪽. 상태는 [DeleteFilterOptionEditor]가 가진다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeleteFilterSheetContent(
    uiColors: UiColors,
    type: DeleteFilterType,
    editingExisting: Boolean,
    availableTypes: List<DeleteFilterType>,
    item: String,
    draftValue: String,
    draftRecent: Boolean,
    error: String?,
    draftNegate: Boolean = false,
    onTypeChange: (DeleteFilterType) -> Unit,
    onValueChange: (String) -> Unit,
    onRecentChange: (Boolean) -> Unit,
    onNegateChange: (Boolean) -> Unit = {},
    onClose: () -> Unit,
    onDone: () -> Unit
) {
    SheetLayout(
        fixedTop = {
            SheetHeader(if (editingExisting) "조건 수정" else "조건 추가", subtitle = null, onClose = onClose)
        },
        bottomBar = { SheetDoneBar(uiColors, onDone = onDone) }
    ) {
        Spacer(Modifier.height(8.dp))
        (if (editingExisting) listOf(type) else availableTypes).forEach { option ->
            val selected = option == type
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (selected) uiColors.primary.copy(alpha = 0.08f) else Color.Transparent)
                    .selectable(selected = selected, enabled = !editingExisting, role = Role.RadioButton) {
                        if (option != type) onTypeChange(option)
                    }
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TypeIcon(option, uiColors.primary)
                Spacer(Modifier.width(14.dp))
                Text(option.label, style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else null)
                Spacer(Modifier.weight(1f))
                if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = uiColors.primary)
            }
        }
        Spacer(Modifier.height(16.dp))
        if (type == DeleteFilterType.AGE_DAYS) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(false to "지난 ${item}만", true to "최근에 쓴 ${item}만").forEachIndexed { index, (recent, label) ->
                    SegmentedButton(
                        selected = draftRecent == recent,
                        onClick = { onRecentChange(recent) },
                        shape = SegmentedButtonDefaults.itemShape(index, 2),
                        // 고른 칸의 체크 표시가 360dp에서 "맞지 않는 댓글만"을 밀어내 잘라서 뺀다. 고른 칸은 색으로 보인다.
                        icon = {}
                    ) { Text(label, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = MaterialTheme.typography.labelLarge.fontSize)) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("7" to "7일", "30" to "30일", "365" to "1년").forEach { (days, label) ->
                    FilterChip(
                        selected = draftValue == days,
                        onClick = { onValueChange(days) },
                        label = { Text(label) },
                        leadingIcon = if (draftValue == days) {
                            { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
                        } else null
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (type.isRegex) {
            val regexItem = if (type == DeleteFilterType.POST_TITLE_REGEX) "글" else "댓글"
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(false to "맞는 ${regexItem}만", true to "맞지 않는 ${regexItem}만").forEachIndexed { index, (negate, label) ->
                    SegmentedButton(
                        selected = draftNegate == negate,
                        onClick = { onNegateChange(negate) },
                        shape = SegmentedButtonDefaults.itemShape(index, 2),
                        // 고른 칸의 체크 표시가 360dp에서 "맞지 않는 댓글만"을 밀어내 잘라서 뺀다. 고른 칸은 색으로 보인다.
                        icon = {}
                    ) { Text(label, maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = MaterialTheme.typography.labelLarge.fontSize)) }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        OutlinedTextField(
            value = draftValue,
            onValueChange = onValueChange,
            label = { Text(type.inputLabel()) },
            placeholder = { Text(type.placeholder()) },
            singleLine = true,
            // 정규식은 자판이 글자를 고치거나 띄어 쓰면 식이 바뀐다.
            keyboardOptions = if (type.isRegex) KeyboardOptions(autoCorrectEnabled = false) else KeyboardOptions.Default,
            isError = error != null,
            supportingText = {
                // 정규식은 쓰는 법(못 쓰는 문법·AI에게 물을 글) 링크를 안내 끝에, 오류면 오류 아래 따로 둔다.
                if (type.isRegex && error != null) Column {
                    Text(error.keepWords())
                    HelpLinkLine(REGEX_HELP_LABEL, REGEX_HELP_URL, uiColors)
                }
                else if (type.isRegex) Text(textWithLink(regexHint(type, draftNegate), REGEX_HELP_LABEL, REGEX_HELP_URL, uiColors))
                else Text((error ?: when {
                    type != DeleteFilterType.AGE_DAYS -> type.inputHint()
                    draftValue.isBlank() -> "며칠로 할지 입력하거나 위에서 골라 주세요"
                    else -> dateConditionText(draftValue, draftRecent, item)
                }).keepWords())
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
            colors = dccleanerOutlinedTextFieldColors(uiColors)
        )
    }
}

/** 삭제 조건 정규식 도움말(docs/help.md의 {#regex}). */
private val REGEX_HELP_URL = helpPage("help") + "#regex"
private const val REGEX_HELP_LABEL = "정규식 도움말 ›"

private fun regexHint(type: DeleteFilterType, negate: Boolean): String {
    val (field, item) = if (type == DeleteFilterType.POST_TITLE_REGEX) "제목" to "글" else "내용" to "댓글"
    val base = "${field}이 정규식과 ${if (negate) "맞지 않는" else "맞는"} ${item}만 지워요"
    // 둘째 줄로 내려 링크가 문장 중간에서 끊기지 않게. 갤로그 목록은 긴 댓글 뒤쪽을 잘라 보여 줘서 엔진이 남긴다(jvmMain COMMENT_MAY_BE_CUT_LENGTH와 같은 값).
    return if (negate && type == DeleteFilterType.COMMENT_CONTENT_REGEX) "$base\n180자 이상인 긴 댓글은 남겨요" else base
}

@Composable
private fun TypeIcon(type: DeleteFilterType, tint: Color) {
    Box(Modifier.size(36.dp).background(tint.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(type.icon(), contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
    }
}

private fun DeleteFilterType.icon(): ImageVector = when (this) {
    DeleteFilterType.RECOMMEND -> Icons.Default.ThumbUp
    DeleteFilterType.COMMENT_COUNT -> Icons.AutoMirrored.Filled.Chat
    DeleteFilterType.VIEW_COUNT -> Icons.Default.Visibility
    DeleteFilterType.POST_TITLE_REGEX, DeleteFilterType.COMMENT_CONTENT_REGEX -> Icons.Default.Search
    DeleteFilterType.AGE_DAYS -> Icons.Default.DateRange
}

private fun DeleteFilterOption.description(item: String): String = when (type) {
    DeleteFilterType.RECOMMEND -> "추천 ${value}개 미만인 글만 지워요"
    DeleteFilterType.COMMENT_COUNT -> "댓글 ${value}개 미만인 글만 지워요"
    DeleteFilterType.VIEW_COUNT -> "조회 ${value}회 미만인 글만 지워요"
    // 카드 줄은 두 줄까지라 정규식을 둘째 줄로 내린다(긴 식이 첫 줄 끝에서 아무 데나 끊기지 않게).
    DeleteFilterType.POST_TITLE_REGEX -> regexConditionText(value, negate, "posting", separator = "\n")
    DeleteFilterType.COMMENT_CONTENT_REGEX -> regexConditionText(value, negate, "comment", separator = "\n")
    DeleteFilterType.AGE_DAYS -> dateConditionText(value, recentOnly, item)
}

private fun DeleteFilterType.inputLabel(): String = when (this) {
    DeleteFilterType.RECOMMEND -> "추천 수"
    DeleteFilterType.COMMENT_COUNT -> "댓글 수"
    DeleteFilterType.VIEW_COUNT -> "조회 수"
    DeleteFilterType.POST_TITLE_REGEX, DeleteFilterType.COMMENT_CONTENT_REGEX -> "정규식"
    DeleteFilterType.AGE_DAYS -> "일수"
}

private fun DeleteFilterType.inputHint(): String = when (this) {
    DeleteFilterType.RECOMMEND -> "이 숫자보다 추천이 적은 글만 지워요"
    DeleteFilterType.COMMENT_COUNT -> "이 숫자보다 댓글이 적은 글만 지워요"
    DeleteFilterType.VIEW_COUNT -> "이 숫자보다 조회가 적은 글만 지워요"
    // 정규식은 고른 방향에 따라 [regexHint]가 쓴다.
    DeleteFilterType.POST_TITLE_REGEX, DeleteFilterType.COMMENT_CONTENT_REGEX, DeleteFilterType.AGE_DAYS -> ""
}

private fun DeleteFilterType.placeholder(): String = when (this) {
    DeleteFilterType.RECOMMEND, DeleteFilterType.COMMENT_COUNT -> "예: 2"
    DeleteFilterType.VIEW_COUNT -> "예: 100"
    // 빈 글자에도 맞는 정규식(예: ^.{0,2}$)은 모든 글에 맞아 막히므로 예시도 그렇지 않은 것으로 든다.
    DeleteFilterType.POST_TITLE_REGEX, DeleteFilterType.COMMENT_CONTENT_REGEX -> "예: /광고|홍보/i"
    DeleteFilterType.AGE_DAYS -> "예: 30"
}

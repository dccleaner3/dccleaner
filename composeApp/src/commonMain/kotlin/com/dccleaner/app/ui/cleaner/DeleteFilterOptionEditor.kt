package com.dccleaner.app.ui.cleaner

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldColors
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.input.KeyboardType
import com.dccleaner.app.ui.theme.AppCard
import com.dccleaner.app.ui.theme.DialogButtons
import com.dccleaner.app.ui.theme.IconChip
import com.dccleaner.app.ui.theme.tabularNums
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.model.dateConditionText
import com.dccleaner.app.runtime.MAX_DELETION_REGEX_LENGTH
import com.dccleaner.app.runtime.ambiguousFlagsHint
import com.dccleaner.app.runtime.deletionRegexProblemCode
import com.dccleaner.app.runtime.hasRegexInvisibleChar
import com.dccleaner.app.runtime.hasRegexLineBreak
import com.dccleaner.app.runtime.validateDeletionRegex
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.screen.SheetDoneBar
import com.dccleaner.app.ui.screen.SheetHeader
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
    POST_TITLE_REGEX("제목"),
    COMMENT_CONTENT_REGEX("댓글 내용"),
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
    // 한 줄 칸이라 여러 줄을 붙여 넣으면 첫 줄만 보인다(줄바꿈이 든 식은 아무 데도 안 맞는다).
    type.isRegex && value.hasRegexLineBreak() -> "한 줄로 써 주세요 · 여러 개는 광고|홍보처럼 |로 이어요"
    type.isRegex && value.hasRegexInvisibleChar() -> "탭이나 눈에 안 보이는 글자가 있어요 · 지우고 다시 써 주세요"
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
        else com.dccleaner.app.model.literalRegex(value)?.let { "정규식 문법이 맞지 않아요\n글자 그대로 찾으려면 이렇게 써요: $it" }
            ?: "정규식 문법이 맞지 않아요 (전후방 탐색·역참조는 쓸 수 없어요)"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DeleteFilterOptionEditor(
    uiColors: UiColors,
    allowedTypes: List<DeleteFilterType>,
    activeOptions: List<DeleteFilterOption>,
    /** 켜진 조건을 합친 문장. null이면 조건이 없다. */
    summary: String?,
    /** 작성일 조건 문장에 쓰는 말("글"·"댓글"). */
    item: String = "글",
    /** 정규식 줄 아래 회색 줄. 조건에 맞아도 남기는 것. */
    regexNote: String? = null,
    /** 요약 아래 주황 한 줄. 이 카드 밖에서 켠 위험한 옵션을 여기서도 알린다. */
    warning: String? = null,
    /** 조건 줄 아래에 이어 붙이는 켜기/끄기 조건. */
    switches: @Composable () -> Unit = {},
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

    AppCard(uiColors, padding = 0.dp) {
        // 지금 설정대로면 무엇이 지워지는지 한 문장. 줄에는 값만 두고 문장은 여기에만 쓴다.
        // 갤러리를 하나도 안 골랐으면 아무것도 지우지 않으니 "모두 지워요"라고 하지 않는다.
        val nothingPicked = LocalNothingPicked.current?.value
        val result = summary ?: nothingPicked ?: "조건 없이 모두 지워요"
        Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp)) {
            Row {
                // 가장 넓게 지우는 상태라 좁은 조건과 한눈에 구별되게 한다.
                if (summary == null && nothingPicked == null) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = uiColors.warningText, modifier = Modifier.padding(top = 2.dp).size(20.dp))
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    result.keepWords(),
                    // 길어지면 글자를 줄여 아래 조건 줄이 밀려나지 않게 한다.
                    style = if (result.length > 30) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                    fontWeight = if (summary == null && nothingPicked != null) FontWeight.Medium else FontWeight.Bold,
                    color = if (summary == null && nothingPicked != null) uiColors.textSecondary else Color.Unspecified
                )
            }
            if (warning != null) Text(warning.keepWords(), Modifier.padding(top = 4.dp),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = uiColors.warningText)
        }
        // 고를 수 있는 조건을 모두 펼쳐 둔다. 켜도 줄 자리가 바뀌지 않는다.
        allowedTypes.forEach { type ->
            val option = activeOptions.firstOrNull { it.type == type }
            if (option == null && type !in availableTypes) return@forEach
            ConditionRow(
                uiColors, type, option?.valueText(item), option?.negate == true, regexNote.takeIf { option != null && type.isRegex },
                onClick = {
                    editingExisting = option != null
                    selectedType = type
                    draftValue = option?.value.orEmpty()
                    draftRecent = option?.recentOnly == true
                    draftNegate = option?.negate == true
                    error = null
                    sheetOpen = true
                },
                onRemove = option?.let { {
                    onRemove(type)
                    conditionUndo.offer("조건을 뺐어요", setOf(type)) { onApply(it) }
                } }
            )
        }
        switches()
        Spacer(Modifier.height(8.dp))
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
            sheetGesturesEnabled = false, dragHandle = SheetTopSpacer, containerColor = uiColors.background
        ) {
            DeleteFilterSheetContent(
                uiColors, type, editingExisting, item, draftValue, draftRecent, error,
                draftNegate = draftNegate,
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
            confirmButton = { DialogButtons("버리기", { confirmDiscard = false; sheetOpen = false }, "계속 편집", { confirmDiscard = false }, danger = true) }
        )
    }
}

/** 조건 한 줄. [value]가 있으면 켜진 조건이라 눌러 고치고, 없으면 눌러 더한다. */
@Composable
private fun ConditionRow(uiColors: UiColors, type: DeleteFilterType, value: String?, negate: Boolean, note: String?, onClick: () -> Unit, onRemove: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 52.dp).padding(start = 20.dp, end = 8.dp).padding(vertical = if (value != null) 8.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconChip(type.icon(), if (value != null) uiColors.primary else Color.Unspecified, size = 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(type.label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            // 첫 줄만 낱말로 묶고(keepWords) 다음 줄 정규식은 그대로 끝까지 보인다. 뒤가 가려지면 무엇이 지워지는지 틀리게 읽힌다.
            if (value != null) Text(buildAnnotatedString {
                append(value.substringBefore('\n').keepWords())
                // "맞지 않는 글"이면 이 식에 맞는 글은 남으므로 지울 쪽 색(파랑)을 쓰지 않는다.
                withStyle(SpanStyle(color = if (negate) uiColors.textSecondary else Color.Unspecified)) { append(value.dropWhile { it != '\n' }) }
            }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = uiColors.primary)
            if (note != null) Text(note.keepWords(), Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        }
        // 시트를 닫는 X와 헷갈리지 않게 빼기 아이콘을 쓰고, 뺀 뒤 잠깐 되돌릴 수 있게 한다.
        if (onRemove != null) IconButton(onClick = onRemove) {
            Icon(Icons.Default.RemoveCircleOutline, contentDescription = "조건 빼기", tint = uiColors.textSecondary)
        } else Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Add, contentDescription = "조건 추가", tint = uiColors.textSecondary)
        }
    }
}

/** 조건 추가·수정 시트 안쪽. 상태는 [DeleteFilterOptionEditor]가 가진다. 값 하나만 받으므로 내용만큼만 올라온다. */
@Composable
internal fun DeleteFilterSheetContent(
    uiColors: UiColors,
    type: DeleteFilterType,
    editingExisting: Boolean,
    item: String,
    draftValue: String,
    draftRecent: Boolean,
    error: String?,
    draftNegate: Boolean = false,
    onValueChange: (String) -> Unit,
    onRecentChange: (Boolean) -> Unit,
    onNegateChange: (Boolean) -> Unit = {},
    onClose: () -> Unit,
    onDone: () -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()) {
    // 폰을 눕히고 자판을 올리면 제목·완료만 남아 입력 칸이 사라진다. 낮으면 제목·완료도 같이 스크롤해, 누른 칸이 보이는 자리로 온다.
    val low = maxHeight < 260.dp
    val scroll = rememberScrollState()
    Column(if (low) Modifier.verticalScroll(scroll) else Modifier) {
        Box(Modifier.padding(horizontal = 20.dp)) {
            SheetHeader(type.label, subtitle = if (editingExisting) "조건 수정" else "조건 추가", onClose = onClose)
        }
        Column((if (low) Modifier else Modifier.weight(1f, fill = false).verticalScroll(scroll)).padding(horizontal = 20.dp, vertical = 8.dp)) {
            if (type == DeleteFilterType.AGE_DAYS) {
                SegmentedPick(uiColors, listOf(false to "지난 ${item}만", true to "최근에 쓴 ${item}만"), draftRecent, onRecentChange)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("7" to "7일", "30" to "30일", "365" to "1년").forEach { (days, label) ->
                        val selected = draftValue == days
                        Box(
                            Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                                .background(if (selected) uiColors.primary.copy(alpha = 0.12f) else uiColors.card)
                                .selectable(selected, role = Role.RadioButton) { onValueChange(days) }
                                .heightIn(min = 48.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
                                color = if (selected) uiColors.primary else Color.Unspecified)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (type.isRegex) {
                val regexItem = if (type == DeleteFilterType.POST_TITLE_REGEX) "글" else "댓글"
                SegmentedPick(uiColors, listOf(false to "맞는 ${regexItem}만", true to "맞지 않는 ${regexItem}만"), draftNegate, onNegateChange)
                Spacer(Modifier.height(8.dp))
            }
            // 숫자 하나가 이 시트의 전부라 크게 쓴다.
            val valueStyle = if (type.numeric) MaterialTheme.typography.headlineSmall.tabularNums.copy(fontWeight = FontWeight.Bold) else MaterialTheme.typography.bodyLarge
            TextField(
                value = draftValue,
                onValueChange = onValueChange,
                label = { Text(type.inputLabel()) },
                placeholder = { Text(type.placeholder(), style = valueStyle.copy(fontWeight = FontWeight.Normal)) },
                textStyle = valueStyle,
                singleLine = true,
                // 정규식은 자판이 글자를 고치거나 띄어 쓰면 식이 바뀐다.
                keyboardOptions = if (type.isRegex) KeyboardOptions(autoCorrectEnabled = false) else KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = error != null,
                supportingText = {
                    // 쓸 수 있는 값이면 안내 대신 이 조건으로 무엇이 지워지는지 보여 준다.
                    val option = DeleteFilterOption(type, if (type.numeric) draftValue.trimStart('0').ifEmpty { draftValue.take(1) } else draftValue, draftRecent, draftNegate)
                    val result = if (error == null && remember(option) { option.inputError() } == null) option.resultText(item) else null
                    // 한 줄이 두 줄이 돼도 시트 키가 덜 흔들리게 두 줄 자리를 둔다.
                    Box(Modifier.heightIn(min = 44.dp).padding(top = 4.dp)) {
                        // 정규식은 쓰는 법(못 쓰는 문법·AI에게 물을 글) 링크를 안내 끝에, 오류면 오류 아래 따로 둔다.
                        if (type.isRegex && (error != null || result != null)) Column {
                            // 큰 글씨에서도 완료 버튼에 안 가리게 결과보다 먼저 둔다.
                            if (error == null) com.dccleaner.app.model.regexInputNote(draftValue, draftNegate)?.let {
                                Text(it.keepWords(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = uiColors.warningText)
                            }
                            if (error != null) Text(error.keepWords(), style = MaterialTheme.typography.bodyMedium)
                            else Text(result!!.keepWords(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            if (error == null && option.leavesLongComments())
                                Text(LONG_COMMENT_NOTE.keepWords(), style = MaterialTheme.typography.bodyMedium)
                            HelpLinkLine(REGEX_HELP_LABEL, REGEX_HELP_URL, uiColors)
                        }
                        else if (type.isRegex) Text(textWithLink(regexHint(type, draftNegate), REGEX_HELP_LABEL, REGEX_HELP_URL, uiColors), style = MaterialTheme.typography.bodyMedium)
                        else if (result != null) Text(result.keepWords(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        else Column {
                            if (error != null) Text(error.keepWords(), style = MaterialTheme.typography.bodyMedium)
                            Text((if (type == DeleteFilterType.AGE_DAYS) "며칠로 할지 입력하거나 위에서 골라 주세요" else type.inputHint()).keepWords(),
                                style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
                        }
                    }
                },
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
                colors = filledFieldColors(uiColors, uiColors.card)
            )
        }
        SheetDoneBar(uiColors, onDone = onDone)
    }
    }
}

/** 둘 중 하나를 고르는 조각. 회색 홈 위에 고른 칸만 떠 있다. */
@Composable
private fun SegmentedPick(uiColors: UiColors, options: List<Pair<Boolean, String>>, picked: Boolean, onPick: (Boolean) -> Unit) {
    val groove = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f).compositeOver(uiColors.background)
    // 어두운 화면에서는 카드 색이 홈보다 어두워 고른 칸이 꺼져 보인다. 홈보다 밝게 띄운다.
    val thumb = if (uiColors.card.luminance() > 0.5f) uiColors.card else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f).compositeOver(groove)
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(groove).selectableGroup().padding(4.dp)) {
        options.forEach { (value, label) ->
            val selected = value == picked
            Box(
                Modifier.weight(1f).clip(MaterialTheme.shapes.small).background(if (selected) thumb else Color.Transparent)
                    .selectable(selected, role = Role.RadioButton) { onPick(value) }
                    .heightIn(min = 48.dp).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, maxLines = 1, style = MaterialTheme.typography.labelLarge,
                    autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = MaterialTheme.typography.labelLarge.fontSize),
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, color = if (selected) uiColors.primary else uiColors.textSecondary)
            }
        }
    }
}

/** 이름표가 안에 있는 채운 입력 칸 색. 테두리·밑줄 없이 바탕으로만 칸을 보인다. */
@Composable
internal fun filledFieldColors(uiColors: UiColors, container: Color = uiColors.surfaceVariant): TextFieldColors =
    dccleanerOutlinedTextFieldColors(uiColors.copy(surfaceVariant = container)).copy(
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
        errorContainerColor = uiColors.danger.copy(alpha = 0.08f).compositeOver(uiColors.card)
    )

/** 삭제 조건 정규식 도움말(docs/help.md의 {#regex}). */
private val REGEX_HELP_URL = helpPage("help") + "#regex"
private const val REGEX_HELP_LABEL = "정규식 도움말 ›"

private fun regexHint(type: DeleteFilterType, negate: Boolean): String {
    val item = if (type == DeleteFilterType.POST_TITLE_REGEX) "글" else "댓글"
    val base = "이 말이 ${if (negate) "안\u00A0들어간" else "들어간"} ${item}만 지워요"
    // 둘째 줄로 내려 링크가 문장 중간에서 끊기지 않게.
    return if (negate && type == DeleteFilterType.COMMENT_CONTENT_REGEX) "$base\n$LONG_COMMENT_NOTE" else base
}

/** 갤로그 목록은 긴 댓글 뒤쪽을 잘라 보여 줘서 엔진이 남긴다(jvmMain COMMENT_MAY_BE_CUT_LENGTH와 같은 값). */
internal const val LONG_COMMENT_NOTE = "180자 이상인 긴 댓글은 남겨요"

/** 이 정규식이 글 끝을 보는지(뒤가 잘린 긴 댓글은 판정할 수 없다). 엔진과 같은 함수를 쓴다. */
internal expect fun regexLooksAtEnd(regex: String): Boolean

internal fun DeleteFilterOption.leavesLongComments(): Boolean =
    type == DeleteFilterType.COMMENT_CONTENT_REGEX && (negate || regexLooksAtEnd(value))

private fun DeleteFilterType.icon(): ImageVector = when (this) {
    DeleteFilterType.RECOMMEND -> Icons.Default.ThumbUp
    DeleteFilterType.COMMENT_COUNT -> Icons.AutoMirrored.Filled.Chat
    DeleteFilterType.VIEW_COUNT -> Icons.Default.Visibility
    DeleteFilterType.POST_TITLE_REGEX, DeleteFilterType.COMMENT_CONTENT_REGEX -> Icons.Default.Search
    DeleteFilterType.AGE_DAYS -> Icons.Default.DateRange
}

/** 조건 줄에 보이는 값. 이 조건에 맞아 지울 쪽을 쓴다. */
internal fun DeleteFilterOption.valueText(item: String): String = when (type) {
    DeleteFilterType.RECOMMEND -> "추천 ${value}개 미만인 글"
    DeleteFilterType.COMMENT_COUNT -> "댓글 ${value}개 미만인 글"
    DeleteFilterType.VIEW_COUNT -> "조회 ${value}회 미만인 글"
    // 방향을 앞에 두고 정규식을 다음 줄에 둔다. 식이 길어도 "맞지 않는"이 먼저 보이게.
    DeleteFilterType.POST_TITLE_REGEX, DeleteFilterType.COMMENT_CONTENT_REGEX -> {
        val field = if (type == DeleteFilterType.POST_TITLE_REGEX) "제목" else "내용"
        if (com.dccleaner.app.model.isPlainWord(value)) "${com.dccleaner.app.model.regexPhrase(field, value, negate)} $item"
        else "${field}이 정규식과 ${if (negate) "맞지 않는" else "맞는"} $item\n$value"
    }
    DeleteFilterType.AGE_DAYS -> "${agePhrase(this, joined = false)}\u00A0$item"
}

/** 이 조건 하나로 무엇이 지워지는지. */
private fun DeleteFilterOption.resultText(item: String): String? = when (type) {
    DeleteFilterType.RECOMMEND -> "추천 ${value}개 미만인 글만 지워요"
    DeleteFilterType.COMMENT_COUNT -> "댓글 ${value}개 미만인 글만 지워요"
    DeleteFilterType.VIEW_COUNT -> "조회 ${value}회 미만인 글만 지워요"
    DeleteFilterType.AGE_DAYS -> dateConditionText(value, recentOnly, item)
    DeleteFilterType.POST_TITLE_REGEX -> postDeleteConditionSummary(listOf(this))?.withoutLongRegex(listOf(this))
    DeleteFilterType.COMMENT_CONTENT_REGEX -> commentDeleteConditionSummary(listOf(this), false, false)?.withoutLongRegex(listOf(this))
}

/** 요약 문장에서 긴 정규식은 통째로 뺀다("제목이 정규식과 맞는 글만"). 앞부분만 남기면 다른 식으로 읽힌다. 전체 식은 조건 줄에 있다. */
internal fun String.withoutLongRegex(options: List<DeleteFilterOption>): String {
    val regex = options.firstOrNull { it.type.isRegex && it.value.length > 20 } ?: return this
    return replace("‘${regex.value}’ ", "")
}

/**
 * 고른 갤러리가 하나도 없을 때 "조건 없이 모두 지워요" 대신 보일 말. 골랐으면 값이 null.
 * 갤러리 카드([GallListSelectUI])가 쓰고 조건 카드가 읽는다. [DeleteTargetSheetContent] 밖에서는 없다.
 */
internal val LocalNothingPicked = compositionLocalOf<MutableState<String?>?> { null }

private fun DeleteFilterType.inputLabel(): String = when (this) {
    DeleteFilterType.RECOMMEND -> "추천 수"
    DeleteFilterType.COMMENT_COUNT -> "댓글 수"
    DeleteFilterType.VIEW_COUNT -> "조회 수"
    DeleteFilterType.POST_TITLE_REGEX, DeleteFilterType.COMMENT_CONTENT_REGEX -> "찾을 말 (정규식도 돼요)"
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
    DeleteFilterType.POST_TITLE_REGEX, DeleteFilterType.COMMENT_CONTENT_REGEX -> "예: 광고 또는 광고|홍보"
    DeleteFilterType.AGE_DAYS -> "예: 30"
}

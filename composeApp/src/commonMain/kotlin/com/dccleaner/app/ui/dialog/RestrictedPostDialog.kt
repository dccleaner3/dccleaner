package com.dccleaner.app.ui.dialog

import com.dccleaner.app.ui.theme.DialogButtons
import androidx.compose.foundation.background
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.RestrictedGallery
import kotlin.time.TimeSource
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.theme.EARLY_PRESS_MILLIS

/**
 * 삭제 제한 말머리 글을 지울지 묻는다. 답할 때까지 닫히지 않는다.
 * [onAnswer]의 두 번째 값이 true면 "다시 묻지 않기"(이번 작업의 모든 갤러리에 같은 답).
 */
@Composable
fun RestrictedPostDialog(
    uiColors: UiColors,
    gallery: RestrictedGallery,
    running: Boolean,
    /** 이 갤러리 다음에 답을 기다리는 갤러리 수. "다시 묻지 않기"가 왜 필요한지 보여 준다. */
    waitingCount: Int = 0,
    /** 끝난 작업의 말머리 글을 따로 지울 때 한 번에 지울 수 있는 1,000개가 찼다(초고속, 작업이 끝났을 때만 알린다). */
    capped: Boolean = false,
    /** 앞의 답을 보내는 중. 그동안 누른 것은 받지 않는다. */
    answering: Boolean = false,
    onAnswer: (delete: Boolean, allGalleries: Boolean) -> Unit
) {
    // 답하면 같은 창이 다음 갤러리로 바뀌고 버튼 자리는 그대로다. 두 번 누른 것이 읽지도 않은 갤러리의 답(삭제 = 차단)이 되지 않게
    // 바뀐 직후의 누름은 버린다.
    val shownAt = remember(gallery.key) { TimeSource.Monotonic.markNow() }
    val answer = { delete: Boolean, all: Boolean ->
        if (!answering && shownAt.elapsedNow().inWholeMilliseconds >= EARLY_PRESS_MILLIS) onAnswer(delete, all)
    }
    var dontAskAgain by remember(gallery.key) { mutableStateOf(false) }
    // 클릭 뒤 포커스 표시가 체크 상태처럼 보이지 않게, 누르는 동안만 배경을 진하게 하고
    // 포커스 테두리는 키보드로 왔을 때만 그린다(데스크톱은 마우스로 눌러도 입력 모드가 키보드로 남아 따로 기억한다).
    val rowInteraction = remember { MutableInteractionSource() }
    val rowPressed by rowInteraction.collectIsPressedAsState()
    val rowFocused by rowInteraction.collectIsFocusedAsState()
    var rowPointerUsed by remember { mutableStateOf(false) }
    LaunchedEffect(rowFocused) { if (!rowFocused) rowPointerUsed = false }
    val keyboardFocus = rowFocused && !rowPointerUsed && LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val count = formatNumber(gallery.postNumbers.size.toLong())
    AlertDialog(
        onDismissRequest = {},
        title = { Text("삭제 제한 말머리 글을 삭제할까요?".keepWords()) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(gallery.name.keepWords()) }
                        append(
                            " 갤러리에서 삭제 제한 말머리 글 ${count}개를 건너뛰었어요.".keepWords()
                        )
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    "삭제하면 이 갤러리에서 차단돼요.".keepWords(),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = uiColors.warningText
                )
                // 끝난 작업의 글만 따로 지울 때 1,000개 한도가 찼으면(초고속) 나머지가 말없이 남지 않게 알린다.
                // 도는 중에 답하면 그 갤러리 글은 한도 없이 다 지워지므로 이때는 알리지 않는다.
                val note = when {
                    running -> null
                    capped -> "1,000개까지만 지울 수 있어요. 나머지는 다시 시작할 때 물어봐요."
                    else -> "작업은 끝났어요. 삭제하면 이 ${count}개만 따로 지워요."
                }
                if (note != null) Text(
                    note.keepWords(),
                    style = MaterialTheme.typography.bodySmall,
                    color = uiColors.textSecondary
                )
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (rowPressed) uiColors.outline else uiColors.surfaceVariant)
                        .border(2.dp, if (keyboardFocus) uiColors.primary else Color.Transparent, RoundedCornerShape(12.dp))
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) rowPointerUsed = true
                                }
                            }
                        }
                        .toggleable(
                        value = dontAskAgain,
                        interactionSource = rowInteraction,
                        indication = null,
                        role = Role.Checkbox,
                        onValueChange = { dontAskAgain = it }
                    ).heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = dontAskAgain,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(checkedColor = uiColors.warningText, checkmarkColor = uiColors.card)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("다시 묻지 않기", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text(
                            (if (waitingCount > 0) "기다리는 갤러리 ${waitingCount}개를 포함해 이번 작업의 모든 갤러리에 적용해요"
                            else "이번 작업의 모든 갤러리에 적용해요").keepWords(),
                            style = MaterialTheme.typography.bodySmall,
                            color = uiColors.textSecondary
                        )
                    }
                }
            }
        },
        confirmButton = {
            DialogButtons(if (dontAskAgain) "모두 삭제" else "삭제", { answer(true, dontAskAgain) },
                if (dontAskAgain) "모두 건너뛰기" else "건너뛰기", { answer(false, dontAskAgain) }, danger = true,
                longest = "모두 삭제모두 건너뛰기".length)
        }
    )
}


/** 한국어 어절 중간에서 줄이 바뀌지 않게 글자 사이에 WORD JOINER를 넣는다(CSS keep-all과 같은 효과). */
fun String.keepWords(): String = buildString {
    val text = this@keepWords
    text.forEachIndexed { i, c ->
        val before = text.getOrNull(i - 1)
        // 이모지 하나를 이루는 글자 사이에 넣으면 깨져 보인다.
        if (before != null && before != ' ' && c != ' ' && !before.isHighSurrogate() && before != '\u200D' && c != '\u200D' && c != '\uFE0F' && c != '\u20E3' &&
            !(before.isLowSurrogate() && c.isHighSurrogate())) append('\u2060')
        append(c)
    }
}

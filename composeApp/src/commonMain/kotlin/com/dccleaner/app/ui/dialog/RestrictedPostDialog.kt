package com.dccleaner.app.ui.dialog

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
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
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
import com.dccleaner.app.model.UiColors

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
    onAnswer: (delete: Boolean, allGalleries: Boolean) -> Unit
) {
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
        icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = uiColors.warningText) },
        title = {
            Text(
                "삭제 제한 말머리 글을 삭제할까요?".keepWords(),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        },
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
                Text(
                    (if (running) "답하기 전에도 다른 글은 계속 지워요." else "작업은 끝났어요. 삭제하면 이 ${count}개만 따로 지워요.").keepWords(),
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
            Button(
                onClick = { onAnswer(true, dontAskAgain) },
                colors = ButtonDefaults.buttonColors(containerColor = uiColors.warning, contentColor = uiColors.onWarning),
                shape = RoundedCornerShape(8.dp)
            ) { Text(if (dontAskAgain) "모두 삭제" else "삭제") }
        },
        dismissButton = {
            Button(
                onClick = { onAnswer(false, dontAskAgain) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                shape = RoundedCornerShape(8.dp)
            ) { Text(if (dontAskAgain) "모두 건너뛰기" else "건너뛰기") }
        },
        containerColor = uiColors.card,
        shape = RoundedCornerShape(16.dp)
    )
}

/** 한국어 어절 중간에서 줄이 바뀌지 않게 글자 사이에 WORD JOINER를 넣는다(CSS keep-all과 같은 효과). */
internal fun String.keepWords(): String = split(' ').joinToString(" ") { it.toList().joinToString("\u2060") }

package com.dccleaner.app.ui.card

import com.dccleaner.app.text.grouped

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import com.dccleaner.app.ui.theme.tabularNums
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.GuestbookResultSummary
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.dialog.guestbookFailReasonLines

@Composable
fun GuestbookProgressCard(
    uiColors: UiColors,
    isSending: Boolean,
    progressDone: Int,
    progressTotal: Int,
    successCount: Int,
    failCount: Int,
    onClose: () -> Unit,
    /** 그만 보내기. 보내던 요청까지만 마치고 멈춘다. */
    onStop: () -> Unit = {},
    /** 그만둔 뒤 보내지 않은 사람(연달아 실패해 멈췄으면 실패한 사람도)만 받는 사람 칸에 남긴다. 보낸 명단을 모르면 null(버튼 없음). */
    onKeepUnsent: (() -> Unit)? = null,
    /** 끝난 뒤 다시 보낼 만한 실패 식별코드(막아 둔 사람 뺌). 다시 보내기·복사에 쓴다. */
    failedIds: List<String> = emptyList(),
    /** 실패한 사람만 받는 사람 칸에 넣는다. null이면 버튼 없음. */
    onRetryFailed: (() -> Unit)? = null,
    /** 실패 이유 → 사람 수. */
    failReasons: Map<String, Int> = emptyMap(),
    /** 연달아 실패해 스스로 멈췄으면 그 이유. */
    autoStopReason: String? = null,
    /** [onKeepUnsent]가 받는 사람 칸에 남길 명단. 연달아 실패해 멈췄으면 이것을 복사한다. */
    keepIds: List<String>? = null
) {
    val clipboard = LocalClipboardManager.current
    val copyIds = guestbookCopyIds(failedIds, keepIds, autoStopped = autoStopReason != null)
    var copied by remember(copyIds) { mutableStateOf(false) }
    // 그만 보내기를 누른 뒤 지금 요청이 끝날 때까지. 창을 닫았다 열면 잊지만 곧 끝나 문제없다.
    var stopping by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    val stopped = !isSending && progressDone < progressTotal
    val progress = if (progressTotal > 0) {
        progressDone.toFloat() / progressTotal.toFloat()
    } else {
        0f
    }

    TaskProgressCard(
        title = when {
            isSending && stopping -> "중단하는 중이에요"
            isSending -> "보내는 중"
            autoStopReason != null -> "보내기를 멈췄어요"
            stopped -> "보내기를 중단했어요"
            failCount == 0 -> "모두 보냈어요"
            else -> "${grouped((successCount).toLong())}명에게 보냈어요"
        }.keepWords(),
        icon = Icons.AutoMirrored.Filled.Send,
        iconTint = uiColors.primary,
        primaryColor = uiColors.primary,
        backgroundColor = uiColors.surfaceVariant,
        cardColor = uiColors.card,
        outlineColor = uiColors.outline,
        logTitle = "상세",
        logs = emptyList(),
        // 보내는 중에도 닫을 수 있다(닫아도 계속 보낸다).
        canClose = true,
        onClose = onClose,
        progressContent = {
            Column {
                Text(
                    "${grouped((progressDone).toLong())} / ${grouped((progressTotal).toLong())}명",
                    // 보내는 동안 늘어나는 숫자 폭을 고르게(삭제 진행 숫자와 같게).
                    style = MaterialTheme.typography.titleMedium.tabularNums,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = uiColors.primary
                )
                Spacer(Modifier.height(10.dp))
                GuestbookResultSummary(uiColors, successCount, failCount)
                // 실패의 내역: 숫자를 앞에 두어 자리를 맞추고, 디시 문구가 길면 한 줄에서 줄인다.
                val reasonLines = guestbookFailReasonLines(failReasons)
                if (reasonLines.isNotEmpty()) Column(Modifier.padding(start = 10.dp, top = 6.dp)) {
                    reasonLines.forEach { (reason, count) ->
                        Text(
                            "${grouped((count).toLong())}명 · $reason",
                            style = MaterialTheme.typography.bodySmall,
                            color = uiColors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
                if (stopped) Text(
                    (if (autoStopReason != null) "연달아 실패해 남은 ${grouped((progressTotal - progressDone).toLong())}명에게는 안 보냈어요"
                    else "남은 ${grouped((progressTotal - progressDone).toLong())}명에게는 보내지 않았어요").keepWordsTail(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = uiColors.textSecondary,
                    modifier = Modifier.padding(top = if (reasonLines.isEmpty()) 4.dp else 6.dp)
                )
                if (autoStopReason != null && !isSending) Text(
                    "로그인과 인터넷 연결을 확인해 주세요".keepWordsTail(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = uiColors.danger,
                    modifier = Modifier.padding(top = 10.dp)
                )
                if (isSending) Text(
                    "닫아도 계속 보내요",
                    style = MaterialTheme.typography.bodySmall,
                    color = uiColors.textSecondary,
                    modifier = Modifier.padding(top = 12.dp)
                )
                // 사파리판은 페이지가 보내므로 삭제 진행 카드와 같은 주황 경고를 한 줄 더 둔다.
                val stopWarning = com.dccleaner.app.ui.screen.LocalScreenFeatures.current.keepOpenWarning
                if (isSending && stopWarning != null) Text(
                    stopWarning.keepWords(),
                    style = MaterialTheme.typography.bodySmall,
                    color = uiColors.warningText,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        },
        // 닫기는 삭제 진행 창처럼 오른쪽 위 X 하나로 둔다. 보내는 중에는 보내기 중단만, 끝나면 확인.
        actionContent = {
            if (isSending) OutlinedButton(
                onClick = { confirmStop = true },
                enabled = !stopping,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(if (stopping) "중단하는 중" else "보내기 중단", color = if (stopping) uiColors.textSecondary else uiColors.danger)
            } else {
                // 실패한 사람만 다시 보내거나, 목록을 복사해 따로 확인한다(받는 사람 칸에는 넣기만 하고 보내기는 직접 누른다).
                // 연달아 실패해 멈췄으면 실패한 사람만 다시 보내지 않고 아래 "못 보낸 N명 받는 사람에 넣기"로 모은다(사용자 2026-12-15).
                if (failedIds.isNotEmpty() && onRetryFailed != null && autoStopReason == null) OutlinedButton(
                    onClick = onRetryFailed,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(min = 52.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(if (failCount > failedIds.size) "막아 둔 사람 빼고 ${grouped((failedIds.size).toLong())}명 다시 보내기" else "실패한 ${grouped((failedIds.size).toLong())}명 다시 보내기", textAlign = TextAlign.Center, color = uiColors.primary)
                }
                if (copyIds.isNotEmpty()) TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(copyIds.joinToString("\n")))
                        copied = true
                    },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Text(if (copied) "다시 보낼 목록을 복사했어요" else "다시 보낼 목록 복사", color = uiColors.primary)
                }
                // 그만둔 뒤 명단을 안 보낸 사람만으로 줄여 이어 보내게 한다(보낸 기록이 못 적힌 경우에도 또 가지 않게).
                if (stopped && onKeepUnsent != null) OutlinedButton(
                    onClick = onKeepUnsent,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).heightIn(min = 52.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    // 연달아 실패해 멈췄으면 실패한 사람도 남긴다([com.dccleaner.app.ui.screen.guestbookKeepIds]).
                    val keptFailed = if (autoStopReason != null) failedIds.size else 0
                    Text("${if (keptFailed > 0) "못 보낸" else "남은"} ${grouped((progressTotal - progressDone + keptFailed).toLong())}명 받는 사람에 넣기",
                        textAlign = TextAlign.Center, color = uiColors.primary)
                }
                Button(
                    onClick = onClose,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = uiColors.primary),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("확인", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    )

    if (confirmStop && isSending) AlertDialog(
        onDismissRequest = { confirmStop = false },
        containerColor = uiColors.card,
        shape = RoundedCornerShape(16.dp),
        title = { Text("보내기를 중단할까요?") },
        text = { Text("이미 보낸 방명록은 그대로예요") },
        confirmButton = {
            TextButton(onClick = {
                confirmStop = false
                stopping = true
                onStop()
            }) { Text("보내기 중단", color = uiColors.danger) }
        },
        dismissButton = {
            TextButton(onClick = { confirmStop = false }) { Text("계속 보내기", color = uiColors.primary) }
        }
    )
}

/** 낱말 안에서 줄을 바꾸지 않고, 마지막 두 낱말도 붙여 끝말("보냈어요"·"주세요")이 혼자 다음 줄로 떨어지지 않게 한다. */
private fun String.keepWordsTail(): String = keepWords().let { s ->
    val i = s.lastIndexOf(' ')
    if (i < 0) s else s.substring(0, i) + '\u00A0' + s.substring(i + 1)
}

/**
 * "다시 보낼 목록 복사"의 명단. 연달아 실패해 멈췄으면([autoStopped]) "못 보낸 N명 받는 사람에 넣기"와 같은 [keepIds]
 * (안 보낸 사람 + 실패한 사람, 막아 둔 사람 뺌), 명단을 잊었거나 직접 그만뒀거나 끝까지 보냈으면 실패한 사람.
 */
internal fun guestbookCopyIds(failedIds: List<String>, keepIds: List<String>?, autoStopped: Boolean): List<String> =
    if (autoStopped && keepIds != null) keepIds else failedIds

package com.dccleaner.app.ui.card

import com.dccleaner.app.runtime.guestbookOffline
import com.dccleaner.app.runtime.reloggingIn
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import com.dccleaner.app.text.grouped

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.runtime.GuestbookExecutionRunner
import com.dccleaner.app.ui.theme.DialogButtons
import com.dccleaner.app.ui.dialog.GuestbookResultSummary
import com.dccleaner.app.ui.dialog.guestbookFailReasonLines
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.theme.PrimaryButton
import com.dccleaner.app.ui.theme.ProgressBar
import com.dccleaner.app.ui.theme.ProgressPercentStyle
import com.dccleaner.app.ui.theme.SoftButton
import com.dccleaner.app.ui.theme.tabularNums
import com.dccleaner.app.util.trySetText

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
    /** 그만둔 뒤 보내지 않은 사람(스스로 멈췄으면 실패한 사람도)만 받는 사람 칸에 남긴다. 보낸 명단을 모르면 null(버튼 없음). */
    onKeepUnsent: (() -> Unit)? = null,
    /** 끝난 뒤 다시 보낼 만한 실패 식별코드(막아 둔 사람 뺌). 다시 보내기·복사에 쓴다. */
    failedIds: List<String> = emptyList(),
    /** 실패한 사람만 받는 사람 칸에 넣는다. null이면 버튼 없음. */
    onRetryFailed: (() -> Unit)? = null,
    /** 실패 이유 → 사람 수. */
    failReasons: Map<String, Int> = emptyMap(),
    /** 스스로 멈췄으면 그 이유. */
    autoStopReason: String? = null,
    /** [onKeepUnsent]가 받는 사람 칸에 남길 명단. 스스로 멈췄으면 이것을 복사한다. */
    keepIds: List<String>? = null,
    /** 갤로그가 막혀 기다리는 중이면 남은 분. */
    gallogBlockedMinutes: Int? = gallogBlockedMinutes()
) {
    val clipboard = LocalClipboardManager.current
    val copyIds = guestbookCopyIds(failedIds, keepIds, autoStopped = autoStopReason != null)
    var copied by remember(copyIds) { mutableStateOf(false) }
    var copyFailed by remember(copyIds) { mutableStateOf(false) }
    // 그만 보내기를 누른 뒤 지금 요청이 끝날 때까지. 창을 닫았다 열면 잊지만 곧 끝나 문제없다.
    var stopping by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    val stopped = !isSending && progressDone < progressTotal
    // 끝까지 보냈으면 성공·실패 숫자가 전체라 "N / N명"과 꽉 찬 막대를 또 두지 않는다.
    val finished = !isSending && !stopped

    val largeText = LocalDensity.current.fontScale > 1.15f
    // 큰 글씨에서는 "/ 3,000명"이 같은 줄에 남게 줄인다.
    val bigNumber = if (largeText) ProgressPercentStyle.copy(fontSize = 30.sp, lineHeight = 36.sp) else ProgressPercentStyle
    // 못 보낸 사람에게 할 일 가운데 가장 중요한 것 하나를 "확인"과 같이 아래에 고정한다(채운 단추는 이것 하나, "확인"은 옅은 바탕): 남은 사람 이어 보내기, 없으면 실패한 사람 다시 보내기.
    // 그만둔 뒤 명단을 안 보낸 사람만으로 줄여 이어 보내게 한다(보낸 기록이 못 적힌 경우에도 또 가지 않게).
    // 스스로 멈췄으면 실패한 사람도 남긴다([com.dccleaner.app.ui.screen.guestbookKeepIds]).
    val keptFailed = if (autoStopReason != null) failedIds.size else 0
    val keep = onKeepUnsent?.takeIf { stopped }?.let {
        "${if (keptFailed > 0) "못 보낸" else "남은"} ${grouped((progressTotal - progressDone + keptFailed).toLong())}명 받는 사람에 넣기" to it
    }
    // 실패한 사람만 받는 사람 칸에 넣는다(보내기는 직접 누른다).
    // 스스로 멈췄으면 실패한 사람만 다시 보내지 않고 "못 보낸 N명 받는 사람에 넣기"로 모은다(사용자 2026-12-15).
    val retry = onRetryFailed?.takeIf { !isSending && failedIds.isNotEmpty() && autoStopReason == null }?.let {
        "다시 보낼 ${grouped((failedIds.size).toLong())}명 받는 사람에 넣기" to it
    }
    val mainAction = keep ?: retry

    TaskProgressCard(
        uiColors = uiColors,
        centered = finished && failCount == 0,
        title = when {
            isSending && stopping -> "중단하는 중이에요"
            isSending -> "보내는 중"
            autoStopReason != null -> "보내기를 멈췄어요"
            stopped -> "보내기를 중단했어요"
            failCount == 0 -> "모두 보냈어요"
            successCount == 0 -> "보내지 못했어요"
            else -> "${grouped((successCount).toLong())}명에게 보냈어요"
        }.keepWords(),
        // 보내는 중에도 닫을 수 있다(닫아도 계속 보낸다).
        onClose = onClose,
        progressContent = {
            if (finished && failCount == 0) {
                // 끝났다는 것을 충전 완료 창처럼 그림과 숫자 하나로 말한다.
                Column(Modifier.fillMaxWidth().padding(vertical = 16.dp).semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = uiColors.success, modifier = Modifier.size(64.dp))
                    Spacer(Modifier.height(16.dp))
                    Text("성공", style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
                    Text("${grouped(successCount.toLong())}명", style = bigNumber)
                    Text("실패 ${grouped(failCount.toLong())}명", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
                }
                return@TaskProgressCard
            }
            val offline by guestbookOffline.collectAsState()
            val relogin by reloggingIn.collectAsState()
            // 막힘 안내는 삭제 진행 카드처럼 맨 위에 점과 함께 둔다.
            val blockNote = when {
                isSending && !stopping -> gallogBlockedMinutes?.let { "디시가 갤로그를 잠시 막았어요\n약 ${it}분 뒤 이어서 보내요" }
                !isSending && autoStopReason == GuestbookExecutionRunner.GALLOG_BLOCKED_REASON -> "디시가 오래 막고 있어요\n한참 뒤에 다시 보내 주세요"
                else -> null
            }
            if (blockNote != null) Row(Modifier.padding(bottom = 16.dp)) {
                Box(Modifier.padding(top = 7.dp).size(8.dp).background(if (isSending) uiColors.warning else uiColors.danger, CircleShape))
                Spacer(Modifier.width(10.dp))
                Text(blockNote.keepWords(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                    color = if (isSending) uiColors.warningText else uiColors.danger)
            }
            if (!finished) {
                // 보내는 동안 늘어나는 숫자 폭을 고르게(삭제 진행 숫자와 같게). 자리가 모자라면 전체 인원이 아랫줄로 내려간다.
                FlowRow(itemVerticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.semantics(mergeDescendants = true) {}) {
                    Text(grouped((progressDone).toLong()), style = bigNumber.tabularNums)
                    Text("/ ${grouped((progressTotal).toLong())}명", style = MaterialTheme.typography.titleMedium.tabularNums,
                        color = uiColors.textSecondary, modifier = Modifier.padding(bottom = 8.dp))
                }
                Spacer(Modifier.height(8.dp))
                ProgressBar(if (progressTotal > 0) progressDone.toFloat() / progressTotal.toFloat() else 0f, uiColors.primary)
                Spacer(Modifier.height(20.dp))
            }
            GuestbookResultSummary(uiColors, successCount, failCount)
            // 실패의 내역: 왜 실패했는지 왼쪽, 인원은 오른쪽 끝에 맞춘다.
            val reasonLines = guestbookFailReasonLines(failReasons)
            if (reasonLines.isNotEmpty()) Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                reasonLines.forEach { (reason, count) ->
                    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
                        Text(reason.keepWords(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                        Spacer(Modifier.width(12.dp))
                        Text("${grouped((count).toLong())}명", style = MaterialTheme.typography.bodySmall.tabularNums, color = uiColors.textSecondary)
                    }
                }
            }
            if (stopped) Text(
                (if (autoStopReason == GuestbookExecutionRunner.GALLOG_BLOCKED_REASON) "남은 ${grouped((progressTotal - progressDone).toLong())}명에게는 안 보냈어요"
                else if (autoStopReason == GuestbookExecutionRunner.NO_ANSWER_REASON) "디시에 연결되지 않아 ${grouped((progressTotal - progressDone + keptFailed).toLong())}명에게 못 보냈어요"
                else if (autoStopReason != null) "로그인이 풀려 ${grouped((progressTotal - progressDone + keptFailed).toLong())}명에게 못 보냈어요"
                else "남은 ${grouped((progressTotal - progressDone).toLong())}명에게는 보내지 않았어요").keepWordsTail(),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 20.dp)
            )
            if (finished && successCount == 0 && failedIds.isNotEmpty()) Text("잠시 뒤에 다시 보내 주세요".keepWordsTail(),
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 20.dp))
            if (autoStopReason != null && !isSending && blockNote == null) Text(
                (if (autoStopReason == GuestbookExecutionRunner.NO_ANSWER_REASON) "인터넷 연결을 확인해 주세요" else "다시 로그인한 뒤 보내 주세요").keepWordsTail(),
                style = MaterialTheme.typography.bodyMedium,
                color = uiColors.danger,
                modifier = Modifier.padding(top = 4.dp)
            )
            // 끊김은 금방 이어지기도 해서 위 숫자가 밀리지 않게 이 줄만 바꾼다.
            val waiting = (offline || relogin) && !stopping && blockNote == null
            if (isSending) Text(
                if (waiting && relogin) "로그인이 풀려 다시 로그인하는 중" else if (waiting) "디시에 연결되면 이어서 보내요" else "닫아도 계속 보내요",
                style = MaterialTheme.typography.bodySmall,
                color = if (waiting) uiColors.warningText else uiColors.textSecondary,
                modifier = Modifier.padding(top = 20.dp)
            )
            // 사파리판은 페이지가 보내므로 삭제 진행 카드와 같은 주황 경고를 한 줄 더 둔다.
            val stopWarning = com.dccleaner.app.ui.screen.LocalScreenFeatures.current.keepOpenWarning
            if (isSending && stopWarning != null) Text(
                stopWarning.keepWords(),
                style = MaterialTheme.typography.bodySmall,
                color = uiColors.warningText,
                modifier = Modifier.padding(top = 4.dp)
            )
            if (!isSending) {
                if (keep != null && retry != null) {
                    Spacer(Modifier.height(16.dp))
                    SoftButton(retry.first, retry.second, Modifier.fillMaxWidth(), compact = true, color = uiColors.primary)
                }
                // 목록을 복사해 따로 확인한다.
                if (copyIds.isNotEmpty()) TextButton(
                    onClick = {
                        copied = clipboard.trySetText(copyIds.joinToString("\n"))
                        copyFailed = !copied
                    },
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                ) {
                    Text(when {
                        copied -> "다시 보낼 목록을 복사했어요"
                        copyFailed -> "목록이 너무 길어 복사하지 못했어요"
                        else -> "다시 보낼 목록 복사"
                    }.keepWords(), color = if (copyFailed) uiColors.warningText else uiColors.primary, textAlign = TextAlign.Center)
                }
            }
        },
        // 닫기는 삭제 진행 창처럼 오른쪽 위 X 하나로 둔다. 보내는 중에는 보내기 중단만, 끝나면 확인(과 이어서 할 일 하나).
        actionContent = {
            if (isSending) SoftButton(if (stopping) "중단하는 중" else "보내기 중단", { confirmStop = true }, Modifier.fillMaxWidth(),
                enabled = !stopping, color = uiColors.danger)
            else if (mainAction == null) PrimaryButton("확인", onClose, Modifier.fillMaxWidth())
            else if (largeText) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryButton(mainAction.first, mainAction.second, Modifier.fillMaxWidth(), tight = true)
                SoftButton("확인", onClose, Modifier.fillMaxWidth())
            } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("확인", onClose, tight = true)
                PrimaryButton(mainAction.first, mainAction.second, Modifier.weight(1f), tight = true)
            }
        }
    )

    if (confirmStop && isSending) AlertDialog(
        onDismissRequest = { confirmStop = false },
        containerColor = uiColors.card,
        shape = MaterialTheme.shapes.large,
        title = { Text("보내기를 중단할까요?".keepWords(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
        text = { Text("이미 보낸 방명록은 그대로예요".keepWords(), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            DialogButtons("보내기 중단", {
                confirmStop = false
                stopping = true
                onStop()
            }, "계속 보내기", { confirmStop = false }, danger = true)
        }
    )
}

/** 낱말 안에서 줄을 바꾸지 않고, 마지막 두 낱말도 붙여 끝말("보냈어요"·"주세요")이 혼자 다음 줄로 떨어지지 않게 한다. */
private fun String.keepWordsTail(): String = keepWords().let { s ->
    val i = s.lastIndexOf(' ')
    if (i < 0) s else s.substring(0, i) + '\u00A0' + s.substring(i + 1)
}

/**
 * "다시 보낼 목록 복사"의 명단. 스스로 멈췄으면([autoStopped]) "못 보낸 N명 받는 사람에 넣기"와 같은 [keepIds]
 * (안 보낸 사람 + 실패한 사람, 막아 둔 사람 뺌), 명단을 잊었거나 직접 그만뒀거나 끝까지 보냈으면 실패한 사람.
 */
internal fun guestbookCopyIds(failedIds: List<String>, keepIds: List<String>?, autoStopped: Boolean): List<String> =
    if (autoStopped && keepIds != null) keepIds else failedIds

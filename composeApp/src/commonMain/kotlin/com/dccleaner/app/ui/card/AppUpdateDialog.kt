package com.dccleaner.app.ui.card

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.dccleaner.app.model.AppUpdateState
import com.dccleaner.app.ui.dialog.keepWords

/** 앱 안 업데이트 창. 받는 중·(닫을 수 없는) 설치 중에는 바깥을 눌러도 닫히지 않는다. */
@Composable
fun AppUpdateDialog(
    state: AppUpdateState,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onOpenReleasePage: () -> Unit,
    /** 맥에서 직접 바꾸라고 안내할 때 "앱 끄기". */
    onQuitApp: () -> Unit = {}
) {
    if (state == AppUpdateState.Idle) return
    val locked = state is AppUpdateState.Downloading || (state is AppUpdateState.Installing && !state.canHide)
    AlertDialog(
        onDismissRequest = { if (!locked) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = !locked, dismissOnClickOutside = !locked),
        title = { Text(appUpdateTitle(state).keepWords()) },
        text = { AppUpdateBody(state) },
        confirmButton = {
            when (state) {
                is AppUpdateState.Failed -> TextButton(onClick = onRetry) { Text("다시 시도") }
                is AppUpdateState.Waiting -> if (state.canRetry) {
                    TextButton(onClick = onRetry) { Text("다시 시도") }
                } else if (state.offersQuit) {
                    TextButton(onClick = onQuitApp) { Text("앱 끄기") }
                } else {
                    TextButton(onClick = onDismiss) { Text("확인") }
                }
                is AppUpdateState.Notice -> TextButton(onClick = onDismiss) { Text("확인") }
                is AppUpdateState.Installing -> if (state.canHide) TextButton(onClick = onDismiss) { Text("닫기") }
                else -> Unit
            }
        },
        dismissButton = {
            when (state) {
                is AppUpdateState.Downloading -> TextButton(onClick = onCancel) { Text("취소") }
                is AppUpdateState.Failed -> TextButton(onClick = { onDismiss(); onOpenReleasePage() }) { Text("직접 받기") }
                is AppUpdateState.Waiting -> if (state.canRetry || state.offersQuit) TextButton(onClick = onDismiss) { Text("닫기") }
                else -> Unit
            }
        }
    )
}

internal fun appUpdateTitle(state: AppUpdateState): String = when (state) {
    is AppUpdateState.Downloading -> "새 버전 받는 중"
    is AppUpdateState.Installing -> "업데이트 설치 중"
    is AppUpdateState.Waiting -> state.title
    is AppUpdateState.Notice -> state.title
    is AppUpdateState.Failed -> "업데이트하지 못했어요"
    AppUpdateState.Idle -> ""
}

/** 문장마다 줄을 바꾸고, 어절 중간에서는 끊지 않는다. */
private fun String.forDialog(): String =
    split(Regex("(?<=[.!?])\\s+")).joinToString("\n") { it.keepWords() }

@Composable
internal fun AppUpdateBody(state: AppUpdateState) {
    val bodyStyle = MaterialTheme.typography.bodyMedium
    val track = MaterialTheme.colorScheme.outlineVariant
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (state) {
            is AppUpdateState.Downloading -> {
                if (state.progress < 0f) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), trackColor = track)
                } else {
                    LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth(), trackColor = track)
                }
                Text(
                    if (state.progress < 0f) "받을 준비를 하고 있어요." else "${(state.progress * 100).toInt()}% 받았어요.",
                    style = bodyStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            is AppUpdateState.Installing -> {
                LinearProgressIndicator(Modifier.fillMaxWidth(), trackColor = track)
                Text(state.message.forDialog(), style = bodyStyle)
            }
            is AppUpdateState.Waiting -> Text(state.message.forDialog(), style = bodyStyle)
            is AppUpdateState.Notice -> Text(state.message.forDialog(), style = bodyStyle)
            is AppUpdateState.Failed -> Text(state.message.forDialog(), style = bodyStyle)
            AppUpdateState.Idle -> Unit
        }
    }
}

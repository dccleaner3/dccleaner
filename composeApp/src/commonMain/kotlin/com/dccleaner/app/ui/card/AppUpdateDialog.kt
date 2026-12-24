package com.dccleaner.app.ui.card

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.dccleaner.app.model.AppUpdateState
import com.dccleaner.app.ui.theme.DialogButtons
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.theme.BusyBar
import com.dccleaner.app.ui.theme.ProgressBar
import com.dccleaner.app.ui.theme.SoftButton
import com.dccleaner.app.ui.theme.tabularNums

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
        shape = MaterialTheme.shapes.large,
        title = { Text(appUpdateTitle(state).keepWords(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
        text = { AppUpdateBody(state) },
        confirmButton = {
            when (state) {
                is AppUpdateState.Downloading -> SoftButton("취소", onCancel, Modifier.fillMaxWidth())
                is AppUpdateState.Installing -> if (state.canHide) SoftButton("닫기", onDismiss, Modifier.fillMaxWidth())
                is AppUpdateState.Failed -> DialogButtons("다시 시도", onRetry, "직접 받기", { onDismiss(); onOpenReleasePage() })
                is AppUpdateState.Waiting -> when {
                    state.offersQuit -> DialogButtons("앱 끄기", onQuitApp, "닫기", onDismiss)
                    else -> DialogButtons("확인", onDismiss, null, onDismiss)
                }
                is AppUpdateState.Notice -> DialogButtons("확인", onDismiss, null, onDismiss)
                AppUpdateState.Idle -> Unit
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
    val bar = MaterialTheme.colorScheme.primary
    val track = bar.copy(alpha = 0.14f)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (state) {
            is AppUpdateState.Downloading -> {
                if (state.progress < 0f) BusyBar(Modifier.fillMaxWidth(), color = bar, trackColor = track, height = 10.dp)
                else ProgressBar(state.progress, bar)
                Text(
                    if (state.progress < 0f) "받을 준비를 하고 있어요." else "${(state.progress * 100).toInt()}% 받았어요.",
                    style = bodyStyle.tabularNums
                )
            }
            is AppUpdateState.Installing -> {
                BusyBar(Modifier.fillMaxWidth(), color = bar, trackColor = track, height = 10.dp)
                Text(state.message.forDialog(), style = bodyStyle)
            }
            is AppUpdateState.Waiting -> Text(state.message.forDialog(), style = bodyStyle)
            is AppUpdateState.Notice -> Text(state.message.forDialog(), style = bodyStyle)
            is AppUpdateState.Failed -> Text(state.message.forDialog(), style = bodyStyle)
            AppUpdateState.Idle -> Unit
        }
    }
}

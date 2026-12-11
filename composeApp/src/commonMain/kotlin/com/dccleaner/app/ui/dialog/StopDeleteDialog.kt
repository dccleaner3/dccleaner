package com.dccleaner.app.ui.dialog

import com.dccleaner.app.model.*

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** 초고속 삭제 중지 창(ProxyCancelDialog)과 같은 모양으로 둔다. */
@Composable
fun StopDeleteDialog(
    uiColors: UiColors,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("삭제를 중단할까요?") },
        text = { Text("다시 시작하면 멈춘 곳부터 지워요.".keepWords()) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("삭제 중단", color = uiColors.danger) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("계속 지우기") } }
    )
}

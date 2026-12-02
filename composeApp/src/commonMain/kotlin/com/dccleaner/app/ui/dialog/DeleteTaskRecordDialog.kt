package com.dccleaner.app.ui.dialog

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.window.DialogProperties
import com.dccleaner.app.model.UiColors

@Composable
fun DeleteTaskRecordDialog(
    uiColors: UiColors,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    taskCount: Int = 1
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ),
        icon = {
            Icon(
                Icons.Default.Warning,
                contentDescription = null,
                tint = uiColors.danger
            )
        },
        title = { Text((if (taskCount > 1) "작업 기록 ${taskCount}개를 모두 지울까요?" else "이 작업 기록을 지울까요?").keepWords()) },
        text = { Text("이어서 할 수 없어요. 이미 지운 글은 그대로예요.".keepWords()) },
        confirmButton = {
            Button(shape = RoundedCornerShape(12.dp),
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = uiColors.danger)
            ) {
                Text(if (taskCount > 1) "모두 지우기" else "지우기")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("취소", color = uiColors.primary)
            }
        }
    )
}

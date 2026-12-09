package com.dccleaner.app.ui.dialog

import com.dccleaner.app.model.*

import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** 되돌릴 수 없는 일이라 작업 기록 지우기 창([DeleteTaskRecordDialog])과 같은 모양(경고 아이콘·빨간 버튼)으로 둔다. */
@Composable
fun DeleteAccountDialog(
    uiColors: UiColors,
    accountToDelete: SavedAccount,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = uiColors.danger) },
        title = { Text("이 계정을 목록에서 제거할까요?".keepWords()) },
        text = {
            Column {
                Text(
                    "아이디: ${accountToDelete.id}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = uiColors.primary
                )
                if (accountToDelete.nickname.isNotEmpty()) {
                    Text(
                        "닉네임: ${accountToDelete.nickname}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = uiColors.danger, contentColor = uiColors.onDanger),
                shape = RoundedCornerShape(12.dp)
            ) { Text("목록에서 제거") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소", color = uiColors.primary) } }
    )
}

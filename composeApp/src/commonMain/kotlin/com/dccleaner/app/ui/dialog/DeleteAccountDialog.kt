package com.dccleaner.app.ui.dialog

import com.dccleaner.app.ui.theme.DialogButtons
import com.dccleaner.app.model.*

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight

/** 되돌릴 수 없는 일이라 경고 아이콘·빨간 버튼으로 둔다. */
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
        confirmButton = { DialogButtons("목록에서 제거", onConfirm, "취소", onDismiss, danger = true) }
    )
}

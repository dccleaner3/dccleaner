package com.dccleaner.app.ui.dialog

import com.dccleaner.app.model.*

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

@Composable
fun ErrorDialog(
    uiColors: UiColors,
    title: String,
    errorMessage: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(errorMessage.keepWords()) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("확인", color = uiColors.primary) } }
    )
}

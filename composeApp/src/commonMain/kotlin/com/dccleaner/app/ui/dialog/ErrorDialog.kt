package com.dccleaner.app.ui.dialog

import com.dccleaner.app.ui.theme.DialogButtons
import com.dccleaner.app.model.*

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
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
        confirmButton = { DialogButtons("확인", onDismiss) }
    )
}

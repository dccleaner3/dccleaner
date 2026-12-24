package com.dccleaner.app.ui.cleaner

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.dccleaner.app.ui.dialog.keepWords

@Composable
internal fun DeleteOptionDescription(text: String, color: Color) {
    Text(text.keepWords(), style = MaterialTheme.typography.bodySmall, color = color)
}

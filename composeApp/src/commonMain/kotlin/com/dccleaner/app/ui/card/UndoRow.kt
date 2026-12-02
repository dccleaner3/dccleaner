package com.dccleaner.app.ui.card

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import kotlinx.coroutines.delay

/** 되돌릴 수 있는 시간. */
const val UNDO_MILLIS = 6_000L

/**
 * 한 번 눌러 바로 지운 뒤 "… · 되돌리기"를 몇 초 보이는 줄. 스낵바 자리가 닿지 않는 화면 안에 둔다.
 * [key]가 바뀌면(다시 지우면) 시간을 새로 센다.
 */
@Composable
fun UndoRow(text: String, uiColors: UiColors, key: Any, modifier: Modifier = Modifier, onTimeout: () -> Unit, onUndo: () -> Unit) {
    val timeout by rememberUpdatedState(onTimeout)
    LaunchedEffect(key) {
        delay(UNDO_MILLIS)
        timeout()
    }
    Row(
        modifier.fillMaxWidth().padding(top = 8.dp).background(uiColors.surfaceVariant, RoundedCornerShape(12.dp))
            .padding(start = 16.dp, end = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
        TextButton(onClick = onUndo) { Text("되돌리기", color = uiColors.primary, fontWeight = FontWeight.SemiBold) }
    }
}

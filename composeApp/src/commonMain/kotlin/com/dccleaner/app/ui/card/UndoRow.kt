package com.dccleaner.app.ui.card

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dccleaner.app.model.UiColors
import kotlinx.coroutines.delay

/** 되돌릴 수 있는 시간. */
const val UNDO_MILLIS = 6_000L

/**
 * 한 번 눌러 바로 지운 뒤 "… · 되돌리기"를 몇 초 보이는 줄. 스낵바 자리가 닿지 않는 화면 안에 둔다.
 * [key]가 바뀌면(다시 지우면) 시간을 새로 센다. [name]을 주면 글 앞에 따옴표로 붙이고 한 줄로 두며, 길면 이름만 줄인다(줄 높이가 늘 같다).
 */
@Composable
fun UndoRow(text: String, uiColors: UiColors, key: Any, modifier: Modifier = Modifier, name: String? = null, onTimeout: () -> Unit, onUndo: () -> Unit) {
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
        if (name == null) Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).padding(vertical = 12.dp))
        else {
            // 큰 글씨에서는 이름까지 한 줄에 못 들어가 화면에서만 뺀다. 화면 읽기는 늘 이름이 든 한 문장을 읽는다.
            val showName = LocalDensity.current.fontScale < 1.3f
            Row(Modifier.weight(1f).clearAndSetSemantics { this.text = AnnotatedString("‘$name’ $text") }) {
                if (showName) Text("‘$name", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (showName) "’ $text" else text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false,
                    autoSize = TextAutoSize.StepBased(minFontSize = 7.sp, maxFontSize = MaterialTheme.typography.bodyMedium.fontSize))
            }
        }
        TextButton(onClick = onUndo) { Text("되돌리기", color = uiColors.primary, fontWeight = FontWeight.SemiBold) }
    }
}

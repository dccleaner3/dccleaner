package com.dccleaner.app.ui.card

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.keepWords

/**
 * 클리너 탭에 "지난 삭제가 멈췄어요"를 보일지. 멈춤 표시([traceLoginId])가 지금 로그인한 계정 것이고,
 * 삭제가 돌지 않으며, 이번 실행에서 일반 삭제를 돌린 적이 없을 때만(돌렸으면 그 삭제의 결과·멈춤 화면이 대신 알린다).
 */
fun showsStoppedDeleteNotice(traceLoginId: String?, loginId: String?, deleting: Boolean, ranThisSession: Boolean): Boolean =
    !traceLoginId.isNullOrBlank() && traceLoginId.equals(loginId, ignoreCase = true) && !deleting && !ranThisSession

/** 앱이 꺼져 멈춘 일반 삭제(또는 방명록 보내기: [text]·[actionLabel])를 알리는 한 줄. 누르면 다시 시작(시작 창), ×는 닫기. */
@Composable
fun StoppedDeleteNotice(
    uiColors: UiColors,
    onRestart: () -> Unit,
    onDismiss: () -> Unit,
    text: String = "지난 삭제가 멈췄어요",
    actionLabel: String = "다시 시작 ›"
) {
    Surface(
        onClick = onRestart,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        color = uiColors.warning.copy(alpha = 0.10f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, uiColors.warning.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Info, contentDescription = null, tint = uiColors.warning, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            // 폰 폭에서도 한 줄에 들어가게 짧게('멈췄어요'가 이미 끝나지 않았다는 뜻).
            Text(text.keepWords(), Modifier.weight(1f).padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(8.dp))
            if (actionLabel.isNotEmpty()) Text(actionLabel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = uiColors.primary)
            IconButton(onClick = onDismiss) {
                Icon(Icons.Default.Close, contentDescription = "닫기", tint = uiColors.textSecondary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

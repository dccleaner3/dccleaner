package com.dccleaner.app.ui.card

import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.formatNumber

/**
 * 일반 삭제 진행 창을 닫았을 때 클리너 탭 맨 위에 두는 진행 바. 초고속 삭제의 진행 띠처럼 누르면 진행 창을 다시 연다.
 * [captcha]면 진행률 대신 캡챠를 풀고 있다고 알린다. [waitingCaptcha]면 직접 풀 캡챠를 기다리고 있다고 알린다(누르면 캡챠 화면). [finished]면 다른 탭에 있는 동안 끝난 삭제를 알리고 누르면 결과 창을 연다.
 */
@Composable
fun DeleteRunningBand(
    uiColors: UiColors,
    progress: Float,
    deletedCount: Int,
    captcha: Boolean,
    onOpen: () -> Unit,
    finished: Boolean = false,
    waitingCaptcha: Boolean = false
) {
    val percent = (progress.coerceIn(0f, 1f) * 100).toInt()
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        color = uiColors.primary.copy(alpha = 0.08f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, uiColors.primary.copy(alpha = 0.4f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 진행은 아래 막대가 보여 주므로 아이콘은 돌리지 않는다.
                Icon(if (finished) Icons.Outlined.CheckCircle else Icons.Outlined.DeleteSweep, contentDescription = null,
                    tint = uiColors.primary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    if (finished) "삭제 완료 · ${formatNumber(deletedCount.toLong())}개 지움"
                    else if (waitingCaptcha) "캡챠 해결 필요 · ${formatNumber(deletedCount.toLong())}개 지움"
                    else if (captcha) "캡챠 해결 중 · ${formatNumber(deletedCount.toLong())}개 지움"
                    else "삭제 중 $percent% · ${formatNumber(deletedCount.toLong())}개 지움",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    // 초고속 진행 띠처럼 좁은 폭에서는 잘라 내지 않고 글자를 조금 줄인다("지움"까지 보이게).
                    // 하한 11sp는 시스템 글씨를 키우면(1.3배) 너무 커서 "지움"이 잘렸다. 9sp까지 줄인다.
                    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.bodyMedium.fontSize)
                )
                Spacer(Modifier.width(8.dp))
                Text(if (finished) "결과 보기 ›" else if (waitingCaptcha) "캡챠 풀기 ›" else "진행 보기 ›", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = uiColors.primary)
            }
            if (!finished) Spacer(Modifier.height(10.dp))
            if (!finished) LinearProgressIndicator(
                progress = { progress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                color = uiColors.primary,
                trackColor = uiColors.primary.copy(alpha = 0.15f),
                drawStopIndicator = {}
            )
        }
    }
}

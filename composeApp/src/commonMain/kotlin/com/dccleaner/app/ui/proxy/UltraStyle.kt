package com.dccleaner.app.ui.proxy

import androidx.compose.ui.graphics.luminance
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.formatNumber
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.theme.tabularNums

// 앱 파랑에서 남색으로 흐르는 그라데이션(사용자 2026-11-23 "앱과 어울리게, 임팩트는 유지" → 시안 3개 채점 1등 B + 손질).
// 일반 파랑 버튼(#0066CC)보다 조금 진한 파랑에서 시작해 구분되게 한다. 흰 글자 대비는 모든 지점 5.6:1 이상.
internal val ULTRA_COLORS = listOf(Color(0xFF0A5AD6), Color(0xFF3B5BDB), Color(0xFF5B3FE0), Color(0xFF3B5BDB), Color(0xFF0A5AD6))
/** 초고속 스위치 트랙처럼 흰 손잡이를 올리는 짙은 남색. */
internal val ULTRA_STRONG = Color(0xFF4F46E5)
private val ULTRA_ACCENT_DARK = Color(0xFFA5B4FC)

/** 글자·막대·옅은 배경용 단색. 다크에서는 밝은 남색이라 어두운 카드에서도 읽힌다(예전 보라는 다크 대비 2.98:1). */
fun ultraAccent(uiColors: UiColors): Color =
    if (uiColors.background.luminance() < 0.5f) ULTRA_ACCENT_DARK else ULTRA_STRONG
private const val ULTRA_SWEEP = 600f

/** Slowly sweeping blue→indigo gradient that marks the server-side "초고속 삭제" mode. */
@Composable
fun rememberUltraBrush(): Brush {
    val offset by rememberInfiniteTransition().animateFloat(
        initialValue = 0f,
        targetValue = ULTRA_SWEEP,
        animationSpec = infiniteRepeatable(tween(3_000, easing = LinearEasing), RepeatMode.Restart)
    )
    return Brush.linearGradient(
        ULTRA_COLORS,
        start = Offset(offset - ULTRA_SWEEP, 0f),
        end = Offset(offset, 0f),
        tileMode = TileMode.Repeated
    )
}

@Composable
fun UltraButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val shape = RoundedCornerShape(12.dp)
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 52.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .background(rememberUltraBrush(), shape),
        shape = shape,
        elevation = null,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = Color.White
        )
    ) {
        Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        // 좁은 폭·큰 글씨에서 끝 글자만 다음 줄로 떨어지지 않게 한 줄에 맞춘다. 하한은 200% 글씨에서도 잘리지 않을 만큼 낮다.
        // 숫자 폭을 고르게 둔다(클리너 탭 띠의 %·개수가 바뀔 때 가운데 맞춘 글자·번개가 좌우로 흔들리거나 크기가 바뀌지 않게).
        Text(
            text,
            style = MaterialTheme.typography.titleMedium.tabularNums,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.titleMedium.fontSize)
        )
    }
}

/** 앱을 꺼 둔 사이 끝난 초고속 삭제를 클리너 탭 맨 위에 한 번 알린다. 누르면 결과 창을 연다. */
@Composable
fun FinishedProxyJobNotice(uiColors: UiColors, deletedCount: Int, onOpen: () -> Unit) {
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        color = ultraAccent(uiColors).copy(alpha = 0.08f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, ultraAccent(uiColors).copy(alpha = 0.4f)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Bolt, contentDescription = null, tint = ultraAccent(uiColors), modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("지난 초고속 삭제 · ${formatNumber(deletedCount.toLong())}개 지움".keepWords(), Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(8.dp))
            Text("결과 보기 ›", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = ultraAccent(uiColors))
        }
    }
}

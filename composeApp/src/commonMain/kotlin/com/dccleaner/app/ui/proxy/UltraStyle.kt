package com.dccleaner.app.ui.proxy

import androidx.compose.ui.graphics.luminance
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.formatNumber
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.theme.IconChip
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
    // 다른 창(진행·캡챠)에 가려져 있으면 멈춘다. 안 그러면 몇 시간짜리 삭제 내내 안 보이는 버튼을 매 프레임 다시 그린다.
    // 무늬가 ULTRA_SWEEP마다 되풀이되므로 멈춘 자리에서 이어 가면 끊겨 보이지 않는다.
    val held = remember { floatArrayOf(0f) }
    val offset = if (LocalWindowInfo.current.isWindowFocused) {
        val start = remember { held[0] }
        rememberInfiniteTransition().animateFloat(
            initialValue = start,
            targetValue = start + ULTRA_SWEEP,
            animationSpec = infiniteRepeatable(tween(3_000, easing = LinearEasing), RepeatMode.Restart)
        ).value.also { held[0] = it % ULTRA_SWEEP }
    } else held[0]
    return Brush.linearGradient(
        ULTRA_COLORS,
        start = Offset(offset - ULTRA_SWEEP, 0f),
        end = Offset(offset, 0f),
        tileMode = TileMode.Repeated
    )
}

@Composable
fun UltraButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val shape = MaterialTheme.shapes.medium
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .heightIn(min = 56.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .background(rememberUltraBrush(), shape),
        shape = shape,
        elevation = null,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = Color.White
        ),
        contentPadding = PaddingValues(horizontal = 12.dp)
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
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp),
        color = uiColors.card,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.large
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconChip(Icons.Default.Bolt, Color.White, SolidColor(ULTRA_STRONG))
            Spacer(Modifier.width(12.dp))
            // 좁은 폭에서 한 줄이 쪼개지지 않게 이름과 결과를 두 줄로 나눈다.
            // 버튼 글도 자리가 모자라면 아랫줄로 간다.
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceBetween, itemVerticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text("지난 초고속 삭제".keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                    Text("${formatNumber(deletedCount.toLong())}개 지움".keepWords(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                }
                Text("결과 보기 ›", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = ultraAccent(uiColors))
            }
        }
    }
}

package com.dccleaner.app.ui.proxy

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.platform.currentTimeMillis
import kotlinx.coroutines.delay

/** 서버 요청은 보통 이 안에 끝난다. 넘기면 막대를 0부터 다시 채운다. */
private const val REQUEST_CYCLE_MILLIS = 5_000
private const val SLOW_REQUEST_MILLIS = 10_000L
private const val FRAME_MILLIS = 16L

/**
 * 시계에 맞춰 직접 채운다. 이 막대는 장식이 아니라 남은 시간을 알려 주는 정보라서,
 * '애니메이션 줄이기'(애니메이션 배율 0)에서 즉시 끝나 버리는 animateTo 대신 snapTo로 갱신한다.
 */
private suspend fun Animatable<Float, *>.fillOver(durationMillis: Long, from: Float = 0f) {
    val start = currentTimeMillis() - (from * durationMillis).toLong()
    while (true) {
        val fraction = (currentTimeMillis() - start).toFloat() / durationMillis
        snapTo(fraction.coerceAtMost(1f))
        if (fraction >= 1f) return
        delay(FRAME_MILLIS)
    }
}

/**
 * 서버 요청 중에만 보이는 얇은 막대. 5초에 맞춰 차오르고, 응답이 없으면 0부터 반복한다.
 * 응답이 오면 끝까지 채운 뒤 사라진다. 자리를 항상 차지해 레이아웃이 흔들리지 않는다.
 */
@Composable
fun RequestProgressBar(active: Boolean, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary) {
    val progress = remember { Animatable(0f) }
    val alpha by animateFloatAsState(if (active) 1f else 0f,
        tween(if (active) 150 else 250, delayMillis = if (active) 0 else 200))
    LaunchedEffect(active) {
        if (!active) {
            progress.animateTo(1f, tween(200))
            return@LaunchedEffect
        }
        while (true) progress.fillOver(REQUEST_CYCLE_MILLIS.toLong())
    }
    ProgressTrack({ progress.value }, color,
        modifier.graphicsLayer { this.alpha = alpha }
            .semantics { if (active) progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate })
}

@Composable
private fun ProgressTrack(progress: () -> Float, color: Color, modifier: Modifier, thickness: Dp = 4.dp) {
    // 진행률은 그리기 단계에서만 읽어 매 프레임 재구성을 피한다.
    Box(modifier.fillMaxWidth().height(thickness).clip(RoundedCornerShape(thickness / 2))
        .background(color.copy(alpha = 0.15f))
        .drawBehind { drawRect(color, size = size.copy(width = size.width * progress().coerceIn(0f, 1f))) })
}


/** 초고속 삭제 시작 요청이 끝나 작업 화면으로 넘어가기 전까지 보여 준다. [stoppingLocal]이면 초고속으로 바꾸려고 일반 삭제를 끝내는 중이다. */
@Composable
fun ProxyStartingCard(uiColors: UiColors, stoppingLocal: Boolean = false) {
    val startedAt = remember { currentTimeMillis() }
    val slow by produceState(false) {
        delay((SLOW_REQUEST_MILLIS - (currentTimeMillis() - startedAt)).coerceAtLeast(0L))
        value = true
    }
    Surface(Modifier.fillMaxSize(), color = uiColors.background) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 360.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Bolt, contentDescription = null, tint = ultraAccent(uiColors), modifier = Modifier.size(44.dp))
                Spacer(Modifier.height(16.dp))
                Text(if (stoppingLocal) "일반 삭제를 멈추고 있어요" else "작업을 등록하고 있어요", style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(
                    if (stoppingLocal) "멈추면 삭제 시작 화면을 열어요.\n초고속 삭제로 다시 시작해 주세요."
                    else if (slow) "응답이 늦어지고 있어요. 요청은 한 번만 접수되니 잠시만 기다려 주세요."
                    else "보통 5초 안에 끝나요.",
                    style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
                Spacer(Modifier.height(24.dp))
                RequestProgressBar(true, color = ultraAccent(uiColors))
            }
        }
    }
}

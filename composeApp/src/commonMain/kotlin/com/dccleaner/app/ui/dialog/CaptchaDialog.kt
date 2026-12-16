package com.dccleaner.app.ui.dialog

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dccleaner.app.model.UiColors

/**
 * 일반 삭제 중 캡챠 화면. 위는 한 줄 안내와 "어떻게 지울까요" 3줄([methodPicker]), 아래는 직접 푸는 방법.
 * 갤로그에서 풀면 엔진이 같은 대상을 다시 지워 보고 화면을 닫으므로 "해결 후 재개" 버튼은 없다.
 * X·뒤로 가기는 진행 창처럼 화면만 닫는다([onClose]). 삭제는 캡챠를 기다린 채 멈춰 있고, 풀리면 저절로 이어서 지운다.
 */
@Composable
fun CaptchaDialog(
    uiColors: UiColors,
    onOpenGallog: () -> Unit,
    onClose: () -> Unit,
    onStop: () -> Unit,
    methodPicker: @Composable () -> Unit = {},
    /** 위 경고 줄 첫 말을 바꾼다(예: 2Captcha 잔액·키 문제로 직접 풀어야 할 때). */
    note: String? = null
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CaptchaDialogContent(uiColors, onOpenGallog, onClose, onStop, methodPicker, note)
    }
}

/** 캡챠 창 안쪽(화면 캡처 테스트는 이 함수를 바로 그린다). */
@Composable
internal fun CaptchaDialogContent(
    uiColors: UiColors,
    onOpenGallog: () -> Unit,
    onClose: () -> Unit,
    onStop: () -> Unit,
    methodPicker: @Composable () -> Unit,
    note: String? = null
) {
    Surface(Modifier.fillMaxSize(), color = uiColors.background) {
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("캡챠 해결 필요", modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "닫기")
                }
            }
            HorizontalDivider(color = uiColors.outline)

            val scroll = rememberScrollState()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Surface(color = uiColors.warning.copy(alpha = 0.14f), shape = RoundedCornerShape(12.dp)) {
                            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.Top) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = uiColors.warningText,
                                    modifier = Modifier.padding(top = 2.dp).size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                CaptchaWarningText(uiColors, note)
                            }
                        }
                        methodPicker()
                    }
                }
                // 창이 낮아 3줄이 아래 고정 영역에 걸리면 그 위를 흐리게 해 아래로 더 있다는 걸 보인다.
                if (scroll.canScrollForward) Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(32.dp)
                        .background(Brush.verticalGradient(listOf(uiColors.background.copy(alpha = 0f), uiColors.background)))
                )
            }

            HorizontalDivider(color = uiColors.outline)
            Column(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    // 풀면 이어진다는 말은 위 경고 줄에 있어 할 일만 쓴다.
                    val features = com.dccleaner.app.ui.screen.LocalScreenFeatures.current
                    Text(features.captchaGuide.keepWords(),
                        style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary, textAlign = TextAlign.Center)
                    Text(features.captchaWarning.keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.warningText,
                        textAlign = TextAlign.Center)
                    Button(onClick = onOpenGallog, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(12.dp)) {
                        Text(features.captchaGallogButton)
                    }
                    // 진행 창과 같은 중단 확인 창을 거친다. 큰 버튼은 갤로그 열기 하나만 둔다.
                    TextButton(onClick = onStop, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                        Text("삭제 중단", color = uiColors.danger)
                    }
                }
            }
        }
    }
}

/**
 * 위 경고 줄. 한 줄에 들어가면 "캡챠를 풀면 이어서 지워요 · 5분마다 다시 떠요", 모자라면 "·" 없이 두 줄
 * (첫 줄 굵게, 둘째 줄 같은 색 보통). 줄 중간에서 꺾여 "·"가 줄 끝에 남지 않게 한다.
 */
@Composable
private fun CaptchaWarningText(uiColors: UiColors, note: String?) {
    val style = MaterialTheme.typography.bodyMedium
    val first = note ?: "캡챠를 풀면 이어서 지워요"
    val second = if (note != null) "캡챠를 풀면 이어서 지워요" else "${CAPTCHA_INTERVAL_MINUTES}분마다 다시 떠요"
    val measurer = rememberTextMeasurer()
    BoxWithConstraints {
        val oneLine = buildAnnotatedString {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(first) }
            append(" · ")
            append(second)
        }
        val fits = remember(maxWidth, style) {
            measurer.measure(oneLine, style, maxLines = 1, constraints = Constraints(maxWidth = constraints.maxWidth)).let { !it.hasVisualOverflow }
        }
        Text(
            if (fits) oneLine else buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(first.keepWords()) }
                append("\n")
                append(second.keepWords())
            },
            style = style, color = uiColors.warningText
        )
    }
}

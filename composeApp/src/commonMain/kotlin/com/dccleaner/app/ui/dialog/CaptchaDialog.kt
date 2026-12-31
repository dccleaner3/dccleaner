package com.dccleaner.app.ui.dialog

import com.dccleaner.app.platform.FullScreenDialogWindow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.platform.LocalDensity
import com.dccleaner.app.ui.theme.IconChip
import com.dccleaner.app.ui.theme.AppCard
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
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
        FullScreenDialogWindow()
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
    Surface(Modifier.fillMaxSize(), color = uiColors.background) { BoxWithConstraints {
        // 폰을 눕히면 창이 낮아 할 일이 버튼에 가린다. 그림을 빼고 버튼을 나란히 둔다.
        val short = maxHeight < 480.dp
        Column(Modifier.fillMaxSize()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("캡챠 해결 필요", modifier = Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium,
                    maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = MaterialTheme.typography.headlineMedium.fontSize))
                IconButton(onClick = onClose) {
                    Icon(Icons.Default.Close, contentDescription = "닫기")
                }
            }

            val scroll = rememberScrollState()
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        // 할 일 한 덩어리: 왜 멈췄나, 무엇을 하면 되나. 버튼은 아래에 고정한다.
                        val features = com.dccleaner.app.ui.screen.LocalScreenFeatures.current
                        AppCard(uiColors) {
                            // 큰 글씨에서는 그림을 빼 무엇을 해야 하는지가 첫 화면에 들어오게 한다.
                            val big = short || LocalDensity.current.fontScale >= 1.2f
                            if (!big) {
                                IconChip(Icons.Default.Warning, uiColors.warningText, size = 36.dp)
                                Spacer(Modifier.height(12.dp))
                            }
                            Text((note ?: "캡챠를 풀면 이어서 지워요").keepWords(), style = if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text((if (note != null) "캡챠를 풀면 이어서 지워요" else "${CAPTCHA_INTERVAL_MINUTES}분마다 다시 떠요").keepWords(),
                                Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
                            Spacer(Modifier.height(if (big) 8.dp else 14.dp))
                            Text(features.captchaGuide.keepWords(), style = if (big) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            features.captchaWarning?.let { Text(it.keepWords(), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodyMedium, color = uiColors.warningText) }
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

            Column(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val open: @Composable (Modifier) -> Unit = { modifier ->
                    Button(onClick = onOpenGallog, modifier = modifier.heightIn(min = 56.dp), shape = MaterialTheme.shapes.medium) {
                        Text(com.dccleaner.app.ui.screen.LocalScreenFeatures.current.captchaGallogButton, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
                // 진행 창과 같은 중단 확인 창을 거친다. 큰 버튼은 갤로그 열기 하나만 둔다.
                val stop: @Composable (Modifier) -> Unit = { modifier ->
                    TextButton(onClick = onStop, modifier = modifier.heightIn(min = 44.dp)) { Text("삭제 중단", color = uiColors.danger) }
                }
                val width = Modifier.widthIn(max = 560.dp).fillMaxWidth()
                if (short) Row(width, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    stop(Modifier.weight(1f))
                    open(Modifier.weight(1.8f))
                } else Column(width, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    open(Modifier.fillMaxWidth())
                    stop(Modifier.fillMaxWidth())
                }
            }
        }
    } }
}

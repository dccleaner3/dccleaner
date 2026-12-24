package com.dccleaner.app.ui

import android.os.SystemClock
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.ui.dialog.StartDeletionDialog
import com.dccleaner.app.ui.theme.DccleanerTheme
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 삭제 확인 창이 가만히 있는지(2026-12-23 기기 녹화: 제목이 커졌다 작아졌다 하며 창이 떨림). 안드로이드 창은 내용 높이에 맞춰
 * 줄어드니, 창 안에서 잰 높이로 글자 크기를 정하면 끝없이 되풀이된다. 데스크톱 창은 줄어들지 않아 재현되지 않는다.
 * createComposeRule은 화면 시계를 멈춰 떨림이 안 보이므로 진짜 화면을 띄운다.
 */
class StartDialogSteadyTest {
    @Test fun shortDialogDoesNotShake() {
        var checking by mutableStateOf(true)
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { it.setContent {
                DccleanerTheme(darkTheme = true) {
                    StartDeletionDialog(dccleanerUiColors(true), "posting", 1, listOf("국내야구"), checkingSession = checking,
                        questionPostsMayBeExcluded = true, activeFilters = listOf("댓글 1개 미만인 글만 지워요"), onConfirm = {}, onDismiss = {})
                }
            } }
            SystemClock.sleep(1_500)
            // 로그인 확인이 끝나 버튼 글자가 바뀐 뒤.
            InstrumentationRegistry.getInstrumentation().runOnMainSync { checking = false }
            SystemClock.sleep(500)
            val heights = List(40) {
                var height = 0
                InstrumentationRegistry.getInstrumentation().runOnMainSync { height = WindowInspector.getGlobalWindowViews().last().height }
                SystemClock.sleep(37)
                height
            }
            assertEquals("창 높이가 계속 바뀐다: $heights", 1, heights.toSet().size)
        }
    }
}

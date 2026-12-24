package com.dccleaner.app.ui

import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.ui.dialog.RestrictedPostDialog
import com.dccleaner.app.ui.theme.DccleanerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** 말머리 질문에서 "삭제"를 두 번 눌러도 읽지 않은 다음 갤러리까지 답하지 않는지(답하면 그 갤러리에서 차단된다). */
class RestrictedDoubleTapTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun secondTapDoesNotAnswerTheNextGallery() {
        var waiting by mutableStateOf(listOf("국내야구", "롤토체스", "주식").map { RestrictedGallery(it, it, listOf("1")) })
        val answered = mutableListOf<String>()
        compose.setContent {
            DccleanerTheme(darkTheme = true) {
                waiting.firstOrNull()?.let { gallery ->
                    RestrictedPostDialog(dccleanerUiColors(true), gallery, running = true, waitingCount = waiting.size - 1) { delete, _ ->
                        answered += "${gallery.name}=$delete"; waiting = waiting.drop(1)
                    }
                }
            }
        }
        SystemClock.sleep(900)
        compose.onNodeWithText("삭제").performClick()
        compose.onNodeWithText("삭제").performClick()
        assertEquals(listOf("국내야구=true"), answered)
        // 읽을 시간이 지난 뒤에는 받는다.
        SystemClock.sleep(900)
        compose.onNodeWithText("건너뛰기").performClick()
        assertEquals(listOf("국내야구=true", "롤토체스=false"), answered)
    }
}

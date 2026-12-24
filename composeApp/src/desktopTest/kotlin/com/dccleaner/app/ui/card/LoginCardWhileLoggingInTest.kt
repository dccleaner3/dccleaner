package com.dccleaner.app.ui.card

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.dccleaner.app.ui.theme.DccleanerTheme
import com.dccleaner.app.model.dccleanerUiColors
import kotlin.test.Test
import kotlin.test.assertEquals

/** 로그인 요청이 가는 동안 아이디·비밀번호 칸을 고칠 수 없다(고친 값이 저장되거나 초고속 삭제에 쓰이지 않게). */
@OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
class LoginCardWhileLoggingInTest {
    /** 아이디·비밀번호 칸을 차례로 눌러 지우기 키를 친 뒤의 두 값. */
    private fun erasedFrom(loggingIn: Boolean): Pair<String, String> {
        var id by mutableStateOf("me")
        var pw by mutableStateOf("pw")
        ImageComposeScene(width = 360, height = 500, density = Density(1f)) {
            DccleanerTheme(darkTheme = false) {
                Box(Modifier.size(360.dp, 500.dp)) {
                    LoginCard(dccleanerUiColors(false), emptyList(), id, { id = it }, pw, { pw = it }, saveLogin = false, onSaveLoginChange = {},
                        isLoggingIn = loggingIn, sessionExpired = false, onSavedAccountClick = {}, onDeleteSavedAccountClick = {}, onLoginClick = {})
                }
            }
        }.use { scene ->
            var frame = 0L
            fun render() = repeat(5) { scene.render(frame++ * 16_000_000L) }
            render()
            for (y in listOf(35f, 108f)) {
                scene.sendPointerEvent(PointerEventType.Press, Offset(180f, y)); render()
                scene.sendPointerEvent(PointerEventType.Release, Offset(180f, y)); render()
                scene.sendKeyEvent(KeyEvent(Key.Backspace, KeyEventType.KeyDown)); render()
                scene.sendKeyEvent(KeyEvent(Key.Backspace, KeyEventType.KeyUp)); render()
            }
        }
        return id to pw
    }

    @Test fun fieldsAreReadOnlyOnlyWhileLoggingIn() {
        assertEquals("m" to "p", erasedFrom(loggingIn = false))
        assertEquals("me" to "pw", erasedFrom(loggingIn = true))
    }
}

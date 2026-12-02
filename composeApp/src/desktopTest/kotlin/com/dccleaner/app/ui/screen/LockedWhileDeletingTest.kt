package com.dccleaner.app.ui.screen

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 삭제 중 잠근 클리너 설정: 눌러도 안 눌리고, 끌기·휠로 바깥 화면은 스크롤된다. */
@OptIn(ExperimentalComposeUiApi::class)
class LockedWhileDeletingTest {
    private fun scene(locked: Boolean, onClick: () -> Unit, scroll: ScrollState) =
        ImageComposeScene(width = 300, height = 400, density = Density(1f)) {
            Column(Modifier.size(300.dp, 400.dp).verticalScroll(scroll)) {
                Box(if (locked) Modifier.lockedWhileDeleting() else Modifier) {
                    Column {
                        Button(onClick = onClick, modifier = Modifier.fillMaxWidth().height(100.dp)) { Text("삭제 시작") }
                        Spacer(Modifier.height(1000.dp))
                    }
                }
            }
        }

    private fun ImageComposeScene.tap(at: Offset) {
        sendPointerEvent(PointerEventType.Press, at, type = PointerType.Touch)
        render()
        sendPointerEvent(PointerEventType.Release, at, type = PointerType.Touch)
        render()
    }

    @Test
    fun lockedButtonDoesNotClickButUnlockedDoes() {
        var clicks = 0
        scene(locked = true, onClick = { clicks++ }, ScrollState(0)).use { it.render(); it.tap(Offset(150f, 50f)) }
        assertEquals(0, clicks)
        scene(locked = false, onClick = { clicks++ }, ScrollState(0)).use { it.render(); it.tap(Offset(150f, 50f)) }
        assertEquals(1, clicks)
    }

    @Test
    fun touchDragOverLockedAreaStillScrollsThePage() {
        val scroll = ScrollState(0)
        var clicks = 0
        scene(locked = true, onClick = { clicks++ }, scroll).use { s ->
            s.render()
            var y = 300f
            s.sendPointerEvent(PointerEventType.Press, Offset(150f, y), type = PointerType.Touch)
            repeat(20) {
                y -= 10f
                s.sendPointerEvent(PointerEventType.Move, Offset(150f, y), type = PointerType.Touch)
                s.render()
            }
            s.sendPointerEvent(PointerEventType.Release, Offset(150f, y), type = PointerType.Touch)
            s.render()
        }
        assertTrue(scroll.value > 0, "끌어도 스크롤되지 않음: ${scroll.value}")
        assertEquals(0, clicks)
    }

    @Test
    fun mouseWheelOverLockedAreaStillScrollsThePage() {
        val scroll = ScrollState(0)
        scene(locked = true, onClick = {}, scroll).use { s ->
            s.render()
            repeat(5) {
                s.sendPointerEvent(PointerEventType.Scroll, Offset(150f, 200f), scrollDelta = Offset(0f, 3f), type = PointerType.Mouse)
                s.render(it * 50_000_000L)
            }
            s.render(1_000_000_000L)
        }
        assertTrue(scroll.value > 0, "휠로 스크롤되지 않음: ${scroll.value}")
    }
}

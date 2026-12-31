package com.dccleaner.app.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import kotlin.test.Test
import kotlin.test.assertEquals

/** 시트를 닫은 누름의 두 번째가 뒤 화면을 누르지 않고, 잠시 뒤의 누름은 그대로 들어가는지. */
class PressAfterSheetTest {
    @Test fun theSecondHalfOfClosingASheetDoesNotReachTheScreenBehind() {
        var sheet by mutableStateOf(true); var pressed = 0; var clock = 0L
        val scene = ImageComposeScene(100, 100) {
            Box(Modifier.fillMaxSize().ignoringPressAfterSheet()) { Box(Modifier.fillMaxSize().clickable { pressed++ }) }
            if (sheet) SheetTopSpacer()
        }
        fun draw() = repeat(3) { scene.render(clock); clock += 16_000_000L }
        fun press() {
            for (type in listOf(PointerEventType.Press, PointerEventType.Release)) { scene.sendPointerEvent(type, Offset(50f, 50f)); draw() }
        }
        try {
            draw(); sheet = false; draw()
            press(); assertEquals(0, pressed)
            Thread.sleep(600)
            press(); press(); assertEquals(2, pressed)
        } finally { scene.close() }
    }
}

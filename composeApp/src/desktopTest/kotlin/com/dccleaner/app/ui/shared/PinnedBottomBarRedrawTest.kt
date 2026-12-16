package com.dccleaner.app.ui.shared

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.use
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 고정 자리는 화면이 다시 그려질 때마다 안쪽을 다시 그리되(안드로이드에서 놓친 값 따라가기, 2026-12-09),
 * 버튼을 새로 만들지는 않는다(진행 중 "중단" 누름이 씹히지 않게).
 */
@OptIn(ExperimentalComposeUiApi::class)
class PinnedBottomBarRedrawTest {
    // 스냅샷 상태가 아니고 같은 객체라 바뀌어도 안쪽이 스스로 다시 그려지지 않는다(안드로이드에서 놓친 무효화를 흉내).
    private class Probe(var label: String, var created: Int = 0, var seen: String = "")

    @Test fun redrawsWithoutRecreating() {
        val host = PinnedBottomBarHost()
        val probe = Probe("A")
        var tick by mutableIntStateOf(0)
        ImageComposeScene(width = 100, height = 100) {
            CompositionLocalProvider(LocalPinnedBottomBar provides host) {
                tick // 바깥 화면이 다시 그려지는 계기
                PinnedBottomBar {
                    remember { probe.created++ }
                    probe.seen = probe.label
                }
                host.content?.invoke()
            }
        }.use { scene ->
            repeat(3) { scene.render(it * 16_000_000L) }
            assertEquals("A", probe.seen)
            probe.label = "B"
            tick++
            repeat(3) { scene.render((it + 3) * 16_000_000L) }
            assertEquals("B", probe.seen)
            assertEquals(1, probe.created)
        }
    }
}

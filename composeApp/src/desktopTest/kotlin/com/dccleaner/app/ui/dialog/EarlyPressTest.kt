package com.dccleaner.app.ui.dialog

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import androidx.navigationevent.DirectNavigationEventInput
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventDispatcherOwner
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.ui.theme.DccleanerTheme
import com.dccleaner.app.ui.theme.DialogButtons
import kotlin.test.Test
import kotlin.test.assertEquals

/** 창이 뜨자마자 같은 자리를 누른 것(앞 버튼을 두 번 누름)이 창의 버튼까지 누르지 않는지. */
class EarlyPressTest {
    private fun pressTwice(text: String, content: @Composable (onPress: () -> Unit) -> Unit): Pair<Int, Int> {
        var pressed = 0
        val scene = ImageComposeScene(800, 1400, Density(2f)) { DccleanerTheme(darkTheme = false) { content { pressed++ } } }
        try {
            fun press() {
                repeat(4) { scene.render(it * 16_000_000L) }
                scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }
                    .last { n -> SemanticsActions.OnClick in n.config && n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } }
                    .config[SemanticsActions.OnClick].action!!()
            }
            press(); val early = pressed
            Thread.sleep(800); press()
            return early to pressed
        } finally { scene.close() }
    }

    @Test fun startDeletionIgnoresTheSecondHalfOfADoublePress() = assertEquals(0 to 1, pressTwice("삭제 시작") { press ->
        StartDeletionDialog(dccleanerUiColors(false), "posting", 1, listOf("갤"), checkingSession = false, questionPostsMayBeExcluded = false,
            activeFilters = emptyList(), onConfirm = press, onDismiss = {})
    })

    /** 삭제 확인 창은 뒤로 가기(PC는 Esc가 같은 길로 온다)로 닫히고, 그때 삭제를 시작하지 않는다(사용자 2026-12-26). */
    @Test fun backClosesTheStartDialogWithoutStarting() {
        var started = 0; var closed = 0
        val back = DirectNavigationEventInput()
        val owner = object : NavigationEventDispatcherOwner { override val navigationEventDispatcher = NavigationEventDispatcher().apply { addInput(back) } }
        val scene = ImageComposeScene(800, 1400, Density(2f)) { CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) { DccleanerTheme(darkTheme = false) {
            StartDeletionDialog(dccleanerUiColors(false), "posting", 1, listOf("갤"), checkingSession = false, questionPostsMayBeExcluded = false,
                activeFilters = emptyList(), onConfirm = { started++ }, onDismiss = { closed++ })
        } } }
        try {
            repeat(4) { scene.render(it * 16_000_000L) }
            back.backCompleted()
            assertEquals(1 to 0, closed to started)
        } finally { scene.close() }
    }

    @Test fun confirmButtonsIgnoreItButDismissDoesNot() {
        assertEquals(0 to 1, pressTwice("지우기") { DialogButtons("지우기", it, "취소", {}) })
        assertEquals(1 to 2, pressTwice("취소") { DialogButtons("지우기", {}, "취소", it) })
        assertEquals(1 to 2, pressTwice("확인") { DialogButtons("확인", it) })
    }
}

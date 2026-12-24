package com.dccleaner.app.ui.screen

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.ui.dialog.StartDeletionDialog
import com.dccleaner.app.ui.theme.DccleanerTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 방명록 가동 기록: 더보기에서 켜고, 켜져 있으면 일반 삭제 시작 창이 알린다(사용자 2026-12-23). */
@OptIn(ExperimentalComposeUiApi::class)
class GuestbookLogSettingTest {
    private val colors = dccleanerUiColors(false)

    private fun <T> nodes(content: @Composable () -> Unit, read: (List<SemanticsNode>) -> T): T =
        ImageComposeScene(width = 400, height = 1400, density = Density(1f)) { DccleanerTheme(darkTheme = false) { content() } }.use { scene ->
            repeat(3) { scene.render(it * 100_000_000L) }
            fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
            read(scene.semanticsOwners.flatMap { all(it.rootSemanticsNode) })
        }

    private fun SemanticsNode.text() = config.getOrNull(SemanticsProperties.Text).orEmpty()
        .joinToString("") { it.text }.replace("\u2060", "").replace('\u00A0', ' ')

    private fun toggled(deleting: Boolean): List<Boolean> {
        val changes = mutableListOf<Boolean>()
        nodes({
            MoreTabContent(colors, null, null, false, "1", {}, {}, null, {}, null, {}, {}, recordGuestbookLog = false,
                onRecordGuestbookLogChange = { changes += it }, deleting = deleting, {}, {}, {}, {}, {})
        }) { all ->
            val row = all.single { "방명록에 기록 남기기" in it.text() }
            if (SemanticsProperties.Disabled !in row.config) row.config[SemanticsActions.OnClick].action?.invoke()
        }
        return changes
    }

    @Test
    fun switchWorksUnlessDeleting() {
        assertEquals(listOf(true), toggled(deleting = false))
        assertEquals(emptyList(), toggled(deleting = true))
    }

    @Test
    fun startDialogTellsOnlyWhenItWillWrite() {
        fun shown(on: Boolean, fast: Boolean) = nodes({
            StartDeletionDialog(colors, "posting", 1, listOf("갤"), false, false, emptyList(), {}, {}, useProxy = fast, recordGuestbookLog = on)
        }) { all ->
            assertTrue(all.any { "되돌릴 수 없어요" in it.text() })
            all.any { "내 방명록에 기록해요" in it.text() }
        }
        assertEquals(listOf(true, false, false), listOf(shown(true, false), shown(false, false), shown(true, true)))
    }
}

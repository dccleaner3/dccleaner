package com.dccleaner.app.ui.guestbook

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.dccleaner.app.model.dccleanerUiColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class GuestbookCopyListTest {
    private val sends = mutableListOf<List<String>>()
    private var users by mutableStateOf((1..1_200).joinToString("\n") { "user$it" } + "\nUSER1")
    private var confirm by mutableStateOf(false)
    private var sending by mutableStateOf(false)
    private var time = 0L
    private var copied: String? = null
    private var tooLong = false
    private var resolve: (String) -> String = { it }
    // 시험이 쓰는 사람의 실제 클립보드를 건드리지 않게 가짜를 쓴다.
    private val clipboard = object : ClipboardManager {
        override fun setText(annotatedString: AnnotatedString) { if (tooLong) error("too large"); copied = annotatedString.text }
        override fun getText(): AnnotatedString? = null
    }

    private fun ImageComposeScene.settle() = repeat(60) { render(time); time += 16_000_000L; Thread.sleep(2) }

    /** 화면을 다시 그리기 전에 누르고 뗀다. */
    private fun ImageComposeScene.click(at: Offset) {
        sendPointerEvent(PointerEventType.Press, at)
        sendPointerEvent(PointerEventType.Release, at)
    }

    private fun scene() = ImageComposeScene(400, 800, Density(1f)) {
        MaterialTheme { CompositionLocalProvider(LocalClipboardManager provides clipboard) {
            GuestbookTabContent(
                uiColors = dccleanerUiColors(false), coroutine = CoroutineScope(Dispatchers.Unconfined),
                userListText = users, onUserListTextChange = { users = it }, messageText = "안녕", onMessageTextChange = {},
                secret = false, onSecretChange = {},
                showConfirmDialog = confirm, onShowConfirmDialogChange = { confirm = it }, isSending = sending, onIsSendingChange = { sending = it },
                progressDone = 0, onProgressDoneChange = {}, progressTotal = 0, onProgressTotalChange = {}, onSuccessCountChange = {}, onFailCountChange = {},
                cacheEnabled = true, cachedUserCount = 0, onFilterCachedUsers = { GuestbookCacheFilterResult(it, 0) }, onClearCachedUsers = { true },
                onResolveUserList = { resolve(it) }, onStartGuestbookSend = { ids, _, _ -> sends += ids }, onOpenRanking = {}, onOpenProgress = {}
            )
        } }
    }

    /** 큰 명단은 입력칸이 없어 버튼으로만 복사할 수 있다. 겹친 사람은 한 번만, 보내기는 일어나지 않는다. */
    @Test fun largeListCopiesEveryoneOncePerLine() = scene().use { s ->
        s.settle()
        s.click(s.button("전체 복사")); s.settle()
        assertEquals((1..1_200).map { "user$it" }, copied?.lines())
        assertTrue(s.shows("1,200명 복사했어요"))
        assertEquals(emptyList(), sends)

        tooLong = true
        s.click(s.button("전체 복사")); s.settle()
        assertTrue(s.shows("명단이 너무 길어 복사하지 못했어요"))

        users += "\nnewuser"
        s.settle()
        assertTrue(!s.shows("명단이 너무 길어 복사하지 못했어요"), "명단이 바뀌었는데 앞 안내가 남음")
    }

    /** 링크 하나라도 못 읽으면 보내기를 묻지 않고, 칸에서 뺀 링크의 옛 글은 다시 쓰지 않는다. */
    @Test fun linksAskOnlyWhenAllAreReadAndNeverReuseRemovedOnes() = scene().use { s ->
        val asked = mutableListOf<String>()
        resolve = { asked += it; if (it.endsWith("b") || it.endsWith("c")) error("404") else "user1" }
        fun load() {
            s.settle(); s.click(s.button("명단 불러오기")); s.settle()
            // 링크 사이 2초를 실제로 쉰다. 끝날 때까지 기다린다.
            val end = System.nanoTime() + 10_000_000_000L
            while (s.shows("명단 불러오는 중") && System.nanoTime() < end) s.settle()
            s.settle()
        }
        users = "https://x/a\nhttps://x/b"; load()
        assertTrue(!confirm && s.shows("2번째 링크를 불러오지 못했어요: 404"))
        users = "https://x/c"; load()
        assertTrue(!confirm)
        users = "https://x/a"; load()
        assertTrue(confirm)
        assertEquals(listOf("a", "b", "c", "a"), asked.map { it.takeLast(1) })
    }

    private fun ImageComposeScene.shows(text: String) = semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }.any { n ->
        n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.replace("\u2060", "") == text }
    }

    /** 맨 위 창에서 [text]로 끝나는 버튼의 가운데. */
    private fun ImageComposeScene.button(text: String): Offset = semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }.last { n ->
        SemanticsActions.OnClick in n.config &&
            n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.replace("\u2060", "").endsWith(text) }
    }.boundsInWindow.center
}

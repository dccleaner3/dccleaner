package com.dccleaner.app.ui.guestbook

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.ui.theme.EARLY_PRESS_MILLIS
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalComposeUiApi::class)
class GuestbookConfirmTwiceTest {
    private val sends = mutableListOf<List<String>>()
    private var users by mutableStateOf("aaa\nbbb")
    private var confirm by mutableStateOf(false)
    private var sending by mutableStateOf(false)
    private var time = 0L

    private fun ImageComposeScene.settle() = repeat(60) { render(time); time += 16_000_000L; Thread.sleep(2) }

    /** 화면을 다시 그리기 전에 누르고 뗀다. */
    private fun ImageComposeScene.click(at: Offset) {
        sendPointerEvent(PointerEventType.Press, at)
        sendPointerEvent(PointerEventType.Release, at)
    }

    private fun scene() = ImageComposeScene(400, 800, Density(1f)) {
        MaterialTheme {
            GuestbookTabContent(
                uiColors = dccleanerUiColors(false), coroutine = CoroutineScope(Dispatchers.Unconfined),
                userListText = users, onUserListTextChange = { users = it }, messageText = "안녕", onMessageTextChange = {},
                secret = false, onSecretChange = {},
                showConfirmDialog = confirm, onShowConfirmDialogChange = { confirm = it }, isSending = sending, onIsSendingChange = { sending = it },
                progressDone = 0, onProgressDoneChange = {}, progressTotal = 0, onProgressTotalChange = {}, onSuccessCountChange = {}, onFailCountChange = {},
                cacheEnabled = true, cachedUserCount = 0, onFilterCachedUsers = { GuestbookCacheFilterResult(it, 0) }, onClearCachedUsers = { true },
                onResolveUserList = { it }, onStartGuestbookSend = { ids, _, _ -> sends += ids }, onOpenRanking = {}, onOpenProgress = {}
            )
        }
    }

    /** 확인을 화면이 다시 그려지기 전에 두 번 누르면 같은 사람에게 두 번 가던 것. 끝난 뒤 다시 보내기는 그대로 된다. */
    @Test fun confirmingTwiceBeforeTheNextFrameSendsOnce() = scene().use { s ->
        s.settle()
        s.click(s.button("보내기")); s.settle()
        assertEquals(true, confirm)
        Thread.sleep(EARLY_PRESS_MILLIS); val yes = s.button("보내기"); s.click(yes); s.click(yes); s.settle()
        assertEquals(listOf(listOf("aaa", "bbb")), sends)

        sending = false
        s.settle()
        s.click(s.button("보내기")); s.settle()
        Thread.sleep(EARLY_PRESS_MILLIS); s.click(s.button("보내기")); s.settle()
        assertEquals(2, sends.size, "앞 보내기가 끝난 뒤 다시 보내지 못함")
    }

    /** 맨 위 창에서 [text]로 끝나는 버튼의 가운데. */
    private fun ImageComposeScene.button(text: String): Offset = semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }.last { n ->
        SemanticsActions.OnClick in n.config &&
            n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.replace("\u2060", "").endsWith(text) }
    }.boundsInWindow.center
}

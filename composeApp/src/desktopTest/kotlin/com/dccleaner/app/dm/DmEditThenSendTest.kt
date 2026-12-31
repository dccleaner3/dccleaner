package com.dccleaner.app.dm

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.ui.dm.*
import com.dccleaner.app.ui.theme.DccleanerTheme
import kotlinx.coroutines.flow.MutableStateFlow
import java.lang.reflect.Proxy
import kotlin.test.*

/** 이어진 두 번째 누름이 고르지 않은 것(고친 뒤 되살아난 쓰던 글, 디시콘)을 보내지 않는지. */
@OptIn(InternalComposeUiApi::class)
class DmEditThenSendTest {
    private val base = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(DmPort::class.java)) { _, m, _ -> if (m.returnType == Boolean::class.java) false else null } as DmPort
    private val sent = mutableListOf<String>()
    private val edits = mutableListOf<String>()
    private var lost = {}
    private val old = DmMessage("1", true, "옛 글", System.currentTimeMillis(), DmSendState.READ)
    private val dm = object : DmPort by base {
        override val state = MutableStateFlow(DmState(true, listOf(DmChat("bob", "밥", DmKeys("", "a", "b"), keyPosted = true, peerKnows = true, settled = true, accepted = true, messages = listOf(old)))))
        override val problem = MutableStateFlow(DmProblem.NONE)
        override val syncing = MutableStateFlow(false)
        override val paused = MutableStateFlow(false)
        override val alerts: DmAlerts? = null
        override val myId = "me"
        override fun send(peer: String, text: String, replyTo: String?, onLost: () -> Unit) { sent += text }
        override fun edit(peer: String, messageId: String, text: String, onLost: () -> Unit) { edits += text; lost = onLost }
        override suspend fun myDccons() = listOf(DmDcconPack("팩", List(12) { "con$it" }))
        override suspend fun siteRecentDccons() = emptyList<String>()
        override fun sendDccon(peer: String, path: String, replyTo: String?) { sent += path }
    }
    private val scene = ImageComposeScene(800, 1400, Density(2f)) { DccleanerTheme(darkTheme = false) { CompositionLocalProvider(LocalDm provides dm) { DmScreen(dccleanerUiColors(false), {}) } } }
    private var clock = 0L
    private fun draw(times: Int = 6) = repeat(times) { scene.render(clock); clock += 16_000_000L; Thread.sleep(5) }
    private fun press(name: String) {
        val found = mutableListOf<SemanticsNode>()
        fun go(n: SemanticsNode) { if (n.config.contains(SemanticsActions.OnClick) && (listOf(n) + n.children).any { name in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }) found += n; n.children.forEach(::go) }
        scene.semanticsOwners.forEach { go(it.rootSemanticsNode) }
        found.last().config[SemanticsActions.OnClick].action!!()
    }
    private fun key(type: KeyEventType) { scene.sendKeyEvent(KeyEvent(Key.Enter, type)) }

    @BeforeTest fun editing() {
        DmNav.stopCompose(); DmNav.drafts.clear(); DmNav.openPeer = "bob"; DmNav.drafts["bob"] = "쓰다 만 글"
        draw(20); DmNav.startEdit("bob", old); DmNav.drafts["bob"] = "고친 글"; draw(20)
    }
    @AfterTest fun close() { scene.close(); DmNav.stopCompose(); DmNav.drafts.clear(); DmNav.openPeer = null }

    @Test fun pressingTheEditButtonTwiceDoesNotSendTheDraft() {
        press("수정하기"); draw(20)
        press("보내기"); draw()
        assertEquals(listOf("고친 글"), edits); assertEquals(emptyList(), sent); assertEquals("쓰다 만 글", DmNav.drafts["bob"])
        Thread.sleep(600); press("보내기"); draw()
        assertEquals(listOf("쓰다 만 글"), sent, "잠시 뒤에는 보낸다")
    }

    @Test fun aFailedEditDoesNotTouchTheChatOpenedSince() {
        DmNav.stopCompose(); DmNav.drafts["bob"] = ""; DmNav.startEdit("bob", old); DmNav.drafts["bob"] = "고친 글"; draw(20)
        press("수정하기"); draw(); assertEquals(listOf("고친 글"), edits)
        DmNav.openPeer = "carol"; DmNav.startReply("carol", "9"); lost()
        assertEquals("9", DmNav.composing?.id); DmNav.leaveCompose(); DmNav.replies.clear()
    }

    @Test fun holdingEnterDoesNotSendTheDraft() {
        repeat(12) { key(KeyEventType.KeyDown); draw(); Thread.sleep(60) }
        assertEquals(listOf("고친 글"), edits); assertEquals(emptyList(), sent)
        key(KeyEventType.KeyUp); draw(); key(KeyEventType.KeyDown); draw()
        assertEquals(listOf("쓰다 만 글"), sent, "뗐다 누르면 보낸다")
    }

    @Test fun pressingTheDcconButtonTwiceDoesNotSendADcconThatWasNotChosen() {
        // 폰 폭에서는 판이 버튼 자리에 뜬다. 판이 뜨자마자 콘이 눌린 것과 같다.
        DmNav.stopCompose(); draw(); DmNav.dcconOpen = true; draw(3)
        press("팩 1"); draw(); assertEquals(emptyList(), sent)
        Thread.sleep(800); press("팩 1"); draw(); assertEquals(listOf("con0"), sent, "잠시 뒤에는 보낸다")
        DmNav.dcconOpen = false
    }
}

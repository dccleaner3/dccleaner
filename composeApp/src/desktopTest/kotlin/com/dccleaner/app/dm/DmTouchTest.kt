package com.dccleaner.app.dm

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.ui.dm.*
import com.dccleaner.app.ui.screen.DM_TAB
import com.dccleaner.app.ui.theme.DccleanerTheme
import kotlinx.coroutines.flow.*
import java.lang.reflect.Proxy
import kotlin.test.*

/** 말풍선 옆 빈 곳, 답장을 보고 돌아오기, 쓰던 답장 되살리기. */
@OptIn(InternalComposeUiApi::class)
class DmTouchTest {
    private val base = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(DmPort::class.java)) { _, m, _ -> if (m.returnType == Boolean::class.java) false else null } as DmPort
    private val now = System.currentTimeMillis()
    private val messages = List(60) { DmMessage("$it", it % 2 == 0, "글$it", now - (60 - it) * 1000, DmSendState.READ, replyTo = if (it == 50) "5" else null) }
    private val saved = mutableListOf<Pair<String?, String?>>()
    private val sent = mutableListOf<Pair<String, String?>>()
    private var lost = {}
    private val dm = object : DmPort by base {
        override val state = MutableStateFlow(DmState(true, listOf(DmChat("bob", "밥", DmKeys("", "a", "b"), keyPosted = true, peerKnows = true, settled = true, accepted = true, messages = messages))))
        override val problem = MutableStateFlow(DmProblem.NONE)
        override val syncing = MutableStateFlow(false)
        override val paused = MutableStateFlow(false)
        override val alerts: DmAlerts? = null
        override val myId = "me"
        override fun react(peer: String, messageId: String, emoji: String?) { change { c -> c.copy(messages = c.messages.map { if (it.id == messageId) it.copy(myReaction = emoji) else it }) } }
        override fun saveDraft(peer: String, text: String?, replyTo: String?) { saved += text to replyTo; change { it.copy(draft = text ?: it.draft, draftReply = replyTo) } }
        override fun send(peer: String, text: String, replyTo: String?, onLost: () -> Unit) { sent += text to replyTo; lost = onLost }
        fun change(how: (DmChat) -> DmChat) = state.update { s -> s.copy(chats = s.chats.map(how)) }
    }
    private var scene = open()
    private fun open() = ImageComposeScene(800, 1400, Density(2f)) { DccleanerTheme(darkTheme = false) { CompositionLocalProvider(LocalDm provides dm) { DmScreen(dccleanerUiColors(false), {}) } } }
    private var clock = 0L
    private fun draw(times: Int = 40) = repeat(times) { scene.render(clock); clock += 16_000_000L; Thread.sleep(3) }
    private fun nodes(): List<SemanticsNode> { val all = mutableListOf<SemanticsNode>(); fun go(n: SemanticsNode) { all += n; n.children.forEach(::go) }; scene.semanticsOwners.forEach { go(it.rootSemanticsNode) }; return all }
    private fun place(text: String): Rect? = nodes().filter { n -> n.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.replace("\u2060", "") == text } }.map { it.boundsInWindow }.lastOrNull { it.width > 0 }
    private fun button(name: String) = nodes().lastOrNull { name in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
    private fun send(type: PointerEventType, at: Offset, button: PointerButton? = null) = scene.sendPointerEvent(type, at, timeMillis = clock / 1_000_000, type = if (button == null) PointerType.Touch else PointerType.Mouse,
        buttons = if (type == PointerEventType.Press && button != null) PointerButtons(isSecondaryPressed = true) else null, button = button)
    private fun tap(at: Offset, times: Int = 1) = repeat(times) { send(PointerEventType.Press, at); draw(2); send(PointerEventType.Release, at); draw(4) }
    private fun reaction(id: String) = dm.state.value.chats[0].messages.first { it.id == id }.myReaction
    private fun reset() { DmNav.leaveCompose(); DmNav.drafts.clear(); DmNav.replies.clear(); DmNav.places.clear(); DmNav.menu = null; DmNav.openPeer = null }

    @BeforeTest fun start() { reset(); DmNav.openPeer = "bob"; draw() }
    @AfterTest fun close() { scene.close(); reset() }

    /** 내 글은 왼쪽이, 받은 글은 오른쪽이 비어 있다. 화면 끝을 누른다. */
    private fun beside(text: String, mine: Boolean) = Offset(if (mine) 3f else 797f, place(text)!!.center.y)

    @Test fun theEmptySpaceBesideABubbleActsOnThatMessage() {
        tap(beside("글58", true), 2); draw(); assertEquals("❤️", reaction("58"))
        tap(beside("글59", false), 2); draw(); assertEquals("❤️", reaction("59")); assertNull(reaction("57"))
        tap(beside("글59", false), 2); draw(); assertNull(reaction("59"), "다시 두 번 누르면 뺀다")
        tap(beside("글57", false)); draw(); assertNull(DmNav.menu); assertNull(reaction("57"), "한 번은 아무 일도 없다")
        val at = beside("글57", false)
        send(PointerEventType.Press, at); draw(3); Thread.sleep(700); draw(20); assertEquals("57", DmNav.menu?.first, "길게"); send(PointerEventType.Release, at); draw()
        assertTrue(DmNav.menu!!.second.width < 500f, "메뉴는 줄이 아니라 말풍선 자리에 뜬다")
        DmNav.menu = null; draw()
        send(PointerEventType.Press, beside("글56", true), PointerButton.Secondary); draw(4); assertEquals("56", DmNav.menu?.first, "오른쪽 클릭")
    }

    @Test fun theDownButtonGoesBackToTheReplyFirst() {
        tap(place("글5")!!.center); draw(200)
        assertNotNull(place("글4"), "원래 글로 간다"); assertNull(place("글50"))
        val back = assertNotNull(button("보던 답장으로")); tap(back.boundsInWindow.center); draw(200)
        assertNotNull(place("글50"), "보던 답장으로 돌아온다"); assertNull(button("보던 답장으로"))
        val down = button("맨 아래로"); if (down != null) { tap(down.boundsInWindow.center); draw(200) }; assertNotNull(place("글59"), "그다음은 맨 아래")
    }

    @Test fun aReplyComesBackWithTheInputBoxAndEndsWhenSent() {
        DmNav.startReply("bob", "57"); DmNav.drafts["bob"] = "답장"; draw(10)
        dm.change { it.copy(blocked = true) }; draw(); assertNull(DmNav.composing, "입력 칸이 없으면 뒤로 가기가 헛돌지 않는다")
        dm.change { it.copy(blocked = false) }; draw(); assertEquals("57", DmNav.composing?.id)
        button("보내기")!!.let { tap(it.boundsInWindow.center) }; draw(220)
        assertEquals(listOf<Pair<String, String?>>("답장" to "57"), sent); assertNull(DmNav.composing); assertNull(DmNav.replies["bob"]); assertNull(dm.state.value.chats[0].draftReply)
        lost(); draw(); assertEquals("57", DmNav.composing?.id, "못 받아들였으면 답장까지 되돌린다"); assertEquals("답장", DmNav.drafts["bob"])
    }

    @Test fun editingKeepsTheReplyAndBackLeavesWhenTheInputBoxIsGone() {
        DmNav.startReply("bob", "57"); DmNav.drafts["bob"] = "쓰던 답장"; draw(10)
        DmNav.startEdit("bob", messages[58]); draw(10); assertTrue(DmNav.closeChat(DM_TAB)); assertEquals("bob", DmNav.openPeer)
        assertEquals("57", DmNav.composing?.id, "수정이 끝나면 답장으로 돌아온다"); assertEquals("쓰던 답장", DmNav.drafts["bob"])
        DmNav.startEdit("bob", messages[58]); draw(10); dm.change { it.copy(blocked = true) }; draw()
        DmNav.closeChat(DM_TAB); assertNull(DmNav.openPeer, "한 번에 나간다"); assertEquals("쓰던 답장", DmNav.drafts["bob"]); assertEquals("57", DmNav.replies["bob"])
    }

    @Test fun aReplyIsStillThereAfterLeavingTheChat() {
        DmNav.startReply("bob", "57"); DmNav.drafts["bob"] = "쓰던 답장"; draw(10)
        assertTrue(DmNav.closeChat(DM_TAB)); assertNull(DmNav.openPeer, "쓰던 답장이 있으면 지우지 않고 나간다"); draw()
        assertEquals("쓰던 답장" to "57", saved.last())
        DmNav.openPeer = "bob"; draw(); assertEquals("57", DmNav.composing?.id)
        // 앱을 껐다 켜도 저장한 것에서 되살린다.
        DmNav.openPeer = null; draw(); scene.close(); reset(); scene = open(); DmNav.openPeer = "bob"; draw()
        assertEquals("57", DmNav.composing?.id); assertEquals("쓰던 답장", DmNav.drafts["bob"])
        DmNav.stopCompose(); draw(220); assertEquals("쓰던 답장" to null, saved.last(), "그만둔 답장은 되살리지 않는다")
        DmNav.openPeer = null; draw(); DmNav.openPeer = "bob"; draw(); assertNull(DmNav.composing)
        // 답하던 글이 지워졌으면 글만 남는다.
        DmNav.startReply("bob", "57"); draw(); DmNav.leaveCompose(); DmNav.openPeer = null; draw()
        dm.change { c -> c.copy(messages = c.messages.filter { it.id != "57" }) }; DmNav.openPeer = "bob"; draw(); assertNull(DmNav.composing); assertEquals("쓰던 답장", DmNav.drafts["bob"])
    }
}

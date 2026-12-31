package com.dccleaner.app.dm

import com.dccleaner.app.ui.dm.DmNav
import kotlin.test.*

/** 새 글 알림을 언제 띄우는지. */
class DmNewsTest {
    private fun chat(peer: String, unread: Int) = DmChat(peer, accepted = true, unread = unread)

    @Test fun everyChatButTheOneOnScreenIsAnnounced() {
        val before = listOf(chat("bob", 0), chat("carol", 2))
        assertNotEquals(emptyList(), newsFrom(before, listOf(chat("bob", 1), chat("carol", 2)), openPeer = null))
        assertEquals(emptyList(), newsFrom(before, listOf(chat("bob", 1), chat("carol", 2)), openPeer = "bob"))
        assertNotEquals(emptyList(), newsFrom(before, listOf(chat("bob", 1), chat("carol", 3)), openPeer = "bob"))
        // 하나를 읽는 사이 다른 대화에 와도 알린다.
        assertNotEquals(emptyList(), newsFrom(before, listOf(chat("bob", 1), chat("carol", 0)), openPeer = null))
        assertEquals(emptyList(), newsFrom(before, listOf(chat("bob", 0), chat("carol", 0)), openPeer = null))
        assertNotEquals(emptyList(), newsFrom(before, before + chat("dave", 1), openPeer = "bob"), "처음 말을 건 사람")
    }

    @Test fun aMessageDeletedAndSentAgainIsAnnounced() {
        fun with(vararg ids: String, mine: Boolean = false) = listOf(chat("bob", 1).copy(messages = ids.map { DmMessage(it, mine, "글", 0L, DmSendState.SENT) }))
        assertNotEquals(emptyList(), newsFrom(with("1"), with("2"), openPeer = null))
        assertEquals(emptyList(), newsFrom(with("1"), with("1"), openPeer = null))
        assertEquals(emptyList(), newsFrom(with("1"), with("1") .map { it.copy(messages = it.messages + DmMessage("2", true, "내 글", 0L, DmSendState.SENT)) }, openPeer = null))
    }

    @Test fun mutedChatsAreQuietAndNicknamesShowOnlyWhenAsked() {
        val after = listOf(chat("bob", 1).copy(nick = "밥\n  닉"), chat("carol", 1).copy(muted = true))
        val news = newsFrom(listOf(chat("bob", 0), chat("carol", 0)), after, openPeer = null)
        assertEquals(listOf("bob"), news.map { it.peer })
        assertEquals("새 디엠이 왔어요", newsTitle(news, showNick = false))
        assertEquals("밥 닉님이 디엠을 보냈어요", newsTitle(news, showNick = true))
        assertEquals("carol님 외 1명이 디엠을 보냈어요", newsTitle(after, showNick = true))
        assertEquals(1, DmState(chats = after).unread)
    }

    @Test fun nicknamesAreOnAtFirstButStrangersStayUnnamed() {
        assertTrue(DmState().showNick); assertTrue(decodeDmState("""{"enabled":true,"chats":[]}""").showNick)
        assertFalse(decodeDmState(encodeDmState(DmState(showNick = false))).showNick)
        val stranger = chat("mallory", 1).copy(nick = "광고 닉", accepted = false)
        assertEquals(DM_NEWS_PLAIN, newsTitle(listOf(stranger), showNick = true))
        assertEquals("bob님 외 1명이 디엠을 보냈어요", newsTitle(listOf(chat("bob", 1), stranger), showNick = true))
    }

    @Test fun checksSlowDownForADayAfterDcinsideBlocks() {
        assertEquals(60_000L, backgroundGap(60_000L, 900_000L, slowed = false))
        assertEquals(900_000L, backgroundGap(60_000L, 900_000L, slowed = true))
    }

    private fun state(draft: String, vararg sent: String) = DmState(chats = listOf(chat("bob", 0).copy(draft = draft, messages = sent.map { DmMessage("id-$it", true, it, 0L, DmSendState.SENT) })))
    private var kept: String? = null
    private fun follow(typed: String, before: DmState, after: DmState): String? { DmNav.drafts.clear(); DmNav.drafts["bob"] = typed; kept = null; DmNav.followDrafts(before, after) { _, text -> kept = text }; return DmNav.drafts["bob"].also { DmNav.drafts.clear() } }

    @Test fun aDraftFollowsTheOtherTabWithoutLosingText() {
        assertEquals("", follow("보낼 글", state("보낼 글"), state("", "보낼 글")), "다른 탭이 보냄")
        assertEquals("보낼 글", follow("보낼 글", state("보낼 글"), state("", "안녕")), "다른 탭이 다른 글을 보냄"); assertEquals("보낼 글", kept, "저장소에서 비워진 글은 다시 적는다")
        assertEquals("보낼 글", follow("보낼 글", state("보낼 글"), state(""))); assertNull(kept, "다른 탭에서 일부러 지운 글은 다시 적지 않는다")
        assertEquals("보낼 글 더", follow("보낼 글 더", state("보낼 글"), state("", "보낼 글")), "저장한 뒤 더 침")
        assertEquals("보낼 글 더", follow("보낼 글", state("보낼 글"), state("보낼 글 더")), "다른 탭이 이어 씀")
        assertEquals("보낼 글", follow("보낼 글", state("보낼 글"), state("다른 글"))); assertNull(kept)
        DmNav.openPeer = null; DmNav.followDrafts(state(""), state("새 글")) { _, _ -> }; assertNull(DmNav.drafts["bob"], "지우고 닫은 대화에 되살리지 않는다")
        assertEquals("새 글", follow("", state(""), state("새 글")))
        assertEquals("ㅋㅋ", follow("ㅋㅋ", state("ㅋㅋ", "ㅋㅋ"), state("", "ㅋㅋ")), "전에 보낸 같은 글은 세지 않는다")
    }

    @Test fun aReplyFollowsTheOtherTab() {
        fun with(draft: String, reply: String?, vararg sent: String) = state(draft, *sent).let { s -> s.copy(chats = s.chats.map { c -> c.copy(accepted = true, draftReply = reply, messages = c.messages + DmMessage("57", false, "원래 글", 0L)) }) }
        fun open(text: String, reply: String?) { DmNav.stopCompose(); DmNav.replies.clear(); DmNav.drafts.clear(); DmNav.openPeer = "bob"; DmNav.drafts["bob"] = text; DmNav.resumeReply(with(text, reply).chats[0], true) }
        open("", null); DmNav.followDrafts(with("", null), with("abc", "57")) { _, _ -> }; assertEquals("57", DmNav.composing?.id, "다른 탭에서 답장을 쓰기 시작함"); assertEquals("abc", DmNav.drafts["bob"])
        open("", "57"); DmNav.followDrafts(with("", "57"), with("", null, "보냄")) { _, _ -> }; assertNull(DmNav.composing, "다른 탭에서 보냈거나 그만둠"); assertNull(DmNav.replies["bob"])
        open("", null); DmNav.startReply("bob", "57"); DmNav.followDrafts(with("", null), with("", null)) { _, _ -> }; assertEquals("57", DmNav.composing?.id, "이 탭에서 방금 건 답장은 둔다")
        open("", null); DmNav.startEdit("bob", DmMessage("1", true, "옛 글", 0L)); DmNav.followDrafts(with("", null), with("abc", "57")) { _, _ -> }
        assertEquals("1", DmNav.composing?.id); DmNav.stopCompose(); assertEquals("57", DmNav.composing?.id, "수정이 끝나면 따라온다"); assertEquals("abc", DmNav.drafts["bob"])
        DmNav.leaveCompose(); DmNav.replies.clear(); DmNav.drafts.clear(); DmNav.openPeer = null
    }

    @Test fun aLostMessageComesBackWithItsReply() {
        fun open(peer: String) { DmNav.leaveCompose(); DmNav.replies.clear(); DmNav.drafts.clear(); DmNav.openPeer = peer }
        open("carol"); DmNav.startReply("carol", "9"); DmNav.giveBack("bob", "글", "57"); assertEquals("57", DmNav.replies["bob"], "다른 대화에서 답장 중"); assertEquals("9", DmNav.composing?.id)
        open("bob"); DmNav.startReply("bob", "60"); DmNav.giveBack("bob", "글", "57"); assertEquals("57", DmNav.composing?.id, "다른 글의 답장으로 섞이지 않는다")
        open("bob"); DmNav.startReply("bob", "60"); DmNav.giveBack("bob", "글", null); assertNull(DmNav.composing)
        open("bob"); DmNav.startEdit("bob", DmMessage("1", true, "옛 글", 0L)); DmNav.giveBack("bob", "글", "57"); assertEquals("옛 글", DmNav.drafts["bob"]); DmNav.stopCompose(); assertEquals("글", DmNav.drafts["bob"]); assertEquals("57", DmNav.composing?.id)
        open("carol"); DmNav.replies["bob"] = "60"; DmNav.giveBack("bob", "글", null); assertNull(DmNav.replies["bob"], "닫은 대화의 답장에 붙지 않는다")
        open("bob"); DmNav.drafts["bob"] = "새 글"; DmNav.giveBack("bob", "글", "57"); assertEquals("새 글", DmNav.drafts["bob"]); assertNull(DmNav.composing)
        open("bob"); DmNav.openPeer = null
    }

    @Test fun aDraftSentFromAnotherTabDoesNotComeBackAfterEditing() {
        DmNav.stopCompose(); DmNav.drafts.clear(); DmNav.drafts["bob"] = "보낼 글"
        DmNav.startEdit("bob", DmMessage("1", true, "옛 글", 0L, DmSendState.SENT))
        DmNav.followDrafts(state("보낼 글"), state("", "보낼 글")) { _, _ -> }
        assertEquals("옛 글", DmNav.drafts["bob"]); DmNav.stopCompose()
        assertEquals("", DmNav.drafts["bob"]); DmNav.drafts.clear()
    }
}

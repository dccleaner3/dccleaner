package com.dccleaner.app.ui.guestbook

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuestbookRecipientsTest {
    @Test fun alreadySentPeopleAreSkippedRegardlessOfCase() {
        // 예전 기록엔 대문자가 남아 있을 수 있다(받는 사람은 이제 소문자).
        val r = filterUnsentUsers(listOf("abc", "new1", "def"), setOf("ABC", "Def"))
        assertEquals(listOf("new1"), r.userIdsToSend)
        assertEquals(2, r.skippedCount)
    }

    @Test fun gallogAddressesBecomeIds() {
        assertEquals("abc123", gallogId("https://gallog.dcinside.com/abc123"))
        assertEquals("abc123", gallogId("gallog.dcinside.com/abc123"))
        assertEquals("abc123", gallogId("http://gallog.dcinside.com/ABC123/guestbook"))
        assertEquals("abc123", gallogId("https://m.dcinside.com/gallog/abc123"))
        assertNull(gallogId("abc123"))
        assertNull(gallogId("https://pastebin.com/raw/xyz"))
        assertEquals(listOf("abc123", "def456", "abc123"),
            guestbookRecipientIds(" gallog.dcinside.com/abc123 \n\ndef456\nhttps://gallog.dcinside.com/abc123"))
    }

    @Test fun onlyNonGallogLinksAreListLinks() {
        assertTrue(isListLinkInput("https://pastebin.com/raw/xyz"))
        assertTrue(isListLinkInput("\n  http://example.com/list.txt"))
        assertFalse(isListLinkInput("https://gallog.dcinside.com/abc123"))
        assertFalse(isListLinkInput("gallog.dcinside.com/abc123\nhttps://pastebin.com/raw/xyz"))
        assertFalse(isListLinkInput("abc123"))
        assertFalse(isListLinkInput(""))
        // 목록 링크와 갤로그 주소를 섞으면 명단으로 잘못 불러오지 않고 알린다.
        assertFailsWith<IllegalArgumentException> { parseRawLinks("https://pastebin.com/raw/xyz\nhttps://gallog.dcinside.com/abc123") }
        assertEquals(listOf("https://a.example/1", "https://b.example/2"), parseRawLinks("https://a.example/1\n https://b.example/2 "))
    }

    @Test fun addingKeepsOrderAndDropsDuplicates() {
        assertEquals("a1\nb2\nc3", addGuestbookRecipients("a1\n\nb2\n", listOf("b2", "c3", "a1")))
        assertEquals("abc123\nd4", addGuestbookRecipients("gallog.dcinside.com/abc123", listOf("abc123", "d4")))
        assertEquals("x9", addGuestbookRecipients("", listOf("x9")))
    }

    @Test fun countLabelShowsDroppedDuplicateLines() {
        val ids = guestbookRecipientIds("aa\nbb\naa\ncc\nbb\ngallog.dcinside.com/CC")
        assertEquals("3명 · 중복 3줄 뺌", recipientCountLabel(ids.size, ids.distinct().size))
        assertEquals("2명", recipientCountLabel(2, 2))
        assertEquals("1,200명 · 중복 1,000줄 뺌", recipientCountLabel(2_200, 1_200))
        assertNull(recipientCountLabel(0, 0))
    }

    @Test fun typedIdsAreLowercasedAndOddLinesSkipped() {
        // 직접 쓴 식별코드도 소문자로(보낸 기록과 겹침 판단이 맞게), 식별코드 꼴이 아닌 줄(`/`·`?`·한 글자 등)은 보내지 않는다.
        val input = "ABC123\nabc123\n../guestbook?x=1\na\n닉네임\nok_id\n" + "x".repeat(41)
        assertEquals(listOf("abc123", "abc123", "ok_id"), guestbookRecipientIds(input))
        assertEquals(7, recipientLines(input).size)
        assertEquals("2명 · 중복 1줄 뺌 · 4줄 건너뜀", recipientCountLabel(3, 2, 4))
        assertEquals("3줄 건너뜀", recipientCountLabel(0, 0, 3))
        assertEquals(listOf("aa", "bb"), mergeUserListTexts(listOf("AA\nbb\n", "aa\nhttp://x/y\n")))
    }

    @Test fun sameRecipientsIgnoresOrderAndRepeats() {
        assertTrue(sameRecipients(listOf("a", "b"), listOf("b", "a", "a")))
        assertFalse(sameRecipients(listOf("a", "b"), listOf("a")))
    }
}

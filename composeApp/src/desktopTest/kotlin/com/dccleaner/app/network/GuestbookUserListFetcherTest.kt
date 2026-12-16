package com.dccleaner.app.network

import kotlin.test.Test
import kotlin.test.assertEquals

class GuestbookUserListFetcherTest {
    // 안드로이드는 http 요청을 막으므로 https를 먼저 해 본다.
    @Test fun httpLinksTryHttpsFirst() {
        assertEquals(listOf("https://example.com/list.txt", "http://example.com/list.txt"),
            GuestbookUserListFetcher.listUrlCandidates("http://example.com/list.txt"))
        assertEquals(listOf("https://Example.com/a", "HTTP://Example.com/a"),
            GuestbookUserListFetcher.listUrlCandidates("HTTP://Example.com/a"))
        assertEquals(listOf("https://pastebin.com/raw/x"), GuestbookUserListFetcher.listUrlCandidates("https://pastebin.com/raw/x"))
    }
}

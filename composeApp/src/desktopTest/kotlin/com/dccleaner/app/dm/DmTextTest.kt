package com.dccleaner.app.dm

import com.dccleaner.app.ui.dm.dayLine
import kotlin.test.*

class DmTextTest {
    @Test fun onlyRealEmojiCount() {
        for ((text, count) in listOf("❤️" to 1, "❤" to 1, "👍🏽" to 1, "🇰🇷" to 1, "🇰🇷🇯🇵" to 2, "1️⃣" to 1, "👨‍👩‍👧‍👦" to 1, "🏳️‍🌈" to 1, "❤️‍🔥" to 1, "🏴󠁧󠁢󠁥󠁮󠁧󠁿" to 1, "😂 😂\n😂" to 3, "☺️" to 1, "⭐" to 1, "✌🏻" to 1, "☝🏽" to 1, "✍🏽" to 1, "광\uFE0F" to 0, "광\uFE0F\u200D고\uFE0F" to 0, "\u200B\uFE0F" to 0, "\u2060\uFE0F" to 0,
            "" to 0, " " to 0, "1" to 0, "12" to 0, "ㅋㅋ" to 0, "😂ㅋ" to 0, "★" to 0, "✓" to 0, "🇰" to 0, "a❤️" to 0, "\uD83D" to 0, "👍\u200D" to 0)) assertEquals(count, emojiCount(text), text)
        assertTrue(isReaction("🔥")); assertFalse(isReaction("🔥🔥")); assertFalse(isReaction("좋아")); assertFalse(isReaction("❤️\n"))
    }

    @Test fun theHostIsWhereTheLinkReallyGoes() {
        assertEquals("youtube.com", linkHost("https://www.YouTube.com/watch?v=1"))
        assertEquals("evil.com", linkHost("https://youtube.com@evil.com/a")); assertEquals("evil.com", linkHost("https://evil.com\\@youtube.com/")); assertEquals("evil.com", linkHost("https://evil.com?@youtube.com")); assertEquals("a.kr", linkHost("http://a.kr:80#x"))
    }

    @Test fun aLongFakeHostStillShowsItsEnd() {
        val shown = shownHost("https://www.youtube.com." + "a".repeat(60) + ".evil.com/watch"); assertEquals(40, shown.length); assertTrue(shown.startsWith("…") && shown.endsWith(".evil.com"))
        assertEquals("n.news.naver.com", shownHost("https://n.news.naver.com/a")); assertEquals(1, emojiCount("😂" + "\u200D😂".repeat(5_000)))
    }

    @Test fun youtubeLinksAreRecognised() {
        for (url in listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ", "https://m.youtube.com/watch?app=desktop&v=dQw4w9WgXcQ&t=3", "https://youtu.be/dQw4w9WgXcQ?si=abc", "https://youtube.com/shorts/dQw4w9WgXcQ", "https://www.youtube.com/live/dQw4w9WgXcQ")) assertEquals("dQw4w9WgXcQ", youtubeId(url), url)
        for (url in listOf("https://youtube.com@evil.com/watch?v=dQw4w9WgXcQ", "https://evil.com/youtu.be/dQw4w9WgXcQ", "https://notyoutube.com/watch?v=dQw4w9WgXcQ", "https://youtube.com/@name", "https://youtu.be/short")) assertNull(youtubeId(url), url)
    }

    @Test fun dcAndHomeAddressesAreNotRead() {
        for (url in listOf("https://gall.dcinside.com/board/view/?id=a", "https://dcinside.com", "https://gall.dcinside.com./board", "https:///evil.com/", "http://a.com", "https://localhost/", "https://192.168.0.1/", "https://router/")) assertFalse(mayReadTitle(url), url)
        assertTrue(mayReadTitle("https://n.news.naver.com/a")); assertTrue(mayReadTitle("https://notdcinside.com/"))
    }

    @Test fun titlesComeFromTheSharedTagAndAreCleaned() {
        assertEquals("A & B \"C\" 가", pageTitle("""<head><meta content="x" name="description"><META content='A &amp; B &quot;C&quot; &#xAC00;' property='og:title'/>"""))
        assertEquals("it's", pageTitle("""<meta property="og:title" content="it's">""")); assertEquals("뒤집기", pageTitle("<meta property=og:title content=\"\u202E뒤집기&#0;\n\">"))
        assertNull(pageTitle("""<meta property="og:title:x" content="a"><title>b</title>""")); assertNull(pageTitle("""<meta property="og:title" content=" ">"""))
        assertEquals(79, cleanTitle("가".repeat(79) + "😂")!!.length)
    }

    @Test fun oldKoreanPagesAreReadInTheirOwnEncoding() {
        val page = "<meta charset=\"euc-kr\"><meta property=\"og:title\" content=\"한글 제목\">".toByteArray(charset("euc-kr"))
        assertEquals("한글 제목", pageTitle(String(page, LinkReader.charsetOf(page, "text/html"))))
        assertEquals(Charsets.UTF_8, LinkReader.charsetOf("<p>".toByteArray(), "text/html")); assertEquals(Charsets.UTF_8, LinkReader.charsetOf("<p>".toByteArray(), "text/html; charset=nonsense-1"))
    }

    @Test fun daysAreNamed() {
        val noon = 1_700_000_000_000L; val day = 86_400_000L
        assertEquals(listOf("오늘", "어제"), listOf(dayLine(noon, noon), dayLine(noon - day, noon))); assertEquals("2023년 11월 13일", dayLine(noon - 2 * day, noon))
    }

    @Test fun aNoticeRemembersItsChat() {
        assertEquals(DmChatRef("me", "bob"), DmChatRef.of(DmChatRef("me", "bob").text())); assertNull(DmChatRef.of(null)); assertNull(DmChatRef.of("me"))
    }
}

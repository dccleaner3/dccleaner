package com.dccleaner.app.runtime

import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.model.RestrictedSnapshot
import com.dccleaner.app.recap.looksLikeImage
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebKeptPostsTest {
    // 앱 KeptPosts처럼 남긴 글·남의 글 기억이 다시 열어도(메모리를 비우고 저장소에서 읽어도) 남고, "초기화"한 종류만 지워진다.
    @Test fun keptPostsSurviveReloadAndResetForgetsOneType() = runTest {
        WebKeptPosts.forget("kp1", "posting"); WebKeptPosts.forget("kp1", "comment")
        WebKeptPosts.rememberCounts("kp1", "100", KeptCounts(5, -1, 30))
        WebKeptPosts.rememberOthersPost("kp1", "https://gall.dcinside.com/board/view/?id=a&no=1")
        WebKeptPosts.rememberCounts("kp2", "100", KeptCounts(1, 1, 1))
        WebKeptPosts.dropMemory()
        assertNull(WebKeptPosts.counts("kp1", "100"))
        WebKeptPosts.load()
        assertEquals(KeptCounts(5, -1, 30), WebKeptPosts.counts("kp1", "100"))
        assertTrue(WebKeptPosts.isOthersPost("kp1", "https://gall.dcinside.com/board/view/?id=a&no=1"))
        assertFalse(WebKeptPosts.isOthersPost("kp2", "https://gall.dcinside.com/board/view/?id=a&no=1"))

        WebKeptPosts.forget("kp1", "posting")
        WebKeptPosts.dropMemory()
        WebKeptPosts.load()
        assertNull(WebKeptPosts.counts("kp1", "100"))
        assertTrue(WebKeptPosts.isOthersPost("kp1", "https://gall.dcinside.com/board/view/?id=a&no=1"))
        assertEquals(KeptCounts(1, 1, 1), WebKeptPosts.counts("kp2", "100"))
    }

    @Test fun restrictedSnapshotRoundTripsAndDropsEmptyGalleries() {
        val snapshot = RestrictedSnapshot("task-1", listOf(RestrictedGallery("g1", "갤1", listOf("1", "2")), RestrictedGallery("g2", "갤2", emptyList())),
            mapOf("g1" to true, "*" to false), loginId = "me1")
        val back = decodeWebRestricted(encodeWebRestricted(snapshot))!!
        assertEquals("task-1", back.owner)
        assertEquals(listOf(RestrictedGallery("g1", "갤1", listOf("1", "2"))), back.galleries)
        assertEquals(mapOf("g1" to true, "*" to false), back.answers)
        assertEquals("me1", back.loginId)
        assertEquals(RestrictedSnapshot(), decodeWebRestricted(encodeWebRestricted(RestrictedSnapshot())))
        assertNull(decodeWebRestricted("깨짐"))
        assertNull(decodeWebRestricted(null))
    }

    @Test fun onlyImageBytesPassAsDccon() {
        assertTrue(looksLikeImage("GIF89a....".encodeToByteArray()))
        assertTrue(looksLikeImage(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D)))
        assertTrue(looksLikeImage(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertTrue(looksLikeImage("RIFF\u0000\u0000\u0000\u0000WEBPVP8".encodeToByteArray()))
        assertFalse(looksLikeImage("<html>403</html>".encodeToByteArray()))
        assertFalse(looksLikeImage(ByteArray(0)))
    }
}

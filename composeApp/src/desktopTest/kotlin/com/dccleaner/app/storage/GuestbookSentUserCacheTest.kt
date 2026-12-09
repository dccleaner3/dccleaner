package com.dccleaner.app.storage

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import java.io.File

class GuestbookSentUserCacheTest {
    @Test
    fun cacheBatchTextWritesOneCompletedLinePerUser() {
        assertEquals(
            "user1\nuser2\n",
            cacheBatchText(listOf(" user1 ", "", "user2"))
        )
    }

    @Test
    fun completeCacheLinesDropsPartialLastLineAndDuplicates() {
        assertEquals(
            setOf("user1", "user2"),
            completeCacheLines("user1\nuser2\nuser1\npartial")
        )
    }

    @Test
    fun completeCacheLinesKeepsLastLineWhenBatchIsComplete() {
        assertEquals(
            setOf("user1", "user2"),
            completeCacheLines("user1\nuser2\n")
        )
    }

    @Test
    fun truncatePartialLastLineRepairsFileBeforeNextAppend() {
        val file = File.createTempFile("guestbook-cache", ".txt")
        try {
            file.writeText("user1\nuser2\npartial")

            truncatePartialLastLine(file)
            file.appendText("user3\n")

            assertEquals("user1\nuser2\nuser3\n", file.readText())
        } finally {
            file.delete()
        }
    }

    @Test
    fun recordsAreKeptPerAccountAndClearOnlyTouchesThatAccount() = runBlocking {
        val dir = Files.createTempDirectory("guestbook-cache").toFile()
        try {
            val cache = GuestbookSentUserCache(java.io.File(dir, GuestbookSentUserCache.DIRECTORY_NAME))
            assertEquals(emptySet(), cache.loadUserIds("me"))
            cache.append("me", listOf("a", "b"))
            cache.append("me", listOf("b", "c"))
            cache.append("other", listOf("z"))
            // 다시 만들어도(앱 재시작) 남는다.
            val reopened = GuestbookSentUserCache(java.io.File(dir, GuestbookSentUserCache.DIRECTORY_NAME))
            assertEquals(setOf("a", "b", "c"), reopened.loadUserIds("me"))
            assertEquals(1, reopened.count("other"))
            reopened.clear("me")
            assertEquals(0, reopened.count("me"))
            assertEquals(setOf("z"), reopened.loadUserIds("other"))
            assertEquals(emptySet(), reopened.loadUserIds(""))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun recorderSavesEverySentUserRightAwayAndRetriesAFailedWrite() = runBlocking {
        val dir = Files.createTempDirectory("guestbook-recorder").toFile()
        try {
            val cacheDir = File(dir, GuestbookSentUserCache.DIRECTORY_NAME)
            val recorder = GuestbookSentRecorder(GuestbookSentUserCache(cacheDir), "me")
            recorder.record("a", success = true)
            recorder.record("b", success = false)
            // flush 없이 앱이 죽어도 보낸 사람은 이미 적혀 있다.
            assertEquals(setOf("a"), GuestbookSentUserCache(cacheDir).loadUserIds("me"))

            // 적지 못하면(폴더 자리에 파일) 남겨 두었다가 다음에 같이 적는다.
            cacheDir.deleteRecursively()
            cacheDir.writeText("")
            recorder.record("c", success = true)
            cacheDir.delete()
            recorder.record("d", success = true)
            assertEquals(setOf("c", "d"), GuestbookSentUserCache(cacheDir).loadUserIds("me"))
        } finally {
            dir.deleteRecursively()
        }
    }
}

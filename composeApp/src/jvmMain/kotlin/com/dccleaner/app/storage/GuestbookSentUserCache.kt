package com.dccleaner.app.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * 이 계정으로 방명록을 보내는 데 성공한 식별코드 기록(계정마다 파일 하나, 이름은 계정 아이디 SHA-256).
 * 기기 안에만 둔다. Android는 백업 제외 폴더, PC는 앱 데이터 폴더의 [DIRECTORY_NAME].
 */
class GuestbookSentUserCache(private val cacheDirectory: File) {
    companion object {
        const val DIRECTORY_NAME = "guestbook-sent-users"

        private val fileMutex = Mutex()
    }

    suspend fun loadUserIds(senderId: String): Set<String> = withContext(Dispatchers.IO) {
        if (senderId.isBlank()) return@withContext emptySet()
        fileMutex.withLock {
            val file = cacheFile(senderId)
            if (!file.isFile) {
                emptySet()
            } else {
                completeCacheLines(file.readText(Charsets.UTF_8))
            }
        }
    }

    suspend fun count(senderId: String): Int = loadUserIds(senderId).size

    suspend fun append(senderId: String, userIds: Collection<String>): Boolean =
        withContext(Dispatchers.IO) {
            if (senderId.isBlank() || userIds.isEmpty()) return@withContext true
            fileMutex.withLock {
                try {
                    if (!cacheDirectory.exists() && !cacheDirectory.mkdirs()) {
                        error("방명록 캐시 디렉터리를 만들지 못했어요.")
                    }
                    val file = cacheFile(senderId)
                    truncatePartialLastLine(file)
                    file.appendText(
                        cacheBatchText(userIds),
                        Charsets.UTF_8
                    )
                    true
                } catch (_: Exception) {
                    false
                }
            }
        }

    suspend fun clear(senderId: String): Boolean = withContext(Dispatchers.IO) {
        if (senderId.isBlank()) return@withContext true
        fileMutex.withLock {
            val file = cacheFile(senderId)
            !file.exists() || file.delete()
        }
    }

    private fun cacheFile(senderId: String): File =
        File(cacheDirectory, "${senderId.sha256()}.txt")
}

/**
 * 방명록을 보낼 때마다 받은 사람을 바로 적는다(앱이 죽어도 이미 받은 사람에게 다시 보내지 않게). 한 줄 덧붙이기라 비용은 작다.
 * 적지 못한 사람은 남겨 두었다가 다음 성공 때·[flush]에서 다시 적는다.
 */
class GuestbookSentRecorder(private val cache: GuestbookSentUserCache, private val senderId: String) {
    private val unsaved = ArrayList<String>()

    suspend fun record(userId: String, success: Boolean) {
        if (!success || senderId.isBlank()) return
        unsaved += userId
        flush()
    }

    suspend fun flush() = withContext(NonCancellable) {
        if (unsaved.isNotEmpty() && cache.append(senderId, unsaved)) unsaved.clear()
    }
}

internal fun completeCacheLines(content: String): Set<String> {
    val completeContent = if (content.endsWith('\n')) {
        content
    } else {
        content.substringBeforeLast('\n', missingDelimiterValue = "")
    }
    return completeContent.lineSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .toHashSet()
}

internal fun cacheBatchText(userIds: Collection<String>): String =
    userIds.asSequence()
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .joinToString(separator = "\n", postfix = "\n")

internal fun truncatePartialLastLine(file: File) {
    if (!file.isFile || file.length() == 0L) return
    RandomAccessFile(file, "rw").use { randomAccessFile ->
        val lastIndex = randomAccessFile.length() - 1
        randomAccessFile.seek(lastIndex)
        if (randomAccessFile.readByte().toInt() == '\n'.code) return

        var index = lastIndex - 1
        while (index >= 0) {
            randomAccessFile.seek(index)
            if (randomAccessFile.readByte().toInt() == '\n'.code) {
                randomAccessFile.setLength(index + 1)
                return
            }
            index--
        }
        randomAccessFile.setLength(0)
    }
}

private fun String.sha256(): String =
    MessageDigest.getInstance("SHA-256")
        .digest(toByteArray(Charsets.UTF_8))
        .joinToString(separator = "") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }

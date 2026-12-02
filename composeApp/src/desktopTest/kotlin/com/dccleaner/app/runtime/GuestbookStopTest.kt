package com.dccleaner.app.runtime

import com.dccleaner.app.network.GuestbookSendResult
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class GuestbookStopTest {
    @Test fun stopFinishesTheCurrentRequestAndKeepsItsResult() = runBlocking {
        var stop = false
        val sent = mutableListOf<String>()
        val recorded = mutableListOf<String>()
        val result = GuestbookExecutionRunner.run(
            userIds = listOf("a", "b", "c", "d"),
            message = "안녕",
            // 둘째 요청을 보내는 도중에 보내기 중단을 누른다.
            send = { id, _ -> sent += id; if (id == "b") stop = true; sentIf(id != "a") },
            onResult = { id, _ -> recorded += id },
            shouldStop = { stop }
        )
        assertEquals(listOf("a", "b"), sent)
        assertEquals(listOf("a", "b"), recorded)
        assertEquals(GuestbookExecutionProgress(done = 2, total = 4, successCount = 1, failCount = 1, failedIds = listOf("a"), failReasons = mapOf("x" to 1)), result)
    }

    @Test fun recordsWhichIdsFailedInOrder() = runBlocking {
        val progress = mutableListOf<GuestbookExecutionProgress>()
        val result = GuestbookExecutionRunner.run(
            userIds = listOf("a", "b", "c", "d"),
            message = "안녕",
            send = { id, _ -> sentIf(id == "b" || id == "d") },
            onProgress = { progress += it }
        )
        assertEquals(listOf("a", "c"), result.failedIds)
        assertEquals(2, result.failCount)
        // 진행 중에도 그때까지 실패한 사람만 담긴다(앱이 진행만 받아도 끝난 뒤 목록을 안다).
        assertEquals(listOf(emptyList(), listOf("a"), listOf("a"), listOf("a", "c"), listOf("a", "c")), progress.map { it.failedIds })
    }

    private fun sentIf(ok: Boolean): GuestbookSendResult = if (ok) GuestbookSendResult.Sent else GuestbookSendResult.Failed("x")
}

package com.dccleaner.app.runtime

import com.dccleaner.app.network.GuestbookSendResult

data class GuestbookExecutionProgress(
    val done: Int,
    val total: Int,
    val successCount: Int,
    val failCount: Int,
    /** 다시 보낼 만한 실패 식별코드(보낸 순서). 방명록을 막아 둔 사람은 다시 보내도 실패라 뺀다(사용자 2026-11-23). */
    val failedIds: List<String> = emptyList(),
    /** 실패 이유 → 사람 수(처음 나온 순서). 확인 못 한 사람도 실패로 센다. */
    val failReasons: Map<String, Int> = emptyMap(),
    /** 연달아 실패해 스스로 멈췄으면 마지막 실패 이유. */
    val autoStopReason: String? = null
)

/** 방명록 보내기가 끝났을 때 알림의 제목과 내용. 끝까지 못 보냈으면(그만 보내기·로그아웃·연달아 실패) 멈췄다고 한다. */
fun guestbookResultNotice(done: Int, total: Int, successCount: Int, failCount: Int, autoStopped: Boolean): Pair<String, String> {
    val counts = "성공 ${successCount}명 · 실패 ${failCount}명"
    return when {
        autoStopped -> "방명록 보내기를 멈췄어요" to "연달아 실패했어요 · $counts"
        done < total -> "방명록 보내기를 멈췄어요" to counts
        else -> "방명록을 다 보냈어요" to counts
    }
}

object GuestbookExecutionRunner {
    /** 내 계정 쪽 문제(로그인 풀림·제한·디시 답이 바뀜)로 보고 멈추는 연속 실패 수. */
    const val MAX_CONSECUTIVE_FAILURES = 10

    /**
     * [shouldStop]이 true가 되면 보내던 요청까지만 마치고 멈춘다(그만 보내기). 취소와 달리 보낸 결과·보낸 기록이 빠지지 않는다.
     * 받는 사람이 막아 둔 것 말고 실패가 [MAX_CONSECUTIVE_FAILURES]명 이어지면 스스로 멈춘다([GuestbookExecutionProgress.autoStopReason]).
     * 멈추면 결과의 done이 total보다 작다. [onResult]의 success는 디시가 성공이라고 답한 때만 true다.
     */
    suspend fun run(
        userIds: List<String>,
        message: String,
        send: suspend (userId: String, message: String) -> GuestbookSendResult,
        onResult: suspend (userId: String, success: Boolean) -> Unit = { _, _ -> },
        shouldStop: () -> Boolean = { false },
        onProgress: (GuestbookExecutionProgress) -> Unit = {}
    ): GuestbookExecutionProgress = deleteEngineHost().duringGallogWork {
        var progress = GuestbookExecutionProgress(
            done = 0,
            total = userIds.size,
            successCount = 0,
            failCount = 0
        )
        onProgress(progress)
        var streak = 0

        for (userId in userIds) {
            if (shouldStop()) break
            val result = send(userId, message)
            val success = result == GuestbookSendResult.Sent
            onResult(userId, success)
            val reason = failureReason(result)
            streak = nextFailureStreak(streak, result)
            progress = progress.copy(
                done = progress.done + 1,
                successCount = progress.successCount + if (success) 1 else 0,
                failCount = progress.failCount + if (success) 0 else 1,
                failedIds = if (success || (result as? GuestbookSendResult.Failed)?.recipientRefused == true) progress.failedIds
                else progress.failedIds + userId,
                failReasons = if (reason == null) progress.failReasons
                else progress.failReasons + (reason to (progress.failReasons[reason] ?: 0) + 1),
                // 마지막 사람이면 멈출 것이 없어 끝난 것으로 둔다.
                autoStopReason = reason.takeIf { streak >= MAX_CONSECUTIVE_FAILURES && progress.done + 1 < userIds.size }
            )
            onProgress(progress)
            if (progress.autoStopReason != null) break
        }

        progress
    }
}

internal fun failureReason(result: GuestbookSendResult): String? = when (result) {
    GuestbookSendResult.Sent -> null
    is GuestbookSendResult.Failed -> result.reason
    is GuestbookSendResult.Unknown -> result.reason
}

/** 성공이면 0으로, 받는 사람이 막아 둔 것은 그대로(내 계정 문제가 아님), 그 밖 실패는 1 늘린다. */
internal fun nextFailureStreak(streak: Int, result: GuestbookSendResult): Int = when (result) {
    GuestbookSendResult.Sent -> 0
    is GuestbookSendResult.Failed -> if (result.recipientRefused) streak else streak + 1
    is GuestbookSendResult.Unknown -> streak + 1
}

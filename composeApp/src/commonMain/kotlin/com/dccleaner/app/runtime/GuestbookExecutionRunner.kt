package com.dccleaner.app.runtime

import com.dccleaner.app.network.GuestbookSendResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class GuestbookExecutionProgress(
    val done: Int,
    val total: Int,
    val successCount: Int,
    val failCount: Int,
    /** 다시 보낼 만한 실패 식별코드(보낸 순서). 방명록을 막아 뒀거나 탈퇴한 사람은 다시 보내도 실패라 뺀다(사용자 2026-11-23). */
    val failedIds: List<String> = emptyList(),
    /** 실패 이유 → 사람 수(처음 나온 순서). 확인 못 한 사람도 실패로 센다. */
    val failReasons: Map<String, Int> = emptyMap(),
    /** 스스로 멈췄으면 그 이유. */
    val autoStopReason: String? = null
)

/** 방명록 보내기가 끝났을 때 알림의 제목과 내용. 끝까지 못 보냈으면(그만 보내기·로그아웃·연결 끊김) 멈췄다고 한다. */
fun guestbookResultNotice(done: Int, total: Int, successCount: Int, failCount: Int, autoStopReason: String?): Pair<String, String> {
    val counts = "성공 ${successCount}명 · 실패 ${failCount}명"
    return when {
        autoStopReason == GuestbookExecutionRunner.GALLOG_BLOCKED_REASON -> "방명록 보내기를 멈췄어요" to "디시가 오래 막고 있어요 · $counts"
        autoStopReason == GuestbookExecutionRunner.LOGIN_LOST_REASON -> "방명록 보내기를 멈췄어요" to "로그인이 풀렸어요 · $counts"
        autoStopReason != null -> "방명록 보내기를 멈췄어요" to "디시에 연결되지 않아요 · $counts"
        done < total -> "방명록 보내기를 멈췄어요" to counts
        else -> "방명록을 다 보냈어요" to counts
    }
}

/** 방명록 보내기가 끊긴 연결이 이어지길 기다리는 중인지(화면 안내용). */
internal val guestbookOffline = MutableStateFlow(false)

/** 풀린 로그인을 앱이 다시 하는 중인지(화면 안내용). 아이폰판은 다시 로그인하지 않아 늘 false다. */
internal val reloggingIn = MutableStateFlow(false)

object GuestbookExecutionRunner {
    /** 답을 기다리지 않고 이 간격으로 보낸다: 답이 느린 인터넷에서도 속도가 비슷하게(사용자 2026-12-24 "0.1초"). */
    const val SEND_GAP_MILLIS = 100L
    /** 답을 기다리는 요청의 최대 수. */
    const val MAX_IN_FLIGHT = 5
    /** 실패(탈퇴·막아 둠 빼고)가 이만큼 이어지면 연결과 로그인을 본다. */
    private const val FIRST_CHECK = 3
    /** 탈퇴·막아 둠만 이어져도 이만큼이면 본다. 한 번 보고 괜찮았으면 이만큼 더 보내기 전에는 다시 안 본다: 자주 열면 디시가 갤로그를 막는다(사용자 2026-12-24 "100회마다"). */
    internal const val CHECK_GAP = 100
    /** 기다려도 연결되지 않아 멈춘 이유. */
    const val NO_ANSWER_REASON = "디시에 연결되지 않음"
    /** 로그인이 풀렸고 다시 로그인하지 못해 멈춘 이유. */
    const val LOGIN_LOST_REASON = "로그인이 풀림"
    /** 갤로그 막힘을 기다린 뒤에도 잇달아 막혀 멈춘 이유. */
    const val GALLOG_BLOCKED_REASON = "디시가 갤로그를 막음"

    /**
     * [shouldStop]이 true가 되면 이미 나간 요청(최대 [MAX_IN_FLIGHT]개)까지만 마치고 멈춘다(그만 보내기). 취소와 달리 보낸 결과·보낸 기록이 빠지지 않는다.
     * 실패가 이어져도 다음 사람에게 계속 보낸다(사용자 2026-12-24). 연결이 끝내 안 되거나 로그인이 풀렸을 때만 스스로 멈춘다([GuestbookExecutionProgress.autoStopReason]).
     * 디시가 갤로그를 막았으면 풀릴 때까지 기다렸다 다음 사람부터 이어 보낸다(잇달아 [GALLOG_BLOCK_WAITS]번 넘게 막히면 멈춤).
     * 멈추면 결과의 done이 total보다 작다. [onResult]의 success는 디시가 성공이라고 답한 때만 true다.
     * [onResult]는 답이 온 순서로 하나씩, [onProgress]는 보낸 순서로 불린다.
     */
    suspend fun run(
        userIds: List<String>,
        message: String,
        send: suspend (userId: String, message: String) -> GuestbookSendResult,
        onResult: suspend (userId: String, success: Boolean) -> Unit = { _, _ -> },
        shouldStop: () -> Boolean = { false },
        /** 막힘을 기다린 뒤 정말 풀렸는지 갤로그를 읽어 본다(막힌 기록이 없으면 아무것도 안 함). 아직 막혀 있으면 이 사람에게 보내지 않고 다시 기다린다. */
        checkOpen: suspend () -> Unit = {},
        /** 내 갤로그가 열리는지. 실패가 이어질 때 연결·디시 장애인지 가린다. */
        connected: suspend () -> Boolean = { true },
        /** 로그인이 살아 있는지. false면 풀렸고 다시 로그인하지도 못한 것이고, null(로그인 서버가 안 됨)이면 연결이 끊긴 것처럼 기다린다. */
        loginAlive: suspend () -> Boolean? = { true },
        sendGapMillis: Long = SEND_GAP_MILLIS,
        outageDelayBase: Long = 3_000L,
        onProgress: (GuestbookExecutionProgress) -> Unit = {}
    ): GuestbookExecutionProgress = deleteEngineHost().let { host -> host.duringGallogWork {
        var progress = GuestbookExecutionProgress(
            done = 0,
            total = userIds.size,
            successCount = 0,
            failCount = 0
        )
        onProgress(progress)
        var blockWaits = 0

        var stopReason: String? = null
        val recording = Mutex()
        // 마지막 성공·확인 뒤 이어진 실패: 받는 사람 탓이 아닌 것, 전부, 그리고 탈퇴로 답한 사람(디시 장애였으면 다시 보낼 명단에 넣는다).
        var suspectRun = 0
        var failureRun = 0
        var checkedAt: Int? = null
        // 답을 못 받은 수. 성공한 뒤에 이어지면 끊긴 것이라 [CHECK_GAP]을 안 기다리고 바로 본다.
        var unknownRun = 0
        var sentSinceCheck = false
        val goneRun = mutableListOf<String>()
        val inFlight = ArrayDeque<Pair<String, Deferred<GuestbookSendResult>>>()

        // 보낸 순서대로 센다: 남은 명단을 done으로 자른다.
        suspend fun takeOldest() {
            val (userId, sending) = inFlight.removeFirst()
            val result = sending.await()
            val success = result == GuestbookSendResult.Sent
            val reason = failureReason(result)
            val refused = (result as? GuestbookSendResult.Failed)?.recipientRefused == true
            if (success) {
                blockWaits = 0
                suspectRun = 0
                failureRun = 0
                sentSinceCheck = true
            } else {
                failureRun++
                if (!refused) suspectRun++
            }
            unknownRun = if (result is GuestbookSendResult.Unknown) unknownRun + 1 else 0
            if (reason == LOGIN_LOST_REASON) stopReason = reason
            if (reason == GuestbookSendResult.RECIPIENT_GONE_REASON) goneRun += userId
            else if (result !is GuestbookSendResult.Unknown) goneRun.clear()
            progress = progress.copy(
                done = progress.done + 1,
                successCount = progress.successCount + if (success) 1 else 0,
                failCount = progress.failCount + if (success) 0 else 1,
                failedIds = if (success || refused) progress.failedIds
                else progress.failedIds + userId,
                failReasons = if (reason == null) progress.failReasons
                else progress.failReasons + (reason to (progress.failReasons[reason] ?: 0) + 1)
            )
            onProgress(progress)
        }

        /** 끊겼으면 이어질 때까지 기다리고, 끝내 안 되거나 로그인이 풀렸으면 멈춘다. */
        suspend fun checkConnection() {
            while (inFlight.isNotEmpty()) takeOldest()
            if (stopReason != null || host.gallogBlockedStopMessage() != null) return
            var attempt = 0
            while (true) {
                if (connected()) {
                    if (shouldStop()) return
                    val alive = loginAlive()
                    if (alive == true) break
                    if (alive == false) { stopReason = LOGIN_LOST_REASON; return }
                }
                if (attempt == 0 && goneRun.isNotEmpty()) {
                    progress = progress.copy(failedIds = progress.failedIds + goneRun)
                    goneRun.clear()
                    onProgress(progress)
                }
                if (attempt >= LIST_READ_RETRIES) { stopReason = NO_ANSWER_REASON; return }
                var left = outageDelayMillis(attempt++, outageDelayBase)
                guestbookOffline.value = true
                try {
                    while (left > 0 && !shouldStop()) { delay(minOf(left, 1_000L)); left -= 1_000L }
                } finally { guestbookOffline.value = false }
                if (shouldStop() || host.gallogBlockedStopMessage() != null) return
            }
            checkedAt = progress.done.takeIf { attempt == 0 }
            suspectRun = 0
            failureRun = 0
            unknownRun = 0
            sentSinceCheck = false
            goneRun.clear()
        }

        coroutineScope {
            for (userId in userIds) {
                // 막힌 적 있으면 한 명씩.
                while (inFlight.isNotEmpty() && (inFlight.first().second.isCompleted || inFlight.size >=
                        if (host.gallogSlowed) 1 else MAX_IN_FLIGHT)) takeOldest()
                val due = (suspectRun >= FIRST_CHECK || failureRun >= CHECK_GAP) && progress.done - (checkedAt ?: -CHECK_GAP) >= CHECK_GAP
                if ((due || sentSinceCheck && unknownRun >= FIRST_CHECK) && !shouldStop()) checkConnection()
                // 앞사람 답을 기다린 뒤에 봐야 그사이 문을 쥔 요청(막힘 확인 등)이 끝난 다음 막힘·그만 보내기를 본다.
                host.awaitGallogTurn()
                if (stopReason != null) break
                if (!shouldStop()) checkOpen()
                while (host.gallogBlockedStopMessage() != null && !shouldStop() && ++blockWaits <= GALLOG_BLOCK_WAITS) {
                    while (host.gallogBlockedStopMessage() != null && !shouldStop()) delay(1_000)
                    if (!shouldStop()) checkOpen()
                }
                if (shouldStop()) break
                if (blockWaits > GALLOG_BLOCK_WAITS) {
                    stopReason = GALLOG_BLOCKED_REASON
                    break
                }
                inFlight += userId to async(start = CoroutineStart.UNDISPATCHED) {
                    send(userId, message).also {
                        // 앞사람 답이 늦어도 바로 적는다: 그사이 취소되면 성공한 사람에게 또 보내게 된다.
                        withContext(NonCancellable) { recording.withLock { onResult(userId, it == GuestbookSendResult.Sent) } }
                    }
                }
                delay(sendGapMillis)
            }
            while (inFlight.isNotEmpty()) takeOldest()
        }
        // 탈퇴로 끝났는데 디시 장애였으면 다시 보낼 명단에 남긴다(명단이 비워지지 않게).
        if (stopReason == null && progress.done == userIds.size && goneRun.isNotEmpty() && host.gallogBlockedStopMessage() == null && !connected()) {
            progress = progress.copy(failedIds = progress.failedIds + goneRun)
            onProgress(progress)
        }
        // 마지막 사람까지 보냈으면 멈출 것이 없어 끝난 것으로 둔다.
        if (stopReason != null && progress.done < userIds.size) {
            progress = progress.copy(autoStopReason = stopReason)
            onProgress(progress)
        }

        progress
    } }
}

internal fun failureReason(result: GuestbookSendResult): String? = when (result) {
    GuestbookSendResult.Sent -> null
    is GuestbookSendResult.Failed -> result.reason
    is GuestbookSendResult.Unknown -> result.reason
}

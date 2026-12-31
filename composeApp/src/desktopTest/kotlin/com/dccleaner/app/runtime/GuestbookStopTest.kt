package com.dccleaner.app.runtime

import com.dccleaner.app.network.GuestbookSendResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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

    /** 앞사람 답이 늦는 사이 취소돼도 이미 성공한 사람은 보낸 기록에 남는다(다시 보내면 두 번 간다). */
    @Test fun cancellingKeepsTheOnesAlreadyAnswered() = runBlocking {
        val recorded = mutableListOf<String>()
        val job = launch {
            GuestbookExecutionRunner.run(listOf("slow", "b", "c"), "안녕",
                send = { id, _ -> if (id == "slow") awaitCancellation() else GuestbookSendResult.Sent },
                onResult = { id, _ -> recorded += id }, sendGapMillis = 5)
        }
        withTimeout(5_000) { while (recorded.size < 2) delay(5) }
        job.cancelAndJoin()
        assertEquals(listOf("b", "c"), recorded)
    }

    /** 인터넷이 잠깐 끊겨도 멈추지 않고 기다렸다 이어 보낸다. 모르는 사람에게 다시 보내지는 않는다. */
    @Test fun aShortOutageWaitsInsteadOfStopping() = runBlocking {
        var asked = 0
        val sent = mutableListOf<String>()
        val result = GuestbookExecutionRunner.run((1..30).map { "u$it" }, "안녕",
            send = { id, _ -> sent += id; if (sent.size > 4 && asked < 3) GuestbookSendResult.Unknown("연결") else GuestbookSendResult.Sent },
            connected = { ++asked >= 3 }, sendGapMillis = 1, outageDelayBase = 1)
        assertEquals(null, result.autoStopReason)
        assertEquals(30, result.done)
        assertEquals(30, sent.distinct().size)
        assertEquals(30, sent.size)
        assertEquals(result.failCount, result.failedIds.size)
    }

    @Test fun anEndlessOutageStopsWithTheRestUnsent() = runBlocking {
        val result = GuestbookExecutionRunner.run((1..30).map { "u$it" }, "안녕",
            send = { _, _ -> GuestbookSendResult.Unknown("연결") }, connected = { false }, sendGapMillis = 1, outageDelayBase = 1)
        assertEquals(GuestbookExecutionRunner.NO_ANSWER_REASON, result.autoStopReason)
        assertEquals(true, result.done < 10)
    }

    /** 탈퇴 답이 몰려도 디시가 정상이면 끝까지 보내고, 디시 장애였으면 다시 보낼 명단에 남긴다. */
    @Test fun manyGoneAnswersAreCheckedAgainstAnOutage() = runBlocking {
        val gone = GuestbookSendResult.Failed(GuestbookSendResult.RECIPIENT_GONE_REASON, recipientRefused = true)
        suspend fun run(connected: Boolean) = GuestbookExecutionRunner.run((1..250).map { "u$it" }, "안녕",
            send = { _, _ -> gone }, connected = { connected }, sendGapMillis = 1, outageDelayBase = 1)
        assertEquals(250 to emptyList<String>(), run(true).let { it.done to it.failedIds })
        // 100명이 안 되는 짧은 명단도 장애였으면 비워지지 않는다.
        for (n in listOf(1, 60)) assertEquals(n, GuestbookExecutionRunner.run((1..n).map { "u$it" }, "안녕", send = { _, _ -> gone }, connected = { false }, sendGapMillis = 0).failedIds.size)
        val down = run(false)
        assertEquals(GuestbookExecutionRunner.NO_ANSWER_REASON, down.autoStopReason)
        assertEquals(down.done, down.failedIds.size)
    }

    /** 갤로그는 처음 몇 명에서 한 번, 그 뒤엔 100명마다만 연다(자주 열면 디시가 막는다). */
    @Test fun theGallogIsOpenedOnlyOnceInAHundredFailures() = runBlocking {
        var opened = 0
        val result = GuestbookExecutionRunner.run((1..350).map { "u$it" }, "안녕",
            send = { _, _ -> GuestbookSendResult.Failed("도배") }, connected = { opened++; true }, sendGapMillis = 0)
        assertEquals(350, result.done)
        assertEquals(4, opened)
    }

    /** 성공이 섞여도 자주 열지 않고, 그만 보내기를 누른 뒤에는 열지 않는다. */
    @Test fun mixedResultsDoNotOpenTheGallogOverAndOver() = runBlocking {
        var opened = 0
        GuestbookExecutionRunner.run((1..200).map { "u$it" }, "안녕", connected = { opened++; true }, sendGapMillis = 0,
            send = { id, _ -> if (id.drop(1).toInt() % 5 == 0) GuestbookSendResult.Sent else GuestbookSendResult.Failed("도배") })
        assertEquals(2, opened)
        var stop = false
        opened = 0
        GuestbookExecutionRunner.run((1..50).map { "u$it" }, "안녕", connected = { opened++; true }, sendGapMillis = 0, shouldStop = { stop },
            send = { id, _ -> if (id == "u3") stop = true; GuestbookSendResult.Failed("도배") })
        assertEquals(0, opened)
    }

    /** 한 번 확인한 직후에 끊겨도 100명을 헛보내지 않고 기다렸다 이어 보낸다. */
    @Test fun anOutageSoonAfterACheckIsNoticed() = runBlocking {
        var up = true
        var looks = 0
        val result = GuestbookExecutionRunner.run((1..80).map { "u$it" }, "안녕", sendGapMillis = 1, outageDelayBase = 1,
            connected = { if (!up && ++looks == 3) up = true; up },
            send = { id, _ -> val n = id.drop(1).toInt(); if (n == 30) up = false
                if (n <= 3) GuestbookSendResult.Failed("도배") else if (!up) GuestbookSendResult.Unknown() else GuestbookSendResult.Sent })
        assertEquals(80, result.done)
        assertEquals(true, result.failCount <= 3 + 3 + GuestbookExecutionRunner.MAX_IN_FLIGHT, "${result.failCount}")
    }

    /** 로그인이 풀려 되살리지 못하면 몇 명 만에 멈추고, 실패한 사람과 남은 사람이 명단에 남는다. */
    @Test fun aLostLoginStopsSoon() = runBlocking {
        val result = GuestbookExecutionRunner.run((1..50).map { "u$it" }, "안녕",
            send = { _, _ -> GuestbookSendResult.Failed("권한이 없습니다.") }, loginAlive = { false }, sendGapMillis = 1)
        assertEquals(GuestbookExecutionRunner.LOGIN_LOST_REASON, result.autoStopReason)
        assertEquals(true, result.done <= 3 + GuestbookExecutionRunner.MAX_IN_FLIGHT, "${result.done}")
        assertEquals(result.done, result.failedIds.size)
        assertEquals(null, usersAfterSend(result))
    }

    /** 다른 갤로그 요청이 문을 쥔 사이 그만 보내기를 누르면 줄 선 사람 없이 멈춘다. */
    @Test fun nobodyQueuesWhileAnotherRequestHoldsTheGate() = runBlocking {
        var stop = false
        val sent = mutableListOf<String>()
        val holding = CompletableDeferred<Unit>()
        val other = launch { GallogWork.gate.pass { holding.complete(Unit); delay(200); stop = true } }
        holding.await()
        GuestbookExecutionRunner.run(listOf("a", "b"), "안녕", { id, _ -> sent += id; GuestbookSendResult.Sent }, shouldStop = { stop }, sendGapMillis = 5)
        other.join()
        assertEquals(emptyList(), sent)
    }

    /** 답 대기가 가득 차 기다리는 사이 다른 요청이 문을 쥐고, 그동안 그만 보내기를 누른 경우. */
    @Test fun nobodyQueuesWhenTheGateIsTakenWhileWaitingForAnswers() = runBlocking {
        var stop = false
        val sent = mutableListOf<String>()
        val answers = List(5) { CompletableDeferred<Unit>() }
        val run = launch {
            GuestbookExecutionRunner.run((0..6).map { "$it" }, "안녕",
                { id, _ -> sent += id; answers.getOrNull(id.toInt())?.await(); GuestbookSendResult.Sent }, shouldStop = { stop }, sendGapMillis = 5)
        }
        withTimeout(5_000) { while (sent.size < 5) delay(5) }
        val holding = CompletableDeferred<Unit>()
        launch { GallogWork.gate.pass { holding.complete(Unit); delay(200); stop = true } }
        holding.await()
        answers.forEach { it.complete(Unit) }
        run.join()
        assertEquals(5, sent.size)
    }

    private fun sentIf(ok: Boolean): GuestbookSendResult = if (ok) GuestbookSendResult.Sent else GuestbookSendResult.Failed("x")
}

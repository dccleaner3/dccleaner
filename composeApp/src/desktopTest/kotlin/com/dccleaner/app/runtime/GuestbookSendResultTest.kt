package com.dccleaner.app.runtime

import com.dccleaner.app.network.GuestbookSendResult
import com.dccleaner.app.network.GuestbookSendResult.Failed
import com.dccleaner.app.network.GuestbookSendResult.Sent
import com.dccleaner.app.network.GuestbookSendResult.Unknown
import com.dccleaner.app.network.judgeGuestbookWriteResponse
import com.dccleaner.app.ui.dialog.guestbookFailReasonLines
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GuestbookSendResultTest {
    @Test fun judgesDcBodiesNotJustHttpStatus() {
        // 예전 봇 로그에 찍힌 실제 응답 두 가지(둘 다 HTTP 200).
        assertEquals(Sent, judgeGuestbookWriteResponse(200, """{"result":"success"}"""))
        assertEquals(
            Failed(GuestbookSendResult.RECIPIENT_REFUSED_REASON, recipientRefused = true),
            judgeGuestbookWriteResponse(200, """{"result":"fail","msg":"허용된 사용자만 방명록을 작성할 수 있습니다."}""")
        )
        // 다른 실패는 디시 문구를 그대로 이유로 보여 준다.
        assertEquals(Failed("디시 답: 로그인 후 이용해 주세요."), judgeGuestbookWriteResponse(200, """{"result":"fail","msg":" 로그인 후 이용해 주세요. "}"""))
        assertEquals(Failed(GuestbookSendResult.FAILED_WITHOUT_MESSAGE), judgeGuestbookWriteResponse(200, """{"result":"fail"}"""))
    }

    @Test fun unexpectedAnswersAreNeverCountedAsSent() {
        assertEquals(Unknown(), judgeGuestbookWriteResponse(200, "<html>로그인</html>"))
        assertEquals(Unknown(), judgeGuestbookWriteResponse(200, ""))
        assertEquals(Unknown(), judgeGuestbookWriteResponse(200, """{"result":true}"""))
        assertEquals(Unknown(), judgeGuestbookWriteResponse(200, """{"result":{"a":1}}"""))
        assertEquals(Unknown(), judgeGuestbookWriteResponse(200, "[1]"))
        assertEquals(Unknown(), judgeGuestbookWriteResponse(500, """{"result":"success"}"""))
    }

    /** 실패가 이어져도 끝까지 보내고 왜 실패했는지 남긴다(사용자 2026-12-24). */
    @Test fun failuresInARowNeverStopTheRest() = runBlocking {
        for (bad in listOf(Failed("도배"), Unknown())) {
            val sent = mutableListOf<String>()
            val result = GuestbookExecutionRunner.run((1..60).map { "u$it" }, "안녕", sendGapMillis = 0,
                send = { id, _ -> sent += id; if (id == "u1") Sent else if (id == "u2") Failed("막음", recipientRefused = true) else bad })
            assertEquals(60, sent.size)
            assertEquals(60, result.done)
            assertNull(result.autoStopReason)
            assertEquals((3..60).map { "u$it" }, result.failedIds)
        }
    }

    @Test fun successInTheMiddleResetsTheStreak() = runBlocking {
        val ids = (1..40).map { "u$it" }
        val result = GuestbookExecutionRunner.run(
            userIds = ids,
            message = "안녕",
            send = { id, _ -> if (id.removePrefix("u").toInt() % 9 == 0) Sent else Unknown() }
        )
        assertEquals(40, result.done)
        assertNull(result.autoStopReason)
        assertEquals(4, result.successCount)
        assertEquals(mapOf(GuestbookSendResult.UNKNOWN_REASON to 36), result.failReasons)
    }

    @Test fun reasonLinesShowTheBiggestFirstAndFoldTheRest() {
        assertEquals(listOf("b" to 3, "a" to 1), guestbookFailReasonLines(mapOf("a" to 1, "b" to 3)))
        assertEquals(
            listOf("d" to 9, "c" to 5, "그 밖의 이유" to 4),
            guestbookFailReasonLines(mapOf("a" to 1, "b" to 2, "c" to 5, "d" to 9, "e" to 1))
        )
    }
}

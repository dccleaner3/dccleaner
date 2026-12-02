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
        assertEquals(Failed("로그인 후 이용해 주세요."), judgeGuestbookWriteResponse(200, """{"result":"fail","msg":" 로그인 후 이용해 주세요. "}"""))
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

    @Test fun streakIgnoresRecipientsWhoBlockedGuestbook() {
        val refused = Failed("막음", recipientRefused = true)
        assertEquals(0, nextFailureStreak(5, Sent))
        assertEquals(5, nextFailureStreak(5, refused))
        assertEquals(6, nextFailureStreak(5, Failed("도배")))
        assertEquals(6, nextFailureStreak(5, Unknown()))
    }

    @Test fun stopsAfterTenFailuresInARowAndShowsWhy() = runBlocking {
        val ids = (1..30).map { "u$it" }
        val sent = mutableListOf<String>()
        val recorded = mutableListOf<String>()
        // u1 성공, u2 막아 둔 사람, u3부터는 로그인이 풀린 것처럼 실패. 막아 둔 사람은 연속 실패에 넣지 않는다.
        val result = GuestbookExecutionRunner.run(
            userIds = ids,
            message = "안녕",
            send = { id, _ ->
                sent += id
                when (id) {
                    "u1" -> Sent
                    "u2", "u5" -> Failed("막음", recipientRefused = true)
                    else -> Failed("로그인 후 이용해 주세요.")
                }
            },
            onResult = { id, ok -> if (ok) recorded += id }
        )
        // u3,u4,u6..u13 = 실패 10명 → u13 뒤에 멈춤.
        assertEquals(ids.take(13), sent)
        assertEquals(listOf("u1"), recorded)
        assertEquals("로그인 후 이용해 주세요.", result.autoStopReason)
        assertEquals(13, result.done)
        assertEquals(1, result.successCount)
        assertEquals(12, result.failCount)
        assertEquals(mapOf("막음" to 2, "로그인 후 이용해 주세요." to 10), result.failReasons)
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

    @Test fun tenthFailureOnTheLastPersonIsJustTheEnd() = runBlocking {
        val result = GuestbookExecutionRunner.run(userIds = (1..10).map { "u$it" }, message = "안녕", send = { _, _ -> Unknown() })
        assertEquals(10, result.done)
        assertNull(result.autoStopReason)
    }
}

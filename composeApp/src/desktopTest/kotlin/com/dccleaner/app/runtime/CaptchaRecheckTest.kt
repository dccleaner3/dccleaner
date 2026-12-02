package com.dccleaner.app.runtime

import com.dccleaner.app.model.DeleteResult

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 캡챠 화면이 떠 있는 동안 같은 대상을 다시 지워 보는 간격. */
class CaptchaRecheckTest {
    private val minute = 60_000L

    @Test fun intervalIsTenSecondsWhileWatchingAndThirtyBehindThenStopsAfterThirtyMinutes() {
        assertEquals(10_000L, captchaRecheckInterval(0, foreground = true))
        assertEquals(30_000L, captchaRecheckInterval(0, foreground = false))
        assertEquals(30_000L, captchaRecheckInterval(30 * minute - 1, foreground = false))
        assertNull(captchaRecheckInterval(30 * minute, foreground = true))
        assertNull(captchaRecheckInterval(30 * minute, foreground = false))
    }

    @Test fun dueAfterIntervalOrRightWhenReturning() {
        assertFalse(captchaRecheckDue(5_000, 5_000, foreground = true, justReturned = false))
        assertTrue(captchaRecheckDue(10_000, 10_000, foreground = true, justReturned = false))
        assertFalse(captchaRecheckDue(20_000, 20_000, foreground = false, justReturned = false))
        assertTrue(captchaRecheckDue(30_000, 30_000, foreground = false, justReturned = false))
        // 30분 뒤에는 주기 확인을 멈추고 돌아올 때만.
        assertFalse(captchaRecheckDue(31 * minute, 5 * minute, foreground = true, justReturned = false))
        assertTrue(captchaRecheckDue(31 * minute, 1_000, foreground = true, justReturned = true))
        // 돌아온 순간은 방금 시도했어도 한 번 더 본다.
        assertTrue(captchaRecheckDue(1_000, 0, foreground = true, justReturned = true))
    }

    @Test fun onlyADefiniteAnswerClosesTheCaptchaWait() {
        assertTrue(captchaRecheckSettled(DeleteResult.Success(emptyMap())))
        // 디시가 삭제 확인을 물었다 = 캡챠는 통과했다.
        assertTrue(captchaRecheckSettled(DeleteResult.Excluded("확인", restricted = true)))
        // 네트워크 끊김·차단·빈 응답·로그인 만료 같은 오류·캡챠 그대로면 계속 기다린다.
        assertFalse(captchaRecheckSettled(DeleteResult.Failed))
        assertFalse(captchaRecheckSettled(DeleteResult.Blocked))
        assertFalse(captchaRecheckSettled(DeleteResult.Excluded("삭제 응답이 비어 있음")))
        assertFalse(captchaRecheckSettled(DeleteResult.Error("login required")))
        assertFalse(captchaRecheckSettled(DeleteResult.Error("captcha required")))
    }

    @Test fun aDefiniteAnswerAboutTheItemAlsoClosesIt() {
        // 댓글 삭제 확인(제한 말머리가 아님)도 캡챠를 통과한 답이다.
        assertTrue(captchaRecheckSettled(DeleteResult.Excluded("확인", restricted = false, confirm = true)))
        // 디시가 이 대상을 거절했다: 닫고 평소처럼 못 지움으로 넘긴다.
        assertTrue(captchaRecheckSettled(DeleteResult.Error("""{"result":"fail","msg":"삭제할 수 없습니다."}""")))
        assertTrue(captchaRecheckSettled(DeleteResult.Error("""{"result":"fail"}""")))
        // 로그인이 풀렸다는 실패·캡챠 실패·실패가 아닌 응답은 계속 기다린다.
        assertFalse(captchaRecheckSettled(DeleteResult.Error("""{"result":"fail","msg":"로그인 후 이용해 주세요."}""")))
        assertFalse(captchaRecheckSettled(DeleteResult.Error("""{"result":"fail","msg":"recaptcha"}""")))
        assertFalse(captchaRecheckSettled(DeleteResult.Error("""{"result":"wait"}""")))
        assertFalse(captchaRecheckSettled(DeleteResult.Error("<html>")))
    }
}

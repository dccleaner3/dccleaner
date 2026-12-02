package com.dccleaner.app.network

import kotlin.test.Test
import kotlin.test.assertEquals

/** 2Captcha 키 확인: 2Captcha가 분명히 답한 것만 맞음/틀림, 나머지는 모름(null). */
class TwoCaptchaKeyCheckTest {
    @Test fun keyErrorCodesMeanWrongKey() {
        assertEquals(false, twoCaptchaKeyCheckResult(200, "ERROR_WRONG_USER_KEY"))
        assertEquals(false, twoCaptchaKeyCheckResult(200, "ERROR_KEY_DOES_NOT_EXIST\n"))
    }

    @Test fun otherTwoCaptchaRepliesMeanTheKeyExists() {
        assertEquals(true, twoCaptchaKeyCheckResult(200, "ERROR_ZERO_CAPTCHA_FILESIZE"))
        assertEquals(true, twoCaptchaKeyCheckResult(200, "ERROR_ZERO_BALANCE"))
        assertEquals(true, twoCaptchaKeyCheckResult(200, "OK|123456"))
    }

    @Test fun serverErrorsAndForeignPagesAreUnknown() {
        assertEquals(null, twoCaptchaKeyCheckResult(500, "ERROR_ZERO_CAPTCHA_FILESIZE"))
        assertEquals(null, twoCaptchaKeyCheckResult(503, "<html>Service Unavailable</html>"))
        assertEquals(null, twoCaptchaKeyCheckResult(502, "ERROR_WRONG_USER_KEY"))
        assertEquals(null, twoCaptchaKeyCheckResult(200, "<!DOCTYPE html><html><body>Wi-Fi 로그인</body></html>"))
        assertEquals(null, twoCaptchaKeyCheckResult(200, """{"status":0,"request":"ERROR"}"""))
        assertEquals(null, twoCaptchaKeyCheckResult(200, ""))
    }
}

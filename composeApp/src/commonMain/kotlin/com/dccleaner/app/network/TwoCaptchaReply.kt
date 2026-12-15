package com.dccleaner.app.network

/**
 * 2Captcha 키 확인 응답 판단. 2Captcha는 200에 `OK|…` 또는 `ERROR_…` 같은 대문자 코드 한 줄로 답한다.
 * 키 오류 코드(ERROR_KEY_DOES_NOT_EXIST·ERROR_WRONG_USER_KEY)면 false, 그 밖의 2Captcha 답이면 키는 맞다(true).
 * 2xx가 아니거나(5xx 등) 그 모양이 아니면(와이파이 로그인 페이지 HTML·JSON 등) 2Captcha가 답한 게 아니라 null.
 */
internal fun twoCaptchaKeyCheckResult(httpCode: Int, body: String): Boolean? {
    if (httpCode !in 200..299) return null
    val text = body.trim()
    return when {
        text == "ERROR_KEY_DOES_NOT_EXIST" || text == "ERROR_WRONG_USER_KEY" -> false
        text.startsWith("OK|") || TWOCAPTCHA_CODE.matches(text) -> true
        else -> null
    }
}

private val TWOCAPTCHA_CODE = Regex("[A-Z][A-Z0-9_]*")

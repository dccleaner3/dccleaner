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

/** 2Captcha가 잔액 0·키 오류로 답했는지(다시 풀어도 같다). [text]는 2Captcha 답이나 그 답을 담은 오류 글자. */
internal fun twoCaptchaAccountProblem(text: String?): Boolean =
    text != null && listOf("ERROR_ZERO_BALANCE", "ERROR_KEY_DOES_NOT_EXIST", "ERROR_WRONG_USER_KEY").any { it in text }

/** 2Captcha가 토큰을 주지 않아 삭제 요청을 보내지 않았다(삭제 결과 Error 글자, "captcha"가 들어 있어 캡챠 오류로 다뤄진다). */
const val CAPTCHA_TOKEN_MISSING = "captcha required: no 2captcha token"
/** 같은 경우인데 2Captcha가 잔액 0·키 오류로 답했다. 엔진은 그 작업에서 2Captcha를 끄고 직접 풀게 한다. */
const val CAPTCHA_ACCOUNT_PROBLEM = "captcha required: 2captcha balance or key"

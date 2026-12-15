package com.dccleaner.app.runtime

/** 글(삭제) 요청 사이 최소 간격. 앱 Cleaner.POST_REQUEST_DELAY와 같은 값(그쪽이 이 값을 쓴다). */
const val POST_REQUEST_DELAY_MILLIS = 1000L
/** 갤로그 목록 한 쪽 요청 전 간격. Cleaner.PAGE_REQUEST_DELAY와 같은 값. */
const val PAGE_REQUEST_DELAY_MILLIS = 900L

data class DccleanerExecutionTiming(
    val pageRequestDelayMillis: Long = PAGE_REQUEST_DELAY_MILLIS,
    val postRequestDelayMillis: Long = POST_REQUEST_DELAY_MILLIS,
    val captchaRetryDelayMillis: Long = 3_000L,
    val captchaSettleDelayMillis: Long = 2_000L,
    val captchaPollDelayMillis: Long = 1_000L
) {
    companion object {
        val Immediate = DccleanerExecutionTiming(
            pageRequestDelayMillis = 0L,
            postRequestDelayMillis = 0L,
            captchaRetryDelayMillis = 0L,
            captchaSettleDelayMillis = 0L,
            captchaPollDelayMillis = 1L
        )
    }
}

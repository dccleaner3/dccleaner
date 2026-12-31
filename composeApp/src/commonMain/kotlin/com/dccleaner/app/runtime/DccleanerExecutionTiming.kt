package com.dccleaner.app.runtime

/** 글(삭제) 요청 사이 최소 간격. 앱 Cleaner.POST_REQUEST_DELAY와 같은 값(그쪽이 이 값을 쓴다). */
const val POST_REQUEST_DELAY_MILLIS = 1000L
/** 삭제 제한 말머리 "삭제 확인"을 다시 보내기 전 간격(12-15 사용자 승인). 앱 Cleaner·웹 WebCleaner가 같이 쓴다. */
const val CONFIRM_RESEND_DELAY_MILLIS = 1000L
/** 갤로그 목록 한 쪽 요청 전 간격. Cleaner.PAGE_REQUEST_DELAY와 같은 값. */
const val PAGE_REQUEST_DELAY_MILLIS = 900L

/** 연결이 끊긴 것 같을 때 [attempt]번째(0부터) 다시 하기 전 쉬는 시간: [base]부터 두 배씩, 길어야 1분. */
internal fun outageDelayMillis(attempt: Int, base: Long = 3_000L): Long = minOf(base shl minOf(attempt, 10), 60_000L)

data class DccleanerExecutionTiming(
    val pageRequestDelayMillis: Long = PAGE_REQUEST_DELAY_MILLIS,
    val postRequestDelayMillis: Long = POST_REQUEST_DELAY_MILLIS,
    val captchaRetryDelayMillis: Long = 3_000L,
    val captchaSettleDelayMillis: Long = 2_000L,
    val captchaPollDelayMillis: Long = 1_000L,
    /** 갤로그 목록 한 쪽(쪽 수 포함)을 못 받았을 때 다시 받기 전 쉬는 시간의 시작값([outageDelayMillis]). */
    val listRetryDelayMillis: Long = 3_000L
) {
    companion object {
        val Immediate = DccleanerExecutionTiming(
            pageRequestDelayMillis = 0L,
            postRequestDelayMillis = 0L,
            captchaRetryDelayMillis = 0L,
            captchaSettleDelayMillis = 0L,
            captchaPollDelayMillis = 1L,
            listRetryDelayMillis = 0L
        )
    }
}

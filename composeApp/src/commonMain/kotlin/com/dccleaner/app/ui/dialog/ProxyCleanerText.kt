package com.dccleaner.app.ui.dialog

import com.dccleaner.app.model.formatWon
import kotlin.math.roundToInt

/** 일반 삭제(캡챠를 바로 푸는 경우) 시간당 개수. 2Captcha도 같은 속도로 본다. */
internal const val TWO_CAPTCHA_DELETIONS_PER_HOUR = 1_800

/** 캡챠가 나오는 간격(삭제 개수). 삭제 엔진(DccleanerExecutionEngine)도 이 값으로 캡챠를 띄운다. */
internal const val CAPTCHA_DELETE_INTERVAL = 200

/** 화면에 보이는 일반 삭제 캡챠 간격(분). 표시용이라 계산하지 않고 운영자가 정한 값(2026-11-24 "5분마다 캡챠 풀기")을 쓴다. */
internal const val CAPTCHA_INTERVAL_MINUTES = 5

/** 일반 삭제 시간당 개수. 조건 때문에 글·댓글을 하나씩 더 열어 보면 절반이다. */
internal fun directDeletionsPerHour(halved: Boolean): Int = if (halved) TWO_CAPTCHA_DELETIONS_PER_HOUR / 2 else TWO_CAPTCHA_DELETIONS_PER_HOUR

/** 글 일반 삭제가 절반 속도가 되는 조건(추천·댓글·조회 수). 댓글은 "내 글에 단 댓글"이 켜지면 절반이다. */
internal fun slowPostFilter(recommend: Boolean, comment: Boolean, view: Boolean): Boolean = recommend || comment || view

internal fun hourlyDeletionCount(deletionsPerSecond: Double): Int =
    (deletionsPerSecond * 3_600).roundToInt()

/** [stepMinutes]: 1시간 이상일 때 반올림 단위(분). */
internal fun formatApproximateDuration(totalSeconds: Long, stepMinutes: Long = 30L): String {
    if (totalSeconds <= 0L) return "0분"
    if (totalSeconds < 60L) return "1분 미만"
    val roundedMinutes = if (totalSeconds < 3_600L) {
        (totalSeconds + 30L) / 60L
    } else {
        (totalSeconds + stepMinutes * 30L) / (stepMinutes * 60L) * stepMinutes
    }
    val hours = roundedMinutes / 60L
    val minutes = roundedMinutes % 60L
    if (hours >= 24L) return buildList {
        add("${hours / 24}일")
        if (hours % 24 != 0L) add("${hours % 24}시간")
        if (minutes != 0L) add("${minutes}분")
    }.joinToString(" ")
    return when {
        hours == 0L -> "${minutes}분"
        minutes == 0L -> "${hours}시간"
        else -> "${hours}시간 ${minutes}분"
    }
}

/**
 * 초고속 예상 시간. 실제보다 짧게 보이지 않게 1시간 미만 1분, 하루 미만 10분, 그 위 0.1일 단위로 올린다
 * (30분 단위는 1만 개 약 1시간 7분이 1시간 30분이 돼 너무 길게 보여서 10분, 사용자 2026-11-25). 웹 계산 페이지(docs/estimate.html)와 같은 규칙.
 * 일반 삭제 시간은 그대로 [formatQuoteDuration]을 쓴다.
 */
internal fun formatProxyDuration(totalSeconds: Long): String = formatQuoteDuration(proxyShownSeconds(totalSeconds), stepMinutes = 10L)

/** 초고속 시간은 늦게 끝나 보이지 않게 올린다: 1시간 미만 1분, 하루 미만 10분, 그 위 0.1일 단위. */
private fun proxyShownSeconds(totalSeconds: Long): Long {
    val step = when { totalSeconds < 3_600L -> 60L; totalSeconds < 86_400L -> 600L; else -> 8_640L }
    return (totalSeconds + step - 1) / step * step
}

/**
 * 초고속 시간([proxySeconds], [formatProxyDuration]으로 보임) 옆에 일반 삭제 시간([generalSeconds], 10분 반올림)을 비교로 보일지.
 * 적은 개수에서는 초고속을 분 단위로 올려 보여 일반 삭제가 같거나 더 빨라 보이므로, 보이는 값이 더 길 때만 보인다.
 */
internal fun generalShownSlower(proxySeconds: Long, generalSeconds: Long): Boolean =
    generalSeconds > proxyShownSeconds(proxySeconds) &&
        formatQuoteDuration(generalSeconds, stepMinutes = 10L) != formatProxyDuration(proxySeconds)

/** 좁은 칸의 시간: 하루가 넘으면 "약 2.3일"로 줄인다. 그보다 짧으면 [formatApproximateDuration]. */
internal fun formatQuoteDuration(totalSeconds: Long, stepMinutes: Long = 30L): String {
    if (totalSeconds < 86_400L) return formatApproximateDuration(totalSeconds, stepMinutes)
    val tenths = (totalSeconds * 10 + 43_200L) / 86_400L
    return "약 ${tenths / 10}${if (tenths % 10 != 0L) ".${tenths % 10}" else ""}일"
}

internal fun String.isConfiguredKakaoOpenChatUrl(): Boolean =
    startsWith("https://open.kakao.com/") && trimEnd('/') != "https://open.kakao.com"

internal fun buildProxyCleanerApplicationMessage(
    totalCount: Int,
    finalPrice: Int
): String {
    return buildString {
        appendLine("잔고 충전하기")
        appendLine("총 삭제 대상: ${totalCount}개")
        appendLine("총 견적 금액: ${finalPrice}원")
        append("결제 방식: 오픈채팅 송금하기")
    }
}

internal fun formatNumber(value: Long): String =
    value.toString().reversed().chunked(3).joinToString(",").reversed()

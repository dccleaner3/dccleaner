package com.dccleaner.app.ranking

internal fun formatMinutes(minutes: Int): String = when {
    minutes >= 60 -> "${minutes / 60}시간 ${minutes % 60}분"
    else -> "${minutes}분"
}

/** '약 3분 남았어요'. 1분 안이면 '곧 끝나요', 아직 모르면 null. */
internal fun formatEta(seconds: Long?): String? = when {
    seconds == null -> null
    seconds < 60 -> "곧 끝나요"
    else -> ((seconds + 59) / 60).toInt().let { m -> "약 ${if (m >= 60 && m % 60 == 0) "${m / 60}시간" else formatMinutes(m)} 남았어요" }
}

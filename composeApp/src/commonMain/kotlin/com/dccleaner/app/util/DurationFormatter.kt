package com.dccleaner.app.util

/**
 * 남은 시간 글자("약 …" 뒤에 붙인다). 하루가 넘으면 "N일", 1시간이 넘으면 초를 빼고 "N시간 M분", 그 밑은 "M분 S초".
 * 큰 값에서 쓸모없는 자릿수가 줄을 넘겨 숫자 중간에서 꺾이지 않게 짧게 쓴다.
 */
fun formatDuration(totalSeconds: Long): String {
    val safeSeconds = totalSeconds.coerceAtLeast(0L)
    val hours = safeSeconds / 3600
    val minutes = (safeSeconds % 3600) / 60
    val seconds = safeSeconds % 60

    return when {
        safeSeconds >= 86_400 -> "${(safeSeconds + 43_200) / 86_400}일"
        hours > 0 -> if (minutes > 0) "${hours}시간 ${minutes}분" else "${hours}시간"
        else -> "${minutes}분 ${seconds}초"
    }
}

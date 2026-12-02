package com.dccleaner.app.model

object DeleteTimeEstimator {
    fun estimateHourlyDeletionRate(
        elapsedMillis: Long,
        initialDeletedCount: Int,
        deletedCount: Int,
        skippedCount: Int = 0
    ): Int {
        val measuredDeleted = (deletedCount - initialDeletedCount).coerceAtLeast(0)
        val processedCount = measuredDeleted + skippedCount.coerceAtLeast(0)
        val adjustedElapsedMillis = elapsedMillis + skippedCount.coerceAtLeast(0) * 1_000L
        if (adjustedElapsedMillis <= 0L || processedCount == 0) return 0
        return (processedCount * 3_600_000.0 / adjustedElapsedMillis).toInt().coerceAtLeast(0)
    }

    fun estimateRemainingSeconds(
        deletionsPerHour: Int,
        deletedCount: Int,
        skippedCount: Int,
        totalCount: Int
    ): Long {
        val remainingCount = totalCount - deletedCount - skippedCount
        if (remainingCount <= 0 || deletionsPerHour <= 0) return 0L
        return (remainingCount * 3_600L + deletionsPerHour - 1) / deletionsPerHour
    }
}

/** 3줄 속도 배수에 넣는 캡챠 대기 한 번의 최대 시간(사람이 와서 푸는 정도). */
const val METHOD_SPEED_CAPTCHA_WAIT_CAP_MILLIS = 2 * 60_000L

/**
 * 3줄 속도 배수용 경과 시간. 진행 카드의 평균 속도는 캡챠를 기다린 시간을 다 넣지만, 배수용은 캡챠 대기 한 번당
 * [METHOD_SPEED_CAPTCHA_WAIT_CAP_MILLIS]까지만 넣는다(자리를 비운 시간이 배수를 부풀리지 않게). 대기 중이면 [waiting].
 */
class CaptchaWaitAllowance {
    private var excessMillis = 0L
    private var startedAt: Long? = null
    val waiting: Boolean get() = startedAt != null

    fun start(nowMillis: Long) { startedAt = nowMillis }

    fun end(nowMillis: Long) {
        val start = startedAt ?: return
        excessMillis += (nowMillis - start - METHOD_SPEED_CAPTCHA_WAIT_CAP_MILLIS).coerceAtLeast(0L)
        startedAt = null
    }

    fun reset() { excessMillis = 0L; startedAt = null }

    fun countedMillis(elapsedMillis: Long): Long = (elapsedMillis - excessMillis).coerceAtLeast(0L)
}

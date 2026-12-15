package com.dccleaner.app.ranking

import com.dccleaner.app.recap.JvmSync
import kotlin.math.roundToLong
import kotlin.time.TimeSource

private val ETA_START = TimeSource.Monotonic.markNow()

/**
 * 처음 받은 진행률부터 지금까지의 속도로 남은 시간을 어림한다. [stageKey]가 바뀌면 처음부터 잰다(내 디시 리캡이 쓴다).
 * 처음 진행률을 기준으로 삼는 건, 오늘이 낀 기간은 첫 장부터 아직 오지 않은 시간만큼 진행률이 앞서 있어서다.
 * 너무 이르면(5초 전, 1% 전) 숫자가 크게 흔들려 null로 둔다.
 */
internal class EtaClock(private val now: () -> Long = { ETA_START.elapsedNow().inWholeNanoseconds }) {
    private var key: Any? = null
    private var startedAt = 0L
    private var startFraction: Float? = null

    @JvmSync fun estimate(stageKey: Any, rawFraction: Float): Long? {
        if (stageKey != key) {
            key = stageKey
            startFraction = null
        }
        val fraction = rawFraction.coerceIn(0f, 1f)
        val from = startFraction ?: fraction.also { startFraction = it; startedAt = now() }
        val elapsed = (now() - startedAt) / 1_000_000_000.0
        val done = fraction - from
        if (elapsed < 5 || done < 0.01f) return null
        return (elapsed * (1 - fraction) / done).roundToLong()
    }
}

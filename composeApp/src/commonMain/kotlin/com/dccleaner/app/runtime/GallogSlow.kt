package com.dccleaner.app.runtime

/**
 * 갤로그 요청을 얼마나 늦췄는지(앱 GallogWork·사파리 WebGallogGate 공용). 막힐 때마다 간격을 두 배로 늘리고,
 * 마지막 막힘 하루 뒤 원래대로 돌아간다(사용자 2026-12-22: 디시가 한도를 또 낮춰도 스스로 맞추게). [at]은 마지막 막힘 시각(벽시계).
 */
internal data class GallogSlow(val times: Int = 0, val at: Long = 0L) {
    /** 지금 몇 번 늦춘 상태인지(0 = 평소). 시계가 뒤로 갔으면 지난 기록으로 본다(느린 채 남지 않게). */
    fun step(now: Long): Int = if (now - at in 0 until DAY_MILLIS) times else 0

    fun blockedAgain(now: Long) = GallogSlow((step(now) + 1).coerceAtMost(MAX_TIMES), now)
    /** 막힘은 아니지만 빈 답이 왔다: 적어도 한 번은 늦춘다. */
    fun atLeastOnce(now: Long) = if (step(now) > 0) this else GallogSlow(1, now)

    fun startGap(now: Long, normal: Long): Long = normal shl step(now)
    /** 방명록 쓰기: 평소엔 간격이 없고, 막히면 [base]부터 두 배씩. */
    fun guestbookGap(now: Long, base: Long): Long = step(now).let { if (it == 0) 0L else base shl (it - 1) }

    fun saved() = if (times > 0) "slow $times $at" else "fast"

    companion object {
        /** 1.3초 → 2.6 → 5.2 → 10.4초까지. */
        const val MAX_TIMES = 3
        /** 막힌 뒤 방명록 쓰기 간격의 시작값(사용자 2026-12-22 "1초"): 1초 → 2 → 4초. */
        const val GUESTBOOK_GAP_MILLIS = 1_000L
        private const val DAY_MILLIS = 24 * 60 * 60_000L

        /** [line]은 [saved]가 적은 줄. 예전 판의 "slow"(시각 없음)는 지금부터 하루를 센다. */
        fun read(line: String?, now: Long): GallogSlow {
            val parts = line.orEmpty().trim().split(' ')
            if (parts[0] != "slow") return GallogSlow()
            val times = parts.getOrNull(1)?.toIntOrNull() ?: return GallogSlow(1, now)
            return GallogSlow(times.coerceIn(0, MAX_TIMES), parts.getOrNull(2)?.toLongOrNull() ?: now)
        }
    }
}

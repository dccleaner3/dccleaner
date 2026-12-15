package com.dccleaner.app.network

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile

/**
 * 원글 댓글 목록(`gall.dcinside.com/board/comment/`) 요청이 앱 전체에서 함께 지키는 속도: 실제로 나간 요청끼리 시작 간격 [gapMillis] 이상.
 * 갤창랭킹·댓글 자동 정리·디시콘 고르기가 모두 여기를 거치고, 따로 쉬지 않는다.
 * 1초 7개(사용자 2026-12-13): 실측에서 1초 8개는 1시간 버팀, 9개부터 10분 안에 막힘(HTTP 200·빈 본문, 약 10분).
 * 막히면 [blocked]로 모두 멈춘다 — 막힌 동안 계속 보내면 막힘이 길어진다(1시간까지 본 적 있음).
 */
internal class CommentListPace(
    private val gapMillis: Long = GAP_MILLIS,
    private val pauseMillis: Long = BLOCK_PAUSE_MILLIS,
    private val now: () -> Long = { com.dccleaner.app.ranking.crawlNanos() / 1_000_000 },
    private val sleep: suspend (Long) -> Unit = { delay(it) }
) {
    private val mutex = Mutex()
    private var next: Long? = null
    private var lastStart: Long? = null
    private var pausedUntil: Long? = null
    /** 막힘이 이어진 처음 시각(제대로 받으면 지운다). 화면이 잠금 없이 읽는다. */
    @Volatile private var blockedSince: Long? = null

    /**
     * 차례가 올 때까지 기다린다. 기다리는 사이 막힘이 알려지거나 앞 요청이 늦게 나가 간격이 모자라면 다시 줄을 선다
     * (예약 시각이 아니라 실제로 나간 시각끼리 간격을 지켜, 늦게 깬 일꾼 때문에 1초에 8개가 나가지 않게).
     * [maxAheadMillis]: 줄이 이보다 길면 자리를 잡지 않고 기다린다 — 갤창랭킹이 몇 초치 자리를 미리 잡아 화면에서 부른 요청이 밀리지 않게.
     */
    suspend fun await(maxAheadMillis: Long = Long.MAX_VALUE) {
        while (true) {
            var slot = false
            val wait = mutex.withLock {
                val t = now()
                pausedUntil?.let { if (t < it) return@withLock it - t }
                val start = maxOf(t, next ?: t, lastStart?.plus(gapMillis) ?: t)
                if (start - t > maxAheadMillis) return@withLock start - t - maxAheadMillis
                slot = true
                next = start + gapMillis
                start - t
            }
            if (wait > 0) sleep(wait)
            if (slot && mutex.withLock {
                    val t = now()
                    val ready = pausedUntil.let { it == null || t >= it } && lastStart.let { it == null || t - it >= gapMillis }
                    if (ready) lastStart = t
                    ready
                }) return
        }
    }

    /** 막힘(200·빈 본문)을 받았다: [pauseMillis] 동안 아무도 보내지 않는다. */
    suspend fun blocked() = mutex.withLock {
        val t = now()
        pausedUntil = maxOf(pausedUntil ?: t, t + pauseMillis)
        if (blockedSince == null) blockedSince = t
    }

    /** 막힘 기록을 지운다: 제대로 받았거나, 갤창랭킹을 새로 시작한다(지난번에 오래 막혀 그만둔 기록으로 바로 그만두지 않게). */
    suspend fun cleared() = mutex.withLock { blockedSince = null }

    /** 지금 막혀 쉬는 중인지. */
    suspend fun paused(): Boolean = mutex.withLock { pausedUntil.let { it != null && now() < it } }

    /** 막힘이 이어진 시간. 막혀 있지 않으면 null(화면 안내용). */
    fun blockedMillis(): Long? = blockedSince?.let { now() - it }

    /** 막힘이 [millis]보다 오래 이어졌는지(그 사이 한 번도 제대로 받지 못함). */
    suspend fun blockedLongerThan(millis: Long): Boolean = mutex.withLock { blockedSince.let { it != null && now() - it > millis } }

    companion object {
        const val PER_SECOND = 7
        const val GAP_MILLIS = (1_000L + PER_SECOND - 1) / PER_SECOND
        const val BLOCK_PAUSE_MILLIS = 60_000L

        /** 앱 하나가 같이 쓰는 문. 시험은 간격 없는 것으로 바꿔 끼운다. */
        @Volatile internal var shared = CommentListPace()
    }
}

package com.dccleaner.app.runtime

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 갤로그 요청을 어떻게 나눠 쓰는지.
 * - [gate]: 어느 기능이든 갤로그 요청은 여기를 한 줄로 지난다(디시는 갤로그에 몰린 요청을 막는다, 사용자 2026-12-11 "갤로그는 1초에 하나씩").
 * - [during]: 갤로그에 요청을 몰아 보내는 일(삭제·방명록). 그동안 리캡·갤러리 종류 채우기처럼 미뤄도 되는 일은 쉰다.
 * - [reading]: 리캡처럼 오래 갤로그를 읽는 일. 그동안 갤러리 종류 채우기·창으로 돌아올 때 새로고침은 쉰다(리캡이 느려지지 않게).
 */
object GallogWork {
    private val active = MutableStateFlow(0)
    private val readers = MutableStateFlow(0)

    /** 갤로그 요청 사이 간격: 앞 요청의 응답(또는 실패)에서 이만큼 지나야 다음이 나간다. 리캡·목록 읽기가 쓰던 간격과 같다. */
    const val GAP_MILLIS = 900L
    /** 가짜 디시로 도는 테스트만 0으로 둔다(실제 시간을 기다리지 않게). */
    @Volatile internal var gapMillis = GAP_MILLIS
    internal val gate = RequestGate { gapMillis }

    fun isGallog(host: String): Boolean = host.equals("gallog.dcinside.com", ignoreCase = true)

    suspend fun <T> during(block: suspend () -> T): T {
        active.update { it + 1 }
        try {
            return block()
        } finally {
            active.update { it - 1 }
        }
    }

    suspend fun <T> reading(block: suspend () -> T): T {
        readers.update { it + 1 }
        try {
            return block()
        } finally {
            readers.update { it - 1 }
        }
    }

    /** [reading] 안에서 읽지 않고 오래 기다릴 때(삭제·초고속이 끝나길): 그동안은 읽는 중으로 세지 않는다. */
    suspend fun <T> notReading(block: suspend () -> T): T {
        readers.update { it - 1 }
        try {
            return block()
        } finally {
            readers.update { it + 1 }
        }
    }

    val isBusy: Boolean get() = active.value > 0
    val busy: Flow<Boolean> = active.map { it > 0 }

    /** 리캡처럼 오래 읽는 일이 도는 수. */
    val isReading: Boolean get() = readers.value > 0
    val readingCount: StateFlow<Int> = readers.asStateFlow()

    suspend fun awaitIdle() {
        active.first { it == 0 }
    }

    /** 삭제·방명록도, 리캡도 돌지 않을 때까지 기다린다(미뤄도 되는 갤로그 요청용). */
    suspend fun awaitQuiet() {
        combine(active, readers) { a, r -> a == 0 && r == 0 }.first { it }
    }
}

/**
 * 요청이 한 줄로 서는 문: 한 번에 하나만, 앞 요청이 끝나고 [gapMillis]가 지나야 다음이 나간다. 먼저 온 순서대로(Mutex는 공정하다).
 * 기능마다 따로 쉬던 간격은 그대로라, 기능 하나만 돌 때는 더 느려지지 않고 여럿이 겹칠 때만 번갈아 나간다.
 */
internal class RequestGate(private val now: () -> Long = { System.nanoTime() / 1_000_000 }, private val gapMillis: () -> Long) {
    private val mutex = Mutex()
    private var lastDone: Long? = null

    suspend fun <T> pass(block: suspend () -> T): T = mutex.withLock {
        lastDone?.let { done -> (done + gapMillis() - now()).takeIf { it > 0 }?.let { delay(it) } }
        try {
            block()
        } finally {
            lastDone = now()
        }
    }
}

package com.dccleaner.app.runtime

import kotlinx.coroutines.CancellationException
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
import java.io.File
import java.io.IOException

/**
 * 갤로그 요청을 어떻게 나눠 쓰는지.
 * - [gate]: 어느 기능이든 갤로그 요청은 여기를 한 줄로 지난다(디시는 갤로그에 몰린 요청을 막는다, 사용자 2026-12-11 "갤로그는 1초에 하나씩").
 *   [send]가 막힘(200 + 빈 본문)을 알아채 [BLOCK_MILLIS] 동안 요청을 보내지 않는다(차단기, 사용자 2026-12-11).
 * - [during]: 갤로그에 요청을 몰아 보내는 일(삭제·방명록). 그동안 리캡·갤러리 종류 채우기처럼 미뤄도 되는 일은 쉰다.
 * - [reading]: 리캡처럼 오래 갤로그를 읽는 일. 그동안 갤러리 종류 채우기·창으로 돌아올 때 새로고침은 쉰다(리캡이 느려지지 않게).
 */
object GallogWork {
    private val active = MutableStateFlow(0)
    private val readers = MutableStateFlow(0)

    /**
     * 갤로그 읽기(GET) 간격: 앞 요청이 시작되고 이만큼 지나야 다음이 나간다(한 번에 하나).
     * 실측(12-12, 로그인한 채 내 댓글 목록): 1.1·1.2·1.5·2초는 5분 정상, 1초는 16~22초 만에 막힘 → 여유를 두고 1.3초(사용자 결정).
     */
    const val START_GAP_MILLIS = 1_300L
    /** 한 번이라도 막힌 기기(또는 이번 실행에서 빈 응답을 본 기기)의 읽기 간격: 시작 뒤 2초(실측 5분 정상). */
    const val SLOW_START_GAP_MILLIS = 2_000L
    /** 쓰기(POST: 삭제·방명록) 간격: 앞 응답 뒤 이만큼(2.12.1과 같음). */
    const val GAP_MILLIS = 900L
    /** 디시가 갤로그를 막으면(실측 약 18분) 이만큼 갤로그에 요청을 보내지 않는다. */
    const val BLOCK_MILLIS = 20 * 60_000L
    /** 가짜 디시로 도는 테스트만 0으로 둔다(실제 시간을 기다리지 않게). */
    @Volatile internal var startGapMillis = START_GAP_MILLIS
    @Volatile internal var slowStartGapMillis = SLOW_START_GAP_MILLIS
    @Volatile internal var gapMillis = GAP_MILLIS
    @Volatile internal var blockMillis = BLOCK_MILLIS
    /** 막힘 시각용 벽시계(앱을 다시 켜도 이어지게 파일에 남긴다). 테스트만 바꾼다. */
    @Volatile internal var clock: () -> Long = System::currentTimeMillis

    /** 플랫폼이 시작할 때 정한다. 막힌 적 있음·막힘 끝 시각을 남긴다(개인 정보 없음). 없으면 기억만 한다. */
    @Volatile var storeFile: File? = null
        set(value) { field = value; load() }

    /** 한 번이라도 막힌 기기는 읽기를 느린 간격([SLOW_START_GAP_MILLIS], 시작 뒤)으로 보낸다. */
    @Volatile var slowed = false
        private set
    private val _blockedUntil = MutableStateFlow<Long?>(null)
    /** 막힘이 끝나는 시각(벽시계). 지나도 다음 요청이 정상이라고 확인할 때까지는 남는다(그 요청이 확인 역할). */
    val blockedUntil: StateFlow<Long?> = _blockedUntil.asStateFlow()

    internal val gate = RequestGate { gapMillis }

    /**
     * 지금 막혀 있으면 남은 시간(ms), 아니면 null. 남은 시간은 [blockMillis]를 넘지 않는다
     * (기기 시계가 앞서 있다가 고쳐지면 끝 시각을 당겨 둔다, 20분보다 오래 막지 않게).
     */
    fun blockedLeftMillis(): Long? {
        val until = _blockedUntil.value ?: return null
        val now = clock()
        if (until - now > blockMillis) _blockedUntil.compareAndSet(until, now + blockMillis)
        return (minOf(until, now + blockMillis) - now).takeIf { it > 0 }
    }
    val isBlocked: Boolean get() = blockedLeftMillis() != null
    /** 남은 막힘을 분으로(올림, 최소 1). 막혀 있지 않으면 null. */
    fun blockedMinutesLeft(): Int? = blockedLeftMillis()?.let { blockedMinutes(it) }

    /**
     * 갤로그 요청 하나를 문으로 보낸다. 막혀 있으면 보내지 않고 [GallogBlockedException].
     * [blank]는 응답이 200 + 빈 본문이면 true, 200 + 내용이면 false, 그 밖(4xx·5xx)은 null(판단하지 않음).
     * [get]이고 true면 막힘으로 보고 [blockMillis] 동안 막는다. 막힘이 지난 뒤 첫 요청이 200 + 내용이면 풀린다.
     * 틀이 이상한 200(끝을 넘은 쪽 스크립트·로그인 화면·알림 페이지)은 막힘으로 보지 않는다: 디시가 평소에도 주는 정상 답이라 20분 멈추면 안 된다.
     * 차단기는 GET에만 둔다: POST(삭제·방명록)는 막힌 동안에도 거절하지 않고, 빈 응답도 막힘으로 세지 않는다(예전 그대로 — 삭제는 빈 응답을
     * 그 글만 "제외"로 다룬다, 사용자 2026-12-11 범위 결정).
     * 간격: 모든 요청은 앞 요청 시작 뒤 [startGapMillis](막힌 적 있는 기기는 [slowStartGapMillis]), POST는 앞 응답 뒤 [gapMillis]도
     * (방명록 보내는 간격은 예전 그대로, 사용자 결정. 삭제 POST는 자체 1초 간격이라 더 기다리지 않는다).
     */
    internal suspend fun <T> send(
        get: Boolean, blank: (T) -> Boolean?, close: (T) -> Unit = {},
        /** 빈 응답이 막힘인지 갤로그 첫 화면으로 한 번 더 본다: 첫 화면도 비면 true(막힘), 내용이 있으면 false, 모르면 null. 없으면 바로 막힘으로 본다. */
        confirm: (suspend () -> Boolean?)? = null,
        block: suspend () -> T
    ): T =
        // 줄을 서는 사이 막힐 수 있어 규칙은 차례가 왔을 때 고른다.
        // 모든 갤로그 요청은 앞 요청 시작 뒤 1.3초(막힌 적 있는 기기 2초)를 지키고, 쓰기(POST)는 거기에 앞 응답 뒤 0.9초도 지킨다(2.12.1과 같음).
        gate.pass(startGap = { if (slowed) slowStartGapMillis else startGapMillis }, doneGap = { if (get) 0L else gapMillis }) {
            if (!get) return@pass block()
            blockedLeftMillis()?.let { throw GallogBlockedException(it) }
            val result = block()
            val verdict = try {
                blank(result)
            } catch (e: Throwable) {
                close(result)
                throw e
            }
            when (verdict) {
                true -> {
                    close(result)
                    // 실제 앱에서 막히지 않았는데 댓글 목록 한 쪽만 빈 응답으로 온 적이 있다(12-11 사용자 시험, 첫 화면은 정상).
                    // 그래서 첫 화면까지 비어야 막힘으로 보고, 아니면 그 요청만의 실패로 돌려 다시 받기에 맡긴다.
                    // 확인이 없으면 예전처럼 막힘. 확인 결과를 모르면(첫 화면이 200이 아님·연결 오류) 막힘으로 보지 않는다.
                    val blocked = if (confirm == null) true else {
                        // 확인 요청도 한 요청으로 친다: 원래 요청 시작 뒤 느린 간격(2초)을 지키고, 다음 요청은 이 확인 뒤로 잰다.
                        gate.spaceAgain(slowStartGapMillis)
                        try { confirm() } catch (e: CancellationException) { throw e } catch (e: Exception) { null } == true
                    }
                    if (blocked) {
                        markBlocked()
                        throw GallogBlockedException(blockMillis)
                    }
                    // 빠른 간격에서 빈 응답이 오면 이번 실행 동안은 예전 간격으로 늦춘다(기기 파일엔 남기지 않음).
                    slowed = true
                    throw IOException("갤로그 빈 응답")
                }
                false -> if (_blockedUntil.value != null) markOpen()
                null -> Unit
            }
            result
        }

    private fun markBlocked() {
        slowed = true
        _blockedUntil.value = clock() + blockMillis
        save()
    }

    private fun markOpen() {
        _blockedUntil.value = null
        save()
    }

    /** 막힘이 끝날 때까지 기다린다(요청은 보내지 않는다). 기다리는 동안 남은 분을 [onMinutes]로 알린다(바뀔 때마다·30초마다). */
    suspend fun awaitOpen(onMinutes: (Int) -> Unit = {}) {
        while (true) {
            val left = blockedLeftMillis() ?: return
            onMinutes(blockedMinutes(left))
            delay(minOf(left, 30_000L))
        }
    }

    /** 테스트용: 막힘·속도 표시를 처음으로. */
    internal fun resetForTest() {
        slowed = false
        _blockedUntil.value = null
    }

    private fun load() {
        val lines = runCatching { storeFile?.takeIf(File::isFile)?.readLines() }.getOrNull() ?: return
        // 파일을 정하기 전에 이번 실행에서 이미 막혔으면 그것도 지킨다(안드로이드 서비스가 화면보다 먼저 뜬 경우).
        slowed = slowed || lines.getOrNull(0) == "slow"
        lines.getOrNull(1)?.toLongOrNull()?.let { saved -> _blockedUntil.update { maxOf(it ?: saved, saved) } }
    }

    private fun save() {
        val file = storeFile ?: return
        // 저장이 실패해도 이번 실행 동안은 지킨다.
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText("${if (slowed) "slow" else "fast"}\n${_blockedUntil.value ?: ""}\n")
        }
    }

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

/** 갤로그가 막혀 요청을 보내지 않았다(또는 방금 막혔다). [leftMillis]는 남은 막힘. 연결 오류처럼 다뤄지게 IOException이다. */
class GallogBlockedException(val leftMillis: Long) : IOException("갤로그 막힘")

/** 남은 막힘 [leftMillis]를 분으로(올림, 최소 1). */
fun blockedMinutes(leftMillis: Long): Int = ((leftMillis + 59_999) / 60_000).toInt().coerceAtLeast(1)

/**
 * 요청이 한 줄로 서는 문: 한 번에 하나만, 먼저 온 순서대로(Mutex는 공정하다). [fromStart]면 앞 요청이 시작되고, 아니면 끝나고 [gapMillis]가 지나야 다음이 나간다.
 * 기능마다 따로 쉬던 간격은 그대로라, 기능 하나만 돌 때는 더 느려지지 않고 여럿이 겹칠 때만 번갈아 나간다.
 */
internal class RequestGate(
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val gapMillis: () -> Long
) {
    private val mutex = Mutex()
    private var lastStart: Long? = null
    private var lastDone: Long? = null

    suspend fun <T> pass(block: suspend () -> T): T = pass(startGap = { 0L }, doneGap = gapMillis, block = block)

    /** 앞 요청 시작 뒤 [startGap]와 앞 요청 끝 뒤 [doneGap]이 둘 다 지나야 [block]을 시작한다. */
    suspend fun <T> pass(startGap: () -> Long, doneGap: () -> Long, block: suspend () -> T): T = mutex.withLock {
        val ready = maxOf(lastStart?.plus(startGap()) ?: 0L, lastDone?.plus(doneGap()) ?: 0L)
        (ready - now()).takeIf { it > 0 }?.let { delay(it) }
        lastStart = now()
        try {
            block()
        } finally {
            lastDone = now()
        }
    }

    /** [pass] 안에서 요청을 하나 더 보낼 때(막힘 확인): 앞 시작 뒤 [gap]을 기다리고 이 요청을 시작으로 친다. */
    suspend fun spaceAgain(gap: Long) {
        lastStart?.let { (it + gap - now()).takeIf { w -> w > 0 }?.let { w -> delay(w) } }
        lastStart = now()
    }
}

/** 막힘 때문에 멈춘 일(반고닉 등)의 안내. */
fun gallogBlockedRetryMessage(leftMillis: Long) = "디시가 갤로그를 잠시 막았어요 · 약 ${blockedMinutes(leftMillis)}분 뒤 다시 시도해 주세요"

/** 막힘 때문에 멈춘 삭제의 안내. 막혀 있지 않으면 null. */
fun gallogBlockedStopMessage(): String? =
    GallogWork.blockedMinutesLeft()?.let { "디시가 갤로그를 잠시 막았어요 · 약 ${it}분 뒤 다시 시작해 주세요" }

package com.dccleaner.app.network

import com.dccleaner.app.runtime.GallogBlocked
import com.dccleaner.app.runtime.GallogSlow
import kotlinx.browser.localStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.dccleaner.app.web.WebReply
import com.dccleaner.app.web.webGet
import com.dccleaner.app.web.webPost
import com.dccleaner.app.web.webReserveStart
import com.dccleaner.app.web.webNow

// 아이폰 사파리(유저스크립트): 디시 페이지 위에서 같은 사이트로 요청한다. 쿠키(로그인)는 브라우저가 붙인다.
// 앱의 갤로그 문(GallogWork)과 같은 간격·막힘 규칙을 사파리 탭 전체에서 지킨다(탭이 여럿이어도 앱 한 대처럼).

/** 갤로그가 막혀 보내지 않았거나 방금 막혔다(앱의 GallogBlockedException). */
internal class WebGallogBlocked : Exception("갤로그 막힘"), GallogBlocked

/**
 * 다음 요청을 보낼 시각: 지난 시작([lastStart], 다른 탭이 미리 잡은 앞날 시각일 수 있음)부터 [gap] 뒤, 이미 지났으면 지금.
 * 지난 시작이 1분 넘게 앞날이면 시계가 뒤로 간 것으로 보고 지금부터 [gap] 뒤로 잡는다(오래 멈추지 않게).
 * 탭 사이 예약은 webReserveStart가 같은 식을 잠금 안에서 쓴다.
 */
internal fun reserveStart(lastStart: Double?, now: Double, gap: Long): Double = when {
    lastStart == null -> now
    lastStart - now > 60_000 -> now + gap
    else -> maxOf(now, lastStart + gap)
}

/**
 * 예약한 시작([at])보다 0.2초 넘게 늦게 깼고, 그 뒤 자리를 잡은 다른 탭([later] > [at])의 시작과 지금이 [gap]보다 가까우면 다시 잡는다
 * (멀면 그대로 보내 자리를 버리지 않는다).
 */
internal fun retakeSlot(at: Double, now: Double, later: Double, gap: Long): Boolean =
    now - at > 200 && later > at && kotlin.math.abs(later - now) < gap

/**
 * 갤로그 문(탭 전체): 시작 사이 1.3초(막힐 때마다 두 배, [GallogSlow]), 200 + 빈 본문이면 첫 화면으로 확인해 20분 쉰다.
 * 탭끼리는 잠금을 "시작 시각 예약"에만 잠깐 쓰고 요청하는 동안은 쥐지 않는다(가려져 멈춘 탭이 다른 탭을 막지 않게).
 */
internal object WebGallogGate {
    private const val START_GAP = 1_300L
    private const val BLOCK_MILLIS = 20 * 60_000L
    /** 쓰기(삭제 POST): 앞 응답 뒤 이만큼도 지킨다(앱 GallogWork.GAP_MILLIS와 같음). */
    private const val DONE_GAP = 900L
    private const val STORE = "dcc-gallog-gate"
    private const val LAST_START = "dcc-gallog-last"
    private val mutex = Mutex()
    /** 문을 쥐지 않고 답을 기다리는 방명록 쓰기 수. 다른 요청은 그 답까지 기다린다(앱 RequestGate와 같음). */
    private val overlapping = MutableStateFlow(0)
    suspend fun awaitTurn() = mutex.withLock {}
    // 저장소에 못 적어도(가득 참 등) 이 탭의 간격은 지킨다.
    private var lastStart: Double? = null
    /** 이 탭의 앞 요청이 끝난 시각(벽시계). */
    private var lastDone: Double? = null

    // 막힌 적 있으면 저장해 탭 전체가 느리게, 한 쪽만 빈 응답이면 이 탭의 이번 실행만 느리게(앱 GallogWork와 같음).
    private var savedSlow = GallogSlow()
    private var runSlow = GallogSlow()
    private fun wall() = webNow().toLong()
    private val slow: GallogSlow get() = if (savedSlow.step(wall()) > 0) savedSlow else runSlow
    val slowed: Boolean get() = slow.step(wall()) > 0
    val currentGapMillis: Long get() = slow.startGap(wall(), START_GAP)
    private var blockedUntil: Double? = null

    /** 다른 탭이 막힘·느림을 적었을 수 있어 쓸 때마다 다시 읽는다. */
    private fun load() {
        // 사이트 데이터가 막혀 있으면(개인 정보 보호 등) 던진다: 이 탭의 값만 쓴다.
        val saved = runCatching { localStorage.getItem(STORE) }.getOrNull() ?: return
        val line = saved.substringBefore('\n')
        savedSlow = GallogSlow.read(line, wall())
        blockedUntil = saved.substringAfter('\n', "").toDoubleOrNull()
        if (line == "slow") save() // 예전 판 기록: 하루를 셀 시각을 적어 둔다.
    }

    init { load() }

    fun blockedLeftMillis(): Long? {
        load()
        return blockedUntil?.let { (minOf(it, webNow() + BLOCK_MILLIS) - webNow()).toLong() }?.takeIf { it > 0 }
    }

    private fun save() = runCatching { localStorage.setItem(STORE, "${savedSlow.saved()}\n${blockedUntil ?: ""}") }

    // 시작 시각은 탭끼리 나누므로 벽시계(Date.now)로 적는다. 예약은 잠금 안에서 읽고 바로 적어 두 탭이 같은 자리를 잡지 않는다.
    private suspend fun spaced(gap: Long) {
        while (true) {
            val at = webReserveStart(LAST_START, gap, lastStart) ?: reserveStart(lastStart, webNow(), gap)
            lastStart = at
            // 다른 탭들이 앞자리를 잡았으면 간격 여러 개만큼 기다린다(reserveStart가 1분 넘게는 잡지 않는다).
            delay((at - webNow()).toLong().coerceIn(0, 60_000 + gap))
            // 가려진 탭은 타이머가 늦게 깨어, 그사이 뒷자리를 잡은 다른 탭과 간격이 좁아질 수 있다: 0.2초 넘게 늦었고 뒤에 잡은 탭이 있으면 다시 잡는다.
            val later = runCatching { localStorage.getItem(LAST_START)?.toDoubleOrNull() }.getOrNull() ?: at
            if (!retakeSlot(at, webNow(), later, gap)) return
        }
    }

    private suspend fun raw(url: String, xhr: Boolean): WebReply = webGet(url, xhr)

    suspend fun get(url: String, xhr: Boolean = false): WebReply = mutex.withLock {
        overlapping.first { it == 0 }
        try { send(url, xhr) } finally { lastDone = webNow() }
    }

    /**
     * 갤로그 쓰기(삭제). 앱 GallogWork.send의 POST와 같다: 앞 요청 시작 뒤 1.3초(막힐 때마다 두 배)와 앞 응답 뒤 0.9초를 지키고,
     * 막힘(200 + 빈 본문)은 보지 않는다(삭제는 빈 응답을 그 글만 "제외"로 다룬다). 막힌 동안에도 거절하지 않는다(앱과 같음).
     * [unspaced](방명록 쓰기)는 앞 응답도 기다리지 않고 바로 보내고(간격은 GuestbookExecutionRunner), 막히면 한 줄로 1초부터 두 배씩 늦춘다(앱과 같음).
     */
    suspend fun post(url: String, form: String, referrer: String? = null, unspaced: Boolean = false): WebReply {
        mutex.withLock {
            load()
            if (!unspaced || slowed || otherTabAhead()) return spacedPost(url, form, referrer, unspaced)
            spaced(0)
            overlapping.update { it + 1 }
        }
        return try { webPost(url, form, referrer) } finally { lastDone = webNow(); overlapping.update { it - 1 } }
    }

    private fun otherTabAhead() =
        runCatching { localStorage.getItem(LAST_START)?.toDoubleOrNull() }.getOrNull()?.let { it > webNow() } == true

    private suspend fun spacedPost(url: String, form: String, referrer: String?, unspaced: Boolean): WebReply {
        overlapping.first { it == 0 }
        // 다른 탭이 뒷자리를 잡아 뒀으면 그 요청과 겹치지 않게 간격을 지킨다.
        val free = unspaced && !otherTabAhead()
        // 앞 응답 뒤 0.9초를 먼저 기다리고 시작 자리를 잡는다: 잡은 시각이 실제 시작이라야 다음 요청의 1.3초가 맞다(앱은 둘의 최댓값 뒤 시작을 적는다).
        if (!free) lastDone?.let { (it + DONE_GAP - webNow()).toLong().takeIf { w -> w > 0 }?.let { w -> delay(w) } }
        spaced(if (free) slow.guestbookGap(wall(), GallogSlow.GUESTBOOK_GAP_MILLIS) else currentGapMillis)
        return try { webPost(url, form, referrer) } finally { lastDone = webNow() }
    }

    private suspend fun send(url: String, xhr: Boolean): WebReply {
        load()
        spaced(currentGapMillis)
        if (blockedLeftMillis() != null) throw WebGallogBlocked()
        val reply = raw(url, xhr)
        if (reply.status == 0) throw Exception("통신 오류 ${reply.text}")
        if (reply.status == 200 && reply.text.isBlank()) {
            // 한 쪽만 빈 응답일 때가 있어 첫 화면까지 비어야 막힘으로 본다(앱과 같음).
            spaced(slow.atLeastOnce(wall()).startGap(wall(), START_GAP))
            val home = runCatching { raw("/", false) }.getOrNull()
            if (home?.status == 200 && home.text.isBlank()) {
                // 앞 막힘이 풀린 걸 본 적 없으면 같은 막힘이라 더 늦추지 않는다.
                savedSlow = if (blockedUntil == null) savedSlow.blockedAgain(wall()) else savedSlow.atLeastOnce(wall())
                blockedUntil = webNow() + BLOCK_MILLIS
                save()
                throw WebGallogBlocked()
            }
            runSlow = runSlow.atLeastOnce(wall())
            throw Exception("갤로그 빈 응답")
        }
        if (reply.status == 200 && blockedUntil != null) { blockedUntil = null; save() }
        return reply
    }

    /** 막힌 기록이 남아 있고 기다릴 시간이 지났으면 첫 화면으로 풀렸는지 본다(앱 Cleaner.checkGallogOpen과 같음). */
    suspend fun checkOpen() {
        if (blockedLeftMillis() == null && blockedUntil != null)
            try { get("/") } catch (e: CancellationException) { throw e } catch (_: Exception) {}
    }

    suspend fun awaitOpen(onMinutes: (Int) -> Unit) {
        while (true) {
            val left = blockedLeftMillis() ?: return
            onMinutes(((left + 59_999) / 60_000).toInt().coerceAtLeast(1))
            delay(minOf(left, 30_000L))
        }
    }
}

/**
 * 로그인한 채 받은 갤로그 첫 주소(/)에서 내 식별코드: 옮겨 간 주소([url]), 아니면 본문의 location.replace("…/아이디")
 * (2026-12-14 시뮬레이터에서 실제 응답 확인: 200 + 이 스크립트 한 줄), 아니면 프로필 그림 주소(gid=). 모르면 null.
 */
internal fun loggedInUidFrom(url: String, text: String): String? =
    normalizeGallogUid(url)
        ?: Regex("""location\.replace\(\s*["']([^"']+)["']""").find(text)?.groupValues?.get(1)?.let(::normalizeGallogUid)
        ?: Regex("""gallog_upimg\.php\?mode=profile&(?:amp;)?gid=([A-Za-z0-9_]+)""").find(text)?.groupValues?.get(1)?.lowercase()

package com.dccleaner.app.runtime

import kotlinx.coroutines.CoroutineDispatcher

/**
 * 일반 삭제 엔진([DccleanerExecutionEngine])이 플랫폼에서 빌려 쓰는 것. 앱(JVM)은 예전 그대로 GallogWork·KeptPosts·ScreenInView·
 * KeepAwake·RE2로 잇고, 아이폰 사파리(Wasm)는 웹 판으로 잇는다. 엔진마다 하나씩 만든다(정규식 캐시가 엔진마다 따로였다).
 */
internal interface DeleteEngineHost {
    /** 갤로그에 요청을 몰아 보내는 동안(그사이 미뤄도 되는 갤로그 일은 쉰다). */
    suspend fun <T> duringGallogWork(block: suspend () -> T): T
    /** 갤로그가 막혀 멈춘 삭제의 안내. 막혀 있지 않으면 null. */
    fun gallogBlockedStopMessage(): String?
    /** 하루 안에 갤로그가 막힌 적 있어 요청을 늦추고 있는지. */
    val gallogSlowed: Boolean
    /** 갤로그 문을 쥔 요청과 앞에 줄 선 요청이 끝날 때까지 기다린다(방명록 쓰기가 문 앞에 쌓이지 않게). */
    suspend fun awaitGallogTurn()
    /** 잠자기를 막기 시작한 것(닫으면 푼다). 이 플랫폼에서 엔진이 막지 않으면 null. */
    fun holdAwake(): AutoCloseable?
    /** 앱(화면)을 보고 있는지. 캡챠 대기 중 다시 지워 보는 간격에 쓴다. */
    val foreground: Boolean
    /** 앱으로 돌아온 횟수. 바뀌면 캡챠 대기 중 바로 다시 지워 본다. */
    val screenReturns: Long
    fun keptCounts(owner: String, postNo: String): KeptCounts?
    fun rememberCounts(owner: String, postNo: String, counts: KeptCounts)
    fun isOthersPost(owner: String, postUrl: String): Boolean
    fun rememberOthersPost(owner: String, postUrl: String)
    /** 진행 로그 줄 앞 시각("HH:mm:ss"). */
    fun logTimestamp(): String
    /**
     * 정규식 [regexText]가 [text]를 지울 대상으로 고르는지. 쓸 수 없는 정규식이면 null(남긴다). 판정 시간 초과면 [onTimeout]을 부르고 false.
     */
    fun regexSelects(regexText: String, text: String, negate: Boolean, mayBeCut: Boolean, onTimeout: () -> Unit): Boolean?
}

internal expect fun deleteEngineHost(): DeleteEngineHost

/** 엔진·컨트롤러의 기본 코루틴 자리. 앱은 Dispatchers.IO. */
internal expect val deleteEngineDispatcher: CoroutineDispatcher

/** 앱(JVM)에서는 [lock]으로 잠그고(synchronized), 한 줄로 도는 사파리(Wasm)에서는 그냥 부른다. */
internal expect inline fun <R> lockOn(lock: Any, block: () -> R): R

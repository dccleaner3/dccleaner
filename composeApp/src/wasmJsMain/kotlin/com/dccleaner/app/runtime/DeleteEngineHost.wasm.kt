package com.dccleaner.app.runtime

import com.dccleaner.app.network.WebGallogGate
import com.dccleaner.app.web.webClock
import com.dccleaner.re2kt.Pattern
import com.dccleaner.re2kt.compileDeletionRegex
import com.dccleaner.re2kt.selectsForDeletion
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** 아이폰 사파리: 삭제가 도는지(갤러리 종류 채우기가 그동안 쉰다, 앱 GallogWork.during과 같음). */
internal val webDeleteRunning = MutableStateFlow(0)

/** 앱으로 돌아온 것과 같은 일(닫은 덮개를 다시 엶·탭으로 돌아옴). 캡챠 대기 중인 엔진이 바로 다시 지워 본다. */
internal object WebScreen {
    var returns = 0L
        private set
    fun returned() { returns++ }
}

private class WebDeleteEngineHost : DeleteEngineHost {
    override suspend fun <T> duringGallogWork(block: suspend () -> T): T {
        webDeleteRunning.update { it + 1 }
        try { return block() } finally { webDeleteRunning.update { it - 1 } }
    }
    override val gallogSlowed: Boolean get() = WebGallogGate.slowed
    override suspend fun awaitGallogTurn() = WebGallogGate.awaitTurn()
    override fun gallogBlockedStopMessage(): String? =
        WebGallogGate.blockedLeftMillis()?.let { "디시가 갤로그를 잠시 막았어요 · 약 ${((it + 59_999) / 60_000).coerceAtLeast(1)}분 뒤 다시 시작해 주세요" }
    // 화면 켜 두기는 웹 화면이 삭제 중에 잡는다(WebCleanerApp).
    override fun holdAwake(): AutoCloseable? = null
    // 사파리는 가려지면 멈추니 도는 동안은 늘 보는 중이다.
    override val foreground: Boolean get() = true
    override val screenReturns: Long get() = WebScreen.returns
    // 조건으로 남긴 글은 앱처럼 기기(이 사이트 IndexedDB)에 계정별로 남긴다(WebKeptPosts).
    override fun keptCounts(owner: String, postNo: String): KeptCounts? = WebKeptPosts.counts(owner, postNo)
    override fun rememberCounts(owner: String, postNo: String, counts: KeptCounts) = WebKeptPosts.rememberCounts(owner, postNo, counts)
    override fun isOthersPost(owner: String, postUrl: String): Boolean = WebKeptPosts.isOthersPost(owner, postUrl)
    override fun rememberOthersPost(owner: String, postUrl: String) = WebKeptPosts.rememberOthersPost(owner, postUrl)
    override fun logTimestamp(): String = webClock()
    private val compiledRegexes = HashMap<String, Pattern?>()
    // 앱(JvmDeleteEngineHost)과 같다: 쓸 수 없는 식이면 null(남김), 판정은 앱 규칙을 옮긴 re2kt.
    override fun regexSelects(regexText: String, text: String, negate: Boolean, mayBeCut: Boolean, onTimeout: () -> Unit): Boolean? {
        val pattern = compiledRegexes.getOrPut(regexText) { compileDeletionRegex(regexText) } ?: return null
        return pattern.selectsForDeletion(text, negate, mayBeCut = mayBeCut, onTimeout = onTimeout)
    }
}

internal actual fun deleteEngineHost(): DeleteEngineHost = WebDeleteEngineHost()

internal actual val deleteEngineDispatcher: CoroutineDispatcher get() = Dispatchers.Default

internal actual inline fun <R> lockOn(lock: Any, block: () -> R): R = block()

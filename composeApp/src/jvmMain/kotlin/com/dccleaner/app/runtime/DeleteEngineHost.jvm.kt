package com.dccleaner.app.runtime

import com.dccleaner.re2j.Pattern
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

private class JvmDeleteEngineHost : DeleteEngineHost {
    private val compiledRegexes = ConcurrentHashMap<String, Optional<Pattern>>()

    override suspend fun <T> duringGallogWork(block: suspend () -> T): T = GallogWork.during(block)
    override val gallogSlowed: Boolean get() = GallogWork.slowed
    override suspend fun awaitGallogTurn() = GallogWork.gate.awaitTurn()
    override fun gallogBlockedStopMessage(): String? = com.dccleaner.app.runtime.gallogBlockedStopMessage()
    // 플랫폼 구현이 없으면(안드로이드·테스트) 잡지 않는다. 공유 카운트를 늘려 다른 일의 hold를 가리지 않게.
    override fun holdAwake(): AutoCloseable? = if (KeepAwake.platform == null) null else KeepAwake.hold()
    override val foreground: Boolean get() = ScreenInView.foreground
    override val screenReturns: Long get() = ScreenInView.returns.get()
    override fun keptCounts(owner: String, postNo: String): KeptCounts? = KeptPosts.counts(owner, postNo)
    override fun rememberCounts(owner: String, postNo: String, counts: KeptCounts) = KeptPosts.rememberCounts(owner, postNo, counts)
    override fun isOthersPost(owner: String, postUrl: String): Boolean = KeptPosts.isOthersPost(owner, postUrl)
    override fun rememberOthersPost(owner: String, postUrl: String) = KeptPosts.rememberOthersPost(owner, postUrl)
    override fun logTimestamp(): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    override fun regexSelects(regexText: String, text: String, negate: Boolean, mayBeCut: Boolean, onTimeout: () -> Unit): Boolean? {
        val pattern = compiledRegexes.computeIfAbsent(regexText) { Optional.ofNullable(compileDeletionRegex(it)) }.orElse(null)
            ?: return null
        return pattern.selectsForDeletion(text, negate, mayBeCut = mayBeCut, onTimeout = onTimeout)
    }
}

internal actual fun deleteEngineHost(): DeleteEngineHost = JvmDeleteEngineHost()

internal actual val deleteEngineDispatcher: CoroutineDispatcher get() = Dispatchers.IO

@Suppress("NOTHING_TO_INLINE")
internal actual inline fun <R> lockOn(lock: Any, block: () -> R): R = synchronized(lock, block)

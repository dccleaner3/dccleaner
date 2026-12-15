package com.dccleaner.app.recap

import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.runtime.KeepAwake
import com.dccleaner.app.ui.screen.CommentDccons
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toKotlinLocalDate
import java.time.ZoneId

/** 리캡 기준 시간대(디시와 같은 한국 시간). */
internal val RECAP_ZONE: ZoneId = ZoneId.of("Asia/Seoul")

internal actual object RecapHost {
    actual fun currentGallog(): RecapGallog? = CommentDccons.cleaner
    /** 로그인 없이 읽을 Cleaner: 앱 Cleaner가 있으면 같은 앱 로그로(문의 때 멈춘 까닭을 볼 수 있게). */
    actual fun guestGallog(uid: String): RecapGallog = CommentDccons.cleaner?.newGuest(uid) ?: Cleaner().asGuestOf(uid)
    actual val busy: Flow<Boolean> get() = GallogWork.busy
    actual val slowed: Boolean get() = GallogWork.slowed
    actual suspend fun awaitGallogOpen(onMinutes: (Int) -> Unit) = GallogWork.awaitOpen(onMinutes)
    actual suspend fun <T> reading(block: suspend () -> T): T = GallogWork.reading(block)
    actual suspend fun <T> notReading(block: suspend () -> T): T = GallogWork.notReading(block)
    actual fun keepAwake(): AutoCloseable = KeepAwake.hold()
    actual val blockedTip: String get() = RECAP_BLOCKED_TIP
    actual val dispatcher: CoroutineDispatcher get() = Dispatchers.IO
    actual val pageDelayMillis: Long get() = Cleaner.PAGE_REQUEST_DELAY
    actual fun today(): LocalDate = java.time.LocalDate.now(RECAP_ZONE).toKotlinLocalDate()
    actual fun nanoTime(): Long = System.nanoTime()
}

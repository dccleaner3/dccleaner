package com.dccleaner.app.runtime

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** 갤로그에 요청을 몰아 보내는 일(삭제·방명록)이 도는 수. 그동안 갤러리 종류 채우기처럼 미뤄도 되는 갤로그 요청은 쉰다. */
object GallogWork {
    private val active = MutableStateFlow(0)

    suspend fun <T> during(block: suspend () -> T): T {
        active.update { it + 1 }
        try {
            return block()
        } finally {
            active.update { it - 1 }
        }
    }

    val isBusy: Boolean get() = active.value > 0
    val busy: Flow<Boolean> = active.map { it > 0 }

    suspend fun awaitIdle() {
        active.first { it == 0 }
    }
}

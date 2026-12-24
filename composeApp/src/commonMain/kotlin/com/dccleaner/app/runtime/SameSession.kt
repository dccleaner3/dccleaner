package com.dccleaner.app.runtime

import kotlinx.coroutines.CancellationException

/**
 * [started]는 일을 시작할 때의 로그인 번호, [current]는 지금 번호(로그아웃·만료 때마다 는다). [read] 앞뒤로 둘이 다르면
 * 늦은 답을 돌려주지 않고 부른 일을 멈춘다(앞 계정 목록이 새 계정 화면·저장 선택에 들어가지 않게).
 */
suspend fun <T> sameSession(started: Int, current: () -> Int, read: suspend () -> T): T {
    fun check() { if (current() != started) throw CancellationException("앞 로그인의 답") }
    check()
    return read().also { check() }
}

package com.dccleaner.app.runtime

/**
 * 일반 삭제가 돌고 있었다는 표시(계정·시작 시각만, 지울 목록은 남기지 않는다).
 * 삭제를 시작할 때 남기고 끝까지 지웠거나 사용자가 멈추면 지운다. 앱이 꺼져 멈추면 남아, 다음에 켰을 때
 * 클리너 탭에 "지난 삭제가 멈췄어요"를 보인다(안드로이드는 시스템이 서비스를 다시 살릴 때 알림도).
 * [running]은 앱이 꺼지는 순간까지 돌던 중인지. 엔진이 스스로 멈췄거나(오류·일시정지, 그때 알린다) 재시작 알림을 낸 뒤엔 false라
 * 같은 멈춤을 다시 알리지 않는다. 캡챠 대기는 돌던 중으로 본다. 탭 한 줄은 [running]과 상관없이 표시가 있으면 보인다.
 */
data class StopTrace(val loginId: String, val startedAtMillis: Long, val running: Boolean = true)

/** 엔진이 멈춤 표시를 남기는 곳(앱은 [StopTraceStore] 파일). */
interface StopTraceSink {
    /** null이면 지운다. */
    fun save(trace: StopTrace?)
    /** 돌던 중 표시만 끈다. */
    fun markStopped()
}

/** 같은 계정으로 초고속 작업이 돌면 멈춘 일반 삭제를 그 작업이 이어받은 것이라 표시를 지운다(넘기기 때 지우는 것과 같다). */
fun stopTraceSupersededByFast(trace: StopTrace?, loginId: String?, fastJobActive: Boolean): Boolean =
    fastJobActive && trace != null && trace.loginId.equals(loginId, ignoreCase = true)

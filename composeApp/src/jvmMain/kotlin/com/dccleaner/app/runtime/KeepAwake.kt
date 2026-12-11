package com.dccleaner.app.runtime

/**
 * 몇 시간 도는 일(삭제·갤창랭킹·리캡)이 도는 동안 PC가 잠들지 않게 한다.
 * 데스크톱은 시작할 때 [platform]을 넣는다. 안드로이드는 각 서비스가 웨이크락을 잡으므로 비워 둔다(그러면 아무 일도 안 한다).
 * 여러 일이 겹쳐도 맨 처음 [hold]에서 켜고 마지막 [AutoCloseable.close]에서 끈다.
 */
object KeepAwake {
    /** 잠자기를 막기 시작하고, 닫으면 푼다. 실패하면 예외 대신 아무것도 안 하는 것을 돌려줘야 한다. */
    @Volatile var platform: (() -> AutoCloseable)? = null

    private var holders = 0
    private var active: AutoCloseable? = null

    /** 일을 시작할 때 부르고, 끝날 때(취소·실패 포함) 돌려받은 것을 한 번 닫는다. 두 번 닫아도 한 번만 센다. */
    @Synchronized fun hold(): AutoCloseable {
        if (holders++ == 0) active = runCatching { platform?.invoke() }.getOrNull()
        var closed = false
        return AutoCloseable {
            synchronized(this) {
                if (closed) return@AutoCloseable
                closed = true
                if (--holders == 0) {
                    runCatching { active?.close() }
                    active = null
                }
            }
        }
    }
}

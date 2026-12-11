package com.dccleaner.app.desktop

import com.sun.jna.Native
import com.sun.jna.win32.StdCallLibrary
import java.util.concurrent.CountDownLatch

/**
 * [com.dccleaner.app.runtime.KeepAwake.platform]에 넣는 PC 구현. 잠자기를 막기 시작하고, 돌려준 것을 닫으면 푼다.
 * 맥은 caffeinate를 띄우고(-w: 앱이 죽어도 같이 끝난다), 윈도우는 전용 스레드에서 SetThreadExecutionState를 켜고 끈다
 * (같은 스레드에서 풀어야 한다). 리눅스나 실패하면 아무것도 하지 않는다.
 */
fun desktopKeepAwake(): AutoCloseable {
    val os = System.getProperty("os.name").lowercase()
    return runCatching {
        when {
            os.contains("mac") -> macKeepAwake()
            os.contains("win") -> windowsKeepAwake()
            else -> null
        }
    }.getOrNull() ?: AutoCloseable {}
}

private fun macKeepAwake(): AutoCloseable {
    val process = ProcessBuilder("/usr/bin/caffeinate", "-i", "-w", ProcessHandle.current().pid().toString())
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
    return AutoCloseable { process.destroy() }
}

@Suppress("FunctionName")
private interface Kernel32 : StdCallLibrary {
    fun SetThreadExecutionState(esFlags: Int): Int
}

private const val ES_CONTINUOUS = 0x80000000.toInt()
private const val ES_SYSTEM_REQUIRED = 0x00000001

private fun windowsKeepAwake(): AutoCloseable {
    val kernel32 = Native.load("kernel32", Kernel32::class.java)
    val release = CountDownLatch(1)
    Thread({
        try {
            kernel32.SetThreadExecutionState(ES_CONTINUOUS or ES_SYSTEM_REQUIRED)
            release.await()
        } catch (_: Throwable) {
        } finally {
            runCatching { kernel32.SetThreadExecutionState(ES_CONTINUOUS) }
        }
    }, "keep-awake").apply { isDaemon = true }.start()
    return AutoCloseable { release.countDown() }
}

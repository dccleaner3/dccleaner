package com.dccleaner.app.runtime

import java.io.File

/** 시스템이 서비스를 다시 살렸을 때 멈춤 알림을 낼지. 돌던 중에 꺼졌고, 지금 삭제가 돌지 않고, 앱을 보고 있지 않을 때만. */
fun notifiesStopOnRestart(trace: StopTrace?, deleting: Boolean, appInFront: Boolean): Boolean =
    trace?.running == true && !deleting && !appInFront

/** 표시 한 개를 파일 하나에 둔다. 안드로이드는 백업에서 빠지는 noBackupFilesDir, PC는 앱 데이터 폴더. 읽기·쓰기 실패는 표시 없음으로 본다. */
class StopTraceStore(private val file: File) : StopTraceSink {
    @Synchronized fun load(): StopTrace? = runCatching {
        val lines = file.takeIf(File::isFile)?.readText(Charsets.UTF_8)?.lines() ?: return null
        StopTrace(lines[0].takeIf(String::isNotBlank) ?: return null, lines[1].toLong(), lines.getOrNull(2) == "1")
    }.getOrNull()

    /** null이면 지운다. */
    @Synchronized override fun save(trace: StopTrace?) {
        runCatching {
            if (trace == null) file.delete()
            else file.apply { parentFile?.mkdirs() }
                .writeText("${trace.loginId}\n${trace.startedAtMillis}\n${if (trace.running) 1 else 0}", Charsets.UTF_8)
        }
    }

    /** 돌던 중 표시만 끈다(표시가 없거나 이미 꺼졌으면 그대로). */
    @Synchronized override fun markStopped() {
        load()?.takeIf { it.running }?.let { save(it.copy(running = false)) }
    }
}

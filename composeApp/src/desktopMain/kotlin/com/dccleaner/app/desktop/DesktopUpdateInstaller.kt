package com.dccleaner.app.desktop

import com.dccleaner.app.update.InstallOutcome
import com.dccleaner.app.update.UpdatePlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/** 실행 파일이 `<이름>.app/Contents/MacOS/` 바로 아래일 때만 그 앱 묶음. 개발 실행(JDK의 java)은 null. */
internal fun macBundleOf(launcher: File): File? {
    val macOs = launcher.parentFile ?: return null
    val contents = macOs.parentFile ?: return null
    val bundle = contents.parentFile ?: return null
    return bundle.takeIf { macOs.name == "MacOS" && contents.name == "Contents" && it.name.endsWith(".app") }
}

/** 설치된 윈도우 앱의 실행 파일인지. 개발 실행(java.exe 등)은 false. */
internal fun isInstalledWindowsLauncher(launcher: File): Boolean =
    launcher.name.endsWith(".exe", true) && !launcher.name.startsWith("java", true)

/**
 * 받은 설치 파일과 푼 폴더(맥 약 200MB)를 지운다. 앱을 켤 때는 설치가 끝났거나 멈춘 뒤라 다시 쓸 일이 없다
 * (다시 시도하면 새로 받는다). 정해진 이름만 지우고, 실패 원인을 볼 설치 기록은 남긴다.
 */
internal fun removeDownloadedUpdate(workDir: File) {
    listOf("update.zip", "update.msi", "update.zip.part", "update.msi.part", "staging").forEach {
        runCatching { File(workDir, it).deleteRecursively() }
    }
}

/** 스크립트가 남긴 결과 한 줄을 사용자 문구로. 성공이면 null. */
internal fun installResultMessage(result: String?): String? {
    val line = result?.trim().orEmpty()
    if (line.isEmpty() || line == "ok") return null
    // 설치가 실패해도 옛 앱은 그대로 남는다(MSI는 되돌림, 맥은 옮기기 실패 때 되돌림, 시간 초과면 손대지 않음).
    return "지난번 설치가 끝나지 않았어요. 지금 버전은 그대로 쓸 수 있어요."
}

/**
 * 받은 설치 파일로 PC 앱을 바꾼다. 앱이 꺼진 뒤 도는 작은 스크립트가 설치하고 새 앱을 켠다.
 * 스크립트는 시작하자마자 표시 파일을 만들고(그걸 본 뒤에만 앱을 끈다), 끝에 결과를 남긴다(다음 실행 때 실패를 알린다).
 * 윈도우: MSI가 사용자 설치(perUserInstall)라 관리자 창 없이 조용히 설치된다. 경로는 환경 변수로 넘긴다.
 * 맥: 새 앱을 지금 앱과 같은 폴더에 숨은 이름으로 먼저 복사해 둔 뒤, 같은 폴더 안 이름 바꾸기로 교체한다.
 *     그 폴더에 쓸 수 없으면 Finder에 새 앱을 보여 주고 멈춘다.
 */
object DesktopUpdateInstaller {
    val platform: UpdatePlatform? = System.getProperty("os.name").lowercase().let {
        when {
            it.contains("win") -> UpdatePlatform.WINDOWS
            it.contains("mac") -> UpdatePlatform.MACOS
            else -> null
        }
    }

    val workDir: File get() = File(DesktopPaths.appDataDir, "updates")
    private val marker: File get() = File(workDir, "install-started")
    private val result: File get() = File(workDir, "install-result")
    /** 앱이 스크립트 시작을 못 봐서 실패로 끝냈다는 표시. 늦게 시작한 스크립트는 이걸 보고 아무것도 하지 않는다. */
    private val cancel: File get() = File(workDir, "install-cancel")

    private const val NOT_INSTALLED = "설치한 앱에서만 업데이트할 수 있어요."
    private const val SCRIPT_BLOCKED = "설치를 시작하지 못했어요. 백신 프로그램이 막았을 수 있어요."
    private const val RESTARTS = "잠시 뒤 앱이 꺼졌다가 새 버전으로 다시 켜져요."

    /** 지난번 업데이트가 실패했으면 그 문구(한 번만). 앱을 켤 때 부른다. */
    fun takeLastFailure(): String? {
        cleanMacLeftovers()
        removeDownloadedUpdate(workDir)
        val text = runCatching { result.takeIf { it.exists() }?.readText() }.getOrNull() ?: return null
        result.delete()
        return installResultMessage(text)
    }

    /** 지난번 맥 업데이트가 남긴 숨은 폴더(옛 앱·못 옮긴 새 앱)를 지운다. 정해진 두 이름만. */
    private fun cleanMacLeftovers() {
        if (platform != UpdatePlatform.MACOS) return
        val launcher = ProcessHandle.current().info().command().orElse(null)?.let(::File) ?: return
        val bundle = macBundleOf(launcher) ?: return
        val parent = bundle.parentFile ?: return
        runCatching {
            File(parent, ".${bundle.name}.old").deleteRecursively()
            File(parent, ".${bundle.name}.new").deleteRecursively()
        }
    }

    suspend fun install(file: File): InstallOutcome = withContext(Dispatchers.IO) {
        val launcher = ProcessHandle.current().info().command().orElse(null)?.let(::File)
            ?: return@withContext InstallOutcome.Failed(NOT_INSTALLED)
        marker.delete()
        result.delete()
        cancel.delete()
        when (platform) {
            UpdatePlatform.WINDOWS -> installWindows(file, launcher)
            UpdatePlatform.MACOS -> installMac(file, launcher)
            else -> InstallOutcome.Failed(NOT_INSTALLED)
        }
    }

    private suspend fun installWindows(msi: File, launcher: File): InstallOutcome {
        if (!isInstalledWindowsLauncher(launcher)) return InstallOutcome.Failed(NOT_INSTALLED)
        val script = File(workDir, "install-update.cmd")
        script.writeText(WINDOWS_SCRIPT.replace("\n", "\r\n"))
        // 경로는 환경 변수로 넘긴다: cmd의 따옴표 규칙과 한글·띄어쓰기 경로 문제를 피한다.
        // 바깥 cmd가 %UPD_SCRIPT%를 펼친 뒤 start가 최소화한 창에서 스크립트를 돌린다.
        val started = runCatching {
            ProcessBuilder("cmd.exe", "/d", "/c", "start", "\"\"", "/min", "cmd.exe", "/d", "/c", "call", "\"%UPD_SCRIPT%\"")
                .directory(workDir)
                .apply {
                    environment()["UPD_SCRIPT"] = script.absolutePath
                    environment()["UPD_MSI"] = msi.absolutePath
                    environment()["UPD_EXE"] = launcher.absolutePath
                    environment()["UPD_MARK"] = marker.absolutePath
                    environment()["UPD_RESULT"] = result.absolutePath
                    environment()["UPD_CANCEL"] = cancel.absolutePath
                    environment()["UPD_LOG"] = File(workDir, "install-update.log").absolutePath
                }
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        }.isSuccess
        if (!started || !waitForMarker()) return giveUp()
        exitSoon()
        return InstallOutcome.Started(RESTARTS)
    }

    private suspend fun installMac(zip: File, launcher: File): InstallOutcome {
        val bundle = macBundleOf(launcher) ?: return InstallOutcome.Failed(NOT_INSTALLED)
        val parent = bundle.parentFile ?: return InstallOutcome.Failed(NOT_INSTALLED)
        val staging = File(workDir, "staging")
        val incoming = File(parent, ".${bundle.name}.new")
        val backup = File(parent, ".${bundle.name}.old")
        // 지난번 업데이트에서 남은 것만 지운다(정해진 이름 세 곳).
        staging.deleteRecursively()
        incoming.deleteRecursively()
        backup.deleteRecursively()
        staging.mkdirs()
        if (run("/usr/bin/ditto", "-x", "-k", zip.absolutePath, staging.absolutePath) != 0) {
            return InstallOutcome.Failed("받은 파일을 풀지 못했어요.")
        }
        val fresh = staging.listFiles()?.singleOrNull { it.name.endsWith(".app") }
            ?: return InstallOutcome.Failed("받은 파일에 앱이 없어요.")
        run("/usr/bin/xattr", "-dr", "com.apple.quarantine", fresh.absolutePath)

        // 지금 앱 폴더에 미리 복사해 쓰기를 확인한다. 안 되면(다운로드 폴더에서 바로 실행·권한 없음) Finder로.
        val translocated = bundle.absolutePath.contains("/AppTranslocation/")
        if (translocated || run("/usr/bin/ditto", fresh.absolutePath, incoming.absolutePath) != 0 || !incoming.isDirectory) {
            incoming.deleteRecursively()
            run("/usr/bin/open", "-R", fresh.absolutePath)
            return InstallOutcome.NeedsUser(
                "새 버전을 직접 옮겨 주세요",
                "'앱 끄기'를 누른 뒤, Finder에 보이는 새 디시클리너를 응용\u00A0프로그램 폴더로 끌어 놓고 '대치'를 눌러 주세요.",
                canRetry = false,
                offersQuit = true
            )
        }
        val script = File(workDir, "install-update.sh")
        script.writeText(MAC_SCRIPT)
        val started = runCatching {
            ProcessBuilder(
                "/bin/sh", script.absolutePath, ProcessHandle.current().pid().toString(),
                bundle.absolutePath, incoming.absolutePath, backup.absolutePath, marker.absolutePath, result.absolutePath, cancel.absolutePath
            ).directory(workDir).redirectErrorStream(true).redirectOutput(File(workDir, "install-update.log")).start()
        }.isSuccess
        if (!started || !waitForMarker()) {
            val outcome = giveUp()
            incoming.deleteRecursively()
            return outcome
        }
        exitSoon()
        return InstallOutcome.Started(RESTARTS)
    }

    private fun giveUp(): InstallOutcome {
        runCatching { cancel.writeText("cancel") }
        return InstallOutcome.Failed(SCRIPT_BLOCKED)
    }

    /** 백신 검사로 늦게 뜨는 경우를 생각해 5초까지 기다린다. */
    private suspend fun waitForMarker(): Boolean {
        repeat(50) {
            if (marker.exists()) return true
            delay(100)
        }
        return marker.exists()
    }

    private fun run(vararg command: String): Int = runCatching {
        val process = ProcessBuilder(*command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
        if (!process.waitFor(120, TimeUnit.SECONDS)) { process.destroy(); -1 } else process.exitValue()
    }.getOrDefault(-1)

    /** "설치 중" 화면이 한 번 그려진 뒤 끈다. 스크립트는 이 앱이 끝나기를 기다린다. */
    private suspend fun exitSoon() {
        Thread {
            Thread.sleep(1_500)
            exitProcess(0)
        }.apply { isDaemon = false }.start()
        delay(1)
    }

    // 환경 변수: UPD_MSI·UPD_EXE·UPD_MARK·UPD_RESULT·UPD_CANCEL·UPD_LOG. 리디렉트는 줄 앞에(한 자리 숫자 뒤 > 는 번호로 읽힘). 스크립트 글자는 ASCII만(코드 페이지 문제 피함).
    // 앱은 한 번에 하나만 켜지므로 같은 이름의 exe가 모두 끝나기를 기다린다(런처가 자식을 띄워도 둘 다 기다림).
    private val WINDOWS_SCRIPT = """
        @echo off
        setlocal
        >"%UPD_MARK%" echo started
        for %%F in ("%UPD_EXE%") do (
          set "NAME=%%~nxF"
          set "DIR=%%~dpF"
        )
        set "DIR=%DIR:~0,-1%"
        set /a N=0
        :wait
        tasklist /FI "IMAGENAME eq %NAME%" /NH 2>NUL | find /I "%NAME%" >NUL
        if errorlevel 1 goto install
        set /a N+=1
        if %N% GEQ 120 (
          >"%UPD_RESULT%" echo fail timeout
          goto end
        )
        ping -n 2 127.0.0.1 >NUL
        goto wait
        :install
        ping -n 2 127.0.0.1 >NUL
        if exist "%UPD_CANCEL%" goto end
        msiexec /i "%UPD_MSI%" /qn /norestart INSTALLDIR="%DIR%" /l*v "%UPD_LOG%"
        set "RC=%errorlevel%"
        set "OUT=fail %RC%"
        if "%RC%"=="0" set "OUT=ok"
        if "%RC%"=="3010" set "OUT=ok"
        >"%UPD_RESULT%" echo %OUT%
        start "" "%UPD_EXE%"
        :end
    """.trimIndent() + "\n"

    // 인자: 1=기다릴 PID 2=지금 앱 3=같은 폴더에 미리 복사한 새 앱 4=같은 폴더의 옛 앱 자리 5=표시 파일 6=결과 파일 7=취소 표시.
    // 같은 폴더 안 이름 바꾸기만 쓴다. 지우는 명령은 쓰지 않는다(남은 것은 다음 업데이트 때 앱이 정한 이름만 지움).
    private val MAC_SCRIPT = """
        #!/bin/sh
        PID="${'$'}1"; OLD="${'$'}2"; NEW="${'$'}3"; BACKUP="${'$'}4"; MARK="${'$'}5"; RESULT="${'$'}6"; CANCEL="${'$'}7"
        echo started > "${'$'}MARK"
        n=0
        while kill -0 "${'$'}PID" 2>/dev/null; do
          n=${'$'}((n+1))
          if [ "${'$'}n" -ge 240 ]; then echo "fail timeout" > "${'$'}RESULT"; exit 0; fi
          sleep 0.5
        done
        if [ -e "${'$'}CANCEL" ]; then exit 0; fi
        if mv "${'$'}OLD" "${'$'}BACKUP"; then
          if mv "${'$'}NEW" "${'$'}OLD"; then
            echo ok > "${'$'}RESULT"
          else
            echo "fail replace" > "${'$'}RESULT"
            mv "${'$'}BACKUP" "${'$'}OLD"
          fi
        else
          echo "fail move" > "${'$'}RESULT"
        fi
        if [ -d "${'$'}OLD" ]; then open "${'$'}OLD"; else open "${'$'}BACKUP"; fi
    """.trimIndent() + "\n"
}

package com.dccleaner.app.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dccleaner.app.model.AppUpdateState
import com.dccleaner.app.ui.card.isVersionNewer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

/** GitHub 릴리스의 파일 하나. [sha256]은 GitHub가 주는 지문(소문자 16진수), 없으면 null. */
data class ReleaseAsset(val name: String, val url: String, val sha256: String?, val size: Long)

data class LatestRelease(val version: String, val assets: List<ReleaseAsset>)

enum class UpdatePlatform { ANDROID, WINDOWS, MACOS }

/** 업데이트 실패 이유. [message]는 사용자에게 그대로 보여 줄 한국어. */
class UpdateException(message: String) : IOException(message)

/** 설치를 맡긴 결과. */
sealed interface InstallOutcome {
    /** 설치를 시작했다. [message]: 다음에 일어날 일. [canHide]: 결과가 안 올 수도 있어 창을 닫게 둘지. */
    data class Started(val message: String, val canHide: Boolean = false) : InstallOutcome
    /** 사용자가 한 번 더 해 줄 일이 있다. */
    data class NeedsUser(val title: String, val message: String, val canRetry: Boolean, val offersQuit: Boolean = false) : InstallOutcome
    data class Failed(val message: String) : InstallOutcome
}

/**
 * 릴리스마다 플랫폼 파일이 하나씩 있다(2026-11-22 v2.8.0: `app-release.apk`, `DCCleaner.Mobile-2.8.0.msi`,
 * `DCCleaner-Mobile-macos-arm64.zip`). 이름 속 버전은 바뀌므로 끝부분으로 고른다. 여러 개면 고르지 않는다(잘못 깔지 않게).
 */
fun pickUpdateAsset(assets: List<ReleaseAsset>, platform: UpdatePlatform): ReleaseAsset? {
    val matches = assets.filter {
        val name = it.name.lowercase()
        when (platform) {
            UpdatePlatform.ANDROID -> name.endsWith(".apk")
            UpdatePlatform.WINDOWS -> name.endsWith(".msi")
            UpdatePlatform.MACOS -> name.endsWith("-macos-arm64.zip")
        }
    }
    return matches.singleOrNull()
}

/** GitHub 응답의 `digest`("sha256:<64자리>")에서 지문만. 형식이 다르면 null. */
fun parseSha256Digest(digest: String?): String? =
    digest?.trim()?.lowercase()?.removePrefix("sha256:")?.takeIf { Regex("[0-9a-f]{64}").matches(it) }

/** 받는 주소는 GitHub 릴리스(및 GitHub가 넘기는 파일 서버)만 믿는다. */
fun isTrustedReleaseHost(host: String): Boolean {
    val h = host.lowercase()
    return h == "github.com" || h.endsWith(".githubusercontent.com")
}

private const val MAX_UPDATE_BYTES = 400L * 1024 * 1024

/**
 * [asset]을 [target]에 받고 지문을 맞춘다. 지문이 없거나 다르면 파일을 지우고 [UpdateException].
 * 리디렉트는 따라가되 HTTPS와 [trustedHost]만 허용한다.
 */
suspend fun downloadVerified(
    asset: ReleaseAsset,
    target: File,
    trustedHost: (String) -> Boolean = ::isTrustedReleaseHost,
    requireHttps: Boolean = true,
    onProgress: (Float) -> Unit = {}
): File = withContext(Dispatchers.IO) {
    val expected = asset.sha256 ?: throw UpdateException("새 버전 파일의 지문이 없어 설치하지 않았어요.")
    target.parentFile?.mkdirs()
    val partial = File(target.parentFile, target.name + ".part")
    try {
        var url = URI(asset.url).toURL()
        var connection: HttpURLConnection
        var hops = 0
        while (true) {
            if ((requireHttps && url.protocol != "https") || !trustedHost(url.host)) {
                throw UpdateException("믿을 수 없는 주소라 받지 않았어요.")
            }
            connection = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "DCCleaner")
                setRequestProperty("Accept", "application/octet-stream")
            }
            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location") ?: throw UpdateException("새 버전 파일 주소를 찾지 못했어요.")
                connection.disconnect()
                if (++hops > 5) throw UpdateException("새 버전 파일 주소를 찾지 못했어요.")
                url = url.toURI().resolve(location).toURL()
                continue
            }
            if (code !in 200..299) throw UpdateException("새 버전 파일을 받지 못했어요. (HTTP $code)")
            break
        }
        val length = connection.contentLengthLong.takeIf { it > 0 } ?: asset.size.takeIf { it > 0 } ?: -1L
        if (length > MAX_UPDATE_BYTES) throw UpdateException("새 버전 파일이 너무 커서 받지 않았어요.")
        val digest = MessageDigest.getInstance("SHA-256")
        var received = 0L
        try {
            connection.inputStream.use { input ->
                partial.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var lastReported = -1
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        received += read
                        if (received > MAX_UPDATE_BYTES) throw UpdateException("새 버전 파일이 너무 커서 받지 않았어요.")
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        val percent = if (length > 0) (received * 100 / length).toInt() else -1
                        if (percent != lastReported) {
                            lastReported = percent
                            onProgress(if (length > 0) (received.toFloat() / length).coerceIn(0f, 1f) else -1f)
                        }
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != expected.lowercase()) throw UpdateException("받은 파일이 원본과 달라 설치하지 않았어요.")
        if (target.exists() && !target.delete()) throw UpdateException("이전에 받은 파일을 지우지 못했어요.")
        if (!partial.renameTo(target)) throw UpdateException("받은 파일을 저장하지 못했어요.")
        target
    } catch (e: CancellationException) {
        partial.delete()
        throw e
    } catch (e: UpdateException) {
        partial.delete()
        throw e
    } catch (e: IOException) {
        partial.delete()
        throw UpdateException("새 버전 파일을 받지 못했어요. 인터넷 연결을 확인해 주세요.")
    }
}

/** 플랫폼마다 받은 파일을 고정 이름으로 둔다(릴리스 파일 이름을 경로에 쓰지 않는다). */
internal fun updateFileName(platform: UpdatePlatform): String = when (platform) {
    UpdatePlatform.ANDROID -> "update.apk"
    UpdatePlatform.WINDOWS -> "update.msi"
    UpdatePlatform.MACOS -> "update.zip"
}

/**
 * "업데이트"를 누르면: 최신 릴리스 → 지금보다 새 버전인지 → 내 플랫폼 파일 → 받기·지문 확인 → 설치를 플랫폼에 맡긴다.
 * 내 플랫폼 파일이 없으면(이름이 바뀐 릴리스 등) 지금처럼 릴리스 페이지를 연다.
 */
class AppUpdateController(
    private val platform: UpdatePlatform,
    private val currentVersion: String,
    private val workDir: File,
    /** 지금 업데이트하면 안 되면 그 이유(예: 삭제 중). 괜찮으면 null. */
    private val blockedReason: () -> String?,
    private val install: suspend (File) -> InstallOutcome,
    private val openReleasePage: () -> Unit,
    /**
     * 있으면 앱이 받지 않고 이 파일 주소를 넘긴다(안드로이드: 브라우저가 받고 사용자가 다운로드 알림을 눌러 설치).
     * 안드로이드는 "앱 설치" 권한이 Play 보호 "유해한 앱" 경고를 부르므로 쓰지 않는다(사용자 2026-11-22).
     */
    private val openDownload: ((ReleaseAsset) -> Unit)? = null,
    private val fetch: suspend () -> LatestRelease? = { ReleaseVersionChecker.fetchLatestRelease() },
    private val download: suspend (ReleaseAsset, File, (Float) -> Unit) -> File =
        { asset, target, progress -> downloadVerified(asset, target, onProgress = progress) }
) {
    var state by mutableStateOf<AppUpdateState>(AppUpdateState.Idle)
        private set

    val isBusy: Boolean get() = state is AppUpdateState.Downloading || state is AppUpdateState.Installing

    private var job: Job? = null

    /** "업데이트"·"다시 시도" 버튼. 이미 받는 중이면 무시한다. */
    fun start(scope: CoroutineScope) {
        if (state is AppUpdateState.Downloading || job?.isActive == true) return
        job = scope.launch { update() }
    }

    /** 받는 중이면 멈춘다(받던 파일은 지운다). 설치를 맡긴 뒤에는 멈출 수 없다. */
    fun cancel() {
        if (state is AppUpdateState.Downloading) job?.cancel()
    }

    private fun blockedNotice(reason: String) = AppUpdateState.Notice("지금은 업데이트 못 해요", reason)

    suspend fun update() {
        if (state is AppUpdateState.Downloading) return
        blockedReason()?.let { state = blockedNotice(it); return }
        state = AppUpdateState.Downloading(-1f)
        try {
            val release = fetch() ?: throw UpdateException("새 버전 정보를 받지 못했어요.")
            // 버튼을 띄운 뒤 릴리스가 내려갔을 수 있다. 지금보다 새 버전일 때만 설치한다.
            if (!isVersionNewer(release.version, currentVersion)) {
                state = AppUpdateState.Notice("이미 최신 버전이에요", "지금 쓰는 ${currentVersion}이 최신이에요.")
                return
            }
            val asset = pickUpdateAsset(release.assets, platform)
            if (asset == null) {
                state = AppUpdateState.Idle
                openReleasePage()
                return
            }
            openDownload?.let { open ->
                open(asset)
                state = AppUpdateState.Notice("새 버전을 받고 있어요", "다 받으면 다운로드 알림을 눌러 설치해 주세요.")
                return
            }
            val file = download(asset, File(workDir, updateFileName(platform))) { state = AppUpdateState.Downloading(it) }
            // 받는 사이 삭제를 시작했을 수 있다. 설치 직전에 다시 본다.
            blockedReason()?.let { state = blockedNotice(it); return }
            state = AppUpdateState.Installing("설치를 준비하고 있어요.")
            state = when (val outcome = install(file)) {
                is InstallOutcome.Started -> AppUpdateState.Installing(outcome.message, outcome.canHide)
                is InstallOutcome.NeedsUser -> AppUpdateState.Waiting(outcome.title, outcome.message, outcome.canRetry, outcome.offersQuit)
                is InstallOutcome.Failed -> AppUpdateState.Failed(outcome.message)
            }
        } catch (e: CancellationException) {
            state = AppUpdateState.Idle
            throw e
        } catch (e: UpdateException) {
            state = AppUpdateState.Failed(e.message ?: "업데이트하지 못했어요.")
        } catch (e: Exception) {
            state = AppUpdateState.Failed("업데이트하지 못했어요.")
        }
    }

    /** 설치를 맡긴 뒤 나중에 실패가 도착했을 때(안드로이드 설치 결과, 지난번 PC 설치 결과). */
    fun reportInstallFailure(message: String) {
        state = AppUpdateState.Failed(message)
    }

    /** 설치를 맡긴 뒤 사용자가 한 번 더 해 줄 일이 생겼을 때(안드로이드 설치 확인 창 등). */
    fun reportNeedsUser(title: String, message: String) {
        state = AppUpdateState.Waiting(title, message, canRetry = false)
    }

    /** 창을 닫는다. 받는 중이거나 닫을 수 없는 설치 중에는 그대로. */
    fun dismiss() {
        val current = state
        if (current is AppUpdateState.Downloading) return
        if (current is AppUpdateState.Installing && !current.canHide) return
        state = AppUpdateState.Idle
    }
}

package com.dccleaner.app.desktop

import com.dccleaner.app.model.CollectedPost
import com.dccleaner.app.model.DeleteConditions
import com.dccleaner.app.model.DeleteQueueCheckpoint
import com.dccleaner.app.model.DeleteTaskProgress
import com.dccleaner.app.model.DeleteTaskState
import com.dccleaner.app.model.isEligibleForResume
import com.dccleaner.app.platform.ProxyCleanerStorage
import com.dccleaner.app.runtime.DeleteTaskStorePort
import com.dccleaner.app.runtime.RuntimeLogSink
import com.dccleaner.app.runtime.NoticeScreen
import com.dccleaner.app.storage.DeleteConditionsCodec
import com.dccleaner.app.util.LogVolumeFilter
import com.dccleaner.app.util.RotatingLogFile
import com.dccleaner.app.util.SensitiveLogSanitizer
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.util.prefs.Preferences

object DesktopPaths {
    val appDataDir: File by lazy {
        val osName = System.getProperty("os.name").lowercase()
        val path = when {
            osName.contains("mac") -> File(System.getProperty("user.home"), "Library/Application Support/DCCleaner")
            osName.contains("win") -> File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "DCCleaner")
            else -> File(System.getProperty("user.home"), ".local/share/dccleaner")
        }
        path.apply { mkdirs() }
    }
}

class DesktopThemePreferenceStore(
    private val preferences: Preferences = Preferences.userRoot().node("com/dccleaner/app/desktop/ui")
) {
    fun getDarkTheme(defaultValue: Boolean): Boolean =
        if (preferences.get(KEY_DARK_THEME, null) == null) {
            defaultValue
        } else {
            preferences.getBoolean(KEY_DARK_THEME, defaultValue)
        }

    fun saveDarkTheme(darkTheme: Boolean) {
        preferences.putBoolean(KEY_DARK_THEME, darkTheme)
        preferences.flush()
    }

    fun getRecordGuestbookLog(): Boolean =
        preferences.getBoolean(KEY_RECORD_GUESTBOOK_LOG, false)

    fun saveRecordGuestbookLog(enabled: Boolean) {
        preferences.putBoolean(KEY_RECORD_GUESTBOOK_LOG, enabled)
        preferences.flush()
    }

    /** 2Captcha 키를 두고 쓰지 않는다("어떻게 지울까요"에서 일반). 기본은 키가 있으면 쓴다. */
    fun getTwoCaptchaOff(): Boolean =
        preferences.getBoolean(KEY_TWOCAPTCHA_OFF, false)

    fun saveTwoCaptchaOff(off: Boolean) {
        preferences.putBoolean(KEY_TWOCAPTCHA_OFF, off)
        preferences.flush()
    }

    /** 클리너 탭에서 마지막에 고른 지울 대상. 저장한 적이 없으면 아무것도 안 고른 상태다. */
    fun getDeleteTargets(): Set<String> =
        preferences.get(KEY_DELETE_TARGETS, "").split(',').filterTo(mutableSetOf()) { it == "posting" || it == "comment" }

    fun saveDeleteTargets(targets: Set<String>) {
        preferences.put(KEY_DELETE_TARGETS, targets.sorted().joinToString(","))
        preferences.flush()
    }

    fun getDeleteConditions(): DeleteConditions =
        DeleteConditionsCodec.decode(preferences.get(KEY_DELETE_CONDITIONS, null))

    /** 값이 저장소 한도(8,192자)를 넘으면(아주 긴 정규식) 저장하지 않고 이전 값을 둔 채 false(화면이 알린다). */
    fun saveDeleteConditions(conditions: DeleteConditions): Boolean {
        val encoded = DeleteConditionsCodec.encode(conditions)
        if (encoded.length > Preferences.MAX_VALUE_LENGTH) return false
        runCatching { preferences.put(KEY_DELETE_CONDITIONS, encoded); preferences.flush() }
        return true
    }

    fun getDeleteCommentFirst(): Boolean =
        preferences.getBoolean(KEY_DELETE_COMMENT_FIRST, true)

    fun saveDeleteCommentFirst(commentFirst: Boolean) {
        preferences.putBoolean(KEY_DELETE_COMMENT_FIRST, commentFirst)
        preferences.flush()
    }

    fun getDeveloperMode(): Boolean =
        preferences.getBoolean(KEY_DEVELOPER_MODE, false)

    fun saveDeveloperMode(enabled: Boolean) {
        preferences.putBoolean(KEY_DEVELOPER_MODE, enabled)
        preferences.flush()
    }

    private companion object {
        const val KEY_DARK_THEME = "dark_theme"
        const val KEY_RECORD_GUESTBOOK_LOG = "record_guestbook_log"
        const val KEY_TWOCAPTCHA_OFF = "twocaptcha_off"
        const val KEY_DEVELOPER_MODE = "developer_mode"
        const val KEY_DELETE_TARGETS = "delete_targets"
        const val KEY_DELETE_COMMENT_FIRST = "delete_comment_first"
        const val KEY_DELETE_CONDITIONS = "delete_conditions"
    }
}

class DesktopDeleteTaskStore(
    private val root: File = DesktopPaths.appDataDir,
    private val gson: Gson = Gson()
) : DeleteTaskStorePort {
    private val tasksFile = File(root, "delete_tasks.json")
    private val queueDirectory = File(root, "delete_task_queues")
    private val taskListType = object : TypeToken<List<DeleteTaskProgress>>() {}.type
    private val postListType = object : TypeToken<List<CollectedPost>>() {}.type

    @Synchronized
    override fun getAll(): List<DeleteTaskProgress> = readTasks().sortedByDescending { it.updatedAt }

    @Synchronized
    override fun getForLogin(loginId: String): List<DeleteTaskProgress> =
        readTasks()
            .filter { it.loginId == loginId && it.state.isEligibleForResume() }
            .sortedByDescending { it.updatedAt }

    @Synchronized
    override fun get(taskId: String): DeleteTaskProgress? = readTasks().firstOrNull { it.id == taskId }

    @Synchronized
    override fun save(task: DeleteTaskProgress): Boolean = runCatching {
        val tasks = readTasks().toMutableList()
        val updated = task.copy(
            twoCaptchaApiKey = "",
            updatedAt = System.currentTimeMillis()
        )
        val index = tasks.indexOfFirst { it.id == task.id }
        if (index >= 0) tasks[index] = updated else tasks.add(updated)
        writeTasks(tasks)
    }.getOrDefault(false)

    @Synchronized
    override fun updateState(
        taskId: String,
        state: DeleteTaskState,
        message: String,
        captchaRequired: Boolean
    ): DeleteTaskProgress? {
        val tasks = readTasks().toMutableList()
        val index = tasks.indexOfFirst { it.id == taskId }
        if (index < 0) return null
        val updated = tasks[index].copy(
            state = state,
            statusMessage = message,
            captchaRequired = captchaRequired,
            updatedAt = System.currentTimeMillis()
        )
        tasks[index] = updated
        return if (writeTasks(tasks)) updated else null
    }

    @Synchronized
    override fun remove(taskId: String): Boolean {
        val tasks = readTasks().filterNot { it.id == taskId }
        val saved = writeTasks(tasks)
        if (saved) {
            deleteQueue(taskId)
            deleteCollectedPages(taskId)
        }
        return saved
    }

    @Synchronized
    override fun saveQueue(taskId: String, posts: List<CollectedPost>): Boolean =
        writePostList(queueFile(taskId), posts)

    @Synchronized
    override fun loadRemainingQueue(taskId: String, cursor: Int): List<CollectedPost>? = runCatching {
        val posts = readPostList(queueFile(taskId)) ?: return@runCatching null
        posts.filterIndexed { index, _ ->
            !DeleteQueueCheckpoint.shouldSkipQueueItem(index, cursor.coerceAtLeast(0))
        }
    }.getOrNull()

    @Synchronized
    override fun hasQueue(taskId: String): Boolean = queueFile(taskId).exists()

    @Synchronized
    override fun deleteQueue(taskId: String): Boolean {
        val file = queueFile(taskId)
        file.delete()
        return !file.exists()
    }

    @Synchronized
    override fun saveCollectedPage(taskId: String, page: Int, posts: List<CollectedPost>): Boolean =
        writePostList(collectedPageFile(taskId, page), posts)

    @Synchronized
    override fun findNextMissingCollectedPage(taskId: String, totalPages: Int): Int =
        DeleteQueueCheckpoint.findNextMissingPage(totalPages) { page ->
            collectedPageFile(taskId, page).exists()
        }

    @Synchronized
    override fun loadCollectedPages(taskId: String, totalPages: Int): List<CollectedPost>? = runCatching {
        val posts = mutableListOf<CollectedPost>()
        for (page in DeleteQueueCheckpoint.pagesInQueueOrder(totalPages)) {
            posts.addAll(readPostList(collectedPageFile(taskId, page)) ?: return@runCatching null)
        }
        posts
    }.getOrNull()

    @Synchronized
    override fun deleteCollectedPages(taskId: String): Boolean {
        val directory = collectedPagesDirectory(taskId)
        directory.listFiles()?.forEach { it.delete() }
        return !directory.exists() || directory.delete()
    }

    private fun readTasks(): List<DeleteTaskProgress> = runCatching {
        if (!tasksFile.exists()) return@runCatching emptyList()
        tasksFile.reader(Charsets.UTF_8).use { reader ->
            val tasks = gson.fromJson<List<DeleteTaskProgress>>(reader, taskListType) ?: emptyList()
            // 키는 @Transient라 저장되지 않고, 예전 기록에 없는 목록은 Gson이 null로 둔다. 빈 값으로 맞춘다.
            tasks.map { it.withStoredDefaults() }
        }
    }.getOrDefault(emptyList())

    private fun writeTasks(tasks: List<DeleteTaskProgress>): Boolean = runCatching {
        atomicWriteText(tasksFile, gson.toJson(tasks))
        true
    }.getOrDefault(false)

    private fun queueFile(taskId: String): File = File(queueDirectory, "$taskId.json")
    private fun collectedPagesDirectory(taskId: String): File = File(queueDirectory, "${taskId}_pages")
    private fun collectedPageFile(taskId: String, page: Int): File =
        File(collectedPagesDirectory(taskId), "$page.json")

    private fun writePostList(file: File, posts: List<CollectedPost>): Boolean = runCatching {
        file.parentFile?.let { parent ->
            if (!parent.exists() && !parent.mkdirs()) return@runCatching false
        }
        atomicWriteText(file, gson.toJson(posts))
        true
    }.getOrDefault(false)

    private fun readPostList(file: File): List<CollectedPost>? = runCatching {
        if (!file.exists()) return@runCatching null
        InputStreamReader(file.inputStream(), Charsets.UTF_8).use { reader ->
            gson.fromJson<List<CollectedPost>>(reader, postListType) ?: emptyList()
        }
    }.getOrNull()
}

/**
 * 데스크톱 앱 로그. 예전에는 회전 없이 계속 커졌다(실측 296MB). 10MB마다 압축해 최근 5개(14일)만 둔다.
 * 삭제마다 반복되는 시작·성공 줄은 5분 요약으로 묶고, 묶이지 않은 줄만 마스킹해서 쓴다.
 */
class DesktopFileLogSink(
    file: File = File(DesktopPaths.appDataDir, "dccleaner.log")
) : RuntimeLogSink {
    private val out = RotatingLogFile(file, maxBytes = 10L * 1024 * 1024, keepDays = 14, maxArchives = 5)
    private val volume = LogVolumeFilter()
    private val time = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    override suspend fun addLog(tag: String, message: String) {
        volume.filter(tag, message).forEach { (t, m) ->
            out.append("[${LocalDateTime.now().format(time)}][$t] ${SensitiveLogSanitizer.sanitize(m)}")
        }
    }
}

/**
 * 트레이 알림. 알림(윈도우는 풍선·알림 센터 알림 클릭, 트레이 아이콘 더블클릭)을 누르면 [onOpen]이 마지막 알림의 화면으로 불린다.
 * 맥은 AWT 알림을 눌러도 앱에 신호가 오지 않아 아무 일도 없다(알림은 그대로 보인다).
 */
class DesktopTrayNotifier {
    /** AWT 이벤트 스레드에서 불린다. 인자는 마지막 알림이 가리키는 화면(이미 썼거나 알림이 없었으면 null). */
    @Volatile var onOpen: (NoticeScreen?) -> Unit = {}
    @Volatile private var lastScreen: NoticeScreen? = null

    // 쉬는 동안 툴팁만 바꾸려고 트레이 아이콘을 새로 만들지 않게, 만들었는지 따로 본다.
    private val trayIconLazy = lazy {
        if (!SystemTray.isSupported()) return@lazy null
        // 트레이 아이콘이 알림 창의 아이콘도 된다. 트레이 크기로 미리 줄여야 자동 축소보다 덜 뭉개진다.
        val size = SystemTray.getSystemTray().trayIconSize
        val image = runCatching {
            Thread.currentThread().contextClassLoader.getResourceAsStream("icons/app.png")
                ?.use { ImageIO.read(it) }
                ?.getScaledInstance(size.width, size.height, java.awt.Image.SCALE_SMOOTH)
        }.getOrNull() ?: BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB)
        TrayIcon(image, TRAY_IDLE_TOOLTIP).apply {
            isImageAutoSize = true
            addActionListener {
                val screen = lastScreen
                lastScreen = null
                onOpen(screen)
            }
            runCatching { SystemTray.getSystemTray().add(this) }
        }
    }

    private val trayIcon: TrayIcon? by trayIconLazy

    /** 트레이 아이콘에 마우스를 올리면 보이는 글(진행). 아이콘이 아직 없고 쉬는 중이면 만들지 않는다. */
    fun setTooltip(text: String) {
        if (!trayIconLazy.isInitialized() && text == TRAY_IDLE_TOOLTIP) return
        trayIcon?.toolTip = text
    }

    /** [screen]은 알림을 눌렀을 때 열 화면. */
    fun notify(title: String, message: String, screen: NoticeScreen) {
        lastScreen = screen
        trayIcon?.displayMessage(title, message, TrayIcon.MessageType.INFO)
    }

    companion object {
        /** 알림을 누르면 앱이 열리는지(맥은 신호가 오지 않는다). */
        val clickOpensApp = !System.getProperty("os.name").lowercase().contains("mac")
    }
}

internal fun atomicWriteText(file: File, text: String) {
    file.parentFile?.let { parent ->
        if (!parent.exists() && !parent.mkdirs()) error("Could not create ${parent.absolutePath}")
    }
    val temp = File(file.parentFile, "${file.name}.tmp")
    OutputStreamWriter(temp.outputStream(), Charsets.UTF_8).use { writer ->
        writer.write(text)
        writer.flush()
    }
    // 지우고 이름 바꾸기 대신 한 번에 바꾼다(윈도우에서 백신 등이 원래 파일을 잠깐 잡아도 덜 실패하고, 중간에 파일이 비지 않게).
    try {
        java.nio.file.Files.move(temp.toPath(), file.toPath(),
            java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
    } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
        java.nio.file.Files.move(temp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    } catch (e: java.io.IOException) {
        error("Could not write ${file.absolutePath}: ${e.message}")
    }
}

/**
 * Keeps the proxy cleaner's Supabase refresh token in the OS credential store. Losing it hands
 * the user a new code and strands their credits, so read failures propagate instead of
 * looking like "no token yet".
 */
internal class DesktopProxyCleanerStorage(
    private val credentialStore: DesktopCredentialStore?,
    private val preferences: Preferences = Preferences.userRoot().node("com/dccleaner/app/desktop/proxy"),
    private val root: File = DesktopPaths.appDataDir
) : ProxyCleanerStorage {
    // Linux has no supported credential store; fall back to an owner-only file.
    private val tokenFile = File(root, "proxy_session")
    private val useFile = !credentialStorageSupported()

    override fun readRefreshToken(): String? =
        if (useFile) tokenFile.takeIf(File::isFile)?.readText(Charsets.UTF_8)?.trim()?.ifBlank { null }
        else requireStore().getProxyRefreshToken()

    override fun writeRefreshToken(token: String) {
        if (!useFile) return requireStore().saveProxyRefreshToken(token)
        atomicWriteText(tokenFile, token)
        runCatching {
            Files.setPosixFilePermissions(tokenFile.toPath(), PosixFilePermissions.fromString("rw-------"))
        }
    }

    override fun hasConsent(): Boolean = preferences.getBoolean(KEY_CONSENT, false)

    override fun saveConsent() {
        preferences.putBoolean(KEY_CONSENT, true)
        preferences.flush()
    }

    override fun seenFinishedJobId(): String? = preferences.get(KEY_SEEN_JOB, null)

    override fun saveSeenFinishedJobId(jobId: String) {
        preferences.put(KEY_SEEN_JOB, jobId)
        preferences.flush()
    }

    override fun fastReviewAsked(): Boolean = preferences.getBoolean(KEY_REVIEW_ASKED, false)

    override fun saveFastReviewAsked() {
        preferences.putBoolean(KEY_REVIEW_ASKED, true)
        preferences.flush()
    }

    override fun fastOptOut(): Boolean = preferences.getBoolean(KEY_FAST_OPT_OUT, false)

    override fun saveFastOptOut(off: Boolean) {
        preferences.putBoolean(KEY_FAST_OPT_OUT, off)
        preferences.flush()
    }

    override fun chargeRequestId(): String? = preferences.get(KEY_CHARGE_REQUEST, null)

    override fun saveChargeRequestId(id: String?) {
        if (id == null) preferences.remove(KEY_CHARGE_REQUEST) else preferences.put(KEY_CHARGE_REQUEST, id)
        preferences.flush()
    }

    private fun requireStore(): DesktopCredentialStore =
        credentialStore ?: error("운영체제 보안 저장소를 열지 못했어요.")

    private companion object {
        const val KEY_CONSENT = "consent_accepted"
        const val KEY_SEEN_JOB = "seen_finished_job_id"
        const val KEY_REVIEW_ASKED = "fast_review_asked"
        const val KEY_FAST_OPT_OUT = "fast_opt_out"
        const val KEY_CHARGE_REQUEST = "charge_request_id"
    }
}

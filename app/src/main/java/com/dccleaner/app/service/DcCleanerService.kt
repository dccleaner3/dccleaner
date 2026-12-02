package com.dccleaner.app.service

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import android.os.Build
import android.os.Binder
import android.os.IBinder
import android.os.SystemClock
import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.model.DeleteTaskProgress
import com.dccleaner.app.model.DeleteTaskState
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.runtime.CommentMonitorConfig
import com.dccleaner.app.runtime.CAPTCHA_NOTICE
import com.dccleaner.app.runtime.NoticeScreen
import com.dccleaner.app.runtime.guestbookResultNotice
import com.dccleaner.app.runtime.ScreenInView
import com.dccleaner.app.runtime.runCommentMonitor
import com.dccleaner.app.runtime.storedCommentCheckpoint
import com.dccleaner.app.ui.screen.androidCommentCheckpointStorage
import com.dccleaner.app.runtime.CommentCleanerLog
import com.dccleaner.app.runtime.serviceNeedsWakeLock
import com.dccleaner.app.runtime.DccleanerExecutionEngine
import com.dccleaner.app.runtime.GuestbookExecutionProgress
import com.dccleaner.app.runtime.GuestbookExecutionRunner
import com.dccleaner.app.runtime.RuntimeLogSink
import com.dccleaner.app.runtime.RuntimeNotifier
import com.dccleaner.app.storage.DeleteTaskStore
import com.dccleaner.app.storage.GuestbookSentUserCache
import com.dccleaner.app.util.LogManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DcCleanerService : Service() {
    companion object {
        const val CHANNEL_ID = "DCCLEANER_CHANNEL"
        const val CAPTCHA_CHANNEL_ID = "DCCLEANER_CAPTCHA_CHANNEL"
        const val NOTIFICATION_ID = 1
        const val CAPTCHA_NOTIFICATION_ID = 2

        private const val SERVICE_PREFS_NAME = "dc_cleaner_service_state"
        private const val KEY_RESTRICTED_PENDING = "restricted_pending"
        private const val GUESTBOOK_NOTIFICATION_UPDATE_INTERVAL_MILLIS = 10_000L
        private const val GUESTBOOK_UI_UPDATE_INTERVAL_MILLIS = 1_000L

        const val ACTION_START_DELETE = "START_DELETE"
        const val ACTION_STOP_DELETE = "STOP_DELETE"
        const val ACTION_START_GUESTBOOK = "START_GUESTBOOK"
        const val ACTION_START_COMMENT_CLEANER = "START_COMMENT_CLEANER"
        const val ACTION_STOP_COMMENT_CLEANER = "STOP_COMMENT_CLEANER"
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private lateinit var logManager: LogManager
    private lateinit var deleteTaskStore: DeleteTaskStore
    private lateinit var guestbookSentUserCache: GuestbookSentUserCache
    private lateinit var notifier: DcCleanerNotifier
    private lateinit var wakeLockManager: WakeLockManager
    private lateinit var engine: DccleanerExecutionEngine
    private val engineCommandMutex = Mutex()
    private var pendingEngineCommands = 0
    private var foregroundStarted = false
    private var destroyed = false
    private var shutdownState = DeleteTaskState.INTERRUPTED
    private var shutdownMessage = "서비스가 꺼져서 작업이 멈췄어요."
    private var notificationUpdateJob: Job? = null
    private var stateMonitorJob: Job? = null
    private var guestbookJob: Job? = null
    private var commentCleanerJob: Job? = null
    private var preparedGuestbook: PreparedGuestbook? = null
    private var preparedCommentCleaner: CommentMonitorConfig? = null
    // 도는 감시가 확인할 때마다 읽는 설정. 화면에서 고치면 멈추지 않고 이것만 바꾼다.
    @Volatile private var commentCleanerConfig: CommentMonitorConfig? = null

    private val _isGuestbookSending = MutableStateFlow(false)
    val isGuestbookSending: StateFlow<Boolean> = _isGuestbookSending.asStateFlow()
    private val _guestbookProgressDone = MutableStateFlow(0)
    val guestbookProgressDone: StateFlow<Int> = _guestbookProgressDone.asStateFlow()
    private val _guestbookProgressTotal = MutableStateFlow(0)
    val guestbookProgressTotal: StateFlow<Int> = _guestbookProgressTotal.asStateFlow()
    private val _guestbookSuccessCount = MutableStateFlow(0)
    val guestbookSuccessCount: StateFlow<Int> = _guestbookSuccessCount.asStateFlow()
    private val _guestbookFailCount = MutableStateFlow(0)
    val guestbookFailCount: StateFlow<Int> = _guestbookFailCount.asStateFlow()
    private val _guestbookProgress = MutableStateFlow(emptyGuestbookProgress())
    val guestbookProgress: StateFlow<GuestbookExecutionProgress> = _guestbookProgress.asStateFlow()
    private val _isCommentCleanerRunning = MutableStateFlow(false)
    val isCommentCleanerRunning: StateFlow<Boolean> = _isCommentCleanerRunning.asStateFlow()
    /** 댓글 자동 정리가 방금 쓴 글을 지켜보는 중. 이때만 폰을 깨워 둔다. */
    private val commentCleanerWatching = MutableStateFlow(false)
    /** 화면이 꺼질 때 댓글 자동 정리가 한 번 더 확인하게 잠깐 깨운다. 켜 둔 동안만 등록한다. */
    private var screenOffReceiver: BroadcastReceiver? = null

    private val gson = com.google.gson.Gson()
    private val restrictedListType = object : com.google.gson.reflect.TypeToken<List<RestrictedGallery>>() {}.type
    private val servicePreferences by lazy { getSharedPreferences(SERVICE_PREFS_NAME, MODE_PRIVATE) }

    val isDeleting: StateFlow<Boolean>
        get() = engine.isDeleting
    val isCompleted: StateFlow<Boolean>
        get() = engine.isCompleted
    val progress: StateFlow<Float>
        get() = engine.progress
    val currentGallery: StateFlow<String>
        get() = engine.currentGallery
    val currentGalleryEstimatedTimeLeft: StateFlow<Long>
        get() = engine.currentGalleryEstimatedTimeLeft
    val currentDeletionSpeedPerHour: StateFlow<Int>
        get() = engine.currentDeletionSpeedPerHour
    val speedSampleCount: StateFlow<Int>
        get() = engine.speedSampleCount
    val methodSpeedPerHour: StateFlow<Int>
        get() = engine.methodSpeedPerHour
    val nextCaptchaEstimatedTimeLeft: StateFlow<Long>
        get() = engine.nextCaptchaEstimatedTimeLeft
    val isTwoCaptchaConfigured: StateFlow<Boolean>
        get() = engine.isTwoCaptchaConfigured
    val currentTaskLoginId: StateFlow<String>
        get() = engine.currentTaskLoginId
    val currentDeleteType: StateFlow<String>
        get() = engine.currentDeleteType
    val itemCounts get() = engine.itemCounts
    val runResult get() = engine.runResult
    val stopReason get() = engine.stopReason

    val deletedCount: StateFlow<Int>
        get() = engine.deletedCount
    val totalCount: StateFlow<Int>
        get() = engine.totalCount
    val deleteLog: StateFlow<List<String>>
        get() = engine.deleteLog
    val errorMessage: StateFlow<String?>
        get() = engine.errorMessage
    val showCaptchaDialog: StateFlow<Boolean>
        get() = engine.showCaptchaDialog
    val captchaEpisode: StateFlow<Long>
        get() = engine.captchaEpisode
    val captchaFlag: StateFlow<Boolean>
        get() = engine.captchaFlag
    val restrictedPending: StateFlow<List<RestrictedGallery>>
        get() = engine.restrictedPending

    inner class LocalBinder : Binder() {
        fun getService(): DcCleanerService = this@DcCleanerService
    }

    override fun onBind(intent: Intent): IBinder = binder

    override fun onCreate() {
        super.onCreate()
        logManager = LogManager(applicationContext)
        deleteTaskStore = DeleteTaskStore(applicationContext)
        guestbookSentUserCache = GuestbookSentUserCache(applicationContext)
        notifier = DcCleanerNotifier(applicationContext)
        wakeLockManager = WakeLockManager(applicationContext)
        notifier.createNotificationChannel()
        engine = DccleanerExecutionEngine(
            deleteTaskStore = deleteTaskStore,
            logSink = RuntimeLogSink { tag, message -> logManager.addLog(tag, message) },
            notifier = AndroidEngineNotifier()
        )
        startStateMonitor()
        startRestrictedNotifications()
        serviceScope.launch { logManager.addLog("Service", "DcCleanerService created") }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val initialNotification = when (intent?.action) {
            ACTION_START_GUESTBOOK -> notifier.createGuestbookNotification()
            ACTION_START_COMMENT_CLEANER -> notifier.createNotification("댓글 자동 정리 준비 중...")
            else -> notifier.createNotification("삭제 작업 준비 중...")
        }
        startForeground(NOTIFICATION_ID, initialNotification)
        foregroundStarted = true
        startPeriodicNotificationUpdate()

        if (intent == null) {
            runEngineCommand { markInterruptedTasksFromProcessRestart() }
            stopDeletion(preserveTask = true)
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_STOP_DELETE -> stopDeletion()
            ACTION_START_GUESTBOOK -> startPreparedGuestbook()
            ACTION_START_COMMENT_CLEANER -> startPreparedCommentCleaner()
            ACTION_STOP_COMMENT_CLEANER -> stopCommentCleaner()
        }
        refreshServiceLifetime()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (isDeleting.value) {
            runEngineCommand {
                engine.pauseDeletion(
                    DeleteTaskState.INTERRUPTED,
                    TASK_REMOVED_INTERRUPTION_MESSAGE
                )
            }
            notifier.cancelCaptchaNotification()
        }
    }

    override fun onDestroy() {
        destroyed = true
        cancelNotificationUpdate()
        stateMonitorJob?.cancel()
        guestbookJob?.cancel()
        commentCleanerJob?.cancel()
        stopWatchingScreenOff()
        wakeLockManager.release()
        serviceScope.cancel()
        // Finish the current disk operation before closing the engine; never block Main.
        serviceScope.launch(NonCancellable + Dispatchers.IO) {
            try {
                engineCommandMutex.withLock {
                    if (isDeleting.value) {
                        engine.pauseDeletion(shutdownState, shutdownMessage, notify = false)
                    }
                }
            } catch (error: Exception) {
                logManager.addLog("Service", "종료 상태 저장 실패: ${error.message}")
            } finally {
                engine.close()
            }
        }
        super.onDestroy()
    }

    private fun runEngineCommand(command: () -> Unit) {
        if (destroyed) return
        pendingEngineCommands++
        serviceScope.launch {
            try {
                engineCommandMutex.withLock {
                    withContext(Dispatchers.IO) { command() }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                logManager.addLog("Service", "작업 명령 실패: ${error.message}")
                notifier.showInterruptionNotification(engine.getCurrentTaskId(), "작업 중단",
                    "작업을 시작하거나 저장하지 못했어요. 앱에서 작업 기록을 확인해 주세요.")
            } finally {
                pendingEngineCommands--
                refreshServiceLifetime()
            }
        }
    }

    suspend fun stopForLogout() {
        preparedGuestbook = null
        preparedCommentCleaner = null
        pendingEngineCommands++
        try {
            guestbookJob?.cancel()
            commentCleanerJob?.cancel()
            engineCommandMutex.withLock {
                withContext(Dispatchers.IO) { engine.stopForLogout() }
            }
            guestbookJob?.join()
            commentCleanerJob?.join()
            notifier.cancelCaptchaNotification()
        } finally {
            pendingEngineCommands--
            refreshServiceLifetime()
        }
    }

    suspend fun stopForHandOff(): Boolean {
        pendingEngineCommands++
        try {
            // 멈추지 못했으면(이미 끝나던 참 등) 캡챠를 여전히 기다릴 수 있으므로 알림을 남긴다.
            return engineCommandMutex.withLock { withContext(Dispatchers.IO) { engine.stopForHandOff() } }
                .also { if (!isDeleting.value) notifier.cancelCaptchaNotification() }
        } finally {
            pendingEngineCommands--
            refreshServiceLifetime()
        }
    }


    fun setCleaner(cleaner: Cleaner) = runEngineCommand { engine.setCleaner(cleaner) }

    fun prepareGuestbook(cleaner: Cleaner, userIds: List<String>, message: String) {
        guestbookStopRequested = false
        preparedGuestbook = PreparedGuestbook(cleaner, userIds, message)
    }

    fun prepareCommentCleaner(
        cleaner: Cleaner,
        keywords: List<String>,
        intervalSeconds: Int,
        monitorMinutes: Int
    ) {
        preparedCommentCleaner = CommentMonitorConfig.of(cleaner, keywords, intervalSeconds, monitorMinutes)
    }

    fun isDeleting(): Boolean = isDeleting.value
    fun getCurrentTaskLoginId(): String = engine.getCurrentTaskLoginId()
    fun clearError() = engine.clearError()
    fun clearLogs() = engine.clearLogs()
    fun acknowledgeDeletionResult() = engine.acknowledgeDeletionResult()
    fun resolveCaptcha() {
        runEngineCommand { engine.resolveCaptcha() }
        notifier.cancelCaptchaNotification()
    }

    /** 엔진이 동기화된 작은 기록만 바꾸므로 바로 부른다(뒤이은 시작 명령보다 먼저 반영돼야 한다). */
    fun answerRestricted(gallery: String, delete: Boolean) = engine.answerRestricted(gallery, delete)

    fun useTwoCaptchaKey(key: String) {
        runEngineCommand {
            if (engine.useTwoCaptchaKey(key)) notifier.cancelCaptchaNotification()
        }
    }

    fun startDeletion(
        selectedGalleries: List<String>,
        deleteType: String,
        galleryMap: Map<String, String>,
        twoCaptchaApiKey: String = "",
        recommendFilterEnabled: Boolean = false,
        commentFilterEnabled: Boolean = false,
        viewFilterEnabled: Boolean = false,
        postContentFilterEnabled: Boolean = false,
        commentContentFilterEnabled: Boolean = false,
        dateFilterEnabled: Boolean = false,
        deleteNewestFirst: Boolean = false,
        minRecommendToKeep: Int = -1,
        minCommentToKeep: Int = -1,
        minViewToKeep: Int = -1,
        myPostFilterEnabled: Boolean = false,
        dcconOnlyFilterEnabled: Boolean = false,
        postContentRegex: String = "",
        commentRegexFilter: String = "",
        minPostAgeDaysToDelete: Int = -1,
        recordGuestbookLog: Boolean = true,
        deleteQuestionPosts: Boolean = false,
        followUp: DeletePhase? = null,
        restrictedPostNumbers: List<String> = emptyList(),
        dateRecentOnly: Boolean = false,
        postContentRegexNegate: Boolean = false,
        commentContentRegexNegate: Boolean = false
    ) {
        runEngineCommand {
            engine.startDeletion(
                selectedGalleries = selectedGalleries,
                deleteType = deleteType,
                galleryMap = galleryMap,
                twoCaptchaApiKey = twoCaptchaApiKey,
                recommendFilterEnabled = recommendFilterEnabled,
                commentFilterEnabled = commentFilterEnabled,
                viewFilterEnabled = viewFilterEnabled,
                postContentFilterEnabled = postContentFilterEnabled,
                commentContentFilterEnabled = commentContentFilterEnabled,
                dateFilterEnabled = dateFilterEnabled,
                deleteNewestFirst = deleteNewestFirst,
                deleteQuestionPosts = deleteQuestionPosts,
                minRecommendToKeep = minRecommendToKeep,
                minCommentToKeep = minCommentToKeep,
                minViewToKeep = minViewToKeep,
                myPostFilterEnabled = myPostFilterEnabled,
                dcconOnlyFilterEnabled = dcconOnlyFilterEnabled,
                postContentRegex = postContentRegex,
                commentRegexFilter = commentRegexFilter,
                minPostAgeDaysToDelete = minPostAgeDaysToDelete,
                dateRecentOnly = dateRecentOnly,
                recordGuestbookLog = recordGuestbookLog,
                followUp = followUp,
                restrictedPostNumbers = restrictedPostNumbers,
                postContentRegexNegate = postContentRegexNegate,
                commentContentRegexNegate = commentContentRegexNegate
            )
        }
    }

    fun resumeDeletion(task: DeleteTaskProgress) {
        runEngineCommand { engine.resumeDeletion(task) }
    }

    fun stopDeletion(preserveTask: Boolean = false) {
        runEngineCommand { engine.stopDeletion(preserveTask = preserveTask) }
        notifier.cancelCaptchaNotification()
    }

    /** 그만 보내기: 보내던 요청까지만 마치고 멈춘다(보낸 기록은 그대로 남는다). */
    @Volatile private var guestbookStopRequested = false

    fun stopGuestbook() {
        // 넘겨받아 아직 시작하지 않은 것도 멈춘다. 아무것도 없을 때 누른 것은 다음 보내기를 막지 않게 무시한다.
        if (_isGuestbookSending.value || preparedGuestbook != null) guestbookStopRequested = true
    }

    fun startGuestbook(userIds: List<String>, message: String, cleaner: Cleaner) {
        if (userIds.isEmpty()) return
        if (_isGuestbookSending.value) return
        acquireWakeLockIfNeeded()
        // 넘겨받은 뒤 시작 전에 누른 그만 보내기를 지우지 않는다(끝날 때 지운다).
        _isGuestbookSending.value = true
        publishGuestbookProgress(emptyGuestbookProgress(userIds.size))
        notifier.updateGuestbookNotification(getGuestbookNotificationText())
        guestbookJob = serviceScope.launch(start = CoroutineStart.LAZY) {
            var latestProgress = emptyGuestbookProgress(userIds.size)
            var lastNotificationUpdateAt = SystemClock.elapsedRealtime()
            val senderId = cleaner.getUserId()
            val cacheBatch = ArrayList<String>(GuestbookSentUserCache.WRITE_BATCH_SIZE)
            val progressUpdateLimiter = GuestbookProgressUpdateLimiter(
                intervalMillis = GUESTBOOK_UI_UPDATE_INTERVAL_MILLIS,
                initialTimeMillis = lastNotificationUpdateAt
            )
            try {
                GuestbookExecutionRunner.run(
                    userIds = userIds,
                    message = message,
                    send = cleaner::writeGuestbook,
                    onResult = { userId, success ->
                        if (success && senderId.isNotBlank()) {
                            cacheBatch.add(userId)
                            if (cacheBatch.size >= GuestbookSentUserCache.WRITE_BATCH_SIZE &&
                                guestbookSentUserCache.append(senderId, cacheBatch)
                            ) {
                                cacheBatch.clear()
                            }
                        }
                    },
                    shouldStop = { guestbookStopRequested }
                ) { progress ->
                    latestProgress = progress
                    val now = SystemClock.elapsedRealtime()
                    if (progressUpdateLimiter.shouldPublish(progress, now)) {
                        publishGuestbookProgress(progress)
                    }
                    if (progress.done > 0) {
                        if (now - lastNotificationUpdateAt >= GUESTBOOK_NOTIFICATION_UPDATE_INTERVAL_MILLIS) {
                            notifier.updateGuestbookNotification(getGuestbookNotificationText())
                            lastNotificationUpdateAt = now
                        }
                    }
                }
                // 그만두면 마지막 진행이 아직 안 나갔을 수 있어 끝 알림 전에 내보낸다.
                publishGuestbookProgress(latestProgress)
                showGuestbookFinishedNotificationIfIdle()
            } finally {
                if (cacheBatch.isNotEmpty() && senderId.isNotBlank()) {
                    withContext(NonCancellable) {
                        guestbookSentUserCache.append(senderId, cacheBatch)
                    }
                }
                if (guestbookJob === currentCoroutineContext()[Job]) {
                    guestbookStopRequested = false
                    publishGuestbookProgress(latestProgress)
                    _isGuestbookSending.value = false
                    guestbookJob = null
                    refreshServiceLifetime()
                }
            }
        }
        guestbookJob?.start()
    }

    private fun publishGuestbookProgress(progress: GuestbookExecutionProgress) {
        _guestbookProgress.value = progress
        _guestbookProgressDone.value = progress.done
        _guestbookProgressTotal.value = progress.total
        _guestbookSuccessCount.value = progress.successCount
        _guestbookFailCount.value = progress.failCount
    }

    private fun startPreparedGuestbook() {
        val prepared = preparedGuestbook
        preparedGuestbook = null
        if (prepared == null) {
            refreshServiceLifetime()
            return
        }
        startGuestbook(prepared.userIds, prepared.message, prepared.cleaner)
    }

    private fun startPreparedCommentCleaner() {
        val prepared = preparedCommentCleaner
        preparedCommentCleaner = null
        if (prepared == null || !prepared.hasWork) {
            stopCommentCleaner()
            return
        }
        startCommentCleaner(prepared)
    }

    /**
     * 감시가 이미 돌고 있으면 멈추지 않고 설정만 바꾼다. 안 돌거나 다른 계정이면 false(새로 켜야 함).
     * 앱을 닫았다 열면 화면 쪽 [Cleaner]가 새로 생기므로 같은 객체가 아니라 같은 아이디인지 본다(지켜보던 글을 놓치지 않게).
     */
    fun updateCommentCleaner(cleaner: Cleaner, keywords: List<String>, intervalSeconds: Int, monitorMinutes: Int): Boolean {
        val current = commentCleanerConfig
        val sameAccount = (current?.cleaner as? Cleaner)?.getUserId()?.takeIf { it.isNotEmpty() } == cleaner.getUserId()
        if (commentCleanerJob == null || !isCommentCleanerRunning.value || current == null || !sameAccount) return false
        val config = CommentMonitorConfig.of(cleaner, keywords, intervalSeconds, monitorMinutes)
        if (!config.hasWork) return false
        if (config.intervalSeconds != current.intervalSeconds) watchScreenOff(config.intervalSeconds)
        commentCleanerConfig = config
        return true
    }

    private fun startCommentCleaner(config: CommentMonitorConfig) {
        commentCleanerConfig = config
        val previousJob = commentCleanerJob
        previousJob?.cancel()
        // 폰은 방금 쓴 글을 지켜본 지 10분 안일 때만 깨운다(refreshServiceLifetime, COMMENT_WAKE_MILLIS). 그 밖엔 잠들어도 된다.
        // 이전 감시의 finally는 새 작업으로 바뀐 뒤 돌아 이 표시를 끄지 못할 수 있어 여기서 먼저 끈다.
        commentCleanerWatching.value = false
        watchScreenOff(config.intervalSeconds)
        _isCommentCleanerRunning.value = true
        notifier.updateNotification(commentMonitorNotification())
        commentCleanerJob = serviceScope.launch(start = CoroutineStart.LAZY) {
            try {
                previousJob?.join()
                runCommentMonitor(
                    { commentCleanerConfig ?: config },
                    SystemClock::elapsedRealtime,
                    checkpoint = storedCommentCheckpoint(androidCommentCheckpointStorage(this@DcCleanerService)),
                    onFailing = {
                        notifier.showCommentCleanerFailingNotification()
                        // 삭제·방명록이 같이 돌면 진행 알림이 앞선다(startPeriodicNotificationUpdate와 같은 순서).
                        if (!isGuestbookSending.value && !isDeleting.value) notifier.updateNotification(commentMonitorNotification())
                    },
                    onRecovered = {
                        notifier.cancelCommentCleanerFailingNotification()
                        if (!isGuestbookSending.value && !isDeleting.value) notifier.updateNotification(commentMonitorNotification())
                    }
                ) { commentCleanerWatching.value = it }
            } finally {
                if (commentCleanerJob === currentCoroutineContext()[Job]) {
                    commentCleanerJob = null
                    commentCleanerWatching.value = false
                    stopWatchingScreenOff()
                    _isCommentCleanerRunning.value = false
                    refreshServiceLifetime()
                }
            }
        }
        commentCleanerJob?.start()
    }

    /**
     * 글을 쓰고 바로 화면을 끄면 앱이 그 글을 아직 못 봤을 수 있다. 화면이 꺼질 때 다음 확인까지 한 번 더 돌 만큼만 깨워 둔다.
     * 그 확인에서 새 글을 찾으면 지켜보는 동안 계속 깨운다.
     */
    private fun watchScreenOff(intervalSeconds: Int) {
        stopWatchingScreenOff()
        val graceMillis = (intervalSeconds * 1_000L + 30_000L).coerceAtMost(10 * 60_000L)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (isCommentCleanerRunning.value) wakeLockManager.holdFor(graceMillis)
            }
        }
        ContextCompat.registerReceiver(this, receiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        screenOffReceiver = receiver
    }

    private fun stopWatchingScreenOff() {
        screenOffReceiver?.let { runCatching { unregisterReceiver(it) } }
        screenOffReceiver = null
        wakeLockManager.releaseBrief()
    }

    fun stopCommentCleaner() {
        preparedCommentCleaner = null
        commentCleanerJob?.cancel()
        // 끄는 즉시 깨우기를 놓는다(감시 작업의 finally는 조금 늦게 돈다).
        commentCleanerWatching.value = false
        stopWatchingScreenOff()
        // Keep the cancelling job until its finally runs so a restart can join it.
        _isCommentCleanerRunning.value = false
        refreshServiceLifetime()
    }

    private fun startPeriodicNotificationUpdate() {
        cancelNotificationUpdate()
        notificationUpdateJob = serviceScope.launch {
            while (isActive) {
                delay(30_000)
                when {
                    isGuestbookSending.value -> notifier.updateGuestbookNotification(getGuestbookNotificationText())
                    isDeleting.value -> notifier.updateNotification(getDeletionNotificationText())
                    isCommentCleanerRunning.value -> notifier.updateNotification(commentMonitorNotification())
                }
            }
        }
    }

    private fun cancelNotificationUpdate() {
        notificationUpdateJob?.cancel()
        notificationUpdateJob = null
    }

    private fun startStateMonitor() {
        stateMonitorJob = serviceScope.launch {
            combine(isDeleting, isGuestbookSending,
                isCommentCleanerRunning, commentCleanerWatching, showCaptchaDialog) { _, _, _, _, _ -> Unit }
                .collect { refreshServiceLifetime() }
        }
        // 캡챠 창이 닫히면(직접 재개·키 적용·갤로그에서 풀어 저절로 이어 지우기 모두) 남은 캡챠 알림을 지운다.
        serviceScope.launch {
            showCaptchaDialog.collect { if (!it) notifier.cancelCaptchaNotification() }
        }
    }

    /** 삭제 제한 말머리 글을 물을 갤러리가 새로 생기면 캡챠처럼 알린다. 같은 갤러리는 한 번만, 모두 답하면 지운다. */
    private fun startRestrictedNotifications() {
        servicePreferences.getString(KEY_RESTRICTED_PENDING, null)?.let { json ->
            runCatching {
                gson.fromJson<List<RestrictedGallery>>(json, restrictedListType)
                    .filter { it.key.isNotEmpty() && it.postNumbers.isNotEmpty() }
            }.getOrNull()?.let(engine::restoreRestricted)
        }
        val notified = mutableSetOf<String>()
        serviceScope.launch {
            engine.restrictedPending.collect { pending ->
                if (pending.isEmpty() && notified.isNotEmpty()) {
                    notified.clear()
                    notifier.cancelRestrictedNotification()
                }
                pending.filter { notified.add(it.key) }.firstOrNull()?.let { notifier.showRestrictedNotification(it.name) }
                // 질문은 엔진 메모리에만 있어 서비스가 멈추면 사라진다. 저장해 두고 서비스가 다시 뜰 때 되살린다.
                servicePreferences.edit().putString(KEY_RESTRICTED_PENDING, gson.toJson(pending)).apply()
            }
        }
    }

    private fun refreshServiceLifetime() {
        if (destroyed || pendingEngineCommands > 0 ||
            preparedGuestbook != null || preparedCommentCleaner != null) return
        val otherWork = isGuestbookSending.value || isCommentCleanerRunning.value
        if (isDeleting.value || otherWork) {
            if (serviceNeedsWakeLock(isDeleting.value, showCaptchaDialog.value, isGuestbookSending.value, commentCleanerWatching.value))
                acquireWakeLockIfNeeded()
            else wakeLockManager.release()
            return
        }
        wakeLockManager.release()
        if (!foregroundStarted) return
        foregroundStarted = false
        cancelNotificationUpdate()
        stopForegroundCompat(removeNotification = true)
        stopSelf()
    }

    private fun getDeletionNotificationText(): String {
        val totalGalleries = totalCount.value
        val completedGalleries = deletedCount.value
        return if (totalGalleries > 0) {
            "총 ${totalGalleries}개 갤러리 중 ${completedGalleries}개 삭제 완료"
        } else {
            "갤러리 수집중..."
        }
    }

    private fun getGuestbookNotificationText(): String =
        if (guestbookProgressTotal.value > 0) {
            "방명록 ${guestbookProgressDone.value} / ${guestbookProgressTotal.value}명 보냄"
        } else {
            "방명록 보낼 준비 중..."
        }

    private fun showGuestbookFinishedNotificationIfIdle() {
        // 다른 일이 돌면 진행 중 알림을 그 일 것으로 되돌린다. 결과 알림은 따로 두어 서로 덮어쓰지 않는다.
        when {
            isDeleting.value -> notifier.updateNotification(getDeletionNotificationText())
            isCommentCleanerRunning.value -> notifier.updateNotification(commentMonitorNotification())
        }
        // 방명록 화면이나 진행 창을 보고 있으면 결과가 이미 보여 알리지 않는다.
        if (ScreenInView.showing(NoticeScreen.GUESTBOOK)) return
        val progress = _guestbookProgress.value
        val (title, text) = guestbookResultNotice(progress.done, progress.total, progress.successCount, progress.failCount,
            autoStopped = progress.autoStopReason != null)
        notifier.showGuestbookCompletedNotification(title, text)
    }

    private fun markInterruptedTasksFromProcessRestart() {
        deleteTaskStore.getAll()
            .filter {
                it.state == DeleteTaskState.RUNNING ||
                    it.state == DeleteTaskState.CAPTCHA_REQUIRED
            }
            .forEach { task ->
                deleteTaskStore.updateState(
                    task.id,
                    DeleteTaskState.INTERRUPTED,
                    "앱이 꺼져서 작업이 멈췄어요. 로그인한 뒤 이어서 해 주세요."
                )
                notifier.showInterruptionNotification(
                    task.id,
                    "삭제가 멈췄어요",
                    "로그인하면 멈춘 곳부터 이어서 할 수 있어요."
                )
            }
    }

    private fun acquireWakeLockIfNeeded() {
        if (!wakeLockManager.isHeld) wakeLockManager.acquire()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        shutdownState = DeleteTaskState.SERVICE_TIMEOUT
        shutdownMessage = "Android 백그라운드 실행 시간이 다 됐어요. 앱을 열어 이어서 해 주세요."
        runEngineCommand {
            if (isDeleting.value) engine.pauseDeletion(shutdownState, shutdownMessage)
        }
        guestbookJob?.cancel()
        commentCleanerJob?.cancel()
        cancelNotificationUpdate()
        notifier.cancelCaptchaNotification()
        wakeLockManager.release()
        foregroundStarted = false
        stopForegroundCompat(removeNotification = true)
        stopSelf(startId)
    }

    @Suppress("DEPRECATION")
    private fun stopForegroundCompat(removeNotification: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(
                if (removeNotification) STOP_FOREGROUND_REMOVE else STOP_FOREGROUND_DETACH
            )
        } else {
            stopForeground(removeNotification)
        }
    }

    private inner class AndroidEngineNotifier : RuntimeNotifier {
        override fun notify(title: String, message: String) {
            // 삭제 완료·캡챠·중단은 클리너 탭이나 삭제 진행 창을 보고 있으면 화면에 이미 나와 알리지 않는다.
            // 캡챠는 풀어야 삭제가 이어지니, 풀지 않고 앱을 떠나면 그때 알린다(그새 풀었으면 보내지 않는다).
            if (ScreenInView.showing(NoticeScreen.CLEANER)) {
                if (title.contains("캡챠")) ScreenInView.sendWhenHidden(CAPTCHA_NOTICE) {
                    if (showCaptchaDialog.value) notifier.showCaptchaNotification(null)
                }
                return
            }
            val taskId = engine.getCurrentTaskId()
            serviceScope.launch {
                when {
                    // 알림을 띄우기 전에 저절로 풀려 창이 닫혔으면 보내지 않는다.
                    title.contains("캡챠") -> if (showCaptchaDialog.value) notifier.showCaptchaNotification(null)
                    title.contains("삭제 완료") -> notifier.showCompletedNotification(message)
                    else -> notifier.showInterruptionNotification(
                        taskId,
                        title,
                        message
                    )
                }
            }
        }
    }
}

/** 댓글 자동 정리 알림: "댓글 자동 정리 중 · 오늘 N개 지움". 확인이 연달아 실패하면 못 지우고 있다고 바꾼다. */
private fun commentMonitorNotification(): String {
    val activity = CommentCleanerLog.state.value
    if (activity.failing) return "댓글 자동 정리 · 지우지 못하고 있어요"
    val count = activity.deletedToday(System.currentTimeMillis())
    return if (count > 0) "댓글 자동 정리 중 · 오늘 ${count}개 지움" else "댓글 자동 정리 중"
}

private data class PreparedGuestbook(
    val cleaner: Cleaner,
    val userIds: List<String>,
    val message: String
)

private fun emptyGuestbookProgress(total: Int = 0) = GuestbookExecutionProgress(
    done = 0,
    total = total,
    successCount = 0,
    failCount = 0
)

internal class GuestbookProgressUpdateLimiter(
    private val intervalMillis: Long,
    initialTimeMillis: Long
) {
    private var lastPublishedAt = initialTimeMillis

    fun shouldPublish(progress: GuestbookExecutionProgress, nowMillis: Long): Boolean {
        val shouldPublish =
            progress.done == progress.total || nowMillis - lastPublishedAt >= intervalMillis
        if (shouldPublish) lastPublishedAt = nowMillis
        return shouldPublish
    }
}

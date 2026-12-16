package com.dccleaner.app.service

import android.app.Notification
import android.app.Service
import android.content.pm.ServiceInfo
import com.dccleaner.app.ranking.collectAsProgressNotification
import com.dccleaner.app.ui.screen.ShownDeleteProgress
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
import com.dccleaner.app.runtime.CAPTCHA_NOTICE_TITLE
import com.dccleaner.app.runtime.DELETE_DONE_TITLE
import com.dccleaner.app.runtime.NoticeScreen
import com.dccleaner.app.runtime.PAUSED_RESUME_HINT
import com.dccleaner.app.runtime.RESTART_HINT
import com.dccleaner.app.runtime.pausedNoticeTitle
import com.dccleaner.app.runtime.notifiesStopOnRestart
import com.dccleaner.app.storage.deleteStopTraceStore
import com.dccleaner.app.storage.guestbookStopTraceStore
import com.dccleaner.app.storage.commentCleanerStopTraceStore
import com.dccleaner.app.runtime.GuestbookDrafts
import com.dccleaner.app.runtime.ResultFiles
import com.dccleaner.app.runtime.StopTrace
import com.dccleaner.app.runtime.StopTraceStore
import com.dccleaner.app.runtime.guestbookResultNotice
import com.dccleaner.app.runtime.ScreenInView
import com.dccleaner.app.runtime.runCommentMonitor
import com.dccleaner.app.runtime.storedCommentCheckpoint
import com.dccleaner.app.ui.screen.androidCommentCheckpointStorage
import com.dccleaner.app.runtime.CommentCleanerLog
import com.dccleaner.app.runtime.serviceNeedsWakeLock
import com.dccleaner.app.runtime.DccleanerExecutionEngine
import com.dccleaner.app.runtime.decodeRestrictedSnapshot
import com.dccleaner.app.runtime.encodeRestrictedSnapshot
import com.dccleaner.app.runtime.GuestbookExecutionProgress
import com.dccleaner.app.runtime.GuestbookExecutionRunner
import com.dccleaner.app.runtime.RuntimeLogSink
import com.dccleaner.app.runtime.RuntimeNotifier
import com.dccleaner.app.storage.GuestbookSentRecorder
import com.dccleaner.app.storage.GuestbookSentUserCache
import com.dccleaner.app.util.LogManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
        private const val GUESTBOOK_UI_UPDATE_INTERVAL_MILLIS = 1_000L

        const val ACTION_START_DELETE = "START_DELETE"
        const val ACTION_STOP_DELETE = "STOP_DELETE"
        const val ACTION_START_GUESTBOOK = "START_GUESTBOOK"
        const val ACTION_START_COMMENT_CLEANER = "START_COMMENT_CLEANER"
        const val ACTION_STOP_COMMENT_CLEANER = "STOP_COMMENT_CLEANER"
        private const val GUESTBOOK_CUT_OFF_TITLE = "방명록 보내기가 멈췄어요"
        private const val GUESTBOOK_CUT_OFF_TEXT = "앱에서 이어서 보내 주세요 · 보낸 사람은 건너뛰어요"
        private val START_ACTIONS = setOf(ACTION_START_DELETE, ACTION_START_GUESTBOOK, ACTION_START_COMMENT_CLEANER)

        /** 댓글 자동 정리가 쓰는 로그인 세션. 앱 화면을 새로 열 때 이어받는다([sessionToAdopt]). 메모리에만 두고 돌 때만 있다. */
        @Volatile var commentCleanerSession: Cleaner? = null
            private set
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private lateinit var logManager: LogManager
    private lateinit var guestbookSentUserCache: GuestbookSentUserCache
    private lateinit var notifier: DcCleanerNotifier
    private lateinit var wakeLockManager: WakeLockManager
    private lateinit var engine: DccleanerExecutionEngine
    private lateinit var guestbookTraces: StopTraceStore
    private lateinit var commentCleanerTraces: StopTraceStore
    private val engineCommandMutex = Mutex()
    private var pendingEngineCommands = 0
    private var foregroundStarted = false
    /** 고정 알림이 지금 쓰는 번호([ongoingNotificationId]). */
    private var ongoingId = NOTIFICATION_ID
    /**
     * 시작 명령을 받았지만 아직 돌기 전인 일([runningWork]의 starting). 삭제는 엔진 명령이 끝나야 돌기 시작하므로 그때까지 둔다.
     * 없으면 자동 정리가 켜진 채 삭제를 시작할 때 고정 알림이 잠깐 "자동 정리만"(다른 번호)으로 바뀌었다 돌아온다.
     */
    private val startingAction = MutableStateFlow<String?>(null)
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
        guestbookSentUserCache = GuestbookSentUserCache(applicationContext)
        notifier = DcCleanerNotifier(applicationContext)
        guestbookTraces = guestbookStopTraceStore(applicationContext)
        commentCleanerTraces = commentCleanerStopTraceStore(applicationContext)
        // 화면 없이 서비스만 살아나도 방명록 초안(다 보낸 뒤 명단 비우기)을 쓸 수 있게 화면과 같은 폴더를 정한다.
        if (ResultFiles.dir == null) ResultFiles.dir = java.io.File(applicationContext.noBackupFilesDir, "results")
        wakeLockManager = WakeLockManager(applicationContext)
        notifier.createNotificationChannel()
        engine = DccleanerExecutionEngine(
            logSink = RuntimeLogSink { tag, message -> logManager.addLog(tag, message) },
            notifier = AndroidEngineNotifier(),
            stopTrace = deleteStopTraceStore(applicationContext)
        )
        startStateMonitor()
        startRestrictedNotifications()
        serviceScope.launch { logManager.addLog("Service", "DcCleanerService created") }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 시스템이 삭제 중인 앱을 끈 뒤 서비스를 다시 살렸다(START_STICKY, 인텐트 없음). 꺼지는 순간엔 코드가 돌지 않으니 여기서 알린다.
        // 포그라운드 시작이 막혀도 알림은 나가게 먼저 보낸다. 앱을 보고 있으면 클리너 탭 한 줄이 알린다.
        // 엔진이 스스로 멈췄거나 이미 알린 멈춤은 다시 알리지 않는다(댓글 자동 정리로 서비스가 거듭 살아나도 한 번만).
        if (intent == null && !isDeleting.value) {
            val traces = deleteStopTraceStore(applicationContext)
            val trace = traces.load()
            if (trace != null && notifiesStopOnRestart(trace, deleting = false, appInFront = ScreenInView.foreground))
                notifier.showInterruptionNotification(trace.loginId, pausedNoticeTitle(DeleteTaskState.INTERRUPTED), PAUSED_RESUME_HINT)
            // 앱을 보고 있어 알리지 않았어도 탭 한 줄이 알렸다.
            traces.markStopped()
        }
        if (intent == null) notifyOtherWorkCutOff()
        // 이미 도는 일이 있으면 그 일이 대표로 남는다(댓글 자동 정리를 켜도 삭제 진행이 덮이지 않게). 아직 시작 전인 일은 시작한 것으로 보고 그린다.
        intent?.action?.takeIf { it in START_ACTIONS }?.let { startingAction.value = it }
        val initialNotice = ongoingNotice(runningWork())
            ?: OngoingNotice("디시클리너", "작업을 준비하는 중", OngoingNotice.INDETERMINATE, "")
        val id = ongoingNotificationId(initialNotice)
        val started = try {
            startForegroundSpecialUse(id, notifier.createOngoingNotification(initialNotice))
            true
        } catch (error: Exception) {
            // Android 12+는 앱이 뒤에 있을 때(시스템이 다시 살린 경우 등) 포그라운드 시작을 막는다. 앱이 죽지 않게 한다.
            serviceScope.launch { logManager.addLog("Service", "포그라운드 시작 실패: ${error.javaClass.simpleName}") }
            false
        }
        // 이미 포그라운드로 일하는 중이면 그대로 이어 간다(멈추면 돌던 삭제가 끊긴다). 아니면 끝낸다.
        if (!started && !foregroundStarted) {
            // 다시 살아난 경우(intent == null)는 위에서 멈춤 알림을 이미 보냈다. 멈추기 명령이면 알릴 게 없다.
            if (startingAction.value != null) notifier.showInterruptionNotification(engine.getCurrentTaskLoginId(), "작업이 멈췄어요",
                "작업을 시작하지 못했어요. 앱에서 다시 시작해 주세요.")
            startingAction.value = null
            stopSelf()
            return START_NOT_STICKY
        }
        if (started) {
            if (id != ongoingId) notifier.cancel(ongoingId)
            ongoingId = id
        }
        foregroundStarted = true
        startNotificationUpdates()

        if (intent == null) {
            stopDeletion(preserveTask = true)
            return START_NOT_STICKY
        }

        when (intent.action) {
            ACTION_STOP_DELETE -> stopDeletion()
            ACTION_START_GUESTBOOK -> startPreparedGuestbook()
            ACTION_START_COMMENT_CLEANER -> startPreparedCommentCleaner()
            ACTION_STOP_COMMENT_CLEANER -> stopCommentCleaner()
        }
        settleStarting()
        refreshServiceLifetime()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (isDeleting.value) {
            runEngineCommand {
                engine.pauseDeletion(
                    DeleteTaskState.INTERRUPTED,
                    TASK_REMOVED_INTERRUPTION_MESSAGE,
                    noticeBody = PAUSED_RESUME_HINT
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
                notifier.showInterruptionNotification(engine.getCurrentTaskLoginId(), "작업이 멈췄어요",
                    "작업을 시작하지 못했어요. 앱에서 다시 시작해 주세요.")
            } finally {
                pendingEngineCommands--
                settleStarting()
                refreshServiceLifetime()
            }
        }
    }

    /** 방명록·자동 정리는 시작 명령 안에서 바로 돌고, 삭제는 엔진 명령이 다 끝나면 돌거나(또는 시작하지 못하고) 끝난다. 그 뒤엔 실제 상태만 본다. */
    private fun settleStarting() {
        if (pendingEngineCommands == 0) startingAction.value = null
    }

    suspend fun stopForLogout() {
        // 감시 작업의 finally를 기다리는 사이 새 화면이 로그아웃하던 세션을 이어받지 않게 바로 비운다.
        commentCleanerSession = null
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
            guestbookTraces.save(null)
            commentCleanerTraces.save(null)
            notifier.cancelCaptchaNotification()
        } finally {
            pendingEngineCommands--
            settleStarting()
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
            settleStarting()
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

    fun startTask(task: DeleteTaskProgress) {
        runEngineCommand { engine.startTask(task) }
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
        guestbookJob = serviceScope.launch(start = CoroutineStart.LAZY) {
            var latestProgress = emptyGuestbookProgress(userIds.size)
            val senderId = cleaner.getUserId()
            if (senderId.isNotBlank()) guestbookTraces.save(StopTrace(senderId, System.currentTimeMillis()))
            val sentRecorder = GuestbookSentRecorder(guestbookSentUserCache, senderId)
            val progressUpdateLimiter = GuestbookProgressUpdateLimiter(
                intervalMillis = GUESTBOOK_UI_UPDATE_INTERVAL_MILLIS,
                initialTimeMillis = SystemClock.elapsedRealtime()
            )
            try {
                GuestbookExecutionRunner.run(
                    userIds = userIds,
                    message = message,
                    send = cleaner::writeGuestbook,
                    onResult = sentRecorder::record,
                    shouldStop = { guestbookStopRequested }
                ) { progress ->
                    latestProgress = progress
                    val now = SystemClock.elapsedRealtime()
                    if (progressUpdateLimiter.shouldPublish(progress, now)) {
                        publishGuestbookProgress(progress)
                    }
                }
                // 끝까지 갔거나 그만뒀다(앱이 꺼져 멈춘 것만 표시를 남긴다). 결과는 아래 알림·진행 창이 알린다.
                val finished = latestProgress
                withContext(Dispatchers.IO) {
                    guestbookTraces.save(null)
                    GuestbookDrafts.afterSend(senderId, finished)
                }
                // 그만두면 마지막 진행이 아직 안 나갔을 수 있어 끝 알림 전에 내보낸다.
                publishGuestbookProgress(latestProgress)
                showGuestbookFinishedNotificationIfIdle()
            } finally {
                sentRecorder.flush()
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
        commentCleanerSession = cleaner
        return true
    }

    private fun startCommentCleaner(config: CommentMonitorConfig) {
        commentCleanerConfig = config
        commentCleanerSession = config.cleaner as? Cleaner
        commentCleanerSession?.getUserId()?.takeIf(String::isNotBlank)?.let { commentCleanerTraces.save(StopTrace(it, System.currentTimeMillis())) }
        // 앱이 꺼져 멈췄다는 알림이 남아 있으면 다시 도니 걷는다.
        notifier.cancelCommentCleanerFailingNotification()
        val previousJob = commentCleanerJob
        previousJob?.cancel()
        // 폰은 방금 쓴 글을 지켜본 지 10분 안일 때만 깨운다(refreshServiceLifetime, COMMENT_WAKE_MILLIS). 그 밖엔 잠들어도 된다.
        // 이전 감시의 finally는 새 작업으로 바뀐 뒤 돌아 이 표시를 끄지 못할 수 있어 여기서 먼저 끈다.
        commentCleanerWatching.value = false
        watchScreenOff(config.intervalSeconds)
        _isCommentCleanerRunning.value = true
        commentCleanerJob = serviceScope.launch(start = CoroutineStart.LAZY) {
            try {
                previousJob?.join()
                runCommentMonitor(
                    { commentCleanerConfig ?: config },
                    SystemClock::elapsedRealtime,
                    checkpoint = storedCommentCheckpoint(androidCommentCheckpointStorage(this@DcCleanerService)),
                    // 고정 알림 문구는 기록(CommentCleanerLog)이 바뀌면 [startNotificationUpdates]가 고친다.
                    onFailing = { notifier.showCommentCleanerFailingNotification() },
                    onRecovered = { notifier.cancelCommentCleanerFailingNotification() }
                ) { commentCleanerWatching.value = it }
                // 감시가 스스로 끝났으면(예상 못 한 오류도 던지지 않고 끝난다) 앱이 꺼져 멈춘 게 아니니 표시를 지운다.
                // 취소(서비스가 내려가는 중 포함)는 CancellationException으로 여기 오지 않아 표시가 남는다.
                if (commentCleanerJob === currentCoroutineContext()[Job]) commentCleanerTraces.save(null)
            } finally {
                if (commentCleanerJob === currentCoroutineContext()[Job]) {
                    commentCleanerJob = null
                    commentCleanerSession = null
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
        commentCleanerTraces.save(null)
        commentCleanerJob?.cancel()
        commentCleanerSession = null
        // 끄는 즉시 깨우기를 놓는다(감시 작업의 finally는 조금 늦게 돈다).
        commentCleanerWatching.value = false
        stopWatchingScreenOff()
        // Keep the cancelling job until its finally runs so a restart can join it.
        _isCommentCleanerRunning.value = false
        refreshServiceLifetime()
    }

    /**
     * 고정 알림 한 장을 [ongoingNotice]로만 그린다. 값이 바뀔 때만·최소 2초 간격·마지막 값은 남은 시간 뒤 꼭,
     * 시작·캡챠·멈춤·끝처럼 대표 작업 상태가 바뀌면 바로([collectAsProgressNotification]).
     */
    private fun startNotificationUpdates() {
        cancelNotificationUpdate()
        val sources: List<Flow<Any?>> = listOf(isDeleting, currentDeleteType, itemCounts, ShownDeleteProgress.accountTotals,
            progress, deletedCount, totalCount, showCaptchaDialog, isGuestbookSending, guestbookProgress,
            isCommentCleanerRunning, CommentCleanerLog.state, startingAction)
        notificationUpdateJob = serviceScope.launch {
            combine(sources) { ongoingNotice(runningWork()) }
                .filterNotNull()
                .collectAsProgressNotification(OngoingNotice::state, redrawStateChange = true) {
                    // 내려간 뒤에 그리면 지울 수 없는 고정 알림이 남는다.
                    if (foregroundStarted) showOngoing(it)
                }
        }
    }

    /** 고정 알림을 그린다. 번호가 바뀌면(삭제·방명록 ↔ 댓글 자동 정리만) 포그라운드를 새 번호로 다시 걸고 옛 번호 알림을 지운다. */
    private fun showOngoing(notice: OngoingNotice) {
        val id = ongoingNotificationId(notice)
        val notification = notifier.createOngoingNotification(notice)
        if (id == ongoingId) {
            notifier.notify(id, notification)
            return
        }
        try {
            startForegroundSpecialUse(id, notification)
        } catch (error: Exception) {
            // 다시 걸지 못하면(시스템이 막음) 예전처럼 같은 번호로 고친다.
            serviceScope.launch { logManager.addLog("Service", "고정 알림 번호 바꾸기 실패: ${error.javaClass.simpleName}") }
            notifier.notify(ongoingId, notification)
            return
        }
        notifier.cancel(ongoingId)
        ongoingId = id
    }

    /** 지금 도는 일. [starting]은 막 시작 명령을 받아 아직 돌기 전인 일(그 일도 도는 것으로 본다). */
    private fun runningWork(starting: String? = startingAction.value): RunningWork {
        val guestbook = guestbookProgress.value
        val comment = CommentCleanerLog.state.value
        return RunningWork(
            deleting = isDeleting.value || starting == ACTION_START_DELETE,
            deleteType = currentDeleteType.value,
            counts = itemCounts.value,
            accountTotals = ShownDeleteProgress.accountTotals.value,
            engineProgress = progress.value,
            galleriesDone = deletedCount.value,
            galleriesTotal = totalCount.value,
            waitingCaptcha = showCaptchaDialog.value,
            guestbookSending = isGuestbookSending.value || starting == ACTION_START_GUESTBOOK,
            guestbookDone = guestbook.done,
            guestbookTotal = guestbook.total,
            commentCleaner = isCommentCleanerRunning.value || starting == ACTION_START_COMMENT_CLEANER,
            commentFailing = comment.failing
        )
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
            showCaptchaDialog.collect {
                if (!it) notifier.cancelCaptchaNotification()
            }
        }
    }

    /** 삭제 제한 말머리 글을 물을 갤러리가 새로 생기면 캡챠처럼 알린다. 같은 갤러리는 한 번만, 모두 답하면 지운다. */
    private fun startRestrictedNotifications() {
        // 질문은 엔진 메모리에만 있어 서비스가 멈추면 사라진다. 저장해 두고(작업 id·답 포함) 서비스가 다시 뜰 때 되살린다.
        servicePreferences.getString(KEY_RESTRICTED_PENDING, null)?.let(::decodeRestrictedSnapshot)?.let(engine::restoreRestricted)
        serviceScope.launch {
            engine.restrictedSnapshot.collect {
                servicePreferences.edit().putString(KEY_RESTRICTED_PENDING, encodeRestrictedSnapshot(it)).apply()
            }
        }
        val notified = mutableSetOf<String>()
        serviceScope.launch {
            engine.restrictedPending.collect { pending ->
                if (pending.isEmpty() && notified.isNotEmpty()) {
                    notified.clear()
                    notifier.cancelRestrictedNotification()
                    ScreenInView.cancelWhenHidden(RESTRICTED_NOTICE)
                }
                pending.filter { notified.add(it.key) }.firstOrNull()?.let { gallery ->
                    // 질문 창은 앱 어느 탭 위에든 뜨므로 앱을 보고 있으면 알리지 않고, 답하지 않고 떠나면 그때 알린다.
                    if (ScreenInView.foreground) ScreenInView.sendWhenHidden(RESTRICTED_NOTICE) {
                        if (engine.restrictedPending.value.isNotEmpty()) notifier.showRestrictedNotification(gallery.name)
                    } else notifier.showRestrictedNotification(gallery.name)
                }
            }
        }
    }

    /**
     * 시스템이 앱을 끈 뒤 서비스를 다시 살렸을 때 방명록 보내기·댓글 자동 정리가 끊겼으면 한 번씩 알린다(일반 삭제 멈춤과 같은 규칙).
     * 로그인 세션은 메모리라 둘 다 저절로 이어지지 않는다. 앱을 보고 있으면 화면이 알리므로 알림 없이 표시만 끈다.
     */
    private fun notifyOtherWorkCutOff() {
        guestbookTraces.load()?.let { trace ->
            if (notifiesStopOnRestart(trace, deleting = isGuestbookSending.value, appInFront = ScreenInView.foreground))
                notifier.showGuestbookCompletedNotification(GUESTBOOK_CUT_OFF_TITLE, GUESTBOOK_CUT_OFF_TEXT)
            guestbookTraces.markStopped()
        }
        commentCleanerTraces.load()?.let { trace ->
            if (notifiesStopOnRestart(trace, deleting = isCommentCleanerRunning.value, appInFront = ScreenInView.foreground))
                notifier.showCommentCleanerStoppedNotification()
            commentCleanerTraces.markStopped()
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

    private fun showGuestbookFinishedNotificationIfIdle() {
        // 방명록 화면이나 진행 창을 보고 있으면 결과가 이미 보여 알리지 않는다.
        if (ScreenInView.showing(NoticeScreen.GUESTBOOK)) return
        val progress = _guestbookProgress.value
        val (title, text) = guestbookResultNotice(progress.done, progress.total, progress.successCount, progress.failCount,
            autoStopped = progress.autoStopReason != null)
        notifier.showGuestbookCompletedNotification(title, text)
    }

    private fun acquireWakeLockIfNeeded() {
        if (!wakeLockManager.isHeld) wakeLockManager.acquire()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        shutdownState = DeleteTaskState.SERVICE_TIMEOUT
        shutdownMessage = "Android 백그라운드 실행 시간이 다 됐어요. 앱에서 $RESTART_HINT."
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

    /** 특수 용도로만 건다. 종류를 안 주면 매니페스트 종류가 다 걸려, 예전처럼 dataSync가 섞이면 하루 6시간 한도에 멈춘다(Android 15+). */
    private fun startForegroundSpecialUse(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(id, notification)
        }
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
                if (title == CAPTCHA_NOTICE_TITLE) ScreenInView.sendWhenHidden(CAPTCHA_NOTICE) {
                    if (showCaptchaDialog.value) notifier.showCaptchaNotification()
                }
                return
            }
            val loginId = engine.getCurrentTaskLoginId()
            serviceScope.launch {
                when {
                    // 알림을 띄우기 전에 저절로 풀려 창이 닫혔으면 보내지 않는다.
                    title == CAPTCHA_NOTICE_TITLE -> if (showCaptchaDialog.value) notifier.showCaptchaNotification()
                    title == DELETE_DONE_TITLE -> notifier.showCompletedNotification(title, message)
                    else -> notifier.showInterruptionNotification(
                        loginId,
                        title,
                        message
                    )
                }
            }
        }
    }
}

/** [ScreenInView.sendWhenHidden] 키: 삭제 제한 말머리 글을 지울지 묻는 알림. */
private const val RESTRICTED_NOTICE = "restricted"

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

/**
 * 앱 화면을 새로 열 때(최근 앱에서 밀었다 다시 열기 등) 이어받을 로그인 세션. 서비스가 댓글 자동 정리를 돌리는 세션([running])이
 * 아직 로그인 상태(아이디가 있음)면 그 세션, 아니면 null(지금처럼 로그인 창). 새 로그인 요청은 보내지 않는다.
 */
fun <T : Any> sessionToAdopt(running: T?, userIdOf: (T) -> String): T? = running?.takeIf { userIdOf(it).isNotBlank() }

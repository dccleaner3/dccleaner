package com.dccleaner.app.service

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.model.DeleteTaskProgress
import com.dccleaner.app.model.DeleteTaskStartValidator
import com.dccleaner.app.runtime.GuestbookExecutionProgress
import com.dccleaner.app.util.LogManager
import com.dccleaner.app.model.RestrictedGallery
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeoutOrNull

class ServiceManager(context: Context) {
    private val context = context.applicationContext
    private var dcCleanerService: DcCleanerService? = null
    private var isServiceBound = false
    private var isServiceBinding = false
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var serviceObserverJob: Job? = null
    private var isUiObservationEnabled = false
    private var pendingDeletion: PendingDeletion? = null
    private var pendingResume: Pair<Cleaner, DeleteTaskProgress>? = null
    private var pendingGuestbook: PendingGuestbook? = null
    private var pendingCommentCleaner: PendingCommentCleaner? = null
    val logManager = LogManager(context)

    private val _isServiceConnected = MutableStateFlow(false)
    val isServiceConnected: StateFlow<Boolean> = _isServiceConnected.asStateFlow()


    private val _isDeleting = MutableStateFlow(false)
    val isDeleting: StateFlow<Boolean> = _isDeleting.asStateFlow()

    private val _isCompleted = MutableStateFlow(false)
    val isCompleted: StateFlow<Boolean> = _isCompleted.asStateFlow()


    private val _progress = MutableStateFlow(0f)
    val progress: StateFlow<Float> = _progress.asStateFlow()

    private val _currentGallery = MutableStateFlow("")
    val currentGallery: StateFlow<String> = _currentGallery.asStateFlow()

    private val _currentGalleryEstimatedTimeLeft = MutableStateFlow(0L)
    val currentGalleryEstimatedTimeLeft: StateFlow<Long> = _currentGalleryEstimatedTimeLeft.asStateFlow()

    private val _currentDeletionSpeedPerHour = MutableStateFlow(0)
    val currentDeletionSpeedPerHour: StateFlow<Int> = _currentDeletionSpeedPerHour.asStateFlow()

    private val _speedSampleCount = MutableStateFlow(0)
    val speedSampleCount: StateFlow<Int> = _speedSampleCount.asStateFlow()

    private val _methodSpeedPerHour = MutableStateFlow(0)
    val methodSpeedPerHour: StateFlow<Int> = _methodSpeedPerHour.asStateFlow()

    private val _nextCaptchaEstimatedTimeLeft = MutableStateFlow(0L)
    val nextCaptchaEstimatedTimeLeft: StateFlow<Long> = _nextCaptchaEstimatedTimeLeft.asStateFlow()

    private val _isTwoCaptchaConfigured = MutableStateFlow(false)
    val isTwoCaptchaConfigured: StateFlow<Boolean> = _isTwoCaptchaConfigured.asStateFlow()

    private val _currentTaskLoginId = MutableStateFlow("")
    val currentTaskLoginId: StateFlow<String> = _currentTaskLoginId.asStateFlow()

    private val _currentDeleteType = MutableStateFlow("")
    val currentDeleteType: StateFlow<String> = _currentDeleteType.asStateFlow()


    private val _itemCounts = MutableStateFlow(com.dccleaner.app.model.DeleteItemCounts())
    val itemCounts = _itemCounts.asStateFlow()
    private val _runResult = MutableStateFlow<com.dccleaner.app.model.DeleteRunResult?>(null)
    /** 방금 끝난 일반 삭제 결과(지움·조건으로 남김·못 지움). */
    val runResult = _runResult.asStateFlow()
    private val _stopReason = MutableStateFlow<String?>(null)
    /** 일반 삭제가 끝나기 전에 멈춘 까닭(엔진의 stopReason). */
    val stopReason = _stopReason.asStateFlow()

    private val _deletedCount = MutableStateFlow(0)
    val deletedCount: StateFlow<Int> = _deletedCount.asStateFlow()

    private val _totalCount = MutableStateFlow(0)
    val totalCount: StateFlow<Int> = _totalCount.asStateFlow()


    private val _deleteLog = MutableStateFlow<List<String>>(emptyList())
    val deleteLog: StateFlow<List<String>> = _deleteLog.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _showCaptchaDialog = MutableStateFlow(false)
    val showCaptchaDialog: StateFlow<Boolean> = _showCaptchaDialog.asStateFlow()
    private val _captchaEpisode = MutableStateFlow(0L)
    val captchaEpisode: StateFlow<Long> = _captchaEpisode.asStateFlow()

    private val _captchaFlag = MutableStateFlow(false)
    val captchaFlag: StateFlow<Boolean> = _captchaFlag.asStateFlow()

    private val _restrictedPending = MutableStateFlow(emptyList<RestrictedGallery>())
    /** 삭제 제한 말머리 글 답을 기다리는 갤러리. 작업이 끝나도 답할 때까지 남는다. */
    val restrictedPending: StateFlow<List<RestrictedGallery>> = _restrictedPending.asStateFlow()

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


    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as DcCleanerService.LocalBinder
            val connectedService = binder.getService()
            dcCleanerService = connectedService
            isServiceBinding = false
            isServiceBound = true
            if (isUiObservationEnabled) {
                syncServiceState(connectedService)
                startObservingServiceState(connectedService)
            }
            _isServiceConnected.value = true


            executePendingDeletion()
            executePendingGuestbook()
            executePendingCommentCleaner()
            pendingResume?.let { (cleaner, task) ->
                resumeDeletionInternal(cleaner, task)
                pendingResume = null
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            stopObservingServiceState()
            dcCleanerService = null
            isServiceBinding = false
            isServiceBound = false
            _isServiceConnected.value = false
            _isDeleting.value = false
            pendingGuestbook = null
            _isGuestbookSending.value = false
            pendingCommentCleaner = null
            _isCommentCleanerRunning.value = false
        }
    }

    private fun syncServiceState(service: DcCleanerService) {
        _isDeleting.value = service.isDeleting.value
        _progress.value = service.progress.value
        _currentGallery.value = service.currentGallery.value
        _currentGalleryEstimatedTimeLeft.value = service.currentGalleryEstimatedTimeLeft.value
        _currentDeletionSpeedPerHour.value = service.currentDeletionSpeedPerHour.value
        _speedSampleCount.value = service.speedSampleCount.value
        _methodSpeedPerHour.value = service.methodSpeedPerHour.value
        _nextCaptchaEstimatedTimeLeft.value = service.nextCaptchaEstimatedTimeLeft.value
        _isTwoCaptchaConfigured.value = service.isTwoCaptchaConfigured.value
        _currentTaskLoginId.value = service.currentTaskLoginId.value
        _currentDeleteType.value = service.currentDeleteType.value
        _itemCounts.value = service.itemCounts.value
        _runResult.value = service.runResult.value
        _stopReason.value = service.stopReason.value
        _deletedCount.value = service.deletedCount.value
        _totalCount.value = service.totalCount.value
        _deleteLog.value = service.deleteLog.value
        _isCompleted.value = service.isCompleted.value
        _errorMessage.value = service.errorMessage.value
        _captchaEpisode.value = service.captchaEpisode.value
        _showCaptchaDialog.value = service.showCaptchaDialog.value
        _captchaFlag.value = service.captchaFlag.value
        _restrictedPending.value = service.restrictedPending.value
        updateGuestbookProgress(service.guestbookProgress.value)
        _isGuestbookSending.value = service.isGuestbookSending.value
        _isCommentCleanerRunning.value = service.isCommentCleanerRunning.value
    }

    private fun startObservingServiceState(service: DcCleanerService) {
        serviceObserverJob = scope.replaceConnectionObserverJob(serviceObserverJob) {
            launch { service.isDeleting.collect { _isDeleting.value = it } }
            launch { service.progress.collect { _progress.value = it } }
            launch { service.currentGallery.collect { _currentGallery.value = it } }
            launch { service.currentGalleryEstimatedTimeLeft.collect { _currentGalleryEstimatedTimeLeft.value = it } }
            launch { service.currentDeletionSpeedPerHour.collect { _currentDeletionSpeedPerHour.value = it } }
            launch { service.speedSampleCount.collect { _speedSampleCount.value = it } }
            launch { service.methodSpeedPerHour.collect { _methodSpeedPerHour.value = it } }
            launch { service.nextCaptchaEstimatedTimeLeft.collect { _nextCaptchaEstimatedTimeLeft.value = it } }
            launch { service.isTwoCaptchaConfigured.collect { _isTwoCaptchaConfigured.value = it } }
            launch { service.currentTaskLoginId.collect { _currentTaskLoginId.value = it } }
            launch { service.currentDeleteType.collect { _currentDeleteType.value = it } }
            launch { service.itemCounts.collect { _itemCounts.value = it } }
            launch { service.runResult.collect { _runResult.value = it } }
            launch { service.stopReason.collect { _stopReason.value = it } }
            launch { service.deletedCount.collect { _deletedCount.value = it } }
            launch { service.totalCount.collect { _totalCount.value = it } }
            launch { service.deleteLog.collect { _deleteLog.value = it } }
            launch { service.isCompleted.collect { _isCompleted.value = it } }
            launch { service.errorMessage.collect { error ->
                _errorMessage.value = error
                if (error != null && !service.isDeleting.value) _isDeleting.value = false
            } }
            launch { service.captchaEpisode.collect { _captchaEpisode.value = it } }
            launch { service.showCaptchaDialog.collect { _showCaptchaDialog.value = it } }
            launch { service.captchaFlag.collect { _captchaFlag.value = it } }
            launch { service.restrictedPending.collect { _restrictedPending.value = it } }
            launch { service.isGuestbookSending.collect { _isGuestbookSending.value = it } }
            launch { service.isCommentCleanerRunning.collect { _isCommentCleanerRunning.value = it } }
            launch { service.guestbookProgress.collect(::updateGuestbookProgress) }
        }
    }

    private fun updateGuestbookProgress(progress: GuestbookExecutionProgress) {
        // 서비스에 넘기기 전에 그만둔 진행(0/N)을 연결 직후 서비스의 빈 진행(0/0)으로 덮지 않는다("모두 보냈어요"로 보이지 않게).
        if (progress.total == 0 && _guestbookProgress.value.total > 0) return
        _guestbookProgress.value = progress
        _guestbookProgressDone.value = progress.done
        _guestbookProgressTotal.value = progress.total
        _guestbookSuccessCount.value = progress.successCount
        _guestbookFailCount.value = progress.failCount
    }

    private fun stopObservingServiceState() {
        serviceObserverJob?.cancel()
        serviceObserverJob = null
    }

    fun setUiObservationEnabled(enabled: Boolean) {
        if (isUiObservationEnabled == enabled) return
        isUiObservationEnabled = enabled
        if (!enabled) {
            stopObservingServiceState()
            return
        }

        dcCleanerService?.let { service ->
            syncServiceState(service)
            startObservingServiceState(service)
        }
    }

    private fun executePendingDeletion() {
        pendingDeletion?.let { pending ->
            startDeletionInternal(
                pending.cleaner,
                pending.selectedGalleries,
                pending.deleteType,
                pending.galleryMap,
                pending.twoCaptchaApiKey,
                pending.recommendFilterEnabled,
                pending.commentFilterEnabled,
                pending.viewFilterEnabled,
                pending.postContentFilterEnabled,
                pending.commentContentFilterEnabled,
                pending.dateFilterEnabled,
                pending.deleteNewestFirst,
                pending.minRecommendToKeep,
                pending.minCommentToKeep,
                pending.minViewToKeep,
                pending.myPostFilterEnabled,
                pending.dcconOnlyFilterEnabled,
                pending.postContentRegex,
                pending.commentRegexFilter,
                pending.minPostAgeDaysToDelete,
                pending.recordGuestbookLog,
                pending.deleteQuestionPosts,
                pending.followUp,
                pending.restrictedPostNumbers,
                pending.dateRecentOnly,
                pending.postContentRegexNegate,
                pending.commentContentRegexNegate
            )
            pendingDeletion = null
        }
    }


    fun bindService(): Boolean {
        if (isServiceBound || isServiceBinding) return true
        val intent = Intent(context, DcCleanerService::class.java)
        return context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE).also {
            isServiceBinding = it
        }
    }

    suspend fun stopForLogout() {
        pendingDeletion = null
        pendingResume = null
        pendingGuestbook = null
        pendingCommentCleaner = null
        val service = dcCleanerService ?: if (bindService()) {
            withTimeoutOrNull(5_000) {
                isServiceConnected.first { it }
                dcCleanerService
            } ?: error("서비스 연결을 확인하지 못했어요. 다시 시도해 주세요.")
        } else {
            check(!_isDeleting.value) { "삭제 서비스에 연결하지 못했어요. 다시 시도해 주세요." }
            null
        }
        service?.stopForLogout()
    }

    fun unbindService() {
        if (isServiceBound || isServiceBinding) {
            runCatching { context.unbindService(serviceConnection) }
        }
        stopObservingServiceState()
        isUiObservationEnabled = false
        isServiceBound = false
        isServiceBinding = false
        pendingGuestbook = null
        pendingCommentCleaner = null
        _isServiceConnected.value = false
        scope.cancel()
    }

    fun startDeletion(
        cleaner: Cleaner,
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
    ): Boolean {
        if (!DeleteTaskStartValidator.hasCompleteGalleryMap(selectedGalleries, galleryMap)) {
            _errorMessage.value = "갤러리 목록을 불러온 뒤 다시 시도해 주세요."
            return false
        }
        _currentTaskLoginId.value = cleaner.getUserId()
        _currentDeleteType.value = deleteType
        if (!isServiceBound && !bindService()) {
            _errorMessage.value = "삭제 서비스에 연결하지 못했어요. 다시 시도해 주세요."
            return false
        }
        return if (isServiceBound) {
            startDeletionInternal(
                cleaner,
                selectedGalleries,
                deleteType,
                galleryMap,
                twoCaptchaApiKey,
                recommendFilterEnabled,
                commentFilterEnabled,
                viewFilterEnabled,
                postContentFilterEnabled,
                commentContentFilterEnabled,
                dateFilterEnabled,
                deleteNewestFirst,
                minRecommendToKeep,
                minCommentToKeep,
                minViewToKeep,
                myPostFilterEnabled,
                dcconOnlyFilterEnabled,
                postContentRegex,
                commentRegexFilter,
                minPostAgeDaysToDelete,
                recordGuestbookLog,
                deleteQuestionPosts,
                followUp,
                restrictedPostNumbers,
                dateRecentOnly,
                postContentRegexNegate,
                commentContentRegexNegate
            )
        } else {
            pendingDeletion = PendingDeletion(
                cleaner,
                selectedGalleries,
                deleteType,
                galleryMap,
                twoCaptchaApiKey,
                recommendFilterEnabled,
                commentFilterEnabled,
                viewFilterEnabled,
                postContentFilterEnabled,
                commentContentFilterEnabled,
                dateFilterEnabled,
                deleteNewestFirst,
                minRecommendToKeep,
                minCommentToKeep,
                minViewToKeep,
                myPostFilterEnabled,
                dcconOnlyFilterEnabled,
                postContentRegex,
                commentRegexFilter,
                minPostAgeDaysToDelete,
                recordGuestbookLog,
                deleteQuestionPosts,
                followUp,
                restrictedPostNumbers,
                dateRecentOnly,
                postContentRegexNegate,
                commentContentRegexNegate
            )
            true
        }
    }

    fun stopDeletion() {
        val stopIntent = Intent(context, DcCleanerService::class.java).apply {
            action = DcCleanerService.ACTION_STOP_DELETE
        }
        context.startService(stopIntent)
    }

    fun resumeDeletion(cleaner: Cleaner, task: DeleteTaskProgress): Boolean {
        if (!DeleteTaskStartValidator.hasCompleteGalleryMap(
                task.selectedGalleries,
                task.galleryMap
            )
        ) {
            _errorMessage.value = "저장된 작업의 갤러리 정보를 복원하지 못했어요."
            return false
        }
        _currentTaskLoginId.value = task.loginId
        _currentDeleteType.value = task.deleteType
        if (isServiceBound) {
            return resumeDeletionInternal(cleaner, task)
        } else {
            pendingResume = cleaner to task
        }
        return true
    }

    private fun resumeDeletionInternal(cleaner: Cleaner, task: DeleteTaskProgress): Boolean {
        dcCleanerService?.let { service ->
            // 앱이 화면에 없으면(Android 12+, 초고속 전환에 실패해 다시 이어 갈 때 등) 포그라운드 서비스를 시작할 수 없다.
            // 작업 기록은 남아 있으니 앱이 죽지 않게 하고 이어하기로 다시 시작하게 한다.
            try {
                startForegroundService()
            } catch (e: IllegalStateException) {
                _errorMessage.value = "앱이 화면에 없어 삭제를 이어 하지 못했어요. 이어하기 목록에서 다시 시작해 주세요."
                return false
            }
            cleaner.restore2CaptchaKey(task.twoCaptchaApiKey)
            updateDeletionState(cleaner.has2CaptchaKey())
            service.setCleaner(cleaner)
            service.resumeDeletion(task)
        }
        return true
    }

    fun clearError() {
        _errorMessage.value = null
        dcCleanerService?.clearError()
    }

    fun clearLogs() {
        dcCleanerService?.clearLogs()
    }

    fun dismissDeletionNotification() {
        dcCleanerService?.acknowledgeDeletionResult()
        _isCompleted.value = false
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(DcCleanerService.NOTIFICATION_ID)
        resetProgress()
    }

    fun resolveCaptcha() {
        dcCleanerService?.resolveCaptcha()
    }

    /** [gallery]가 RESTRICTED_ALL_GALLERIES면 이번 작업의 모든 갤러리. */
    fun answerRestricted(gallery: String, delete: Boolean) {
        dcCleanerService?.answerRestricted(gallery, delete)
    }

    fun useTwoCaptchaKey(key: String) {
        // 서비스 연결을 기다리는 작업도 새 키로 시작하게 한다.
        pendingDeletion = pendingDeletion?.copy(twoCaptchaApiKey = key)
        pendingResume = pendingResume?.let { (cleaner, task) -> cleaner to task.copy(twoCaptchaApiKey = key) }
        dcCleanerService?.useTwoCaptchaKey(key)
    }

    /** 초고속 삭제로 바꾸려고 일반 삭제를 끝낸다(이어하기 기록도 지운다). 서비스 연결을 기다리는 삭제는 아직 끝낼 게 없어 그대로 둔다. */
    /** 초고속으로 넘기려고 일반 삭제를 멈춘다. 남긴 이어하기 기록 ID, 멈출 게 없으면 null. */
    suspend fun stopForHandOff(): String? = dcCleanerService?.stopForHandOff()

    fun getCurrentTaskLoginId(): String = _currentTaskLoginId.value

    fun startGuestbook(cleaner: Cleaner, userIds: List<String>, message: String): Boolean {
        if (userIds.isEmpty()) return false
        if (_isGuestbookSending.value) return false
        _isGuestbookSending.value = true
        updateGuestbookProgress(
            GuestbookExecutionProgress(
                done = 0,
                total = userIds.size,
                successCount = 0,
                failCount = 0
            )
        )
        pendingGuestbook = PendingGuestbook(cleaner, userIds, message)
        if (dcCleanerService != null) {
            executePendingGuestbook()
        } else if (!bindService()) {
            pendingGuestbook = null
            _isGuestbookSending.value = false
            return false
        }
        return true
    }

    /** 그만 보내기. 서비스가 보내던 요청까지만 마치고 멈춘다. 아직 서비스에 안 넘겼으면 바로 취소한다. */
    fun stopGuestbook() {
        if (pendingGuestbook != null) {
            pendingGuestbook = null
            _isGuestbookSending.value = false
            return
        }
        dcCleanerService?.stopGuestbook()
    }

    fun startCommentCleaner(
        cleaner: Cleaner,
        keywords: List<String>,
        intervalSeconds: Int,
        monitorMinutes: Int
    ): Boolean {
        if (keywords.isEmpty()) return false
        // 실행 중에 다시 부르면(화면에서 고칠 때마다) 감시를 멈추지 않고 설정만 바꾼다.
        if (dcCleanerService?.updateCommentCleaner(cleaner, keywords, intervalSeconds, monitorMinutes) == true) return true
        _isCommentCleanerRunning.value = true
        pendingCommentCleaner = PendingCommentCleaner(
            cleaner,
            keywords,
            intervalSeconds.coerceAtLeast(5),
            monitorMinutes.coerceAtLeast(1)
        )
        if (dcCleanerService != null) {
            executePendingCommentCleaner()
        } else if (!bindService()) {
            pendingCommentCleaner = null
            _isCommentCleanerRunning.value = false
            return false
        }
        return true
    }

    fun stopCommentCleaner() {
        pendingCommentCleaner = null
        _isCommentCleanerRunning.value = false
        dcCleanerService?.stopCommentCleaner() ?: context.startService(
            Intent(context, DcCleanerService::class.java).apply {
                action = DcCleanerService.ACTION_STOP_COMMENT_CLEANER
            }
        )
    }


    private fun startForegroundService(
        action: String = DcCleanerService.ACTION_START_DELETE
    ) {
        val startIntent = Intent(context, DcCleanerService::class.java).apply {
            this.action = action
        }
        context.startForegroundService(startIntent)
    }

    private fun executePendingGuestbook() {
        val pending = pendingGuestbook ?: return
        val service = dcCleanerService ?: return
        try {
            service.prepareGuestbook(pending.cleaner, pending.userIds, pending.message)
            startForegroundService(DcCleanerService.ACTION_START_GUESTBOOK)
            pendingGuestbook = null
        } catch (e: RuntimeException) {
            pendingGuestbook = null
            _isGuestbookSending.value = false
        }
    }

    private fun executePendingCommentCleaner() {
        val pending = pendingCommentCleaner ?: return
        val service = dcCleanerService ?: return
        // 화면만 다시 만들어져 연결이 늦게 붙었을 때도 도는 감시는 다시 켜지 않고 설정만 바꾼다.
        if (service.updateCommentCleaner(pending.cleaner, pending.keywords, pending.intervalSeconds, pending.monitorMinutes)) {
            pendingCommentCleaner = null
            return
        }
        try {
            service.prepareCommentCleaner(
                pending.cleaner,
                pending.keywords,
                pending.intervalSeconds,
                pending.monitorMinutes
            )
            startForegroundService(DcCleanerService.ACTION_START_COMMENT_CLEANER)
            pendingCommentCleaner = null
        } catch (_: RuntimeException) {
            pendingCommentCleaner = null
            _isCommentCleanerRunning.value = false
        }
    }

    private fun startDeletionInternal(
        cleaner: Cleaner,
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
    ): Boolean {
        val service = dcCleanerService ?: run {
            _errorMessage.value = "삭제 서비스에 연결하지 못했어요. 다시 시도해 주세요."
            return false
        }
        try {
            startForegroundService()
        } catch (error: RuntimeException) {
            _isDeleting.value = false
            _errorMessage.value = "삭제 서비스를 시작하지 못했어요. 다시 시도해 주세요."
            return false
        }
        cleaner.restore2CaptchaKey(twoCaptchaApiKey)
        updateDeletionState(cleaner.has2CaptchaKey())
        service.setCleaner(cleaner)
        service.startDeletion(
            selectedGalleries,
            deleteType,
            galleryMap,
            twoCaptchaApiKey,
            recommendFilterEnabled,
            commentFilterEnabled,
            viewFilterEnabled,
            postContentFilterEnabled,
            commentContentFilterEnabled,
            dateFilterEnabled,
            deleteNewestFirst,
            minRecommendToKeep,
            minCommentToKeep,
            minViewToKeep,
            myPostFilterEnabled,
            dcconOnlyFilterEnabled,
            postContentRegex,
            commentRegexFilter,
            minPostAgeDaysToDelete,
            recordGuestbookLog,
            deleteQuestionPosts,
            followUp,
            restrictedPostNumbers,
            dateRecentOnly,
            postContentRegexNegate,
            commentContentRegexNegate
        )
        return true
    }

    private fun updateDeletionState(isTwoCaptchaConfigured: Boolean) {
        _isDeleting.value = true
        _isCompleted.value = false
        _errorMessage.value = null
        resetProgress(isTwoCaptchaConfigured)
    }

    private fun resetProgress(isTwoCaptchaConfigured: Boolean = false) {
        _progress.value = 0f
        _currentGallery.value = ""
        _currentGalleryEstimatedTimeLeft.value = 0L
        _currentDeletionSpeedPerHour.value = 0
        _speedSampleCount.value = 0
        _methodSpeedPerHour.value = 0
        _nextCaptchaEstimatedTimeLeft.value = 0L
        _isTwoCaptchaConfigured.value = isTwoCaptchaConfigured
        _itemCounts.value = com.dccleaner.app.model.DeleteItemCounts()
        _deletedCount.value = 0
        _totalCount.value = 0
        _deleteLog.value = emptyList()
        _showCaptchaDialog.value = false
        _captchaFlag.value = false
    }
}

internal fun CoroutineScope.replaceConnectionObserverJob(
    previousJob: Job?,
    observe: suspend CoroutineScope.() -> Unit
): Job {
    previousJob?.cancel()
    return launch(block = observe)
}


private data class PendingDeletion(
    val cleaner: Cleaner,
    val selectedGalleries: List<String>,
    val deleteType: String,
    val galleryMap: Map<String, String>,
    val twoCaptchaApiKey: String = "",
    val recommendFilterEnabled: Boolean = false,
    val commentFilterEnabled: Boolean = false,
    val viewFilterEnabled: Boolean = false,
    val postContentFilterEnabled: Boolean = false,
    val commentContentFilterEnabled: Boolean = false,
    val dateFilterEnabled: Boolean = false,
    val deleteNewestFirst: Boolean = false,
    val minRecommendToKeep: Int = -1,
    val minCommentToKeep: Int = -1,
    val minViewToKeep: Int = -1,
    val myPostFilterEnabled: Boolean = false,
    val dcconOnlyFilterEnabled: Boolean = false,
    val postContentRegex: String = "",
    val commentRegexFilter: String = "",
    val minPostAgeDaysToDelete: Int = -1,
    val recordGuestbookLog: Boolean = true,
    val deleteQuestionPosts: Boolean = false,
    val followUp: DeletePhase? = null,
    val restrictedPostNumbers: List<String> = emptyList(),
    val dateRecentOnly: Boolean = false,
    val postContentRegexNegate: Boolean = false,
    val commentContentRegexNegate: Boolean = false
)

private data class PendingGuestbook(
    val cleaner: Cleaner,
    val userIds: List<String>,
    val message: String
)

private data class PendingCommentCleaner(
    val cleaner: Cleaner,
    val keywords: List<String>,
    val intervalSeconds: Int,
    val monitorMinutes: Int
)

private fun emptyGuestbookProgress() = GuestbookExecutionProgress(
    done = 0,
    total = 0,
    successCount = 0,
    failCount = 0
)

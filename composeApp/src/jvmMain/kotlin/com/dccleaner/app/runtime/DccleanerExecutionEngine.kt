package com.dccleaner.app.runtime

import com.dccleaner.app.ui.dialog.CAPTCHA_DELETE_INTERVAL
import com.dccleaner.app.model.USER_STOPPED_REASON
import com.dccleaner.app.model.CollectedPost
import com.dccleaner.app.model.DELETE_PROGRESS_LOG_MARKER
import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.model.DeleteQueueCheckpoint
import com.dccleaner.app.model.DeleteFailures
import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.DeleteRunResult
import com.dccleaner.app.model.DeleteTaskProgress
import com.dccleaner.app.model.DeleteTaskState
import com.dccleaner.app.model.CaptchaWaitAllowance
import com.dccleaner.app.model.DeleteTimeEstimator
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.model.RETRY_FAILED_GALLERY
import com.dccleaner.app.model.RESTRICTED_JOB_NAME
import com.dccleaner.app.model.retryJobName
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.model.RestrictedSnapshot
import com.dccleaner.app.model.deleteGalleryProgressMessage
import com.dccleaner.app.model.galleryResultText
import com.dccleaner.app.model.replaceDeleteProgressLog
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.CleanerPort
import com.dccleaner.app.network.gallogPostGalleryId
import com.dccleaner.app.platform.generateDeleteTaskId
import com.dccleaner.re2j.Pattern
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

class DccleanerExecutionEngine(
    private val deleteTaskStore: DeleteTaskStorePort,
    private val logSink: RuntimeLogSink = NoOpRuntimeLogSink,
    private val notifier: RuntimeNotifier = NoOpRuntimeNotifier,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    private val timing: DccleanerExecutionTiming = DccleanerExecutionTiming()
) {
    companion object {
        private const val CHECKPOINT_OPERATION_INTERVAL = 20
        private const val CHECKPOINT_TIME_INTERVAL_MS = 10_000L
    }

    private var cleaner: CleanerPort? = null
    private val deleteJobLock = Any()
    private var deleteJob: Job? = null
    private var speedUpdateJob: Job? = null
    private var pendingDeleteTask: DeleteTaskProgress? = null
    private var currentTask: DeleteTaskProgress? = null
    private var operationsSinceCheckpoint = 0
    private var lastCheckpointAt = 0L
    private var minRecommendToKeep: Int = -1
    private var minCommentToKeep: Int = -1
    private var minViewToKeep: Int = -1
    private var postContentRegex: String = ""
    private var myPostFilterEnabled: Boolean = false
    private var dcconOnlyFilterEnabled: Boolean = false
    private var commentRegexFilter: String = ""
    private var postContentRegexNegate: Boolean = false
    private var commentContentRegexNegate: Boolean = false
    private val compiledRegexes = ConcurrentHashMap<String, Optional<Pattern>>()
    private var minPostAgeDaysToDelete: Int = -1
    private var dateRecentOnly: Boolean = false
    private var captchaCycleDeletedCount = 0
    private var captchaTotalDeletionMillis = 0L
    private var captchaDeleteAttemptStartedAt = 0L
    private var currentGalleryCaptchaSolved = 0
    private var currentGalleryFailed = 0
    /** 연달아 실패한 삭제·확인 요청 수. [FAILURE_STREAK_LIMIT]번이면 연결·로그인 문제로 보고 멈춘다. */
    private var failureStreak = 0
    @Volatile
    private var deletionSpeedStartedAt = 0L
    @Volatile
    private var deletionSpeedDeletedCount = 0
    @Volatile
    private var deletionSpeedSkippedCount = 0
    /** 3줄 속도 배수용: 캡챠 대기 한 번당 2분까지만 센다. 엔진 두 코루틴이 같이 보므로 synchronized로 읽고 쓴다. */
    private val methodSpeedCaptchaWait = CaptchaWaitAllowance()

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

    /** [currentDeletionSpeedPerHour]를 잰 개수(이번 실행·이번 단계에서 지움 + 남김). 단계가 바뀌면 0부터. */
    private val _speedSampleCount = MutableStateFlow(0)
    val speedSampleCount: StateFlow<Int> = _speedSampleCount.asStateFlow()

    /** 3줄 속도 배수의 기준 속도. [currentDeletionSpeedPerHour]와 같되 캡챠 대기는 한 번당 2분까지만 넣고, 캡챠를 기다리는 동안은 바꾸지 않는다. */
    private val _methodSpeedPerHour = MutableStateFlow(0)
    val methodSpeedPerHour: StateFlow<Int> = _methodSpeedPerHour.asStateFlow()

    private val _nextCaptchaEstimatedTimeLeft = MutableStateFlow(0L)
    val nextCaptchaEstimatedTimeLeft: StateFlow<Long> = _nextCaptchaEstimatedTimeLeft.asStateFlow()

    private val _isTwoCaptchaConfigured = MutableStateFlow(false)
    /** 키를 등록하거나 지울 때마다 오른다. 같은 키를 다시 등록해도(예: 2Captcha 잔액 충전 뒤) 새 등록으로 알아본다. */
    @Volatile private var twoCaptchaKeyGeneration = 0
    val isTwoCaptchaConfigured: StateFlow<Boolean> = _isTwoCaptchaConfigured.asStateFlow()

    private val _currentTaskLoginId = MutableStateFlow("")
    val currentTaskLoginId: StateFlow<String> = _currentTaskLoginId.asStateFlow()

    private val _currentDeleteType = MutableStateFlow("")
    val currentDeleteType: StateFlow<String> = _currentDeleteType.asStateFlow()

    private val _itemCounts = MutableStateFlow(com.dccleaner.app.model.DeleteItemCounts())
    val itemCounts = _itemCounts.asStateFlow()

    private val _deletedCount = MutableStateFlow(0)
    val deletedCount: StateFlow<Int> = _deletedCount.asStateFlow()

    private val _runResult = MutableStateFlow<DeleteRunResult?>(null)
    /** 방금 끝난 일반 삭제 작업의 결과(지움·조건으로 남김·못 지움). 새 작업을 시작하면 비운다. */
    val runResult: StateFlow<DeleteRunResult?> = _runResult.asStateFlow()

    private val _totalCount = MutableStateFlow(0)
    val totalCount: StateFlow<Int> = _totalCount.asStateFlow()

    private val _deleteLog = MutableStateFlow<List<String>>(emptyList())
    val deleteLog: StateFlow<List<String>> = _deleteLog.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _stopReason = MutableStateFlow<String?>(null)
    /** 끝나기 전에 멈춘 까닭. 사용자가 중단했으면 [USER_STOPPED_REASON], 그 밖에는 작업 기록의 상태 문구. 시작하면 null. */
    val stopReason: StateFlow<String?> = _stopReason.asStateFlow()

    private val _showCaptchaDialog = MutableStateFlow(false)
    val showCaptchaDialog: StateFlow<Boolean> = _showCaptchaDialog.asStateFlow()
    private val _captchaEpisode = MutableStateFlow(0L)
    /**
     * 지금(또는 마지막) 캡챠 대기가 시작된 시각. 캡챠마다 달라 화면이 "이 캡챠는 닫아 뒀다"를 캡챠 하나에만 묶는 데 쓴다
     * (풀리는 순간을 화면이 못 봐도 다음 캡챠는 다시 뜬다). 시각이라 엔진(안드로이드 서비스)을 새로 만들어도 겹치지 않는다.
     */
    val captchaEpisode: StateFlow<Long> = _captchaEpisode.asStateFlow()
    private val restrictedPosts = RestrictedPostDecisions()
    /** 지금 갤러리에서 건너뛴 삭제 제한 말머리 글. 갤러리 끝에서 다시 지우면 이 글만 갤러리 수에서 옮긴다(재개 전 것은 모른다). */
    private val galleryRestricted = mutableSetOf<String>()
    /** 삭제 제한 말머리 글 답을 기다리는 갤러리. 작업이 끝나도 답하거나 새 작업을 시작할 때까지 남는다. */
    val restrictedPending: StateFlow<List<RestrictedGallery>> = restrictedPosts.pending
    /** 기기에 저장할 질문 상태. 다시 뜰 때 [restoreRestricted]로 되살린다. */
    val restrictedSnapshot: StateFlow<RestrictedSnapshot> = restrictedPosts.snapshot
    /** 저장해 둔 질문을 되살린다. 작업 중이면 무시한다(그 작업의 질문이 맞다). */
    fun restoreRestricted(snapshot: RestrictedSnapshot) {
        if (!_isDeleting.value) restrictedPosts.restore(snapshot)
    }
    /**
     * 작업 중이면 삭제 답한 갤러리의 저장분을 갤러리가 끝날 때·작업이 끝날 때 지운다.
     * 작업이 끝난 뒤의 삭제 답은 화면이 저장분만 지우는 새 작업(restrictedPostNumbers)으로 넘긴다.
     */
    fun answerRestricted(gallery: String, delete: Boolean) {
        restrictedPosts.answer(gallery, delete)
    }

    private val _captchaFlag = MutableStateFlow(false)
    val captchaFlag: StateFlow<Boolean> = _captchaFlag.asStateFlow()

    fun setCleaner(cleaner: CleanerPort) {
        this.cleaner = cleaner
        _isTwoCaptchaConfigured.value = cleaner.has2CaptchaKey()
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun clearLogs() {
        _deleteLog.update { emptyList() }
    }

    fun getCurrentTaskLoginId(): String = _currentTaskLoginId.value

    fun getCurrentTaskId(): String? = currentTask?.id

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
        deleteQuestionPosts: Boolean = false,
        minRecommendToKeep: Int = -1,
        minCommentToKeep: Int = -1,
        minViewToKeep: Int = -1,
        myPostFilterEnabled: Boolean = false,
        dcconOnlyFilterEnabled: Boolean = false,
        postContentRegex: String = "",
        commentRegexFilter: String = "",
        minPostAgeDaysToDelete: Int = -1,
        recordGuestbookLog: Boolean = true,
        followUp: DeletePhase? = null,
        restrictedPostNumbers: List<String> = emptyList(),
        continuesJob: Boolean = false,
        dateRecentOnly: Boolean = false,
        postContentRegexNegate: Boolean = false,
        commentContentRegexNegate: Boolean = false
    ): Boolean {
        val task = DeleteTaskProgress(
            loginId = cleaner?.getUserId().orEmpty(),
            deleteType = deleteType,
            selectedGalleries = selectedGalleries,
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
            postContentRegexNegate = postContentRegexNegate,
            commentContentRegexNegate = commentContentRegexNegate,
            minPostAgeDaysToDelete = minPostAgeDaysToDelete,
            dateRecentOnly = dateRecentOnly,
            recordGuestbookLog = recordGuestbookLog,
            restrictedPostNumbers = restrictedPostNumbers,
            // 저장분만 지우는 작업은 앞 작업에서 못 지운 것을 이어 가져가 결과의 "다시 시도"가 사라지지 않게 한다.
            failures = _runResult.value?.takeIf { restrictedPostNumbers.isNotEmpty() && it.loginId == cleaner?.getUserId() }?.failures
                ?: DeleteFailures()
        )
        // 종류별로 걸러지는 옵션(질문 글 등)이 첫 단계 종류로 지워지지 않게 정규화 전 값에서 두 번째 단계를 만든다.
        val followUpTask = followUp?.let { p ->
            task.copy(
                id = generateDeleteTaskId(),
                deleteType = p.deleteType,
                selectedGalleries = p.selectedGalleries,
                galleryMap = p.galleryMap,
                dateFilterEnabled = p.dateFilterEnabled,
                deleteNewestFirst = p.deleteNewestFirst,
                minPostAgeDaysToDelete = p.minPostAgeDaysToDelete,
                dateRecentOnly = p.dateRecentOnly
            ).normalizedForExecution()
        }
        // 답은 이번 작업에서만 기억한다. 저장분만 지우는 작업과 같은 작업의 다음 단계는 남은 질문을 그대로 둔다.
        val started = startOrQueueDeletion(task.copy(followUp = followUpTask).normalizedForExecution()) {
            if (restrictedPostNumbers.isNotEmpty()) restrictedPosts.forget(restrictedPostNumbers)
            restrictedPosts.claim(task.id, keep = continuesJob || restrictedPostNumbers.isNotEmpty())
        }
        // 저장분 작업이 시작하지 못했으면 번호를 대기 목록에 되돌리고 답을 지워 다시 묻는다.
        if (!started && restrictedPostNumbers.isNotEmpty()) {
            restrictedPosts.putBack(restrictedPostNumbers)
            restrictedPosts.reopenUndone()
        }
        return started
    }

    fun resumeDeletion(task: DeleteTaskProgress) {
        val normalizedTask = task.normalizedForExecution().copy(
            state = DeleteTaskState.RUNNING,
            statusMessage = "삭제 작업 재개 중",
            captchaRequired = false
        )
        startOrQueueDeletion(normalizedTask) {
            if (task.restrictedPostNumbers.isNotEmpty()) restrictedPosts.forget(task.restrictedPostNumbers)
            restrictedPosts.claim(task.id, keep = task.restrictedPostNumbers.isNotEmpty() || task.retryPostNumbers.isNotEmpty())
        }
    }

    fun stopDeletion(preserveTask: Boolean = false) {
        val jobToStop = synchronized(deleteJobLock) { deleteJob }
        if (!preserveTask && jobToStop?.isActive == true) {
            discardCurrentTaskByUser()
        }
        synchronized(deleteJobLock) {
            pendingDeleteTask = null
            if (deleteJob === jobToStop) {
                jobToStop?.cancel()
                _isDeleting.value = false
                _captchaFlag.value = false
                _showCaptchaDialog.value = false
            } else if (deleteJob == null) {
                _isDeleting.value = false
                _captchaFlag.value = false
                _showCaptchaDialog.value = false
            }
        }
    }

    @Synchronized
    private fun discardCurrentTaskByUser() {
        val task = currentTask ?: return
        currentTask = null
        _stopReason.value = USER_STOPPED_REASON
        if (!deleteTaskStore.remove(task.id)) {
            deleteTaskStore.updateState(
                task.id,
                DeleteTaskState.PAUSED_BY_USER,
                "사용자가 작업을 중단했어요."
            )
        }
    }

    fun pauseDeletion(
        state: DeleteTaskState,
        message: String,
        captchaRequired: Boolean = false,
        notify: Boolean = true,
        noticeBody: String = pausedNoticeBody(state, message)
    ) {
        pauseCurrentTask(
            state = state,
            message = message,
            captchaRequired = captchaRequired,
            notify = notify,
            noticeBody = noticeBody
        )
        stopDeletion(preserveTask = true)
    }

    fun resolveCaptcha() {
        _captchaFlag.value = false
        _showCaptchaDialog.value = false
        resetCaptchaEstimateCycle()
        cleaner?.resetCaptchaState()
        updateTask(force = true) {
            it.copy(
                state = DeleteTaskState.RUNNING,
                statusMessage = "캡챠 해결 완료, 삭제 재개 중",
                captchaRequired = false
            )
        }
        updateDeleteProgressStatus("✅ 캡챠 해결 완료 - 삭제 재개")
    }

    /**
     * 돌고 있는 작업에 2Captcha 키를 바로 적용한다. 빈 키는 키를 지운 것이라 작업도 직접 풀기로 돌린다.
     * 다음 단계로 넘어가는 순간(completeDeletion)과 엇갈리지 않게 작업 기록과 같은 잠금 안에서 바꾼다.
     */
    @Synchronized
    fun useTwoCaptchaKey(key: String): Boolean {
        // 멈춘 뒤 사용자가 지운 기록은 되살리지 않는다. 돌거나 남아 있는 작업만 새 키로 저장한다.
        val task = currentTask
        if (task != null && deleteTaskStore.get(task.id) != null && !updateTask(force = true) { it.copy(twoCaptchaApiKey = key) }) return false
        // 앞 작업이 멈추길 기다리는 작업도 시작할 때 옛 키로 되돌리지 않게 새 키를 넣어 둔다.
        synchronized(deleteJobLock) { pendingDeleteTask = pendingDeleteTask?.copy(twoCaptchaApiKey = key) }
        val wasConfigured = _isTwoCaptchaConfigured.value
        cleaner?.restore2CaptchaKey(key)
        twoCaptchaKeyGeneration++
        _isTwoCaptchaConfigured.value = cleaner?.has2CaptchaKey() == true
        if (_isDeleting.value) when {
            _isTwoCaptchaConfigured.value -> addLogMessage("🔑 2Captcha 키를 적용했어요 · 이제 캡챠를 자동으로 풀어요")
            wasConfigured -> addLogMessage("🔑 2Captcha를 쓰지 않아요 · 캡챠가 나오면 직접 풀어야 해요")
        }
        if (!_isTwoCaptchaConfigured.value) resetCaptchaEstimateCycle()
        if (_isTwoCaptchaConfigured.value && _captchaFlag.value) resolveCaptcha()
        return _isTwoCaptchaConfigured.value
    }

    /**
     * 초고속 삭제로 바꾸려고 일반 삭제를 멈춘다. 보내던 삭제 요청이 끝나거나 끊길 때까지 기다려, 뒤이어 시작할 서버 작업과 겹치지 않는다.
     * 초고속 시작 창(또는 비밀번호·동의 창)에서 취소해도 잃는 게 없게 이어하기 기록을 남기고 그 ID를 돌려준다.
     * 초고속이 실제로 시작되면 화면이 그 기록을 지운다. 끝난 작업이 마무리 중(방명록 기록 등)이라 멈출 게 없으면 null.
     */
    suspend fun stopForHandOff(): String? {
        val taskId = currentTask?.id ?: return null
        stopDeletion(preserveTask = true)
        synchronized(deleteJobLock) { deleteJob }?.join()
        pauseCurrentTask(DeleteTaskState.INTERRUPTED, HAND_OFF_PAUSE_MESSAGE, notify = false)
        // 기다리는 사이 글 단계가 끝나 댓글 단계 기록으로 바뀌었을 수 있다. 실제로 멈춰 남긴 기록의 ID를 돌려준다.
        val pausedId = currentTask?.id ?: taskId
        // 멈춘 작업은 기록으로만 남는다(이어하기 카드). 다시 멈추거나 키를 바꿀 때 이 기록을 건드리지 않게 놓는다.
        currentTask = null
        return pausedId
    }

    fun acknowledgeDeletionResult() {
        _isCompleted.value = false
    }

    /** Stop requests before the caller clears authentication; keep a resumable checkpoint. */
    suspend fun stopForLogout() {
        // 다른 계정의 갤로그 번호로 지우지 않게 질문도 버린다.
        restrictedPosts.reset()
        stopDeletion(preserveTask = true)
        val deletion = synchronized(deleteJobLock) { deleteJob }
        deletion?.join()
        speedUpdateJob?.cancel()
        val checkpointSaved = currentTask == null ||
            pauseCurrentTask(DeleteTaskState.INTERRUPTED, "로그아웃해서 삭제를 멈췄어요. 다시 로그인하면 이어서 할 수 있어요.", notify = false)
        check(checkpointSaved) { "작업 기록을 저장하지 못했어요. 저장 공간을 확인한 뒤 다시 로그아웃해 주세요." }
        cleaner = null
        currentTask = null
        _currentTaskLoginId.value = ""
        _currentDeleteType.value = ""
        _isCompleted.value = false
        _runResult.value = null
        _errorMessage.value = null
        clearLogs()
    }

    fun close() {
        stopDeletion(preserveTask = true)
        scope.cancel()
    }

    private fun applyTaskSettings(task: DeleteTaskProgress) {
        cleaner?.restore2CaptchaKey(task.twoCaptchaApiKey)
        minRecommendToKeep = task.minRecommendToKeep
        minCommentToKeep = task.minCommentToKeep
        minViewToKeep = task.minViewToKeep
        postContentRegex = task.postContentRegex
        myPostFilterEnabled = task.myPostFilterEnabled
        dcconOnlyFilterEnabled = task.dcconOnlyFilterEnabled
        commentRegexFilter = task.commentRegexFilter
        postContentRegexNegate = task.postContentRegexNegate
        commentContentRegexNegate = task.commentContentRegexNegate
        minPostAgeDaysToDelete = task.minPostAgeDaysToDelete
        dateRecentOnly = task.dateRecentOnly
    }

    /** 시작하거나 앞 작업 뒤에 세우면 true. [prepare]는 실제로 받아들일 때만 부른다(도는 작업의 질문을 지우지 않게). */
    private fun startOrQueueDeletion(task: DeleteTaskProgress, prepare: () -> Unit = {}): Boolean {
        synchronized(deleteJobLock) {
            val currentJob = deleteJob
            if (currentJob != null && !currentJob.isCompleted) {
                if (currentJob.isActive) return false
                prepare()
                pendingDeleteTask = task
                _isDeleting.value = true
                return true
            }
            prepare()
            applyTaskSettings(task)
            return beginDeletion(task)
        }
    }

    private fun beginDeletion(started: DeleteTaskProgress): Boolean {
        // 이어 하기면 전에 지운 개수를 기억해 이번 실행에서 지운 개수를 따로 센다(화면의 남은 개수 계산).
        val task = started.copy(runStartDeleted = started.totalDeleted)
        _currentTaskLoginId.value = task.loginId
        _currentDeleteType.value = task.deleteType
        currentTask = task
        operationsSinceCheckpoint = 0
        if (!deleteTaskStore.save(task)) {
            handleTaskPersistenceFailure("삭제 작업을 저장하지 못해 시작하지 않았어요.")
            return false
        }
        lastCheckpointAt = System.currentTimeMillis()
        resetDeletionState()
        _stopReason.value = null
        _itemCounts.value = task.itemCounts()
        _runResult.value = null
        _isTwoCaptchaConfigured.value = cleaner?.has2CaptchaKey() == true
        if (!_isTwoCaptchaConfigured.value) resetCaptchaEstimateCycle()

        val job = scope.launch(start = CoroutineStart.LAZY) {
            logSink.addLog("Delete", "선택된 갤러리: ${task.selectedGalleries.size}개, 타입: ${task.deleteType}")
            try {
                // 삭제가 도는 동안 갤러리 종류 채우기처럼 미뤄도 되는 갤로그 요청은 쉰다.
                GallogWork.during { performDeletion(task) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logSink.addLog("Delete", "ERROR: ${e.message}")
                handleDeletionError(e)
            } finally {
                val finishingJob = currentCoroutineContext()[Job]
                synchronized(deleteJobLock) {
                    if (deleteJob === finishingJob) {
                        deleteJob = null
                        pendingDeleteTask?.let { nextTask ->
                            pendingDeleteTask = null
                            applyTaskSettings(nextTask)
                            beginDeletion(nextTask)
                        }
                    }
                }
            }
        }
        deleteJob = job
        job.start()
        return true
    }

    private fun resetDeletionState(keepLog: Boolean = false) {
        _isDeleting.value = true
        _isCompleted.value = false
        _errorMessage.value = null
        _progress.value = 0f
        _currentGallery.value = ""
        _currentGalleryEstimatedTimeLeft.value = 0L
        _currentDeletionSpeedPerHour.value = 0
        _methodSpeedPerHour.value = 0
        synchronized(methodSpeedCaptchaWait) { methodSpeedCaptchaWait.reset() }
        _nextCaptchaEstimatedTimeLeft.value = 0L
        captchaCycleDeletedCount = 0
        captchaTotalDeletionMillis = 0L
        captchaDeleteAttemptStartedAt = 0L
        currentGalleryCaptchaSolved = 0
        failureStreak = 0
        deletionSpeedStartedAt = System.currentTimeMillis()
        deletionSpeedDeletedCount = 0
        deletionSpeedSkippedCount = 0
        _speedSampleCount.value = 0
        speedUpdateJob?.cancel()
        speedUpdateJob = scope.launch {
            while (isActive && _isDeleting.value) {
                delay(1_000)
                if (_isDeleting.value) updateDeletionSpeed()
            }
        }
        _deletedCount.value = 0
        _totalCount.value = 0
        if (!keepLog) _deleteLog.update { emptyList() }
        _showCaptchaDialog.value = false
        _captchaFlag.value = false
    }

    private fun handleDeletionError(exception: Exception) {
        _errorMessage.value = "삭제 중 오류 발생: ${exception.message}"
        addLogMessage("❌ 오류: ${exception.message}")
        val reason = exception.message ?: "알 수 없는 오류"
        pauseCurrentTask(
            DeleteTaskState.NETWORK_ERROR,
            "오류로 삭제가 멈췄어요 · 앱에서 이어서 할 수 있어요 ($reason)",
            noticeBody = "$PAUSED_RESUME_HINT ($reason)"
        )
        _isDeleting.value = false
    }

    @Synchronized
    private fun updateTask(
        force: Boolean = false,
        transform: (DeleteTaskProgress) -> DeleteTaskProgress
    ): Boolean {
        val previous = currentTask ?: return false
        val next = transform(previous)
        // 건너뜀은 늘어난 만큼만 더한다. 직접 바꾼 경우(건너뛴 글을 나중에 지움)는 그 값을 쓴다.
        val updated = if (next.totalSkipped != previous.totalSkipped) next else next.copy(totalSkipped = previous.totalSkipped +
            if (next.currentGalleryIndex == previous.currentGalleryIndex)
                (next.currentGallerySkipped - previous.currentGallerySkipped).coerceAtLeast(0) else 0)
        currentTask = updated
        _itemCounts.value = updated.itemCounts()
        operationsSinceCheckpoint++
        val now = System.currentTimeMillis()
        if (force || operationsSinceCheckpoint >= CHECKPOINT_OPERATION_INTERVAL ||
            now - lastCheckpointAt >= CHECKPOINT_TIME_INTERVAL_MS
        ) {
            if (!deleteTaskStore.save(updated)) {
                handleTaskPersistenceFailure()
                return false
            }
            operationsSinceCheckpoint = 0
            lastCheckpointAt = now
        }
        return true
    }

    @Synchronized
    private fun pauseCurrentTask(
        state: DeleteTaskState,
        message: String,
        captchaRequired: Boolean = false,
        notify: Boolean = true,
        /** 알림 본문. [message]는 작업 기록에 남는 문구. */
        noticeBody: String = pausedNoticeBody(state, message)
    ): Boolean {
        val task = currentTask ?: return false
        val paused = task.copy(
            state = state,
            statusMessage = message,
            captchaRequired = captchaRequired
        )
        currentTask = paused
        _stopReason.value = message
        if (!deleteTaskStore.save(paused)) {
            handleTaskPersistenceFailure()
            return false
        }
        if (notify) notifier.notify(pausedNoticeTitle(state), noticeBody)
        return true
    }

    private fun handleTaskPersistenceFailure(
        message: String = "삭제 작업 상태를 저장하지 못해 안전을 위해 작업을 중단했어요."
    ) {
        currentTask = currentTask?.copy(
            state = DeleteTaskState.INTERRUPTED,
            statusMessage = message,
            captchaRequired = false
        )
        _stopReason.value = message
        _errorMessage.value = message
        _isDeleting.value = false
        _captchaFlag.value = false
        _showCaptchaDialog.value = false
        synchronized(deleteJobLock) {
            val jobToStop = deleteJob
            jobToStop?.cancel()
            pendingDeleteTask = null
        }
    }

    private fun addLogMessage(message: String) {
        val timestamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        _deleteLog.update { it + "[$timestamp] $message" }
        scope.launch { logSink.addLog("Delete", message) }
    }

    private fun addGalleryProgressLog(message: String) {
        val timestamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        _deleteLog.update { it + "[$timestamp] $DELETE_PROGRESS_LOG_MARKER$message" }
        scope.launch { logSink.addLog("Delete", message) }
    }

    private fun updateGalleryProgressLog(message: String, finished: Boolean = false) {
        val timestamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        val marker = if (finished) "" else DELETE_PROGRESS_LOG_MARKER
        val timestampedMessage = "[$timestamp] $marker$message"
        _deleteLog.update { it.replaceDeleteProgressLog(timestampedMessage) }
    }

    private fun updateDeleteProgressStatus(message: String, finished: Boolean = false) {
        updateGalleryProgressLog(message, finished)
        scope.launch { logSink.addLog("Delete", message) }
    }

    @Suppress("UNUSED_PARAMETER")
    private fun galleryProgressMessage(
        galleryName: String,
        itemLabel: String,
        deleted: Int,
        skipped: Int,
        total: Int?
    ): String = deleteGalleryProgressMessage(
        deleted = deleted,
        skipped = skipped,
        total = total,
        failed = currentGalleryFailed
    )

    private fun startGalleryLog(galleryName: String, itemLabel: String, total: Int?) {
        addLogMessage("🚀 $galleryName $itemLabel 삭제 시작")
        addGalleryProgressLog(
            galleryProgressMessage(
                galleryName = galleryName,
                itemLabel = itemLabel,
                deleted = 0,
                skipped = 0,
                total = total
            )
        )
    }

    private fun completeGalleryLog(
        galleryName: String,
        itemLabel: String,
        deleted: Int,
        skipped: Int,
        total: Int?
    ) {
        val finalTotal = total ?: (deleted + skipped)
        updateGalleryProgressLog(
            galleryProgressMessage(galleryName, itemLabel, deleted, skipped, finalTotal),
            finished = true
        )
        addLogMessage("✅ $galleryName $itemLabel 삭제 완료 (${galleryResultText(deleted, skipped, currentGalleryFailed, currentGalleryCaptchaSolved)})")
    }

    private fun checkpointItemProgress(
        galleryDeleted: Int,
        gallerySkipped: Int,
        totalDeleted: Int,
        force: Boolean = false,
        newestFirstDone: Set<String>? = null
    ): Boolean = updateTask(force = force) {
        it.copy(
            newestFirstDonePosts = newestFirstDone?.toList() ?: it.newestFirstDonePosts,
            currentGalleryDeleted = galleryDeleted,
            currentGallerySkipped = gallerySkipped,
            currentGalleryCaptchaSolved = currentGalleryCaptchaSolved,
            currentGalleryFailed = currentGalleryFailed,
            totalDeleted = totalDeleted,
            queueCursor = DeleteQueueCheckpoint.advanceCursor(it.queueCursor, it.queueSize),
            state = DeleteTaskState.RUNNING,
            statusMessage = "${it.currentGalleryName} 처리 중"
        )
    }

    private fun resetCaptchaEstimateCycle() {
        captchaCycleDeletedCount = 0
        captchaTotalDeletionMillis = 0L
        captchaDeleteAttemptStartedAt = 0L
        _nextCaptchaEstimatedTimeLeft.value = 0L
    }

    private fun markCaptchaDeletionAttemptStarted() {
        if (_isTwoCaptchaConfigured.value) return
        captchaDeleteAttemptStartedAt = System.currentTimeMillis()
    }

    private fun recordSuccessfulDeletionForCaptchaEstimate() {
        if (_isTwoCaptchaConfigured.value) return
        val requestMillis = if (captchaDeleteAttemptStartedAt > 0L) {
            (System.currentTimeMillis() - captchaDeleteAttemptStartedAt).coerceAtLeast(0L)
        } else {
            0L
        }
        captchaTotalDeletionMillis += requestMillis + timing.postRequestDelayMillis
        captchaDeleteAttemptStartedAt = 0L
        captchaCycleDeletedCount++
        val remaining = (CAPTCHA_DELETE_INTERVAL - captchaCycleDeletedCount).coerceAtLeast(0)
        val averageMillis = captchaTotalDeletionMillis / captchaCycleDeletedCount.coerceAtLeast(1)
        _nextCaptchaEstimatedTimeLeft.value = if (remaining == 0) -1L else averageMillis * remaining / 1000L
    }

    private fun updateCurrentGalleryEstimatedTimeLeft(
        deletedCount: Int,
        skippedCount: Int,
        total: Int
    ) {
        updateDeletionSpeed()
        _currentGalleryEstimatedTimeLeft.value = DeleteTimeEstimator.estimateRemainingSeconds(
            deletionsPerHour = _currentDeletionSpeedPerHour.value,
            deletedCount = deletedCount,
            skippedCount = skippedCount,
            totalCount = total
        )
    }

    private fun updateDeletionSpeed() {
        val elapsed = System.currentTimeMillis() - deletionSpeedStartedAt
        _currentDeletionSpeedPerHour.value = DeleteTimeEstimator.estimateHourlyDeletionRate(
            elapsedMillis = elapsed,
            initialDeletedCount = 0,
            deletedCount = deletionSpeedDeletedCount,
            skippedCount = deletionSpeedSkippedCount
        )
        val counted = synchronized(methodSpeedCaptchaWait) {
            methodSpeedCaptchaWait.countedMillis(elapsed).takeUnless { methodSpeedCaptchaWait.waiting }
        }
        if (counted != null) _methodSpeedPerHour.value = DeleteTimeEstimator.estimateHourlyDeletionRate(
            elapsedMillis = counted,
            initialDeletedCount = 0,
            deletedCount = deletionSpeedDeletedCount,
            skippedCount = deletionSpeedSkippedCount
        )
        _speedSampleCount.value = deletionSpeedDeletedCount + deletionSpeedSkippedCount
    }

    private fun isCaptchaError(message: String): Boolean =
        message.contains("captcha", ignoreCase = true) ||
                message.contains("g-recaptcha", ignoreCase = true) ||
                message.contains("recaptcha", ignoreCase = true)

    /** 연결 끊김·로그인 풀림처럼 대상과 상관없이 실패할 수 있는 결과. 디시가 이 대상에 답한 것(제외)과 캡챠는 아니다. */
    // 디시가 그 글만 거절한 답(권한 없음 등)은 세지 않는다. 연결이 끊겼거나 로그인이 풀린 것만 센다.
    private fun isRequestFailure(result: DeleteResult): Boolean =
        result is DeleteResult.Failed || result is DeleteResult.Blocked || result is DeleteResult.Error && "로그인" in result.message

    /**
     * 요청이 또 실패했다. 연달아 [FAILURE_STREAK_LIMIT]번이면 이 대상을 큐에 둔 채(이어하면 다시 시도) 멈추고 true.
     * 호출한 쪽은 대상을 넘기지 않고 바로 끝낸다.
     */
    private fun stopsAfterFailure(): Boolean {
        if (++failureStreak < FAILURE_STREAK_LIMIT) return false
        failureStreak = 0
        pauseCurrentTask(DeleteTaskState.NETWORK_ERROR, FAILURE_STREAK_PAUSE_MESSAGE)
        _isDeleting.value = false
        return true
    }

    private suspend fun performDeletion(initialTask: DeleteTaskProgress) {
        val cleaner = this.cleaner ?: return
        val selectedGalleries = initialTask.selectedGalleries
        val deleteType = initialTask.deleteType
        val galleryMap = initialTask.galleryMap

        if (deleteType == "posting" &&
            initialTask.postContentFilterEnabled &&
            postContentRegex.isBlank()
        ) {
            pauseCurrentTask(
                DeleteTaskState.INTERRUPTED,
                "글 내용 필터가 비어 있어 삭제 작업을 시작하지 않았어요."
            )
            _isDeleting.value = false
            return
        }

        if (deleteType == "comment" &&
            initialTask.commentContentFilterEnabled &&
            commentRegexFilter.isBlank()
        ) {
            pauseCurrentTask(
                DeleteTaskState.INTERRUPTED,
                "댓글 내용 필터가 비어 있어 삭제 작업을 시작하지 않았어요."
            )
            _isDeleting.value = false
            return
        }

        // 갤러리 자리만 보고도 들어온다: 번호가 비어도(다 지웠거나 예전 기록) 갤러리 목록 삭제로 넘어가지 않는다.
        if (initialTask.retryPostNumbers.isNotEmpty() || RETRY_FAILED_GALLERY in selectedGalleries) {
            performRetryDeletion(cleaner, initialTask)
            return
        }

        if (initialTask.restrictedPostNumbers.isNotEmpty()) {
            performRestrictedDeletion(cleaner, initialTask)
            return
        }

        val totalGalleries = selectedGalleries.size
        var completedGalleries = initialTask.completedGalleries
        var totalDeleted = initialTask.totalDeleted
        _totalCount.value = totalGalleries
        _deletedCount.value = completedGalleries
        _progress.value = if (totalGalleries > 0) completedGalleries.toFloat() / totalGalleries else 0f
        if (initialTask.deleteNewestFirst) {
            performNewestFirstDeletion(
                initialTask = initialTask,
                totalGalleries = totalGalleries,
                initialCompletedGalleries = completedGalleries,
                initialTotalDeleted = totalDeleted
            )
            return
        }

        for (index in initialTask.currentGalleryIndex until selectedGalleries.size) {
            currentCoroutineContext().ensureActive()
            galleryRestricted.clear()
            val gno = selectedGalleries[index]
            val galleryName = galleryMap[gno] ?: "갤러리 #${index + 1}"
            val savedTask = currentTask ?: return
            val itemLabel = if (deleteType == "posting") "글" else "댓글"
            val resumingGallery = savedTask.currentGalleryIndex == index
            currentGalleryCaptchaSolved =
                if (resumingGallery) savedTask.currentGalleryCaptchaSolved else 0
            currentGalleryFailed = if (resumingGallery) savedTask.currentGalleryFailed else 0
            // 목록을 모으는 동안에도 카드가 이 갤러리 이름 옆에 쪽수를 보이게 미리 넣는다(최근 글부터 경로와 같게).
            _currentGallery.value = galleryName
            startGalleryLog(galleryName, itemLabel, total = null)
            val canRestoreQueue = DeleteQueueCheckpoint.canRestoreQueue(
                hasPersistedQueue = savedTask.hasPersistedQueue,
                queueGalleryIndex = savedTask.queueGalleryIndex,
                currentGalleryIndex = index,
                hasQueueFile = deleteTaskStore.hasQueue(savedTask.id)
            )
            _currentGalleryEstimatedTimeLeft.value = 0L
            if (!canRestoreQueue) currentGalleryFailed = 0
            if (!updateTask(force = true) {
                    it.copy(
                        currentGalleryIndex = index,
                        currentGalleryName = galleryName,
                        completedGalleries = completedGalleries,
                        currentGalleryDeleted = if (canRestoreQueue) it.currentGalleryDeleted else 0,
                        currentGallerySkipped = if (canRestoreQueue) it.currentGallerySkipped else 0,
                        currentGalleryCaptchaSolved = currentGalleryCaptchaSolved,
                        currentGalleryFailed = currentGalleryFailed,
                        totalDeleted = totalDeleted,
                        state = DeleteTaskState.RUNNING,
                        statusMessage = if (canRestoreQueue) "$galleryName 저장 큐 복원 중" else "$galleryName 수집 중",
                        captchaRequired = false
                    )
                }) return

            val postCount: Int
            var galleryDeleted: Int
            var gallerySkipped: Int

            if (canRestoreQueue) {
                val taskWithQueue = currentTask ?: return
                val remainingQueue = deleteTaskStore.loadRemainingQueue(taskWithQueue.id, taskWithQueue.queueCursor)
                val queueIsConsistent = remainingQueue != null &&
                        taskWithQueue.queueCursor in 0..taskWithQueue.queueSize &&
                        remainingQueue.size + taskWithQueue.queueCursor == taskWithQueue.queueSize
                if (!queueIsConsistent) {
                    pauseCurrentTask(DeleteTaskState.INTERRUPTED, "$galleryName 저장 큐를 읽지 못했어요. 작업 기록을 확인해 주세요.")
                    _isDeleting.value = false
                    return
                }
                cleaner.importCollectedPosts(remainingQueue)
                postCount = taskWithQueue.queueSize
                galleryDeleted = taskWithQueue.currentGalleryDeleted
                gallerySkipped = taskWithQueue.currentGallerySkipped
                updateGalleryProgressLog(
                    galleryProgressMessage(
                        galleryName,
                        itemLabel,
                        galleryDeleted,
                        gallerySkipped,
                        postCount
                    )
                )
            } else {
                val taskId = currentTask?.id ?: return
                // 1쪽부터 읽던 수집은 끊긴 사이 목록이 바뀌었을 수 있어 잇지 않고 1쪽부터 다시 읽는다(최근 쪽만이라 적다).
                val resumableCollection = savedTask.queueGalleryIndex == index &&
                        savedTask.collectionTotalPages > 0 &&
                        savedTask.collectionNextPage >= 0 &&
                        !savedTask.collectionForward
                cleaner.clearPostData()
                deleteTaskStore.deleteQueue(taskId)
                // 최근 N일만이면 1쪽(최신)부터 읽다가 통째로 오래된 쪽에서 멈춘다. 예전 판에서 끝 쪽부터 읽던 작업은 그대로 잇는다.
                val forward = !resumableCollection && minPostAgeDaysToDelete >= 0 && dateRecentOnly
                var totalPages: Int
                var nextPage: Int
                if (resumableCollection) {
                    totalPages = savedTask.collectionTotalPages
                    nextPage = deleteTaskStore.findNextMissingCollectedPage(taskId, totalPages)
                    updateGalleryProgressLog(
                        "📋 $galleryName $itemLabel 목록 수집 중: ${totalPages - nextPage}/$totalPages 페이지"
                    )
                } else {
                    if (!deleteTaskStore.deleteCollectedPages(taskId)) {
                        pauseCurrentTask(
                            DeleteTaskState.INTERRUPTED,
                            "$galleryName 이전 페이지 수집 데이터를 정리하지 못했어요. 저장 공간을 확인한 뒤 이어서 진행해 주세요."
                        )
                        _isDeleting.value = false
                        return
                    }
                    totalPages = cleaner.getPageCount(gno, deleteType)
                    if (totalPages <= 0) {
                        pauseCurrentTask(DeleteTaskState.NETWORK_ERROR, "$galleryName 페이지 수를 불러오지 못했어요. 네트워크 상태를 확인해 주세요.")
                        _isDeleting.value = false
                        return
                    }
                    nextPage = if (forward) 1 else totalPages
                    if (!updateTask(force = true) {
                            it.copy(
                                queueGalleryIndex = index,
                                queueSize = 0,
                                queueCursor = 0,
                                hasPersistedQueue = false,
                                collectionTotalPages = totalPages,
                                collectionNextPage = nextPage,
                                collectionForward = forward,
                                currentGalleryDeleted = 0,
                                currentGallerySkipped = 0
                            )
                        }) return
                }

                val canUseInMemoryCollectionFallback = !resumableCollection
                val inMemoryCollectedQueue = mutableListOf<CollectedPost>()
                // 읽는 동안 목록 전체 수가 바뀌면 안 읽은 글이 이미 읽은 쪽으로 옮겨 간다. 그만큼 되돌아가 다시 읽는다.
                // 1쪽부터면 줄 때(다른 곳에서 지움) 앞 쪽으로 당겨지고, 끝 쪽부터면 늘 때(새 글) 뒤 쪽으로 밀린다.
                var lastTotalCount: Int? = null
                var pageSize = 0
                // 숫자가 이상하게 계속 바뀌어도 끝나도록 갤러리당 다시 읽기는 몇 번까지만.
                var rereads = 0
                // 이번 실행에서 저장한 쪽. 다시 읽은 쪽은 덮지 않고 합친다(빠져나간 글도 그 쪽 저장분에 남게).
                val savedPages = mutableMapOf<Int, List<CollectedPost>>()
                while ((if (forward) nextPage <= totalPages else nextPage >= 1) && currentCoroutineContext().isActive) {
                    val currentPage = if (forward) nextPage else totalPages - nextPage + 1
                    updateGalleryProgressLog(
                        "📋 $galleryName $itemLabel 목록 수집 중: $currentPage/$totalPages 페이지"
                    )
                    delay(timing.pageRequestDelayMillis)
                    when (val pageResult = cleaner.getPostList(gno, deleteType, nextPage)) {
                        is PostListResult.Success -> {
                            pageResult.requireRequestedGallery()
                            // 빈 쪽(끝을 넘음·갤러리 없음)의 전체 수는 0일 수 있어 보지 않는다.
                            // shortcut: 이어 읽는 수집(끝 쪽부터)은 앞 실행이 저장한 쪽 내용을 몰라 다시 읽지 않는다. 이어하기 중 밀림이 보이면 저장한 쪽을 읽어 합치게 바꾸기.
                            if (!resumableCollection && pageResult.posts.isNotEmpty()) {
                                val grown = (pageResult.totalCount ?: lastTotalCount ?: 0) - (lastTotalCount ?: pageResult.totalCount ?: 0)
                                lastTotalCount = pageResult.totalCount ?: lastTotalCount
                                pageSize = maxOf(pageSize, pageResult.posts.size)
                                val reread = if (forward) pageToRereadAfterShrink(nextPage, pageSize, -grown)
                                    else pageToRereadAfterGrowth(nextPage, pageSize, grown)
                                if (reread != nextPage && rereads < 5) {
                                    rereads++
                                    nextPage = reread
                                    // 처음 센 쪽 수 뒤로 밀린 글도 읽고 합친다.
                                    if (!forward) totalPages = maxOf(totalPages, reread)
                                    continue
                                }
                            }
                            if (forward && pageIsOlderThanRecentDays(pageResult.posts.map(cleaner::getPostAgeDays), minPostAgeDaysToDelete)) {
                                // 이 쪽과 그 뒤 쪽은 지울 것이 없다. 앞 쪽까지만 큐로 만든다.
                                totalPages = nextPage - 1
                                addLogMessage(recentDaysStopMessage(minPostAgeDaysToDelete, itemLabel))
                                break
                            }
                            val pagePosts = (savedPages[nextPage].orEmpty() + cleaner.exportCollectedPosts(pageResult.posts))
                                .distinctBy(CollectedPost::postNo)
                            savedPages[nextPage] = pagePosts
                            if (canUseInMemoryCollectionFallback) {
                                inMemoryCollectedQueue.addAll(pagePosts)
                            }
                            if (!deleteTaskStore.saveCollectedPage(taskId, nextPage, pagePosts)) {
                                pauseCurrentTask(DeleteTaskState.INTERRUPTED, "$galleryName ${nextPage}페이지 수집 결과를 저장하지 못했어요.")
                                _isDeleting.value = false
                                return
                            }
                            if (forward) nextPage++ else nextPage--
                            if (!updateTask(force = true) {
                                    it.copy(
                                        collectionTotalPages = totalPages,
                                        collectionNextPage = nextPage,
                                        statusMessage = "$galleryName 수집 중 ($currentPage/$totalPages 페이지 저장)"
                                    )
                                }) return
                        }
                        is PostListResult.Blocked, PostListResult.Failed -> {
                            pauseCurrentTask(DeleteTaskState.NETWORK_ERROR, "$galleryName ${nextPage}페이지 수집이 멈췄어요. 이어서 하면 이 페이지부터 다시 시작해요.")
                            _isDeleting.value = false
                            return
                        }
                    }
                }
                currentCoroutineContext().ensureActive()
                val loadedQueue = deleteTaskStore.loadCollectedPages(taskId, totalPages)
                    ?: if (canUseInMemoryCollectionFallback) {
                        logSink.addLog(
                            "Delete",
                            "$galleryName 페이지별 수집 데이터 병합 실패, 현재 실행 중 수집 데이터로 복구: ${inMemoryCollectedQueue.size}개"
                        )
                        inMemoryCollectedQueue
                    } else {
                        null
                    }
                // 읽는 동안 목록이 바뀌면(1쪽부터면 새 글이 끼고, 끝 쪽부터면 앞 글이 지워져 당겨짐) 같은 글이 두 쪽에 나온다. 한 번만 지운다.
                val collectedQueue = loadedQueue?.distinctBy(CollectedPost::postNo)
                if (collectedQueue == null) {
                    pauseCurrentTask(DeleteTaskState.INTERRUPTED, "$galleryName 페이지별 수집 데이터를 합치지 못했어요.")
                    _isDeleting.value = false
                    return
                }
                if (!deleteTaskStore.saveQueue(taskId, collectedQueue)) {
                    pauseCurrentTask(DeleteTaskState.INTERRUPTED, "$galleryName 수집 결과를 저장하지 못해 삭제를 멈췄어요. 저장 공간을 확인한 뒤 이어서 해 주세요.")
                    _isDeleting.value = false
                    return
                }
                postCount = collectedQueue.size
                galleryDeleted = 0
                gallerySkipped = 0
                cleaner.importCollectedPosts(collectedQueue)
                if (!updateTask(force = true) {
                        it.copy(
                            queueGalleryIndex = index,
                            queueSize = postCount,
                            queueCursor = 0,
                            hasPersistedQueue = true,
                            collectionTotalPages = 0,
                            collectionNextPage = -1,
                            statusMessage = "$galleryName 삭제 큐 저장 완료 ($postCount 개)"
                        )
                    }) return
                deleteTaskStore.deleteCollectedPages(taskId)
            }

            if (postCount > 0) {
                updateGalleryItemProgress(completedGalleries, galleryDeleted, gallerySkipped, totalGalleries, postCount, galleryName)
            }

            if (cleaner.getPostListSize() == 0) {
                completeGalleryLog(
                    galleryName,
                    itemLabel,
                    galleryDeleted,
                    gallerySkipped,
                    postCount
                )
                completedGalleries++
                _progress.value = completedGalleries.toFloat() / totalGalleries.toFloat()
                _currentGallery.value = galleryName
                _deletedCount.value = completedGalleries
                if (!updateTask(force = true) {
                        it.copy(
                            currentGalleryIndex = index + 1,
                            completedGalleries = completedGalleries,
                            currentGalleryDeleted = 0,
                            currentGallerySkipped = 0,
                            currentGalleryCaptchaSolved = 0,
                        currentGalleryFailed = 0,
                            totalDeleted = totalDeleted,
                            queueGalleryIndex = -1,
                            queueSize = 0,
                            queueCursor = 0,
                            hasPersistedQueue = false,
                            collectionTotalPages = 0,
                            collectionNextPage = -1,
                            statusMessage = "$galleryName 처리 완료"
                        )
                    }) return
                currentTask?.id?.let(deleteTaskStore::deleteQueue)
                continue
            }

            updateGalleryProgressLog(
                galleryProgressMessage(
                    galleryName,
                    itemLabel,
                    galleryDeleted,
                    gallerySkipped,
                    postCount
                )
            )
            while (cleaner.getPostListSize() > 0 && currentCoroutineContext().isActive) {
                val postNo = cleaner.getFirstPost() ?: break
                if (minPostAgeDaysToDelete >= 0) {
                    val ageDays = cleaner.getPostAgeDays(postNo)
                    if (!matchesDateCondition(ageDays, minPostAgeDaysToDelete, dateRecentOnly)) {
                        failureStreak = 0
                        gallerySkipped++
                        deletionSpeedSkippedCount++
                        logSink.addLog("Service", "날짜 필터 불일치 - 건너뛰기 - postNo: $postNo, ageDays: ${ageDays ?: "unknown"}, minDays: $minPostAgeDaysToDelete, recentOnly: $dateRecentOnly")
                        cleaner.removeFirstPost()
                        if (!checkpointItemProgress(galleryDeleted, gallerySkipped, totalDeleted)) return
                        updateGalleryItemProgress(completedGalleries, galleryDeleted, gallerySkipped, totalGalleries, postCount, galleryName)
                        updateGalleryProgressLog(galleryProgressMessage(galleryName, itemLabel, galleryDeleted, gallerySkipped, postCount))
                        updateCurrentGalleryEstimatedTimeLeft(galleryDeleted, gallerySkipped, postCount)
                        continue
                    }
                }

                val regexFilterMismatch = keepsForRegex(cleaner, initialTask, postNo)
                if (regexFilterMismatch) {
                    failureStreak = 0
                    gallerySkipped++
                    deletionSpeedSkippedCount++
                    logSink.addLog("Service", "정규식 필터 불일치 - 건너뛰기 - postNo: $postNo")
                    cleaner.removeFirstPost()
                    if (!checkpointItemProgress(galleryDeleted, gallerySkipped, totalDeleted)) return
                    updateGalleryItemProgress(completedGalleries, galleryDeleted, gallerySkipped, totalGalleries, postCount, galleryName)
                    updateGalleryProgressLog(galleryProgressMessage(galleryName, itemLabel, galleryDeleted, gallerySkipped, postCount))
                    updateCurrentGalleryEstimatedTimeLeft(galleryDeleted, gallerySkipped, postCount)
                    continue
                }

                if (deleteType == "posting" &&
                    (minRecommendToKeep >= 0 || minCommentToKeep >= 0 || minViewToKeep >= 0)
                ) {
                    // 글을 못 열었으면(null) 남기되 실패로 센다. 다시 시도로 넘기지 않는다(조건을 확인하지 못한 글이라).
                    val keep = keepsForCountConditions(cleaner, initialTask, postNo)
                    if (keep == null && stopsAfterFailure()) return
                    if (keep != false) {
                        if (keep == true) failureStreak = 0
                        gallerySkipped++
                        deletionSpeedSkippedCount++
                        cleaner.removeFirstPost()
                        if (!checkpointItemProgress(galleryDeleted, gallerySkipped, totalDeleted)) return
                        updateGalleryItemProgress(completedGalleries, galleryDeleted, gallerySkipped, totalGalleries, postCount, galleryName)
                        updateGalleryProgressLog(galleryProgressMessage(galleryName, itemLabel, galleryDeleted, gallerySkipped, postCount))
                        updateCurrentGalleryEstimatedTimeLeft(galleryDeleted, gallerySkipped, postCount)
                        continue
                    }
                }

                if (deleteType == "comment" && (myPostFilterEnabled || dcconOnlyFilterEnabled)) {
                    // 원글을 못 읽었으면(null) 못 지움으로 세고 "원글 확인 필요"를 남긴다(다시 시도가 원글부터 다시 본다).
                    val matches = matchesCommentTypeFilter(cleaner, postNo)
                    if (matches == null && stopsAfterFailure()) return
                    if (matches != true) {
                        // 남길 댓글로 확인됐으면 같은 작업에서 전에 원글을 못 읽어 단 못 지움·표시를 뗀다(두 번 세지 않게).
                        if (matches == false) { failureStreak = 0; clearFailure(deleteType, postNo) }
                        else recordUncheckedComment(cleaner, initialTask, postNo)
                        gallerySkipped++
                        deletionSpeedSkippedCount++
                        logSink.addLog("Service", "필터 불일치 - 건너뛰기 - postNo: $postNo")
                        cleaner.removeFirstPost()
                        if (!checkpointItemProgress(galleryDeleted, gallerySkipped, totalDeleted, force = matches == null)) return
                        updateGalleryItemProgress(completedGalleries, galleryDeleted, gallerySkipped, totalGalleries, postCount, galleryName)
                        updateGalleryProgressLog(galleryProgressMessage(galleryName, itemLabel, galleryDeleted, gallerySkipped, postCount))
                        updateCurrentGalleryEstimatedTimeLeft(galleryDeleted, gallerySkipped, postCount)
                        continue
                    }
                }

                logSink.addLog("Service", "글 삭제 시도 - postNo: $postNo (일반)")
                markCaptchaDeletionAttemptStarted()
                var deleteResult = cleaner.deletePost(
                    postNo,
                    deleteType,
                    solveCaptcha = false,
                    deleteQuestionPosts = deletesRestricted(cleaner, initialTask, postNo)
                )
                if (deleteResult is DeleteResult.Error && isCaptchaError(deleteResult.message)) {
                    val captchaResult = handleCaptcha(
                        cleaner,
                        postNo,
                        deleteType,
                        galleryName,
                        postCount,
                        deletesRestricted(cleaner, initialTask, postNo)
                    )
                    if (captchaResult == null) return
                    deleteResult = captchaResult.result
                    if (deleteResult is DeleteResult.Success) {
                        failureStreak = 0
                        clearFailure(deleteType, postNo)
                        currentGalleryCaptchaSolved++
                        galleryDeleted++
                        totalDeleted++
                        deletionSpeedDeletedCount++
                        if (!checkpointItemProgress(galleryDeleted, gallerySkipped, totalDeleted, force = true)) return
                        cleaner.removeFirstPost()
                        recordSuccessfulDeletionForCaptchaEstimate()
                        updateGalleryItemProgress(completedGalleries, galleryDeleted, gallerySkipped, totalGalleries, postCount, galleryName)
                        updateGalleryProgressLog(galleryProgressMessage(galleryName, itemLabel, galleryDeleted, gallerySkipped, postCount))
                        updateCurrentGalleryEstimatedTimeLeft(galleryDeleted, gallerySkipped, postCount)
                        delay(timing.captchaSettleDelayMillis)
                        continue
                    }
                }

                if (deleteResult is DeleteResult.Success) {
                    failureStreak = 0
                    clearFailure(deleteType, postNo)
                    galleryDeleted++
                    totalDeleted++
                    deletionSpeedDeletedCount++
                    if (!checkpointItemProgress(galleryDeleted, gallerySkipped, totalDeleted, force = true)) return
                    cleaner.removeFirstPost()
                    recordSuccessfulDeletionForCaptchaEstimate()
                    updateGalleryItemProgress(completedGalleries, galleryDeleted, gallerySkipped, totalGalleries, postCount, galleryName)
                    updateGalleryProgressLog(galleryProgressMessage(galleryName, itemLabel, galleryDeleted, gallerySkipped, postCount))
                    updateCurrentGalleryEstimatedTimeLeft(galleryDeleted, gallerySkipped, postCount)
                } else {
                    if (!isRequestFailure(deleteResult)) failureStreak = 0 else if (stopsAfterFailure()) return
                    val failureReason = when (deleteResult) {
                        DeleteResult.Failed, DeleteResult.Blocked -> "네트워크 오류"
                        is DeleteResult.Error -> "삭제 오류: ${deleteResult.message.take(100)}"
                        is DeleteResult.Excluded -> "삭제 확인 필요: ${deleteResult.message.take(100)}"
                        is DeleteResult.Success -> "알 수 없는 오류"
                    }
                    gallerySkipped++
                    deletionSpeedSkippedCount++
                    noteRestricted(cleaner, initialTask, postNo, deleteResult, galleryName)
                    recordFailure(initialTask, postNo, deleteResult)
                    logSink.addLog(
                        "Delete",
                        if (deleteResult is DeleteResult.Excluded) {
                            "$galleryName: $postNo 삭제 제외됨 ($failureReason)"
                        } else {
                            "$galleryName: $postNo 삭제 실패로 건너뜀 ($failureReason)"
                        }
                    )
                    captchaDeleteAttemptStartedAt = 0L
                    if (!checkpointItemProgress(galleryDeleted, gallerySkipped, totalDeleted, force = true)) return
                    cleaner.removeFirstPost()
                    updateGalleryItemProgress(completedGalleries, galleryDeleted, gallerySkipped, totalGalleries, postCount, galleryName)
                    updateGalleryProgressLog(galleryProgressMessage(galleryName, itemLabel, galleryDeleted, gallerySkipped, postCount))
                    updateCurrentGalleryEstimatedTimeLeft(galleryDeleted, gallerySkipped, postCount)
                }

                delay(timing.postRequestDelayMillis)
            }
            currentCoroutineContext().ensureActive()
            // 그사이 삭제로 답한 갤러리의 저장분을 지운다. 답이 늦으면 다음 갤러리 끝에서, 작업이 끝난 뒤면 이어 지우는 작업으로.
            val retried = retryAnsweredRestricted(cleaner, galleryName) ?: return
            if (retried.isNotEmpty()) {
                // 건너뛰었다가 지운 글은 제외에서 빼서 두 번 세지 않는다. 갤러리 수는 이 갤러리에서 건너뛴 글만 옮긴다.
                // 글 단계가 아니면 이 단계 수는 두고 글 수로 넘긴다(countingRestricted).
                if (initialTask.deleteType == "posting") {
                    val own = retried.count(galleryRestricted::contains)
                    galleryDeleted += own
                    gallerySkipped = (gallerySkipped - own).coerceAtLeast(0)
                    totalDeleted += retried.size
                    deletionSpeedSkippedCount = (deletionSpeedSkippedCount - retried.size).coerceAtLeast(0)
                }
                if (!updateTask(force = true) {
                        it.copy(currentGalleryDeleted = galleryDeleted, currentGallerySkipped = gallerySkipped, totalDeleted = totalDeleted)
                            .countingRestricted(retried.size)
                    }) return
            }

            completeGalleryLog(galleryName, itemLabel, galleryDeleted, gallerySkipped, postCount)
            completedGalleries++
            _progress.value = completedGalleries.toFloat() / totalGalleries.toFloat()
            _currentGallery.value = galleryName
            _deletedCount.value = completedGalleries
            _currentGalleryEstimatedTimeLeft.value = 0L
            if (!updateTask(force = true) {
                    it.copy(
                        currentGalleryIndex = index + 1,
                        completedGalleries = completedGalleries,
                        currentGalleryDeleted = 0,
                        currentGallerySkipped = 0,
                        currentGalleryCaptchaSolved = 0,
                        currentGalleryFailed = 0,
                        totalDeleted = totalDeleted,
                        queueGalleryIndex = -1,
                        queueSize = 0,
                        queueCursor = 0,
                        hasPersistedQueue = false,
                        collectionTotalPages = 0,
                        collectionNextPage = -1,
                        statusMessage = "$galleryName 처리 완료"
                    )
                }) return
            currentTask?.id?.let(deleteTaskStore::deleteQueue)
        }

        completeDeletion(initialTask, totalDeleted)
    }

    /** 끝난 작업에서 늦게 삭제로 답한 저장분만 지운다. 지울 때마다 남은 번호를 저장해 재개하면 이어서 지운다. */
    private suspend fun performRestrictedDeletion(cleaner: CleanerPort, initialTask: DeleteTaskProgress) {
        val galleryName = RESTRICTED_JOB_NAME
        val postNumbers = initialTask.restrictedPostNumbers
        _totalCount.value = 1
        _deletedCount.value = 0
        _currentGallery.value = galleryName
        startGalleryLog(galleryName, "글", total = postNumbers.size)
        var totalDeleted = initialTask.totalDeleted
        val result = deleteRestrictedPosts(cleaner, galleryName, postNumbers) { deletedSoFar, done ->
            _progress.value = done.toFloat() / postNumbers.size
            // 마지막 번호는 남겨 둔다. 비면 재개가 갤러리 목록 삭제로 들어간다(이미 지운 글은 성공으로 끝난다).
            updateTask(force = true) {
                it.copy(totalDeleted = totalDeleted + deletedSoFar, restrictedPostNumbers = postNumbers.drop(done).ifEmpty { postNumbers.takeLast(1) })
            }
        } ?: return
        totalDeleted += result.deleted.size
        completeGalleryLog(galleryName, "글", result.deleted.size, result.failed.size, total = postNumbers.size)
        _deletedCount.value = 1
        // 못 지운 글은 작업이 끝날 때 대기 목록으로 되돌려 다시 묻는다.
        completeDeletion(initialTask, totalDeleted, restrictedFailed = result.failed)
    }

    /**
     * 못 지운 번호만 다시 지운다. 조건은 처음에 이미 모두 통과한 글이라 다시 보지 않는다.
     * 단 "원글 확인 필요"(원글을 못 읽어 조건을 확인하지 못한 댓글, [DeleteFailures.postChecks])는 원글부터 다시 본다.
     * 지울 때마다 남은 번호를 저장해 재개하면 이어서 지운다. 또 못 지운 것은 다시 못 지움으로 남는다.
     */
    private suspend fun performRetryDeletion(cleaner: CleanerPort, initialTask: DeleteTaskProgress) {
        val type = initialTask.deleteType
        val galleryName = initialTask.galleryMap[RETRY_FAILED_GALLERY] ?: retryJobName(initialTask.deleteType)
        val itemLabel = if (type == "posting") "글" else "댓글"
        val numbers = initialTask.retryPostNumbers
        var deleted = initialTask.currentGalleryDeleted
        var skipped = initialTask.currentGallerySkipped
        var totalDeleted = initialTask.totalDeleted
        currentGalleryCaptchaSolved = initialTask.currentGalleryCaptchaSolved
        currentGalleryFailed = initialTask.currentGalleryFailed
        val total = deleted + skipped + numbers.size
        _totalCount.value = 1
        _deletedCount.value = 0
        _currentGallery.value = galleryName
        startGalleryLog(galleryName, itemLabel, total)
        for ((index, postNo) in numbers.withIndex()) {
            currentCoroutineContext().ensureActive()
            // "원글 확인 필요" 댓글은 원글부터 다시 읽는다: 내 글(지워진 글 포함)일 때만 지우고, 남의 글이면 남기고, 또 못 읽으면 못 지움.
            val checkUrl = initialTask.failures.postChecks[postNo]?.takeIf { type == "comment" }
            val writer = checkUrl?.let {
                delay(timing.postRequestDelayMillis)
                logSink.addLog("Service", "다시 시도 전 원글 작성자 확인 중 - postNo: $postNo")
                cleaner.getPostWriterUid(it)
            }
            // 글쓴이 코드가 빈 원글(유동 글)은 본 경로처럼 남의 글이다(로그인이 풀려 내 아이디가 빈 때와 같다고 보지 않게).
            if (checkUrl != null && (writer.isNullOrEmpty() || writer != cleaner.getUserId())) {
                if (writer == null) {
                    // 원글을 또 못 읽었다: 못 지움으로 두고 표시도 남긴다.
                    if (stopsAfterFailure()) return
                    recordFailure(initialTask, postNo, DeleteResult.Failed, postCheck = checkUrl)
                    logSink.addLog("Delete", "$galleryName: $postNo 원글을 또 못 읽어 못 지움")
                } else {
                    failureStreak = 0
                    clearFailure(type, postNo)
                    logSink.addLog("Delete", "$galleryName: $postNo 남의 글에 단 댓글이라 남김")
                }
                skipped++
                deletionSpeedSkippedCount++
            } else {
                markCaptchaDeletionAttemptStarted()
                // 원래 작업에서 그 갤러리를 삭제 제한 말머리 "삭제"로 답했으면 확인을 넣는다.
                val confirm = initialTask.deleteQuestionPosts ||
                    type == "posting" && restrictedPosts.allows(initialTask.failures.galleries[postNo])
                var result = cleaner.deletePost(postNo, type, solveCaptcha = false, deleteQuestionPosts = confirm)
                if (result is DeleteResult.Error && isCaptchaError(result.message)) {
                    result = handleCaptcha(cleaner, postNo, type, galleryName, total, confirm)?.result ?: return
                    if (result is DeleteResult.Success) currentGalleryCaptchaSolved++
                }
                if (result is DeleteResult.Success) {
                    failureStreak = 0
                    clearFailure(type, postNo)
                    deleted++
                    totalDeleted++
                    deletionSpeedDeletedCount++
                    recordSuccessfulDeletionForCaptchaEstimate()
                } else {
                    if (!isRequestFailure(result)) failureStreak = 0 else if (stopsAfterFailure()) return
                    skipped++
                    deletionSpeedSkippedCount++
                    captchaDeleteAttemptStartedAt = 0L
                    // 삭제 제한 말머리 글로 답이 와도 못 지움(거절)으로 남긴다. 조건으로 남긴 글이 아니다.
                    // 원글을 확인한 뒤 삭제만 실패했으면 다음 다시 시도도 원글부터 본다(표시를 그대로 둔다).
                    recordFailure(initialTask, postNo, result, restrictedFails = true, postCheck = checkUrl)
                    logSink.addLog("Delete", "$galleryName: $postNo 다시 시도했지만 못 지움")
                }
            }
            if (!updateTask(force = true) {
                    it.copy(
                        currentGalleryDeleted = deleted,
                        currentGallerySkipped = skipped,
                        currentGalleryCaptchaSolved = currentGalleryCaptchaSolved,
                        currentGalleryFailed = currentGalleryFailed,
                        totalDeleted = totalDeleted,
                        retryPostNumbers = numbers.drop(index + 1),
                        state = DeleteTaskState.RUNNING,
                        statusMessage = "$galleryName 처리 중"
                    )
                }) return
            _progress.value = (deleted + skipped).toFloat() / total.coerceAtLeast(1)
            updateGalleryProgressLog(galleryProgressMessage(galleryName, itemLabel, deleted, skipped, total))
            delay(timing.postRequestDelayMillis)
        }
        currentCoroutineContext().ensureActive()
        completeGalleryLog(galleryName, itemLabel, deleted, skipped, total)
        _deletedCount.value = 1
        completeDeletion(initialTask, totalDeleted)
    }

    /** 옵션이 켜졌거나 사용자가 이 글의 갤러리를 삭제로 답했으면 삭제 제한 말머리 확인을 넣는다. 답은 글에만 적용한다. */
    private fun deletesRestricted(cleaner: CleanerPort, task: DeleteTaskProgress, postNo: String): Boolean =
        task.deleteQuestionPosts || task.deleteType == "posting" &&
            restrictedPosts.allows(cleaner.getPostUrl(postNo)?.let(::gallogPostGalleryId))

    /** 건너뛴 삭제 제한 말머리 글을 저장해 사용자에게 묻는다. 갤러리를 알아야 하므로 removeFirstPost 전에 부른다. */
    private fun noteRestricted(cleaner: CleanerPort, task: DeleteTaskProgress, postNo: String, result: DeleteResult, galleryName: String) {
        if (result !is DeleteResult.Excluded || !result.restricted || task.deleteQuestionPosts) return
        val key = cleaner.getPostUrl(postNo)?.let(::gallogPostGalleryId) ?: return
        restrictedPosts.record(key, cleaner.getPostGalleryName(postNo) ?: galleryName.takeIf { it != "전체" } ?: key, postNo)
        galleryRestricted += postNo
    }

    /** 삭제로 답한 갤러리의 저장분을 지운다. 지운 번호(없으면 빈 목록), 중단되면 null. 못 지운 번호는 대기 목록으로 되돌린다. */
    private suspend fun retryAnsweredRestricted(cleaner: CleanerPort, galleryName: String): List<String>? {
        val retries = restrictedPosts.takeRetries()
        if (retries.isEmpty()) return emptyList()
        val result = deleteRestrictedPosts(cleaner, galleryName, retries) ?: return null
        restrictedPosts.putBack(result.failed)
        return result.deleted
    }

    private class RestrictedRetry(val deleted: List<String>, val failed: List<String>)

    /**
     * 삭제 제한 말머리 확인을 넣어 지운다. 지운 번호와 못 지운 번호, 중단되면 null. [afterEach]가 false면 중단한다.
     * 중단되면(캡챠·멈춤·취소) 못 지운 번호와 아직 보내지 않은 번호를 대기 목록으로 되돌린다.
     */
    private suspend fun deleteRestrictedPosts(
        cleaner: CleanerPort,
        galleryName: String,
        postNumbers: List<String>,
        afterEach: suspend (deleted: Int, done: Int) -> Boolean = { _, _ -> true }
    ): RestrictedRetry? {
        val deleted = mutableListOf<String>()
        val failed = mutableListOf<String>()
        var finished = false
        try {
            for (postNo in postNumbers) {
                currentCoroutineContext().ensureActive()
                markCaptchaDeletionAttemptStarted()
                var result = cleaner.deletePost(postNo, "posting", solveCaptcha = false, deleteQuestionPosts = true)
                if (result is DeleteResult.Error && isCaptchaError(result.message)) {
                    result = handleCaptcha(cleaner, postNo, "posting", galleryName, postNumbers.size, true)?.result ?: return null
                    // 이 경로는 진행 줄을 다시 쓰지 않아, 풀린 뒤에도 "2Captcha 해결 중 (n/3)"이 남지 않게 바꿔 둔다.
                    updateGalleryProgressLog("✅ 캡챠 해결 완료 - 삭제 재개")
                }
                if (result is DeleteResult.Success) {
                    deleted += postNo
                    deletionSpeedDeletedCount++
                    recordSuccessfulDeletionForCaptchaEstimate()
                } else {
                    failed += postNo
                    captchaDeleteAttemptStartedAt = 0L
                }
                logSink.addLog("Delete", "$galleryName: $postNo 삭제 제한 말머리 글 " +
                    if (result is DeleteResult.Success) "답에 따라 삭제" else "삭제 실패로 건너뜀")
                if (!afterEach(deleted.size, deleted.size + failed.size)) return null
                delay(timing.postRequestDelayMillis)
            }
            finished = true
            return RestrictedRetry(deleted, failed)
        } finally {
            if (!finished) restrictedPosts.putBack(failed + postNumbers.drop(deleted.size + failed.size))
        }
    }

    private suspend fun performNewestFirstDeletion(
        initialTask: DeleteTaskProgress,
        totalGalleries: Int,
        initialCompletedGalleries: Int,
        initialTotalDeleted: Int
    ) {
        val cleaner = cleaner ?: return
        var completedGalleries = initialCompletedGalleries
        var totalDeleted = initialTotalDeleted

        for (index in initialTask.currentGalleryIndex until initialTask.selectedGalleries.size) {
            currentCoroutineContext().ensureActive()
            galleryRestricted.clear()
            val gno = initialTask.selectedGalleries[index]
            val galleryName = initialTask.galleryMap[gno] ?: "갤러리 #${index + 1}"
            val savedTask = currentTask ?: return
            val itemLabel = if (initialTask.deleteType == "posting") "글" else "댓글"
            val resumingGallery = savedTask.currentGalleryIndex == index
            var galleryDeleted = if (resumingGallery) savedTask.currentGalleryDeleted else 0
            var gallerySkipped = if (resumingGallery) savedTask.currentGallerySkipped else 0
            var page = if (resumingGallery) savedTask.newestFirstPage.coerceAtLeast(1) else 1
            // Gson restores a newly added missing Int field as 0 for old checkpoints.
            // A resumable gallery necessarily had at least one item, so only positive totals are reusable.
            var galleryTotal = savedTask.newestFirstTotalCount.takeIf { resumingGallery && it > 0 }
            // 이 쪽에서 이미 끝낸 번호(이어하기면 저장분). 목록에 다시 보여도 또 지우거나 세지 않는다.
            val terminalPosts = (if (resumingGallery) savedTask.newestFirstDonePosts else emptyList()).toMutableSet()
            // 지나온 쪽까지 포함해 끝낸 번호(이번 실행 동안만). 되돌아가 다시 읽은 쪽의 남김·못 지움을 또 세지 않는다.
            val doneInGallery = terminalPosts.toMutableSet()
            // 지나온 앞 쪽 글이 다른 곳에서 빠지면 다음 쪽 글이 지나온 쪽으로 당겨진다.
            // 목록 전체 수가 이번에 지운 수보다 더 줄면 그만큼 되돌아가 다시 읽는다(갤러리당 몇 번까지만).
            var listTotal: Int? = null
            var deletedAtListRead = galleryDeleted
            var listPageSize = 0
            var listRereads = 0
            currentGalleryCaptchaSolved =
                if (resumingGallery) savedTask.currentGalleryCaptchaSolved else 0
            currentGalleryFailed = if (resumingGallery) savedTask.currentGalleryFailed else 0

            _currentGalleryEstimatedTimeLeft.value = if (galleryTotal == null) -1L else 0L
            _currentGallery.value = galleryName
            startGalleryLog(galleryName, itemLabel, total = galleryTotal)
            updateGalleryProgressLog(
                galleryProgressMessage(galleryName, itemLabel, galleryDeleted, gallerySkipped, total = galleryTotal)
            )
            if (!updateTask(force = true) {
                    it.copy(
                        currentGalleryIndex = index,
                        currentGalleryName = galleryName,
                        completedGalleries = completedGalleries,
                        currentGalleryDeleted = galleryDeleted,
                        currentGallerySkipped = gallerySkipped,
                        currentGalleryCaptchaSolved = currentGalleryCaptchaSolved,
                        totalDeleted = totalDeleted,
                        state = DeleteTaskState.RUNNING,
                        statusMessage = "$galleryName 최근 ${itemLabel}부터 삭제 중",
                        captchaRequired = false,
                        newestFirstPage = page,
                        newestFirstTotalCount = galleryTotal ?: -1,
                        newestFirstDonePosts = terminalPosts.toList()
                    )
                }) return
            galleryTotal?.takeIf { it > 0 }?.let { total ->
                updateGalleryItemProgress(completedGalleries, galleryDeleted, gallerySkipped, totalGalleries, total, galleryName)
            }

            var galleryFinished = false
            var stoppedForRecentDays = false
            while (!galleryFinished && currentCoroutineContext().isActive) {
                val task = currentTask ?: return
                val canRestoreQueue = DeleteQueueCheckpoint.canRestoreQueue(
                    hasPersistedQueue = task.hasPersistedQueue,
                    queueGalleryIndex = task.queueGalleryIndex,
                    currentGalleryIndex = index,
                    hasQueueFile = deleteTaskStore.hasQueue(task.id)
                )

                val batchSize: Int
                val batchStartDeleted: Int
                if (canRestoreQueue) {
                    val remainingQueue = deleteTaskStore.loadRemainingQueue(task.id, task.queueCursor)
                    val queueIsConsistent = remainingQueue != null &&
                            task.queueCursor in 0..task.queueSize &&
                            remainingQueue.size + task.queueCursor == task.queueSize
                    if (!queueIsConsistent) {
                        pauseCurrentTask(DeleteTaskState.INTERRUPTED, "$galleryName 저장 큐를 읽지 못했어요. 작업 기록을 확인해 주세요.")
                        _isDeleting.value = false
                        return
                    }
                    cleaner.importCollectedPosts(remainingQueue)
                    batchSize = task.queueSize
                    batchStartDeleted = task.newestFirstBatchStartDeleted
                    page = task.newestFirstPage.coerceAtLeast(1)
                } else {
                    cleaner.clearPostData()
                    if (!deleteTaskStore.deleteQueue(task.id)) {
                        pauseCurrentTask(DeleteTaskState.INTERRUPTED, "$galleryName 이전 삭제 큐를 정리하지 못했어요.")
                        _isDeleting.value = false
                        return
                    }
                    delay(timing.pageRequestDelayMillis)
                    val pageResult = cleaner.getPostList(gno, initialTask.deleteType, page)
                    val pagePosts = when (pageResult) {
                        is PostListResult.Success -> {
                            pageResult.requireRequestedGallery()
                            val listedTotal = pageResult.totalCount
                            if (listedTotal != null && pageResult.posts.isNotEmpty()) {
                                val shrunk = listTotal?.let { it - (galleryDeleted - deletedAtListRead) - listedTotal } ?: 0
                                listTotal = listedTotal
                                deletedAtListRead = galleryDeleted
                                listPageSize = maxOf(listPageSize, pageResult.posts.size)
                                val reread = pageToRereadAfterShrink(page, listPageSize, shrunk)
                                if (reread < page && listRereads < 5) {
                                    listRereads++
                                    page = reread
                                    if (!updateTask(force = true) { it.copy(newestFirstPage = page) }) return
                                    continue
                                }
                            }
                            // 최근 N일만이면 오래된 쪽은 읽지 않으므로 갤로그 전체 수는 진행률의 전체가 아니다(모름으로 둔다).
                            if (galleryTotal == null && pageResult.totalCount != null && !(minPostAgeDaysToDelete >= 0 && dateRecentOnly)) {
                                // On an old resumed task the DOM count excludes already deleted items,
                                // while skipped items are still present in the gallog list.
                                val discoveredTotal = pageResult.totalCount + galleryDeleted
                                galleryTotal = discoveredTotal
                                if (!updateTask(force = true) {
                                        it.copy(newestFirstTotalCount = discoveredTotal)
                                    }) return
                                updateGalleryProgressLog(
                                    galleryProgressMessage(
                                        galleryName,
                                        itemLabel,
                                        galleryDeleted,
                                        gallerySkipped,
                                        galleryTotal
                                    )
                                )
                                if (discoveredTotal > 0) {
                                    updateGalleryItemProgress(completedGalleries, galleryDeleted, gallerySkipped, totalGalleries, discoveredTotal, galleryName)
                                }
                            }
                            pageResult.posts
                        }
                        is PostListResult.Blocked, PostListResult.Failed -> {
                            pauseCurrentTask(
                                DeleteTaskState.NETWORK_ERROR,
                                "$galleryName ${page}페이지를 불러오지 못했어요. 이어서 하면 이 페이지부터 다시 시작해요."
                            )
                            _isDeleting.value = false
                            return
                        }
                    }
                    if (minPostAgeDaysToDelete >= 0 && dateRecentOnly &&
                        pageIsOlderThanRecentDays(pagePosts.map(cleaner::getPostAgeDays), minPostAgeDaysToDelete)
                    ) {
                        addLogMessage(recentDaysStopMessage(minPostAgeDaysToDelete, itemLabel))
                        stoppedForRecentDays = true
                        galleryFinished = true
                        continue
                    }
                    if (pagePosts.isEmpty()) {
                        galleryFinished = true
                        continue
                    }
                    // 이 쪽에서 사라진 번호는 더 기억하지 않는다(저장하는 기록이 쪽 크기를 넘지 않게).
                    terminalPosts.retainAll(pagePosts.toSet())

                    val unprocessedPosts = pagePosts.asReversed().filterNot { it in terminalPosts || it in doneInGallery }
                    if (unprocessedPosts.isEmpty()) {
                        delay(timing.pageRequestDelayMillis)
                        val totalPages = cleaner.getPageCount(gno, initialTask.deleteType)
                        if (totalPages <= 0) {
                            pauseCurrentTask(
                                DeleteTaskState.NETWORK_ERROR,
                                "$galleryName 페이지 수를 불러오지 못했어요. 이어서 하면 ${page}페이지부터 다시 시작해요."
                            )
                            _isDeleting.value = false
                            return
                        }
                        if (page >= totalPages) {
                            galleryFinished = true
                            continue
                        }
                        page++
                        terminalPosts.clear()
                        if (!updateTask(force = true) {
                                it.copy(
                                    newestFirstPage = page,
                                    newestFirstDonePosts = emptyList(),
                                    statusMessage = "$galleryName 다음 페이지 확인 중"
                                )
                            }) return
                        continue
                    }

                    val collectedBatch = cleaner.exportCollectedPosts(unprocessedPosts)
                    if (!deleteTaskStore.saveQueue(task.id, collectedBatch)) {
                        pauseCurrentTask(DeleteTaskState.INTERRUPTED, "$galleryName ${page}페이지 삭제 큐를 저장하지 못했어요.")
                        _isDeleting.value = false
                        return
                    }
                    batchSize = collectedBatch.size
                    batchStartDeleted = galleryDeleted
                    cleaner.importCollectedPosts(collectedBatch)
                    if (!updateTask(force = true) {
                            it.copy(
                                queueGalleryIndex = index,
                                queueSize = batchSize,
                                queueCursor = 0,
                                hasPersistedQueue = true,
                                newestFirstPage = page,
                                newestFirstBatchStartDeleted = batchStartDeleted,
                                newestFirstDonePosts = terminalPosts.toList(),
                                currentGalleryDeleted = galleryDeleted,
                                currentGallerySkipped = gallerySkipped,
                                statusMessage = "$galleryName ${page}페이지 삭제 중"
                            )
                        }) return
                }

                val result = processNewestFirstBatch(
                    cleaner = cleaner,
                    task = initialTask,
                    galleryName = galleryName,
                    batchSize = batchSize,
                    galleryDeleted = galleryDeleted,
                    gallerySkipped = gallerySkipped,
                    totalDeleted = totalDeleted,
                    terminalPosts = terminalPosts,
                    galleryTotal = galleryTotal,
                    completedGalleries = completedGalleries,
                    totalGalleries = totalGalleries
                ) ?: return
                galleryDeleted = result.galleryDeleted
                gallerySkipped = result.gallerySkipped
                totalDeleted = result.totalDeleted
                doneInGallery += terminalPosts
                currentCoroutineContext().ensureActive()

                val deletedInBatch = galleryDeleted > batchStartDeleted
                if (!deleteTaskStore.deleteQueue(task.id)) {
                    pauseCurrentTask(DeleteTaskState.INTERRUPTED, "$galleryName 처리한 삭제 큐를 정리하지 못했어요.")
                    _isDeleting.value = false
                    return
                }
                if (!deletedInBatch) {
                    page++
                    terminalPosts.clear()
                }
                if (!updateTask(force = true) {
                        it.copy(
                            queueSize = 0,
                            queueCursor = 0,
                            hasPersistedQueue = false,
                            newestFirstPage = page,
                            newestFirstBatchStartDeleted = galleryDeleted,
                            newestFirstDonePosts = terminalPosts.toList(),
                            currentGalleryDeleted = galleryDeleted,
                            currentGallerySkipped = gallerySkipped,
                            totalDeleted = totalDeleted,
                            statusMessage = "$galleryName ${page}페이지 확인 중"
                        )
                    }) return
            }
            currentCoroutineContext().ensureActive()
            // 그사이 삭제로 답한 갤러리의 저장분을 지운다. 답이 늦으면 다음 갤러리 끝에서, 작업이 끝난 뒤면 이어 지우는 작업으로.
            val retried = retryAnsweredRestricted(cleaner, galleryName) ?: return
            if (retried.isNotEmpty()) {
                // 건너뛰었다가 지운 글은 제외에서 빼서 두 번 세지 않는다. 갤러리 수는 이 갤러리에서 건너뛴 글만 옮긴다.
                // 글 단계가 아니면 이 단계 수는 두고 글 수로 넘긴다(countingRestricted).
                if (initialTask.deleteType == "posting") {
                    val own = retried.count(galleryRestricted::contains)
                    galleryDeleted += own
                    gallerySkipped = (gallerySkipped - own).coerceAtLeast(0)
                    totalDeleted += retried.size
                    deletionSpeedSkippedCount = (deletionSpeedSkippedCount - retried.size).coerceAtLeast(0)
                }
                if (!updateTask(force = true) {
                        it.copy(currentGalleryDeleted = galleryDeleted, currentGallerySkipped = gallerySkipped, totalDeleted = totalDeleted)
                            .countingRestricted(retried.size)
                    }) return
            }

            completeGalleryLog(
                galleryName,
                itemLabel,
                galleryDeleted,
                gallerySkipped,
                // 오래된 쪽을 읽지 않고 멈췄으면 갤로그 전체 수는 다 못 채우므로 본 것까지를 전체로 보인다.
                total = galleryTotal.takeUnless { stoppedForRecentDays }
            )
            completedGalleries++
            _progress.value = completedGalleries.toFloat() / totalGalleries.toFloat()
            _currentGallery.value = galleryName
            _deletedCount.value = completedGalleries
            if (!updateTask(force = true) {
                    it.copy(
                        currentGalleryIndex = index + 1,
                        completedGalleries = completedGalleries,
                        currentGalleryDeleted = 0,
                        currentGallerySkipped = 0,
                        currentGalleryCaptchaSolved = 0,
                        currentGalleryFailed = 0,
                        totalDeleted = totalDeleted,
                        queueGalleryIndex = -1,
                        queueSize = 0,
                        queueCursor = 0,
                        hasPersistedQueue = false,
                        newestFirstPage = 1,
                        newestFirstBatchStartDeleted = 0,
                        newestFirstTotalCount = -1,
                        newestFirstDonePosts = emptyList(),
                        statusMessage = "$galleryName 처리 완료"
                    )
                }) return
            currentTask?.id?.let(deleteTaskStore::deleteQueue)
        }

        completeDeletion(initialTask, totalDeleted)
    }

    private suspend fun processNewestFirstBatch(
        cleaner: CleanerPort,
        task: DeleteTaskProgress,
        galleryName: String,
        batchSize: Int,
        galleryDeleted: Int,
        gallerySkipped: Int,
        totalDeleted: Int,
        terminalPosts: MutableSet<String>,
        galleryTotal: Int?,
        completedGalleries: Int,
        totalGalleries: Int
    ): NewestFirstBatchResult? {
        var deleted = galleryDeleted
        var skipped = gallerySkipped
        var deletedTotal = totalDeleted
        val itemLabel = if (task.deleteType == "posting") "글" else "댓글"
        // 끝낸 번호도 같이 저장해 이어할 때 이 쪽의 남김·못 지움을 다시 세지 않는다.
        fun checkpoint(force: Boolean = false) = checkpointItemProgress(deleted, skipped, deletedTotal, force, terminalPosts)
        fun updateProgress() {
            updateGalleryProgressLog(
                galleryProgressMessage(galleryName, itemLabel, deleted, skipped, galleryTotal)
            )
            galleryTotal?.let { total ->
                updateCurrentGalleryEstimatedTimeLeft(deleted, skipped, total)
                if (total > 0) updateGalleryItemProgress(completedGalleries, deleted, skipped, totalGalleries, total, galleryName)
            }
        }

        while (cleaner.getPostListSize() > 0 && currentCoroutineContext().isActive) {
            val postNo = cleaner.getFirstPost() ?: break
            if (minPostAgeDaysToDelete >= 0) {
                val ageDays = cleaner.getPostAgeDays(postNo)
                if (!matchesDateCondition(ageDays, minPostAgeDaysToDelete, dateRecentOnly)) {
                    failureStreak = 0
                    skipped++
                    deletionSpeedSkippedCount++
                    terminalPosts += postNo
                    cleaner.removeFirstPost()
                    if (!checkpoint()) return null
                    updateProgress()
                    continue
                }
            }

            val regexFilterMismatch = keepsForRegex(cleaner, task, postNo)
            if (regexFilterMismatch) {
                failureStreak = 0
                skipped++
                deletionSpeedSkippedCount++
                terminalPosts += postNo
                cleaner.removeFirstPost()
                if (!checkpoint()) return null
                updateProgress()
                continue
            }

            if (task.deleteType == "posting" &&
                (minRecommendToKeep >= 0 || minCommentToKeep >= 0 || minViewToKeep >= 0)
            ) {
                // 글을 못 열었으면(null) 남기되 실패로 센다.
                val keep = keepsForCountConditions(cleaner, task, postNo)
                if (keep == null && stopsAfterFailure()) return null
                if (keep != false) {
                    if (keep == true) failureStreak = 0
                    skipped++
                    deletionSpeedSkippedCount++
                    terminalPosts += postNo
                    cleaner.removeFirstPost()
                    if (!checkpoint()) return null
                    updateProgress()
                    continue
                }
            }

            if (task.deleteType == "comment" && (myPostFilterEnabled || dcconOnlyFilterEnabled)) {
                // 원글을 못 읽었으면(null) 못 지움으로 세고 "원글 확인 필요"를 남긴다.
                val matches = matchesCommentTypeFilter(cleaner, postNo)
                if (matches == null && stopsAfterFailure()) return null
                if (matches != true) {
                    // 남길 댓글로 확인됐으면 같은 작업에서 전에 원글을 못 읽어 단 못 지움·표시를 뗀다(두 번 세지 않게).
                    if (matches == false) { failureStreak = 0; clearFailure(task.deleteType, postNo) }
                    else recordUncheckedComment(cleaner, task, postNo)
                    skipped++
                    deletionSpeedSkippedCount++
                    terminalPosts += postNo
                    cleaner.removeFirstPost()
                    if (!checkpoint(force = matches == null)) return null
                    updateProgress()
                    continue
                }
            }

            markCaptchaDeletionAttemptStarted()
            var deleteResult = cleaner.deletePost(
                postNo,
                task.deleteType,
                solveCaptcha = false,
                deleteQuestionPosts = deletesRestricted(cleaner, task, postNo)
            )
            if (deleteResult is DeleteResult.Error && isCaptchaError(deleteResult.message)) {
                val captchaResult = handleCaptcha(
                    cleaner,
                    postNo,
                    task.deleteType,
                    galleryName,
                    batchSize,
                    deletesRestricted(cleaner, task, postNo)
                )
                    ?: return null
                deleteResult = captchaResult.result
                if (deleteResult is DeleteResult.Success) {
                    failureStreak = 0
                    clearFailure(task.deleteType, postNo)
                    terminalPosts += postNo
                    currentGalleryCaptchaSolved++
                    deleted++
                    deletedTotal++
                    deletionSpeedDeletedCount++
                    if (!checkpoint(force = true)) return null
                    cleaner.removeFirstPost()
                    recordSuccessfulDeletionForCaptchaEstimate()
                    updateProgress()
                    delay(timing.captchaSettleDelayMillis)
                    continue
                }
            }

            if (deleteResult is DeleteResult.Success) {
                failureStreak = 0
                clearFailure(task.deleteType, postNo)
                // 지웠다는 답 뒤에도 목록에 남아 보이는 글을 또 지우지 않게.
                terminalPosts += postNo
                deleted++
                deletedTotal++
                deletionSpeedDeletedCount++
                if (!checkpoint(force = true)) return null
                cleaner.removeFirstPost()
                recordSuccessfulDeletionForCaptchaEstimate()
                updateProgress()
            } else {
                if (!isRequestFailure(deleteResult)) failureStreak = 0 else if (stopsAfterFailure()) return null
                skipped++
                deletionSpeedSkippedCount++
                terminalPosts += postNo
                noteRestricted(cleaner, task, postNo, deleteResult, galleryName)
                recordFailure(task, postNo, deleteResult)
                logSink.addLog(
                    "Delete",
                    if (deleteResult is DeleteResult.Excluded) {
                        "$galleryName: $postNo 삭제 제외됨 (삭제 확인 필요: ${deleteResult.message.take(100)})"
                    } else {
                        "$galleryName: $postNo 삭제 실패로 건너뜀"
                    }
                )
                captchaDeleteAttemptStartedAt = 0L
                if (!checkpoint(force = true)) return null
                cleaner.removeFirstPost()
                updateProgress()
            }
            delay(timing.postRequestDelayMillis)
        }
        currentCoroutineContext().ensureActive()
        return NewestFirstBatchResult(deleted, skipped, deletedTotal)
    }

    /** 작업 마무리. 이어서 할 단계가 있으면 같은 코루틴에서 바로 넘어가 삭제 중 상태(포그라운드 서비스)가 끊기지 않게 한다. */
    private suspend fun completeDeletion(
        initialTask: DeleteTaskProgress,
        phaseDeleted: Int,
        restrictedFailed: List<String> = emptyList()
    ) {
        val cleaner = cleaner ?: return
        // 작업 기록을 지우기 전에(캡챠로 멈춰도 이어 할 수 있게) 삭제로 답한 저장분을 남김없이 지운다.
        // 못 지운 번호는 다 돈 뒤에 되돌려(같은 번호를 거듭 지우지 않게) 끝날 때 다시 묻는다.
        val failed = restrictedFailed.toMutableList()
        var retried = 0
        try {
            while (true) {
                val retries = restrictedPosts.takeRetries()
                if (retries.isEmpty()) break
                val result = deleteRestrictedPosts(cleaner, "삭제 제한 말머리 글", retries) ?: return
                retried += result.deleted.size
                failed += result.failed
            }
        } finally {
            restrictedPosts.putBack(failed)
        }
        val totalDeleted = phaseDeleted + if (initialTask.deleteType == "posting") retried else 0
        if (retried > 0 && !updateTask(force = true) { it.copy(totalDeleted = totalDeleted).countingRestricted(retried) }) return
        val completedTask = currentTask
        // 글 단계가 아닐 때 지운 저장분은 기록의 앞 단계 글 수에 더해 두었다.
        val carried = completedTask ?: initialTask
        val deletedPosts = carried.carriedDeletedPosts + if (initialTask.deleteType == "posting") totalDeleted else 0
        val deletedComments = carried.carriedDeletedComments + if (initialTask.deleteType == "comment") totalDeleted else 0
        val followUp = completedTask?.followUp
        if (followUp != null) {
            val job = currentCoroutineContext()[Job]
            currentCoroutineContext().ensureActive()
            val now = System.currentTimeMillis()
            // 중단(기록 삭제)·일시정지·키 변경(updateTask)과 엇갈리면 멈춘 작업의 다음 단계가 남거나 끝난 기록이 되살아나서,
            // 같은 잠금 안에서 최신 기록을 확인하고 저장·교체한다.
            val next = synchronized(this) {
                val latest = currentTask
                // 사용자가 멈췄으면 그대로 끝내고, 일시정지됐으면 첫 단계 기록이 남아 이어하기 때 바로 다음 단계로 넘어간다.
                if (latest == null || latest.id != completedTask.id || latest.state != DeleteTaskState.RUNNING) return
                val next = followUp.copy(
                    loginId = latest.loginId,
                    twoCaptchaApiKey = latest.twoCaptchaApiKey,
                    recordGuestbookLog = latest.recordGuestbookLog,
                    carriedDeletedPosts = deletedPosts,
                    carriedDeletedComments = deletedComments,
                    carriedKept = latest.carriedKept + latest.itemCounts().kept,
                    failures = latest.failures,
                    state = DeleteTaskState.RUNNING,
                    statusMessage = "",
                    captchaRequired = false,
                    createdAt = now,
                    updatedAt = now
                )
                // 다음 단계를 먼저 저장하고 끝난 기록을 지워야 중간에 꺼져도 이어서 할 작업이 남는다.
                if (!deleteTaskStore.save(next)) {
                    handleTaskPersistenceFailure("다음 단계 삭제 작업을 저장하지 못했어요.")
                    return
                }
                if (!deleteTaskStore.remove(latest.id)) {
                    handleTaskPersistenceFailure("완료된 삭제 작업 기록을 정리하지 못했어요.")
                    return
                }
                currentTask = next
                // 다음 단계도 같은 작업이라 답·저장분을 이어 쓴다(다음 단계를 멈췄다 재개해도 지우지 않게).
                restrictedPosts.claim(next.id, keep = true)
                // 키 등록과 엇갈려 옛 키로 되돌리지 않게 같은 잠금 안에서 적용한다.
                applyTaskSettings(next)
                operationsSinceCheckpoint = 0
                lastCheckpointAt = now
                next
            }
            // 멈춤 요청이 이미 삭제 중 표시를 껐으면 다시 켜지 않는다. 켜면 작업 없이 삭제 중으로 남는다.
            synchronized(deleteJobLock) {
                if (job?.isActive != true) return
                resetDeletionState(keepLog = true)
            }
            cleaner.clearPostData()
            _currentDeleteType.value = next.deleteType
            _itemCounts.value = next.itemCounts()
            _isTwoCaptchaConfigured.value = cleaner.has2CaptchaKey()
            addLogMessage(
                "✅ ${phaseLabel(initialTask.deleteType)} 삭제를 마쳤어요 (${totalDeleted}개) · " +
                    "이어서 ${phaseLabel(next.deleteType)} 삭제를 시작해요"
            )
            performDeletion(next)
            return
        }
        // 키 등록(useTwoCaptchaKey)이 사이에 끼어 끝난 기록을 다시 저장하지 않게 같은 잠금 안에서 지운다.
        val removed = synchronized(this) {
            (completedTask == null || deleteTaskStore.remove(completedTask.id)).also { if (it) currentTask = null }
        }
        if (!removed) {
            handleTaskPersistenceFailure("완료된 삭제 작업 기록을 정리하지 못했어요.")
            return
        }
        cleaner.clearPostData()
        if (initialTask.recordGuestbookLog) {
            updateDeleteProgressStatus("📝 방명록 가동 기록 작성 중")
            val logged = try {
                cleaner.recordCleanerRunGuestbookLog(
                    deletedPosts,
                    deletedComments,
                    onProgress = { message ->
                        if (message.isGuestbookProblemLog()) addLogMessage(message)
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                addLogMessage("⚠️ 방명록 가동 기록 작성 실패: ${e.message ?: "알 수 없는 오류"}")
                false
            }
            if (logged) {
                updateDeleteProgressStatus("✅ 방명록 가동 기록 작성 완료", finished = true)
            } else {
                updateDeleteProgressStatus("⚠️ 방명록 가동 기록 작성 실패", finished = true)
            }
        }
        val failures = carried.failures
        val resultCounts = com.dccleaner.app.model.DeleteItemCounts(
            deleted = deletedPosts + deletedComments,
            skipped = carried.carriedKept + carried.itemCounts().kept + failures.total,
            failed = failures.total
        )
        _runResult.value = DeleteRunResult(loginId = carried.loginId, counts = resultCounts, failures = failures)
        // 함께 지우기면 단계 순서대로 종류별 수. 앞 단계가 0개를 지웠으면 이어진 작업인지 알 수 없어 합계로 보인다.
        val summary = deleteDoneBody(resultCounts, byKind = when {
            carried.carriedDeletedPosts + carried.carriedDeletedComments == 0 -> null
            initialTask.deleteType == "posting" -> listOf("댓글" to deletedComments, "글" to deletedPosts)
            else -> listOf("글" to deletedPosts, "댓글" to deletedComments)
        })
        _isCompleted.value = true
        _currentGalleryEstimatedTimeLeft.value = 0L
        speedUpdateJob?.cancel()
        _currentDeletionSpeedPerHour.value = 0
        notifier.notify(DELETE_DONE_TITLE, summary)
        _isDeleting.value = false
        // 마지막 정리 뒤(방명록 기록 중)에 삭제로 답한 갤러리는 다시 물어 화면이 저장분만 지우는 작업으로 넘긴다.
        restrictedPosts.reopenUndone()
        addLogMessage("🎉 모든 작업 완료! $summary")
    }

    /** 다시 지운 저장분 [count]개를 센다. 글 단계면 건너뜀에서 빼고, 아니면 글 수로 넘겨 이 단계(댓글) 수에 섞지 않는다. */
    private fun DeleteTaskProgress.countingRestricted(count: Int): DeleteTaskProgress =
        if (deleteType == "posting") copy(totalSkipped = (totalSkipped - count).coerceAtLeast(0))
        else copy(carriedDeletedPosts = carriedDeletedPosts + count, carriedKept = (carriedKept - count).coerceAtLeast(0))

    private fun phaseLabel(deleteType: String): String = if (deleteType == "posting") "게시글" else "댓글"

    private data class NewestFirstBatchResult(
        val galleryDeleted: Int,
        val gallerySkipped: Int,
        val totalDeleted: Int
    )

    /**
     * 추천·댓글·조회 기준으로 남길 글이면 true, 지울 글이면 false. 글을 못 열었으면 null(남기되 실패로 센다).
     * 기준 값이 없으면 남긴다(지우지 않는 쪽).
     * 지난번에 남기며 기억한 값이 지금 기준을 넘으면 글을 열지 않는다([keptByMemory]). 요청 간격은 그대로다.
     */
    private suspend fun keepsForCountConditions(cleaner: CleanerPort, task: DeleteTaskProgress, postNo: String): Boolean? {
        val owner = cleaner.getUserId()
        if (keptByMemory(KeptPosts.counts(owner, postNo), minRecommendToKeep, minCommentToKeep, minViewToKeep)) {
            logSink.addLog("Service", "지난번에 조건으로 남긴 글 - 확인 없이 남김 - postNo: $postNo")
            return true
        }
        val postUrl = cleaner.getPostUrl(postNo) ?: return true
        delay(timing.postRequestDelayMillis)
        logSink.addLog("Service", "글 상세 정보 확인 중 - postNo: $postNo")
        val details = cleaner.getPostDetails(postUrl) ?: return null
        if (!details.hasCountsRequiredBy(task.recommendFilterEnabled, task.commentFilterEnabled, task.viewFilterEnabled)) return true
        val keep = keepsForCounts(details.recommendCount, details.commentCount, details.viewCount, minRecommendToKeep, minCommentToKeep, minViewToKeep)
        if (keep) KeptPosts.rememberCounts(owner, postNo,
            KeptCounts(details.recommendCount ?: -1, details.commentCount ?: -1, details.viewCount ?: -1))
        return keep
    }

    /** 지울 댓글이면 true, 남길 댓글이면 false, 원글을 못 읽었으면(요청 실패) null. */
    private suspend fun matchesCommentTypeFilter(
        cleaner: CleanerPort,
        postNo: String
    ): Boolean? {
        if (dcconOnlyFilterEnabled && cleaner.isPostDccon(postNo)) return true
        if (myPostFilterEnabled) {
            val postUrl = cleaner.getPostUrl(postNo)
            if (postUrl != null) {
                val owner = cleaner.getUserId()
                // 글쓴이는 바뀌지 않으니 남의 글로 확인한 글은 다시 열지 않는다.
                if (KeptPosts.isOthersPost(owner, postUrl)) return false
                delay(timing.postRequestDelayMillis)
                logSink.addLog("Service", "글 작성자 UID 확인 중 - postNo: $postNo")
                val writerUid = cleaner.getPostWriterUid(postUrl) ?: return null
                // 글쓴이 코드가 빈 글(유동 글 등)은 남의 글이다.
                if (writerUid.isEmpty()) return false
                if (writerUid != owner) KeptPosts.rememberOthersPost(owner, postUrl)
                return writerUid == owner
            }
        }
        return false
    }

    /** 못 지운 글을 이유와 함께 적는다(조건으로 남긴 삭제 제한 말머리 글은 빼고). 같은 번호는 한 번만(다시 처리했으면 이번 이유로). */
    private fun recordFailure(
        task: DeleteTaskProgress, postNo: String, result: DeleteResult, restrictedFails: Boolean = false, postCheck: String? = null
    ) {
        clearFailure(task.deleteType, postNo)
        val reason = failReasonOf(result) ?: (if (restrictedFails) FailReason.REFUSED else return)
        val gallery = if (task.deleteType == "posting") cleaner?.getPostUrl(postNo)?.let(::gallogPostGalleryId) else null
        // 갤러리 줄의 건너뜀도 이번에 다시 늘었으니 못 지움도 같이 센다(목록을 다시 받으면 둘 다 0부터).
        currentGalleryFailed++
        updateTask { it.copy(failures = it.failures.adding(task.deleteType, postNo, reason, task.deleteQuestionPosts, gallery, postCheck)) }
    }

    /**
     * "내 글에 단 댓글만"에서 원글을 못 읽은 댓글을 못 지움으로 세고 원글 주소를 남긴다. 주소를 모르면 남김으로 둔다
     * (원글 확인 없이 번호만으로 다시 지우지 않게, 표시 없는 못 지움을 만들지 않는다).
     */
    private suspend fun recordUncheckedComment(cleaner: CleanerPort, task: DeleteTaskProgress, postNo: String) {
        val postUrl = cleaner.getPostUrl(postNo) ?: return
        logSink.addLog("Service", "원글을 못 읽어 못 지움(원글 확인 필요) - postNo: $postNo")
        recordFailure(task, postNo, DeleteResult.Failed, postCheck = postUrl)
    }

    /**
     * 같은 작업에서 다시 처리한 번호(멈췄다 목록을 다시 받았거나 최근 글부터 지우며 다시 본 글)의 예전 못 지움을 뺀다.
     * 예전 못 지움은 전체 건너뜀에도 들어 있어 같이 빼서 두 번 세지 않는다. 지웠으면 못 지움에서 사라진다.
     */
    private fun clearFailure(type: String, postNo: String) {
        val failures = currentTask?.failures ?: return
        if (failures.numbersOf(type).contains(postNo)) {
            updateTask { it.copy(failures = it.failures.removing(type, postNo), totalSkipped = (it.totalSkipped - 1).coerceAtLeast(0)) }
        } else if (type == "comment" && postNo in failures.postChecks) {
            // 다시 시도 작업은 못 지움 목록 없이 원글 확인 표시만 넘겨받는다. 처리했으면 표시를 뗀다(또 못 읽으면 recordFailure가 다시 단다).
            updateTask { it.copy(failures = it.failures.copy(postChecks = it.failures.postChecks - postNo)) }
        }
    }

    private fun DeleteFailures.removing(type: String, postNo: String): DeleteFailures {
        val key = "$type:$postNo"
        val reason = reasons[key]
        return copy(
            postNumbers = if (type == "posting") postNumbers - postNo else postNumbers,
            commentNumbers = if (type == "posting") commentNumbers else commentNumbers - postNo,
            network = network - if (reason == FailReason.NETWORK.name) 1 else 0,
            refused = refused - if (reason == FailReason.REFUSED.name) 1 else 0,
            captcha = captcha - if (reason == FailReason.CAPTCHA.name) 1 else 0,
            reasons = reasons - key,
            postChecks = if (type == "comment") postChecks - postNo else postChecks
        )
    }

    private fun DeleteFailures.adding(type: String, postNo: String, reason: FailReason, confirm: Boolean, gallery: String?,
        postCheck: String? = null) = copy(
        postNumbers = if (type == "posting") postNumbers + postNo else postNumbers,
        commentNumbers = if (type == "posting") commentNumbers else commentNumbers + postNo,
        network = network + if (reason == FailReason.NETWORK) 1 else 0,
        refused = refused + if (reason == FailReason.REFUSED) 1 else 0,
        captcha = captcha + if (reason == FailReason.CAPTCHA) 1 else 0,
        confirmRestricted = confirmRestricted || (type == "posting" && confirm),
        reasons = reasons + ("$type:$postNo" to reason.name),
        galleries = if (gallery != null) galleries + (postNo to gallery) else galleries,
        postChecks = if (postCheck != null) postChecks + (postNo to postCheck) else postChecks
    )

    /**
     * 정규식 조건 때문에 남길지. 내용을 모르거나(빈 글자)·시간 초과·쓸 수 없는 정규식(예전 저장분)은
     * "맞지 않는 것만 지우기"여도 남긴다(지우지 않는 쪽).
     */
    private suspend fun keepsForRegex(cleaner: CleanerPort, task: DeleteTaskProgress, postNo: String): Boolean {
        val (regexText, negate) = when {
            task.deleteType == "posting" && task.postContentFilterEnabled -> postContentRegex to postContentRegexNegate
            task.deleteType == "comment" && task.commentContentFilterEnabled -> commentRegexFilter to commentContentRegexNegate
            else -> return false
        }
        val pattern = compiledRegexes.computeIfAbsent(regexText) { Optional.ofNullable(compileDeletionRegex(it)) }.orElse(null)
            ?: return true
        var timedOut = false
        val selected = pattern.selectsForDeletion(cleaner.getPostText(postNo), negate, mayBeCut = task.deleteType == "comment") { timedOut = true }
        if (timedOut) logSink.addLog("Service", "정규식 판정 시간 초과 - 남김 - postNo: $postNo")
        return !selected
    }

    private suspend fun handleCaptcha(
        cleaner: CleanerPort,
        postNo: String,
        deleteType: String,
        galleryName: String,
        postCount: Int,
        deleteQuestionPosts: Boolean,
        useTwoCaptcha: Boolean = true
    ): CaptchaDeleteResult? {
        var captchaSolved = false
        val maxRetries = if (useTwoCaptcha && _isTwoCaptchaConfigured.value) 3 else 0
        var retryCount = 0
        var deleteResult: DeleteResult = DeleteResult.Error("captcha required")

        while (retryCount < maxRetries && !captchaSolved) {
            retryCount++
            updateDeleteProgressStatus("2Captcha 캡챠 해결 중 ($retryCount/$maxRetries)")
            deleteResult = cleaner.deletePost(
                postNo,
                deleteType,
                solveCaptcha = true,
                deleteQuestionPosts = deleteQuestionPosts
            )
            if (deleteResult is DeleteResult.Success) {
                captchaSolved = true
            } else if (deleteResult is DeleteResult.Error) {
                // 캡챠가 아닌 거절(권한 없음·로그인 풀림)은 다시 풀어도 같다. 평소 실패 처리(못 지움·연속 실패 멈춤)로 넘긴다.
                if (!isCaptchaError(deleteResult.message)) return CaptchaDeleteResult(result = deleteResult, solvedManually = false)
                if (retryCount < maxRetries) {
                    updateDeleteProgressStatus("⚠️ 2captcha 실패 - 재시도 중... ($retryCount/$maxRetries)")
                    delay(timing.captchaRetryDelayMillis)
                }
            } else {
                break
            }
        }

        if (!captchaSolved && deleteResult is DeleteResult.Error) {
            val keyAtPrompt = twoCaptchaKeyGeneration
            // 이번에 2Captcha로 풀어 봤을 때만 "3번 실패"라고 한다(직접 풀기로 다시 묻는 경우는 아님).
            if (retryCount > 0) {
                updateDeleteProgressStatus("⚠️ 2captcha 3번 실패 - 수동 해결 필요")
            } else {
                updateDeleteProgressStatus("⚠️ 캡챠 감지됨 - 수동 해결 필요")
            }
            // 돌아옴은 캡챠를 알리기 전부터 센다(알리고 저장하는 사이 돌아와도 놓치지 않게).
            var seenReturns = ScreenInView.returns.get()
            _captchaFlag.value = true
            _captchaEpisode.value = maxOf(System.currentTimeMillis(), _captchaEpisode.value + 1)
            _showCaptchaDialog.value = true
            _nextCaptchaEstimatedTimeLeft.value = 0L
            if (!pauseCurrentTask(
                    DeleteTaskState.CAPTCHA_REQUIRED,
                    CAPTCHA_NOTICE_BODY,
                    captchaRequired = true,
                    notify = false
                )
            ) return null
            notifier.notify(CAPTCHA_NOTICE_TITLE, CAPTCHA_NOTICE_BODY)
            // 캡챠 창이 떠 있는 동안 같은 대상을 가끔 다시 지워 본다(갤로그에서 풀었으면 캡챠 없이 지워진다).
            // 간격은 captchaRecheckDue: 앱으로 돌아온 순간 · 보는 중 10초 · 뒤에 있으면 30초 · 30분 뒤엔 돌아올 때만.
            val shownAt = System.currentTimeMillis()
            var lastTryAt = shownAt
            synchronized(methodSpeedCaptchaWait) { methodSpeedCaptchaWait.start(shownAt) }
            try {
                while (_captchaFlag.value && currentCoroutineContext().isActive) {
                    delay(timing.captchaPollDelayMillis)
                    val foreground = ScreenInView.foreground
                    val now = System.currentTimeMillis()
                    val returns = ScreenInView.returns.get()
                    val due = captchaRecheckDue(now - shownAt, now - lastTryAt, foreground, justReturned = returns != seenReturns)
                    seenReturns = returns
                    if (!due || !_captchaFlag.value) continue
                    // 한 번만 시도한다(평소 삭제의 실패 뒤 10초 재시도를 하면 뒤에 있을 때도 10초마다 요청이 나간다).
                    // 간격은 시도가 끝난 때부터 잰다.
                    val retry = try {
                        cleaner.deletePostOnce(postNo, deleteType, deleteQuestionPosts = deleteQuestionPosts)
                    } finally { lastTryAt = System.currentTimeMillis() }
                    // 캡챠가 풀렸다고 확실히 알 때만 이어 간다: 지워졌거나, 디시가 이 대상에 확정 답(삭제 확인·실패 응답)을 줬을 때.
                    // 네트워크 끊김·로그인 만료·빈 응답은 같은 대상을 다음 확인 때 다시 해 본다(못 지움으로 넘기지 않는다).
                    // 그사이 사용자가 닫았으면 아래 닫고 재개 길이 같은 대상을 다시 지운다.
                    if (!captchaRecheckSettled(retry)) continue
                    // 그사이 사용자가 닫았거나 키를 넣어 이미 재개했어도 이번 결과가 같은 대상의 결과라 그대로 쓴다.
                    if (_captchaFlag.value) {
                        _captchaFlag.value = false
                        _showCaptchaDialog.value = false
                        resetCaptchaEstimateCycle()
                        cleaner.resetCaptchaState()
                        if (!updateTask(force = true) {
                                it.copy(state = DeleteTaskState.RUNNING, statusMessage = "캡챠 해결 완료, 삭제 재개 중", captchaRequired = false)
                            }) return null
                        updateDeleteProgressStatus("✅ 캡챠가 풀려 이어서 지워요")
                    }
                    return CaptchaDeleteResult(result = retry, solvedManually = true)
                }
            } finally {
                synchronized(methodSpeedCaptchaWait) { methodSpeedCaptchaWait.end(System.currentTimeMillis()) }
            }
            if (currentCoroutineContext().isActive && !_captchaFlag.value) {
                val solveWithUpdatedKey = _isTwoCaptchaConfigured.value && twoCaptchaKeyGeneration != keyAtPrompt
                delay(timing.captchaSettleDelayMillis)
                if (!updateTask(force = true) {
                        it.copy(
                            state = DeleteTaskState.RUNNING,
                            statusMessage = "캡챠 해결 완료, 삭제 재개 중",
                            captchaRequired = false
                        )
                    }) return null
                // 기다리는 동안 키를 등록했으면 처음 캡챠처럼 여러 번 시도하고, 그래도 안 되면 다시 직접 풀게 한다.
                if (solveWithUpdatedKey) return handleCaptcha(cleaner, postNo, deleteType, galleryName, postCount, deleteQuestionPosts)
                val result = cleaner.deletePost(postNo, deleteType, solveCaptcha = false, deleteQuestionPosts = deleteQuestionPosts)
                // 캡챠를 풀지 않고 재개했으면 이 글을 못 지운 것으로 넘기지 않고 캡챠 창을 다시 띄운다(같은 키로 2Captcha를 또 쓰지 않는다).
                if (result is DeleteResult.Error && isCaptchaError(result.message)) {
                    return handleCaptcha(cleaner, postNo, deleteType, galleryName, postCount, deleteQuestionPosts, useTwoCaptcha = false)
                }
                return CaptchaDeleteResult(result = result, solvedManually = true)
            }
            return null
        }
        return CaptchaDeleteResult(result = deleteResult, solvedManually = false)
    }

    private fun updateGalleryItemProgress(
        completedGalleries: Int,
        galleryDeleted: Int,
        gallerySkipped: Int,
        totalGalleries: Int,
        postCount: Int,
        galleryName: String
    ) {
        val galleryProgress = ((galleryDeleted + gallerySkipped).toFloat() / postCount).coerceIn(0f, 1f)
        _progress.value = (completedGalleries + galleryProgress) / totalGalleries
        _currentGallery.value = galleryName
        _deletedCount.value = completedGalleries
    }
}

/** 삭제·확인 요청이 연달아 이만큼 실패하면 멈춘다(로그인 풀림·차단·연결 끊김에 남은 것을 모두 못 지움으로 넘기지 않게). */
/** 초고속으로 바꾸려고 멈춘 일반 삭제의 이어하기 카드 문구. 초고속 시작을 취소했을 때만 카드로 보인다. */
internal const val HAND_OFF_PAUSE_MESSAGE = "초고속 삭제로 바꾸려고 멈췄어요"
internal const val FAILURE_STREAK_LIMIT = 3
internal const val FAILURE_STREAK_PAUSE_MESSAGE = "연결이 끊겼거나 로그인이 풀려서 멈췄어요. 이어서 하면 여기서부터 다시 지워요."

/** 캡챠 대기 중 다시 지워 보는 간격: 앱을 보는 중. */
internal const val CAPTCHA_RECHECK_FOREGROUND_MILLIS = 10_000L
/** 앱이 뒤에 있을 때. */
internal const val CAPTCHA_RECHECK_BACKGROUND_MILLIS = 30_000L
/** 캡챠가 뜬 뒤 이만큼 지나면 주기 확인을 멈추고 앱으로 돌아올 때만 확인한다. */
internal const val CAPTCHA_RECHECK_STOP_MILLIS = 30 * 60_000L

/** 캡챠 대기 중 다음 확인까지의 간격. 캡챠가 뜬 지 [CAPTCHA_RECHECK_STOP_MILLIS]가 지났으면 null(주기 확인 멈춤). */
internal fun captchaRecheckInterval(sinceShownMillis: Long, foreground: Boolean): Long? = when {
    sinceShownMillis >= CAPTCHA_RECHECK_STOP_MILLIS -> null
    foreground -> CAPTCHA_RECHECK_FOREGROUND_MILLIS
    else -> CAPTCHA_RECHECK_BACKGROUND_MILLIS
}

/**
 * 캡챠 대기 중 자동으로 다시 지워 본 결과로 캡챠 창을 닫고 평소 흐름으로 넘길지. 캡챠가 아니라 디시가 이 대상 자체에 확정 답을 줬으면
 * 닫는다: 지워짐, 삭제 확인을 물음(글·댓글), 실패 응답(`result: fail`, 평소처럼 못 지움으로 넘긴다).
 * 네트워크 끊김·빈 응답·캡챠·로그인이 풀린 실패 응답은 계속 기다린다.
 */
internal fun captchaRecheckSettled(result: DeleteResult): Boolean = when (result) {
    is DeleteResult.Success -> true
    is DeleteResult.Excluded -> result.restricted || result.confirm
    is DeleteResult.Error -> dcFailMessage(result)?.let { !it.contains("로그인") } == true
    else -> false
}

/** 디시 실패 응답(`{"result":"fail","msg":…}`)이면 그 msg(없으면 빈 글자), 아니면 null. 캡챠 응답은 [Cleaner]가 따로 알린다. */
internal fun dcFailMessage(result: DeleteResult.Error): String? {
    val json = runCatching { Json.parseToJsonElement(result.message).jsonObject }.getOrNull() ?: return null
    if ((json["result"] as? JsonPrimitive)?.contentOrNull != "fail") return null
    val msg = (json["msg"] as? JsonPrimitive)?.contentOrNull.orEmpty()
    return msg.takeIf { !it.contains("captcha", ignoreCase = true) }
}

/** 지금 같은 대상을 다시 지워 볼지. 앱으로 막 돌아왔으면 늘, 아니면 마지막 시도 뒤 [captchaRecheckInterval]이 지났을 때. */
internal fun captchaRecheckDue(sinceShownMillis: Long, sinceLastTryMillis: Long, foreground: Boolean, justReturned: Boolean): Boolean =
    justReturned || captchaRecheckInterval(sinceShownMillis, foreground)?.let { sinceLastTryMillis >= it } == true

private data class CaptchaDeleteResult(
    val result: DeleteResult,
    val solvedManually: Boolean
)

private fun String.isGuestbookProblemLog(): Boolean =
    startsWith("⚠️") || startsWith("❌")

/**
 * 작성일 조건. [recentOnly]면 쓴 지 [days]일 안 된 것(오늘 쓴 것은 0일), 아니면 [days]일 이상 지난 것만 맞는다.
 * 두 방향은 서로 정확히 반대다. 날짜를 모르면 어느 쪽이든 지우지 않는다.
 */
internal fun matchesDateCondition(ageDays: Long?, days: Int, recentOnly: Boolean): Boolean =
    ageDays != null && if (recentOnly) ageDays < days else ageDays >= days

/**
 * "최근 N일 안에 쓴 것만"일 때 갤로그 목록 읽기를 여기서 멈출지. 목록은 최신순이라, 한 쪽의 글이 모두 날짜를 알고
 * 모두 [days]일 이상 지났으면 그 뒤 쪽은 더 오래돼 지울 것이 없다. 날짜를 모르는 글이 하나라도 있거나 빈 쪽이면 멈추지 않는다.
 * 지울지 정하는 날짜 조건([matchesDateCondition])과 같은 날짜·경계를 쓴다.
 */
fun pageIsOlderThanRecentDays(ageDays: List<Long?>, days: Int): Boolean =
    ageDays.isNotEmpty() && ageDays.all { it != null && !matchesDateCondition(it, days, recentOnly = true) }

/** 목록 읽기를 멈출 때 진행 창에 남기는 한 줄. */
fun recentDaysStopMessage(days: Int, itemLabel: String): String =
    "📅 최근 ${days}일 ${itemLabel}까지만 확인했어요. 그 전 ${itemLabel}은 그대로 둬요"

/**
 * 1쪽부터 목록을 읽는 중 전체 수가 [shrunk]개 줄었으면, 아직 안 읽은 글이 그만큼 이미 읽은 쪽(1..[nextPage]-1)으로 당겨졌을 수 있다.
 * 그 글이 들어갈 수 있는 첫 쪽부터 다시 읽는다. 줄지 않았으면 [nextPage] 그대로.
 */
internal fun pageToRereadAfterShrink(nextPage: Int, pageSize: Int, shrunk: Int): Int =
    if (shrunk <= 0 || pageSize <= 0) nextPage else maxOf(1, ((nextPage - 1) * pageSize - shrunk) / pageSize + 1)

/**
 * 끝 쪽부터 목록을 읽는 중 전체 수가 [grown]개 늘었으면(새 글), 아직 안 읽은 앞 쪽(..[nextPage])의 뒤 글이 그만큼 이미 읽은 뒤 쪽으로 밀렸다.
 * 밀린 글이 들어갈 수 있는 마지막 쪽부터 다시 읽는다. 늘지 않았으면 [nextPage] 그대로.
 */
internal fun pageToRereadAfterGrowth(nextPage: Int, pageSize: Int, grown: Int): Int =
    if (grown <= 0 || pageSize <= 0) nextPage else nextPage + (grown + pageSize - 1) / pageSize

package com.dccleaner.app.runtime

import com.dccleaner.app.ui.dialog.CAPTCHA_DELETE_INTERVAL
import com.dccleaner.app.model.USER_STOPPED_REASON
import com.dccleaner.app.model.DELETE_PROGRESS_LOG_MARKER
import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.model.DeleteFailures
import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.DeleteRunResult
import com.dccleaner.app.model.DeleteTaskProgress
import com.dccleaner.app.model.DeleteTaskState
import com.dccleaner.app.model.CaptchaWaitAllowance
import com.dccleaner.app.model.DeleteTimeEstimator
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.model.RETRY_FAILED_GALLERY
import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.RESTRICTED_JOB_NAME
import com.dccleaner.app.model.isNumbersOnlyJob
import com.dccleaner.app.model.retryJobName
import com.dccleaner.app.model.uncheckedKeptNote
import com.dccleaner.app.model.unreadGalleriesNote
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.model.RestrictedSnapshot
import com.dccleaner.app.model.deleteGalleryProgressMessage
import com.dccleaner.app.model.galleryResultText
import com.dccleaner.app.model.replaceDeleteProgressLog
import com.dccleaner.app.network.BoardBlockedException
import com.dccleaner.app.network.CAPTCHA_ACCOUNT_PROBLEM
import com.dccleaner.app.network.CleanerPort
import com.dccleaner.app.network.CommentListPace
import com.dccleaner.app.network.PAGE_COUNT_BLOCKED
import com.dccleaner.app.network.PAGE_COUNT_LOGGED_OUT
import com.dccleaner.app.network.gallogPostGalleryId
import com.dccleaner.app.platform.generateDeleteTaskId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.util.JvmSync
import kotlin.concurrent.Volatile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

class DccleanerExecutionEngine(
    private val logSink: RuntimeLogSink = NoOpRuntimeLogSink,
    private val notifier: RuntimeNotifier = NoOpRuntimeNotifier,
    private val scope: CoroutineScope = CoroutineScope(deleteEngineDispatcher + SupervisorJob()),
    private val timing: DccleanerExecutionTiming = DccleanerExecutionTiming(),
    /** 삭제가 돌고 있었다는 표시. 앱이 꺼져 멈춘 것을 다음에 알리려고 시작 때 남기고, 끝까지 지웠거나 사용자가 멈추면 지운다. */
    private val stopTrace: StopTraceSink? = null
) {
    private val host = deleteEngineHost()
    private var cleaner: CleanerPort? = null
    private val deleteJobLock = Any()
    private var deleteJob: Job? = null
    private var speedUpdateJob: Job? = null
    private var pendingDeleteTask: DeleteTaskProgress? = null
    private var currentTask: DeleteTaskProgress? = null
    private var minRecommendToKeep: Int = -1
    private var minCommentToKeep: Int = -1
    private var minViewToKeep: Int = -1
    private var postContentRegex: String = ""
    private var myPostFilterEnabled: Boolean = false
    private var dcconOnlyFilterEnabled: Boolean = false
    private var commentRegexFilter: String = ""
    private var postContentRegexNegate: Boolean = false
    private var commentContentRegexNegate: Boolean = false
    private var minPostAgeDaysToDelete: Int = -1
    private var dateRecentOnly: Boolean = false
    private var captchaCycleDeletedCount = 0
    private var captchaTotalDeletionMillis = 0L
    private var captchaDeleteAttemptStartedAt = 0L
    private var currentGalleryCaptchaSolved = 0
    private var currentGalleryFailed = 0
    /** 이번 작업(다음 단계 포함)에서 목록 줄을 읽지 못해 건너뛴 갤러리 수. */
    private var unreadGalleries = 0

    /** 다 지우고 방명록 기록만 남은 작업의 마무리 값([finishRun]이 쓴다). */
    private class FinishingRun(val initialTask: DeleteTaskProgress, val task: DeleteTaskProgress, val deletedPosts: Int, val deletedComments: Int)
    private var finishing: FinishingRun? = null
    /**
     * 마지막으로 끝난 일반 작업의 결과. 뒤이어 번호만 지우는 작업(저장분·다시 시도)이 글을 처리할 때마다 바로 고쳐,
     * 그 작업이 도중에 멈춰도 다음 저장분 작업이 이어 센다. 새 일반 작업을 시작하거나 로그아웃하면 비운다.
     */
    private var earlierResult: DeleteRunResult? = null
    @Volatile private var handingOff = false
    /** 연달아 실패한 삭제·확인 요청 수. [FAILURE_STREAK_LIMIT]번이면 연결·로그인 문제로 보고 멈춘다. */
    private var failureStreak = 0
    /** 갤로그 막힘을 잇달아 기다린 횟수. 목록을 읽으면 0. */
    private var gallogBlockWaits = 0
    /** 방금 읽은 글 보기가 막힘을 기다리다 포기한 것인지. */
    private var boardBlocked = false
    /** [readingPost]가 글을 못 읽고 갤로그까지 안 열려 포기했으면 그 까닭. */
    private var readFailedBy: Reach? = null
    /** 조건을 보려고 연 글에 추천·댓글·조회 수가 없어(폐쇄된 갤러리·성인 인증 안내 등) 남긴 글 수. */
    private var uncheckedKept = 0
    @Volatile
    private var deletionSpeedStartedAt = 0L
    /** 지금 답을 기다리기 시작한 때. 기다리지 않으면 0. */
    @Volatile
    private var waitStartedAt = 0L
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
    /** 끝나기 전에 멈춘 까닭. 사용자가 중단했으면 [USER_STOPPED_REASON], 그 밖에는 멈춤 문구. 시작하면 null. */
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
    /** 지금 갤러리에서 건너뛴 삭제 제한 말머리 글. 갤러리 끝에서 다시 지우면 이 글만 갤러리 수에서 옮긴다. */
    private val galleryRestricted = mutableSetOf<String>()
    /** 삭제 제한 말머리 글 답을 기다리는 갤러리. 작업이 끝나도 답하거나 새 작업을 시작할 때까지 남는다. */
    val restrictedPending: StateFlow<List<RestrictedGallery>> = restrictedPosts.pending
    /** 기기에 저장할 질문 상태. 다시 뜰 때 [restoreRestricted]로 되살린다. */
    val restrictedSnapshot: StateFlow<RestrictedSnapshot> = restrictedPosts.snapshot
    /** 저장해 둔 질문을 되살린다. 작업 중이면 무시한다(그 작업의 질문이 맞다). */
    fun restoreRestricted(snapshot: RestrictedSnapshot) {
        if (_isDeleting.value) return
        restrictedPosts.restore(snapshot)
        dropRestrictedOfOtherAccount()
    }

    /** 지금 로그인한 계정이 질문이 나온 계정이 아니면 질문을 버린다(다른 계정 갤로그 번호로 지우지 않게). 로그인 전이면 둔다. */
    private fun dropRestrictedOfOtherAccount(): Boolean {
        val current = cleaner?.getUserId()?.takeIf(String::isNotEmpty) ?: return false
        if (restrictedPosts.isEmpty() || restrictedPosts.belongsTo(current)) return false
        restrictedPosts.reset()
        return true
    }
    /**
     * 작업 중이면 삭제 답한 갤러리의 저장분을 갤러리가 끝날 때·작업이 끝날 때 지운다.
     * 작업이 끝난 뒤의 삭제 답은 화면이 저장분만 지우는 새 작업(restrictedPostNumbers)으로 넘긴다.
     */
    fun answerRestricted(gallery: String, delete: Boolean): Boolean {
        // 지금 계정의 질문이 아니면(다른 계정으로 로그인한 뒤) 질문을 버리고 false(화면은 저장분 작업을 시작하지 않는다).
        // 로그인한 계정을 아직 모르면(안드로이드 서비스가 막 떴을 때) 답은 받고, 저장분 작업 시작(startDeletion)에서 다시 본다.
        val current = cleaner?.getUserId()?.takeIf(String::isNotEmpty)
        if (current != null && !restrictedPosts.belongsTo(current)) {
            restrictedPosts.reset()
            return false
        }
        // 끝난 작업(뒤이어 저장분·못 지운 번호만 지우는 중이어도)의 "모든 갤러리"는 지금 묻는 갤러리에만 답한다(초고속과 같게).
        // 전체 답으로 남기면 "못 지운 것 다시 시도"가 묻지 않았거나 건너뛰기로 한 다른 갤러리의 제한 글까지 확인 값을 넣어 지운다.
        val task = currentTask?.takeIf { _isDeleting.value }
        val searching = task != null && task.restrictedPostNumbers.isEmpty() && task.retryPostNumbers.isEmpty()
        if (gallery == RESTRICTED_ALL_GALLERIES && !searching) restrictedPosts.pending.value.forEach { restrictedPosts.answer(it.key, delete) }
        else restrictedPosts.answer(gallery, delete)
        return true
    }

    private val _captchaFlag = MutableStateFlow(false)

    init {
        // 삭제가 도는 동안 PC가 잠들지 않게 한다. 사람이 캡챠를 풀기를 기다리는 동안은 안드로이드 웨이크락처럼 놓는다.
        scope.launch {
            combine(_isDeleting, _showCaptchaDialog) { deleting, captcha -> serviceNeedsWakeLock(deleting, captcha, false, false) }
                .distinctUntilChanged()
                .collectLatest { awake ->
                    // 플랫폼 구현이 없으면(안드로이드·테스트) 잡지 않는다. 공유 카운트를 늘려 다른 일의 hold를 가리지 않게.
                    if (!awake) return@collectLatest
                    val hold = host.holdAwake() ?: return@collectLatest
                    try { awaitCancellation() } finally { hold.close() }
                }
        }
    }

    fun setCleaner(cleaner: CleanerPort) {
        this.cleaner = cleaner
        _isTwoCaptchaConfigured.value = cleaner.has2CaptchaKey()
        // 세션이 풀린 뒤 다른 아이디로 로그인했으면 앞 계정의 질문을 버린다.
        if (!_isDeleting.value) dropRestrictedOfOtherAccount()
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
        // 저장분은 질문이 나온 계정의 갤로그 번호다. 다른 계정(또는 모르는 계정)이면 보내지 않고 버린다.
        if (restrictedPostNumbers.isNotEmpty() && !restrictedPosts.belongsTo(cleaner?.getUserId())) {
            restrictedPosts.reset()
            return false
        }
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
            restrictedPostNumbers = restrictedPostNumbers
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
            restrictedPosts.claim(task.id, keep = continuesJob || restrictedPostNumbers.isNotEmpty(), task.loginId)
        }
        // 저장분 작업이 시작하지 못했으면 번호를 대기 목록에 되돌리고 답을 지워 다시 묻는다.
        if (!started && restrictedPostNumbers.isNotEmpty()) {
            restrictedPosts.putBack(restrictedPostNumbers)
            restrictedPosts.reopenUndone()
        }
        return started
    }

    /** 이미 만든 작업(못 지운 것 다시 시도 등)을 시작한다. */
    fun startTask(task: DeleteTaskProgress) {
        val normalizedTask = task.normalizedForExecution().copy(
            state = DeleteTaskState.RUNNING
        )
        startOrQueueDeletion(normalizedTask) {
            if (task.restrictedPostNumbers.isNotEmpty()) restrictedPosts.forget(task.restrictedPostNumbers)
            restrictedPosts.claim(task.id, keep = task.restrictedPostNumbers.isNotEmpty() || task.retryPostNumbers.isNotEmpty(), task.loginId)
        }
    }

    fun stopDeletion(preserveTask: Boolean = false) {
        val jobToStop = lockOn(deleteJobLock) { deleteJob }
        if (!preserveTask && jobToStop?.isActive == true) {
            discardCurrentTaskByUser()
        }
        lockOn(deleteJobLock) {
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

    @JvmSync
    private fun discardCurrentTaskByUser() {
        val task = currentTask ?: return
        currentTask = null
        stopTrace?.save(null)
        _stopReason.value = USER_STOPPED_REASON
    }

    fun pauseDeletion(
        state: DeleteTaskState,
        message: String,
        notify: Boolean = true,
        noticeBody: String = pausedNoticeBody(state, message)
    ) {
        pauseCurrentTask(
            state = state,
            message = message,
            notify = notify,
            noticeBody = noticeBody
        )
        stopDeletion(preserveTask = true)
    }

    private fun resolveCaptcha() {
        _captchaFlag.value = false
        _showCaptchaDialog.value = false
        resetCaptchaEstimateCycle()
        updateTask { it.copy(state = DeleteTaskState.RUNNING) }
        updateDeleteProgressStatus("✅ 캡챠 해결 완료 - 삭제 재개")
    }

    /**
     * 돌고 있는 작업에 2Captcha 키를 바로 적용한다. 빈 키는 키를 지운 것이라 작업도 직접 풀기로 돌린다.
     * 다음 단계로 넘어가는 순간(completeDeletion)과 엇갈리지 않게 작업과 같은 잠금 안에서 바꾼다.
     */
    @JvmSync
    fun useTwoCaptchaKey(key: String): Boolean {
        // 도는 작업의 다음 단계도 새 키로 넘어가게 작업에 넣는다.
        updateTask { it.copy(twoCaptchaApiKey = key) }
        // 앞 작업이 멈추길 기다리는 작업도 시작할 때 옛 키로 되돌리지 않게 새 키를 넣어 둔다.
        lockOn(deleteJobLock) { pendingDeleteTask = pendingDeleteTask?.copy(twoCaptchaApiKey = key) }
        val wasConfigured = _isTwoCaptchaConfigured.value
        cleaner?.restore2CaptchaKey(key)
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
     * 초고속 시작을 취소해도 같은 갤러리·조건으로 다시 시작하면 남은 것부터 지운다. 끝난 작업이 마무리 중(방명록 기록 등)이라 멈출 게 없으면 false.
     */
    suspend fun stopForHandOff(): Boolean {
        currentTask ?: return false
        handingOff = true
        try {
            stopDeletion(preserveTask = true)
            lockOn(deleteJobLock) { deleteJob }?.join()
        } finally {
            handingOff = false
        }
        pauseCurrentTask(DeleteTaskState.INTERRUPTED, HAND_OFF_PAUSE_MESSAGE, notify = false)
        // 멈춘 작업은 다시 멈추거나 키를 바꿀 때 건드리지 않게 놓는다.
        currentTask = null
        // 사용자가 초고속으로 바꾼 것이라 멈춤으로 알리지 않는다.
        stopTrace?.save(null)
        return true
    }

    fun acknowledgeDeletionResult() {
        _isCompleted.value = false
    }

    /** 화면이 로그인 정보를 지우기 전에 보내던 요청까지 멈춘다. */
    suspend fun stopForLogout() {
        val wasDeleting = _isDeleting.value
        // 다른 계정의 갤로그 번호로 지우지 않게 질문도 버린다.
        restrictedPosts.reset()
        stopDeletion(preserveTask = true)
        val deletion = lockOn(deleteJobLock) { deleteJob }
        deletion?.join()
        speedUpdateJob?.cancel()
        pauseCurrentTask(DeleteTaskState.INTERRUPTED, "로그아웃해서 삭제를 멈췄어요. 다시 로그인해 시작하면 남은 것부터 지워요.", notify = false)
        cleaner = null
        currentTask = null
        // 직접 로그아웃해 멈춘 것이라 멈춤으로 알리지 않는다. 쉬던 중 로그아웃은 지난번 멈춤 표시를 그대로 둔다.
        if (wasDeleting) stopTrace?.save(null)
        _currentTaskLoginId.value = ""
        _currentDeleteType.value = ""
        _isCompleted.value = false
        _runResult.value = null
        earlierResult = null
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
        lockOn(deleteJobLock) {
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

    private fun beginDeletion(requested: DeleteTaskProgress): Boolean {
        val savedOnly = requested.restrictedPostNumbers.isNotEmpty()
        if (!savedOnly && requested.retryPostNumbers.isEmpty() || !earlierResult?.loginId.equals(requested.loginId, ignoreCase = true)) earlierResult = null
        // 앞 결과가 없어도(앱을 다시 켠 뒤 등) 빈 결과부터 세어, 도중에 멈춘 몫이 다음 답에서 이어지게 한다.
        if (savedOnly && earlierResult == null) earlierResult =
            DeleteRunResult(requested.loginId, com.dccleaner.app.model.DeleteItemCounts(), DeleteFailures())
        // 저장분만 지우는 작업은 앞 작업에서 못 지운 것을 이어 가져가 결과의 "다시 시도"가 사라지지 않게 한다.
        val task = if (savedOnly) requested.copy(failures = earlierResult?.failures ?: DeleteFailures()) else requested
        _currentTaskLoginId.value = task.loginId
        _currentDeleteType.value = task.deleteType
        currentTask = task
        unreadGalleries = 0
        uncheckedKept = 0
        if (task.loginId.isNotBlank()) stopTrace?.save(StopTrace(task.loginId, currentTimeMillis()))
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
                host.duringGallogWork { performDeletion(task) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logSink.addLog("Delete", "ERROR: ${e.message}")
                handleDeletionError(e)
            } finally {
                val finishingJob = currentCoroutineContext()[Job]
                // 멈춤·앱 종료·연속 실패로 끝나도, 삭제로 답했지만 아직 못 지운 말머리 글은 다시 묻는다(정상 끝은 이미 했다).
                // 초고속으로 넘길 때는 묻지 않는다(초고속이 도는 동안 여기서 "삭제"를 누르면 같은 계정에서 두 작업이 같이 돈다).
                if (!handingOff) restrictedPosts.reopenUndone()
                lockOn(deleteJobLock) {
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
        lockOn(methodSpeedCaptchaWait) { methodSpeedCaptchaWait.reset() }
        _nextCaptchaEstimatedTimeLeft.value = 0L
        captchaCycleDeletedCount = 0
        captchaTotalDeletionMillis = 0L
        captchaDeleteAttemptStartedAt = 0L
        currentGalleryCaptchaSolved = 0
        failureStreak = 0
        deletionSpeedStartedAt = currentTimeMillis()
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
            "오류로 삭제가 멈췄어요 · $RESTART_HINT ($reason)",
            noticeBody = "$PAUSED_RESUME_HINT ($reason)"
        )
        _isDeleting.value = false
    }

    /** 작업(메모리에만 있다)을 바꾼다. 사용자가 멈춰 작업이 없으면 false. */
    @JvmSync
    private fun updateTask(transform: (DeleteTaskProgress) -> DeleteTaskProgress): Boolean {
        val updated = transform(currentTask ?: return false)
        currentTask = updated
        _itemCounts.value = updated.itemCounts()
        return true
    }

    @JvmSync
    private fun pauseCurrentTask(
        state: DeleteTaskState,
        message: String,
        notify: Boolean = true,
        /** 알림 본문. [message]는 멈춘 까닭([stopReason])으로 남는 문구. */
        noticeBody: String = pausedNoticeBody(state, message)
    ): Boolean {
        val task = currentTask ?: return false
        currentTask = task.copy(state = state)
        _stopReason.value = message
        // 엔진이 스스로 멈춘 것은 지금 알리므로, 서비스가 다시 살아날 때 또 알리지 않는다. 캡챠 대기는 도는 중이다.
        if (state != DeleteTaskState.CAPTCHA_REQUIRED) stopTrace?.markStopped()
        if (notify) notifier.notify(pausedNoticeTitle(state), noticeBody)
        return true
    }

    private fun addLogMessage(message: String) {
        val timestamp = host.logTimestamp()
        _deleteLog.update { it + "[$timestamp] $message" }
        scope.launch { logSink.addLog("Delete", message) }
    }

    private fun addGalleryProgressLog(message: String) {
        val timestamp = host.logTimestamp()
        _deleteLog.update { it + "[$timestamp] $DELETE_PROGRESS_LOG_MARKER$message" }
        scope.launch { logSink.addLog("Delete", message) }
    }

    private fun updateGalleryProgressLog(message: String, finished: Boolean = false) {
        val timestamp = host.logTimestamp()
        val marker = if (finished) "" else DELETE_PROGRESS_LOG_MARKER
        val timestampedMessage = "[$timestamp] $marker$message"
        _deleteLog.update { it.replaceDeleteProgressLog(timestampedMessage) }
    }

    private fun updateDeleteProgressStatus(message: String, finished: Boolean = false) {
        updateGalleryProgressLog(message, finished)
        scope.launch { logSink.addLog("Delete", message) }
    }

    private fun galleryProgressMessage(deleted: Int, skipped: Int, total: Int?): String =
        deleteGalleryProgressMessage(deleted = deleted, skipped = skipped, total = total, failed = currentGalleryFailed)

    /** 번호만 지우는 작업은 이름에 이미 "글"·"댓글"이 있다. */
    private fun jobLabel(galleryName: String, itemLabel: String) = if (isNumbersOnlyJob(galleryName)) galleryName else "$galleryName $itemLabel"

    private fun startGalleryLog(galleryName: String, itemLabel: String, total: Int?) {
        addLogMessage("🚀 ${jobLabel(galleryName, itemLabel)} 삭제 시작")
        addGalleryProgressLog(
            galleryProgressMessage(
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
            galleryProgressMessage(deleted, skipped, finalTotal),
            finished = true
        )
        addLogMessage("✅ ${jobLabel(galleryName, itemLabel)} 삭제 완료 (${galleryResultText(deleted, skipped, currentGalleryFailed, currentGalleryCaptchaSolved)})")
    }

    private fun resetCaptchaEstimateCycle() {
        captchaCycleDeletedCount = 0
        captchaTotalDeletionMillis = 0L
        captchaDeleteAttemptStartedAt = 0L
        _nextCaptchaEstimatedTimeLeft.value = 0L
    }

    private fun markCaptchaDeletionAttemptStarted() {
        if (_isTwoCaptchaConfigured.value) return
        captchaDeleteAttemptStartedAt = currentTimeMillis()
    }

    private fun recordSuccessfulDeletionForCaptchaEstimate() {
        if (_isTwoCaptchaConfigured.value) return
        val requestMillis = if (captchaDeleteAttemptStartedAt > 0L) {
            (currentTimeMillis() - captchaDeleteAttemptStartedAt).coerceAtLeast(0L)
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
        // 막힘을 기다리는 동안에는 속도를 그대로 둔다(기다린 시간은 끝나면 [waiting]이 뺀다).
        val elapsed = (waitStartedAt.takeIf { it > 0L } ?: currentTimeMillis()) - deletionSpeedStartedAt
        _currentDeletionSpeedPerHour.value = DeleteTimeEstimator.estimateHourlyDeletionRate(
            elapsedMillis = elapsed,
            deletedCount = deletionSpeedDeletedCount,
            skippedCount = deletionSpeedSkippedCount
        )
        val counted = lockOn(methodSpeedCaptchaWait) {
            methodSpeedCaptchaWait.countedMillis(elapsed).takeUnless { methodSpeedCaptchaWait.waiting }
        }
        if (counted != null) _methodSpeedPerHour.value = DeleteTimeEstimator.estimateHourlyDeletionRate(
            elapsedMillis = counted,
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
     * 요청이 또 실패했다. 연달아 [FAILURE_STREAK_LIMIT]번이면 내 갤로그가 열리는지 본다: 끊겼으면 이어질 때까지 기다리고, 열리면 그 글들만의 일이라
     * [FAILURE_STREAK_MAX]번까지 넘어간다. 끝내 안 되면 이 대상을 끝내지 않은 채(다시 시작하면 다시 본다) 멈추고 true.
     * 글 보기가 오래 막힌 것이면 한 번에 멈춘다. 호출한 쪽은 대상을 넘기지 않고 바로 끝낸다.
     */
    private suspend fun stopsAfterFailure(result: DeleteResult? = null): Boolean {
        val blocked = boardBlocked
        boardBlocked = false
        var reach = readFailedBy
        readFailedBy = null
        val loginReply = result is DeleteResult.Error && "로그인" in result.message
        if (!blocked && reach == null) {
            if (++failureStreak < FAILURE_STREAK_LIMIT) return false
            if (!loginReply && failureStreak < FAILURE_STREAK_MAX) {
                // 글 읽기([result] 없음)는 갤로그가 열리는 것을 이미 봤다.
                if (result == null) return false
                reach = awaitGallog()
                if (reach == Reach.OPEN) return false
            }
        }
        failureStreak = 0
        // 마지막 실패가 로그인 풀림 답이면 그렇게 알린다(다시 시작이 아니라 다시 로그인해야 한다).
        if (loginReply || reach == Reach.LOGGED_OUT) stopForLoginLost()
        else {
            pauseCurrentTask(DeleteTaskState.NETWORK_ERROR,
                if (blocked) BOARD_BLOCKED_PAUSE_MESSAGE else FAILURE_STREAK_PAUSE_MESSAGE)
            _isDeleting.value = false
        }
        return true
    }

    /** 로그인이 풀려(갤로그 목록·삭제 답이 로그인을 요구) 멈춘다. */
    private fun stopForLoginLost() {
        pauseCurrentTask(DeleteTaskState.INTERRUPTED, LOGIN_LOST_STOP_MESSAGE)
        _isDeleting.value = false
    }

    /** 갤러리 하나를 지우는 동안의 수. 진행 줄·진행률·남은 시간에 쓴다. */
    private class GalleryRun(
        val gno: String,
        val name: String,
        val itemLabel: String,
        /** 앞서 끝낸 갤러리 수(이 갤러리의 순서). */
        val completedGalleries: Int,
        val totalGalleries: Int
    ) {
        var deleted = 0
        var skipped = 0
        /** 진행률의 전체. 모르면 null(진행 줄에 전체 없이 보인다). */
        var total: Int? = null
        /** 시작한 뒤에 쓴 것이 목록에 있었다. 지움·남김 어디에도 세지 않아 갤로그 전체 수를 다 채우지 않는다. */
        var sawNewer = false
        /** 목록 줄을 읽지 못해 이 갤러리를 건너뛰었다. */
        var unreadable = false
    }

    /** 갤러리를 다 본 방식. 작성일 경계에서 멈췄으면 갤로그 전체 수를 다 채우지 않으므로 본 것까지를 전체로 보인다. */
    /** [UNREADABLE]: 목록 줄을 읽지 못해 이 갤러리만 건너뛰었다(갤러리가 여럿일 때, [readListPage]). */
    private enum class GalleryEnd { DONE, DATE_BOUNDARY, UNREADABLE }

    /** 목록 읽기가 null을 줬을 때: 이 갤러리만 건너뛴 것이면 [GalleryEnd.UNREADABLE], 작업이 멈췄으면 null. */
    private fun GalleryRun.endAfterUnreadList(): GalleryEnd? = if (unreadable) GalleryEnd.UNREADABLE else null

    /** 작업을 멈춘다(이유는 [stopReason]·알림으로). */
    private fun stopTask(state: DeleteTaskState, message: String) {
        // 목록(갤로그 GET)을 못 읽은 까닭이 갤로그 막힘이면 언제 다시 시작하면 되는지 알린다.
        pauseCurrentTask(state, (if (state == DeleteTaskState.NETWORK_ERROR) host.gallogBlockedStopMessage() else null) ?: message)
        _isDeleting.value = false
    }

    private suspend fun performDeletion(initialTask: DeleteTaskProgress) {
        val cleaner = this.cleaner ?: return
        val selectedGalleries = initialTask.selectedGalleries
        val deleteType = initialTask.deleteType
        gallogBlockWaits = 0

        if (deleteType == "posting" && initialTask.postContentFilterEnabled && postContentRegex.isBlank()) {
            stopTask(DeleteTaskState.INTERRUPTED, "글 내용 필터가 비어 있어 삭제 작업을 시작하지 않았어요.")
            return
        }
        if (deleteType == "comment" && initialTask.commentContentFilterEnabled && commentRegexFilter.isBlank()) {
            stopTask(DeleteTaskState.INTERRUPTED, "댓글 내용 필터가 비어 있어 삭제 작업을 시작하지 않았어요.")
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

        val task = readNewestAtStart(cleaner, initialTask) ?: return
        val totalGalleries = selectedGalleries.size
        _totalCount.value = totalGalleries
        _deletedCount.value = 0
        _progress.value = 0f
        for ((index, gno) in selectedGalleries.withIndex()) {
            currentCoroutineContext().ensureActive()
            galleryRestricted.clear()
            currentGalleryCaptchaSolved = 0
            currentGalleryFailed = 0
            val run = GalleryRun(gno, initialTask.galleryMap[gno] ?: "갤러리 #${index + 1}",
                if (deleteType == "posting") "글" else "댓글", index, totalGalleries)
            _currentGallery.value = run.name
            _currentGalleryEstimatedTimeLeft.value = 0L
            startGalleryLog(run.name, run.itemLabel, total = null)
            val end = (if (task.deleteNewestFirst) deleteNewestFirst(cleaner, task, run)
                else deleteFromLastPage(cleaner, task, run)) ?: return
            currentCoroutineContext().ensureActive()
            // 그사이 삭제로 답한 갤러리의 저장분을 지운다. 답이 늦으면 다음 갤러리 끝에서, 작업이 끝난 뒤면 이어 지우는 작업으로.
            val retried = retryAnsweredRestricted(cleaner, run.name) ?: return
            if (retried.isNotEmpty()) {
                // 건너뛰었다가 지운 글은 제외에서 빼서 두 번 세지 않는다. 갤러리 수는 이 갤러리에서 건너뛴 글만 옮긴다.
                // 글 단계가 아니면 이 단계 수는 두고 글 수로 넘긴다(countingRestricted).
                val posting = deleteType == "posting"
                if (posting) {
                    val own = retried.count(galleryRestricted::contains)
                    run.deleted += own
                    run.skipped = (run.skipped - own).coerceAtLeast(0)
                    deletionSpeedSkippedCount = (deletionSpeedSkippedCount - retried.size).coerceAtLeast(0)
                }
                if (!updateTask {
                        (if (posting) it.copy(totalDeleted = it.totalDeleted + retried.size) else it).countingRestricted(retried.size)
                    }) return
            }
            if (end == GalleryEnd.UNREADABLE) {
                unreadGalleries++
                // 끝 화면 "갤러리별 결과"에 이 갤러리를 건너뛰었다고 남긴다(다 지운 줄 알지 않게).
                updateGalleryProgressLog(galleryProgressMessage(0, 0, 0), finished = true)
                addLogMessage("✅ ${run.name} ${run.itemLabel} 삭제 완료 ($UNREADABLE_GALLERY_RESULT)")
            } else completeGalleryLog(run.name, run.itemLabel, run.deleted, run.skipped,
                total = run.total.takeUnless { end == GalleryEnd.DATE_BOUNDARY || run.sawNewer })
            _progress.value = (index + 1).toFloat() / totalGalleries
            _deletedCount.value = index + 1
            _currentGalleryEstimatedTimeLeft.value = 0L
        }

        completeDeletion(initialTask, currentTask?.totalDeleted ?: return)
    }

    /**
     * 지우기 전에 이 작업(다음 단계 포함)이 지울 종류마다 지금 가장 큰 번호를 적는다([DeleteTaskProgress.newestAtStart]).
     * 다음 단계는 앞 단계가 적어 둔 것을 그대로 쓴다. 못 읽으면 지우지 않고 멈추고 null.
     */
    private suspend fun readNewestAtStart(cleaner: CleanerPort, task: DeleteTaskProgress): DeleteTaskProgress? {
        if (task.deleteType in task.newestAtStart) return task
        val newest = mutableMapOf<String, Long>()
        for (type in listOfNotNull(task.deleteType, task.followUp?.deleteType)) {
            currentCoroutineContext().ensureActive()
            val label = if (type == "posting") "글" else "댓글"
            // 갤러리 하나가 아니라 전체 목록의 1쪽(최신)을 본다.
            val run = GalleryRun("", "내 $label 목록", label, completedGalleries = 0, totalGalleries = 1)
            var first = readListPage(cleaner, task.copy(deleteType = type), run, page = 1) ?: return null
            // 디시가 잠깐 빈 목록을 줄 수 있어 다시 읽어 본다. 그래도 비면 0으로 두고, 지우는 중에 글이 보이면 readListPage가 멈추거나 건너뛴다.
            var rereads = 0
            while (first.posts.isEmpty() && rereads++ < EMPTY_LIST_RETRIES) {
                delay(timing.listRetryDelayMillis)
                first = readListPage(cleaner, task.copy(deleteType = type), run, page = 1) ?: return null
            }
            newest[type] = first.posts.maxOfOrNull { it.toLongOrNull() ?: 0L } ?: 0L
            delay(timing.pageRequestDelayMillis)
        }
        cleaner.clearPostData()
        // 도는 사이 바뀐 값(2Captcha 키 등)을 덮지 않게 지금 작업에 번호만 더한다.
        if (!updateTask { it.copy(newestAtStart = newest, followUp = it.followUp?.copy(newestAtStart = newest)) }) return null
        return task.copy(newestAtStart = newest)
    }

    /**
     * 기본 순서(오래된 것부터): 끝 쪽(가장 오래된 쪽)을 읽어 그 쪽 글을 오래된 것부터 지우고 앞 쪽으로 간다. 1쪽까지 보면 끝.
     * 목록을 먼저 다 모으지 않아 첫 삭제가 바로 시작되고, 멈춘 뒤 같은 설정으로 다시 시작하면 지운 것은 목록에서 빠져 남은 것부터 이어진다.
     * 한 쪽에서 지우면 그 뒤 글(이미 끝낸 것)만 앞으로 당겨지고 앞 쪽 글은 그대로라, 다음에 읽을 쪽에서 빠지는 글이 없다.
     * 멈추면 null.
     */
    private suspend fun deleteFromLastPage(cleaner: CleanerPort, task: DeleteTaskProgress, run: GalleryRun): GalleryEnd? {
        val recentOnly = minPostAgeDaysToDelete >= 0 && dateRecentOnly
        val olderOnly = minPostAgeDaysToDelete >= 0 && !dateRecentOnly
        val totalPages = readPageCount(cleaner, task, run) ?: return run.endAfterUnreadList()
        var page = if (recentOnly) recentStartPage(cleaner, task, run, totalPages) ?: return run.endAfterUnreadList() else totalPages
        if (page == 0) return GalleryEnd.DATE_BOUNDARY
        // 이번 실행에서 끝낸 번호(지움·남김·못 지움). 다시 읽은 쪽에 또 보여도 다시 지우거나 세지 않는다.
        val done = mutableSetOf<String>()
        // 읽는 사이 새 글이 생기면(전체 수가 이번에 지운 것보다 덜 줆) 안 끝낸 앞 쪽 글이 지나온 뒤 쪽으로 밀린다.
        // 그만큼 되돌아가 다시 읽는다(숫자가 이상하게 계속 바뀌어도 끝나도록 한 쪽을 끝낼 때마다 몇 번까지만 — 몇 시간 도는 삭제라 갤러리당 한도면 새 글 몇 개로 금방 바닥난다).
        // 다른 곳에서 지워 줄면 앞으로만 당겨져 괜찮다.
        var listTotal: Int? = null
        var deletedAtListRead = 0
        var pageSize = 0
        var rereads = 0
        var emptyRereads = 0
        // shortcut: 조건으로 남긴 글이 끝 쪽에 쌓여 다시 시작할 때마다 그 쪽들을 한 번씩 다시 읽는다(쪽마다 목록 요청 1번, 글 상세는 KeptPosts가 막음). 남긴 글이 수천 개 넘게 흔해지면 끝 쪽 남김 구간을 건너뛰게 바꾸기.
        while (page >= 1) {
            currentCoroutineContext().ensureActive()
            cleaner.clearPostData()
            delay(timing.pageRequestDelayMillis)
            val result = readListPage(cleaner, task, run, page) ?: return run.endAfterUnreadList()
            val posts = result.posts
            val listed = result.totalCount
            // 빈 쪽(끝을 넘음)의 전체 수는 0일 수 있어 보지 않는다.
            if (posts.isNotEmpty() && listed != null) {
                val grown = listTotal?.let { listed - (it - (run.deleted - deletedAtListRead)) } ?: 0
                listTotal = listed
                deletedAtListRead = run.deleted
                pageSize = maxOf(pageSize, posts.size)
                // 최근 N일만이면 전체는 1쪽부터 센 최근 쪽들의 글 수다(recentStartPage).
                if (run.total == null && !recentOnly) {
                    run.total = listed
                    showGalleryProgress(run)
                }
                val reread = pageToRereadAfterGrowth(page, pageSize, grown)
                if (reread != page && rereads < 3) {
                    rereads++
                    page = reread
                    continue
                }
            }
            // 그사이 목록이 줄어 끝을 넘은 쪽이면 앞 쪽으로 간다. 남은 수로 보아 글이 있어야 할 쪽이면 잠깐 빈 답일 수 있어 다시 읽는다.
            if (posts.isEmpty()) {
                val expected = listTotal?.let { it - (run.deleted - deletedAtListRead) > (page - 1) * pageSize } ?: (page > 1 || (listed ?: 0) > 0)
                if (expected && emptyRereads++ < EMPTY_LIST_RETRIES) {
                    delay(timing.listRetryDelayMillis)
                    continue
                }
                emptyRereads = 0
                page--
                continue
            }
            // "N일 지난 것만": 이 쪽의 가장 오래된 글도 아직 N일이 안 됐으면 이 쪽과 앞 쪽은 모두 더 최근이라 지울 것이 없다.
            if (olderOnly) {
                val oldestAge = cleaner.getPostAgeDays(posts.first())
                if (oldestAge != null && !matchesDateCondition(oldestAge, minPostAgeDaysToDelete, recentOnly = false)) {
                    addLogMessage(olderDaysStopMessage(minPostAgeDaysToDelete, run.itemLabel))
                    return GalleryEnd.DATE_BOUNDARY
                }
            }
            // 목록 한 쪽은 오래된 것부터 온다(Cleaner.getPostList). 그 순서대로 지운다.
            if (posts.any(task::writtenAfterStart)) run.sawNewer = true
            val unprocessed = posts.filterNot { it in done || task.writtenAfterStart(it) }
            if (unprocessed.isNotEmpty()) {
                cleaner.importCollectedPosts(cleaner.exportCollectedPosts(unprocessed))
                if (!processQueue(cleaner, task, run, done)) return null
            }
            page--
            rereads = 0
            emptyRereads = 0
        }
        return GalleryEnd.DONE
    }

    /**
     * "최근 N일 안에 쓴 것만": 끝 쪽부터면 지울 것 없는 오래된 쪽을 다 지나야 해서, 1쪽부터 읽어 통째로 오래된 첫 쪽을 찾는다.
     * 그 앞 쪽(최근 글이 있는 마지막 쪽)을 돌려주고, 그 쪽들의 글 수를 진행률의 전체로 둔다. 지울 쪽이 없으면 0, 목록을 못 읽어 멈추면 null.
     */
    private suspend fun recentStartPage(cleaner: CleanerPort, task: DeleteTaskProgress, run: GalleryRun, totalPages: Int): Int? {
        var seen = 0
        for (page in 1..totalPages) {
            currentCoroutineContext().ensureActive()
            updateGalleryProgressLog("📋 ${run.name} 최근 ${run.itemLabel} 찾는 중: ${page}페이지")
            cleaner.clearPostData()
            delay(timing.pageRequestDelayMillis)
            var result = readListPage(cleaner, task, run, page) ?: return null
            // 쪽 수 안의 빈 쪽은 잠깐 빈 답일 수 있다(1쪽이 비면 글이 없는 것).
            var emptyRereads = 0
            while (page > 1 && result.posts.isEmpty() && emptyRereads++ < EMPTY_LIST_RETRIES) {
                delay(timing.listRetryDelayMillis)
                result = readListPage(cleaner, task, run, page) ?: return null
            }
            if (result.posts.isEmpty() || pageIsOlderThanRecentDays(result.posts.map(cleaner::getPostAgeDays), minPostAgeDaysToDelete)) {
                if (result.posts.isNotEmpty()) addLogMessage(recentDaysStopMessage(minPostAgeDaysToDelete, run.itemLabel))
                run.total = seen
                return page - 1
            }
            seen += result.posts.size
        }
        run.total = seen
        return totalPages
    }

    private enum class Reach { OPEN, LOGGED_OUT, DOWN }

    /** 연결이 끊긴 것인지 내 갤로그로 본다. 안 열리면 쉬었다 다시 보며 [LIST_READ_RETRIES]번까지 기다린다. */
    private suspend fun awaitGallog(): Reach {
        val cleaner = cleaner ?: return Reach.DOWN
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val pages = cleaner.getPageCount("", "posting")
            if (pages > 0) return Reach.OPEN.also { gallogBlockWaits = 0 }
            if (pages == PAGE_COUNT_LOGGED_OUT) return Reach.LOGGED_OUT
            if (pages != PAGE_COUNT_BLOCKED && host.gallogBlockedStopMessage() != null && waitOutGallogBlock()) continue
            if (pages == PAGE_COUNT_BLOCKED || host.gallogBlockedStopMessage() != null || attempt >= LIST_READ_RETRIES) return Reach.DOWN
            restBeforeRetry(attempt++)
        }
    }

    private suspend fun restBeforeRetry(attempt: Int) =
        waiting(DeleteWait.OFFLINE) { delay(outageDelayMillis(attempt, timing.listRetryDelayMillis)) }

    /**
     * 글 보기 하나를 읽는다. 못 읽으면 갤로그가 열리는지 보고(끊겼으면 이어질 때까지 기다린다) 한 번 더 읽는다.
     * 막힘을 기다리다 포기했으면 [boardBlocked]를, 연결이 끝내 안 되면 [readFailedBy]를 켜, 부른 쪽이 다음 글에서 또 기다리지 않고 멈추게 한다.
     */
    private suspend fun <T : Any> readingPost(read: suspend () -> T?): T? {
        readFailedBy = null
        readPostOnce(read)?.let { return it }
        if (boardBlocked) return null
        val reach = awaitGallog()
        if (reach != Reach.OPEN) {
            readFailedBy = reach
            return null
        }
        delay(timing.postRequestDelayMillis)
        return readPostOnce(read)
    }

    private suspend fun <T : Any> readPostOnce(read: suspend () -> T?): T? = waiting(DeleteWait.POST) {
        boardBlocked = false
        try { read() } catch (_: BoardBlockedException) { boardBlocked = true; null }
    }

    /** 갤로그가 막혔으면 풀릴 때까지 기다리고 true. 잇달아 [GALLOG_BLOCK_WAITS]번 기다렸는데 또 막혔으면 false. */
    private suspend fun waitOutGallogBlock(): Boolean {
        if (gallogBlockWaits >= GALLOG_BLOCK_WAITS) return false
        gallogBlockWaits++
        logSink.addLog("Service", "갤로그 막힘 - 풀릴 때까지 기다림 ($gallogBlockWaits)")
        waiting(DeleteWait.GALLOG) { while (host.gallogBlockedStopMessage() != null) delay(1_000) }
        return true
    }

    /** [block] 동안 화면에 무엇을 기다리는지 알리고, 막힘으로 오래 쉰 시간은 삭제 속도에서 뺀다(속도 배수·남은 시간이 부풀지 않게). */
    private suspend fun <T> waiting(what: DeleteWait, block: suspend () -> T): T {
        val started = currentTimeMillis()
        waitStartedAt = started
        deleteWait.value = what
        try { return block() } finally {
            deleteWait.value = DeleteWait.NONE
            val waited = currentTimeMillis() - started
            if (waited >= CommentListPace.BLOCK_PAUSE_MILLIS) deletionSpeedStartedAt += waited
            waitStartedAt = 0L
        }
    }

    /**
     * 목록 한 쪽을 읽는다. 못 읽으면 점점 길게 쉬며 [LIST_READ_RETRIES]번 더 받아 본다(잠깐 끊긴 인터넷에 작업이 멈추지 않게, 한 쪽만 빈 응답이 오는 일이 있다, GallogWork).
     * 갤로그 막힘은 풀릴 때까지 기다렸다 이어서 읽고([waitOutGallogBlock]), 403은 다시 받지 않는다. 그래도 못 읽으면 멈추고 null.
     * 이 갤러리에서 아직 아무것도 못 본 채 1쪽에 줄이 하나도 없는데 고른 갤러리의 글 수(span.num)가 1 이상이면
     * 목록 모양을 못 읽은 것으로 보고 "0개 지움, 완료" 대신 멈춘다(전체 보기는 글 수가 없어 보지 않는다).
     */
    private suspend fun readListPage(cleaner: CleanerPort, task: DeleteTaskProgress, run: GalleryRun, page: Int): PostListResult.Success? {
        var attempt = 0
        var onlyThisGallery = false
        while (true) {
            val read = cleaner.readPostList(run.gno, task.deleteType, page)
            val result = read.result
            val unreadable = result is PostListResult.Success && page == 1 && result.posts.isEmpty() &&
                (result.totalCount ?: 0) > 0 && run.deleted + run.skipped == 0
            if (result is PostListResult.Success && !unreadable) {
                gallogBlockWaits = 0
                if (task.startedEmpty && result.posts.isNotEmpty()) {
                    // 다음 단계는 앞 단계를 지우는 동안 새로 쓴 것일 수 있다. 다시 시작하라고 하면 그것까지 지워지니, 건드리지 않고 끝 화면에 건너뛰었다고 알린다.
                    if (task.newestAtStart.keys.first() != task.deleteType) {
                        run.unreadable = true
                        return null
                    }
                    stopTask(DeleteTaskState.NETWORK_ERROR, "시작할 때 내 ${run.itemLabel} 목록을 불러오지 못했어요. $RESTART_HINT.")
                    return null
                }
                return result.requireRequestedGallery()
            }
            if (read.gallogBlocked && waitOutGallogBlock()) continue
            if (read.loggedOut) {
                stopForLoginLost()
                return null
            }
            logSink.addLog("Service", "목록을 못 읽음 - ${page}쪽, ${read.failure ?: if (unreadable) "줄 없음(글 수 ${(result as PostListResult.Success).totalCount})" else "실패"} (시도 ${attempt + 1})")
            if (result is PostListResult.Blocked || read.gallogBlocked || attempt >= if (unreadable) EMPTY_LIST_RETRIES else LIST_READ_RETRIES) {
                // 글 수가 늦게 줄어 다 지운 갤러리에서 걸린 것일 수도 있어, 갤러리가 여럿이면 작업을 멈추지 않고 이 갤러리만 건너뛴다.
                if (unreadable && run.totalGalleries > 1) {
                    run.unreadable = true
                    return null
                }
                if (onlyThisGallery) {
                    run.unreadable = true
                    return null
                }
                if (onlyThisGalleryFails(run)) {
                    onlyThisGallery = true
                    continue
                }
                stopTask(DeleteTaskState.NETWORK_ERROR, "${run.name} ${page}페이지를 불러오지 못했어요.${if (attempt >= LIST_READ_RETRIES) CHECK_CONNECTION_HINT else ""} $RESTART_HINT.")
                return null
            }
            restBeforeRetry(attempt++)
        }
    }

    /**
     * 갤러리가 여럿이고 이 갤러리에서 아직 아무것도 처리하지 않았는데 내 갤로그는 열리는지. 그러면 이 갤러리만의 일이라 건너뛸 수 있다.
     * 부르는 쪽은 그 목록을 한 번 더 읽어 보고(마지막 실패 뒤 연결이 막 이어졌을 수 있다) 또 안 되면 건너뛴다. 이미 오래 기다렸으니 여기서 또 기다리지 않는다.
     */
    private suspend fun onlyThisGalleryFails(run: GalleryRun): Boolean =
        run.totalGalleries > 1 && run.deleted + run.skipped == 0 && (cleaner?.getPageCount("", "posting") ?: -1) > 0

    /** 목록 쪽 수. 못 읽으면 [readListPage]처럼 다시 받아 보고, 그래도 못 읽으면 멈추고 null. */
    private suspend fun readPageCount(cleaner: CleanerPort, task: DeleteTaskProgress, run: GalleryRun): Int? {
        var attempt = 0
        var onlyThisGallery = false
        while (true) {
            val pages = cleaner.getPageCount(run.gno, task.deleteType)
            if (pages > 0) {
                gallogBlockWaits = 0
                return pages
            }
            if (pages == PAGE_COUNT_LOGGED_OUT) {
                stopForLoginLost()
                return null
            }
            if (pages != PAGE_COUNT_BLOCKED && host.gallogBlockedStopMessage() != null && waitOutGallogBlock()) continue
            // 403(막힘)은 목록 쪽 Blocked처럼 다시 받지 않는다.
            if (pages == PAGE_COUNT_BLOCKED || host.gallogBlockedStopMessage() != null || attempt >= LIST_READ_RETRIES) {
                if (onlyThisGallery) {
                    run.unreadable = true
                    return null
                }
                if (onlyThisGalleryFails(run)) {
                    onlyThisGallery = true
                    continue
                }
                stopTask(DeleteTaskState.NETWORK_ERROR, "${run.name} 페이지 수를 불러오지 못했어요.${if (attempt >= LIST_READ_RETRIES) CHECK_CONNECTION_HINT else ""} $RESTART_HINT.")
                return null
            }
            restBeforeRetry(attempt++)
        }
    }

    /** "최근 글·댓글부터": 1쪽(최신)부터 읽어 쪽마다 최신 것부터 지운다. 지운 게 있으면 뒤 글이 당겨져 오므로 같은 쪽을 다시 읽는다. 멈추면 null. */
    private suspend fun deleteNewestFirst(cleaner: CleanerPort, task: DeleteTaskProgress, run: GalleryRun): GalleryEnd? {
        val recentOnly = minPostAgeDaysToDelete >= 0 && dateRecentOnly
        // 최근 N일만이면 전체를 몰라 남은 시간을 낼 수 없다.
        if (recentOnly) _currentGalleryEstimatedTimeLeft.value = -1L
        var page = 1
        // 이번 실행에서 끝낸 번호. 목록에 다시 보여도(지웠다는 답 뒤 남아 보임·되돌아가 다시 읽음) 또 지우거나 세지 않는다.
        val done = mutableSetOf<String>()
        // 지나온 앞 쪽 글이 다른 곳에서 빠지면 다음 쪽 글이 지나온 쪽으로 당겨진다.
        // 목록 전체 수가 이번에 지운 수보다 더 줄면 그만큼 되돌아가 다시 읽는다(갤러리당 몇 번까지만).
        var listTotal: Int? = null
        var deletedAtListRead = 0
        var listPageSize = 0
        var listRereads = 0
        var emptyRereads = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            cleaner.clearPostData()
            delay(timing.pageRequestDelayMillis)
            val pageResult = readListPage(cleaner, task, run, page) ?: return run.endAfterUnreadList()
            val pagePosts = pageResult.posts
            val listedTotal = pageResult.totalCount
            if (listedTotal != null && pagePosts.isNotEmpty()) {
                val shrunk = listTotal?.let { it - (run.deleted - deletedAtListRead) - listedTotal } ?: 0
                listTotal = listedTotal
                deletedAtListRead = run.deleted
                listPageSize = maxOf(listPageSize, pagePosts.size)
                val reread = pageToRereadAfterShrink(page, listPageSize, shrunk)
                if (reread < page && listRereads < 5) {
                    listRereads++
                    page = reread
                    continue
                }
            }
            // 최근 N일만이면 오래된 쪽은 읽지 않으므로 갤로그 전체 수는 진행률의 전체가 아니다(모름으로 둔다).
            if (run.total == null && listedTotal != null && !recentOnly) {
                run.total = listedTotal + run.deleted
                showGalleryProgress(run)
            }
            if (recentOnly && pageIsOlderThanRecentDays(pagePosts.map(cleaner::getPostAgeDays), minPostAgeDaysToDelete)) {
                addLogMessage(recentDaysStopMessage(minPostAgeDaysToDelete, run.itemLabel))
                return GalleryEnd.DATE_BOUNDARY
            }
            if (pagePosts.isEmpty()) {
                // 아직 못 본 글이 남았으면 잠깐 빈 답일 수 있어 다시 읽는다.
                val left = listTotal?.let { it - (run.deleted - deletedAtListRead) } ?: 0
                if (left > (page - 1) * listPageSize && emptyRereads++ < EMPTY_LIST_RETRIES) {
                    delay(timing.listRetryDelayMillis)
                    continue
                }
                return GalleryEnd.DONE
            }
            emptyRereads = 0
            if (pagePosts.any(task::writtenAfterStart)) run.sawNewer = true
            val unprocessed = pagePosts.asReversed().filterNot { it in done || task.writtenAfterStart(it) }
            if (unprocessed.isEmpty()) {
                delay(timing.pageRequestDelayMillis)
                val totalPages = readPageCount(cleaner, task, run) ?: return run.endAfterUnreadList()
                if (page >= totalPages) return GalleryEnd.DONE
                page++
                continue
            }
            val deletedBefore = run.deleted
            cleaner.importCollectedPosts(cleaner.exportCollectedPosts(unprocessed))
            if (!processQueue(cleaner, task, run, done)) return null
            if (run.deleted == deletedBefore) page++
        }
    }

    /**
     * 큐(한 쪽에서 아직 끝내지 않은 것)를 순서대로 하나씩 조건을 보고 지운다. 끝낸 번호(지움·남김·못 지움)는 [done]에 넣는다.
     * 멈추면(연속 실패·캡챠 대기 중 중단·사용자 중단) false. 끝내지 못한 번호는 [done]에 넣지 않아 다시 시작하면 다시 본다.
     */
    private suspend fun processQueue(cleaner: CleanerPort, task: DeleteTaskProgress, run: GalleryRun, done: MutableSet<String>): Boolean {
        /** 맨 앞 번호를 끝냈다. 사용자가 멈춰 작업이 없으면 false. */
        fun finish(postNo: String, deleted: Boolean): Boolean {
            done += postNo
            if (deleted) {
                run.deleted++
                deletionSpeedDeletedCount++
            } else {
                run.skipped++
                deletionSpeedSkippedCount++
            }
            cleaner.removeFirstPost()
            val counted = updateTask { if (deleted) it.copy(totalDeleted = it.totalDeleted + 1) else it.copy(totalSkipped = it.totalSkipped + 1) }
            showGalleryProgress(run)
            return counted
        }

        while (cleaner.getPostListSize() > 0 && currentCoroutineContext().isActive) {
            val postNo = cleaner.getFirstPost() ?: break
            if (minPostAgeDaysToDelete >= 0) {
                val ageDays = cleaner.getPostAgeDays(postNo)
                if (!matchesDateCondition(ageDays, minPostAgeDaysToDelete, dateRecentOnly)) {
                    failureStreak = 0
                    logSink.addLog("Service", "날짜 필터 불일치 - 건너뛰기 - postNo: $postNo, ageDays: ${ageDays ?: "unknown"}, minDays: $minPostAgeDaysToDelete, recentOnly: $dateRecentOnly")
                    if (!finish(postNo, deleted = false)) return false
                    continue
                }
            }

            if (keepsForRegex(cleaner, task, postNo)) {
                failureStreak = 0
                logSink.addLog("Service", "정규식 필터 불일치 - 건너뛰기 - postNo: $postNo")
                if (!finish(postNo, deleted = false)) return false
                continue
            }

            if (task.deleteType == "posting" &&
                (minRecommendToKeep >= 0 || minCommentToKeep >= 0 || minViewToKeep >= 0)
            ) {
                // 글을 못 열었으면(null) 지우지 않고 못 지움으로 센다. "조건 확인 필요"를 남겨 다시 시도가 글부터 다시 본다.
                val keep = keepsForCountConditions(cleaner, task, postNo)
                if (keep == null && stopsAfterFailure()) return false
                if (keep != false) {
                    // 남길 글로 확인됐으면 같은 작업에서 전에 글을 못 열어 단 못 지움·표시를 뗀다(두 번 세지 않게).
                    if (keep == true) { failureStreak = 0; clearFailure(task.deleteType, postNo) }
                    else recordUncheckedPost(cleaner, task, postNo)
                    if (!finish(postNo, deleted = false)) return false
                    continue
                }
            }

            if (task.deleteType == "comment" && (myPostFilterEnabled || dcconOnlyFilterEnabled)) {
                // 원글을 못 읽었으면(null) 못 지움으로 세고 "원글 확인 필요"를 남긴다(다시 시도가 원글부터 다시 본다).
                val matches = matchesCommentTypeFilter(cleaner, postNo)
                if (matches == null && stopsAfterFailure()) return false
                if (matches != true) {
                    // 남길 댓글로 확인됐으면 같은 작업에서 전에 원글을 못 읽어 단 못 지움·표시를 뗀다(두 번 세지 않게).
                    if (matches == false) { failureStreak = 0; clearFailure(task.deleteType, postNo) }
                    else recordUncheckedComment(cleaner, task, postNo)
                    logSink.addLog("Service", "필터 불일치 - 건너뛰기 - postNo: $postNo")
                    if (!finish(postNo, deleted = false)) return false
                    continue
                }
            }

            logSink.addLog("Service", "글 삭제 시도 - postNo: $postNo (일반)")
            markCaptchaDeletionAttemptStarted()
            var deleteResult = cleaner.deletePost(
                postNo,
                task.deleteType,
                solveCaptcha = false,
                deleteQuestionPosts = deletesRestricted(cleaner, task, postNo)
            )
            var solvedCaptcha = false
            if (deleteResult is DeleteResult.Error && isCaptchaError(deleteResult.message)) {
                deleteResult = handleCaptcha(
                    cleaner,
                    postNo,
                    task.deleteType,
                    deletesRestricted(cleaner, task, postNo)
                ) ?: return false
                solvedCaptcha = deleteResult is DeleteResult.Success
            }

            if (deleteResult is DeleteResult.Success) {
                failureStreak = 0
                clearFailure(task.deleteType, postNo)
                if (solvedCaptcha) currentGalleryCaptchaSolved++
                recordSuccessfulDeletionForCaptchaEstimate()
                // 지웠다는 답 뒤에도 목록에 남아 보이는 글을 또 지우지 않게 끝낸 번호에 넣는다.
                if (!finish(postNo, deleted = true)) return false
                if (solvedCaptcha) {
                    delay(timing.captchaSettleDelayMillis)
                    continue
                }
            } else {
                if (!isRequestFailure(deleteResult)) failureStreak = 0 else if (stopsAfterFailure(deleteResult)) return false
                val failureReason = when (deleteResult) {
                    DeleteResult.Failed, DeleteResult.Blocked -> "네트워크 오류"
                    is DeleteResult.Error -> "삭제 오류: ${deleteResult.message.take(100)}"
                    is DeleteResult.Excluded -> "삭제 확인 필요: ${deleteResult.message.take(100)}"
                    is DeleteResult.Success -> "알 수 없는 오류"
                }
                // 갤러리를 알아야 하므로 큐에서 빼기(finish) 전에 적는다.
                noteRestricted(cleaner, task, postNo, deleteResult, run.name)
                recordFailure(task, postNo, deleteResult)
                logSink.addLog(
                    "Delete",
                    if (deleteResult is DeleteResult.Excluded) "${run.name}: $postNo 삭제 제외됨 ($failureReason)"
                    else "${run.name}: $postNo 삭제 실패로 건너뜀 ($failureReason)"
                )
                captchaDeleteAttemptStartedAt = 0L
                if (!finish(postNo, deleted = false)) return false
            }
            delay(timing.postRequestDelayMillis)
        }
        currentCoroutineContext().ensureActive()
        return true
    }

    /** 진행 줄·진행률·남은 시간을 [run]으로 맞춘다. 전체를 모르면 진행 줄만. */
    private fun showGalleryProgress(run: GalleryRun) {
        updateGalleryProgressLog(galleryProgressMessage(run.deleted, run.skipped, run.total))
        val total = run.total?.takeIf { it > 0 } ?: return
        updateCurrentGalleryEstimatedTimeLeft(run.deleted, run.skipped, total)
        updateGalleryItemProgress(run.completedGalleries, run.deleted, run.skipped, run.totalGalleries, total, run.name)
    }

    /** 끝난 작업에서 늦게 삭제로 답한 저장분만 지운다. */
    private suspend fun performRestrictedDeletion(cleaner: CleanerPort, initialTask: DeleteTaskProgress) {
        val galleryName = RESTRICTED_JOB_NAME
        val postNumbers = initialTask.restrictedPostNumbers
        // 앞 작업 마지막 갤러리의 못 지움 수가 이 작업 결과 줄에 섞이지 않게 비운다.
        currentGalleryFailed = 0
        _totalCount.value = 1
        _deletedCount.value = 0
        _currentGallery.value = galleryName
        startGalleryLog(galleryName, "글", total = postNumbers.size)
        val result = deleteRestrictedPosts(cleaner, galleryName, postNumbers) { deletedSoFar, done ->
            _progress.value = done.toFloat() / postNumbers.size
            updateTask { it.copy(totalDeleted = deletedSoFar) }
        } ?: return
        currentGalleryFailed = result.failed.size
        completeGalleryLog(galleryName, "글", result.deleted.size, result.failed.size, total = postNumbers.size)
        _deletedCount.value = 1
        // 못 지운 글은 작업이 끝날 때 대기 목록으로 되돌려 다시 묻는다.
        completeDeletion(initialTask, result.deleted.size, restrictedFailed = result.failed)
    }

    /**
     * 못 지운 번호만 다시 지운다. 조건은 처음에 이미 모두 통과한 글이라 다시 보지 않는다.
     * 단 "원글 확인 필요"(원글을 못 읽어 조건을 확인하지 못한 댓글, [DeleteFailures.postChecks])는 원글부터 다시 본다.
     * 또 못 지운 것은 다시 못 지움으로 남는다.
     */
    private suspend fun performRetryDeletion(cleaner: CleanerPort, initialTask: DeleteTaskProgress) {
        val type = initialTask.deleteType
        val galleryName = initialTask.galleryMap[RETRY_FAILED_GALLERY] ?: retryJobName(initialTask.deleteType)
        val itemLabel = if (type == "posting") "글" else "댓글"
        val numbers = initialTask.retryPostNumbers
        var deleted = 0
        var skipped = 0
        currentGalleryCaptchaSolved = 0
        currentGalleryFailed = 0
        val total = numbers.size
        _totalCount.value = 1
        _deletedCount.value = 0
        _currentGallery.value = galleryName
        startGalleryLog(galleryName, itemLabel, total)
        for (postNo in numbers) {
            currentCoroutineContext().ensureActive()
            // "조건 확인 필요" 글은 글을 다시 열어 추천·댓글·조회 조건을 본다: 지울 글일 때만 지우고, 남길 글이면 남기고, 또 못 열면 못 지움.
            val countUrl = initialTask.failures.countChecks[postNo]?.takeIf { type == "posting" }
            val countKeep = countUrl?.let { keepsForCountConditions(cleaner, initialTask, postNo, it) }
            // "원글 확인 필요" 댓글은 원글부터 다시 읽는다: 내 글(지워진 글 포함)일 때만 지우고, 남의 글이면 남기고, 또 못 읽으면 못 지움.
            val checkUrl = initialTask.failures.postChecks[postNo]?.takeIf { type == "comment" }
            val writer = checkUrl?.let {
                delay(timing.postRequestDelayMillis)
                logSink.addLog("Service", "다시 시도 전 원글 작성자 확인 중 - postNo: $postNo")
                readingPost { cleaner.getPostWriterUid(it) }
            }
            val removed: Boolean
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
                    settleEarlier(type, postNo, deleted = false)
                    logSink.addLog("Delete", "$galleryName: $postNo 남의 글에 단 댓글이라 남김")
                }
                removed = false
            } else if (countUrl != null && countKeep != false) {
                if (countKeep == null) {
                    if (stopsAfterFailure()) return
                    recordFailure(initialTask, postNo, DeleteResult.Failed, countCheck = countUrl)
                    logSink.addLog("Delete", "$galleryName: $postNo 글을 또 못 열어 못 지움")
                } else {
                    failureStreak = 0
                    clearFailure(type, postNo)
                    settleEarlier(type, postNo, deleted = false)
                    logSink.addLog("Delete", "$galleryName: $postNo 조건에 맞아 남김")
                }
                removed = false
            } else {
                markCaptchaDeletionAttemptStarted()
                // 원래 작업에서 그 갤러리를 삭제 제한 말머리 "삭제"로 답했으면 확인을 넣는다.
                val confirm = initialTask.deleteQuestionPosts ||
                    type == "posting" && restrictedPosts.allows(initialTask.failures.galleries[postNo])
                var result = cleaner.deletePost(postNo, type, solveCaptcha = false, deleteQuestionPosts = confirm)
                if (result is DeleteResult.Error && isCaptchaError(result.message)) {
                    result = handleCaptcha(cleaner, postNo, type, confirm) ?: return
                    if (result is DeleteResult.Success) currentGalleryCaptchaSolved++
                }
                if (result is DeleteResult.Success) {
                    failureStreak = 0
                    clearFailure(type, postNo)
                    settleEarlier(type, postNo, deleted = true)
                    recordSuccessfulDeletionForCaptchaEstimate()
                } else {
                    if (!isRequestFailure(result)) failureStreak = 0 else if (stopsAfterFailure(result)) return
                    captchaDeleteAttemptStartedAt = 0L
                    // 삭제 제한 말머리 글로 답이 와도 못 지움(거절)으로 남긴다. 조건으로 남긴 글이 아니다.
                    // 원글·조건을 확인한 뒤 삭제만 실패했으면 다음 다시 시도도 원글·조건부터 본다(표시를 그대로 둔다).
                    recordFailure(initialTask, postNo, result, restrictedFails = true, postCheck = checkUrl, countCheck = countUrl)
                    logSink.addLog("Delete", "$galleryName: $postNo 다시 시도했지만 못 지움")
                }
                removed = result is DeleteResult.Success
            }
            if (removed) {
                deleted++
                deletionSpeedDeletedCount++
            } else {
                skipped++
                deletionSpeedSkippedCount++
            }
            if (!updateTask { if (removed) it.copy(totalDeleted = it.totalDeleted + 1) else it.copy(totalSkipped = it.totalSkipped + 1) }) return
            _progress.value = (deleted + skipped).toFloat() / total.coerceAtLeast(1)
            updateGalleryProgressLog(galleryProgressMessage(deleted, skipped, total))
            delay(timing.postRequestDelayMillis)
        }
        currentCoroutineContext().ensureActive()
        completeGalleryLog(galleryName, itemLabel, deleted, skipped, total)
        _deletedCount.value = 1
        completeDeletion(initialTask, currentTask?.totalDeleted ?: return)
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
                    result = handleCaptcha(cleaner, postNo, "posting", true) ?: return null
                    // 이 경로는 진행 줄을 다시 쓰지 않아, 풀린 뒤에도 "2Captcha 해결 중 (n/3)"이 남지 않게 바꿔 둔다.
                    updateGalleryProgressLog("✅ 캡챠 해결 완료 - 삭제 재개")
                }
                if (result is DeleteResult.Success) {
                    deleted += postNo
                    settleEarlier("posting", postNo, deleted = true)
                    deletionSpeedDeletedCount++
                    failureStreak = 0
                    recordSuccessfulDeletionForCaptchaEstimate()
                } else {
                    failed += postNo
                    captchaDeleteAttemptStartedAt = 0L
                    if (!isRequestFailure(result)) failureStreak = 0 else if (stopsAfterFailure(result)) return null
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

    /** 작업 마무리. 이어서 할 단계가 있으면 같은 코루틴에서 바로 넘어가 삭제 중 상태(포그라운드 서비스)가 끊기지 않게 한다. */
    private suspend fun completeDeletion(
        initialTask: DeleteTaskProgress,
        phaseDeleted: Int,
        restrictedFailed: List<String> = emptyList()
    ) {
        val cleaner = cleaner ?: return
        // 작업을 끝내기 전에 삭제로 답한 저장분을 남김없이 지운다.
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
        if (retried > 0 && !updateTask { it.copy(totalDeleted = totalDeleted).countingRestricted(retried) }) return
        val completedTask = currentTask
        // 글 단계가 아닐 때 지운 저장분은 기록의 앞 단계 글 수에 더해 두었다.
        val carried = completedTask ?: initialTask
        val deletedPosts = carried.carriedDeletedPosts + if (initialTask.deleteType == "posting") totalDeleted else 0
        val deletedComments = carried.carriedDeletedComments + if (initialTask.deleteType == "comment") totalDeleted else 0
        val followUp = completedTask?.followUp
        if (followUp != null) {
            val job = currentCoroutineContext()[Job]
            currentCoroutineContext().ensureActive()
            // 중단·일시정지·키 변경(updateTask)과 엇갈리지 않게 같은 잠금 안에서 최신 작업을 확인하고 바꾼다.
            val next = lockOn(this) {
                val latest = currentTask
                // 사용자가 멈췄거나 일시정지됐으면 다음 단계로 넘어가지 않는다.
                if (latest == null || latest.id != completedTask.id || latest.state != DeleteTaskState.RUNNING) return
                val next = followUp.copy(
                    loginId = latest.loginId,
                    twoCaptchaApiKey = latest.twoCaptchaApiKey,
                    recordGuestbookLog = latest.recordGuestbookLog,
                    carriedDeletedPosts = deletedPosts,
                    carriedDeletedComments = deletedComments,
                    carriedKept = latest.carriedKept + latest.itemCounts().kept,
                    failures = latest.failures,
                    state = DeleteTaskState.RUNNING
                )
                currentTask = next
                // 다음 단계도 같은 작업이라 답·저장분을 이어 쓴다.
                restrictedPosts.claim(next.id, keep = true, next.loginId)
                // 키 등록과 엇갈려 옛 키로 되돌리지 않게 같은 잠금 안에서 적용한다.
                applyTaskSettings(next)
                next
            }
            // 멈춤 요청이 이미 삭제 중 표시를 껐으면 다시 켜지 않는다. 켜면 작업 없이 삭제 중으로 남는다.
            lockOn(deleteJobLock) {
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
        lockOn(this) { currentTask = null }
        finishing = FinishingRun(initialTask, carried, deletedPosts, deletedComments)
        // 지울 것은 다 지웠다. 뒤이은 방명록 기록 중에 멈추거나 앱이 꺼져도 멈춤으로 알리지 않는다.
        stopTrace?.save(null)
        cleaner.clearPostData()
        if (initialTask.recordGuestbookLog) {
            updateDeleteProgressStatus("📝 방명록 가동 기록 작성 중")
            val logged = try {
                // 지울 것은 다 지웠으니 이 단계에서 멈추거나 앱이 꺼져도 결과·"다시 시도" 목록은 남긴다.
                cleaner.recordCleanerRunGuestbookLog(
                    deletedPosts,
                    deletedComments,
                    onProgress = { message ->
                        if (message.isGuestbookProblemLog()) addLogMessage(message)
                    }
                )
            } catch (e: CancellationException) {
                finishRun()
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
        finishRun()
    }

    /** [completeDeletion]의 마무리: 결과·완료 표시·알림. 방명록 기록 단계에서 멈춰도 부른다. */
    private fun finishRun() {
        val run = finishing ?: return
        finishing = null
        val carried = run.task
        val initialTask = run.initialTask
        val deletedPosts = run.deletedPosts
        val deletedComments = run.deletedComments
        val failures = carried.failures
        val savedOnly = initialTask.restrictedPostNumbers.isNotEmpty()
        val own = DeleteRunResult(
            loginId = carried.loginId,
            counts = com.dccleaner.app.model.DeleteItemCounts(
                deleted = deletedPosts + deletedComments,
                skipped = carried.carriedKept + carried.itemCounts().kept + failures.total,
                failed = failures.total
            ),
            failures = failures, unreadGalleries = unreadGalleries, uncheckedKept = uncheckedKept
        )
        val earlier = earlierResult
        // 저장분만 지운 작업은 앞 결과에 더해 보인다. 다시 시도는 이번 결과만 보이고, 못 지운 이유만 앞 결과에 새로 적어 둔다.
        val result = if (savedOnly) earlier ?: own else own
        earlierResult = if (initialTask.retryPostNumbers.isEmpty() || earlier == null) result
            else earlier.copy(counts = earlier.counts.copy(failed = failures.total), failures = failures)
        _runResult.value = result
        // 함께 지우기면 단계 순서대로 종류별 수. 앞 단계가 0개를 지웠으면 이어진 작업인지 알 수 없어 합계로 보인다.
        val summary = deleteDoneBody(result.counts, byKind = when {
            savedOnly || carried.carriedDeletedPosts + carried.carriedDeletedComments == 0 -> null
            initialTask.deleteType == "posting" -> listOf("댓글" to deletedComments, "글" to deletedPosts)
            else -> listOf("글" to deletedPosts, "댓글" to deletedComments)
        }) + (if (result.unreadGalleries > 0) " · ${unreadGalleriesNote(result.unreadGalleries)}" else "") +
            (if (result.uncheckedKept > 0) " · ${uncheckedKeptNote(result.uncheckedKept)}" else "")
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
        // 다시 시도의 건너뜀에는 저장분이 들어 있지 않아 빼지 않는다.
        if (retryPostNumbers.isNotEmpty()) (if (deleteType == "posting") this else copy(carriedDeletedPosts = carriedDeletedPosts + count))
        else if (deleteType == "posting") copy(totalSkipped = (totalSkipped - count).coerceAtLeast(0))
        else copy(carriedDeletedPosts = carriedDeletedPosts + count, carriedKept = (carriedKept - count).coerceAtLeast(0))

    private fun phaseLabel(deleteType: String): String = if (deleteType == "posting") "게시글" else "댓글"

    /**
     * 추천·댓글·조회 기준으로 남길 글이면 true, 지울 글이면 false. 글을 못 열었으면 null(남기되 실패로 센다).
     * 기준 값이 없으면 남긴다(지우지 않는 쪽).
     * 지난번에 남기며 기억한 값이 지금 기준을 넘으면 글을 열지 않는다([keptByMemory]). 요청 간격은 그대로다.
     */
    private suspend fun keepsForCountConditions(
        cleaner: CleanerPort, task: DeleteTaskProgress, postNo: String, postUrl: String? = cleaner.getPostUrl(postNo)
    ): Boolean? {
        val owner = cleaner.getUserId()
        if (keptByMemory(host.keptCounts(owner, postNo), minRecommendToKeep, minCommentToKeep, minViewToKeep)) {
            logSink.addLog("Service", "지난번에 조건으로 남긴 글 - 확인 없이 남김 - postNo: $postNo")
            return true
        }
        postUrl ?: return true
        delay(timing.postRequestDelayMillis)
        logSink.addLog("Service", "글 상세 정보 확인 중 - postNo: $postNo")
        val details = readingPost { cleaner.getPostDetails(postUrl) } ?: return null
        if (!details.hasCountsRequiredBy(task.recommendFilterEnabled, task.commentFilterEnabled, task.viewFilterEnabled)) {
            uncheckedKept++
            earlierResult = earlierResult?.let { it.copy(uncheckedKept = it.uncheckedKept + 1) }
            return true
        }
        val keep = keepsForCounts(details.recommendCount, details.commentCount, details.viewCount, minRecommendToKeep, minCommentToKeep, minViewToKeep)
        if (keep) host.rememberCounts(owner, postNo,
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
                if (host.isOthersPost(owner, postUrl)) return false
                delay(timing.postRequestDelayMillis)
                logSink.addLog("Service", "글 작성자 UID 확인 중 - postNo: $postNo")
                val writerUid = readingPost { cleaner.getPostWriterUid(postUrl) } ?: return null
                // 글쓴이 코드가 빈 글(유동 글 등)은 남의 글이다.
                if (writerUid.isEmpty()) return false
                if (writerUid != owner) host.rememberOthersPost(owner, postUrl)
                return writerUid == owner
            }
        }
        return false
    }

    /** 못 지운 글을 이유와 함께 적는다(조건으로 남긴 삭제 제한 말머리 글은 빼고). 같은 번호는 한 번만(다시 처리했으면 이번 이유로). */
    private fun recordFailure(
        task: DeleteTaskProgress, postNo: String, result: DeleteResult, restrictedFails: Boolean = false, postCheck: String? = null,
        countCheck: String? = null
    ) {
        clearFailure(task.deleteType, postNo)
        val reason = failReasonOf(result) ?: (if (restrictedFails) FailReason.REFUSED else return)
        val gallery = if (task.deleteType == "posting") cleaner?.getPostUrl(postNo)?.let(::gallogPostGalleryId) else null
        // 갤러리 줄의 건너뜀도 이번에 다시 늘었으니 못 지움도 같이 센다(목록을 다시 받으면 둘 다 0부터).
        currentGalleryFailed++
        updateTask { it.copy(failures = it.failures.adding(task.deleteType, postNo, reason, task.deleteQuestionPosts, gallery, postCheck, countCheck)) }
    }

    /** 추천·댓글·조회 조건을 보려고 글을 못 연 글을 못 지움으로 세고 글 주소를 남긴다(다시 시도가 글부터 다시 연다). */
    private suspend fun recordUncheckedPost(cleaner: CleanerPort, task: DeleteTaskProgress, postNo: String) {
        val postUrl = cleaner.getPostUrl(postNo) ?: return
        logSink.addLog("Service", "글을 못 열어 못 지움(조건 확인 필요) - postNo: $postNo")
        recordFailure(task, postNo, DeleteResult.Failed, countCheck = postUrl)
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
        } else if (type == "posting" && postNo in failures.countChecks) {
            updateTask { it.copy(failures = it.failures.copy(countChecks = it.failures.countChecks - postNo)) }
        }
    }

    /** 번호만 지우는 작업이 앞 결과의 글 하나를 처리했다(지웠거나 남기기로 함). 앞 결과의 전체 수는 그대로고 못 지움·남김에서 옮겨 간다. */
    private fun settleEarlier(type: String, postNo: String, deleted: Boolean) {
        val earlier = earlierResult ?: return
        val moved = if (deleted) 1 else 0
        val failures = earlier.failures.removing(type, postNo)
        earlierResult = earlier.copy(
            counts = com.dccleaner.app.model.DeleteItemCounts(
                deleted = earlier.counts.deleted + moved, skipped = (earlier.counts.skipped - moved).coerceAtLeast(0), failed = failures.total),
            failures = failures
        )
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
            postChecks = if (type == "comment") postChecks - postNo else postChecks,
            countChecks = if (type == "posting") countChecks - postNo else countChecks
        )
    }

    private fun DeleteFailures.adding(type: String, postNo: String, reason: FailReason, confirm: Boolean, gallery: String?,
        postCheck: String? = null, countCheck: String? = null) = copy(
        postNumbers = if (type == "posting") postNumbers + postNo else postNumbers,
        commentNumbers = if (type == "posting") commentNumbers else commentNumbers + postNo,
        network = network + if (reason == FailReason.NETWORK) 1 else 0,
        refused = refused + if (reason == FailReason.REFUSED) 1 else 0,
        captcha = captcha + if (reason == FailReason.CAPTCHA) 1 else 0,
        confirmRestricted = confirmRestricted || (type == "posting" && confirm),
        reasons = reasons + ("$type:$postNo" to reason.name),
        galleries = if (gallery != null) galleries + (postNo to gallery) else galleries,
        postChecks = if (postCheck != null) postChecks + (postNo to postCheck) else postChecks,
        countChecks = if (countCheck != null) countChecks + (postNo to countCheck) else countChecks,
        keepCounts = if (countCheck != null) listOf(minRecommendToKeep, minCommentToKeep, minViewToKeep) else keepCounts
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
        var timedOut = false
        val selected = host.regexSelects(regexText, cleaner.getPostText(postNo), negate, mayBeCut = task.deleteType == "comment") { timedOut = true }
            ?: return true
        if (timedOut) logSink.addLog("Service", "정규식 판정 시간 초과 - 남김 - postNo: $postNo")
        return !selected
    }

    private suspend fun handleCaptcha(
        cleaner: CleanerPort,
        postNo: String,
        deleteType: String,
        deleteQuestionPosts: Boolean
    ): DeleteResult? {
        var captchaSolved = false
        val maxRetries = if (_isTwoCaptchaConfigured.value) 3 else 0
        var accountProblem = false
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
                if (!isCaptchaError(deleteResult.message)) return deleteResult
                // 잔액 0·키 오류는 다시 풀어도 같다: 첫 실패에 알리고 이 작업에서는 2Captcha를 끄고 직접 풀게 한다.
                if (deleteResult.message == CAPTCHA_ACCOUNT_PROBLEM) {
                    accountProblem = true
                    turnOffTwoCaptchaForTask()
                    break
                }
                if (retryCount < maxRetries) {
                    updateDeleteProgressStatus("⚠️ 2captcha 실패 - 재시도 중... ($retryCount/$maxRetries)")
                    delay(timing.captchaRetryDelayMillis)
                }
            } else {
                break
            }
        }

        if (!captchaSolved && deleteResult is DeleteResult.Error) {
            // 이번에 2Captcha로 풀어 봤을 때만 "3번 실패"라고 한다.
            if (accountProblem) {
                updateDeleteProgressStatus("⚠️ $TWO_CAPTCHA_ACCOUNT_NOTICE · 캡챠를 직접 풀어 주세요")
            } else if (retryCount > 0) {
                updateDeleteProgressStatus("⚠️ 2captcha 3번 실패 - 수동 해결 필요")
            } else {
                updateDeleteProgressStatus("⚠️ 캡챠 감지됨 - 수동 해결 필요")
            }
            // 돌아옴은 캡챠를 알리기 전부터 센다(알리고 저장하는 사이 돌아와도 놓치지 않게).
            var seenReturns = host.screenReturns
            _captchaFlag.value = true
            _captchaEpisode.value = maxOf(currentTimeMillis(), _captchaEpisode.value + 1)
            _showCaptchaDialog.value = true
            _nextCaptchaEstimatedTimeLeft.value = 0L
            if (!pauseCurrentTask(
                    DeleteTaskState.CAPTCHA_REQUIRED,
                    CAPTCHA_NOTICE_BODY,
                    notify = false
                )
            ) return null
            notifier.notify(CAPTCHA_NOTICE_TITLE, if (accountProblem) "$TWO_CAPTCHA_ACCOUNT_NOTICE · $CAPTCHA_NOTICE_BODY" else CAPTCHA_NOTICE_BODY)
            // 캡챠 창이 떠 있는 동안 같은 대상을 가끔 다시 지워 본다(갤로그에서 풀었으면 캡챠 없이 지워진다).
            // 간격은 captchaRecheckDue: 앱으로 돌아온 순간 · 보는 중 10초 · 뒤에 있으면 30초 · 30분 뒤엔 돌아올 때만.
            val shownAt = currentTimeMillis()
            var lastTryAt = shownAt
            var loginReplies = 0
            lockOn(methodSpeedCaptchaWait) { methodSpeedCaptchaWait.start(shownAt) }
            try {
                while (_captchaFlag.value && currentCoroutineContext().isActive) {
                    delay(timing.captchaPollDelayMillis)
                    val foreground = host.foreground
                    val now = currentTimeMillis()
                    val returns = host.screenReturns
                    val due = captchaRecheckDue(now - shownAt, now - lastTryAt, foreground, justReturned = returns != seenReturns)
                    seenReturns = returns
                    if (!due || !_captchaFlag.value) continue
                    // 한 번만 시도한다(평소 삭제의 실패 뒤 10초 재시도를 하면 뒤에 있을 때도 10초마다 요청이 나간다).
                    // 간격은 시도가 끝난 때부터 잰다.
                    val retry = try {
                        cleaner.deletePostOnce(postNo, deleteType, deleteQuestionPosts = deleteQuestionPosts)
                    } finally { lastTryAt = currentTimeMillis() }
                    // 캡챠가 풀렸다고 확실히 알 때만 이어 간다: 지워졌거나, 디시가 이 대상에 확정 답(삭제 확인·실패 응답)을 줬을 때.
                    // 네트워크 끊김·로그인 만료·빈 응답은 같은 대상을 다음 확인 때 다시 해 본다(못 지움으로 넘기지 않는다).
                    // 그사이 키를 넣었으면 루프를 나가 아래에서 같은 대상을 자동으로 푼다.
                    // 로그인이 잠깐 풀린 것은 앱이 다시 로그인해 돌아온다. 이어서 거듭 풀렸다고 하면 캡챠를 풀어도 안 이어지니 멈추고 알린다.
                    loginReplies = if (retry is DeleteResult.Error && "로그인" in retry.message) loginReplies + 1 else 0
                    if (loginReplies >= FAILURE_STREAK_LIMIT && _captchaFlag.value) {
                        _captchaFlag.value = false
                        _showCaptchaDialog.value = false
                        stopForLoginLost()
                        return null
                    }
                    if (!captchaRecheckSettled(retry)) continue
                    // 그사이 키를 넣어 이미 재개했어도 이번 결과가 같은 대상의 결과라 그대로 쓴다.
                    if (_captchaFlag.value) {
                        _captchaFlag.value = false
                        _showCaptchaDialog.value = false
                        resetCaptchaEstimateCycle()
                        if (!updateTask { it.copy(state = DeleteTaskState.RUNNING) }) return null
                        updateDeleteProgressStatus("✅ 캡챠가 풀려 이어서 지워요")
                    }
                    return retry
                }
            } finally {
                lockOn(methodSpeedCaptchaWait) { methodSpeedCaptchaWait.end(currentTimeMillis()) }
            }
            if (currentCoroutineContext().isActive && !_captchaFlag.value) {
                // 기다리는 동안 키를 등록했다: 처음 캡챠처럼 여러 번 시도하고, 그래도 안 되면 다시 직접 풀게 한다.
                delay(timing.captchaSettleDelayMillis)
                if (!updateTask { it.copy(state = DeleteTaskState.RUNNING) }) return null
                return handleCaptcha(cleaner, postNo, deleteType, deleteQuestionPosts)
            }
            return null
        }
        return deleteResult
    }

    /** 2Captcha 잔액·키 문제: 이 작업(다음 단계 포함)에서는 2Captcha를 끄고 직접 풀게 한다. 기기에 저장한 키는 그대로다. */
    private fun turnOffTwoCaptchaForTask() {
        updateTask { it.copy(twoCaptchaApiKey = "") }
        cleaner?.restore2CaptchaKey("")
        _isTwoCaptchaConfigured.value = false
        resetCaptchaEstimateCycle()
        addLogMessage("⚠️ $TWO_CAPTCHA_ACCOUNT_NOTICE · 이번 작업은 캡챠를 직접 풀어요")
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

/** 초고속으로 바꾸려고 멈춘 일반 삭제의 멈춘 까닭. */
internal const val HAND_OFF_PAUSE_MESSAGE = "초고속 삭제로 바꾸려고 멈췄어요"
/** 삭제·확인 요청이 연달아 이만큼 실패하면 멈춘다(로그인 풀림·차단·연결 끊김에 남은 것을 모두 못 지움으로 넘기지 않게). */
internal const val FAILURE_STREAK_LIMIT = 3
/** 갤로그는 열리는데 삭제·확인만 연달아 이만큼 실패하면 그 글들만의 일이 아닌 것으로 보고 멈춘다. */
internal const val FAILURE_STREAK_MAX = 10
/** 일반 삭제가 지금 답을 기다리는 것. 다른 기능의 막힘을 삭제 화면이 제 것으로 알리지 않게 한다. */
internal enum class DeleteWait { NONE, POST, GALLOG, OFFLINE }
internal val deleteWait = MutableStateFlow(DeleteWait.NONE)
/** 갤로그 막힘(한 번에 약 20분)을 잇달아 기다리는 횟수. 넘으면 멈춘다. */
internal const val GALLOG_BLOCK_WAITS = 3
/** 목록 줄을 읽지 못해 건너뛴 갤러리의 결과 글자(끝 화면 "갤러리별 결과"에 빨갛게 보인다). */
internal const val UNREADABLE_GALLERY_RESULT = "목록을 읽지 못해 건너뜀"
/** 목록 한 쪽을 못 받았을 때 더 받아 보는 횟수(갤로그 막힘이 아닐 때). [outageDelayMillis]로 쉬어 모두 약 5분 반. */
internal const val LIST_READ_RETRIES = 9
/** 받긴 했는데 목록이 비었거나 줄을 못 읽었을 때 더 받아 보는 횟수. */
internal const val EMPTY_LIST_RETRIES = 2
/** "연결되면 이어서 지워요"라고 하며 오래 기다린 뒤 멈출 때, 못 읽은 곳 뒤에 붙인다. */
internal const val CHECK_CONNECTION_HINT = " 인터넷 연결을 확인해 주세요."
internal const val BOARD_BLOCKED_PAUSE_MESSAGE = "디시가 오래 막고 있어서 멈췄어요. $RESTART_HINT."
internal const val FAILURE_STREAK_PAUSE_MESSAGE = "연결이 끊겼거나 로그인이 풀려서 멈췄어요. $RESTART_HINT."
/** 2Captcha가 잔액 0·키 오류로 답했을 때 알리는 말(캡챠 화면도 이 말이 로그에 있으면 보인다). */
const val TWO_CAPTCHA_ACCOUNT_NOTICE = "2Captcha 잔액·키를 확인해 주세요"
/** 삭제 중 로그인이 풀려 멈췄을 때. */
const val LOGIN_LOST_STOP_MESSAGE = "로그인이 풀려 멈췄어요 · 다시 로그인한 뒤 시작해 주세요"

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

/** "N일 지난 것만"에서 끝 쪽부터 읽다가 남은 쪽이 모두 N일 안 된 것이라 멈출 때 남기는 한 줄. */
fun olderDaysStopMessage(days: Int, itemLabel: String): String =
    "📅 ${days}일 지난 ${itemLabel}은 다 확인했어요. 최근 ${days}일 ${itemLabel}은 그대로 둬요"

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

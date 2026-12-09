package com.dccleaner.app.runtime

import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.model.DeleteTaskProgress
import com.dccleaner.app.model.DeleteTaskState
import com.dccleaner.app.network.CleanerPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

class DccleanerTaskController(
    deleteTaskStore: DeleteTaskStorePort,
    logSink: RuntimeLogSink = NoOpRuntimeLogSink,
    notifier: RuntimeNotifier = NoOpRuntimeNotifier,
    timing: DccleanerExecutionTiming = DccleanerExecutionTiming(),
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
) {
    private val engine = DccleanerExecutionEngine(
        deleteTaskStore = deleteTaskStore,
        logSink = logSink,
        notifier = notifier,
        scope = scope,
        timing = timing
    )

    val isDeleting = engine.isDeleting
    val isCompleted = engine.isCompleted
    val progress = engine.progress
    val currentGallery = engine.currentGallery
    val currentGalleryEstimatedTimeLeft = engine.currentGalleryEstimatedTimeLeft
    val currentDeletionSpeedPerHour = engine.currentDeletionSpeedPerHour
    val speedSampleCount = engine.speedSampleCount
    val methodSpeedPerHour = engine.methodSpeedPerHour
    val nextCaptchaEstimatedTimeLeft = engine.nextCaptchaEstimatedTimeLeft
    val isTwoCaptchaConfigured = engine.isTwoCaptchaConfigured
    val currentTaskLoginId = engine.currentTaskLoginId
    val currentDeleteType = engine.currentDeleteType
    val itemCounts = engine.itemCounts
    val runResult = engine.runResult
    val stopReason = engine.stopReason
    val deletedCount = engine.deletedCount
    val totalCount = engine.totalCount
    val deleteLog = engine.deleteLog
    val errorMessage = engine.errorMessage
    val showCaptchaDialog = engine.showCaptchaDialog
    val captchaEpisode = engine.captchaEpisode
    val restrictedPending = engine.restrictedPending
    val restrictedSnapshot = engine.restrictedSnapshot
    val captchaFlag = engine.captchaFlag

    fun setCleaner(cleaner: CleanerPort) = engine.setCleaner(cleaner)
    fun restoreRestricted(snapshot: com.dccleaner.app.model.RestrictedSnapshot) = engine.restoreRestricted(snapshot)
    fun clearError() = engine.clearError()
    fun clearLogs() = engine.clearLogs()
    fun getCurrentTaskLoginId(): String = engine.getCurrentTaskLoginId()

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
    ) = engine.startDeletion(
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
        recordGuestbookLog = recordGuestbookLog,
        followUp = followUp,
        restrictedPostNumbers = restrictedPostNumbers,
        continuesJob = continuesJob,
        dateRecentOnly = dateRecentOnly,
        postContentRegexNegate = postContentRegexNegate,
        commentContentRegexNegate = commentContentRegexNegate
    )

    fun getCurrentTaskId(): String? = engine.getCurrentTaskId()
    fun resumeDeletion(task: DeleteTaskProgress) = engine.resumeDeletion(task)
    fun stopDeletion(preserveTask: Boolean = false) = engine.stopDeletion(preserveTask)
    fun interruptDeletion(
        state: DeleteTaskState = DeleteTaskState.INTERRUPTED,
        message: String = APP_CLOSED_PAUSE_MESSAGE,
        notify: Boolean = true
    ) = engine.pauseDeletion(state, message, notify = notify)
    fun resolveCaptcha() = engine.resolveCaptcha()
    /** 삭제 제한 말머리 글 답. [gallery]가 RESTRICTED_ALL_GALLERIES면 이번 작업의 모든 갤러리. */
    fun answerRestricted(gallery: String, delete: Boolean) = engine.answerRestricted(gallery, delete)
    fun useTwoCaptchaKey(key: String) = engine.useTwoCaptchaKey(key)
    suspend fun stopForHandOff() = engine.stopForHandOff()

    fun close() {
        if (engine.isDeleting.value) {
            engine.pauseDeletion(
                state = DeleteTaskState.INTERRUPTED,
                message = APP_CLOSED_PAUSE_MESSAGE,
                notify = true
            )
        }
        engine.close()
        scope.cancel()
    }
}

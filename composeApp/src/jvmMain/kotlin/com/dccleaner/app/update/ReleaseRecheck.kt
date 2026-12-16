package com.dccleaner.app.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 새 버전 확인을 한 번에 하나만 돌린다. 다시 확인 신호(앱·창으로 돌아옴)가 와도 돌던 확인을 끊지 않는다
 * (3.0.0은 끊긴 확인도 확인한 것으로 쳐서 1시간 동안 새 버전 안내가 안 떴다). 성공한 지 [ReleaseVersionChecker.RECHECK_MILLIS] 안이면 건너뛰고,
 * 실패(한도 초과·서버 오류·오프라인)하면 [RETRY_AFTER_FAILURE_MILLIS] 뒤 신호 때 다시 본다(신호마다 요청하지 않게). [scope]의 스레드(화면 스레드)에서만 부른다.
 */
class ReleaseRecheck(
    private val scope: CoroutineScope,
    private val fetch: suspend () -> String? = ReleaseVersionChecker::fetchLatestVersion,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var job: Job? = null
    private var lastSuccessAt: Long? = null
    private var lastFailureAt: Long? = null

    /** 확인할 차례면 시작한다. [onChecking]은 확인 중 표시, [onVersion]은 받은 버전. */
    fun request(onChecking: (Boolean) -> Unit, onVersion: (String) -> Unit) {
        if (job?.isActive == true || !ReleaseVersionChecker.shouldRecheck(lastSuccessAt, now())) return
        if (lastFailureAt?.let { now() - it < RETRY_AFTER_FAILURE_MILLIS } == true) return
        onChecking(true)
        job = scope.launch {
            try {
                // 실패하면 앞서 안 값을 그대로 둔다.
                val version = fetch()
                if (version == null) lastFailureAt = now() else { lastSuccessAt = now(); lastFailureAt = null; onVersion(version) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                lastFailureAt = now()
            } finally {
                onChecking(false)
            }
        }
    }

    companion object {
        const val RETRY_AFTER_FAILURE_MILLIS = 10 * 60 * 1000L
    }
}

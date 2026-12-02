package com.dccleaner.app.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.proxy.SupabaseProxyCleanerBackend
import com.dccleaner.app.runtime.NoticeScreen
import com.dccleaner.app.runtime.ScreenInView
import com.dccleaner.app.storage.AndroidProxyCleanerStorage
import com.dccleaner.app.ui.proxy.proxyJobFinishedMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * 초고속 삭제는 서버에서 돌아 앱을 꺼도 계속된다. 끝났다는 알림을 주려고 작업이 도는 동안
 * JobScheduler 최소 주기(약 15분)마다 서버 상태를 한 번 확인한다. 앱이 켜져 있으면 화면이 먼저 알아채고 [finished]를 부른다.
 */
object ProxyJobWatcher {
    private const val JOB_ID = 7301
    private const val PREFS = "proxy_job_watch"
    private const val KEY_JOB = "job_id"
    private const val KEY_ACCOUNT = "account_id"
    private const val KEY_RESTRICTED = "restricted_notified"
    private const val PERIOD_MILLIS = 15 * 60 * 1000L

    fun watch(context: Context, jobId: String, accountId: String?) {
        val prefs = prefs(context)
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (prefs.getString(KEY_JOB, null) == jobId && scheduler.getPendingJob(JOB_ID) != null) return
        val editor = prefs.edit().putString(KEY_JOB, jobId).putString(KEY_ACCOUNT, accountId)
        if (prefs.getString(KEY_JOB, null) != jobId) editor.remove(KEY_RESTRICTED)
        editor.apply()
        // 재부팅 뒤까지 남기기(setPersisted)는 부팅 알림 권한이 있어야 해서 쓰지 않는다(그 권한은 Play 보호 경고로 뺌, 넣으면 예약할 때 앱이 죽음).
        // 재부팅하면 감시가 멈추고, 앱을 다시 열 때 화면이 작업을 보고 다시 건다. 예약이 실패해도 알림만 못 줄 뿐이라 앱을 멈추지 않는다.
        runCatching {
            scheduler.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(context, ProxyJobCheckService::class.java))
                    .setPeriodic(PERIOD_MILLIS)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build()
            )
        }
    }

    /** 감시하던 작업이 끝났으면 알림을 띄우고(초고속 삭제 화면을 보고 있지 않을 때만) 감시를 멈춘다. 다른 작업이면 무시한다. */
    fun finished(context: Context, job: ProxyJob, notify: Boolean) {
        if (prefs(context).getString(KEY_JOB, null) != job.id) return
        if (notify && !ScreenInView.showing(NoticeScreen.FAST_DELETE)) {
            DcCleanerNotifier(context).showCompletedNotification(proxyJobFinishedMessage(job))
            notifyRestricted(context, job)
        }
        stop(context)
    }

    /** 삭제 제한 말머리 글을 물을 갤러리가 새로 생겼으면 알린다. 감시하는 작업마다 같은 갤러리는 한 번만. */
    internal fun notifyRestricted(context: Context, job: ProxyJob) {
        val prefs = prefs(context)
        val notified = prefs.getStringSet(KEY_RESTRICTED, null).orEmpty()
        val new = job.restrictedPending.filter { it.key !in notified }
        if (new.isEmpty()) return
        prefs.edit().putStringSet(KEY_RESTRICTED, notified + new.map { it.key }).apply()
        DcCleanerNotifier(context).showRestrictedNotification(new.first().name)
    }

    fun stop(context: Context) {
        prefs(context).edit().clear().apply()
        context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
    }

    internal fun watchedJob(context: Context): Pair<String, String?>? =
        prefs(context).getString(KEY_JOB, null)?.let { it to prefs(context).getString(KEY_ACCOUNT, null) }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

class ProxyJobCheckService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // 예약 번호(감시 7301·충전 알림 7302)별로 도는 일. 시스템이 하나만 멈추라고 하면 그것만 끊는다.
    private val running = ConcurrentHashMap<Int, Job>()

    override fun onStartJob(params: JobParameters): Boolean {
        // 충전 신청서 알림 예약도 이 서비스로 받는다(Manifest에 서비스를 더 늘리지 않는다).
        if (params.jobId == ChargeReminder.JOB_ID) {
            running[params.jobId] = scope.launch {
                try { ChargeReminder.run(applicationContext, params.extras) }
                catch (_: Exception) {}
                finally { jobFinished(params, false) }
            }
            return true
        }
        val (jobId, accountId) = ProxyJobWatcher.watchedJob(this) ?: run {
            ProxyJobWatcher.stop(this)
            return false
        }
        running[params.jobId] = scope.launch {
            try {
                val backend = SupabaseProxyCleanerBackend(AndroidProxyCleanerStorage(applicationContext))
                val job = try {
                    // 서버 작업이 멈춰 정산이 밀린 작업은 잔고 조회가 서버에서 정산한다.
                    backend.latestJob(accountId)?.let {
                        if (it.needsSettlement) { backend.balance(); backend.latestJob(accountId) } else it
                    }
                } finally {
                    backend.close()
                }
                when {
                    job == null -> Unit
                    job.id != jobId -> ProxyJobWatcher.stop(applicationContext)
                    !job.isActive && !job.needsSettlement -> ProxyJobWatcher.finished(applicationContext, job, notify = true)
                    else -> ProxyJobWatcher.notifyRestricted(applicationContext, job)
                }
            } catch (_: Exception) {
                // 네트워크·세션 문제는 다음 주기에 다시 확인한다.
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running.remove(params.jobId)?.cancel()
        return true
    }
}

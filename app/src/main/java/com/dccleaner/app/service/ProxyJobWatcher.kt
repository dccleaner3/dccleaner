package com.dccleaner.app.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import com.dccleaner.app.dm.DmCheck
import com.dccleaner.app.dm.DmWatchService
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.proxy.SupabaseProxyCleanerBackend
import com.dccleaner.app.runtime.NoticeScreen
import com.dccleaner.app.runtime.ScreenInView
import com.dccleaner.app.runtime.proxyJobFinishedBody
import com.dccleaner.app.runtime.proxyJobFinishedTitle
import com.dccleaner.app.storage.AndroidProxyCleanerStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * 초고속 삭제는 서버에서 돌아 앱을 꺼도 계속된다. 끝났다는 알림을 주려고 작업이 도는 동안
 * JobScheduler 최소 주기(약 15분)마다 서버 상태를 한 번 확인한다. 앱이 켜져 있으면 화면이 먼저 알아채고 [finished]를 부른다.
 * 계정을 바꿔 여러 작업을 시작해도 작업마다 따로 지켜보고 각각 알린다(예약은 하나로 모두 확인).
 */
object ProxyJobWatcher {
    /** [ScreenInView.sendWhenHidden] 키: 초고속 삭제의 삭제 제한 말머리 질문 알림(일반 삭제 질문과 따로 지운다). */
    const val PROXY_RESTRICTED_NOTICE = "proxy_restricted"
    private const val JOB_ID = 7301
    private const val PREFS = "proxy_job_watch"
    // 작업마다 "watch:<작업 ID>" = 계정(모르면 빈 글자), "restricted:<작업 ID>" = 이미 알린 말머리 갤러리.
    internal const val WATCH = "watch:"
    internal const val RESTRICTED = "restricted:"
    // 예전 판(작업 하나만 기억)의 저장값. 업데이트 직후 한 번 새 형식으로 옮긴다.
    internal const val LEGACY_JOB = "job_id"
    internal const val LEGACY_ACCOUNT = "account_id"
    internal const val LEGACY_RESTRICTED = "restricted_notified"
    private const val PERIOD_MILLIS = 15 * 60 * 1000L

    fun watch(context: Context, jobId: String, accountId: String?) {
        prefs(context).edit().putString(WATCH + jobId, accountId.orEmpty()).apply()
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (scheduler.getPendingJob(JOB_ID) != null) return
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

    /**
     * 감시하던 작업이 끝났으면 결과 알림(초고속 삭제 화면을 보고 있지 않을 때만)과 남은 말머리 질문 알림을 보내고 감시를 멈춘다.
     * 지켜보지 않는 작업이면 무시한다.
     */
    fun finished(context: Context, job: ProxyJob, notify: Boolean, askRestricted: Boolean = !job.stoppedByBalance) {
        if (!prefs(context).contains(WATCH + job.id)) return
        if (notify) {
            if (!ScreenInView.showing(NoticeScreen.FAST_DELETE)) {
                DcCleanerNotifier(context).showProxyFinishedNotification(job.id, proxyJobFinishedTitle(job), proxyJobFinishedBody(job))
            }
            // 남은 개수를 다 써 끝났으면 앱도 충전한 뒤에야 묻는다.
            if (askRestricted) notifyRestricted(context, job)
        }
        forget(context, job.id)
    }

    /** 그 작업만 감시에서 뺀다. 남은 작업이 없으면 예약도 끈다. */
    internal fun forget(context: Context, jobId: String) {
        val prefs = prefs(context)
        prefs.edit().remove(WATCH + jobId).remove(RESTRICTED + jobId).apply()
        if (watchedJobs(prefs.all).isEmpty()) context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
    }

    /**
     * 삭제 제한 말머리 글을 물을 갤러리가 새로 생겼으면 알린다. 감시하는 작업마다 같은 갤러리는 한 번만.
     * 앱을 보고 있으면 질문 창이 이미 떠 있어 바로 알리지 않고, 답하지 않고 앱을 떠나면 그때 알린다(일반 삭제와 같게).
     * 그새 답하면 화면이 [PROXY_RESTRICTED_NOTICE]를 지운다.
     */
    internal fun notifyRestricted(context: Context, job: ProxyJob) {
        val prefs = prefs(context)
        val notified = prefs.getStringSet(RESTRICTED + job.id, null).orEmpty()
        val new = job.restrictedPending.filter { it.key !in notified }
        if (new.isEmpty()) return
        prefs.edit().putStringSet(RESTRICTED + job.id, notified + new.map { it.key }).apply()
        val notifier = DcCleanerNotifier(context.applicationContext)
        val name = new.first().name
        if (ScreenInView.foreground) ScreenInView.sendWhenHidden(PROXY_RESTRICTED_NOTICE) { notifier.showRestrictedNotification(name) }
        else notifier.showRestrictedNotification(name)
    }

    fun stop(context: Context) {
        prefs(context).edit().clear().apply()
        context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
    }

    /** 지켜보는 작업 ID → 계정. */
    internal fun watchedJobs(context: Context): Map<String, String?> = watchedJobs(prefs(context).all)

    private fun prefs(context: Context): SharedPreferences {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        legacyWatch(prefs.all)?.let { (jobId, accountId, notified) ->
            prefs.edit().putString(WATCH + jobId, accountId.orEmpty()).putStringSet(RESTRICTED + jobId, notified)
                .remove(LEGACY_JOB).remove(LEGACY_ACCOUNT).remove(LEGACY_RESTRICTED).apply()
        }
        return prefs
    }
}

/** 저장값에서 지켜보는 작업 ID → 계정(빈 글자면 모름). */
internal fun watchedJobs(stored: Map<String, *>): Map<String, String?> = stored.entries
    .filter { it.key.startsWith(ProxyJobWatcher.WATCH) }
    .associate { (key, value) -> key.removePrefix(ProxyJobWatcher.WATCH) to (value as? String)?.ifEmpty { null } }

/** 예전 판이 남긴 작업 하나(작업 ID, 계정, 알린 말머리 갤러리). 없으면 null. */
internal fun legacyWatch(stored: Map<String, *>): Triple<String, String?, Set<String>>? {
    val jobId = stored[ProxyJobWatcher.LEGACY_JOB] as? String ?: return null
    @Suppress("UNCHECKED_CAST")
    return Triple(jobId, stored[ProxyJobWatcher.LEGACY_ACCOUNT] as? String, (stored[ProxyJobWatcher.LEGACY_RESTRICTED] as? Set<String>).orEmpty())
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
        if (params.jobId == DmCheck.JOB_ID) {
            if (DmWatchService.justChecked()) return false
            running[params.jobId] = scope.launch {
                try { DmCheck.run(applicationContext) }
                catch (_: Exception) {}
                finally { jobFinished(params, false) }
            }
            return true
        }
        val watched = ProxyJobWatcher.watchedJobs(this)
        if (watched.isEmpty()) {
            ProxyJobWatcher.stop(this)
            return false
        }
        running[params.jobId] = scope.launch {
            try {
                val backend = SupabaseProxyCleanerBackend(AndroidProxyCleanerStorage(applicationContext))
                try {
                    for ((jobId, accountId) in watched) {
                        try {
                            // 서버 작업이 멈춰 정산이 밀린 작업은 잔고 조회가 서버에서 정산한다.
                            val job = backend.latestJob(accountId)?.let {
                                if (it.needsSettlement) { backend.balance(); backend.latestJob(accountId) } else it
                            }
                            when {
                                job == null -> Unit
                                // 그 계정에 새 작업이 생겼다(화면이 새 작업을 따로 건다).
                                job.id != jobId -> ProxyJobWatcher.forget(applicationContext, jobId)
                                !job.isActive && !job.needsSettlement -> ProxyJobWatcher.finished(applicationContext, job, notify = true,
                                    askRestricted = job.restrictedPending.isNotEmpty() && backend.balance() >= 1L)
                                else -> ProxyJobWatcher.notifyRestricted(applicationContext, job)
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // 한 작업의 네트워크·세션 문제로 다른 작업 확인을 건너뛰지 않는다. 다음 주기에 다시 확인한다.
                        }
                    }
                } finally {
                    backend.close()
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

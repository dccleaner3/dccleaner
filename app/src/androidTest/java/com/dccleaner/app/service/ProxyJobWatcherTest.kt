package com.dccleaner.app.service

import android.app.job.JobScheduler
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dccleaner.app.model.ProxyJob
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProxyJobWatcherTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scheduler = context.getSystemService(JobScheduler::class.java)

    private fun job(id: String, status: String) = ProxyJob(
        id = id, status = status, deleteType = "posting", reservedCount = 1_000, consumedCount = null,
        deletedCount = 3, skippedCount = 0, progress = 0f, galleriesDone = 0, galleriesTotal = 1,
        currentGallery = "", speedPerHour = 0, recentSpeedPerHour = 0, etaSeconds = 0, statusMessage = "",
        logTail = emptyList(), cancelRequested = false, error = null
    )

    @After fun tearDown() = ProxyJobWatcher.stop(context)

    @Test fun watchSchedulesPeriodicCheckUntilThatJobFinishes() {
        ProxyJobWatcher.watch(context, "job-a", "tester")
        val pending = scheduler.allPendingJobs.singleOrNull { it.service.className == ProxyJobCheckService::class.java.name }
        assertNotNull(pending)
        assertEquals(true, pending!!.isPeriodic)
        assertEquals(mapOf("job-a" to "tester"), ProxyJobWatcher.watchedJobs(context))

        // 지켜보지 않는 작업의 종료는 감시를 끊지 않는다.
        ProxyJobWatcher.finished(context, job("job-b", "completed"), notify = false)
        assertEquals(setOf("job-a"), ProxyJobWatcher.watchedJobs(context).keys)

        ProxyJobWatcher.finished(context, job("job-a", "completed"), notify = false)
        assertEquals(emptyMap<String, String?>(), ProxyJobWatcher.watchedJobs(context))
        assertNull(scheduler.allPendingJobs.firstOrNull { it.service.className == ProxyJobCheckService::class.java.name })
    }

    // 계정 A로 시작한 뒤 계정 B로도 시작해도 A를 덮어쓰지 않는다. 둘 다 끝나야 예약을 끈다.
    @Test fun watchesEachAccountsJobSeparately() {
        ProxyJobWatcher.watch(context, "job-a", "alice")
        ProxyJobWatcher.watch(context, "job-b", "bob")
        assertEquals(mapOf("job-a" to "alice", "job-b" to "bob"), ProxyJobWatcher.watchedJobs(context))

        ProxyJobWatcher.finished(context, job("job-a", "completed"), notify = false)
        assertEquals(mapOf("job-b" to "bob"), ProxyJobWatcher.watchedJobs(context))
        assertNotNull(scheduler.allPendingJobs.firstOrNull { it.service.className == ProxyJobCheckService::class.java.name })

        ProxyJobWatcher.finished(context, job("job-b", "completed"), notify = false)
        assertNull(scheduler.allPendingJobs.firstOrNull { it.service.className == ProxyJobCheckService::class.java.name })
    }

    // 업데이트 전 판이 남긴 작업 하나도 이어서 지켜본다.
    @Test fun readsTheJobSavedByTheOldVersion() {
        context.getSharedPreferences("proxy_job_watch", android.content.Context.MODE_PRIVATE).edit()
            .putString("job_id", "job-old").putString("account_id", "tester").commit()
        assertEquals(mapOf("job-old" to "tester"), ProxyJobWatcher.watchedJobs(context))
    }
}

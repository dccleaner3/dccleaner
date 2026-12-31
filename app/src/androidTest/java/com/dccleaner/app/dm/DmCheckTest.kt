package com.dccleaner.app.dm

import android.app.job.JobScheduler
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dccleaner.app.network.Cleaner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** 실제 보안 저장소와 예약으로: 켜면 15분 확인이 걸리고, 로그인이 풀렸거나 로그아웃하면 풀린다. */
@RunWith(AndroidJUnit4::class)
class DmCheckTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scheduler = context.getSystemService(JobScheduler::class.java)
    private fun until(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!done()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(50) }
    }

    @After fun clean() { DmCenter.deleteEverything(); DmCenter.logout(); until("정리") { scheduler.getPendingJob(DmCheck.JOB_ID) == null } }

    @Test fun enablingSchedulesTheCheckAndLogoutStopsIt() = runBlocking {
        DmCheck.configure(context)
        DmCenter.attach(Cleaner().apply { restoreSession("dmtestaccount", "") })
        until("붙기") { DmCenter.myId == "dmtestaccount" }
        DmCenter.setEnabled(true)
        withTimeout(20_000) { DmCenter.state.first { it.enabled } }
        until("예약") { scheduler.getPendingJob(DmCheck.JOB_ID) != null }
        assertEquals(15 * 60_000L, scheduler.getPendingJob(DmCheck.JOB_ID)!!.intervalMillis)
        assertTrue(java.io.File(context.noBackupFilesDir, "dm").listFiles()!!.isNotEmpty())
        // 로그인이 없는 세션으로 한 번 확인하면(연결이 없으면 그대로 둔다) 조용히 멈춘다.
        DmCheck.run(context)
        if (DmCenter.problem.value == DmProblem.LOGIN) assertNull(scheduler.getPendingJob(DmCheck.JOB_ID))
        println("DM problem=${DmCenter.problem.value}")
        DmCenter.logout()
        until("로그아웃") { scheduler.getPendingJob(DmCheck.JOB_ID) == null }
    }
}

package com.dccleaner.app.dm

import android.app.NotificationManager
import android.app.job.JobScheduler
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dccleaner.app.MainActivity
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.service.DcCleanerNotifier
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** 디엠을 켜면 빠른 알림이 고정 알림과 함께 돌고, 끄거나 로그아웃하면 멈춘다. */
@RunWith(AndroidJUnit4::class)
class DmWatchTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val scheduler = context.getSystemService(JobScheduler::class.java)
    private val alerts get() = DmPhoneAlerts.of(context)
    private fun until(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 20_000
        while (!done()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(50) }
    }
    private fun shown() = context.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == DcCleanerNotifier.DM_WATCH_NOTIFICATION_ID }

    private fun alarmed() = ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand("dumpsys alarm"))
        .bufferedReader().readText().substringBefore("Removal history").contains("com.dccleaner.app.DM_WAKE")

    private fun shell(command: String) { ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() } }

    private fun appops(mode: String) {
        shell("cmd appops set ${context.packageName} RUN_ANY_IN_BACKGROUND $mode")
        Thread.sleep(500)
    }

    private fun justChecked(ago: Long?): Boolean {
        var result = false
        instrumentation.runOnMainSync { DmWatchService.succeededAt = ago?.let { SystemClock.elapsedRealtime() - it }; result = DmWatchService.justChecked() }
        return result
    }

    @Before fun allow() {
        listOf("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS", "cmd deviceidle whitelist +${context.packageName}")
            .forEach { instrumentation.uiAutomation.executeShellCommand(it).close() }
        Thread.sleep(500)
    }
    @After fun clean() { appops("allow"); alerts.setFast(true); DmCenter.deleteEverything(); DmCenter.logout(); until("정리") { !shown() } }

    @Test fun fastAlertsRunWhileOnAndStopOnLogout() {
        ActivityScenario.launch(MainActivity::class.java).use {
            DmCheck.configure(context)
            assertTrue("처음부터 켜져 있다", alerts.fast.value)
            Thread.sleep(500)
            assertFalse("디엠이 꺼져 있으면 돌지 않는다", shown())
            DmCenter.attach(Cleaner().apply { restoreSession("dmtestaccount", "") })
            until("붙기") { DmCenter.myId == "dmtestaccount" }
            DmCenter.setEnabled(true)
            runBlocking { withTimeout(20_000) { DmCenter.state.first { it.enabled } } }
            until("켜짐") { shown() }
            alerts.setFast(false); until("끔") { !shown() }
            // 시작하는 중에 끄기를 되풀이해도 앱이 죽지 않는다.
            repeat(20) { alerts.setFast(true); alerts.setFast(false) }
            Thread.sleep(1_000); assertFalse(shown())
            alerts.setFast(true); until("다시 켜짐") { shown() }
            repeat(20) { alerts.setFast(false); alerts.setFast(true) }
            Thread.sleep(1_000); assertTrue("끄자마자 켜면 켜진 채", shown())
            // 폰이 잠들면 깨워 줄 알람이 걸려 있고, 끄면 사라진다.
            until("알람") { alarmed() }; alerts.setFast(false); until("알람 끔") { !shown() && !alarmed() }
            alerts.setFast(true); until("또 켜짐") { shown() }
            // 15분 예약은 빠른 알림이 방금 확인했을 때만 건너뛴다.
            assertTrue("방금 확인", justChecked(60_000)); assertFalse("오래됨", justChecked(3 * 60_000)); assertFalse("확인한 적 없음", justChecked(null))
            val power = context.getSystemService(PowerManager::class.java)
            shell("input keyevent KEYCODE_SLEEP"); until("화면 끔") { !power.isInteractive }
            assertFalse("화면이 꺼지면 확인이 뜸해지니 예약이 확인한다", justChecked(0))
            shell("input keyevent KEYCODE_WAKEUP"); shell("wm dismiss-keyguard"); until("화면 켬") { power.isInteractive }
            // 폰 설정에서 앱 배터리를 "제한됨"으로 두면 알리고, 풀면 다시 돈다.
            appops("ignore"); alerts.refresh(); assertEquals(DmAlertIssue.BATTERY, alerts.issue.value)
            DmWatchService.sync(context, false); until("제한에 멈춤") { !shown() }
            assertFalse("멈춰 있으면 예약이 확인하며 다시 켠다", justChecked(0))
            appops("allow"); alerts.refresh(); assertEquals(DmAlertIssue.NONE, alerts.issue.value)
            it.moveToState(Lifecycle.State.STARTED); Thread.sleep(500); it.moveToState(Lifecycle.State.RESUMED)
            until("제한을 풀고 돌아오면 켜짐") { shown() }
            // 재부팅처럼 서비스와 예약이 사라져도 앱을 열면 다시 돈다.
            DmWatchService.sync(context, false); scheduler.cancel(DmCheck.JOB_ID); until("사라짐") { !shown() }
            DmCheck.resume(context); until("이어짐") { shown() && scheduler.getPendingJob(DmCheck.JOB_ID) != null }
            DmCenter.logout(); until("로그아웃") { !shown() }
            DmCheck.resume(context); Thread.sleep(1_000)
            assertFalse("로그아웃한 뒤에는 잇지 않는다", shown()); assertNull(scheduler.getPendingJob(DmCheck.JOB_ID))
        }
    }
}

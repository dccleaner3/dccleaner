package com.dccleaner.app.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.ConnectivityManager
import android.os.IBinder
import androidx.core.content.ContextCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dccleaner.app.network.Cleaner
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 삭제 서비스가 dataSync 하루 6시간 한도(Android 15+)에 걸려 멈추지 않는지. 오래 걸려 평소엔 건너뛴다.
 * 돌리는 법: 네트워크를 끄고(디시에 요청이 나가지 않게) 한도를 줄인 뒤
 *   adb shell device_config put activity_manager data_sync_fgs_timeout_duration 60000
 *   ./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.dccleaner.app.service.ForegroundTimeoutTest -Pandroid.testInstrumentationRunnerArguments.fgsTimeoutSeconds=100
 */
@RunWith(AndroidJUnit4::class)
class ForegroundTimeoutTest {
    @Test fun serviceOutlivesDataSyncTimeout() {
        val seconds = InstrumentationRegistry.getArguments().getString("fgsTimeoutSeconds")?.toIntOrNull()
        assumeTrue(seconds != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // 로그인 없는 Cleaner라도 확인 요청은 나가므로 네트워크가 꺼져 있을 때만 돈다.
        assertNull("네트워크를 끄고 돌리세요", context.getSystemService(ConnectivityManager::class.java).activeNetwork)

        val bound = CountDownLatch(1)
        var service: DcCleanerService? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = (binder as DcCleanerService.LocalBinder).getService(); bound.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        context.bindService(Intent(context, DcCleanerService::class.java), connection, Context.BIND_AUTO_CREATE)
        try {
            assertTrue(bound.await(10, TimeUnit.SECONDS))
            val running = service!!
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                running.prepareCommentCleaner(Cleaner(), listOf("fgs-timeout-test"), 30, 1)
                ContextCompat.startForegroundService(context,
                    Intent(context, DcCleanerService::class.java).setAction(DcCleanerService.ACTION_START_COMMENT_CLEANER))
            }
            repeat(seconds!!) { second ->
                Thread.sleep(1_000)
                assertTrue("${second + 1}초에 서비스가 멈춤", running.isCommentCleanerRunning.value)
            }
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync { service?.stopCommentCleaner() }
            context.unbindService(connection)
        }
    }
}

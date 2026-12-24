package com.dccleaner.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.net.ConnectivityManager
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.service.DcCleanerService
import com.dccleaner.app.ui.screen.DccleanerSession
import com.dccleaner.app.ui.screen.DcinsideScreen
import com.dccleaner.app.ui.theme.DccleanerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** 로그인이 풀려 방명록이 멈춰도 로그인 칸에 채워 둔 아이디를 지우지 않는다. 네트워크를 끄고 돌린다(기기 안의 소켓만 쓴다). */
class GuestbookEndKeepsLoginTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun guestbookEndingWhileLoggedOutKeepsTheTypedId() {
        val activity = compose.activity
        assertNull("네트워크를 끄고 돌리세요", activity.getSystemService(ConnectivityManager::class.java).activeNetwork)
        lateinit var session: DccleanerSession
        compose.runOnUiThread {
            session = ViewModelProvider(activity, ViewModelProvider.AndroidViewModelFactory.getInstance(activity.application))[DccleanerSession::class.java]
        }
        val bound = CountDownLatch(1)
        var service: DcCleanerService? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = (binder as DcCleanerService.LocalBinder).getService(); bound.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        activity.bindService(Intent(activity, DcCleanerService::class.java), connection, Context.BIND_AUTO_CREATE)
        val release = CountDownLatch(1)
        val dc = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        try {
            assertTrue(bound.await(10, TimeUnit.SECONDS))
            val running = service!!
            thread(isDaemon = true) { runCatching { dc.accept().use { release.await(60, TimeUnit.SECONDS) } } }
            Cleaner::class.java.getDeclaredField("guestbookBaseUrl").apply { isAccessible = true }
                .set(session.cleaner, "https://127.0.0.1:${dc.localPort}")
            compose.setContent { DccleanerTheme(darkTheme = false) { DcinsideScreen() } }
            compose.waitForIdle()
            compose.runOnUiThread { running.startGuestbook(listOf("a"), "안녕", session.cleaner, secret = false) }
            compose.waitForIdle()
            compose.runOnUiThread { session.id.value = "picked_id" }
            compose.waitForIdle()
            release.countDown()
            compose.waitUntil(20_000) { !running.isGuestbookSending.value }
            Thread.sleep(1_000)
            compose.waitForIdle()
            assertEquals("picked_id", session.id.value)
        } finally {
            release.countDown()
            dc.close()
            activity.unbindService(connection)
        }
    }
}

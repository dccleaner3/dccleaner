package com.dccleaner.app.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dccleaner.app.network.Cleaner
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** 방명록을 보내는 중 로그인이 풀리고 다른 계정으로 로그인하면 남은 사람에게 새 계정 이름으로 보내지 않는다. 기기 안의 소켓만 쓰고 디시에는 요청하지 않는다. */
@RunWith(AndroidJUnit4::class)
class GuestbookAccountChangeTest {
    private fun Cleaner.setField(name: String, value: String) =
        Cleaner::class.java.getDeclaredField(name).apply { isAccessible = true }.set(this, value)

    @Test fun changingTheAccountStopsTheRemainingRecipients() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val bound = CountDownLatch(1)
        var service: DcCleanerService? = null
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                service = (binder as DcCleanerService.LocalBinder).getService(); bound.countDown()
            }
            override fun onServiceDisconnected(name: ComponentName?) = Unit
        }
        val dc = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val cleaner = Cleaner().apply {
            setField("guestbookBaseUrl", "https://127.0.0.1:${dc.localPort}")
            setField("userId", "old_account")
        }
        context.bindService(Intent(context, DcCleanerService::class.java), connection, Context.BIND_AUTO_CREATE)
        try {
            assertTrue(bound.await(10, TimeUnit.SECONDS))
            val running = service!!
            // 첫 사람에게 보내는 요청이 닿은 순간 계정이 바뀐다. 답 없이 끊어 그 요청은 "확인하지 못함"으로 끝난다.
            thread(isDaemon = true) {
                runCatching { while (true) dc.accept().use { cleaner.setField("userId", "new_account") } }
            }
            InstrumentationRegistry.getInstrumentation().runOnMainSync { running.startGuestbook(listOf("a", "b", "c"), "안녕", cleaner, secret = false) }
            runBlocking { withTimeout(30_000) { running.isGuestbookSending.first { !it } } }
            assertEquals(1, running.guestbookProgress.value.done)
        } finally {
            dc.close()
            context.unbindService(connection)
        }
    }
}

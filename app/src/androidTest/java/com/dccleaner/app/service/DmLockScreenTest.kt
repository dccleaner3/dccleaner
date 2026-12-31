package com.dccleaner.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** 디엠을 보낸 사람은 잠금 화면에 보이지 않는다. 화면이 켜져 있고 잠기지 않은 채로 시작한다. */
@RunWith(AndroidJUnit4::class)
class DmLockScreenTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val context = tools.targetContext
    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val dm get() = manager.activeNotifications.firstOrNull { it.notification.extras.getCharSequence(Notification.EXTRA_TEXT) == "눌러서 보기" }?.notification
    private val title get() = dm?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()
    private fun press(key: Int) = ParcelFileDescriptor.AutoCloseInputStream(tools.uiAutomation.executeShellCommand("input keyevent $key")).use { it.readBytes() }
    private fun waitFor(what: String, done: () -> Boolean) { repeat(50) { if (done()) return; Thread.sleep(100) }; fail("$what: $title") }

    @Test fun theNameGoesAwayWhenTheScreenTurnsOffAndDismissedNewsStaysAway() {
        if (android.os.Build.VERSION.SDK_INT >= 33) tools.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val notifier = DcCleanerNotifier(context)
        try {
            press(224); notifier.cancelDmNotification()
            notifier.showDmNotification("밥님이 디엠을 보냈어요", "눌러서 보기"); waitFor("켜진 동안엔 이름이 보인다") { title == "밥님이 디엠을 보냈어요" }
            assertEquals("새 디엠이 왔어요", dm!!.publicVersion.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
            press(223); waitFor("꺼지면 이름이 없다") { title == "새 디엠이 왔어요" }
            press(224); notifier.showDmNotification("밥님이 디엠을 보냈어요", "눌러서 보기"); waitFor("다시 옴") { dm != null }
            notifier.cancelDmNotification(); waitFor("지움") { dm == null }
            press(223); Thread.sleep(1500); assertNull("지운 알림이 되살아남", dm)
            // 닉네임 알림 뒤에 온 다른 안내는 화면을 꺼도 그대로다.
            press(224); notifier.showDmNotification("밥님이 디엠을 보냈어요", "눌러서 보기"); notifier.showDmNotification("디엠 확인이 멈췄어요", "눌러서 보기", hidden = "디엠 확인이 멈췄어요")
            waitFor("멈춤 안내") { title == "디엠 확인이 멈췄어요" }; press(223); Thread.sleep(1500); assertEquals("디엠 확인이 멈췄어요", title)
            notifier.showDmNotification("밥님이 디엠을 보냈어요", "눌러서 보기"); waitFor("꺼진 동안 오면 이름이 없다") { title == "새 디엠이 왔어요" }
        } finally { press(224); notifier.cancelDmNotification() }
    }
}

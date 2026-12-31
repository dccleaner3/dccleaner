package com.dccleaner.app.dm

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import com.dccleaner.app.service.DcCleanerNotifier
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.IOException

/** 안드로이드의 디엠 알림 설정. 빠른 알림은 처음부터 켜져 있고, 끈 것을 백업에서 빠지는 폴더에 빈 파일로 남긴다. */
class DmPhoneAlerts private constructor(private val context: Context) : DmAlerts {
    private val off = File(context.noBackupFilesDir, "dm_fast_off")
    override val fast = MutableStateFlow(!off.exists())
    override val issue = MutableStateFlow(DmAlertIssue.NONE)

    override fun setFast(on: Boolean) {
        try { if (on) off.delete() else off.createNewFile() } catch (_: IOException) { return }
        fast.value = on
        DmWatchService.sync(context, on && DmCenter.state.value.enabled)
        refresh()
    }

    /** 폰 설정은 앱 밖에서 바뀌므로 앱으로 돌아올 때마다 다시 본다. */
    fun refresh() {
        val manager = context.getSystemService(NotificationManager::class.java)
        DcCleanerNotifier(context).createNotificationChannel()
        issue.value = when {
            !manager.areNotificationsEnabled() || manager.getNotificationChannel(DcCleanerNotifier.DM_CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE -> DmAlertIssue.MUTED
            fast.value && restricted() -> DmAlertIssue.BATTERY
            else -> DmAlertIssue.NONE
        }
    }

    override fun fixIssue() = when (issue.value) {
        DmAlertIssue.MUTED -> open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        DmAlertIssue.BATTERY -> open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        DmAlertIssue.NONE -> Unit
    }

    /** 폰 설정의 앱 배터리가 "제한됨"이다. 보통의 배터리 최적화에서는 빠른 알림이 돈다. */
    private fun restricted() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && context.getSystemService(ActivityManager::class.java).isBackgroundRestricted
    private fun open(intent: Intent) { runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

    companion object {
        @SuppressLint("StaticFieldLeak") // 앱 전체의 context만 쥔다.
        private var instance: DmPhoneAlerts? = null
        @Synchronized fun of(context: Context) = instance ?: DmPhoneAlerts(context.applicationContext).also { instance = it }
    }
}

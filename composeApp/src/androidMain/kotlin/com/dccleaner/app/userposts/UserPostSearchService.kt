package com.dccleaner.app.userposts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.dccleaner.app.ranking.collectAsProgressNotification
import com.dccleaner.app.runtime.NoticeScreen
import com.dccleaner.app.runtime.ScreenInView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 반고닉 글 찾기가 도는 동안만 앱 프로세스를 붙잡는다(리캡·갤창랭킹 서비스와 같은 구조). 찾기는 [UserPostSearchRunner]가 하고,
 * 이 서비스는 진행 알림을 보여 주다가 멈추면 결과를 알리고 스스로 내려간다. 화면에서 중지했으면 화면을 보고 있어 알리지 않는다.
 * '처음 글까지'는 몇십 분 걸릴 수 있어 시간 한도가 있는 dataSync 대신 specialUse(삭제 서비스와 같은 종류)로 띄운다.
 */
class UserPostSearchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watch: Job? = null
    private var lastStartId = 0
    /** 찾는 동안 폰이 잠들어 요청이 멈추지 않게 잡는다(다른 서비스와 같은 PARTIAL). 멈추거나 서비스가 내려갈 때 놓는다. */
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "반고닉 글 찾기", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "반고닉 글을 찾는 동안 보이는 진행 알림" }
            )
            // 결과는 갤창랭킹·리캡처럼 완료 채널로. 채널은 앱(app 모듈 DcCleanerNotifier)이 만들고, 아직 없을 때만 같은 이름으로 만든다.
            if (manager.getNotificationChannel(RESULT_CHANNEL) == null) manager.createNotificationChannel(
                NotificationChannel(RESULT_CHANNEL, "작업 완료 알림", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) }
            )
        }
        lastStartId = startId
        val (title, text) = userPostProgressNotice(UserPostSearchRunner.state.value) ?: ("반고닉 글 찾는 중" to "글 찾는 중")
        val started = runCatching {
            val notification = progressNotification(title, text)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(PROGRESS_ID, notification)
            }
        }.isSuccess
        if (!started) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // 시작 신호가 닿기 전에 이미 멈췄으면 잡지 않는다(아래 감시가 바로 내려보낸다).
        if (userPostProgressNotice(UserPostSearchRunner.state.value) != null) holdWakeLock()
        if (watch == null) watch = scope.launch {
            // 값이 바뀔 때만·2초 간격으로 그리고, 멈추면 바로(갤창랭킹·리캡과 같은 규칙).
            UserPostSearchRunner.state
                .map { state -> userPostProgressNotice(state) ?: state }
                .collectAsProgressNotification({ it is Pair<*, *> }) { value ->
                    if (value is Pair<*, *>) {
                        manager.notify(PROGRESS_ID, progressNotification(value.first as String, value.second as String))
                        return@collectAsProgressNotification
                    }
                    // 반고닉 글 찾기 화면을 보고 있으면 결과가 이미 보여 알리지 않는다.
                    if (!ScreenInView.showing(NoticeScreen.USER_POSTS)) (value as? UserPostSearchState)?.let(::userPostResultNotice)?.let { (t, x) ->
                        manager.notify(RESULT_ID, resultNotification(t, x))
                    }
                    releaseWakeLock()
                    ServiceCompat.stopForeground(this@UserPostSearchService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    // 멈춘 뒤 곧바로 다시 찾기 시작했다면 새 시작은 멈추지 않는다.
                    stopSelf(lastStartId)
                }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    /** 시간 제한: 얼마나 걸릴지 몰라 4시간(리캡이 어림을 모를 때와 같다). 다시 찾기 시작하면 그때부터 다시 잰다. */
    private fun holdWakeLock() {
        runCatching {
            val lock = wakeLock ?: getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DcCleaner::UserPostSearchWakeLock")
                .apply { setReferenceCounted(false) }
                .also { wakeLock = it }
            lock.acquire(WAKE_MAX_MILLIS)
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
    }

    private fun progressNotification(title: String, text: String) = builder(CHANNEL, title, text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setProgress(0, 0, true)
        .build()

    private fun resultNotification(title: String, text: String) = builder(RESULT_CHANNEL, title, text)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setDefaults(Notification.DEFAULT_ALL)
        .setAutoCancel(true)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .build()

    private fun builder(channel: String, title: String, text: String): NotificationCompat.Builder {
        // 누르면 반고닉 글 찾기 화면을 연다(앱 바로가기와 같은 표시). 이미 떠 있으면 그 화면이 새 요청을 받는다.
        val launch = packageManager.getLaunchIntentForPackage(packageName)?.let {
            it.setPackage(null).putExtra(EXTRA_OPEN_USER_POSTS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            PendingIntent.getActivity(this, PROGRESS_ID, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        return NotificationCompat.Builder(this, channel)
            .setSmallIcon(resources.getIdentifier("ic_stat_notify", "drawable", packageName).takeIf { it != 0 } ?: applicationInfo.icon)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(launch)
    }

    companion object {
        private const val CHANNEL = "user_post_search"
        /** app 모듈 DcCleanerNotifier의 완료 채널과 같은 id. */
        private const val RESULT_CHANNEL = "DCCLEANER_COMPLETION_CHANNEL"
        /** 앱의 알림 번호(1~11, 10,000+)·갤창랭킹(4,301·4,302)·리캡(4,311·4,312)과 겹치지 않게. */
        private const val PROGRESS_ID = 4_321
        private const val RESULT_ID = 4_322
        private const val WAKE_MAX_MILLIS = 4 * 60 * 60 * 1_000L
        /** app 모듈 MainActivity.EXTRA_OPEN_USER_POSTS(바로가기)와 같은 값. 앱이 받으면 반고닉 글 찾기 화면으로 간다. */
        private const val EXTRA_OPEN_USER_POSTS = "open_user_posts"

        /** 반고닉 글 찾기 화면을 열면 이미 와 있던 결과 알림을 지운다. */
        fun cancelResultNotification(context: Context) =
            context.getSystemService(NotificationManager::class.java).cancel(RESULT_ID)
    }
}

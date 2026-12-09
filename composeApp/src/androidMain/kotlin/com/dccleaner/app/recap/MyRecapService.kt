package com.dccleaner.app.recap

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
import java.time.LocalDate

/**
 * 내 디시 리캡을 읽는 동안만 앱 프로세스를 붙잡는다(갤창랭킹 서비스와 같은 구조). 읽기는 [MyRecapRunner]가 하고,
 * 이 서비스는 진행 알림을 보여 주다가 끝나면 결과를 알리고 스스로 멈춘다. 중단하면 알림 없이 내려간다.
 */
class MyRecapService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watch: Job? = null
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "내 디시 리캡", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "내 디시 리캡을 만드는 동안 보이는 진행 알림" }
            )
            // 결과는 갤창랭킹처럼 완료 채널로. 채널은 앱(app 모듈 DcCleanerNotifier)이 만들고, 아직 없을 때만 같은 이름으로 만든다.
            if (manager.getNotificationChannel(RESULT_CHANNEL) == null) manager.createNotificationChannel(
                NotificationChannel(RESULT_CHANNEL, "작업 완료 알림", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) }
            )
        }
        lastStartId = startId
        val first = recapServiceNotice(MyRecapRunner.state.value, LocalDate.now(RECAP_ZONE))
            ?: RecapNotice("내 디시 리캡 만드는 중", "글 읽는 중", null, Unit)
        // 안드로이드 15부터 dataSync는 하루 시간 한도가 있다. 시작이 막혀도 앱이 켜져 있는 동안은 계속 읽는다.
        val started = runCatching {
            ServiceCompat.startForeground(this, PROGRESS_ID, progressNotification(first),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        }.isSuccess
        if (!started) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (watch == null) watch = scope.launch {
            // 값이 바뀔 때만·2초 간격으로 그리고, 글→댓글·기다림처럼 상태가 바뀌거나 끝나면 바로(갤창랭킹과 같은 규칙).
            MyRecapRunner.state
                .map { recapServiceNotice(it, LocalDate.now(RECAP_ZONE)) ?: it }
                .collectAsProgressNotification({ (it as? RecapNotice)?.stage ?: it }) { value ->
                    if (value is RecapNotice) {
                        manager.notify(PROGRESS_ID, progressNotification(value))
                        return@collectAsProgressNotification
                    }
                    // 리캡 화면을 보고 있으면 결과가 이미 보여 알리지 않는다.
                    if (!ScreenInView.showing(NoticeScreen.RECAP)) (value as? MyRecapState)?.let(::recapResultNotice)?.let { (title, text) ->
                        manager.notify(RESULT_ID, resultNotification(title, text))
                    }
                    ServiceCompat.stopForeground(this@MyRecapService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    // 끝난 뒤 곧바로 다시 시작했다면 새 시작은 멈추지 않는다.
                    stopSelf(lastStartId)
                }
        }
        return START_NOT_STICKY
    }

    /** 안드로이드 15+: dataSync 시간 한도를 다 쓰면 불린다. 바로 내려간다(읽기는 앱이 켜져 있는 동안 계속된다). */
    override fun onTimeout(startId: Int, fgsType: Int) {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun progressNotification(notice: RecapNotice) = builder(CHANNEL, notice.title, notice.text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .apply { if (notice.percent == null) setProgress(0, 0, true) else setProgress(100, notice.percent, false) }
        .build()

    private fun resultNotification(title: String, text: String) = builder(RESULT_CHANNEL, title, text)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setDefaults(Notification.DEFAULT_ALL)
        .setAutoCancel(true)
        // 실패 이유는 길어 펼치면 다 보이게(진행 알림은 접힌 모양에서 본문이 숨지 않게 기본 모양).
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .build()

    private fun builder(channel: String, title: String, text: String): NotificationCompat.Builder {
        // 누르면 리캡 화면을 연다. 이미 떠 있으면 그 화면이 새 요청을 받는다.
        val launch = packageManager.getLaunchIntentForPackage(packageName)?.let {
            it.setPackage(null).putExtra(EXTRA_OPEN_MY_RECAP, true)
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
        private const val CHANNEL = "my_recap"
        /** app 모듈 DcCleanerNotifier의 완료 채널과 같은 id. */
        private const val RESULT_CHANNEL = "DCCLEANER_COMPLETION_CHANNEL"
        /** 앱의 알림 번호(1~11, 10,000+)·갤창랭킹(4,301·4,302)과 겹치지 않게. */
        private const val PROGRESS_ID = 4_311
        private const val RESULT_ID = 4_312

        /** 리캡 화면을 열면 이미 와 있던 완성·실패 알림을 지운다. */
        fun cancelResultNotification(context: Context) =
            context.getSystemService(NotificationManager::class.java).cancel(RESULT_ID)
    }
}

/** 리캡 알림으로 앱을 열 때 붙이는 표시. 앱이 받으면 리캡 화면으로 간다. */
const val EXTRA_OPEN_MY_RECAP = "open_my_recap"

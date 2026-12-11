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
import kotlinx.coroutines.flow.distinctUntilChanged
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
    private var wakeWatch: Job? = null
    private var lastStartId = 0
    /** 읽는 동안 폰이 잠들어 요청이 멈추지 않게 잡는다(삭제 서비스와 같은 PARTIAL). 끝·취소·실패(서비스가 내려갈 때) 놓는다. */
    private var wakeLock: PowerManager.WakeLock? = null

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
        // 한 해치 목록은 몇 시간 걸릴 수 있어, 하루 시간 한도가 있는 dataSync(안드로이드 15+ 6시간) 대신 한도 없는 specialUse로
        // (삭제 서비스와 같은 방식). 매니페스트가 아직 dataSync면 그것으로 시작한다. 시작이 막혀도 앱이 켜져 있는 동안은 계속 읽는다.
        val notification = progressNotification(first)
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(this, PROGRESS_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else startForeground(PROGRESS_ID, notification)
        }.recoverCatching {
            ServiceCompat.startForeground(this, PROGRESS_ID, notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        }.isSuccess
        if (!started) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        holdWakeLock(MyRecapRunner.state.value)
        // 다른 작업(캡챠를 기다리는 삭제 등)이 끝나길 기다리는 동안은 놓고, 다시 읽기 시작하면 잡는다. 그 작업은 자기 서비스가 깨워 둔다.
        if (wakeWatch == null) wakeWatch = scope.launch {
            // 갤로그가 막혀 쉬기 시작할 때도 다시 잡아 쉬는 시간을 더한다.
            MyRecapRunner.state.map { (it as? MyRecapState.Loading)?.let { l -> l.waiting to (l.gallogBlockedMinutes != null) } }
                .distinctUntilChanged().collect { key ->
                if (key?.first == true) releaseWakeLock() else holdWakeLock(MyRecapRunner.state.value)
            }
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
                    releaseWakeLock()
                    ServiceCompat.stopForeground(this@MyRecapService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    // 끝난 뒤 곧바로 다시 시작했다면 새 시작은 멈추지 않는다.
                    stopSelf(lastStartId)
                }
        }
        return START_NOT_STICKY
    }

    /** 안드로이드 15+: dataSync로 시작했을 때(매니페스트가 아직 dataSync) 시간 한도를 다 쓰면 불린다. 바로 내려간다(읽기는 앱이 켜져 있는 동안 계속된다). */
    override fun onTimeout(startId: Int, fgsType: Int) {
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        releaseWakeLock()
        scope.cancel()
        super.onDestroy()
    }

    /**
     * 시간 제한: 남은 목록을 다 읽을 어림 시간의 2배 + 다시 받기 기다림(약 4분) + 10분, 15분~4시간.
     * 어림을 모르면(빠른 리캡 달력·달력을 못 받아 바로 목록) 4시간. 다시 시작하면(자세히 보기·이어서) 그때부터 다시 잰다.
     */
    private fun holdWakeLock(state: MyRecapState) {
        val loading = state as? MyRecapState.Loading ?: return
        val estimate = loading.expected?.let { recapEstimateSeconds((it - loading.found).coerceAtLeast(0), 0) }
        // 갤로그가 막혀 쉬는 중이면 쉬는 시간만큼 더(내려 둬도 풀릴 때 이어 읽게).
        val rest = (loading.gallogBlockedMinutes ?: 0) * 60L
        val limit = estimate?.let { (it * 2 + rest + 4 * 60 + 10 * 60) * 1_000L }?.coerceIn(WAKE_MIN_MILLIS, WAKE_MAX_MILLIS) ?: WAKE_MAX_MILLIS
        runCatching {
            val lock = wakeLock ?: getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DcCleaner::MyRecapWakeLock")
                .apply { setReferenceCounted(false) }
                .also { wakeLock = it }
            lock.acquire(limit)
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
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
        private const val WAKE_MIN_MILLIS = 15 * 60 * 1_000L
        private const val WAKE_MAX_MILLIS = 4 * 60 * 60 * 1_000L

        /** 리캡 화면을 열면 이미 와 있던 완성·실패 알림을 지운다. */
        fun cancelResultNotification(context: Context) =
            context.getSystemService(NotificationManager::class.java).cancel(RESULT_ID)
    }
}

/** 리캡 알림으로 앱을 열 때 붙이는 표시. 앱이 받으면 리캡 화면으로 간다. */
const val EXTRA_OPEN_MY_RECAP = "open_my_recap"

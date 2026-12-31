package com.dccleaner.app.dm

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.runtime.ScreenInView
import com.dccleaner.app.service.DcCleanerNotifier
import com.dccleaner.app.service.WakeLockManager
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

/**
 * 빠른 알림: 앱을 꺼도 폰이 깨어 있으면 1분마다, 잠들면 약 10분마다 잠깐 깨워 새 디엠을 확인한다. 켜 둔 동안 고정 알림이 떠 있다.
 * 잠든 동안에는 [delay]도 함께 멈춘다. 그래서 확인할 때마다 알람을 10분 뒤로 미뤄 두고, 폰이 잠들어 다음 확인이 못 오면 알람이 깨운다.
 * shortcut: 재부팅하면 앱을 한 번 열 때까지 멈춘다, 부팅 권한을 다시 넣을 수 있게 되면(Play 보호 경고로 뺌) 부팅 때 켠다.
 */
class DmWatchService : Service() {
    companion object {
        internal const val CHECK_MILLIS = 60_000L
        /** 깊은 절전에서 앱을 깨워 주는 건 9분에 한 번까지다. */
        private const val ASLEEP_MILLIS = 10 * 60_000L
        /** 확인 한 번에 폰을 깨워 두는 최대 시간. */
        private const val AWAKE_MILLIS = 2 * 60_000L
        private const val WAKE = "com.dccleaner.app.DM_WAKE"
        /** 시험에서만 바꾼다(에뮬레이터는 잠들지 않아 알람만 따로 볼 수 없다). */
        internal var checkMillis = CHECK_MILLIS
        private const val SLOWED_MILLIS = 15 * 60_000L
        /** 마지막 확인이 탈 없이 끝났으면 그 시각. 실패했거나 앱이 삭제하느라 안 했으면 null이라 15분 예약이 대신 확인한다. */
        @Volatile internal var succeededAt: Long? = null
        // 셋 다 메인 스레드에서만 만진다.
        /** null이면 앱이 새로 떠서 아직 아무도 안 정했다. */
        private var wanted: Boolean? = null
        /** 시작을 부탁했고 아직 [onStartCommand]가 안 왔다. 이때 멈추면 앱이 죽는다. */
        private var starting = false
        @Volatile private var service: DmWatchService? = null
        /** 빠른 알림이 정말 돌고 있다. 켜 두었어도 시스템이 시작을 거절했을 수 있다. */
        val running: Boolean get() = service != null

        /** [on]에 맞춘다. 뒤에서는 시스템이 시작을 거절할 수 있고, 그때는 15분 예약이 확인하며 다시 켜 본다. */
        fun sync(context: Context, on: Boolean) { ContextCompat.getMainExecutor(context).execute { wanted = on; settle(context.applicationContext) } }

        /** 화면이 켜져 빠른 알림이 1분마다 도는 중이고 방금 확인했다. 15분 예약은 또 확인하지 않는다. 그 밖에는 예약이 확인해야 알림이 안 늦는다. 메인 스레드에서 부른다. */
        fun justChecked(): Boolean = service?.getSystemService(PowerManager::class.java)?.isInteractive == true && !GallogWork.slowed &&
            succeededAt?.let { SystemClock.elapsedRealtime() - it < 2 * CHECK_MILLIS } == true

        private fun settle(context: Context) {
            if (starting) return
            val running = service
            if (wanted != true) running?.stopSelf()
            // 멈추는 중이면 [onDestroy]가 다시 부른다.
            else if (running == null) runCatching { starting = context.startForegroundService(Intent(context, DmWatchService::class.java)) != null }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val awake by lazy { WakeLockManager(this) }
    private var checking: Job? = null
    private val alarms by lazy { getSystemService(AlarmManager::class.java) }
    private val wake by lazy { PendingIntent.getService(this, 0, Intent(this, DmWatchService::class.java).setAction(WAKE), PendingIntent.FLAG_IMMUTABLE) }
    private val early = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var checkedAt = 0L
    /** 폰을 집어 들면 잠든 동안 밀린 것을 바로 확인한다. */
    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (SystemClock.elapsedRealtime() - checkedAt >= backgroundGap(CHECK_MILLIS, SLOWED_MILLIS)) early.trySend(Unit)
        }
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(screenOn, IntentFilter(Intent.ACTION_SCREEN_ON))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        starting = false
        service = this
        // intent가 없거나 앱이 새로 떴으면 시스템이나 알람이 죽은 서비스를 다시 켠 것이다.
        if (intent == null || wanted == null) wanted = true
        try {
            ServiceCompat.startForeground(this, DcCleanerNotifier.DM_WATCH_NOTIFICATION_ID, DcCleanerNotifier(this).dmWatchNotification(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        } catch (_: Exception) {
            wanted = false
        }
        if (wanted != true) {
            stopSelf()
            return START_NOT_STICKY
        }
        // 알람이 깨운 폰은 여기서 돌아가면 다시 잠든다. 확인이 끝날 때까지 잡아 둔다.
        awake.holdFor(AWAKE_MILLIS)
        if (checking?.isActive == true) early.trySend(Unit)
        else checking = scope.launch {
            while (true) {
                awake.holdFor(AWAKE_MILLIS)
                checkedAt = SystemClock.elapsedRealtime()
                wakeLater()
                // 앱을 보고 있으면 화면 쪽이 더 자주 확인한다.
                val done = !ScreenInView.foreground && try {
                    DmCheck.run(applicationContext) == DmProblem.NONE && !GallogWork.isBusy
                } catch (e: CancellationException) { throw e } catch (_: Exception) { false }
                succeededAt = checkedAt.takeIf { done }
                awake.releaseBrief()
                withTimeoutOrNull(backgroundGap(checkMillis, SLOWED_MILLIS)) { early.receive() }
            }
        }
        return START_STICKY
    }

    /** 멈춘 뒤에 알람이 남으면 나중에 앱을 다시 깨우므로 [onDestroy]와 겹치지 않게 한다. */
    @Synchronized private fun wakeLater() {
        if (!scope.isActive) return
        val now = SystemClock.elapsedRealtime()
        // 정확한 알람은 배터리 제한을 푼 앱만 쓸 수 있다.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarms.canScheduleExactAlarms()) try {
            return alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, now + backgroundGap(ASLEEP_MILLIS, SLOWED_MILLIS), wake)
        } catch (_: SecurityException) {} // 묻고 거는 사이에 제한이 걸렸다.
        // 부정확한 알람은 건 시간의 75%까지 늦게 온다(실측 10분 → 17분 30초). 늦어도 10분이 되게 당겨 건다.
        alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, now + backgroundGap(ASLEEP_MILLIS * 4 / 7, SLOWED_MILLIS), wake)
    }

    override fun onDestroy() {
        service = null
        synchronized(this) { scope.cancel(); alarms.cancel(wake) }
        unregisterReceiver(screenOn)
        awake.releaseBrief()
        super.onDestroy()
        // 멈추는 사이 다시 켰다.
        settle(applicationContext)
    }
}

package com.dccleaner.app.service

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dccleaner.app.R
import com.dccleaner.app.model.formatWon
import com.dccleaner.app.proxy.SupabaseProxyCleanerBackend
import com.dccleaner.app.runtime.NoticeScreen
import com.dccleaner.app.runtime.ScreenInView
import com.dccleaner.app.storage.AndroidProxyCleanerStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 충전 신청 뒤 사용자는 카카오톡에 가 있어 앱이 백그라운드에서 얼어 버린다. 확인을 기다리는 동안만 포그라운드로 돌며
 * 메시지가 확인되면 송금하라고, 충전되면 끝났다고 알린다. 상시 알림이 지금 단계를 보여 준다.
 * 충전·[MAX_WATCH_MILLIS] 초과 중 하나면 끝난다. 운영자가 메시지를 확인한 뒤에 신청 창을 닫으면 계속 본다(닫은 뒤 카톡에서 송금해도 알림이 오게).
 * 메시지를 보내기 전에 닫으면 [stop]으로 멈춘다(15분 뒤 [ChargeReminder]가 한 번 알린다. "코드를 보내 주세요" 상시 알림을 30분 띄워 두지 않고,
 * 하루 실행 한도를 삭제 서비스에 남긴다). 같은 신청 창을 다시 열면 이어서 보고, 새 신청이면 그 신청으로 바꿔 본다.
 * ponytail: 신청은 24시간 유효하지만 30분만 본다(dataSync 하루 실행 한도를 삭제 서비스와 같이 쓴다). 그 뒤 충전은 앱을 열면 화면이 알린다.
 */
class ChargeWatchService : Service() {
    companion object {
        private const val EXTRA_PURCHASE = "purchase_id"
        private const val EXTRA_AMOUNT = "amount_won"
        private const val EXTRA_COUNT = "credited_count"
        private const val EXTRA_CODE = "charge_code"
        private const val NOTIFICATION_ID = 5
        private const val POLL_MILLIS = 3_000L
        private const val MAX_WATCH_MILLIS = 30 * 60_000L

        /** 신청 창이 열릴 때(앱이 화면에 있을 때) 부른다. 같은 신청이면 이어서 본다. */
        fun start(context: Context, purchaseId: String, amountWon: Int, creditedCount: Long, code: String?) {
            val intent = Intent(context, ChargeWatchService::class.java)
                .putExtra(EXTRA_PURCHASE, purchaseId).putExtra(EXTRA_AMOUNT, amountWon).putExtra(EXTRA_COUNT, creditedCount)
                .putExtra(EXTRA_CODE, code)
            stoppedId = null
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }

        /** 메시지를 보내기 전에 신청 창을 닫았다. [purchaseId]를 보고 있으면 멈춘다(아직 시작 전이면 시작하자마자 멈춘다). 메인 스레드에서 부른다. */
        fun stop(purchaseId: String) {
            stoppedId = purchaseId
            running?.takeIf { it.purchaseId == purchaseId }?.stopNow()
        }

        // 시작 요청과 실제 시작(onStartCommand) 사이에 닫아도 멈추게 기억한다. start·stop·onStartCommand 모두 메인 스레드라 순서가 지켜진다.
        private var stoppedId: String? = null
        private var running: ChargeWatchService? = null
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watching: Job? = null
    // 끝난 확인(IO 스레드)이 새 신청을 보는 서비스를 멈추지 않게 본다.
    @Volatile private var purchaseId: String? = null
    // 지금 보이는 단계 알림과 그 신청. 같은 신청 창을 다시 열어 포그라운드를 다시 걸 때 처음 문구로 되돌리지 않게 쓴다.
    @Volatile private var step: Pair<String, android.app.Notification>? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra(EXTRA_PURCHASE)
        val amount = intent?.getIntExtra(EXTRA_AMOUNT, 0) ?: 0
        val count = intent?.getLongExtra(EXTRA_COUNT, 0L) ?: 0L
        val code = intent?.getStringExtra(EXTRA_CODE)
        DcCleanerNotifier(this).createNotificationChannel()
        // startForegroundService 뒤에는 곧바로 포그라운드로 올라와야 한다.
        // dataSync 하루 실행 한도(삭제 서비스와 같이 씀)를 다 썼으면 거절되므로 앱이 죽지 않게 그냥 끝낸다.
        val continuing = id != null && id == purchaseId && watching?.isActive == true
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID,
                step?.takeIf { continuing && it.first == id }?.second
                    // 카카오톡에 가 있는 동안 보이는 제목. 이용자가 할 일(코드 보내기)을 말한다("충전 확인 중"이면 기다리면 되는 줄 안다).
                    ?: ongoing(code?.let { "카톡으로 코드를 보내 주세요 · $it" } ?: "카톡에 충전 메시지를 보내 주세요", "보내면 보통 1분 안에 송금 안내가 와요"),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0)
        } catch (_: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        running = this
        if (id == null || amount <= 0 || id == stoppedId) {
            purchaseId = null
            watching?.cancel()
            stopSelf()
            return START_NOT_STICKY
        }
        if (!continuing) {
            // 취소된 이전 확인이 finally에서 stopSelf하지 않도록 신청 ID를 먼저 바꾼다.
            purchaseId = id
            watching?.cancel()
            watching = scope.launch { watch(id, amount, count) }
        }
        return START_NOT_STICKY
    }

    private suspend fun watch(id: String, amount: Int, count: Long) {
        val backend = SupabaseProxyCleanerBackend(AndroidProxyCleanerStorage(applicationContext))
        try {
            var seen = false
            val deadline = SystemClock.elapsedRealtime() + MAX_WATCH_MILLIS
            while (SystemClock.elapsedRealtime() < deadline) {
                delay(POLL_MILLIS)
                // 네트워크·세션 문제는 다음 확인 때 다시 본다.
                val (status, requestSeen) = try { backend.purchaseProgress(id) }
                    catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: continue
                if (status == "credited") {
                    alert("충전됐어요 · ${String.format(Locale.US, "%,d", count)}개 지울 수 있어요")
                    return
                }
                if (requestSeen && !seen) {
                    seen = true
                    val message = "메시지를 확인했어요. 오픈채팅에서 ${formatWon(amount.toDouble())}을 송금해 주세요."
                    val notification = ongoing("${formatWon(amount.toDouble())}을 송금해 주세요", message)
                    step = id to notification
                    notify(notification)
                    alert(message)
                }
            }
        } finally {
            backend.close()
            if (purchaseId == id) stopSelf()
        }
    }

    /** 충전 탭이나 신청 창을 보고 있으면 화면이 단계를 보여 주므로 알리지 않는다. */
    private fun alert(message: String) {
        if (!ScreenInView.showing(NoticeScreen.CHARGE)) DcCleanerNotifier(this).showChargeNotification(message)
    }

    private fun notify(notification: android.app.Notification) {
        runCatching { androidx.core.app.NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, notification) }
    }

    private fun ongoing(title: String, text: String) = NotificationCompat.Builder(this, DcCleanerService.CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_stat_notify)
        .setContentTitle(title)
        .setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        // 누르면 충전 탭(신청 단계가 보이는 곳). 요청 번호는 이 알림 번호라 다른 알림의 PendingIntent를 덮어쓰지 않는다.
        .setContentIntent(PendingIntent.getActivity(this, NOTIFICATION_ID,
            DcCleanerNotifier.launcherIntent(this).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(DcCleanerNotifier.EXTRA_OPEN_CHARGE, true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        .build()

    /** Android 15+ dataSync 실행 한도에 걸리면 곧바로 멈춰야 한다(안 그러면 앱이 강제 종료된다). */
    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    private fun stopNow() {
        purchaseId = null
        watching?.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        if (running === this) running = null
        scope.cancel()
        super.onDestroy()
    }
}

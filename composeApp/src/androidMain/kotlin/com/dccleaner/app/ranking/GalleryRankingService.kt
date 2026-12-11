package com.dccleaner.app.ranking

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
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.dccleaner.app.runtime.NoticeScreen
import com.dccleaner.app.runtime.ScreenInView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 갤창랭킹을 만드는 동안만 앱 프로세스를 붙잡는다. 작업은 [GalleryRankingRunner]가 하고,
 * 이 서비스는 진행 알림을 보여 주다가 끝나면 결과를 알리고 스스로 멈춘다.
 */
class GalleryRankingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watch: Job? = null
    private var lastStartId = 0
    /** 모으는 동안 폰이 잠들어 요청이 멈추지 않게 잡는다(리캡·삭제 서비스와 같은 PARTIAL). 끝·취소·실패·서비스가 내려갈 때 놓는다. */
    private var wakeLock: PowerManager.WakeLock? = null
    /** 지금 잡은 웨이크락이 저절로 풀리는 때(elapsedRealtime). */
    private var wakeUntil = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "갤창랭킹", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "갤창랭킹을 만드는 동안 보이는 진행 알림" }
            )
            // 결과는 삭제 완료와 같은 무게(소리·헤드업)로 완료 채널에 보낸다. 채널은 앱(app 모듈 DcCleanerNotifier)이 이름·설명을 정해 만든다.
            // 앱을 켠 뒤 서비스가 한 번도 안 떠 아직 없을 때만 같은 이름으로 만든다(있으면 사용자가 바꾼 설정을 건드리지 않는다).
            if (manager.getNotificationChannel(RESULT_CHANNEL) == null) manager.createNotificationChannel(
                NotificationChannel(RESULT_CHANNEL, "작업 완료 알림", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) }
            )
        }
        lastStartId = startId
        // 안드로이드 15부터 dataSync는 하루 시간 한도가 있다. 다 쓰면 시작이 막히는데, 그래도 앱이 켜져 있는 동안은 계속 만든다.
        val started = runCatching {
            ServiceCompat.startForeground(
                this, PROGRESS_ID, progressNotification(RankingNotice("갤창랭킹 만드는 중", "갤러리를 확인하고 있어요", null, CrawlProgress.Stage.RESOLVING)),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
            )
        }.isSuccess
        if (!started) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        // 시작 신호가 닿기 전에 이미 끝났으면 잡지 않는다(감시가 같은 값에 다시 반응하지 않아 최대 4시간 남는다).
        if (GalleryRankingRunner.state.value is GalleryRankingState.Running) holdWakeLock(null)
        if (watch == null) watch = scope.launch {
            // 진행은 값이 바뀔 때만·2초 간격으로 그리고(댓글은 여러 스레드가 진행을 알려 초마다 수십 번 바뀐다), 단계가 바뀌거나 끝나면 바로.
            // 한 줄로 차례대로 받아야 끝난 뒤에 밀려 있던 진행 알림이 다시 뜨지 않는다.
            GalleryRankingRunner.state
                .map { if (it is GalleryRankingState.Running) RankingNotice("${it.galleryName ?: "갤창랭킹"} 만드는 중",
                    progressText(it.progress), rankingProgressPercent(it.progress), it.progress.stage) else it }
                .collectAsProgressNotification({ (it as? RankingNotice)?.stage ?: it }) { value ->
                    if (value is RankingNotice) {
                        manager.notify(PROGRESS_ID, progressNotification(value))
                        // 남은 시간이 처음 잡은 시간 제한보다 길어지면 늘린다. 건너뛴 뒤·마무리처럼 어림이 없으면 그대로 둔다.
                        ((GalleryRankingRunner.state.value as? GalleryRankingState.Running)?.progress?.etaSeconds)?.let(::holdWakeLock)
                        return@collectAsProgressNotification
                    }
                    // 갤창랭킹 화면을 보고 있으면 결과가 이미 보여 알리지 않는다.
                    if (!ScreenInView.showing(NoticeScreen.RANKING)) when (value) {
                        is GalleryRankingState.Done -> manager.notify(RESULT_ID, resultNotification(
                            "갤창랭킹이 완성됐어요", "${value.result.gallery.name} · 눌러서 결과 보기"))
                        is GalleryRankingState.Failed -> manager.notify(RESULT_ID, resultNotification(
                            "갤창랭킹을 만들지 못했어요", value.message))
                        else -> Unit
                    }
                    releaseWakeLock()
                    ServiceCompat.stopForeground(this@GalleryRankingService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    // 끝난 뒤 곧바로 다시 시작했다면 새 시작은 멈추지 않는다.
                    stopSelf(lastStartId)
                }
        }
        return START_NOT_STICKY
    }

    /** 안드로이드 15+: dataSync 시간 한도를 다 쓰면 불린다. 몇 초 안에 멈추지 않으면 앱이 죽으니 바로 내려간다. */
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
     * 시간 제한: 처음(남은 시간을 모를 때)은 4시간. 다 끝나기까지 남은 시간을 알면 그 2배 + 10분(15분~4시간)이고,
     * 그 끝이 지금 잡은 제한보다 1분 넘게 늦을 때만 다시 잡아 늘린다(진행 알림마다 다시 잡지 않게). 멈춘 채 진행이 없으면 저절로 풀린다.
     */
    private fun holdWakeLock(etaSeconds: Long?) {
        val limit = etaSeconds?.let { (it * 2 + 10 * 60) * 1_000L }?.coerceIn(WAKE_MIN_MILLIS, WAKE_MAX_MILLIS) ?: WAKE_MAX_MILLIS
        val until = SystemClock.elapsedRealtime() + limit
        if (wakeLock?.isHeld == true && until < wakeUntil + 60_000L) return
        runCatching {
            val lock = wakeLock ?: getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DcCleaner::GalleryRankingWakeLock")
                .apply { setReferenceCounted(false) }
                .also { wakeLock = it }
            lock.acquire(limit)
            wakeUntil = until
        }
    }

    private fun releaseWakeLock() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
    }

    private fun progressText(progress: CrawlProgress) = when (progress.stage) {
        CrawlProgress.Stage.RESOLVING -> "갤러리를 확인하고 있어요"
        // 화면과 같이: 목록을 읽는 동안 댓글도 함께 받고, 목록이 끝나면 남은 댓글을 받는다.
        CrawlProgress.Stage.POSTS -> "글과 댓글 모으는 중 · 글 ${"%,d".format(progress.posts)}개"
        CrawlProgress.Stage.COMMENTS -> if (progress.skipping) "댓글을 건너뛰고 글로만 만드는 중" else "남은 댓글 ${"%,d".format(progress.commentRequestsDone)}/${"%,d".format(progress.commentRequestsTotal)}쪽 모으는 중"
    // 남은 시간은 화면처럼 단계가 아니라 다 끝나기까지다. 알림은 접힌 한 줄이라 '다 끝나기까지' 없이 짧게(제목이 '만드는 중').
    } + (formatEta(progress.etaSeconds)?.let { " · $it" } ?: "")

    private fun progressNotification(notice: RankingNotice) = builder(CHANNEL, notice.title, notice.text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .apply { if (notice.percent == null) setProgress(0, 0, true) else setProgress(100, notice.percent, false) }
        .build()

    private fun resultNotification(title: String, text: String) = builder(RESULT_CHANNEL, title, text)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setDefaults(Notification.DEFAULT_ALL)
        .setAutoCancel(true)
        .build()

    private fun builder(channel: String, title: String, text: String): NotificationCompat.Builder {
        // 알림을 누르면 앱 첫 화면이 아니라 갤창랭킹 화면(진행 상황·결과)을 연다. 이미 떠 있으면 그 화면이 새 요청을 받는다.
        val launch = packageManager.getLaunchIntentForPackage(packageName)?.let {
            // 런처 인텐트에는 패키지가 없다. 같게 맞춰야 나중에 런처로 열 때 화면이 하나 더 쌓이지 않는다.
            it.setPackage(null).putExtra(EXTRA_OPEN_GALLERY_RANKING, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            PendingIntent.getActivity(this, PROGRESS_ID, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        return NotificationCompat.Builder(this, channel)
            // 상태 표시줄 아이콘은 모양만 쓰여서 앱 아이콘을 넣으면 흰 덩어리가 된다. 흰 실루엣은 app 모듈에 있어 이름으로 찾는다.
            .setSmallIcon(
                resources.getIdentifier("ic_stat_notify", "drawable", packageName).takeIf { it != 0 } ?: applicationInfo.icon,
            )
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(launch)
    }

    companion object {
        private const val CHANNEL = "gallery_ranking"
        /** app 모듈 DcCleanerNotifier의 완료 채널과 같은 id. */
        private const val RESULT_CHANNEL = "DCCLEANER_COMPLETION_CHANNEL"
        private const val PROGRESS_ID = 4_301
        private const val RESULT_ID = 4_302
        private const val WAKE_MIN_MILLIS = 15 * 60 * 1_000L
        private const val WAKE_MAX_MILLIS = 4 * 60 * 60 * 1_000L

        /** 갤창랭킹 화면을 열면 이미 와 있던 완성·실패 알림을 지운다. */
        fun cancelResultNotification(context: Context) =
            context.getSystemService(NotificationManager::class.java).cancel(RESULT_ID)
    }
}

/** 갤창랭킹 알림으로 앱을 열 때 붙이는 표시. 앱이 받으면 갤창랭킹 화면으로 간다. */
const val EXTRA_OPEN_GALLERY_RANKING = "open_gallery_ranking"

private data class RankingNotice(val title: String, val text: String, val percent: Int?, val stage: CrawlProgress.Stage)

/**
 * 갤창랭킹 진행 막대(0~100). 글 모으기 0~40, 댓글 40~100. 갤러리 확인·시작 페이지 찾기·댓글 건너뛴 뒤·댓글 다 받은 뒤 마무리처럼
 * 얼마나 남았는지 모르면 null(움직이는 막대). 화면 진행 카드와 같은 때 막대를 숨긴다.
 */
fun rankingProgressPercent(progress: CrawlProgress): Int? = when (progress.stage) {
    CrawlProgress.Stage.RESOLVING -> null
    CrawlProgress.Stage.POSTS ->
        if (progress.seeking || progress.reachedDate == null) null else (progress.listFraction.coerceIn(0f, 1f) * 40).toInt()
    CrawlProgress.Stage.COMMENTS ->
        if (progress.skipping || progress.commentRequestsDone >= progress.commentRequestsTotal) null
        else 40 + progress.commentRequestsDone * 60 / progress.commentRequestsTotal
}

/** 진행 알림을 다시 그릴 최소 간격. 시스템도 앱 하나의 알림 갱신을 초당 몇 번으로 묶는다. */
const val PROGRESS_NOTIFY_GAP_MILLIS = 2_000L

/**
 * 진행 알림을 다시 그리기 전에 기다릴 시간. 상태(작업 종류·단계·캡챠 등)가 바뀌었거나 처음이면 바로(0),
 * 아니면 마지막으로 그린 뒤 [gapMillis]가 지날 때까지.
 */
fun progressNotifyDelay(nowMillis: Long, lastShownAtMillis: Long?, stateChanged: Boolean, gapMillis: Long = PROGRESS_NOTIFY_GAP_MILLIS): Long =
    if (stateChanged || lastShownAtMillis == null) 0 else (lastShownAtMillis + gapMillis - nowMillis).coerceIn(0, gapMillis)

/**
 * 진행 알림 그리기: 값이 바뀔 때만, 최소 [PROGRESS_NOTIFY_GAP_MILLIS] 간격으로, 기다리는 동안 들어온 마지막 값은 남은 시간 뒤 꼭 그린다.
 * [stateOf]가 바뀌면(시작·캡챠·멈춤 같은 상태 변화) 바로 그린다. 삭제 서비스(app 모듈)도 같이 쓴다. [clock]은 시험용.
 */
suspend fun <T> Flow<T>.collectAsProgressNotification(
    stateOf: (T) -> Any?,
    clock: () -> Long = SystemClock::elapsedRealtime,
    redrawStateChange: Boolean = false,
    show: (T) -> Unit
) {
    var lastState: Any? = null
    var lastShownAt: Long? = null
    distinctUntilChanged().collectLatest { value ->
        val state = stateOf(value)
        val stateChanged = state != lastState
        // 새 값이 오면 이 기다림은 취소되고 새 값으로 다시 잰다(마지막으로 그린 시각은 그대로라 간격이 늘어나지 않는다).
        delay(progressNotifyDelay(clock(), lastShownAt, stateChanged))
        show(value)
        lastState = state
        lastShownAt = clock()
        // [redrawStateChange]: 상태가 바뀐 그림은 간격 뒤 한 번 더 그린다. 짧은 사이 연달아 온 갱신은 안드로이드가 버릴 수 있어
        // (삭제 끝 → 자동 정리만 남음) 끝 상태가 안 그려지고 "삭제 중"이 남는다. 그새 새 값이 오면 취소되고 그 값이 그려진다.
        if (redrawStateChange && stateChanged) {
            delay(PROGRESS_NOTIFY_GAP_MILLIS)
            show(value)
            lastShownAt = clock()
        }
    }
}

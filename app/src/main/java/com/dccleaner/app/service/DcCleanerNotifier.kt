package com.dccleaner.app.service

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.dccleaner.app.MainActivity
import com.dccleaner.app.R
import com.dccleaner.app.dm.DM_NEWS_PLAIN
import com.dccleaner.app.model.DeleteItemCounts
import com.dccleaner.app.runtime.CAPTCHA_NOTICE_BODY
import com.dccleaner.app.runtime.CAPTCHA_NOTICE_TITLE
import com.dccleaner.app.runtime.splitNotice
import com.dccleaner.app.ui.screen.sharedDeleteProgress
import com.dccleaner.app.ui.screen.sharedDeleteProgressLine
import java.util.Locale

class DcCleanerNotifier(
    private val context: Context
) {
    companion object {
        /** 닉네임이 든 디엠 알림이 떠 있는 동안 화면이 꺼지기를 기다리는 것. 앱에 하나만 둔다. */
        @Volatile private var dmNameHider: BroadcastReceiver? = null

        /**
         * 앱 아이콘과 같은 모양(MAIN·LAUNCHER)으로 앱을 여는 인텐트. 알림·바로가기로 연 작업도 나중에 아이콘으로 열 때 같은 작업으로 보여
         * 화면이 하나 더 쌓이지 않는다(갤창랭킹 알림과 같게).
         */
        fun launcherIntent(context: Context): Intent =
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClass(context, MainActivity::class.java)

        /** 멈춘 삭제 알림으로 들어올 때 그 작업의 로그인 아이디(로그아웃 상태면 로그인 칸을 채운다). */
        const val EXTRA_STOPPED_LOGIN_ID = "stopped_login_id"
        /** 삭제 완료 알림을 누르면 클리너 탭(결과 바·결과 창이 있는 곳)을 연다. */
        const val EXTRA_OPEN_CLEANER = "open_cleaner"
        /** "지우지 못하고 있어요" 알림을 누르면 댓글 자동 정리 화면을 연다. */
        const val EXTRA_OPEN_COMMENT_CLEANER = "open_comment_cleaner"
        /** 충전 신청서 알림으로 들어오면 충전 탭을 연다. */
        const val EXTRA_OPEN_CHARGE = "open_charge"
        /** 캡챠 알림을 누르면 닫아 둔 캡챠 화면도 다시 연다. */
        const val EXTRA_OPEN_CAPTCHA = "open_captcha"
        /** 방명록 결과 알림을 누르면 방명록 탭을 연다. */
        const val EXTRA_OPEN_GUESTBOOK = "open_guestbook"
        /** 새 디엠 알림을 누르면 디엠 화면을 연다. */
        const val EXTRA_OPEN_DM = "open_dm"
        /** 누르면 열 디엠 대화([com.dccleaner.app.dm.DmChatRef]). */
        const val EXTRA_DM_CHAT = "dm_chat"
        /** 초고속 삭제 결과 알림을 누르면 그 작업(값: 작업 ID)의 진행 창(결과)을 연다. */
        const val EXTRA_OPEN_FAST_RESULT = "open_fast_result"
        /** 댓글 자동 정리만 돌 때 고정 알림 번호. 삭제·방명록 고정 알림([DcCleanerService.NOTIFICATION_ID])과 번호를 나눈다([ongoingNotificationId]). */
        const val COMMENT_CLEANER_NOTIFICATION_ID = 11
        private const val COMPLETION_CHANNEL_ID = "DCCLEANER_COMPLETION_CHANNEL"
        private const val COMPLETION_NOTIFICATION_ID = 3
        // 초고속 삭제 결과는 일반 삭제 결과와 서로 덮어쓰지 않게 따로 둔다(둘이 같이 돌 수 있다).
        private const val RESTRICTED_NOTIFICATION_ID = 6
        // 충전 알림은 작업 완료 알림을 덮어쓰지 않게 따로 둔다.
        private const val CHARGE_NOTIFICATION_ID = 4
        private const val COMMENT_FAILING_NOTIFICATION_ID = 7
        // 방명록 결과는 삭제 완료 알림과 서로 덮어쓰지 않게 따로 둔다.
        private const val GUESTBOOK_NOTIFICATION_ID = 8
        private const val DM_NOTIFICATION_ID = 12
        const val DM_WATCH_NOTIFICATION_ID = 13
        private const val DM_WATCH_CHANNEL_ID = "DCCLEANER_DM_WATCH_CHANNEL"
        const val DM_CHANNEL_ID = "DCCLEANER_DM_CHANNEL"
        private const val INTERRUPTION_CHANNEL_ID = "DCCLEANER_INTERRUPTION_CHANNEL"
        private const val INTERRUPTION_NOTIFICATION_BASE_ID = 10_000
        // 댓글 자동 정리만 돌 때의 고정 알림. 설정에서 이것만 끄면 알림은 안 보이고 자동 정리는 계속 돈다(사용자 2026-12-05).
        private const val COMMENT_CLEANER_CHANNEL_ID = "DCCLEANER_COMMENT_CLEANER_CHANNEL"
    }

    fun createNotificationChannel() {
        val channel = NotificationChannel(
            DcCleanerService.CHANNEL_ID,
            "백그라운드 작업",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "삭제·방명록이 도는 동안과 충전 확인을 기다리는 동안 보이는 알림"
        }

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.createNotificationChannel(channel)

        // 최소(MIN)로 두어도 안드로이드가 포그라운드 서비스 알림은 '낮음'으로 올린다. 숨기기는 사용자가 이 묶음을 끄는 것으로.
        notificationManager.createNotificationChannel(
            NotificationChannel(COMMENT_CLEANER_CHANNEL_ID, "댓글 자동 정리", NotificationManager.IMPORTANCE_LOW).apply {
                description = "댓글 자동 정리만 켜져 있을 때 보이는 알림. 꺼도 자동 정리는 계속 돌아요"
                setShowBadge(false)
            }
        )

        val completionChannel = NotificationChannel(
            COMPLETION_CHANNEL_ID,
            "작업 완료 알림",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "삭제·초고속 삭제·방명록·갤창랭킹·반고닉 글 찾기가 끝났을 때, 충전 단계(송금 안내·충전됨·충전 미완료), 댓글 자동 정리가 막혔을 때"
            enableVibration(true)
        }
        notificationManager.createNotificationChannel(completionChannel)
        notificationManager.createNotificationChannel(
            NotificationChannel(DM_CHANNEL_ID, "디엠", NotificationManager.IMPORTANCE_HIGH).apply { description = "새 디엠이 왔을 때" })
        notificationManager.createNotificationChannel(
            NotificationChannel(DM_WATCH_CHANNEL_ID, "디엠 빠른 알림", NotificationManager.IMPORTANCE_LOW).apply {
                description = "빠른 알림을 켜 둔 동안 보이는 알림. 꺼도 새 디엠은 계속 확인해요"
                setShowBadge(false)
            })
        // 3.2.0에서 뺀 리캡의 채널이 폰 알림 설정에 남지 않게.
        notificationManager.deleteNotificationChannel("my_recap")

        val captchaChannel = NotificationChannel(
            DcCleanerService.CAPTCHA_CHANNEL_ID,
            "캡챠 해결 알림",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "삭제 중 캡챠를 풀어야 할 때, 삭제 제한 말머리 글을 지울지 답해야 할 때"
            enableVibration(true)
        }
        notificationManager.createNotificationChannel(captchaChannel)

        val interruptionChannel = NotificationChannel(
            INTERRUPTION_CHANNEL_ID,
            "삭제 작업 중단 알림",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "삭제가 멈췄을 때"
            enableVibration(true)
        }
        notificationManager.createNotificationChannel(interruptionChannel)
    }

    fun showCaptchaNotification() {
        val intent = createResumeIntent(null).putExtra(EXTRA_OPEN_CAPTCHA, true)
        val pendingIntent = PendingIntent.getActivity(
            context,
            // 요청 번호는 알림 id로 나눈다. 같은 번호·같은 화면(Activity)이면 나중 알림의 표시(extra)가 앞 알림을 덮어쓴다.
            DcCleanerService.CAPTCHA_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, DcCleanerService.CAPTCHA_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(CAPTCHA_NOTICE_TITLE)
            .setContentText(CAPTCHA_NOTICE_BODY)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(DcCleanerService.CAPTCHA_NOTIFICATION_ID, notification)
    }

    /** 삭제 제한 말머리 글을 지울지 앱에서 답해야 할 때. 캡챠 알림 채널(사용자 확인이 필요한 알림)을 같이 쓴다. 누르면 클리너 탭(질문 창은 앱 위에 저절로 뜬다). */
    fun showRestrictedNotification(galleryName: String) {
        val pendingIntent = PendingIntent.getActivity(
            context,
            RESTRICTED_NOTIFICATION_ID,
            createResumeIntent(null).putExtra(EXTRA_OPEN_CLEANER, true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, DcCleanerService.CAPTCHA_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle("삭제 제한 말머리 글을 삭제할까요?")
            .setContentText("$galleryName 갤러리에서 건너뛴 글이 있어요. 앱에서 골라 주세요.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(RESTRICTED_NOTIFICATION_ID, notification)
    }

    fun cancelRestrictedNotification() {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(RESTRICTED_NOTIFICATION_ID)
    }

    fun cancelCaptchaNotification() {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(DcCleanerService.CAPTCHA_NOTIFICATION_ID)
    }

    fun showInterruptionNotification(loginId: String?, title: String, contentText: String) {
        val stableId = interruptionNotificationId(loginId)
        val pendingIntent = PendingIntent.getActivity(
            context,
            stableId,
            createResumeIntent(loginId),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, INTERRUPTION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(stableId, notification)
    }

    /** 고정 알림(삭제·방명록·댓글 자동 정리가 하나로). 막대는 대표 작업 것만. */
    fun createOngoingNotification(notice: OngoingNotice): Notification {
        val intent = launcherIntent(context).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val channel = if (notice.compact) COMMENT_CLEANER_CHANNEL_ID else DcCleanerService.CHANNEL_ID
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            .apply { if (!notice.compact) setStyle(NotificationCompat.BigTextStyle().bigText(notice.text)) }
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .apply {
                when (val percent = notice.percent) {
                    null -> Unit
                    OngoingNotice.INDETERMINATE -> setProgress(0, 0, true)
                    else -> setProgress(100, percent, false)
                }
            }
            .build()
    }

    fun notify(id: Int, notification: Notification) {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(id, notification)
    }

    fun cancel(id: Int) {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(id)
    }

    /** 결과 알림. 제목은 결과 한 문장(알림 머리에 앱 이름이 이미 나온다), 본문은 숫자·다음 할 일. 요청 번호는 [id]로 나눈다. */
    private fun createCompletionNotification(
        id: Int,
        title: String,
        contentText: String,
        openCleaner: Boolean = false,
        openCommentCleaner: Boolean = false,
        openCharge: Boolean = false,
        openGuestbook: Boolean = false,
        fastJobId: String? = null,
        openDm: Boolean = false,
        dmChat: String? = null,
        channelId: String = COMPLETION_CHANNEL_ID,
        lockScreenVersion: Notification? = null,
        silent: Boolean = false
    ): Notification {
        val intent = launcherIntent(context).apply {
            // CLEAR_TOP: 앱 위에 다른 화면(예: Custom Tab)이 떠 있어도 걷어 내고 onNewIntent로 표시(extra)를 받게 한다.
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (openCleaner) putExtra(EXTRA_OPEN_CLEANER, true)
            if (openCommentCleaner) putExtra(EXTRA_OPEN_COMMENT_CLEANER, true)
            if (openCharge) putExtra(EXTRA_OPEN_CHARGE, true)
            if (openGuestbook) putExtra(EXTRA_OPEN_GUESTBOOK, true)
            fastJobId?.let { putExtra(EXTRA_OPEN_FAST_RESULT, it) }
            if (openDm) putExtra(EXTRA_OPEN_DM, true)
            dmChat?.let { putExtra(EXTRA_DM_CHAT, it) }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setDefaults(Notification.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setPublicVersion(lockScreenVersion)
            .setSilent(silent)
            .build()
    }

    /** 일반 삭제 결과. 제목·본문은 엔진이 정한 그대로 쓴다. */
    fun showCompletedNotification(title: String, contentText: String) {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(
            COMPLETION_NOTIFICATION_ID,
            createCompletionNotification(COMPLETION_NOTIFICATION_ID, title, contentText, openCleaner = true)
        )
    }

    /** 초고속 삭제 결과. 누르면 클리너 탭과 그 작업의 진행 창(결과). */
    fun showProxyFinishedNotification(jobId: String, title: String, contentText: String) {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(
            proxyFinishedNotificationId(jobId),
            createCompletionNotification(proxyFinishedNotificationId(jobId), title, contentText, fastJobId = jobId)
        )
    }

    /** 충전 단계 알림(송금 안내·충전됨). 한 줄 문구를 PC와 같게 제목·본문으로 나눈다. 누르면 충전 탭. */
    fun showChargeNotification(message: String) {
        val (title, text) = splitNotice(message)
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(
            CHARGE_NOTIFICATION_ID,
            createCompletionNotification(CHARGE_NOTIFICATION_ID, title, text, openCharge = true)
        )
    }

    /** 완료 채널 알림이 실제로 보이는지(앱 알림 권한과 그 채널이 켜짐). */
    fun canShowCompletionNotification(): Boolean =
        androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .getNotificationChannel(COMPLETION_CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE


    /** 댓글 자동 정리가 확인을 연달아 실패하기 시작했을 때(로그인 풀림이 가장 흔하다) 한 번. */
    fun showCommentCleanerFailingNotification() {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(
            COMMENT_FAILING_NOTIFICATION_ID,
            createCompletionNotification(COMMENT_FAILING_NOTIFICATION_ID, "댓글을 지우지 못하고 있어요",
                "로그인이 풀렸을 수 있어요 · 눌러서 확인해 주세요", openCommentCleaner = true)
        )
    }

    /** 앱이 꺼져 댓글 자동 정리가 멈췄을 때(로그인 세션이 메모리라 다시 로그인해야 돈다). 누르면 앱. 같은 번호라 다시 켜지면 같이 지운다. */
    fun showCommentCleanerStoppedNotification() {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(
            COMMENT_FAILING_NOTIFICATION_ID,
            createCompletionNotification(COMMENT_FAILING_NOTIFICATION_ID, "댓글 자동 정리가 멈췄어요",
                "앱을 열어 로그인해 주세요")
        )
    }

    /** 확인이 다시 되거나 댓글 자동 정리 화면을 열거나 감시가 다시 켜지면 지운다. */
    fun cancelCommentCleanerFailingNotification() {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(COMMENT_FAILING_NOTIFICATION_ID)
    }

    /** 충전 탭을 열면 이미 와 있던 충전 알림을 지운다. */
    fun cancelChargeNotification() {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(CHARGE_NOTIFICATION_ID)
    }

    /** 일반 삭제 결과(완료·[loginId] 작업의 멈춤) 알림을 지운다. 결과를 화면에서 봤다. */
    fun cancelDeletionResultNotifications(loginId: String?) {
        cancel(COMPLETION_NOTIFICATION_ID)
        cancel(interruptionNotificationId(loginId))
    }

    /** 방명록 탭을 열면 이미 와 있던 방명록 결과 알림을 지운다. */
    fun cancelGuestbookNotification() = cancel(GUESTBOOK_NOTIFICATION_ID)

    fun showGuestbookCompletedNotification(title: String, contentText: String) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(GUESTBOOK_NOTIFICATION_ID,
            createCompletionNotification(GUESTBOOK_NOTIFICATION_ID, title, contentText, openGuestbook = true))
    }

    /**
     * 글 내용은 적지 않는다. 잠금 화면에는 [hidden]만 보인다: 잠긴 동안 오면 제목을 바꾸고, 온 뒤 화면을 끄면 [hidden]으로 조용히 다시 올린다
     * (폰 설정이 "모든 알림 내용 표시"면 가린 판(publicVersion)을 쓰지 않는다).
     */
    fun showDmNotification(title: String, contentText: String, hidden: String = DM_NEWS_PLAIN, chat: String? = null) {
        createNotificationChannel()
        // 화면만 꺼지고 아직 안 잠겼을 수도 있다.
        val locked = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked || !context.getSystemService(PowerManager::class.java).isInteractive
        stopHidingDmName()
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(DM_NOTIFICATION_ID,
            dmNotification(if (locked) hidden else title, contentText, dmNotification(hidden, contentText, chat = chat), chat = chat))
        if (!locked && title != hidden) hideDmNameWhenScreenTurnsOff(hidden, contentText, chat)
    }

    private fun dmNotification(title: String, contentText: String, lockScreenVersion: Notification? = null, silent: Boolean = false, chat: String? = null) =
        createCompletionNotification(DM_NOTIFICATION_ID, title, contentText, openDm = true, dmChat = chat, channelId = DM_CHANNEL_ID, lockScreenVersion = lockScreenVersion, silent = silent)

    // shortcut: 화면을 끄기 전에 폰이 앱을 끝냈으면 닉네임이 남는다(그때는 publicVersion만 지킨다). 신고가 있으면 닉네임을 늘 빼는 것으로 바꾼다.
    private fun hideDmNameWhenScreenTurnsOff(hidden: String, contentText: String, chat: String?) {
        val app = context.applicationContext
        val hider = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (dmNameHider !== this) return
                stopHidingDmName()
                val manager = app.getSystemService(NotificationManager::class.java)
                // 이미 지운 알림을 되살리지 않는다.
                if (manager.activeNotifications.any { it.id == DM_NOTIFICATION_ID }) manager.notify(DM_NOTIFICATION_ID, dmNotification(hidden, contentText, chat = chat, silent = true))
            }
        }
        synchronized(DcCleanerNotifier::class.java) { stopHidingDmName(); app.registerReceiver(hider, IntentFilter(Intent.ACTION_SCREEN_OFF)); dmNameHider = hider }
    }

    private fun stopHidingDmName() = synchronized(DcCleanerNotifier::class.java) {
        dmNameHider?.let { context.applicationContext.unregisterReceiver(it) }
        dmNameHider = null
    }

    /** 디엠 화면을 열면 이미 와 있던 디엠 알림을 지운다. */
    fun cancelDmNotification() { stopHidingDmName(); cancel(DM_NOTIFICATION_ID) }

    fun dmWatchNotification(): Notification {
        createNotificationChannel()
        return NotificationCompat.Builder(context, DM_WATCH_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle("새 디엠을 확인하고 있어요")
            .setContentText("디엠 메뉴의 빠른 알림에서 끌 수 있어요")
            .setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(context, DM_WATCH_NOTIFICATION_ID,
                launcherIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(EXTRA_OPEN_DM, true),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    private fun createResumeIntent(loginId: String?): Intent =
        launcherIntent(context).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            loginId?.takeIf(String::isNotBlank)?.let { putExtra(EXTRA_STOPPED_LOGIN_ID, it) }
        }

    private fun interruptionNotificationId(loginId: String?): Int =
        loginId?.takeIf(String::isNotBlank)?.let(::stableNotificationId) ?: INTERRUPTION_NOTIFICATION_BASE_ID

    private fun stableNotificationId(loginId: String): Int =
        INTERRUPTION_NOTIFICATION_BASE_ID +
                ((loginId.hashCode() and Int.MAX_VALUE) % 1_000_000_000)
}

/** 초고속 끝남 알림 번호. 작업마다 달라 계정을 바꿔 돌린 작업끼리 덮어쓰지 않는다. 중단 알림 범위(10,000~약 10억) 위에 둔다. */
internal fun proxyFinishedNotificationId(jobId: String): Int = 1_100_000_000 + (jobId.hashCode() and Int.MAX_VALUE) % 1_000_000_000

/**
 * 고정 알림 한 장. [percent]: 0~100이면 막대, [INDETERMINATE]면 움직이는 막대, null이면 막대 없음. [state]가 바뀌면 간격을 기다리지 않고 바로 그린다.
 * [compact]면 펼치는 모양·버튼 없이 한 줄로 두고 "댓글 자동 정리" 알림 묶음에 보낸다(댓글 자동 정리만 돌 때, 사용자 2026-12-04·12-05:
 * "자동 정리 끄기" 버튼이 있으면 맨 위에서 펼쳐져 크게 보여 뺌).
 */
data class OngoingNotice(val title: String, val text: String, val percent: Int?, val state: String, val compact: Boolean = false) {
    companion object {
        const val INDETERMINATE = -1
    }
}

/**
 * 고정 알림 번호. 댓글 자동 정리만 남으면(채널이 "댓글 자동 정리"로 바뀜) 다른 번호를 쓴다. 같은 번호로 채널만 바꿔 보내면
 * 그 채널을 꺼 둔 사람은 새 알림이 버려지고 "삭제 중" 알림이 끝난 뒤에도 남는다. 서비스는 번호가 바뀌면 포그라운드를 새 번호로 다시 걸고 옛 것을 지운다.
 */
fun ongoingNotificationId(notice: OngoingNotice): Int =
    if (notice.compact) DcCleanerNotifier.COMMENT_CLEANER_NOTIFICATION_ID else DcCleanerService.NOTIFICATION_ID

/** 서비스에서 함께 도는 일들. 고정 알림 한 장([ongoingNotice])의 재료. */
data class RunningWork(
    val deleting: Boolean = false,
    /** "posting"·"comment". 시작 직후엔 빈 값일 수 있다. */
    val deleteType: String = "",
    val counts: DeleteItemCounts = DeleteItemCounts(),
    val accountTotals: Map<String, Int> = emptyMap(),
    /** 엔진의 갤러리 기준 진행률(0~1). */
    val engineProgress: Float = 0f,
    val galleriesDone: Int = 0,
    val galleriesTotal: Int = 0,
    val waitingCaptcha: Boolean = false,
    val guestbookSending: Boolean = false,
    val guestbookDone: Int = 0,
    val guestbookTotal: Int = 0,
    val commentCleaner: Boolean = false,
    val commentFailing: Boolean = false
)

/**
 * 삭제·방명록·댓글 자동 정리가 같은 고정 알림 한 장을 쓴다(번호는 [ongoingNotificationId]). 대표 작업은 삭제 > 방명록 > 댓글 자동 정리,
 * 막대는 대표 작업 것만, 함께 도는 다른 일은 본문 끝에 짧게 붙인다. 도는 일이 없으면 null.
 */
fun ongoingNotice(work: RunningWork): OngoingNotice? {
    val others = mutableListOf<String>()
    val main = when {
        work.deleting -> {
            if (work.guestbookSending) others += "방명록 보내는 중"
            if (work.commentCleaner) others += "댓글 자동 정리 켜짐"
            val known = (work.accountTotals[work.deleteType] ?: 0) > 0 || work.galleriesTotal > 0
            val line = sharedDeleteProgressLine(work.counts, work.accountTotals, work.deleteType, work.galleriesDone, work.galleriesTotal)
            OngoingNotice(
                title = when (work.deleteType) { "comment" -> "댓글 삭제 중"; "posting" -> "게시글 삭제 중"; else -> "삭제 중" },
                text = (if (work.waitingCaptcha) "캡챠를 풀면 이어서 지워요 · " else "") + line,
                percent = if (known) deletePercent(work) else OngoingNotice.INDETERMINATE,
                state = "delete:${work.deleteType}:${work.waitingCaptcha}"
            )
        }
        work.guestbookSending -> {
            if (work.commentCleaner) others += "댓글 자동 정리 켜짐"
            val total = work.guestbookTotal
            OngoingNotice(
                title = "방명록 보내는 중",
                text = if (total > 0) "${count(work.guestbookDone)} / ${count(total)}명 보냄" else "보낼 준비 중",
                percent = if (total > 0) (work.guestbookDone.coerceIn(0, total) * 100L / total).toInt() else OngoingNotice.INDETERMINATE,
                state = "guestbook"
            )
        }
        work.commentCleaner -> OngoingNotice(
            title = "댓글 자동 정리 중",
            // 지운 개수는 넣지 않는다: 지울 때마다 알림이 바뀌어 눈에 띄면 계속 들여다보게 된다(사용자 2026-12-04). 기록은 앱 화면에.
            text = if (work.commentFailing) "지우지 못하고 있어요 · 로그인이 풀렸을 수 있어요" else "차단할 댓글이 달리면 지워요",
            percent = null,
            state = "comment:${work.commentFailing}",
            compact = true
        )
        else -> return null
    }
    if (others.isEmpty()) return main
    return main.copy(text = (listOf(main.text) + others).joinToString(" · "), state = main.state + others)
}

/** 화면 진행 카드와 같은 %(개수 기준이면 끝나기 전엔 99에서 멈춘다). */
private fun deletePercent(work: RunningWork): Int =
    (sharedDeleteProgress(work.counts, work.accountTotals, work.deleteType, work.engineProgress).coerceIn(0f, 1f) * 100).toInt()

private fun count(value: Int) = String.format(Locale.US, "%,d", value)

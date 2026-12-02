package com.dccleaner.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.dccleaner.app.MainActivity
import com.dccleaner.app.R

class DcCleanerNotifier(
    private val context: Context
) {
    companion object {
        const val EXTRA_RESUME_TASK_ID = "resume_task_id"
        /** 삭제 완료 알림을 누르면 클리너 탭(결과 바·결과 창이 있는 곳)을 연다. */
        const val EXTRA_OPEN_CLEANER = "open_cleaner"
        /** "지우지 못하고 있어요" 알림을 누르면 댓글 자동 정리 화면을 연다. */
        const val EXTRA_OPEN_COMMENT_CLEANER = "open_comment_cleaner"
        /** 충전 신청서 알림으로 들어오면 충전 탭을 연다. */
        const val EXTRA_OPEN_CHARGE = "open_charge"
        /** 캡챠 알림을 누르면 닫아 둔 캡챠 화면도 다시 연다. */
        const val EXTRA_OPEN_CAPTCHA = "open_captcha"
        private const val COMPLETION_CHANNEL_ID = "DCCLEANER_COMPLETION_CHANNEL"
        private const val COMPLETION_NOTIFICATION_ID = 3
        private const val RESTRICTED_NOTIFICATION_ID = 6
        // 충전 알림은 작업 완료 알림을 덮어쓰지 않게 따로 둔다.
        private const val CHARGE_NOTIFICATION_ID = 4
        private const val COMMENT_FAILING_NOTIFICATION_ID = 7
        // 방명록 결과는 삭제 완료 알림과 서로 덮어쓰지 않게 따로 둔다.
        private const val GUESTBOOK_NOTIFICATION_ID = 8
        private const val INTERRUPTION_CHANNEL_ID = "DCCLEANER_INTERRUPTION_CHANNEL"
        private const val INTERRUPTION_NOTIFICATION_BASE_ID = 10_000
    }

    fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return

        val channel = NotificationChannel(
            DcCleanerService.CHANNEL_ID,
            "백그라운드 작업",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "삭제, 방명록, 댓글 자동 정리 진행 알림"
        }

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.createNotificationChannel(channel)

        val completionChannel = NotificationChannel(
            COMPLETION_CHANNEL_ID,
            "작업 완료 알림",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "삭제, 방명록 작업 완료 및 결과 알림"
            enableVibration(true)
        }
        notificationManager.createNotificationChannel(completionChannel)

        val captchaChannel = NotificationChannel(
            DcCleanerService.CAPTCHA_CHANNEL_ID,
            "캡챠 해결 알림",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "삭제 중 캡챠 해결이 필요할 때 알림"
            enableVibration(true)
        }
        notificationManager.createNotificationChannel(captchaChannel)

        val interruptionChannel = NotificationChannel(
            INTERRUPTION_CHANNEL_ID,
            "삭제 작업 중단 알림",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "삭제 작업을 이어서 진행해야 할 때 알림"
            enableVibration(true)
        }
        notificationManager.createNotificationChannel(interruptionChannel)
    }

    fun showCaptchaNotification(taskId: String? = null) {
        val intent = createResumeIntent(taskId).putExtra(EXTRA_OPEN_CAPTCHA, true)
        val pendingIntent = PendingIntent.getActivity(
            context,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, DcCleanerService.CAPTCHA_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle("캡챠 해결이 필요해요")
            .setContentText("삭제를 계속하려면 앱을 열어 캡챠를 풀어 주세요.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(DcCleanerService.CAPTCHA_NOTIFICATION_ID, notification)
    }

    /** 삭제 제한 말머리 글을 지울지 앱에서 답해야 할 때. 캡챠 알림 채널(사용자 확인이 필요한 알림)을 같이 쓴다. */
    fun showRestrictedNotification(galleryName: String) {
        val pendingIntent = PendingIntent.getActivity(
            context,
            RESTRICTED_NOTIFICATION_ID,
            createResumeIntent(null),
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

    fun showInterruptionNotification(taskId: String?, title: String, contentText: String) {
        val stableId = taskId?.takeIf(String::isNotBlank)?.let(::stableNotificationId)
            ?: INTERRUPTION_NOTIFICATION_BASE_ID
        val pendingIntent = PendingIntent.getActivity(
            context,
            stableId,
            createResumeIntent(taskId),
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

    fun createNotification(contentText: String): Notification =
        createServiceNotification("DC 클리너", contentText, ongoing = true)

    fun createGuestbookNotification(contentText: String = "방명록 전송 준비 중..."): Notification =
        createServiceNotification("DC 클리너", contentText, ongoing = true)

    private fun createServiceNotification(
        title: String,
        contentText: String,
        ongoing: Boolean
    ): Notification {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        
        return NotificationCompat.Builder(context, DcCleanerService.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(contentText)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .setOnlyAlertOnce(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun createCompletionNotification(
        contentText: String,
        title: String = "DC 클리너",
        openCleaner: Boolean = false,
        openCommentCleaner: Boolean = false,
        openCharge: Boolean = false
    ): Notification {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (openCleaner) putExtra(EXTRA_OPEN_CLEANER, true)
            if (openCommentCleaner) putExtra(EXTRA_OPEN_COMMENT_CLEANER, true)
            if (openCharge) putExtra(EXTRA_OPEN_CHARGE, true)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            // 충전 알림과 요청 번호를 나눠 서로의 표시(extra)를 덮어쓰지 않게 한다.
            when { openCleaner -> 1; openCommentCleaner -> 2; openCharge -> 3; else -> 0 },
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, COMPLETION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notify)
            .setContentTitle(title)
            .setContentText(contentText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contentText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setDefaults(Notification.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()
    }

    fun updateNotification(contentText: String) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(DcCleanerService.NOTIFICATION_ID, createNotification(contentText))
    }

    fun updateGuestbookNotification(contentText: String) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(
            DcCleanerService.NOTIFICATION_ID,
            createGuestbookNotification(contentText)
        )
    }

    fun showCompletedNotification(contentText: String) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(
            COMPLETION_NOTIFICATION_ID,
            createCompletionNotification(contentText, openCleaner = true)
        )
    }

    fun showChargeNotification(contentText: String) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(CHARGE_NOTIFICATION_ID, createCompletionNotification(contentText))
    }

    /** 완료 채널 알림이 실제로 보이는지(앱 알림 권한과 그 채널이 켜짐). */
    fun canShowCompletionNotification(): Boolean =
        androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                .getNotificationChannel(COMPLETION_CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE

    /** 신청서를 보내지 않고 충전 창을 닫은 사람에게 한 번. 누르면 충전 탭이 열리고, 충전 탭을 열면 [cancelChargeNotification]이 지운다. */
    fun showChargeReminderNotification(contentText: String) {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
            .notify(CHARGE_NOTIFICATION_ID, createCompletionNotification(contentText, openCharge = true))
    }

    /** 댓글 자동 정리가 확인을 연달아 실패하기 시작했을 때(로그인 풀림이 가장 흔하다) 한 번. */
    fun showCommentCleanerFailingNotification() {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(
            COMMENT_FAILING_NOTIFICATION_ID,
            createCompletionNotification("댓글을 지우지 못하고 있어요 · 로그인이 풀렸을 수 있어요", openCommentCleaner = true)
        )
    }

    /** 확인이 다시 되거나 댓글 자동 정리 화면을 열면 지운다. */
    fun cancelCommentCleanerFailingNotification() {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(COMMENT_FAILING_NOTIFICATION_ID)
    }

    /** 충전 탭을 열면 이미 와 있던 충전 알림을 지운다. */
    fun cancelChargeNotification() {
        (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(CHARGE_NOTIFICATION_ID)
    }

    fun showGuestbookCompletedNotification(title: String, contentText: String) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(GUESTBOOK_NOTIFICATION_ID, createCompletionNotification(contentText, title = title))
    }

    fun cancelNotification() {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(DcCleanerService.NOTIFICATION_ID)
    }

    private fun createResumeIntent(taskId: String?): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            taskId?.takeIf(String::isNotBlank)?.let { putExtra(EXTRA_RESUME_TASK_ID, it) }
        }

    private fun stableNotificationId(taskId: String): Int =
        INTERRUPTION_NOTIFICATION_BASE_ID +
                ((taskId.hashCode() and Int.MAX_VALUE) % 1_000_000_000)
}

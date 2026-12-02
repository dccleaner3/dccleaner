package com.dccleaner.app.service

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.os.PersistableBundle
import com.dccleaner.app.model.CreditPurchase
import com.dccleaner.app.model.addSeenJobId
import com.dccleaner.app.model.parseSeenJobIds
import com.dccleaner.app.platform.FunnelStep
import com.dccleaner.app.proxy.SupabaseProxyCleanerBackend
import com.dccleaner.app.runtime.NoticeScreen
import com.dccleaner.app.runtime.ScreenInView
import com.dccleaner.app.storage.AndroidProxyCleanerStorage
import com.dccleaner.app.ui.proxy.CHARGE_REMINDER_DELAY_MILLIS
import com.dccleaner.app.ui.proxy.CHARGE_REMINDER_MESSAGE
import com.dccleaner.app.ui.proxy.ChargeStage
import com.dccleaner.app.ui.proxy.shouldRemindCharge
import kotlinx.coroutines.CancellationException

/**
 * 신청서가 확인되기 전에 충전 창을 닫은 사람에게 15분 뒤 한 번 알린다. 앱이 백그라운드여도 돌게 JobScheduler 한 번짜리 예약을 쓴다
 * ([ProxyJobCheckService]가 받는다). 재부팅하면 예약이 사라진다(부팅 권한은 Play 보호 경고로 뺐다).
 */
object ChargeReminder {
    const val JOB_ID = 7302
    private const val EXTRA_PURCHASE = "purchase_id"
    private const val EXTRA_CLOSED_AT = "closed_at"
    private const val EXTRA_EXPIRES_AT = "expires_at"
    private const val PREFS = "charge_reminder"
    private const val KEY_REMINDED = "reminded"

    /** 새로 닫을 때마다 예약을 바꾼다(신청 하나만 기다린다). 예약이 실패해도 알림만 못 줄 뿐이라 앱을 멈추지 않는다. */
    fun schedule(context: Context, purchase: CreditPurchase) {
        val extras = PersistableBundle().apply {
            putString(EXTRA_PURCHASE, purchase.id)
            putLong(EXTRA_CLOSED_AT, System.currentTimeMillis())
            putLong(EXTRA_EXPIRES_AT, purchase.expiresAtMillis ?: 0L)
        }
        runCatching {
            context.getSystemService(JobScheduler::class.java).schedule(
                JobInfo.Builder(JOB_ID, ComponentName(context, ProxyJobCheckService::class.java))
                    .setMinimumLatency(CHARGE_REMINDER_DELAY_MILLIS)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setExtras(extras)
                    .build()
            )
        }
    }

    /** 충전 창을 다시 열면 그 창이 단계를 보여 주므로 예약을 지운다. */
    fun cancel(context: Context) {
        runCatching { context.getSystemService(JobScheduler::class.java).cancel(JOB_ID) }
    }

    // ponytail: 확인 요청이 한 번 실패하면 다시 시도하지 않고 알림을 건너뛴다. 놓치는 일이 잦으면 jobFinished(reschedule)로 바꾼다.
    internal suspend fun run(context: Context, extras: PersistableBundle) {
        val id = extras.getString(EXTRA_PURCHASE) ?: return
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val reminded = parseSeenJobIds(prefs.getString(KEY_REMINDED, null))
        val backend = SupabaseProxyCleanerBackend(AndroidProxyCleanerStorage(context.applicationContext))
        try {
            val progress = try { backend.purchaseProgress(id) }
                catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            if (!shouldRemindCharge(ChargeStage.SEND_REQUEST, extras.getLong(EXTRA_CLOSED_AT), System.currentTimeMillis(),
                    extras.getLong(EXTRA_EXPIRES_AT).takeIf { it > 0 }, progress?.first, progress?.second == true,
                    id in reminded, ScreenInView.showing(NoticeScreen.CHARGE),
                    // 알림 권한·채널이 꺼져 있으면 보이지 않으니 "보냄"으로 저장하지도, 세지도 않는다.
                    canNotify = DcCleanerNotifier(context).canShowCompletionNotification())) return
            prefs.edit().putString(KEY_REMINDED, addSeenJobId(reminded, id).joinToString(",")).apply()
            DcCleanerNotifier(context).showChargeReminderNotification(CHARGE_REMINDER_MESSAGE)
            try { backend.sendStep(FunnelStep.CHARGE_REMINDER) } catch (e: CancellationException) { throw e } catch (_: Exception) {}
        } finally {
            backend.close()
        }
    }
}

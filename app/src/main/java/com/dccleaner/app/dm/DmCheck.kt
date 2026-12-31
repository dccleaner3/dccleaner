package com.dccleaner.app.dm

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.service.DcCleanerNotifier
import com.dccleaner.app.service.ProxyJobCheckService
import com.dccleaner.app.storage.encryptedPreferences
import com.google.crypto.tink.subtle.X25519
import java.io.File

/** 안드로이드의 디엠: 켜 두면 앱을 꺼도 약 15분마다, 빠른 알림([DmWatchService])이 켜져 있으면 1~10분마다 새 글을 확인한다. 로그인 쿠키와 파일 키는 암호화 저장소에만 있고 백업에서 뺀다. */
object DmCheck {
    const val JOB_ID = 7303
    private const val PERIOD_MILLIS = 15 * 60_000L
    private const val PREFS = "dm_encrypted"
    private const val FILE_KEY = "file_key"
    private const val ACCOUNT = "account"
    private const val SESSION = "session"

    private object Curve : DmCurve {
        override fun newPrivate(): ByteArray = X25519.generatePrivateKey()
        override fun publicOf(privateKey: ByteArray): ByteArray = X25519.publicFromPrivate(privateKey)
        override fun shared(privateKey: ByteArray, peerPublic: ByteArray): ByteArray = X25519.computeSharedSecret(privateKey, peerPublic)
    }

    fun configure(context: Context) {
        val app = context.applicationContext
        DmCenter.configure(DmStore(File(app.noBackupFilesDir, "dm")) { fileKey(app) }, Curve, idleMillis = null) { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
        DmCenter.onNews = { title, chat ->
            // 빠른 알림이 안 돌면 앱이 쉬는 동안 화면이 꺼진 것을 제때 몰라 잠금 화면에 닉네임이 남을 수 있다: 처음부터 적지 않는다.
            DcCleanerNotifier(app).showDmNotification(if (DmWatchService.running) title else DM_NEWS_PLAIN, "눌러서 보기", chat = chat?.text())
        }
        DmCenter.alerts = DmPhoneAlerts.of(app)
        DmCenter.onActive = { cleaner -> if (cleaner == null) stop(app) else start(app, cleaner as Cleaner) }
    }

    @Synchronized private fun fileKey(context: Context): ByteArray {
        val prefs = encryptedPreferences(context, PREFS)
        prefs.getString(FILE_KEY, null)?.let { return it.unb64()!! }
        return randomBytes(32).also { check(prefs.edit().putString(FILE_KEY, it.b64()).commit()) }
    }

    @Synchronized private fun start(context: Context, cleaner: Cleaner) {
        encryptedPreferences(context, PREFS).edit().putString(ACCOUNT, cleaner.getUserId()).putString(SESSION, cleaner.exportSession()).apply()
        schedule(context)
    }

    /** 앱을 열거나 돌아올 때마다 부른다. 재부팅·업데이트·폰의 배터리 제한으로 사라진 확인을 다시 로그인하기 전에도 저장해 둔 로그인으로 잇는다. */
    @Synchronized fun resume(context: Context) {
        if (File(context.dataDir, "shared_prefs/$PREFS.xml").exists() && runCatching { encryptedPreferences(context, PREFS).getString(SESSION, null) }.getOrNull() != null) schedule(context)
    }

    private fun schedule(context: Context) {
        DmWatchService.sync(context, DmPhoneAlerts.of(context).fast.value)
        val scheduler = context.getSystemService(JobScheduler::class.java)
        if (scheduler.getPendingJob(JOB_ID) != null) return
        // 재부팅하면 멈추고, 앱을 다시 열면 [resume]이 다시 건다(초고속 삭제 감시와 같은 까닭).
        runCatching {
            scheduler.schedule(JobInfo.Builder(JOB_ID, ComponentName(context, ProxyJobCheckService::class.java))
                .setPeriodic(PERIOD_MILLIS).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build())
        }
    }

    @Synchronized private fun stop(context: Context) {
        // 디엠을 안 써 본 사람의 로그아웃에서는 보안 저장소를 열지 않는다. 곧바로 앱이 죽어도 로그인이 남지 않게 다 지운 뒤 멈춘다.
        if (File(context.dataDir, "shared_prefs/$PREFS.xml").exists()) runCatching { encryptedPreferences(context, PREFS).edit().remove(ACCOUNT).remove(SESSION).commit() }
        context.getSystemService(JobScheduler::class.java).cancel(JOB_ID)
        DmWatchService.sync(context, false)
    }

    suspend fun run(context: Context): DmProblem {
        if (GallogWork.storeFile == null) GallogWork.storeFile = File(context.filesDir, "gallog_block.txt")
        configure(context)
        var signedOut = false
        val result = DmCenter.checkInBackground {
            val prefs = encryptedPreferences(context, PREFS)
            val account = prefs.getString(ACCOUNT, null)
            val session = prefs.getString(SESSION, null)
            if (account == null || session == null) null.also { signedOut = true } else Cleaner().apply { restoreSession(account, session) }
        }
        // 앱이 꺼진 뒤의 확인은 쿠키만 있어 다시 로그인할 수 없다. 멈추고 한 번만 알린다.
        if (result == DmProblem.LOGIN) {
            stop(context)
            // 이미 로그아웃했는데 남은 알람이 깨웠다.
            if (!signedOut) DcCleanerNotifier(context).showDmNotification("디엠 확인이 멈췄어요", "다시 로그인하면 이어서 확인해요", hidden = "디엠 확인이 멈췄어요")
        }
        return result
    }
}

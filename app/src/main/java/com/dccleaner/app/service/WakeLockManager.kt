package com.dccleaner.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.os.PowerManager

class WakeLockManager(
    private val context: Context
) {
    private var wakeLock: PowerManager.WakeLock? = null
    /** [holdFor]가 잡는 짧은 잠금. 시간이 지나면 저절로 풀려 [release]와 따로 논다. */
    private var briefLock: PowerManager.WakeLock? = null

    val isHeld: Boolean
        get() = wakeLock?.isHeld == true

    @SuppressLint("WakelockTimeout")
    fun acquire() {
        try {
            if (wakeLock?.isHeld == true) {
                android.util.Log.d("DcCleanerService", "WakeLock already held")
                return
            }

            val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager

            // WakeLock is intentionally acquired without a timeout because deletion
            // tasks can run for extended periods. It is always explicitly released
            // in release() or when the service shuts down.
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "DcCleaner::DeletionWakeLock"
            ).apply {
                acquire()
            }

            android.util.Log.d("DcCleanerService", "WakeLock acquired")
        } catch (e: Exception) {
            android.util.Log.e("DcCleanerService", "Failed to acquire WakeLock", e)
        }
    }

    /** [millis] 동안만 폰을 깨워 둔다. 다시 부르면 그때부터 다시 센다. */
    fun holdFor(millis: Long) {
        try {
            val lock = briefLock ?: (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "DcCleaner::CommentGraceWakeLock")
                .apply { setReferenceCounted(false) }
                .also { briefLock = it }
            lock.acquire(millis)
        } catch (e: Exception) {
            android.util.Log.e("DcCleanerService", "Failed to hold WakeLock briefly", e)
        }
    }

    /** [holdFor]로 잡은 짧은 잠금을 시간 전에 푼다(댓글 자동 정리를 끌 때). */
    fun releaseBrief() {
        try {
            briefLock?.let { if (it.isHeld) it.release() }
        } catch (e: Exception) {
            android.util.Log.e("DcCleanerService", "Failed to release brief WakeLock", e)
        }
    }

    fun release() {
        try {
            wakeLock?.let {
                if (it.isHeld) {
                    it.release()
                }
            }
            wakeLock = null
        } catch (e: Exception) {
            android.util.Log.e("DcCleanerService", "Failed to release WakeLock", e)
        }
    }
}

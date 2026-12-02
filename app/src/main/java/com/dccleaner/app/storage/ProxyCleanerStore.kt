package com.dccleaner.app.storage

import android.content.Context
import com.dccleaner.app.platform.ProxyCleanerStorage

private const val ENCRYPTED_PREFERENCES_NAME = "proxy_cleaner_encrypted"
private const val PREFERENCES_NAME = "proxy_cleaner"
private const val REFRESH_TOKEN = "refresh_token"
private const val CONSENT = "consent_accepted"
private const val SEEN_JOB = "seen_finished_job_id"
private const val REVIEW_ASKED = "fast_review_asked"
private const val FAST_OPT_OUT = "fast_opt_out"
private const val CHARGE_REQUEST = "charge_request_id"

/**
 * Losing the refresh token hands the user a new code and strands their credits, so read
 * failures propagate instead of looking like "no token yet".
 */
class AndroidProxyCleanerStorage(context: Context) : ProxyCleanerStorage {
    private val appContext = context.applicationContext

    override fun readRefreshToken(): String? =
        encryptedPreferences(appContext, ENCRYPTED_PREFERENCES_NAME).getString(REFRESH_TOKEN, null)

    override fun writeRefreshToken(token: String) {
        check(encryptedPreferences(appContext, ENCRYPTED_PREFERENCES_NAME).edit().putString(REFRESH_TOKEN, token).commit())
    }

    override fun hasConsent(): Boolean =
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).getBoolean(CONSENT, false)

    override fun saveConsent() {
        check(appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).edit().putBoolean(CONSENT, true).commit())
    }

    override fun seenFinishedJobId(): String? =
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).getString(SEEN_JOB, null)

    override fun saveSeenFinishedJobId(jobId: String) {
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).edit().putString(SEEN_JOB, jobId).apply()
    }

    override fun fastReviewAsked(): Boolean =
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).getBoolean(REVIEW_ASKED, false)

    override fun saveFastReviewAsked() {
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).edit().putBoolean(REVIEW_ASKED, true).apply()
    }

    override fun fastOptOut(): Boolean =
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).getBoolean(FAST_OPT_OUT, false)

    override fun saveFastOptOut(off: Boolean) {
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).edit().putBoolean(FAST_OPT_OUT, off).apply()
    }

    override fun chargeRequestId(): String? =
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).getString(CHARGE_REQUEST, null)

    override fun saveChargeRequestId(id: String?) {
        appContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE).edit().putString(CHARGE_REQUEST, id).apply()
    }

}

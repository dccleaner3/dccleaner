package com.dccleaner.app.storage

import android.content.Context
import com.dccleaner.app.model.DeleteConditions

private const val THEME_PREFS_NAME = "theme_preferences"
private const val KEY_DARK_THEME = "dark_theme"
private const val KEY_RECORD_GUESTBOOK_LOG = "record_guestbook_log"
private const val KEY_TWOCAPTCHA_OFF = "twocaptcha_off"
private const val KEY_DELETE_TARGETS = "delete_targets"
private const val KEY_DELETE_COMMENT_FIRST = "delete_comment_first"
private const val KEY_DEVELOPER_MODE = "developer_mode"
private const val KEY_DELETE_CONDITIONS = "delete_conditions"
private const val KEY_GALLERY_SELECTION = "gallery_selection"

fun getSavedDarkTheme(context: Context, defaultValue: Boolean): Boolean {
    val prefs = context.applicationContext.getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
    return if (prefs.contains(KEY_DARK_THEME)) {
        prefs.getBoolean(KEY_DARK_THEME, defaultValue)
    } else {
        defaultValue
    }
}

fun saveDarkTheme(context: Context, darkTheme: Boolean) {
    context.applicationContext
        .getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_DARK_THEME, darkTheme)
        .apply()
}

fun getSavedRecordGuestbookLog(context: Context): Boolean =
    context.applicationContext
        .getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_RECORD_GUESTBOOK_LOG, false)

fun saveRecordGuestbookLog(context: Context, enabled: Boolean) {
    context.applicationContext
        .getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_RECORD_GUESTBOOK_LOG, enabled)
        .apply()
}

/** 2Captcha 키를 두고 쓰지 않는다("어떻게 지울까요"에서 일반). 기본은 키가 있으면 쓴다. */
fun getSavedTwoCaptchaOff(context: Context): Boolean =
    context.applicationContext
        .getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_TWOCAPTCHA_OFF, false)

fun saveTwoCaptchaOff(context: Context, off: Boolean) {
    context.applicationContext
        .getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_TWOCAPTCHA_OFF, off)
        .apply()
}

/** 클리너 탭에서 마지막에 고른 지울 대상("posting"·"comment"). 저장한 적이 없으면 아무것도 안 고른 상태다. */
fun getSavedDeleteTargets(context: Context): Set<String> =
    context.applicationContext
        .getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        .getStringSet(KEY_DELETE_TARGETS, emptySet())
        ?.filterTo(mutableSetOf()) { it == "posting" || it == "comment" } ?: emptySet()

fun saveDeleteTargets(context: Context, targets: Set<String>) {
    context.applicationContext
        .getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putStringSet(KEY_DELETE_TARGETS, targets.toSet())
        .apply()
}

fun getSavedDeleteCommentFirst(context: Context): Boolean =
    context.applicationContext
        .getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_DELETE_COMMENT_FIRST, true)

fun saveDeleteCommentFirst(context: Context, commentFirst: Boolean) {
    context.applicationContext
        .getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_DELETE_COMMENT_FIRST, commentFirst)
        .apply()
}

fun getSavedDeveloperMode(context: Context): Boolean =
    context.applicationContext
        .getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        .getBoolean(KEY_DEVELOPER_MODE, false)

fun saveDeveloperMode(context: Context, enabled: Boolean) {
    context.applicationContext
        .getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putBoolean(KEY_DEVELOPER_MODE, enabled)
        .apply()
}

fun getSavedDeleteConditions(context: Context): DeleteConditions =
    DeleteConditionsCodec.decode(
        context.applicationContext
            .getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DELETE_CONDITIONS, null)
    )

fun saveDeleteConditions(context: Context, conditions: DeleteConditions) {
    context.applicationContext
        .getSharedPreferences(THEME_PREFS_NAME, Context.MODE_PRIVATE)
        .edit()
        .putString(KEY_DELETE_CONDITIONS, DeleteConditionsCodec.encode(conditions))
        .apply()
}

private fun gallerySelectionKey(loginId: String, type: String) = "$KEY_GALLERY_SELECTION.$type.${loginId.lowercase()}"

/** 계정별 기록이라 테마 설정과 따로 두고 기기 백업에서 뺀다(backup_rules·data_extraction_rules, PRIVACY.md). */
private const val GALLERY_SELECTION_PREFS = "gallery_selection"

/** [loginId] 계정의 [type]("posting"·"comment") 갤러리 선택. 저장한 적 없거나 전체를 골랐으면 null. */
fun getSavedGallerySelection(context: Context, loginId: String, type: String): List<String>? =
    context.applicationContext
        .getSharedPreferences(GALLERY_SELECTION_PREFS, Context.MODE_PRIVATE)
        .getString(gallerySelectionKey(loginId, type), null)
        ?.split(',')?.filter(String::isNotEmpty)

/** 고른 갤러리를 남긴다. null이면(전체를 고름) 지운다. */
fun saveGallerySelection(context: Context, loginId: String, type: String, selection: List<String>?) {
    context.applicationContext
        .getSharedPreferences(GALLERY_SELECTION_PREFS, Context.MODE_PRIVATE)
        .edit()
        .apply { if (selection == null) remove(gallerySelectionKey(loginId, type)) else putString(gallerySelectionKey(loginId, type), selection.joinToString(",")) }
        .apply()
}

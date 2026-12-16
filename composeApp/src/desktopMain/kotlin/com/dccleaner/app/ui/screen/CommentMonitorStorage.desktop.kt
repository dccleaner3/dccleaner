package com.dccleaner.app.ui.screen

import com.dccleaner.app.desktop.DesktopPaths
import com.dccleaner.app.desktop.atomicWriteText
import java.io.File
import java.io.StringWriter
import java.util.Properties
import java.util.prefs.Preferences
import kotlin.concurrent.fixedRateTimer

private class JavaPreferencesStore(private val prefs: Preferences) : KeyValueStore {
    override fun getString(key: String, default: String): String = prefs.get(key, default)
    // 입력 중 임시 저장은 키를 누를 때마다 오므로 바로 디스크에 쓰지 않는다. 켜고 끌 때 flush로 남긴다.
    override fun putString(key: String, value: String) = prefs.put(key, value)
    override fun getInt(key: String, default: Int) = prefs.getInt(key, default)
    override fun putInt(key: String, value: Int) = prefs.putInt(key, value)
    override fun getBoolean(key: String, default: Boolean) = prefs.getBoolean(key, default)
    override fun putBoolean(key: String, value: Boolean) = prefs.putBoolean(key, value)
    override fun flush() = prefs.flush()
}

/**
 * 파일 하나에 두는 설정. Preferences는 값 하나가 8,192자를 넘으면 예외를 던져 앱이 꺼졌다(긴 차단 목록·디시콘 팩 주소).
 * 파일이 없으면 [legacy]의 예전 값을 한 번 옮겨 온다(예전 노드는 그대로 둔다).
 * 쓰기는 Preferences처럼 메모리에만 두고 [flush]로 남긴다. 파일이나 예전 값을 못 읽었으면 덮어써 잃지 않게 쓰지 않는다.
 */
internal class FileKeyValueStore(private val file: File, legacy: () -> Preferences?) : KeyValueStore {
    private val values = Properties()
    private var dirty = false
    private val readFailed: Boolean = if (file.exists()) {
        runCatching { file.reader(Charsets.UTF_8).use(values::load) }.isFailure
    } else {
        runCatching {
            legacy()?.let { old -> old.keys().forEach { key -> old.get(key, null)?.let { values.setProperty(key, it) } } }
        }.isFailure.also { dirty = !it }
    }

    @Synchronized override fun getString(key: String, default: String): String = values.getProperty(key) ?: default
    @Synchronized override fun putString(key: String, value: String) = set(key, value)
    @Synchronized override fun getInt(key: String, default: Int) = values.getProperty(key)?.toIntOrNull() ?: default
    @Synchronized override fun putInt(key: String, value: Int) = set(key, value.toString())
    @Synchronized override fun getBoolean(key: String, default: Boolean) =
        values.getProperty(key)?.lowercase()?.toBooleanStrictOrNull() ?: default
    @Synchronized override fun putBoolean(key: String, value: Boolean) = set(key, value.toString())

    private fun set(key: String, value: String) {
        if (values.getProperty(key) == value) return
        values.setProperty(key, value)
        dirty = true
    }

    /** 쓰기에 실패하면 메모리 값으로 계속 돌고 다음 flush에서 다시 쓴다(화면 스레드에서 불려도 앱이 꺼지지 않게). */
    @Synchronized override fun flush() {
        if (!dirty || readFailed) return
        val text = StringWriter().also { values.store(it, null) }.toString()
        if (runCatching { atomicWriteText(file, text) }.isSuccess) dirty = false
    }
}

private val commentCleanerStore: KeyValueStore by lazy {
    FileKeyValueStore(File(DesktopPaths.appDataDir, "comment_cleaner.properties")) {
        Preferences.userRoot().node("com/dccleaner/app/desktop").node("comment_cleaner")
    }.also { store ->
        // Preferences가 하던 것처럼 flush 없이 둔 값(입력 중 글자·지켜보던 글 기록)도 30초마다·앱을 끌 때 남긴다.
        fixedRateTimer("comment-cleaner-store", daemon = true, initialDelay = 30_000, period = 30_000) { store.flush() }
        Runtime.getRuntime().addShutdownHook(Thread(store::flush))
    }
}

/** 화면·감시·로그인이 같은 값을 보도록 하나만 쓴다. */
fun desktopCommentMonitorStorage(): KeyValueStore = commentCleanerStore

/** 갤창랭킹 결과 옵션(기준·순위 수·함께 넣기 등). */
fun desktopRankingOptionsStorage(): KeyValueStore =
    JavaPreferencesStore(Preferences.userRoot().node("com/dccleaner/app/desktop").node("gallery_ranking"))

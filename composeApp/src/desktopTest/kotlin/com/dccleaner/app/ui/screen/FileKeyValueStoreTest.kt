package com.dccleaner.app.ui.screen

import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.prefs.Preferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FileKeyValueStoreTest {
    @Test fun movesOldPreferencesOnceAndKeepsValuesPastThePreferencesLimit() {
        val root = Files.createTempDirectory("dccleaner-kv").toFile()
        val legacy = Preferences.userRoot().node("com/dccleaner/test/${UUID.randomUUID()}")
        try {
            legacy.put("keywords", "광고")
            legacy.putInt("interval", 30)
            legacy.putBoolean("no_switch", true)
            val file = File(root, "comment_cleaner.properties")
            val store = FileKeyValueStore(file) { legacy }
            assertEquals("광고", store.getString("keywords", ""))
            assertEquals(30, store.getInt("interval", 60))
            assertTrue(store.getBoolean("no_switch", false))

            val long = "디시콘/".repeat(Preferences.MAX_VALUE_LENGTH) // 한도를 훨씬 넘는 값도 예외 없이 저장된다.
            store.putString("packs", long)
            store.flush()
            legacy.put("keywords", "예전 값") // 파일이 생긴 뒤에는 예전 값을 다시 옮기지 않는다.
            val reopened = FileKeyValueStore(file) { legacy }
            assertEquals(long, reopened.getString("packs", ""))
            assertEquals("광고", reopened.getString("keywords", ""))
            assertEquals(30, reopened.getInt("interval", 60))
        } finally {
            legacy.removeNode()
            root.deleteRecursively()
        }
    }

    @Test fun unreadableFileIsNeverOverwritten() {
        val root = Files.createTempDirectory("dccleaner-kv-bad").toFile()
        try {
            val file = File(root, "comment_cleaner.properties")
            val broken = "keywords=a\nbad=\\uZZZZ\n"
            file.writeText(broken)
            val store = FileKeyValueStore(file) { null }
            store.putString("keywords", "b")
            store.flush()
            assertEquals(broken, file.readText())
        } finally { root.deleteRecursively() }
    }

    @Test fun unreadableOldValuesAreNeverOverwritten() {
        val root = Files.createTempDirectory("dccleaner-kv-empty").toFile()
        try {
            val file = File(root, "comment_cleaner.properties")
            val store = FileKeyValueStore(file) { error("cannot read old values") }
            store.putString("keywords", "a")
            store.flush() // 예전 값을 못 읽었으면 빈 파일로 덮어 예전 값을 잃지 않게 쓰지 않는다.
            assertFalse(file.exists())
        } finally { root.deleteRecursively() }
    }
}

package com.dccleaner.app.desktop

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopUpdateInstallerTest {
    @Test
    fun macBundleOnlyForTheAppLauncher() {
        assertEquals(
            File("/Applications/DCCleaner Mobile.app"),
            macBundleOf(File("/Applications/DCCleaner Mobile.app/Contents/MacOS/DCCleaner Mobile"))
        )
        // 개발 실행: 다른 앱 안의 JDK. 그 앱을 바꾸면 안 된다.
        assertNull(macBundleOf(File("/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/java")))
        assertNull(macBundleOf(File("/usr/bin/java")))
        assertNull(macBundleOf(File("/tmp/Contents/MacOS/x")))
    }

    @Test
    fun windowsLauncherMustBeTheInstalledExe() {
        assertTrue(isInstalledWindowsLauncher(File("C:/home/a b/AppData/Local/DCCleaner Mobile/DCCleaner Mobile.exe")))
        assertFalse(isInstalledWindowsLauncher(File("C:/jdk/bin/java.exe")))
        assertFalse(isInstalledWindowsLauncher(File("C:/jdk/bin/javaw.exe")))
        assertFalse(isInstalledWindowsLauncher(File("/usr/bin/java")))
    }

    @Test
    fun removesDownloadedFilesButKeepsTheLog() {
        val dir = kotlin.io.path.createTempDirectory("upd").toFile()
        try {
            listOf("update.zip", "update.msi", "update.zip.part", "install-update.log").forEach { File(dir, it).writeText("x") }
            File(dir, "staging/DCCleaner Mobile.app/Contents").mkdirs()
            removeDownloadedUpdate(dir)
            assertEquals(listOf("install-update.log"), dir.list()?.toList())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun onlyFailedResultsAreReported() {
        assertNull(installResultMessage(null))
        assertNull(installResultMessage("ok\r\n"))
        assertNotNull(installResultMessage("fail 1603"))
        assertNotNull(installResultMessage("fail timeout"))
    }
}

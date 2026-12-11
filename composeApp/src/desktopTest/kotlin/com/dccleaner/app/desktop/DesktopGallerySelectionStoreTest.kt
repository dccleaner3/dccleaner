package com.dccleaner.app.desktop

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class DesktopGallerySelectionStoreTest {
    @Test fun savesPerAccountAndTypeAndForgetsWhenEverythingIsSelected() {
        val root = Files.createTempDirectory("dccleaner-gallery-selection").toFile()
        try {
            val file = File(root, "gallery_selection.properties")
            val store = DesktopGallerySelectionStore(file)
            store.save("Tester", "posting", listOf("a", "b"))
            store.save("tester", "comment", emptyList())
            store.save("other", "posting", listOf("c"))
            // 다시 켠 것처럼 새로 읽는다. 아이디 대소문자는 가리지 않는다.
            val reopened = DesktopGallerySelectionStore(file)
            assertEquals(listOf("a", "b"), reopened.get("tester", "posting"))
            assertEquals(emptyList(), reopened.get("TESTER", "comment"))
            assertEquals(listOf("c"), reopened.get("other", "posting"))
            assertNull(reopened.get("tester", "unknown"))
            reopened.save("tester", "posting", null)
            assertNull(DesktopGallerySelectionStore(file).get("tester", "posting"))
        } finally { root.deleteRecursively() }
    }

    @Test fun oldTaskRecordsAreRemoved() {
        val root = Files.createTempDirectory("dccleaner-old-records").toFile()
        try {
            File(root, "delete_tasks.json").writeText("[]")
            File(root, "delete_task_queues/task_pages").mkdirs()
            File(root, "delete_task_queues/task.json").writeText("[]")
            File(root, "kept_posts.tsv").writeText("x")
            deleteOldTaskRecords(root)
            assertFalse(File(root, "delete_tasks.json").exists())
            assertFalse(File(root, "delete_task_queues").exists())
            assertEquals("x", File(root, "kept_posts.tsv").readText())
        } finally { root.deleteRecursively() }
    }
}

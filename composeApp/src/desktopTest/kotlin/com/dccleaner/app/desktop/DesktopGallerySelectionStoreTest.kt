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

    @Test fun unreadableFileIsNotOverwritten() {
        val root = Files.createTempDirectory("dccleaner-gallery-selection-bad").toFile()
        try {
            val file = File(root, "gallery_selection.properties")
            val broken = "posting.other=c\nposting.bad=\\uZZZZ\n" // 깨진 유니코드 이스케이프는 Properties.load가 거절한다.
            file.writeText(broken)
            DesktopGallerySelectionStore(file).save("tester", "posting", listOf("a"))
            assertEquals(broken, file.readText())
            // 못 읽어 전체로 보인 뒤에는, 파일이 다시 읽혀도 그 전체로 원래 선택을 덮지 않는다.
            val store = DesktopGallerySelectionStore(file)
            assertNull(store.get("other", "posting"))
            assertEquals(false, store.readFailed) // 새로고침 중의 읽기 실패는 저장을 막지 않는다.
            assertNull(store.restore("other", "posting"))
            assertEquals(true, store.readFailed)
            file.writeText("posting.other=c\n")
            store.save("other", "posting", null)
            assertEquals(listOf("c"), DesktopGallerySelectionStore(file).get("other", "posting"))
        } finally { root.deleteRecursively() }
    }

    @Test fun oldTaskRecordsAreRemoved() {
        val root = Files.createTempDirectory("dccleaner-old-records").toFile()
        try {
            File(root, "delete_tasks.json").writeText("[]")
            File(root, "delete_task_queues/task_pages").mkdirs()
            File(root, "delete_task_queues/task.json").writeText("[]")
            File(root, "kept_posts.tsv").writeText("x")
            File(root, "openai_key").writeText("sk-old")
            deleteOldTaskRecords(root)
            assertFalse(File(root, "delete_tasks.json").exists())
            assertFalse(File(root, "openai_key").exists())
            assertFalse(File(root, "delete_task_queues").exists())
            assertEquals("x", File(root, "kept_posts.tsv").readText())
        } finally { root.deleteRecursively() }
    }
}

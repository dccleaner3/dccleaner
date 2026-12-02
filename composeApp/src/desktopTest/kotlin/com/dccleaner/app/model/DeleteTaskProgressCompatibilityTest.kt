package com.dccleaner.app.model

import com.dccleaner.app.desktop.DesktopDeleteTaskStore
import com.google.gson.Gson
import com.google.gson.JsonArray
import java.io.File
import java.nio.file.Files
import com.google.gson.JsonParser
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertEquals

class DeleteTaskProgressCompatibilityTest {
    @Test
    fun missingViewFieldsFromOldCheckpointDoNotEnableViewFilter() {
        val gson = Gson()
        val task = DeleteTaskProgress(
            loginId = "test",
            deleteType = "posting",
            selectedGalleries = listOf("test"),
            galleryMap = mapOf("test" to "테스트"),
            viewFilterEnabled = true,
            minViewToKeep = 100
        )
        val oldCheckpoint = JsonParser.parseString(gson.toJson(task)).asJsonObject.apply {
            remove("viewFilterEnabled")
            remove("minViewToKeep")
        }

        val normalized = gson.fromJson(oldCheckpoint, DeleteTaskProgress::class.java)
            .copy(twoCaptchaApiKey = "")
            .normalizedForExecution()

        assertFalse(normalized.viewFilterEnabled)
        assertEquals(-1, normalized.minViewToKeep)
    }

    @Test
    fun recordsSavedBeforeRegexNegateDeleteOnlyMatchingItems() {
        val gson = Gson()
        val task = DeleteTaskProgress(loginId = "test", deleteType = "posting", selectedGalleries = listOf("1"),
            galleryMap = mapOf("1" to "테스트"), postContentFilterEnabled = true, postContentRegex = "공지",
            postContentRegexNegate = true, commentContentRegexNegate = true)
        val saved = gson.fromJson(gson.toJson(task), DeleteTaskProgress::class.java).withStoredDefaults()
        kotlin.test.assertTrue(saved.postContentRegexNegate)
        kotlin.test.assertTrue(saved.commentContentRegexNegate)
        val old = JsonParser.parseString(gson.toJson(task)).asJsonObject.apply {
            remove("postContentRegexNegate")
            remove("commentContentRegexNegate")
        }
        val loaded = gson.fromJson(old, DeleteTaskProgress::class.java).withStoredDefaults().normalizedForExecution()
        assertFalse(loaded.postContentRegexNegate)
        assertFalse(loaded.commentContentRegexNegate)
    }

    @Test
    fun recordsSavedBeforeDateDirectionDeleteOnlyOldItems() {
        val gson = Gson()
        val phase2 = DeleteTaskProgress(loginId = "test", deleteType = "posting", selectedGalleries = listOf("1"),
            galleryMap = mapOf("1" to "테스트"), dateFilterEnabled = true, minPostAgeDaysToDelete = 7, dateRecentOnly = true)
        val task = phase2.copy(deleteType = "comment", followUp = phase2)
        val old = JsonParser.parseString(gson.toJson(task)).asJsonObject.apply {
            remove("dateRecentOnly")
            getAsJsonObject("followUp").remove("dateRecentOnly")
        }
        val root = Files.createTempDirectory("dccleaner-old-date-task").toFile()
        try {
            File(root, "delete_tasks.json").writeText(gson.toJson(JsonArray().apply { add(old) }))
            val loaded = DesktopDeleteTaskStore(root).getAll().single().normalizedForExecution()
            assertFalse(loaded.dateRecentOnly)
            assertFalse(loaded.followUp!!.dateRecentOnly)
            assertEquals(7, loaded.minPostAgeDaysToDelete)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordsSavedBeforeRestrictedPostsStillLoad() {
        val gson = Gson()
        val task = DeleteTaskProgress(loginId = "test", deleteType = "posting", selectedGalleries = listOf("1"),
            galleryMap = mapOf("1" to "테스트"))
        val old = JsonParser.parseString(gson.toJson(task)).asJsonObject.apply { remove("restrictedPostNumbers") }
        val root = Files.createTempDirectory("dccleaner-old-task").toFile()
        try {
            File(root, "delete_tasks.json").writeText(gson.toJson(JsonArray().apply { add(old) }))
            val loaded = DesktopDeleteTaskStore(root).getAll().single()
            assertEquals(task.id, loaded.id)
            assertEquals(emptyList(), loaded.restrictedPostNumbers)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun recordsSavedBeforeResultSplitLoadWithOldSkipsAsKept() {
        val gson = Gson()
        val phase2 = DeleteTaskProgress(loginId = "test", deleteType = "posting", selectedGalleries = listOf("1"), galleryMap = mapOf("1" to "테스트"))
        val task = phase2.copy(deleteType = "comment", followUp = phase2, totalDeleted = 7, totalSkipped = 3)
        val fields = listOf("failures", "retryPostNumbers", "carriedKept", "currentGalleryFailed")
        val old = JsonParser.parseString(gson.toJson(task)).asJsonObject.apply {
            fields.forEach(::remove)
            getAsJsonObject("followUp").let { f -> fields.forEach(f::remove) }
        }
        val root = Files.createTempDirectory("dccleaner-old-result-task").toFile()
        try {
            File(root, "delete_tasks.json").writeText(gson.toJson(JsonArray().apply { add(old) }))
            val loaded = DesktopDeleteTaskStore(root).getAll().single()
            assertEquals(DeleteFailures(), loaded.failures)
            assertEquals(emptyList(), loaded.retryPostNumbers)
            assertEquals(DeleteFailures(), loaded.followUp!!.failures)
            assertEquals(emptyList(), loaded.followUp!!.retryPostNumbers)
            // 이유를 모르는 예전 건너뜀은 조건으로 남김으로 본다.
            assertEquals(DeleteItemCounts(7, 3, failed = 0), loaded.itemCounts())
            assertEquals(3, loaded.itemCounts().kept)
            loaded.hashCode() // null이 남았으면 여기서 터진다
        } finally {
            root.deleteRecursively()
        }
    }

    @Test
    fun failuresSurviveSaveAndLoad() {
        val root = Files.createTempDirectory("dccleaner-failures-task").toFile()
        try {
            val store = DesktopDeleteTaskStore(root)
            val failures = DeleteFailures(postNumbers = listOf("1"), commentNumbers = listOf("9"), network = 1, captcha = 1, confirmRestricted = true)
            val task = DeleteTaskProgress(loginId = "test", deleteType = "posting", selectedGalleries = listOf("1"),
                galleryMap = mapOf("1" to "테스트"), failures = failures, retryPostNumbers = listOf("5"), carriedKept = 2, currentGalleryFailed = 1)
            store.save(task)
            val loaded = DesktopDeleteTaskStore(root).getAll().single()
            assertEquals(failures, loaded.failures)
            assertEquals(listOf("5"), loaded.retryPostNumbers)
            assertEquals(2, loaded.carriedKept)
            assertEquals(1, loaded.currentGalleryFailed)
        } finally {
            root.deleteRecursively()
        }
    }
}

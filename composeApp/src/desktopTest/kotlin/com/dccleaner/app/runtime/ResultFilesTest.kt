package com.dccleaner.app.runtime

import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class ResultFilesTest {
    private val saved = ResultFiles.dir

    @AfterTest fun restore() { ResultFiles.dir = saved }

    @Test
    fun writesReadsAndDeletesPerAccountFiles() {
        val dir = Files.createTempDirectory("results").toFile()
        ResultFiles.dir = dir
        val a = ResultFiles.forAccount("recap", "Tester.01")
        assertEquals("recap_tester_01.json", a)
        assertTrue(ResultFiles.write(a, "{\"x\":1}"))
        assertEquals("{\"x\":1}", ResultFiles.read(a))
        ResultFiles.write(a, "{\"x\":2}")
        assertEquals("{\"x\":2}", ResultFiles.read(a))
        assertFalse(java.io.File(dir, "$a.tmp").exists())
        ResultFiles.write(ResultFiles.forAccount("recap", "other"), "{}")
        ResultFiles.write("ranking.json", "{}")
        ResultFiles.deleteAll("recap_")
        assertNull(ResultFiles.read(a))
        assertEquals("{}", ResultFiles.read("ranking.json"))
        dir.deleteRecursively()
    }

    @Test
    fun oldRecapResultsAreRemovedAndTheRestStays() {
        val dir = Files.createTempDirectory("results").toFile()
        ResultFiles.dir = dir
        val recap = listOf(ResultFiles.forAccount("recap", "tester"), ResultFiles.forAccount("recap", "-guest"), ResultFiles.forAccount("recapkeep", "other"))
        val rest = listOf("ranking.json", ResultFiles.forAccount("guestbook", "tester"))
        (recap + rest).forEach { ResultFiles.write(it, "{}") }
        deleteOldRecapResults()
        assertEquals(rest.sorted(), dir.list()!!.sorted())
        dir.deleteRecursively()
    }

    @Test
    fun doesNothingBeforeThePlatformSetsTheFolder() {
        ResultFiles.dir = null
        assertFalse(ResultFiles.write("x.json", "{}"))
        assertNull(ResultFiles.read("x.json"))
    }

    private fun assertTrue(v: Boolean) = kotlin.test.assertTrue(v)
}

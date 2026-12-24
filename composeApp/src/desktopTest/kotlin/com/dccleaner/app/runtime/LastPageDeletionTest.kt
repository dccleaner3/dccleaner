package com.dccleaner.app.runtime

import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.PostDetails
import com.dccleaner.app.model.retryTask
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 기본 순서(오래된 것부터)는 끝 쪽부터 읽어 쪽마다 바로 지운다. 디시 요청만 가짜(쪽마다 3개, 지우면 뒤 글이 당겨짐)로 두고 실제 엔진을 돌린다.
 * 지울 대상 고르기(조건)를 지키는지, 남긴 글이 끝에 쌓여도 끝나는지, 새 글이 끼어도 빠뜨리지 않는지, 멈춘 뒤 다시 시작하면 남은 것만 지우는지 본다.
 */
class LastPageDeletionTest {
    private val root: File = Files.createTempDirectory("dccleaner-last-page").toFile()

    @AfterTest fun cleanUp() {
        KeptPosts.storeFile = null
        root.deleteRecursively()
    }

    /** 최신순 번호 100, 99, … ([count]개). 쓴 지 며칠은 [age]로. */
    private fun gallog(count: Int, age: (Int) -> Long? = { 10 }) =
        FakePagedGallog((0 until count).map { "${100 - it}" to age(it) })

    private fun controllerFor(fake: FakePagedGallog) =
        DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate).also { it.setCleaner(fake) }

    private suspend fun awaitStopped(controller: DccleanerTaskController) = withTimeout(30_000) {
        delay(20)
        while (controller.isDeleting.value) delay(5)
    }

    private suspend fun run(fake: FakePagedGallog, type: String = "posting", start: DccleanerTaskController.(String) -> Unit = {
        startDeletion(listOf("g"), it, mapOf("g" to "갤"), recordGuestbookLog = false)
    }): DccleanerTaskController {
        val controller = controllerFor(fake)
        controller.start(type)
        awaitStopped(controller)
        return controller
    }

    /**
     * 추천 조건을 보려고 글을 못 연 글은 못 지움으로 남고, "못 지운 것 다시 시도"는 그 글을 다시 열어 같은 조건으로 고른다:
     * 남길 글이면 지우지 않고(남김), 지울 글이면 지우고, 또 못 열면 다시 못 지움.
     */
    @Test fun retryReopensPostsWhoseCountsCouldNotBeRead() = runBlocking {
        for (answer in listOf("keep", "delete", "unreadable")) {
            val fake = gallog(3)
            fake.details = { no -> if (no == "99") null else PostDetails(0, 0, 0) }
            val c = run(fake) { startDeletion(listOf("g"), it, mapOf("g" to "갤"), recordGuestbookLog = false,
                recommendFilterEnabled = true, minRecommendToKeep = 3) }
            try {
                assertEquals(listOf("98", "100"), fake.deletes.toList(), answer)
                fake.details = { when (answer) { "keep" -> PostDetails(7, 0, 0); "delete" -> PostDetails(1, 0, 0); else -> null } }
                c.startTask(assertNotNull(c.runResult.value?.retryTask("")))
                awaitStopped(c)
                assertTrue(c.isCompleted.value, answer)
                val result = assertNotNull(c.runResult.value)
                when (answer) {
                    "keep" -> {
                        assertEquals(listOf("98", "100"), fake.deletes.toList())
                        assertEquals(emptyList(), result.failures.postNumbers)
                        assertEquals(1, result.counts.kept)
                    }
                    "delete" -> {
                        assertEquals(listOf("98", "100", "99"), fake.deletes.toList())
                        assertEquals(emptyList(), result.failures.postNumbers)
                    }
                    else -> {
                        assertEquals(listOf("98", "100"), fake.deletes.toList())
                        assertEquals(listOf("99"), result.failures.postNumbers)
                        assertEquals(setOf("99"), result.failures.countChecks.keys)
                    }
                }
                assertTrue(fake.attempts.count { it == "99" } <= 1, "${fake.attempts}")
            } finally { c.close() }
        }
    }

    /** 다시 시도에서 글은 확인했지만 삭제만 실패하면 표시가 남아, 그다음 다시 시도도 글을 다시 보고 그사이 기준을 넘었으면 남긴다. */
    @Test fun secondRetryChecksCountsAgainWhenOnlyTheDeletionFailed() = runBlocking {
        val fake = gallog(3)
        fake.details = { no -> if (no == "99") null else PostDetails(0, 0, 0) }
        val c = run(fake) { startDeletion(listOf("g"), it, mapOf("g" to "갤"), recordGuestbookLog = false,
            recommendFilterEnabled = true, minRecommendToKeep = 3) }
        try {
            fake.details = { PostDetails(2, 0, 0) }
            fake.deleteAnswer = { DeleteResult.Failed }
            c.startTask(assertNotNull(c.runResult.value?.retryTask("")))
            awaitStopped(c)
            assertEquals(setOf("99"), c.runResult.value?.failures?.countChecks?.keys)
            fake.details = { PostDetails(3, 0, 0) }
            fake.deleteAnswer = { DeleteResult.Success(emptyMap()) }
            c.startTask(assertNotNull(c.runResult.value?.retryTask("")))
            awaitStopped(c)
            assertEquals(listOf("98", "100"), fake.deletes.toList())
            assertEquals(emptyList(), c.runResult.value?.failures?.postNumbers)
        } finally { c.close() }
    }

    @Test fun deletesOldestFirstAcrossPagesStartingFromTheLastPage() = runBlocking {
        val fake = gallog(8)
        val controller = run(fake)
        try {
            assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
            // 8개 = 3쪽(마지막 쪽 2개). 끝 쪽부터 오래된 것부터 지운다.
            assertEquals((93..100).map { "$it" }, fake.deletes.toList())
            assertEquals(listOf(3, 2, 1), fake.pages.toList())
            assertEquals(8, controller.runResult.value?.counts?.deleted)
        } finally { controller.close() }
    }

    @Test fun neverDeletesWhatFailsAnyCondition() = runBlocking {
        // 날짜: 5일 지난 것만. 최신순 9개 중 앞 4개는 1일, 나머지는 9일.
        gallog(9) { if (it < 4) 1 else 9 }.let { fake ->
            val c = run(fake) { startDeletion(listOf("g"), it, mapOf("g" to "갤"), recordGuestbookLog = false,
                dateFilterEnabled = true, minPostAgeDaysToDelete = 5) }
            try {
                assertTrue(c.isCompleted.value)
                assertEquals((92..96).map { "$it" }, fake.deletes.toList())
            } finally { c.close() }
        }
        // 정규식: 제목에 "광고"가 있는 글만, 또는(뒤집기) 없는 글만.
        for (negate in listOf(false, true)) gallog(6).let { fake ->
            fake.texts = mapOf("100" to "광고 글", "97" to "광고", "95" to "일상")
            val c = run(fake) { startDeletion(listOf("g"), it, mapOf("g" to "갤"), recordGuestbookLog = false,
                postContentFilterEnabled = true, postContentRegex = "광고", postContentRegexNegate = negate) }
            try {
                assertTrue(c.isCompleted.value)
                // 내용을 모르는 글(빈 제목)은 뒤집어도 남긴다.
                assertEquals(if (negate) listOf("95") else listOf("97", "100"), fake.deletes.toList(), "negate=$negate")
            } finally { c.close() }
        }
        // 추천 3개 이상이면 남김. 글을 못 열면(null) 지우지 않고 못 지움("조건 확인 필요")으로 센다.
        gallog(6).let { fake ->
            fake.details = { no -> when (no) { "99" -> PostDetails(5, 0, 0); "96" -> null; else -> PostDetails(0, 0, 0) } }
            val c = run(fake) { startDeletion(listOf("g"), it, mapOf("g" to "갤"), recordGuestbookLog = false,
                recommendFilterEnabled = true, minRecommendToKeep = 3) }
            try {
                assertTrue(c.isCompleted.value)
                assertEquals(listOf("95", "97", "98", "100"), fake.deletes.toList())
                val failures = c.runResult.value?.failures
                assertEquals(listOf("96"), failures?.postNumbers)
                assertEquals(setOf("96"), failures?.countChecks?.keys)
                assertEquals(1, c.runResult.value?.counts?.failed)
            } finally { c.close() }
        }
        // 내 글에 단 댓글만. 원글을 못 읽은 댓글은 지우지 않는다.
        gallog(6).let { fake ->
            fake.writers = { no -> when (no) { "99", "97" -> "someone"; "96" -> null; else -> "tester" } }
            val c = run(fake, "comment") { startDeletion(listOf("g"), it, mapOf("g" to "갤"), recordGuestbookLog = false,
                myPostFilterEnabled = true) }
            try {
                assertTrue(c.isCompleted.value)
                assertEquals(listOf("95", "98", "100"), fake.deletes.toList())
                assertEquals(setOf("96"), c.runResult.value?.failures?.postChecks?.keys)
            } finally { c.close() }
        }
    }

    @Test fun keptItemsPilingUpAtTheEndDoNotBlockAndNothingIsDeletedTwice() = runBlocking {
        KeptPosts.storeFile = File(root, "kept_posts.tsv")
        // 최신순 15개(5쪽) 중 오래된 9개(끝 3쪽)는 추천이 많아 남긴다.
        val fake = gallog(15)
        val kept = (86..94).map { "$it" }.toSet()
        fake.details = { no -> PostDetails(if (no in kept) 10 else 0, 0, 0) }
        val start: DccleanerTaskController.(String) -> Unit = {
            startDeletion(listOf("g"), it, mapOf("g" to "갤"), recordGuestbookLog = false, recommendFilterEnabled = true, minRecommendToKeep = 3)
        }
        val first = run(fake, start = start)
        try {
            assertTrue(first.isCompleted.value, "${first.deleteLog.value}")
            assertEquals((95..100).map { "$it" }, fake.deletes.toList())
            assertEquals(fake.attempts.size, fake.attempts.toSet().size)
            assertTrue(fake.attempts.none { it in kept })
        } finally { first.close() }
        // 다시 시작: 남긴 글만 남아 끝 쪽을 다시 읽지만 기억해 둔 값으로 글을 열지 않고, 지우지 않는다.
        val detailsBefore = fake.detailReads.size
        val pagesBefore = fake.pages.size
        val second = run(fake, start = start)
        try {
            assertTrue(second.isCompleted.value)
            assertEquals(6, fake.deletes.size)
            assertEquals(detailsBefore, fake.detailReads.size, "남긴 글을 다시 열었다")
            assertEquals(listOf(3, 2, 1), fake.pages.drop(pagesBefore))
            assertEquals(9, second.runResult.value?.counts?.kept)
        } finally { second.close() }
    }

    @Test fun aNewPostDuringTheRunDoesNotHideAnOlderOne() = runBlocking {
        // 9개(3쪽). 3쪽을 지운 뒤 2쪽을 읽으려 할 때 새 글 두 개가 맨 앞에 끼어, 2쪽의 오래된 두 글(96·95)이 이미 지나온 3쪽으로 밀린다.
        val fake = gallog(9)
        var inserted = false
        fake.onList = { page ->
            if (page == 2 && !inserted) { inserted = true; insertNewest("201", 0); insertNewest("202", 0) }
            true
        }
        val controller = run(fake)
        try {
            assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
            assertTrue(fake.deletes.containsAll((92..100).map { "$it" }), "${fake.deletes}")
            assertEquals(fake.attempts.size, fake.attempts.toSet().size)
            // 늘어난 것을 알아채고 3쪽을 다시 읽는다.
            assertEquals(listOf(3, 2, 3, 2, 1), fake.pages.toList())
        } finally { controller.close() }
    }

    @Test fun aNetworkStopThenARestartDeletesOnlyWhatIsLeftAndNeverTheKeptOnes() = runBlocking {
        // 9개 중 98·94는 제목 조건에 안 맞아 남긴다. 두 번째 목록 요청(2쪽)에서 끊긴다(다시 받기까지 모두 실패).
        val fake = gallog(9)
        fake.texts = (92..100).associate { "$it" to if (it == 98 || it == 94) "남길 글" else "지울 글" }
        var calls = 0
        fake.onList = { ++calls !in 2..2 + LIST_READ_RETRIES }
        val start: DccleanerTaskController.(String) -> Unit = {
            startDeletion(listOf("g"), it, mapOf("g" to "갤"), recordGuestbookLog = false, postContentFilterEnabled = true, postContentRegex = "지울")
        }
        val first = run(fake, start = start)
        try {
            assertFalse(first.isCompleted.value)
            assertTrue("2페이지를 불러오지 못했어요" in first.stopReason.value.orEmpty(), "${first.stopReason.value}")
            assertEquals(listOf("92", "93"), fake.deletes.toList())
        } finally { first.close() }
        val second = run(fake, start = start)
        try {
            assertTrue(second.isCompleted.value, "${second.deleteLog.value}")
            assertEquals(listOf("92", "93", "95", "96", "97", "99", "100"), fake.deletes.toList())
            assertEquals(fake.attempts.size, fake.attempts.toSet().size)
            assertTrue(fake.attempts.none { it == "98" || it == "94" })
            assertEquals(listOf("98", "94"), fake.live.toList())
        } finally { second.close() }
    }

    @Test fun olderThanNDaysFinishesWhenTheRestIsTooRecent() = runBlocking {
        // 최신순 9개: 1쪽(0·0·1일), 2쪽(1·2·2일), 3쪽(6·7·8일). 5일 지난 것만: 3쪽을 지우고 2쪽의 가장 오래된 글이 2일이라 끝낸다.
        val ages = listOf(0L, 0L, 1L, 1L, 2L, 2L, 6L, 7L, 8L)
        val fake = gallog(9) { ages[it] }
        val controller = run(fake) { startDeletion(listOf("g"), it, mapOf("g" to "갤"), recordGuestbookLog = false,
            dateFilterEnabled = true, minPostAgeDaysToDelete = 5) }
        try {
            assertTrue(controller.isCompleted.value)
            assertEquals(listOf("92", "93", "94"), fake.deletes.toList())
            assertEquals(listOf(3, 2), fake.pages.toList())
            assertTrue(controller.deleteLog.value.any { olderDaysStopMessage(5, "글") in it }, "${controller.deleteLog.value}")
            assertTrue(controller.deleteLog.value.any { "갤 글 삭제 완료 (삭제 3개)" in it }, "${controller.deleteLog.value}")
        } finally { controller.close() }
    }

    @Test fun failedDeletesAreCountedAndRetryDeletesOnlyThem() = runBlocking {
        val fake = gallog(6)
        var refuse = true
        fake.deleteAnswer = { no -> if (refuse && no == "97") DeleteResult.Error("""{"result":"fail","msg":"권한이 없습니다."}""") else DeleteResult.Success(emptyMap()) }
        val controller = run(fake)
        try {
            assertTrue(controller.isCompleted.value)
            val result = controller.runResult.value!!
            assertEquals(listOf("97"), result.failures.postNumbers)
            refuse = false
            val listsBefore = fake.pages.size
            controller.startTask(assertNotNull(result.retryTask("")))
            awaitStopped(controller)
            assertTrue(controller.isCompleted.value)
            assertEquals(listsBefore, fake.pages.size, "다시 시도가 목록을 읽음")
            assertEquals(emptyList(), fake.live.toList())
        } finally { controller.close() }
    }
}

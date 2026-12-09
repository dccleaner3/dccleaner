package com.dccleaner.app.runtime

import com.dccleaner.app.desktop.DesktopDeleteTaskStore
import com.dccleaner.app.model.CollectedPost
import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.DeleteTaskProgress
import com.dccleaner.app.model.DeleteTaskState
import com.dccleaner.app.model.PostDetails
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.network.CleanerPort
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** "최근 N일 안에 쓴 것만"이면 통째로 오래된 쪽에서 목록 읽기를 멈춘다. 디시 요청만 가짜로 두고 실제 엔진을 돌린다. */
class RecentDaysStopTest {
    @Test fun stopRule() {
        // N=3: 3일 이상 지난 것만 있는 쪽에서 멈춘다(정확히 3일은 지우지 않으니 오래된 쪽).
        assertTrue(pageIsOlderThanRecentDays(listOf(3L, 4L, 9L), 3))
        assertFalse(pageIsOlderThanRecentDays(listOf(2L, 3L, 4L), 3))
        // 날짜를 모르는 글이 하나라도 있으면, 빈 쪽이면 멈추지 않는다.
        assertFalse(pageIsOlderThanRecentDays(listOf(5L, null, 9L), 3))
        assertFalse(pageIsOlderThanRecentDays(emptyList(), 3))
        // 최근 0일은 아무것도 지우지 않으니 첫 쪽에서 멈춘다.
        assertTrue(pageIsOlderThanRecentDays(listOf(0L), 0))
        assertEquals("📅 최근 7일 댓글까지만 확인했어요. 그 전 댓글은 그대로 둬요", recentDaysStopMessage(7, "댓글"))
        // 한 쪽 3개, 1~2쪽을 읽고 3쪽을 읽을 때 1개가 줄었으면 2쪽부터, 4개가 줄었으면 1쪽부터 다시. 안 줄면 그대로.
        assertEquals(2, pageToRereadAfterShrink(3, 3, 1))
        assertEquals(1, pageToRereadAfterShrink(3, 3, 4))
        assertEquals(3, pageToRereadAfterShrink(3, 3, 0))
        assertEquals(3, pageToRereadAfterShrink(3, 3, -2))
        assertEquals(1, pageToRereadAfterShrink(2, 3, 99))
        // 끝 쪽부터 읽다 3쪽에서 2개가 늘었으면 4쪽부터, 5개가 늘었으면 5쪽부터 다시. 안 늘면 그대로.
        assertEquals(4, pageToRereadAfterGrowth(3, 3, 2))
        assertEquals(5, pageToRereadAfterGrowth(3, 3, 5))
        assertEquals(3, pageToRereadAfterGrowth(3, 3, 0))
        assertEquals(3, pageToRereadAfterGrowth(3, 3, -1))
    }

    /**
     * 가짜 갤로그: [items]는 최신순, 한 쪽 [pageSize]개, 실제처럼 쪽 안은 오래된 것부터 돌려준다. 지우면 뒤 글이 앞 쪽으로 당겨진다.
     * [onList]는 목록 요청 전마다 불러 실패(false)를 주거나 새 글을 끼울 수 있다.
     */
    private class FakeGallog(items: List<Pair<String, Long?>>, val pageSize: Int = 3) : CleanerPort {
        private val ages = items.toMap().toMutableMap()
        val live = items.map { it.first }.toMutableList()
        private val queue = ArrayDeque<String>()
        val deletes = CopyOnWriteArrayList<String>()
        val pages = CopyOnWriteArrayList<Int>()
        var onList: FakeGallog.(page: Int) -> Boolean = { true }

        @Synchronized fun insertNewest(no: String, age: Long) { ages[no] = age; live.add(0, no) }

        override suspend fun deletePost(postNo: String, postType: String, solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult =
            synchronized(this) { deletes += postNo; live.remove(postNo); DeleteResult.Success(emptyMap()) }

        override suspend fun getPageCount(gno: String, postType: String): Int = synchronized(this) { maxOf(1, (live.size + pageSize - 1) / pageSize) }

        override suspend fun getPostList(gno: String, postType: String, page: Int, cachePostData: Boolean): PostListResult {
            if (!onList(page)) return PostListResult.Failed
            pages += page
            val shown = synchronized(this) { live.drop((page - 1) * pageSize).take(pageSize).reversed() }
            return PostListResult.Success(shown, true, live.size, shown.map { CollectedPost(it, "https://gall.dcinside.com/board/view/?id=g&no=$it") })
        }

        override suspend fun getPostDetails(postUrl: String) = PostDetails(0, 0, 0)
        override suspend fun getPostWriterUid(postUrl: String) = "tester"
        override suspend fun recordCleanerRunGuestbookLog(deletedPosts: Int, deletedComments: Int, onProgress: (String) -> Unit) = true
        @Synchronized override fun getPostListSize() = queue.size
        @Synchronized override fun getFirstPost() = queue.firstOrNull()
        @Synchronized override fun removeFirstPost() { queue.removeFirstOrNull() }
        @Synchronized override fun clearPostData() = queue.clear()
        override fun exportCollectedPosts(postNumbers: List<String>) = postNumbers.map { CollectedPost(it, "https://gall.dcinside.com/board/view/?id=g&no=$it") }
        @Synchronized override fun importCollectedPosts(posts: List<CollectedPost>) { queue.clear(); posts.forEach { queue.addLast(it.postNo) } }
        override fun getPostUrl(postNo: String) = "https://gall.dcinside.com/board/view/?id=g&no=$postNo"
        override fun isPostDccon(postNo: String) = false
        override fun getPostText(postNo: String) = ""
        override fun getUserId() = "tester"
        @Synchronized override fun getPostAgeDays(postNo: String): Long? = ages[postNo]
        override fun has2CaptchaKey() = false
        override fun restore2CaptchaKey(key: String) = Unit
        override fun resetCaptchaState() = Unit
        override fun getPostList(): List<String> = queue.toList()
    }

    private val root: File = Files.createTempDirectory("dccleaner-recent-stop").toFile()
    private val store = DesktopDeleteTaskStore(root)

    @AfterTest fun cleanUp() { KeptPosts.storeFile = null; root.deleteRecursively() }

    /** 최신순 18개(6쪽): 0~2일 7개, 3일(경계) 2개, 그 뒤 오래된 것. 날짜 모름은 [unknownAt] 자리에. */
    private fun items(unknownAt: Int = -1): List<Pair<String, Long?>> =
        listOf(0L, 0L, 1L, 1L, 2L, 2L, 2L, 3L, 3L, 5L, 8L, 9L, 20L, 30L, 40L, 50L, 60L, 70L)
            .mapIndexed { i, age -> "${100 - i}" to age.takeUnless { i == unknownAt } }
    private val recent = (0 until 7).map { "${100 - it}" }

    private fun controllerFor(fake: FakeGallog) =
        DccleanerTaskController(store, timing = DccleanerExecutionTiming.Immediate).also { it.setCleaner(fake) }

    private suspend fun awaitStopped(controller: DccleanerTaskController) = withTimeout(30_000) {
        delay(20)
        while (controller.isDeleting.value) delay(5)
    }

    private fun DccleanerTaskController.startRecent(type: String, newest: Boolean) = startDeletion(
        listOf("g"), type, mapOf("g" to "갤"), recordGuestbookLog = false, deleteNewestFirst = newest,
        dateFilterEnabled = true, minPostAgeDaysToDelete = 3, dateRecentOnly = true
    )

    @Test fun stopsAtTheFirstOldPageInBothOrdersForPostsAndComments() = runBlocking {
        for (type in listOf("posting", "comment")) for (newest in listOf(false, true)) {
            val fake = FakeGallog(items())
            val controller = controllerFor(fake)
            try {
                controller.startRecent(type, newest)
                awaitStopped(controller)
                assertTrue(controller.isCompleted.value, "$type $newest ${controller.deleteLog.value}")
                assertEquals(recent.sorted(), fake.deletes.sorted(), "$type $newest")
                // 기본 순서는 4쪽(5·8·9일)에서 멈추고, 최근부터는 지우면 오래된 글이 1쪽으로 당겨져 1쪽만 읽는다. 6쪽까지 가지 않는다.
                assertEquals(if (newest) 1 else 4, fake.pages.max(), "$type $newest ${fake.pages}")
                val label = if (type == "posting") "글" else "댓글"
                assertTrue(controller.deleteLog.value.any { "최근 3일 ${label}까지만 확인했어요. 그 전 ${label}은 그대로 둬요" in it }, "${controller.deleteLog.value}")
                // 멈춘 갤러리는 본 것까지를 전체로 보인다(남김 = 경계 쪽에서 본 오래된 것).
                assertTrue(controller.deleteLog.value.any { "삭제 완료 (삭제 7개" in it }, "${controller.deleteLog.value}")
            } finally { controller.close() }
        }
    }

    @Test fun unknownDateKeepsReading() = runBlocking {
        for (newest in listOf(false, true)) {
            // 4쪽(8·9·20일)에 날짜 모름을 섞으면 4쪽에서 멈추지 않고 5쪽에서 멈춘다.
            val fake = FakeGallog(items(unknownAt = 10))
            val controller = controllerFor(fake)
            try {
                controller.startRecent("comment", newest)
                awaitStopped(controller)
                assertTrue(controller.isCompleted.value)
                assertEquals(recent.sorted(), fake.deletes.sorted())
                assertFalse(fake.pages.any { it > 5 }, "${fake.pages}")
            } finally { controller.close() }
        }
    }

    @Test fun resumesAfterAnInterruptionWithoutMissingOrRepeating() = runBlocking {
        for (newest in listOf(false, true)) {
            val fake = FakeGallog(items())
            var calls = 0
            // 두 번째 목록 요청(기본 순서는 2쪽, 최근부터는 첫 묶음을 지운 뒤 1쪽 다시 읽기)에서 한 번 끊긴다.
            fake.onList = { ++calls != 2 }
            val controller = controllerFor(fake)
            try {
                controller.startRecent("comment", newest)
                awaitStopped(controller)
                assertFalse(controller.isCompleted.value, "$newest ${fake.pages} ${controller.deleteLog.value}")
                val saved = store.getAll().single()
                assertEquals(DeleteTaskState.NETWORK_ERROR, saved.state)
                if (!newest) assertTrue(saved.collectionForward)
                // 끊긴 사이 다른 곳에서 최근 글 하나가 지워져 뒤 글이 앞 쪽으로 당겨진다.
                fake.live.remove("100")
                val pagesBefore = fake.pages.size
                controller.resumeDeletion(saved)
                awaitStopped(controller)
                assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
                assertEquals((recent - "100").sorted(), (fake.deletes - "100").sorted(), "$newest")
                assertEquals(fake.deletes.size, fake.deletes.toSet().size)
                // 기본 순서는 끊긴 사이 목록이 바뀌었을 수 있어 1쪽부터 다시 읽는다.
                if (!newest) assertEquals(1, fake.pages[pagesBefore], "${fake.pages}")
            } finally { controller.close() }
        }
    }

    @Test fun newPostDuringReadingIsNotDeletedTwiceAndNothingIsMissed() = runBlocking {
        for (newest in listOf(false, true)) {
            val fake = FakeGallog(items())
            var inserted = false
            // 1쪽을 읽은 뒤 새 글 두 개가 맨 앞에 끼어 1쪽 글이 2쪽으로 밀린다.
            fake.onList = { page ->
                if (page == 2 && !inserted) { inserted = true; insertNewest("201", 0); insertNewest("202", 0) }
                true
            }
            val controller = controllerFor(fake)
            try {
                controller.startRecent("posting", newest)
                awaitStopped(controller)
                assertTrue(controller.isCompleted.value)
                assertTrue(fake.deletes.containsAll(recent), "$newest ${fake.deletes}")
                assertEquals(fake.deletes.size, fake.deletes.toSet().size, "$newest ${fake.deletes}")
                assertTrue(fake.deletes.none { (fake.run { getPostAgeDays(it) } ?: 99) >= 3 })
            } finally { controller.close() }
        }
    }

    @Test fun oldVersionTaskReadingFromTheLastPageFinishesThatWay() = runBlocking {
        // 예전 판이 끝 쪽(6·5쪽)을 저장하고 끊긴 작업: 같은 방향으로 4쪽부터 1쪽까지 이어 읽고 빠짐없이 지운다.
        val fake = FakeGallog(items())
        val taskId = "old-task"
        val oldTask = DeleteTaskProgress(
            id = taskId, loginId = "tester", deleteType = "comment", selectedGalleries = listOf("g"), galleryMap = mapOf("g" to "갤"),
            dateFilterEnabled = true, minPostAgeDaysToDelete = 3, dateRecentOnly = true, recordGuestbookLog = false,
            queueGalleryIndex = 0, collectionTotalPages = 6, collectionNextPage = 4, state = DeleteTaskState.NETWORK_ERROR
        )
        for (page in 6 downTo 5) {
            val posts = fake.live.drop((page - 1) * 3).take(3).reversed().map { CollectedPost(it, "u") }
            assertTrue(store.saveCollectedPage(taskId, page, posts))
        }
        assertTrue(store.save(oldTask))
        val controller = controllerFor(fake)
        try {
            controller.resumeDeletion(oldTask)
            awaitStopped(controller)
            assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
            assertEquals(recent.sorted(), fake.deletes.sorted())
            assertEquals(listOf(4, 3, 2, 1), fake.pages.toList())
        } finally { controller.close() }
    }

    @Test fun listShrinkingWhileReadingRereadsSoNothingIsMissed() = runBlocking {
        val fake = FakeGallog(items())
        var removed = false
        // 1쪽(100·99·98)을 읽은 뒤 100이 다른 곳에서 지워져 97이 1쪽으로 당겨진다.
        fake.onList = { page -> if (page == 2 && !removed) { removed = true; synchronized(this) { live.remove("100") } }; true }
        val controller = controllerFor(fake)
        try {
            controller.startRecent("comment", false)
            awaitStopped(controller)
            assertTrue(controller.isCompleted.value)
            // 다시 읽은 쪽은 앞서 읽은 것과 합쳐 저장한다(덮으면 앞 쪽으로 빠져나간 글을 잃는다). 그래서 이미 지워진 100도 한 번 지워 본다.
            assertEquals((recent - "100").sorted(), (fake.deletes - "100").sorted(), "${fake.pages}")
            assertEquals(fake.deletes.size, fake.deletes.toSet().size)
        } finally { controller.close() }
    }
    @Test fun shrinkAfterTwoPagesDoesNotLoseTheBoundaryPost() = runBlocking {
        val fake = FakeGallog(items())
        var removed = false
        // 1·2쪽(100~95)을 읽은 뒤 100이 지워진다. 2쪽만 다시 읽고 덮으면 1쪽 끝으로 옮겨 간 97을 잃는다.
        fake.onList = { page -> if (page == 3 && !removed) { removed = true; synchronized(this) { live.remove("100") } }; true }
        val controller = controllerFor(fake)
        try {
            controller.startRecent("comment", false)
            awaitStopped(controller)
            assertTrue(controller.isCompleted.value)
            assertEquals((recent - "100").sorted(), (fake.deletes - "100").sorted(), "${fake.pages}")
            assertEquals(fake.deletes.size, fake.deletes.toSet().size)
        } finally { controller.close() }
    }
}

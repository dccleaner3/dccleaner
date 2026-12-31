package com.dccleaner.app.runtime

import com.dccleaner.app.model.CollectedPost
import com.dccleaner.app.model.DeleteFailures
import com.dccleaner.app.model.DeleteItemCounts
import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.model.DeleteRunResult
import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.DeleteTaskProgress
import com.dccleaner.app.model.PostDetails
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.RESTRICTED_JOB_NAME
import com.dccleaner.app.model.RETRY_FAILED_GALLERY
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.model.RestrictedSnapshot
import com.dccleaner.app.model.isNumbersOnlyJob
import com.dccleaner.app.model.retryTask
import com.dccleaner.app.network.CleanerPort
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 일반 삭제 결과 나누기(지움·조건으로 남김·못 지움), 못 지운 것만 다시 시도, 캡챠를 안 풀고 재개, 조건으로 남긴 글 기억.
 * 디시 요청만 가짜로 두고 실제 엔진을 돌린다.
 */
class DeleteResultFlowTest {
    /** [outcomes]: 삭제 요청마다 차례로 돌려줄 결과(다 쓰면 성공). [details]: 글 상세(추천·댓글·조회). [writer]: 댓글이 달린 글의 글쓴이. */
    private data class Item(
        val no: String, val comment: Boolean = false, val outcomes: List<DeleteResult> = emptyList(),
        var details: PostDetails? = PostDetails(0, 0, 0), val writer: String? = "tester", val gone: Boolean = false,
        /** 목록에서 읽은 제목·댓글 내용. 빈 글자는 내용을 모르는 것. */
        val text: String = "",
        /** 삭제 제한 말머리 글: 확인 값 없이 지우면 디시가 확인을 묻는다. */
        val restricted: Boolean = false
    )

    private class FakeDc(items: List<Item>) : CleanerPort {
        private val all = items.associateBy { it.no }
        private val live = items.filterNot { it.gone }.associateBy { it.no }.toMutableMap()
        private val attempts = mutableMapOf<String, Int>()
        private val queue = ArrayDeque<String>()
        val deletes = CopyOnWriteArrayList<Pair<String, String>>()
        val lists = CopyOnWriteArrayList<String>()
        val detailFetches = CopyOnWriteArrayList<String>()
        val writerFetches = CopyOnWriteArrayList<String>()

        fun urlOf(no: String) = "https://gall.dcinside.com/board/view/?id=g&no=$no"

        override suspend fun deletePost(postNo: String, postType: String, solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult = synchronized(this) {
            deletes += postNo to postType
            val n = attempts.merge(postNo, 1, Int::plus)!!
            all[postNo]?.outcomes?.getOrNull(n - 1)
                ?: DeleteResult.Excluded("삭제 제한 말머리", restricted = true).takeIf { all[postNo]?.restricted == true && !deleteQuestionPosts }
                ?: run {
                live.remove(postNo)
                DeleteResult.Success(emptyMap()) // 이미 없던 글도 성공
            }
        }

        /** 내 갤로그 답(전체 목록의 쪽 수). 0 이하면 못 읽은 것. */
        var onPageCount: () -> Int = { 1 }
        override suspend fun getPageCount(gno: String, postType: String): Int { lists += "count:$postType"; return onPageCount() }

        override suspend fun getPostList(gno: String, postType: String, page: Int, cachePostData: Boolean): PostListResult {
            lists += "list:$postType:$page"
            val shown = if (page > 1) emptyList() else synchronized(this) {
                all.values.filter { it.comment == (postType == "comment") && (it.no in live || it.gone && it.no !in attempts) }.sortedBy { it.no } }
            return PostListResult.Success(shown.map { it.no }, true, shown.size, shown.map { CollectedPost(it.no, urlOf(it.no)) })
        }

        override suspend fun getPostDetails(postUrl: String): PostDetails? {
            val no = postUrl.substringAfter("no=")
            detailFetches += no
            return all[no]?.details
        }

        override suspend fun getPostWriterUid(postUrl: String): String? {
            val no = postUrl.substringAfter("no=")
            writerFetches += no
            return all[no]?.writer
        }

        var onGuestbook: suspend () -> Unit = {}
        override suspend fun recordCleanerRunGuestbookLog(deletedPosts: Int, deletedComments: Int, onProgress: (String) -> Unit): Boolean { onGuestbook(); return true }
        @Synchronized override fun getPostListSize() = queue.size
        @Synchronized override fun getFirstPost() = queue.firstOrNull()
        @Synchronized override fun removeFirstPost() { queue.removeFirstOrNull() }
        @Synchronized override fun clearPostData() = queue.clear()
        override fun exportCollectedPosts(postNumbers: List<String>) = postNumbers.map { CollectedPost(it, urlOf(it)) }
        @Synchronized override fun importCollectedPosts(posts: List<CollectedPost>) { queue.clear(); posts.forEach { queue.addLast(it.postNo) } }
        override fun getPostUrl(postNo: String) = urlOf(postNo)
        override fun isPostDccon(postNo: String) = false
        override fun getPostText(postNo: String) = all[postNo]?.text.orEmpty()
        override fun getUserId() = "tester"
        override fun getPostAgeDays(postNo: String): Long? = 10
        override fun has2CaptchaKey() = false
        override fun restore2CaptchaKey(key: String) = Unit
    }

    private val root: File = Files.createTempDirectory("dccleaner-result-flow").toFile()

    @AfterTest fun cleanUp() {
        KeptPosts.storeFile = null
        root.deleteRecursively()
    }

    private fun controllerFor(fake: FakeDc) =
        DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate).also { it.setCleaner(fake) }

    private suspend fun awaitFinished(controller: DccleanerTaskController) = withTimeout(30_000) {
        delay(20)
        while (controller.isDeleting.value) delay(5)
    }

    private fun DccleanerTaskController.startPosting(newest: Boolean = false, minRecommend: Int = 5, followUp: DeletePhase? = null) = startDeletion(
        listOf("g"), "posting", mapOf("g" to "갤"), recordGuestbookLog = false, deleteNewestFirst = newest,
        recommendFilterEnabled = minRecommend >= 0, minRecommendToKeep = minRecommend, followUp = followUp
    )

    private val network = DeleteResult.Failed
    private val refused = DeleteResult.Error("""{"result":"fail","msg":"권한이 없습니다."}""")

    // 1: 지움, 2: 추천이 많아 남김, 3: 네트워크로 못 지움, 4: 디시 거절, 5: 이미 없던 글(지움으로 셈)
    private fun mixedPosts() = listOf(
        Item("1"),
        Item("2", details = PostDetails(10, 0, 0)),
        Item("3", outcomes = listOf(network)),
        Item("4", outcomes = listOf(refused)),
        Item("5", gone = true)
    )

    @Test fun completionSplitsDeletedKeptAndFailedInBothOrders() = runBlocking {
        for (newest in listOf(false, true)) {
            val fake = FakeDc(mixedPosts())
            val controller = controllerFor(fake)
            try {
                controller.startPosting(newest)
                awaitFinished(controller)
                assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
                val result = assertNotNull(controller.runResult.value)
                assertEquals(DeleteItemCounts(deleted = 2, skipped = 3, failed = 2), result.counts)
                assertEquals(1, result.counts.kept)
                // 최근 글부터 지우면 순서만 거꾸로다.
                assertEquals(DeleteFailures(postNumbers = listOf("3", "4"), network = 1, refused = 1,
                    reasons = mapOf("posting:3" to "NETWORK", "posting:4" to "REFUSED"), galleries = mapOf("3" to "g", "4" to "g")),
                    result.failures.copy(postNumbers = result.failures.postNumbers.sorted()))
                assertEquals(DeleteItemCounts(2, 3, failed = 2), controller.itemCounts.value)
                assertTrue(controller.deleteLog.value.any { "갤 글 삭제 완료 (삭제 2개 · 남김 1개 · 못 지움 2개)" in it }, "${controller.deleteLog.value}")
            } finally { controller.close() }
        }
    }

    @Test fun retryDeletesOnlyFailedNumbersWithoutReadingAnyList() = runBlocking {
        val fake = FakeDc(mixedPosts().map { if (it.no == "4") it.copy(outcomes = listOf(refused, refused)) else it })
        val controller = controllerFor(fake)
        try {
            controller.startPosting()
            awaitFinished(controller)
            val retry = assertNotNull(controller.runResult.value?.retryTask(""))
            assertEquals(listOf(RETRY_FAILED_GALLERY), retry.selectedGalleries)
            val listsBefore = fake.lists.size
            val deletesBefore = fake.deletes.size
            controller.startTask(retry)
            awaitFinished(controller)
            assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
            assertEquals(listOf("3" to "posting", "4" to "posting"), fake.deletes.drop(deletesBefore))
            assertEquals(listsBefore, fake.lists.size, "다시 시도가 목록을 읽음: ${fake.lists}")
            val result = assertNotNull(controller.runResult.value)
            // 3은 이번엔 지웠고 4는 또 거절: 다시 못 지움으로 남아 한 번 더 시도할 수 있다.
            assertEquals(DeleteItemCounts(deleted = 1, skipped = 1, failed = 1), result.counts)
            assertEquals(listOf("4"), result.failures.postNumbers)
        } finally { controller.close() }
    }

    @Test fun retryOfBothPhasesKeepsEachTypeAndNeverFallsThroughToGalleryDelete() = runBlocking {
        val fake = FakeDc(listOf(
            Item("1"), Item("2", outcomes = listOf(network)),
            Item("101", comment = true), Item("102", comment = true, outcomes = listOf(network))
        ))
        val controller = controllerFor(fake)
        try {
            controller.startDeletion(listOf("g"), "comment", mapOf("g" to "갤"), recordGuestbookLog = false,
                followUp = DeletePhase("posting", listOf("g"), mapOf("g" to "갤"), false, false, -1))
            awaitFinished(controller)
            val first = assertNotNull(controller.runResult.value)
            assertEquals(DeleteItemCounts(deleted = 2, skipped = 2, failed = 2), first.counts)
            val deletesBefore = fake.deletes.size
            val listsBefore = fake.lists.size
            controller.startTask(assertNotNull(first.retryTask("")))
            awaitFinished(controller)
            assertEquals(listOf("2" to "posting", "102" to "comment"), fake.deletes.drop(deletesBefore))
            assertEquals(listsBefore, fake.lists.size)
            assertEquals(DeleteItemCounts(deleted = 2, skipped = 0, failed = 0), controller.runResult.value?.counts)
        } finally { controller.close() }

        // 예전 기록처럼 번호가 비어도 갤러리 자리 때문에 목록 삭제로 넘어가지 않는다.
        val emptyFake = FakeDc(listOf(Item("9")))
        val emptyController = controllerFor(emptyFake)
        try {
            emptyController.startTask(DeleteTaskProgress(loginId = "tester", deleteType = "posting",
                selectedGalleries = listOf(RETRY_FAILED_GALLERY), galleryMap = mapOf(RETRY_FAILED_GALLERY to "다시 시도")))
            awaitFinished(emptyController)
            assertTrue(emptyController.isCompleted.value)
            assertTrue(emptyFake.deletes.isEmpty() && emptyFake.lists.isEmpty(), "${emptyFake.deletes} ${emptyFake.lists}")
        } finally { emptyController.close() }
    }

    @Test fun savedRestrictedJobKeepsTheEarlierRunsFailuresForRetry() = runBlocking {
        val restricted = DeleteResult.Excluded("'질문' 말머리의 글 삭제 시, 매니저에 의해 차단됩니다. 삭제하시겠습니까?", restricted = true)
        val fake = FakeDc(listOf(Item("1"), Item("3", outcomes = listOf(network)), Item("6", outcomes = listOf(restricted))))
        val controller = controllerFor(fake)
        try {
            controller.startPosting(minRecommend = -1)
            awaitFinished(controller)
            assertEquals(listOf("3"), controller.runResult.value?.failures?.postNumbers)
            val targets = controller.restrictedPending.value
            assertEquals(listOf("6"), targets.flatMap { it.postNumbers })
            // 끝난 뒤 "삭제"로 답하면 화면은 저장분만 지우는 새 작업을 띄운다.
            controller.answerRestricted(targets.single().key, true)
            assertTrue(controller.startDeletion(targets.map { it.key }, "posting", targets.associate { it.key to it.name },
                recordGuestbookLog = false, deleteQuestionPosts = true, restrictedPostNumbers = targets.flatMap { it.postNumbers }))
            awaitFinished(controller)
            assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
            val result = assertNotNull(controller.runResult.value)
            assertEquals(listOf("3"), result.failures.postNumbers, "앞 작업의 못 지운 글이 사라짐")
            assertEquals(1, result.counts.failed)
            assertEquals(listOf("3"), assertNotNull(result.retryTask("")).retryPostNumbers)
        } finally { controller.close() }
    }

    /** 끝난 뒤 "삭제"로 답한 저장분의 결과는 앞 결과에 더한다. 못 지운 저장분은 남김 그대로, 다음 답에서 또 더한다. */
    @Test fun savedRestrictedJobAddsToTheEarlierResult() = runBlocking {
        val restricted = DeleteResult.Excluded("'질문' 말머리의 글 삭제 시, 매니저에 의해 차단됩니다. 삭제하시겠습니까?", restricted = true)
        // 1·2 지움, 3 못 지움, 4 조건으로 남김, 6·7 저장분(7은 첫 답에서도 못 지움), 101 댓글.
        val fake = FakeDc(listOf(Item("1"), Item("2"), Item("3", outcomes = listOf(network)), Item("4", details = PostDetails(10, 0, 0)),
            Item("6", outcomes = listOf(restricted)), Item("7", outcomes = listOf(restricted, network)), Item("101", comment = true)))
        val controller = controllerFor(fake)
        fun answerAll() {
            val targets = controller.restrictedPending.value
            targets.forEach { controller.answerRestricted(it.key, true) }
            assertTrue(controller.startDeletion(targets.map { it.key }, "posting", targets.associate { it.key to it.name },
                recordGuestbookLog = false, deleteQuestionPosts = true, restrictedPostNumbers = targets.flatMap { it.postNumbers }))
        }
        try {
            controller.startPosting(followUp = DeletePhase("comment", listOf("g"), mapOf("g" to "갤"), false, false, -1))
            awaitFinished(controller)
            assertEquals(DeleteItemCounts(deleted = 3, skipped = 4, failed = 1), controller.runResult.value?.counts)
            answerAll()
            awaitFinished(controller)
            assertEquals(DeleteItemCounts(deleted = 4, skipped = 3, failed = 1), controller.runResult.value?.counts)
            answerAll()
            awaitFinished(controller)
            assertEquals(DeleteItemCounts(deleted = 5, skipped = 2, failed = 1), controller.runResult.value?.counts)
            assertEquals(listOf("3"), controller.runResult.value?.failures?.postNumbers)
        } finally { controller.close() }
    }

    private fun DccleanerTaskController.startSaved() {
        val target = restrictedPending.value.single()
        answerRestricted(target.key, true)
        assertTrue(startDeletion(listOf(target.key), "posting", mapOf(target.key to target.name),
            recordGuestbookLog = false, deleteQuestionPosts = true, restrictedPostNumbers = target.postNumbers))
    }

    /** 방명록 기록 중에 멈추고 정리가 끝나기 전에 "삭제"로 답해, 기다렸다 시작한 저장분 작업도 앞 결과에 더한다. */
    @Test fun savedRestrictedJobQueuedWhileFinishingAddsToTheResult() = runBlocking {
        val fake = FakeDc(listOf(Item("1"), Item("3", outcomes = listOf(network)), Item("6", restricted = true)))
        val held = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        fake.onGuestbook = { held.complete(Unit); withContext(NonCancellable) { release.await() } }
        val controller = controllerFor(fake)
        try {
            assertTrue(controller.startDeletion(listOf("g"), "posting", mapOf("g" to "갤"), recordGuestbookLog = true))
            withTimeout(10_000) { held.await() }
            controller.stopDeletion()
            controller.startSaved()
            assertTrue(fake.deletes.count { it.first == "6" } == 1, "기다리지 않고 바로 시작함")
            release.complete(Unit)
            awaitFinished(controller)
            assertEquals(DeleteItemCounts(deleted = 2, skipped = 1, failed = 1), controller.runResult.value?.counts)
            assertEquals(listOf("3"), controller.runResult.value?.failures?.postNumbers)
        } finally { controller.close() }
    }

    /** 다시 시도가 끝에 같이 지운 저장분은 다시 시도가 남긴 글 수에서 빼지 않는다. */
    @Test fun savedPostsDeletedDuringARetryLeaveItsKeptCount() = runBlocking {
        val unread = Item("5", details = null)
        val controller = controllerFor(FakeDc(listOf(unread, Item("6", restricted = true))))
        try {
            controller.startPosting()
            awaitFinished(controller)
            unread.details = PostDetails(10, 0, 0)
            controller.answerRestricted(controller.restrictedPending.value.single().key, true)
            controller.startTask(assertNotNull(controller.runResult.value?.retryTask("")))
            awaitFinished(controller)
            assertEquals(DeleteItemCounts(deleted = 1, skipped = 1), controller.runResult.value?.counts)
        } finally { controller.close() }
    }

    /** 첫 작업이 끝나지 않아 앞 결과가 없어도, 멈춘 저장분 작업이 지운 몫은 다음 답에서 이어 센다. */
    @Test fun savedRestrictedJobsWithoutAnEarlierResultAddToEachOther() = runBlocking {
        val items = (1..2).map { Item("$it", restricted = true) } + (3..12).map { Item("$it", outcomes = List(3) { network }, restricted = true) }
        val fake = FakeDc(items)
        val controller = controllerFor(fake)
        try {
            controller.restoreRestricted(RestrictedSnapshot("old", listOf(RestrictedGallery("g", "갤", items.map { it.no })), emptyMap(), "tester"))
            controller.startSaved()
            awaitFinished(controller)
            assertFalse(controller.isCompleted.value, "시험 전제: 잇단 실패로 멈춰야 함")
            val before = items.size - controller.restrictedPending.value.single().postNumbers.size
            assertTrue(before > 0)
            repeat(20) { if (!controller.isCompleted.value) { controller.startSaved(); awaitFinished(controller) } }
            assertEquals(items.size - controller.restrictedPending.value.sumOf { it.postNumbers.size }, controller.runResult.value?.counts?.deleted)
        } finally { controller.close() }
    }

    /** "못 지운 것 다시 시도" 뒤에 저장분을 답해도 처음 작업부터 모두 더한다. 다시 시도 결과 자체는 이번 몫만 보인다. */
    @Test fun savedRestrictedJobAfterARetryAddsToTheWholeRun() = runBlocking {
        // 1 지움, 3 못 지웠다가 다시 시도에서 지움, 5 글을 못 열었다가 다시 시도에서 조건에 맞아 남김, 7 다시 열어도 추천 수를 볼 수 없어 남김, 6 저장분, 8 계속 못 지움.
        val unread = Item("5", details = null); val hidden = Item("7", details = null)
        val fake = FakeDc(listOf(Item("1"), Item("3", outcomes = listOf(network)), unread, Item("6", restricted = true), hidden, Item("8", outcomes = listOf(network, refused))))
        val controller = controllerFor(fake)
        try {
            controller.startPosting()
            awaitFinished(controller)
            assertEquals(DeleteItemCounts(deleted = 1, skipped = 5, failed = 4), controller.runResult.value?.counts)
            unread.details = PostDetails(10, 0, 0); hidden.details = PostDetails(null, null, null)
            controller.startTask(assertNotNull(controller.runResult.value?.retryTask("")))
            awaitFinished(controller)
            assertEquals(DeleteItemCounts(deleted = 1, skipped = 3, failed = 1), controller.runResult.value?.counts)
            val target = controller.restrictedPending.value.single()
            controller.answerRestricted(target.key, true)
            assertTrue(controller.startDeletion(listOf(target.key), "posting", mapOf(target.key to target.name),
                recordGuestbookLog = false, deleteQuestionPosts = true, restrictedPostNumbers = target.postNumbers))
            awaitFinished(controller)
            assertEquals(DeleteItemCounts(deleted = 3, skipped = 3, failed = 1), controller.runResult.value?.counts)
            assertEquals(1, controller.runResult.value?.uncheckedKept)
            assertEquals(1, controller.runResult.value?.failures?.refused)
        } finally { controller.close() }
    }

    /**
     * "내 글에 단 댓글만": 원글을 못 읽어 못 지움·원글 확인 필요로 남긴 댓글을 같은 작업에서 다시 보니(최근부터 지우며 같은 쪽을 다시 읽음 등)
     * 남의 글이었다 → 못 지움과 표시에서 빠지고 남김으로만 센다. 내 글이었으면 지운다.
     */
    @Test fun anUncheckedCommentLaterCheckedInTheSameTaskLeavesTheFailures() = runBlocking {
        for (newest in listOf(false, true)) {
            val fake = FakeDc(listOf(Item("8", comment = true, writer = "other"), Item("9", comment = true)))
            val controller = controllerFor(fake)
            try {
                controller.startTask(DeleteTaskProgress(loginId = "tester", deleteType = "comment", selectedGalleries = listOf("g"),
                    galleryMap = mapOf("g" to "갤"), deleteNewestFirst = newest, myPostFilterEnabled = true, totalSkipped = 2,
                    recordGuestbookLog = false,
                    failures = DeleteFailures(commentNumbers = listOf("8", "9"), network = 2,
                        reasons = mapOf("comment:8" to "NETWORK", "comment:9" to "NETWORK"),
                        postChecks = mapOf("8" to fake.urlOf("8"), "9" to fake.urlOf("9")))))
                awaitFinished(controller)
                assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
                val result = assertNotNull(controller.runResult.value)
                assertEquals(listOf("9"), fake.deletes.map { it.first }, "newest=$newest")
                assertEquals(DeleteFailures(), result.failures, "newest=$newest")
                assertEquals(DeleteItemCounts(deleted = 1, skipped = 1, failed = 0), result.counts, "newest=$newest")
            } finally { controller.close() }
        }
    }

    @Test fun aFailureLaterDeletedInTheSameTaskLeavesTheFailures() = runBlocking {
        for (newest in listOf(false, true)) {
            // 같은 작업에서 다시 본다: 8은 이번엔 지워지고 9는 또 못 지운다(이번엔 네트워크).
            val fake = FakeDc(listOf(Item("8"), Item("9", outcomes = listOf(network))))
            val controller = controllerFor(fake)
            try {
                controller.startTask(DeleteTaskProgress(loginId = "tester", deleteType = "posting", selectedGalleries = listOf("g"),
                    galleryMap = mapOf("g" to "갤"), deleteNewestFirst = newest, totalDeleted = 2, totalSkipped = 2,
                    recordGuestbookLog = false,
                    failures = DeleteFailures(postNumbers = listOf("8", "9"), network = 1, refused = 1,
                        reasons = mapOf("posting:8" to "NETWORK", "posting:9" to "REFUSED"))))
                awaitFinished(controller)
                assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
                val result = assertNotNull(controller.runResult.value)
                assertEquals(DeleteFailures(postNumbers = listOf("9"), network = 1, reasons = mapOf("posting:9" to "NETWORK"),
                    galleries = mapOf("9" to "g")), result.failures, "newest=$newest")
                assertEquals(DeleteItemCounts(deleted = 3, skipped = 1, failed = 1), result.counts, "newest=$newest")
                assertEquals(0, result.counts.kept)
                if (!newest) assertTrue(controller.deleteLog.value.any { "갤 글 삭제 완료 (삭제 1개 · 못 지움 1개)" in it }, "${controller.deleteLog.value}")
            } finally { controller.close() }
        }
    }

    /**
     * 로그인 풀림·연결 끊김처럼 연달아 3번 못 지웠는데 내 갤로그도 끝내 안 열리면 남은 것을 못 지움으로 넘기지 않고 멈춘다.
     * 같은 설정으로 다시 시작하면 지운 것은 목록에서 빠져 있어 남은 것(못 지운 것 포함)부터 지우고, 조건으로 남길 글은 지우지 않는다.
     */
    @Test fun threeFailuresInARowStopAndARestartDeletesWhatIsLeft() = runBlocking {
        for (newest in listOf(false, true)) {
            // 1: 추천이 많아 남김, 2~4: 처음 한 번 네트워크로 못 지움, 5: 지움
            val fake = FakeDc(listOf(Item("1", details = PostDetails(10, 0, 0))) +
                listOf("2", "3", "4").map { Item(it, outcomes = listOf(network)) } + Item("5"))
            fake.onPageCount = { if (fake.deletes.size >= 3) -1 else 1 }
            val first = controllerFor(fake)
            val label = "newest=$newest"
            try {
                first.startPosting(newest)
                awaitFinished(first)
                assertFalse(first.isCompleted.value, label)
                assertEquals(FAILURE_STREAK_PAUSE_MESSAGE, first.stopReason.value, label)
                assertEquals(if (newest) "2" else "4", fake.deletes.last().first, label)
            } finally { first.close() }
            fake.onPageCount = { 1 }
            val second = controllerFor(fake)
            try {
                second.startPosting(newest)
                awaitFinished(second)
                assertTrue(second.isCompleted.value, "$label ${second.deleteLog.value}")
                val tries = fake.deletes.map { it.first }.groupingBy { it }.eachCount()
                assertEquals(mapOf("2" to 2, "3" to 2, "4" to 2, "5" to 1), tries, label)
                val result = assertNotNull(second.runResult.value)
                assertEquals(DeleteItemCounts(deleted = if (newest) 3 else 4, skipped = 1, failed = 0), result.counts, label)
            } finally { second.close() }
        }
    }

    /** 디시가 글마다 거절한 답(권한 없음)은 연달아 와도 멈추지 않고, 로그인 필요 답은 멈춘다. */
    @Test fun refusalsInARowDoNotPauseButLoginRepliesDo() = runBlocking {
        val refusing = FakeDc(listOf("1", "2", "3", "4").map { Item(it, outcomes = listOf(refused)) } + Item("5"))
        val c1 = controllerFor(refusing)
        try {
            c1.startPosting()
            awaitFinished(c1)
            assertTrue(c1.isCompleted.value, c1.deleteLog.value.toString())
        } finally { c1.close() }
        val login = DeleteResult.Error("""{"result":"fail","msg":"로그인 후 이용 가능합니다."}""")
        val loggedOut = FakeDc(listOf("1", "2", "3", "4").map { Item(it, outcomes = listOf(login)) })
        val c2 = controllerFor(loggedOut)
        try {
            c2.startPosting()
            awaitFinished(c2)
            assertFalse(c2.isCompleted.value)
            assertEquals(LOGIN_LOST_STOP_MESSAGE, c2.stopReason.value)
        } finally { c2.close() }
    }

    /** 추천 수를 보려고 글을 열지 못하면 지우지 않고 못 지움으로 세고, 갤로그는 열리는데 연달아 10번이면 멈춘다. 한 번은 못 지움으로 넘기고 계속한다. */
    @Test fun unreadableDetailsCountAsFailuresNotAsDeletions() = runBlocking {
        val once = FakeDc(listOf(Item("1", details = null), Item("2")))
        val c1 = controllerFor(once)
        try {
            c1.startPosting()
            awaitFinished(c1)
            assertTrue(c1.isCompleted.value)
            assertEquals(listOf("2" to "posting"), once.deletes)
            assertEquals(listOf("1"), c1.runResult.value?.failures?.postNumbers)
        } finally { c1.close() }
        val broken = FakeDc((11..22).map { Item("$it", details = null) })
        val c2 = controllerFor(broken)
        try {
            c2.startPosting()
            awaitFinished(c2)
            assertFalse(c2.isCompleted.value)
            assertEquals(FAILURE_STREAK_PAUSE_MESSAGE, c2.stopReason.value)
            assertEquals((11..20).map { "$it" }, broken.detailFetches.distinct())
            assertTrue(broken.deletes.isEmpty())
        } finally { c2.close() }
    }

    @Test fun retryStopsAfterThreeFailuresInARowWhenOffline() = runBlocking {
        val fake = FakeDc(listOf("1", "2", "3", "4").map { Item(it, outcomes = listOf(network, network)) })
        fake.onPageCount = { -1 }
        val controller = controllerFor(fake)
        try {
            val retry = DeleteRunResult("tester", DeleteItemCounts(), DeleteFailures(postNumbers = listOf("1", "2", "3", "4"), network = 4)).retryTask("")
            controller.startTask(assertNotNull(retry))
            awaitFinished(controller)
            assertFalse(controller.isCompleted.value)
            assertEquals(listOf("1", "2", "3"), fake.deletes.map { it.first })
            assertEquals(FAILURE_STREAK_PAUSE_MESSAGE, controller.stopReason.value)
        } finally { controller.close() }
    }

    /** 잠깐 끊겼다 이어지면 멈추지 않고 이어 지운다. 그 글들만 계속 실패하는 것이면 [FAILURE_STREAK_MAX]번에서 멈춘다. */
    @Test fun aShortOutageDoesNotStopButEndlessFailuresDo() = runBlocking {
        val fake = FakeDc((1..3).map { Item("$it", outcomes = listOf(network)) } + (4..6).map { Item("$it") })
        var asked = 0
        fake.onPageCount = { if (fake.deletes.size < 3 || ++asked > 4) 1 else -1 }
        val c1 = controllerFor(fake)
        try {
            c1.startPosting()
            awaitFinished(c1)
            assertTrue(c1.isCompleted.value, "${c1.stopReason.value} ${c1.deleteLog.value}")
            assertEquals(DeleteItemCounts(deleted = 3, skipped = 3, failed = 3), c1.runResult.value?.counts)
        } finally { c1.close() }
        val broken = FakeDc((11..25).map { Item("$it", outcomes = listOf(network)) })
        val c2 = controllerFor(broken)
        try {
            c2.startPosting()
            awaitFinished(c2)
            assertFalse(c2.isCompleted.value)
            assertEquals(FAILURE_STREAK_MAX, broken.deletes.size)
        } finally { c2.close() }
    }

    /** 폐쇄된 갤러리·성인 인증 안내처럼 추천 수를 볼 수 없는 글은 지우지 않고 남기되, 몇 개인지 끝에 알린다. */
    @Test fun postsWhoseCountsAreHiddenAreKeptAndReported() = runBlocking {
        val fake = FakeDc(listOf(Item("1", details = PostDetails(null, null, null)), Item("2"), Item("3", details = PostDetails(10, 0, 0))))
        val controller = controllerFor(fake)
        try {
            controller.startPosting()
            awaitFinished(controller)
            assertEquals(listOf("2"), fake.deletes.map { it.first })
            assertEquals(1, controller.runResult.value?.uncheckedKept)
            assertEquals(DeleteItemCounts(deleted = 1, skipped = 2, failed = 0), controller.runResult.value?.counts)
        } finally { controller.close() }
    }

    /** 다시 시도에서 삭제 제한 말머리로 답이 오면 못 지움으로 남고, 그 갤러리를 "삭제"로 답했으면 확인을 넣어 지운다. */
    @Test fun retryHandlesRestrictedPostsByTheGalleryAnswer() = runBlocking {
        for (answer in listOf(true, false)) {
            val fake = FakeDc(listOf(Item("3", outcomes = listOf(network), restricted = true), Item("6", restricted = true)))
            val controller = controllerFor(fake)
            try {
                controller.startPosting(minRecommend = -1)
                awaitFinished(controller)
                assertEquals(listOf("3"), controller.runResult.value?.failures?.postNumbers)
                controller.answerRestricted(controller.restrictedPending.value.single().key, answer)
                controller.startTask(assertNotNull(controller.runResult.value?.retryTask("")))
                awaitFinished(controller)
                assertTrue(controller.isCompleted.value, "answer=$answer")
                val result = assertNotNull(controller.runResult.value)
                if (answer) {
                    // 3은 확인을 넣어 지우고, 저장해 둔 6도 작업 끝에 답대로 지운다.
                    assertEquals(DeleteItemCounts(deleted = 2), result.counts)
                    assertEquals(emptyList(), result.failures.postNumbers)
                } else {
                    assertEquals(listOf("3"), result.failures.postNumbers, "삭제 제한 말머리 답이 오면 못 지움에서 사라짐")
                    assertEquals(1, result.failures.refused)
                    assertEquals(DeleteItemCounts(skipped = 1, failed = 1), result.counts)
                }
            } finally { controller.close() }
        }
    }

    /** 안드로이드 서비스가 죽었다 다시 떠도 답을 기다리던 질문을 되살린다. */
    @Test fun restoredRestrictedQuestionSurvivesAServiceRestart() = runBlocking {
        val fake = FakeDc(listOf(Item("6", restricted = true)) + listOf("7", "8", "9").map { Item(it, outcomes = listOf(network)) })
        val first = controllerFor(fake)
        val stored: String
        try {
            first.startPosting(minRecommend = -1)
            awaitFinished(first)
            assertEquals(listOf("6"), first.restrictedPending.value.flatMap { it.postNumbers })
            stored = encodeRestrictedSnapshot(first.restrictedSnapshot.value)
        } finally { first.close() }
        val second = controllerFor(fake)
        try {
            second.restoreRestricted(assertNotNull(decodeRestrictedSnapshot(stored)))
            assertEquals(listOf("6"), second.restrictedPending.value.flatMap { it.postNumbers })
        } finally { second.close() }
    }

    /**
     * 다른 계정으로 로그인한 뒤에는 앞 계정의 질문을 되살리지 않고, 답해도 저장분(앞 계정의 갤로그 번호)을 지우지 않는다.
     * 되살린 뒤 다른 아이디로 다시 로그인한 경우(세션 만료 뒤)도 같다.
     */
    @Test fun restrictedQuestionsOfAnotherAccountAreDropped() = runBlocking {
        val fake = FakeDc(listOf(Item("6", restricted = true)))
        val first = controllerFor(fake)
        val stored: String
        try {
            first.startPosting(minRecommend = -1)
            awaitFinished(first)
            stored = encodeRestrictedSnapshot(first.restrictedSnapshot.value)
        } finally { first.close() }
        val sentBefore = fake.deletes.size
        val other = object : CleanerPort by fake { override fun getUserId() = "someone-else" }
        // 다른 계정으로 로그인한 채 되살림
        DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate).also { it.setCleaner(other) }.let { c ->
            try {
                c.restoreRestricted(assertNotNull(decodeRestrictedSnapshot(stored)))
                assertTrue(c.restrictedPending.value.isEmpty())
                assertFalse(c.answerRestricted("g", true))
                assertFalse(c.startDeletion(listOf("g"), "posting", mapOf("g" to "갤"), deleteQuestionPosts = true,
                    recordGuestbookLog = false, restrictedPostNumbers = listOf("6")))
            } finally { c.close() }
        }
        // 같은 계정으로 되살린 뒤 다른 아이디로 다시 로그인
        controllerFor(fake).let { c ->
            try {
                c.restoreRestricted(assertNotNull(decodeRestrictedSnapshot(stored)))
                assertEquals(listOf("6"), c.restrictedPending.value.flatMap { it.postNumbers })
                c.setCleaner(other)
                assertTrue(c.restrictedPending.value.isEmpty())
                assertFalse(c.answerRestricted(RESTRICTED_ALL_GALLERIES, true))
            } finally { c.close() }
        }
        assertEquals(sentBefore, fake.deletes.size, "다른 계정으로 저장분을 지움: ${fake.deletes}")
    }

    @Test fun numbersOnlyJobsAreRecognizedByTheirProgressName() {
        val failed = DeleteRunResult("t", DeleteItemCounts(), DeleteFailures(postNumbers = listOf("1"), commentNumbers = listOf("2")))
        val retry = assertNotNull(failed.retryTask(""))
        assertTrue(isNumbersOnlyJob(retry.galleryMap.getValue(RETRY_FAILED_GALLERY)))
        assertTrue(isNumbersOnlyJob(retry.followUp!!.galleryMap.getValue(RETRY_FAILED_GALLERY)))
        assertTrue(isNumbersOnlyJob(RESTRICTED_JOB_NAME))
        assertFalse(isNumbersOnlyJob("프로그래밍"))
        assertFalse(isNumbersOnlyJob(""))
    }

    @Test fun keptPostsAreRememberedPerAccountAndSkipThePageFetch() = runBlocking {
        KeptPosts.storeFile = File(root, "kept_posts.tsv")
        val items = listOf(
            Item("1", details = PostDetails(10, 0, 0)),
            Item("101", comment = true, writer = "someone"),
            Item("102", comment = true, writer = "tester")
        )
        suspend fun run(fake: FakeDc, posting: Boolean, minRecommend: Int = 5) {
            val controller = controllerFor(fake)
            try {
                if (posting) controller.startPosting(minRecommend = minRecommend)
                else controller.startDeletion(listOf("g"), "comment", mapOf("g" to "갤"), recordGuestbookLog = false, myPostFilterEnabled = true)
                awaitFinished(controller)
                assertTrue(controller.isCompleted.value)
            } finally { controller.close() }
        }
        val first = FakeDc(items)
        run(first, posting = true)
        assertEquals(listOf("1"), first.detailFetches)

        // 같은 기준: 글을 열지 않고 남긴다. 파일에서 다시 읽어도 같다.
        KeptPosts.storeFile = null
        KeptPosts.forget("nobody", "posting") // 메모리를 비운다
        KeptPosts.storeFile = File(root, "kept_posts.tsv")
        val second = FakeDc(items)
        run(second, posting = true)
        assertEquals(emptyList(), second.detailFetches)
        assertTrue(second.deletes.isEmpty())

        // 기준을 올리면 다시 열어 본다(기억한 10이 20에 못 미친다). 지금 값이 20 미만이라 지운다.
        val raised = FakeDc(items)
        run(raised, posting = true, minRecommend = 20)
        assertEquals(listOf("1"), raised.detailFetches)
        assertEquals(listOf("1" to "posting"), raised.deletes)

        // 댓글: 남의 글에 단 댓글은 남기고 그 글을 기억한다. 내 글에 단 댓글은 지운다.
        val comments = FakeDc(items)
        run(comments, posting = false)
        assertEquals(listOf("101", "102"), comments.writerFetches)
        assertEquals(listOf("102" to "comment"), comments.deletes)
        val commentsAgain = FakeDc(items.filter { it.no != "102" })
        run(commentsAgain, posting = false)
        assertEquals(emptyList(), commentsAgain.writerFetches)

        // 초기화: 그 종류 기억만 지운다.
        KeptPosts.forget("tester", "comment")
        val afterReset = FakeDc(items.filter { it.no != "102" })
        run(afterReset, posting = false)
        assertEquals(listOf("101"), afterReset.writerFetches)
    }

    @Test fun memoryDecisionNeverDeletesAndOnlySkipsWhenAStoredValueMeetsTheThreshold() {
        val stored = KeptCounts(recommend = 10, comment = 3, view = -1)
        assertTrue(keptByMemory(stored, 5, -1, -1))
        assertTrue(keptByMemory(stored, 20, 3, -1), "댓글 수가 기준에 닿으면 남긴다")
        assertFalse(keptByMemory(stored, 20, -1, -1), "기준을 올리면 다시 확인")
        assertFalse(keptByMemory(stored, -1, -1, 0), "모르는 조회 수로는 남기지 않는다(다시 확인)")
        assertFalse(keptByMemory(null, 0, 0, 0))
        assertFalse(keptByMemory(stored, -1, -1, -1), "조건이 꺼졌으면 기억으로 넘기지 않는다")
        assertTrue(keepsForCounts(5, null, null, 5, -1, -1))
        assertFalse(keepsForCounts(null, null, null, 0, 0, 0))
    }

    @Test fun failureReasons() {
        assertEquals(FailReason.NETWORK, failReasonOf(DeleteResult.Failed))
        assertEquals(FailReason.NETWORK, failReasonOf(DeleteResult.Blocked))
        assertEquals(FailReason.CAPTCHA, failReasonOf(DeleteResult.Error("captcha required")))
        assertEquals(FailReason.REFUSED, failReasonOf(DeleteResult.Error("{\"result\":\"fail\"}")))
        assertEquals(FailReason.REFUSED, failReasonOf(DeleteResult.Excluded("삭제 응답이 비어 있음")))
        assertNull(failReasonOf(DeleteResult.Excluded("질문 말머리", restricted = true)), "삭제 제한 말머리는 조건으로 남김")
        assertNull(failReasonOf(DeleteResult.Success(emptyMap())))
    }

    // 정규식 "맞지 않는 것만 지우기": 맞지 않는 것만 지우고, 내용을 모르거나 쓸 수 없는 정규식이면 어느 쪽이든 남긴다.
    private fun regexItems(comment: Boolean) = listOf(
        Item("1", comment, text = if (comment) "ㅋㅋㅋ" else "공지 안내"),
        Item("2", comment, text = if (comment) "좋은 글이네요" else "일반 글"),
        Item("3", comment, text = "")
    )

    private suspend fun runRegex(comment: Boolean, regex: String, negate: Boolean, newest: Boolean): Pair<List<String>, DeleteItemCounts?> {
        val fake = FakeDc(regexItems(comment))
        val controller = controllerFor(fake)
        try {
            assertTrue(controller.startDeletion(
                listOf("g"), if (comment) "comment" else "posting", mapOf("g" to "갤"), recordGuestbookLog = false,
                deleteNewestFirst = newest,
                postContentFilterEnabled = !comment, postContentRegex = if (comment) "" else regex, postContentRegexNegate = !comment && negate,
                commentContentFilterEnabled = comment, commentRegexFilter = if (comment) regex else "", commentContentRegexNegate = comment && negate
            ))
            awaitFinished(controller)
            assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
            return fake.deletes.map { it.first }.sorted() to controller.runResult.value?.counts
        } finally { controller.close() }
    }

    @Test fun regexNegateDeletesOnlyNonMatchingAndKeepsUnknownText() = runBlocking {
        for (comment in listOf(false, true)) for (newest in listOf(false, true)) {
            val regex = if (comment) "^ㅋ+$" else "공지"
            val case = "comment=$comment newest=$newest"
            assertEquals(listOf("2") to DeleteItemCounts(deleted = 1, skipped = 2), runRegex(comment, regex, negate = true, newest), case)
            assertEquals(listOf("1") to DeleteItemCounts(deleted = 1, skipped = 2), runRegex(comment, regex, negate = false, newest), case)
            // 예전에 저장된 쓸 수 없는 정규식(되돌려 쓰기)은 뒤집어도 아무것도 지우지 않는다.
            assertEquals(emptyList<String>(), runRegex(comment, "(.)\\1", negate = true, newest).first, case)
        }
    }
}

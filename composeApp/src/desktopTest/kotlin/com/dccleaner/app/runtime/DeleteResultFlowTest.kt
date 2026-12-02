package com.dccleaner.app.runtime

import com.dccleaner.app.desktop.DesktopDeleteTaskStore
import com.dccleaner.app.model.CollectedPost
import com.dccleaner.app.model.DeleteFailures
import com.dccleaner.app.model.DeleteItemCounts
import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.model.DeleteRunResult
import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.DeleteTaskProgress
import com.dccleaner.app.model.PostDetails
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.model.RESTRICTED_JOB_NAME
import com.dccleaner.app.model.RETRY_FAILED_GALLERY
import com.dccleaner.app.model.isNumbersOnlyJob
import com.dccleaner.app.model.retryTask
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
        val details: PostDetails? = PostDetails(0, 0, 0), val writer: String? = "tester", val gone: Boolean = false,
        /** 목록에서 읽은 제목·댓글 내용. 빈 글자는 내용을 모르는 것. */
        val text: String = ""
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
            all[postNo]?.outcomes?.getOrNull(n - 1) ?: run {
                live.remove(postNo)
                DeleteResult.Success(emptyMap()) // 이미 없던 글도 성공
            }
        }

        override suspend fun getPageCount(gno: String, postType: String): Int { lists += "count:$postType"; return 1 }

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

        override suspend fun recordCleanerRunGuestbookLog(deletedPosts: Int, deletedComments: Int, onProgress: (String) -> Unit) = true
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
        override fun resetCaptchaState() = Unit
        override fun getPostList(): List<String> = queue.toList()
    }

    private val root: File = Files.createTempDirectory("dccleaner-result-flow").toFile()
    private val store = DesktopDeleteTaskStore(root)

    @AfterTest fun cleanUp() {
        KeptPosts.storeFile = null
        root.deleteRecursively()
    }

    private fun controllerFor(fake: FakeDc) =
        DccleanerTaskController(store, timing = DccleanerExecutionTiming.Immediate).also { it.setCleaner(fake) }

    private suspend fun awaitFinished(controller: DccleanerTaskController) = withTimeout(30_000) {
        delay(20)
        while (controller.isDeleting.value) delay(5)
    }

    private fun DccleanerTaskController.startPosting(newest: Boolean = false, minRecommend: Int = 5) = startDeletion(
        listOf("g"), "posting", mapOf("g" to "갤"), recordGuestbookLog = false, deleteNewestFirst = newest,
        recommendFilterEnabled = minRecommend >= 0, minRecommendToKeep = minRecommend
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
                    reasons = mapOf("posting:3" to "NETWORK", "posting:4" to "REFUSED")),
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
            controller.resumeDeletion(retry)
            awaitFinished(controller)
            assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
            assertEquals(listOf("3" to "posting", "4" to "posting"), fake.deletes.drop(deletesBefore))
            assertEquals(listsBefore, fake.lists.size, "다시 시도가 목록을 읽음: ${fake.lists}")
            val result = assertNotNull(controller.runResult.value)
            // 3은 이번엔 지웠고 4는 또 거절: 다시 못 지움으로 남아 한 번 더 시도할 수 있다.
            assertEquals(DeleteItemCounts(deleted = 1, skipped = 1, failed = 1), result.counts)
            assertEquals(listOf("4"), result.failures.postNumbers)
            assertTrue(store.getAll().isEmpty())
        } finally { controller.close() }
    }

    @Test fun retryOfBothPhasesKeepsEachTypeAndNeverFallsThroughToGalleryDelete() = runBlocking {
        val fake = FakeDc(listOf(
            Item("1"), Item("2", outcomes = listOf(network)),
            Item("c1", comment = true), Item("c2", comment = true, outcomes = listOf(network))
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
            controller.resumeDeletion(assertNotNull(first.retryTask("")))
            awaitFinished(controller)
            assertEquals(listOf("2" to "posting", "c2" to "comment"), fake.deletes.drop(deletesBefore))
            assertEquals(listsBefore, fake.lists.size)
            assertEquals(DeleteItemCounts(deleted = 2, skipped = 0, failed = 0), controller.runResult.value?.counts)
        } finally { controller.close() }

        // 예전 기록처럼 번호가 비어도 갤러리 자리 때문에 목록 삭제로 넘어가지 않는다.
        val emptyFake = FakeDc(listOf(Item("9")))
        val emptyController = controllerFor(emptyFake)
        try {
            emptyController.resumeDeletion(DeleteTaskProgress(loginId = "tester", deleteType = "posting",
                selectedGalleries = listOf(RETRY_FAILED_GALLERY), galleryMap = mapOf(RETRY_FAILED_GALLERY to "다시 시도")))
            awaitFinished(emptyController)
            assertTrue(emptyController.isCompleted.value)
            assertTrue(emptyFake.deletes.isEmpty() && emptyFake.lists.isEmpty(), "${emptyFake.deletes} ${emptyFake.lists}")
        } finally { emptyController.close() }
    }

    @Test fun resumingWithoutSolvingCaptchaAsksAgainInsteadOfDroppingThePost() = runBlocking {
        val captcha = DeleteResult.Error("captcha required")
        val fake = FakeDc(listOf(Item("1", outcomes = listOf(captcha, captcha)), Item("2")))
        val controller = controllerFor(fake)
        try {
            controller.startPosting(minRecommend = -1)
            withTimeout(10_000) { while (!controller.showCaptchaDialog.value) delay(5) }
            controller.resolveCaptcha() // 풀지 않고 재개
            withTimeout(10_000) { while (!controller.showCaptchaDialog.value) delay(5) }
            assertEquals(listOf("1", "1"), fake.deletes.map { it.first }, "캡챠 창을 다시 띄우기 전에 다음 글로 넘어감")
            controller.resolveCaptcha()
            awaitFinished(controller)
            assertTrue(controller.isCompleted.value)
            assertEquals(DeleteItemCounts(deleted = 2, skipped = 0, failed = 0), controller.runResult.value?.counts)
        } finally { controller.close() }
    }

    @Test fun resumeKeepsSplitCountsAndOldSkipsCountAsKept() = runBlocking {
        val fake = FakeDc(listOf(Item("7"), Item("8", outcomes = listOf(network))))
        val controller = controllerFor(fake)
        try {
            val checkpoint = DeleteTaskProgress(loginId = "tester", deleteType = "posting", selectedGalleries = listOf("done", "g"),
                galleryMap = mapOf("done" to "끝난 갤", "g" to "갤"), currentGalleryIndex = 1, completedGalleries = 1,
                totalDeleted = 5, totalSkipped = 3, failures = DeleteFailures(postNumbers = listOf("1"), network = 1))
            assertTrue(store.save(checkpoint))
            controller.resumeDeletion(store.getAll().single())
            awaitFinished(controller)
            // 이어 하기 전 5개는 이번 실행에서 지운 것이 아니다(남은 개수 계산에서 또 빼지 않는다).
            assertEquals(DeleteItemCounts(deleted = 6, skipped = 4, failed = 2, deletedThisRun = 1), controller.itemCounts.value)
            val result = assertNotNull(controller.runResult.value)
            assertEquals(listOf("1", "8"), result.failures.postNumbers)
            assertEquals(2, result.counts.kept)
        } finally { controller.close() }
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

    @Test fun aFailureLaterDeletedInTheSameTaskLeavesTheFailures() = runBlocking {
        for (newest in listOf(false, true)) {
            // 멈춘 뒤 목록을 다시 받는다: 8은 이번엔 지워지고 9는 또 못 지운다(이번엔 네트워크).
            val fake = FakeDc(listOf(Item("8"), Item("9", outcomes = listOf(network))))
            val controller = controllerFor(fake)
            try {
                store.getAll().forEach { store.remove(it.id) }
                assertTrue(store.save(DeleteTaskProgress(loginId = "tester", deleteType = "posting", selectedGalleries = listOf("g"),
                    galleryMap = mapOf("g" to "갤"), deleteNewestFirst = newest, totalDeleted = 2, totalSkipped = 2,
                    failures = DeleteFailures(postNumbers = listOf("8", "9"), network = 1, refused = 1,
                        reasons = mapOf("posting:8" to "NETWORK", "posting:9" to "REFUSED")))))
                controller.resumeDeletion(store.getAll().single())
                awaitFinished(controller)
                assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
                val result = assertNotNull(controller.runResult.value)
                assertEquals(DeleteFailures(postNumbers = listOf("9"), network = 1, reasons = mapOf("posting:9" to "NETWORK")), result.failures, "newest=$newest")
                assertEquals(DeleteItemCounts(deleted = 3, skipped = 1, failed = 1), result.counts, "newest=$newest")
                assertEquals(0, result.counts.kept)
                if (!newest) assertTrue(controller.deleteLog.value.any { "갤 글 삭제 완료 (삭제 1개 · 못 지움 1개)" in it }, "${controller.deleteLog.value}")
            } finally { controller.close() }
        }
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
            Item("c1", comment = true, writer = "someone"),
            Item("c2", comment = true, writer = "tester")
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
        assertEquals(listOf("c1", "c2"), comments.writerFetches)
        assertEquals(listOf("c2" to "comment"), comments.deletes)
        val commentsAgain = FakeDc(items.filter { it.no != "c2" })
        run(commentsAgain, posting = false)
        assertEquals(emptyList(), commentsAgain.writerFetches)

        // 초기화: 그 종류 기억만 지운다.
        KeptPosts.forget("tester", "comment")
        val afterReset = FakeDc(items.filter { it.no != "c2" })
        run(afterReset, posting = false)
        assertEquals(listOf("c1"), afterReset.writerFetches)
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

    @Test fun regexNegateSurvivesASavedTaskResume() = runBlocking {
        val fake = FakeDc(regexItems(comment = false))
        val controller = controllerFor(fake)
        try {
            val saved = DeleteTaskProgress(
                loginId = "tester", deleteType = "posting", selectedGalleries = listOf("g"), galleryMap = mapOf("g" to "갤"),
                recordGuestbookLog = false, postContentFilterEnabled = true, postContentRegex = "공지", postContentRegexNegate = true
            )
            store.save(saved)
            controller.resumeDeletion(assertNotNull(store.get(saved.id)).withStoredDefaults())
            awaitFinished(controller)
            assertTrue(controller.isCompleted.value, "${controller.deleteLog.value}")
            assertEquals(listOf("2"), fake.deletes.map { it.first })
        } finally { controller.close() }
    }
}

package com.dccleaner.app.runtime

import com.dccleaner.app.desktop.DesktopDeleteTaskStore
import com.dccleaner.app.model.CollectedPost
import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.DeleteTaskProgress
import com.dccleaner.app.model.DeleteTaskState
import com.dccleaner.app.model.PostDetails
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.network.CleanerPort
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 삭제 제한 말머리 글 실행 검증: 디시 요청(갤로그 목록·삭제·방명록)만 가짜로 두고 실제 엔진을 돌린다.
 * 가짜는 실제 Cleaner처럼 확인 값 없이 지운 삭제 제한 글을 Excluded(restricted = true)로 돌려준다.
 */
class RestrictedPostFlowTest {
    /** [comment]: 댓글 단계 목록에만 보이는 항목. [fails]: 확인 값을 넣어도 삭제가 실패하는 글. */
    private data class Post(
        val no: String, val gallery: String, val galleryName: String, val restricted: Boolean = false,
        val comment: Boolean = false, val fails: Boolean = false
    )
    private data class DeleteCall(val no: String, val limitOk: Boolean, val afterAnswer: Boolean)

    /** [cnoOf]: 게시판 갤러리 ID → 갤로그 목록 필터 번호. 비우면 갤러리 ID 그대로 쓴다. */
    private class FakeDc(posts: List<Post>, private val cnoOf: Map<String, String> = emptyMap()) : CleanerPort {
        private val live = posts.associateBy { it.no }.toMutableMap()
        private val all = posts.associateBy { it.no }
        private val queue = ArrayDeque<String>()
        private val urls = mutableMapOf<String, String>()
        val deletes = CopyOnWriteArrayList<DeleteCall>()
        val lists = CopyOnWriteArrayList<String>()
        @Volatile var answered = false
        val guestbook = CopyOnWriteArrayList<Pair<Int, Int>>()
        /** 처음 참이 되는 요청을 [release]까지 붙잡는다(갤러리가 끝나기 전에 답하려고). 인자는 요청 종류(삭제는 "delete:번호:확인값"). */
        @Volatile var holdWhen: ((String) -> Boolean)? = null
        val held = CountDownLatch(1)
        val release = CountDownLatch(1)

        @Synchronized fun remaining() = live.keys.sorted()
        @Synchronized fun confirmedGalleries() =
            deletes.filter { d -> !d.limitOk && live[d.no]?.restricted == true }.map { live.getValue(it.no).gallery }.toSet()

        /** 실제 요청처럼 붙잡힌 동안 취소돼도 응답을 받은 뒤에야 취소를 알아챈다. */
        private suspend fun request(kind: String) {
            val shouldHold = synchronized(this) { holdWhen?.takeIf { it(kind) }?.also { holdWhen = null } != null }
            if (shouldHold) { held.countDown(); release.await(20, TimeUnit.SECONDS) }
        }

        private fun urlOf(post: Post) = "https://gall.dcinside.com/board/view/?id=${post.gallery}&no=${post.no}0"

        override suspend fun deletePost(postNo: String, postType: String, solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
            request("delete:$postNo:$deleteQuestionPosts")
            val result = synchronized(this) {
                deletes += DeleteCall(postNo, deleteQuestionPosts, answered)
                val post = live[postNo]
                when {
                    post == null -> DeleteResult.Success(emptyMap()) // 이미 지운 글
                    post.fails && deleteQuestionPosts -> DeleteResult.Failed
                    post.restricted && !deleteQuestionPosts ->
                        DeleteResult.Excluded("'질문' 말머리의 글 삭제 시, 매니저에 의해 차단됩니다. 삭제하시겠습니까?", restricted = true)
                    else -> { live.remove(postNo); DeleteResult.Success(emptyMap()) }
                }
            }
            currentCoroutineContext().ensureActive()
            return result
        }

        override suspend fun getPageCount(gno: String, postType: String): Int { request("list"); return 1 }

        override suspend fun getPostList(gno: String, postType: String, page: Int, cachePostData: Boolean): PostListResult {
            request("list")
            lists += gno
            val shown = synchronized(this) {
                live.values.filter { it.comment == (postType == "comment") && (gno.isEmpty() || (cnoOf[it.gallery] ?: it.gallery) == gno) }
                    .sortedBy { it.no.toInt() }
            }
            if (cachePostData) shown.forEach { urls[it.no] = urlOf(it) }
            return PostListResult.Success(shown.map { it.no }, true, shown.size, shown.map { CollectedPost(it.no, urlOf(it)) })
        }

        override suspend fun recordCleanerRunGuestbookLog(deletedPosts: Int, deletedComments: Int, onProgress: (String) -> Unit): Boolean {
            request("guestbook")
            guestbook += deletedPosts to deletedComments
            return true
        }

        override fun getPostListSize() = queue.size
        override fun getFirstPost() = queue.firstOrNull()
        override fun removeFirstPost() { queue.removeFirstOrNull()?.let(urls::remove) }
        override fun clearPostData() { queue.clear(); urls.clear() }
        override fun exportCollectedPosts(postNumbers: List<String>) = postNumbers.map { CollectedPost(it, urls[it]) }
        override fun importCollectedPosts(posts: List<CollectedPost>) {
            clearPostData()
            posts.forEach { post -> queue.addLast(post.postNo); post.postUrl?.let { urls[post.postNo] = it } }
        }
        override fun getPostUrl(postNo: String) = urls[postNo]
        override fun getPostGalleryName(postNo: String) = all[postNo]?.galleryName?.takeIf { postNo in urls }
        override fun isPostDccon(postNo: String) = false
        override fun getPostText(postNo: String) = ""
        override fun getUserId() = "tester"
        override fun getPostAgeDays(postNo: String): Long? = null
        override fun has2CaptchaKey() = false
        override fun restore2CaptchaKey(key: String) = Unit
        override fun resetCaptchaState() = Unit
        override fun getPostList(): List<String> = queue.toList()
        override suspend fun getPostDetails(postUrl: String): PostDetails? = null
        override suspend fun getPostWriterUid(postUrl: String): String? = null
    }

    private val root: File = Files.createTempDirectory("dccleaner-restricted-flow").toFile()
    /** [failSave]면 작업 저장이 실패한다(저장 공간 문제). */
    private class FlakyStore(private val inner: DeleteTaskStorePort) : DeleteTaskStorePort by inner {
        @Volatile var failSave = false
        override fun save(task: DeleteTaskProgress) = !failSave && inner.save(task)
    }
    private val store = FlakyStore(DesktopDeleteTaskStore(root))

    @AfterTest fun cleanUp() { root.deleteRecursively() }

    private fun controllerFor(fake: FakeDc): DccleanerTaskController =
        DccleanerTaskController(store, timing = DccleanerExecutionTiming.Immediate).also { it.setCleaner(fake) }

    private suspend fun awaitFinished(controller: DccleanerTaskController) = withTimeout(60_000) {
        while (controller.isDeleting.value) delay(10)
    }

    private suspend fun awaitPending(controller: DccleanerTaskController, galleries: Int) = withTimeout(30_000) {
        while (controller.restrictedPending.value.size < galleries) delay(5)
    }

    private fun DccleanerTaskController.startPosting(gno: String, name: String, deleteQuestionPosts: Boolean = false) =
        startDeletion(listOf(gno), "posting", mapOf(gno to name), recordGuestbookLog = false, deleteQuestionPosts = deleteQuestionPosts)

    private fun assertFinishedCleanly(controller: DccleanerTaskController) {
        assertTrue(controller.isCompleted.value, "완료 아님: ${controller.errorMessage.value} / ${controller.deleteLog.value.takeLast(5)}")
    }

    // 한 갤러리(갤로그 cno 7 = 게시판 id programming) 글 5개 중 2·4번이 삭제 제한.
    private fun fiveInOneGallery() = FakeDc(
        listOf("1", "2", "3", "4", "5").map { Post(it, "programming", "프로그래밍", restricted = it == "2" || it == "4") },
        mapOf("programming" to "7")
    )

    /** 1. 옵션 꺼짐: 일반 글 3개는 지우고 제한 글 2개는 건너뛰어 대기 목록에 오른다. 작업은 멈추지 않는다. */
    @Test fun skipsRestrictedPostsAndAsksPerGallery() = runBlocking {
        val fake = fiveInOneGallery()
        val controller = controllerFor(fake)
        try {
            controller.startPosting("7", "갤로그에서 고른 이름")
            awaitFinished(controller)
            assertFinishedCleanly(controller)
            assertEquals(listOf("2", "4"), fake.remaining())
            assertEquals(listOf(RestrictedGallery("programming", "프로그래밍", listOf("2", "4"))),
                controller.restrictedPending.value.map { it.copy(postNumbers = it.postNumbers.sorted()) })
            assertTrue(fake.deletes.none { it.limitOk }, "옵션이 꺼졌는데 확인 값을 넣음: ${fake.deletes}")
        } finally { controller.close() }
    }

    /** 2. 갤러리가 끝나기 전 "삭제" 답: 이후 요청에 확인 값, 저장분도 지워 5개 모두 삭제. */
    @Test fun deleteAnswerDuringGalleryDeletesEverything() = runBlocking {
        val fake = fiveInOneGallery()
        fake.holdWhen = { _ -> fake.confirmedGalleries().isNotEmpty() }
        val controller = controllerFor(fake)
        try {
            controller.startPosting("7", "프로그래밍")
            assertTrue(fake.held.await(30, TimeUnit.SECONDS), "제한 글을 만나지 못함")
            awaitPending(controller, 1)
            controller.answerRestricted("programming", true)
            assertEquals(emptyList(), controller.restrictedPending.value, "답한 갤러리는 대기 목록에서 빠져야 함")
            fake.answered = true
            fake.release.countDown()
            awaitFinished(controller)
            assertFinishedCleanly(controller)
            assertEquals(emptyList(), fake.remaining(), "요청: ${fake.deletes}")
            assertEquals(emptyList(), controller.restrictedPending.value)
            // 답 전에 이미 나가 붙잡혀 있던 요청은 확인 값이 없을 수 있다. 제한 글마다 마지막 요청(실제로 지운 요청)에는 들어가야 한다.
            val lastRestricted = listOf("2", "4").map { no -> fake.deletes.last { it.no == no } }
            assertTrue(lastRestricted.all { it.limitOk && it.afterAnswer }, "답 뒤 제한 글 요청: ${fake.deletes}")
        } finally { fake.release.countDown(); controller.close() }
    }

    /** 3. "건너뛰기" 답: 제한 글은 남고, 대기 목록은 비고, 같은 갤러리 제한 글을 또 만나도 다시 오르지 않는다. */
    @Test fun skipAnswerKeepsPostsAndDoesNotAskAgain() = runBlocking {
        val fake = fiveInOneGallery()
        fake.holdWhen = { _ -> fake.confirmedGalleries().isNotEmpty() }
        val controller = controllerFor(fake)
        try {
            controller.startPosting("7", "프로그래밍")
            assertTrue(fake.held.await(30, TimeUnit.SECONDS))
            awaitPending(controller, 1)
            controller.answerRestricted("programming", false)
            fake.answered = true
            fake.release.countDown()
            awaitFinished(controller)
            assertFinishedCleanly(controller)
            assertEquals(listOf("2", "4"), fake.remaining())
            assertEquals(emptyList(), controller.restrictedPending.value)
            assertTrue(fake.deletes.none { it.limitOk }, "건너뛰기인데 확인 값을 넣음: ${fake.deletes}")
            // 두 제한 글 모두 실제로 만났다(두 번째는 답 뒤라 다시 묻지 않았다).
            assertEquals(setOf("2", "4"), fake.deletes.map { it.no }.filter { it == "2" || it == "4" }.toSet())
        } finally { fake.release.countDown(); controller.close() }
    }

    /** 4. 답 없이 끝남 → 대기 목록 남음 → 저장분만 지우는 새 작업(데스크톱 화면과 같은 순서). */
    @Test fun leftoverPendingIsDeletedByRestrictedOnlyJob() = runBlocking {
        val fake = fiveInOneGallery()
        val controller = controllerFor(fake)
        try {
            controller.startPosting("7", "프로그래밍")
            awaitFinished(controller)
            assertFinishedCleanly(controller)
            val targets = controller.restrictedPending.value
            assertEquals(setOf("2", "4"), targets.flatMap { it.postNumbers }.toSet())
            val before = fake.deletes.size
            val listsBefore = fake.lists.size
            controller.answerRestricted("programming", true)
            controller.startDeletion(
                selectedGalleries = targets.map { it.key }, deleteType = "posting",
                galleryMap = targets.associate { it.key to it.name }, recordGuestbookLog = false,
                deleteQuestionPosts = true, restrictedPostNumbers = targets.flatMap { it.postNumbers }
            )
            assertEquals(emptyList(), controller.restrictedPending.value)
            awaitFinished(controller)
            assertFinishedCleanly(controller)
            val second = fake.deletes.drop(before)
            assertEquals(setOf("2", "4"), second.map { it.no }.toSet(), "다른 글 요청: $second")
            assertTrue(second.all { it.limitOk }, "확인 값 없이 보냄: $second")
            assertEquals(listsBefore, fake.lists.size, "저장분 작업이 목록을 다시 봄")
            assertEquals(emptyList(), fake.remaining())
        } finally { controller.close() }
    }

    /** 5. 옵션 켬: 대기 목록이 생기지 않고 처음부터 확인 값을 넣는다. */
    @Test fun optionOnDeletesUpfront() = runBlocking {
        val fake = fiveInOneGallery()
        val controller = controllerFor(fake)
        try {
            controller.startPosting("7", "프로그래밍", deleteQuestionPosts = true)
            awaitFinished(controller)
            assertFinishedCleanly(controller)
            assertEquals(emptyList(), fake.remaining())
            assertEquals(emptyList(), controller.restrictedPending.value)
            assertTrue(fake.deletes.all { it.limitOk }, "확인 값 없이 보낸 요청: ${fake.deletes}")
            assertEquals(5, fake.deletes.size, "제한 글도 한 번에 지워져야 함: ${fake.deletes}")
        } finally { controller.close() }
    }

    /** 6. "전체" 목록에 두 갤러리가 섞임 → 갤러리별로 오르고(이름은 .gall_name), "*" 답이면 둘 다 적용. */
    @Test fun allGalleriesListSplitsPerGalleryAndStarAppliesToBoth() = runBlocking {
        val fake = FakeDc(listOf(
            Post("1", "aaa", "에이갤", restricted = true),
            Post("2", "bbb", "비갤", restricted = true),
            Post("3", "aaa", "에이갤"),
            Post("4", "bbb", "비갤"),
            Post("5", "aaa", "에이갤", restricted = true),
            Post("6", "bbb", "비갤", restricted = true),
            Post("7", "aaa", "에이갤")
        ))
        fake.holdWhen = { _ -> fake.confirmedGalleries().size >= 2 }
        val controller = controllerFor(fake)
        try {
            controller.startPosting("", "전체")
            assertTrue(fake.held.await(30, TimeUnit.SECONDS))
            awaitPending(controller, 2)
            assertEquals(mapOf("aaa" to "에이갤", "bbb" to "비갤"),
                controller.restrictedPending.value.associate { it.key to it.name })
            controller.answerRestricted(RESTRICTED_ALL_GALLERIES, true)
            assertEquals(emptyList(), controller.restrictedPending.value)
            fake.answered = true
            fake.release.countDown()
            awaitFinished(controller)
            assertFinishedCleanly(controller)
            assertEquals(emptyList(), fake.remaining(), "요청: ${fake.deletes}")
            // 답 전에 나가 붙잡혀 있던 요청은 빼고, 제한 글마다 마지막 요청(실제로 지운 요청)에 확인 값이 있어야 한다.
            assertTrue(listOf("1", "2", "5", "6").map { no -> fake.deletes.last { it.no == no } }.all { it.limitOk },
                "답 뒤 제한 글 요청: ${fake.deletes}")
        } finally { fake.release.countDown(); controller.close() }
    }

    /**
     * 8. 마지막 갤러리 처리가 끝난 뒤(방명록 기록 중 등) 아직 작업 중일 때 "삭제" 답.
     * 데스크톱 화면 순서 그대로: 답을 넘기고, 작업 중이라 저장분 작업은 시작하지 않는다.
     * 기대: 저장분이 지워지거나, 적어도 대기 목록에 남아 다시 답할 수 있어야 한다.
     */
    @Test fun deleteAnswerWhileJobIsClosingIsNotLost() = runBlocking {
        val fake = fiveInOneGallery()
        // 방명록 기록 첫 요청(갤로그 목록·삭제가 아닌 요청)을 붙잡는다. 이때 갤러리 처리는 모두 끝났다.
        fake.holdWhen = { kind -> kind == "guestbook" }
        val controller = controllerFor(fake)
        try {
            controller.startDeletion(listOf("7"), "posting", mapOf("7" to "프로그래밍"), recordGuestbookLog = true)
            assertTrue(fake.held.await(30, TimeUnit.SECONDS), "방명록 요청이 오지 않음")
            val targets = controller.restrictedPending.value
            assertEquals(setOf("2", "4"), targets.flatMap { it.postNumbers }.toSet())
            assertTrue(controller.isDeleting.value)
            controller.answerRestricted("programming", true)
            if (!controller.isDeleting.value) error("작업 중이어야 함")
            fake.release.countDown()
            awaitFinished(controller)
            assertTrue(controller.isCompleted.value)
            assertTrue(fake.remaining().isEmpty() || controller.restrictedPending.value.isNotEmpty(),
                "삭제로 답한 저장분이 지워지지도, 대기 목록에 남지도 않음 - 남은 글 ${fake.remaining()}, " +
                    "대기 ${controller.restrictedPending.value}")
        } finally { fake.release.countDown(); controller.close() }
    }

    /** 7. 저장분 작업이 중단됐다가 재개하면 남은 번호부터 이어 지운다. */
    @Test fun restrictedOnlyJobResumesFromRemainingNumbers() = runBlocking {
        val fake = FakeDc(listOf("1", "2", "3").map { Post(it, "programming", "프로그래밍", restricted = true) })
        // 두 번째 삭제 요청을 붙잡고 그사이 중단한다.
        fake.holdWhen = { _ -> fake.deletes.size >= 1 }
        val controller = controllerFor(fake)
        try {
            controller.startDeletion(listOf("programming"), "posting", mapOf("programming" to "프로그래밍"),
                recordGuestbookLog = false, deleteQuestionPosts = true, restrictedPostNumbers = listOf("1", "2", "3"))
            val taskId = checkNotNull(controller.getCurrentTaskId())
            assertTrue(fake.held.await(30, TimeUnit.SECONDS))
            controller.interruptDeletion(notify = false)
            // 2번 요청이 붙잡혀 있는 동안 저장분을 읽는다. 풀어 준 뒤 읽으면 2번 응답이 먼저 저장될 수도 있어 결과가 갈린다.
            val saved = checkNotNull(store.get(taskId))
            assertEquals(DeleteTaskState.INTERRUPTED, saved.state)
            assertEquals(listOf("2", "3"), saved.restrictedPostNumbers)
            fake.release.countDown()
            // 재개는 앞 작업이 2번 응답을 받고 멈춘 뒤에 시작한다. 앞 작업의 요청은 1·2번 두 개.
            controller.resumeDeletion(saved)
            awaitFinished(controller)
            assertFinishedCleanly(controller)
            val resumed = fake.deletes.drop(2)
            assertEquals(listOf("2", "3"), resumed.map { it.no }, "재개 요청: $resumed")
            assertTrue(resumed.all { it.limitOk })
            assertEquals(emptyList(), fake.remaining())
        } finally { fake.release.countDown(); controller.close() }
    }

    /**
     * 9. 글→댓글 순서에서 댓글 단계 중 "삭제" 답 → 댓글 단계를 멈췄다 재개해도 답이 남아 지우고,
     * 그 글은 댓글 수가 아니라 글 수로 센다.
     */
    @Test fun answerDuringCommentPhaseSurvivesResumeAndCountsAsPosts() = runBlocking {
        val fake = FakeDc(
            listOf("1", "2", "3", "4", "5").map { Post(it, "programming", "프로그래밍", restricted = it == "2" || it == "4") } +
                listOf("11", "12").map { Post(it, "programming", "프로그래밍", comment = true) },
            mapOf("programming" to "7")
        )
        fake.holdWhen = { kind -> kind == "delete:11:false" }
        val controller = controllerFor(fake)
        try {
            controller.startDeletion(listOf("7"), "posting", mapOf("7" to "프로그래밍"), recordGuestbookLog = true,
                followUp = DeletePhase("comment", listOf("7"), mapOf("7" to "프로그래밍"), false, false, -1))
            assertTrue(fake.held.await(30, TimeUnit.SECONDS), "댓글 단계로 넘어가지 않음")
            val commentTaskId = checkNotNull(controller.getCurrentTaskId())
            controller.answerRestricted("programming", true)
            controller.interruptDeletion(notify = false)
            fake.release.countDown()
            awaitFinished(controller)
            controller.resumeDeletion(checkNotNull(store.get(commentTaskId)))
            awaitFinished(controller)
            assertFinishedCleanly(controller)
            assertEquals(emptyList(), fake.remaining(), "요청: ${fake.deletes}")
            assertEquals(listOf(5 to 2), fake.guestbook.toList())
        } finally { fake.release.countDown(); controller.close() }
    }

    /** 10. 갤러리 끝 재시도가 중단되면 꺼낸 번호를 되돌려 재개 때 다시 지운다. */
    @Test fun interruptedRetryPutsNumbersBack() = runBlocking {
        val fake = fiveInOneGallery()
        val controller = controllerFor(fake)
        fake.holdWhen = { kind ->
            if (kind == "delete:3:false") controller.answerRestricted("programming", true)
            kind == "delete:2:true"
        }
        try {
            controller.startPosting("7", "프로그래밍")
            val taskId = checkNotNull(controller.getCurrentTaskId())
            assertTrue(fake.held.await(30, TimeUnit.SECONDS), "재시도에 들어가지 않음")
            controller.interruptDeletion(notify = false)
            fake.release.countDown()
            awaitFinished(controller)
            val before = fake.deletes.size
            controller.resumeDeletion(checkNotNull(store.get(taskId)))
            awaitFinished(controller)
            assertFinishedCleanly(controller)
            assertTrue(fake.deletes.drop(before).any { it.no == "2" && it.limitOk }, "재개가 2번을 다시 지우지 않음: ${fake.deletes}")
        } finally { fake.release.countDown(); controller.close() }
    }

    /** 11. 앞 갤러리 저장분은 지금 갤러리 제외 수에서 빼지 않고, 마무리 직전 재시도도 합계·방명록에 넣는다. */
    @Test fun retryCountsGoToTheRightGalleryAndTotals() = runBlocking {
        val fake = FakeDc(listOf(
            Post("1", "aaa", "에이갤", restricted = true), Post("3", "aaa", "에이갤"),
            Post("2", "bbb", "비갤", restricted = true), Post("4", "bbb", "비갤")
        ))
        val controller = controllerFor(fake)
        fake.holdWhen = { kind ->
            if (kind == "delete:4:false") controller.answerRestricted("aaa", true)
            if (kind == "delete:1:true") controller.answerRestricted("bbb", true)
            false
        }
        try {
            controller.startDeletion(listOf("aaa", "bbb"), "posting", mapOf("aaa" to "에이갤", "bbb" to "비갤"), recordGuestbookLog = true)
            awaitFinished(controller)
            assertFinishedCleanly(controller)
            assertEquals(emptyList(), fake.remaining(), "요청: ${fake.deletes}")
            assertTrue(controller.deleteLog.value.any { "비갤 글 삭제 완료 (삭제 1개 · 남김 1개)" in it },
                "비갤 완료 로그: ${controller.deleteLog.value}")
            assertEquals(listOf(4 to 0), fake.guestbook.toList())
        } finally { controller.close() }
    }

    /** 12. 저장분 작업에서 못 지운 글은 대기 목록으로 돌아가 다시 묻는다. */
    @Test fun restrictedOnlyJobFailuresAreAskedAgain() = runBlocking {
        val fake = FakeDc(
            listOf("1", "2", "3", "4", "5").map { Post(it, "programming", "프로그래밍", restricted = it == "2" || it == "4", fails = it == "4") },
            mapOf("programming" to "7")
        )
        val controller = controllerFor(fake)
        try {
            controller.startPosting("7", "프로그래밍")
            awaitFinished(controller)
            val targets = controller.restrictedPending.value
            controller.answerRestricted("programming", true)
            controller.startDeletion(targets.map { it.key }, "posting", targets.associate { it.key to it.name },
                recordGuestbookLog = false, deleteQuestionPosts = true, restrictedPostNumbers = targets.flatMap { it.postNumbers })
            awaitFinished(controller)
            assertFinishedCleanly(controller)
            assertEquals(listOf("4"), fake.remaining())
            assertEquals(listOf(RestrictedGallery("programming", "프로그래밍", listOf("4"))), controller.restrictedPending.value)
        } finally { controller.close() }
    }

    /** 13. 저장분 작업을 저장하지 못해 시작하지 않으면 번호와 질문이 그대로 남는다. */
    @Test fun failedRestrictedStartKeepsQuestion() = runBlocking {
        val fake = fiveInOneGallery()
        val controller = controllerFor(fake)
        try {
            controller.startPosting("7", "프로그래밍")
            awaitFinished(controller)
            val targets = controller.restrictedPending.value
            store.failSave = true
            controller.answerRestricted("programming", true)
            val started = controller.startDeletion(targets.map { it.key }, "posting", targets.associate { it.key to it.name },
                recordGuestbookLog = false, deleteQuestionPosts = true, restrictedPostNumbers = targets.flatMap { it.postNumbers })
            assertEquals(false, started)
            assertEquals(listOf(RestrictedGallery("programming", "프로그래밍", listOf("2", "4"))),
                controller.restrictedPending.value.map { it.copy(postNumbers = it.postNumbers.sorted()) })
        } finally { controller.close() }
    }
}

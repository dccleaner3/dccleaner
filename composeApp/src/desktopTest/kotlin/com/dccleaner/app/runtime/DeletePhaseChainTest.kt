package com.dccleaner.app.runtime

import com.dccleaner.app.model.*
import com.dccleaner.app.network.CleanerPort
import kotlinx.coroutines.*
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

/** 댓글 → 글처럼 두 단계를 한 번에 이어서 지우는 흐름. */
class DeletePhaseChainTest {
    /** 갤러리·종류별 항목을 따로 가진 가짜 클리너. c2는 하루 지난 댓글이라 날짜 필터(5일)에 걸린다. */
    private class Fake {
        val items = mapOf(
            ("cg" to "comment") to listOf("11", "12", "13"),
            ("pg" to "posting") to listOf("21", "22", "23")
        )
        val ages = mapOf("11" to 10L, "12" to 1L, "13" to 10L, "21" to 1L, "22" to 1L, "23" to 1L)
        val all = items.values.flatten().map { CollectedPost(it) }
        val queue = ArrayDeque<String>()
        val deleted = CopyOnWriteArrayList<Pair<String, String>>()
        val listRequests = CopyOnWriteArrayList<Pair<String, String>>()
        val guestbook = CopyOnWriteArrayList<Pair<Int, Int>>()
        val cleaner = Proxy.newProxyInstance(CleanerPort::class.java.classLoader,
            arrayOf(CleanerPort::class.java)) { _, method, args ->
            when (method.name) {
                "getUserId" -> "test-user"
                "has2CaptchaKey" -> false
                "restore2CaptchaKey" -> Unit
                "getPageCount" -> 1
                "getPostAgeDays" -> ages[args[0] as String]
                "getPostUrl" -> null
                // 엔진은 readPostList(인터페이스 기본 구현, 프록시는 기본 구현을 부르지 않는다)로 읽는다.
                "getPostList", "readPostList" -> if (args.isNullOrEmpty()) queue.toList() else {
                    val gno = args[0] as String
                    val type = args[1] as String
                    // 시작 기준(전체 목록 1쪽)을 읽는 요청은 갤러리 목록 요청으로 세지 않는다.
                    if (gno.isNotEmpty()) listRequests.add(gno to type)
                    val done = deleted.map { it.first }
                    val posts = if ((args[2] as Int) > 1) emptyList()
                    else (if (gno.isEmpty()) items.filterKeys { it.second == type }.values.flatten() else items[gno to type].orEmpty()).filterNot { it in done }
                    PostListResult.Success(posts, true, posts.size, posts.map(::CollectedPost))
                        .let { if (method.name == "readPostList") com.dccleaner.app.network.GallogListRead(it) else it }
                }
                "exportCollectedPosts" -> all.filter { it.postNo in (args[0] as List<*>) }
                "importCollectedPosts" -> {
                    queue.clear()
                    @Suppress("UNCHECKED_CAST")
                    queue.addAll((args[0] as List<CollectedPost>).map { it.postNo })
                    Unit
                }
                "clearPostData" -> { queue.clear(); Unit }
                "getPostListSize" -> queue.size
                "getFirstPost" -> queue.firstOrNull()
                "removeFirstPost" -> { queue.removeFirst(); Unit }
                "deletePost" -> {
                    deleted.add(args[0] as String to args[1] as String)
                    DeleteResult.Success(emptyMap())
                }
                "recordCleanerRunGuestbookLog" -> { guestbook.add(args[0] as Int to args[1] as Int); true }
                else -> error("Unexpected call: ${method.name}")
            }
        } as CleanerPort
    }

    private val notifications = CopyOnWriteArrayList<Pair<String, String>>()
    private val notifier = object : RuntimeNotifier {
        override fun notify(title: String, message: String) { notifications.add(title to message) }
    }

    private val postPhase = DeletePhase(
        deleteType = "posting", selectedGalleries = listOf("pg"), galleryMap = mapOf("pg" to "PostGallery"),
        dateFilterEnabled = false, deleteNewestFirst = true, minPostAgeDaysToDelete = -1
    )

    private fun DccleanerExecutionEngine.startCommentsThenPosts() = startDeletion(
        selectedGalleries = listOf("cg"), deleteType = "comment", galleryMap = mapOf("cg" to "CommentGallery"),
        dateFilterEnabled = true, minPostAgeDaysToDelete = 5, deleteQuestionPosts = true,
        followUp = postPhase
    )

    @Test fun commentsThenPostsRunBothWithTheirOwnOptions() = runBlocking {
        withEngine(Fake()) { engine, fake ->
            var stateAtPhaseTwo: Pair<Boolean, Boolean>? = null
            val questionFlags = CopyOnWriteArrayList<Pair<String, Boolean>>()
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    if (postType == "posting") {
                        stateAtPhaseTwo = stateAtPhaseTwo ?: (engine.isDeleting.value to engine.isCompleted.value)
                    }
                    questionFlags.add(postType to deleteQuestionPosts)
                    return fake.cleaner.deletePost(postNo, postType, solveCaptcha, deleteQuestionPosts)
                }
            })
            engine.startCommentsThenPosts()
            awaitIdle(engine)

            assertEquals(true to false, stateAtPhaseTwo)
            // 질문 글 옵션은 글 단계에만 적용된다.
            assertEquals(setOf("comment" to false, "posting" to true), questionFlags.toSet())
            assertTrue(engine.isCompleted.value)
            assertEquals(setOf("cg" to "comment", "pg" to "posting"), fake.listRequests.toSet())
            // 댓글은 날짜 필터로 c2를 남기고, 글은 날짜 필터 없이 최근부터 모두 지운다.
            assertEquals(listOf("11", "13"), fake.deleted.filter { it.second == "comment" }.map { it.first })
            assertEquals(setOf("21", "22", "23"), fake.deleted.filter { it.second == "posting" }.map { it.first }.toSet())
            assertEquals(listOf(3 to 2), fake.guestbook)
            val completed = notifications.filter { it.first == DELETE_DONE_TITLE }
            assertEquals(1, completed.size)
            assertTrue("댓글 2개 · 글 3개" in completed.single().second, completed.single().second)
            assertTrue(engine.deleteLog.value.any { "댓글 삭제를 마쳤어요 (2개) · 이어서 게시글 삭제를 시작해요" in it })
        }
    }

    /** 첫 단계에서 멈추면(앱 종료 등) 다음 단계를 시작하지 않는다. 다시 시작하면 같은 설정으로 처음부터 남은 것을 지운다. */
    @Test fun interruptionInFirstPhaseDoesNotStartTheSecondPhase() = runBlocking {
        withEngine(Fake()) { engine, fake ->
            val entered = CompletableDeferred<Unit>()
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    entered.complete(Unit)
                    awaitCancellation()
                }
            })
            engine.startCommentsThenPosts()
            withTimeout(5_000) { entered.await() }
            engine.pauseDeletion(DeleteTaskState.INTERRUPTED, "앱 종료", notify = false)
            awaitIdle(engine)
            delay(50)
            assertFalse(engine.isCompleted.value)
            assertTrue(fake.listRequests.none { it.second == "posting" })
            assertTrue(fake.guestbook.isEmpty())

            engine.setCleaner(fake.cleaner)
            engine.startCommentsThenPosts()
            withTimeout(5_000) { while (!engine.isCompleted.value) delay(5) }
            awaitIdle(engine)
            assertEquals(listOf("11", "13"), fake.deleted.filter { it.second == "comment" }.map { it.first })
            assertEquals(setOf("21", "22", "23"), fake.deleted.filter { it.second == "posting" }.map { it.first }.toSet())
            assertEquals(listOf(3 to 2), fake.guestbook)
        }
    }

    @Test fun userStopInFirstPhaseCancelsWholeChain() = runBlocking {
        withEngine(Fake()) { engine, fake ->
            val entered = CompletableDeferred<Unit>()
            val cancelled = CompletableDeferred<Unit>()
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    entered.complete(Unit)
                    try { awaitCancellation() } finally { cancelled.complete(Unit) }
                }
            })
            engine.startCommentsThenPosts()
            withTimeout(5_000) { entered.await() }
            engine.stopDeletion()
            withTimeout(5_000) { cancelled.await() }
            delay(50)

            assertFalse(engine.isCompleted.value)
            assertFalse(engine.isDeleting.value)
            assertTrue(fake.listRequests.none { it.second == "posting" })
            assertTrue(fake.guestbook.isEmpty())
        }
    }

    // 다음 단계로 넘어가는 순간 들어온 중단이 삭제 중 표시를 켠 채로 두거나 끝난 것으로 보이면 안 된다.
    @Test fun stopAtPhaseSwitchDiscardsWholeChain() = runBlocking {
        val stopper = java.util.concurrent.atomic.AtomicReference<Thread?>()
        val stopped = java.util.concurrent.CountDownLatch(1)
        withEngine(Fake()) { engine, fake ->
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun readPostList(gno: String, postType: String, page: Int) =
                    com.dccleaner.app.network.GallogListRead(getPostList(gno, postType, page, true))
                override suspend fun getPostList(gno: String, postType: String, page: Int, cachePostData: Boolean): PostListResult {
                    if (gno.isNotEmpty() && postType == "posting" && stopper.compareAndSet(null, Thread { engine.stopDeletion(); stopped.countDown() })) {
                        stopper.get()!!.start()
                        // 중단이 실제로 들어가게 기다린다(시간을 정해 두면 느린 기계에서 중단이 늦어 그냥 끝나 버린다).
                        withContext(NonCancellable) { stopped.await(5, java.util.concurrent.TimeUnit.SECONDS) }
                    }
                    return fake.cleaner.getPostList(gno, postType, page, cachePostData)
                }
            })
            engine.startCommentsThenPosts()
            withTimeout(5_000) { while (stopper.get() == null) delay(5) }
            stopper.get()!!.join(5_000)
            withTimeout(5_000) { while (engine.isDeleting.value) delay(10) }
            delay(300)
            awaitIdle(engine)

            assertFalse(engine.isDeleting.value)
            assertFalse(engine.isCompleted.value)
            assertTrue(fake.deleted.none { it.second == "posting" })
            assertTrue(fake.guestbook.isEmpty())
        }
    }

    @Test fun dateDirectionPicksOldOrRecentItems() = runBlocking {
        for ((recentOnly, expected) in listOf(false to listOf("11", "13"), true to listOf("12"))) {
            withEngine(Fake()) { engine, fake ->
                engine.startDeletion(
                    selectedGalleries = listOf("cg"), deleteType = "comment", galleryMap = mapOf("cg" to "CommentGallery"),
                    dateFilterEnabled = true, minPostAgeDaysToDelete = 5, dateRecentOnly = recentOnly
                )
                awaitIdle(engine)
                assertEquals(expected, fake.deleted.map { it.first }, "recentOnly=$recentOnly")
            }
        }
    }

    @Test fun dateConditionBoundaries() {
        assertTrue(matchesDateCondition(5, 5, recentOnly = false))
        assertFalse(matchesDateCondition(5, 5, recentOnly = true))
        assertTrue(matchesDateCondition(0, 1, recentOnly = true))
        assertFalse(matchesDateCondition(null, 5, recentOnly = false))
        assertFalse(matchesDateCondition(null, 5, recentOnly = true))
    }

    // "최근 N일 안" 방향은 다음 단계(최근부터 삭제 경로)에서도 그대로여야 한다.
    @Test fun recentOnlyDirectionHoldsInBothPhases() = runBlocking {
        withEngine(Fake()) { engine, fake ->
            engine.startDeletion(
                selectedGalleries = listOf("cg"), deleteType = "comment", galleryMap = mapOf("cg" to "CommentGallery"),
                dateFilterEnabled = true, minPostAgeDaysToDelete = 5, dateRecentOnly = true,
                followUp = postPhase.copy(dateFilterEnabled = true, minPostAgeDaysToDelete = 5, dateRecentOnly = true)
            )
            withTimeout(5_000) { while (!engine.isCompleted.value) delay(5) }
            awaitIdle(engine)
            assertEquals(listOf("12"), fake.deleted.filter { it.second == "comment" }.map { it.first })
            assertEquals(setOf("21", "22", "23"), fake.deleted.filter { it.second == "posting" }.map { it.first }.toSet())
        }
    }

    /** 댓글을 먼저 지워 글의 댓글 수가 10 → 8로 줄면 "댓글 10개 이상이면 남기기"에 안 걸려 지운다(노린 동작, 12-23). */
    @Test fun deletingOwnCommentsFirstLowersTheCountUsedToKeepPosts() = runBlocking {
        withEngine(Fake()) { engine, fake ->
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override fun getPostUrl(postNo: String) = if (postNo.startsWith("1")) "https://gall.dcinside.com/board/view/?id=pg&no=1&fcno=$postNo#c"
                    else "https://gall.dcinside.com/board/view/?id=pg&no=${postNo.toInt() - 20}"
                override suspend fun getPostDetails(postUrl: String) = PostDetails(0,
                    when { postUrl.endsWith("no=1") -> 10 - fake.deleted.count { it.second == "comment" }; postUrl.endsWith("no=2") -> 9; else -> 10 }, 0)
            })
            engine.startDeletion(
                selectedGalleries = listOf("cg"), deleteType = "comment", galleryMap = mapOf("cg" to "CommentGallery"),
                dateFilterEnabled = true, minPostAgeDaysToDelete = 5, commentFilterEnabled = true, minCommentToKeep = 10,
                followUp = postPhase
            )
            withTimeout(5_000) { while (!engine.isCompleted.value) delay(5) }
            awaitIdle(engine)
            assertEquals(2, fake.deleted.count { it.second == "comment" })
            assertEquals(setOf("21", "22"), fake.deleted.filter { it.second == "posting" }.map { it.first }.toSet())
        }
    }

    private suspend fun awaitIdle(engine: DccleanerExecutionEngine) {
        withTimeout(5_000) { while (engine.isDeleting.value) delay(5) }
    }

    private suspend fun withEngine(fake: Fake, verify: suspend (DccleanerExecutionEngine, Fake) -> Unit) {
        val engine = DccleanerExecutionEngine(notifier = notifier, timing = DccleanerExecutionTiming.Immediate)
        try {
            engine.setCleaner(fake.cleaner)
            verify(engine, fake)
        } finally {
            engine.close()
        }
    }
}

package com.dccleaner.app.runtime

import com.dccleaner.app.desktop.DesktopDeleteTaskStore
import com.dccleaner.app.model.*
import com.dccleaner.app.network.CleanerPort
import kotlinx.coroutines.*
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

class ExecutionSafetyTest {
    private class Fake(
        var matched: Boolean = true,
        var outcome: DeleteResult = DeleteResult.Success(emptyMap()),
        val posts: List<CollectedPost> = listOf(CollectedPost("post-1", text = "selected item")),
        val firstPostDetails: PostDetails? = null,
        val autoSolve: Boolean = false
    ) {
        val queue = ArrayDeque<String>()
        val deleted = CopyOnWriteArrayList<String>()
        val post get() = posts.first()
        val successfulDeletes = CopyOnWriteArrayList<String>()
        val automaticAttempts = CopyOnWriteArrayList<String>()
        var configuredKey = ""
        val onceAttempts = CopyOnWriteArrayList<String>()
        private fun delete(postNo: String, solveCaptcha: Boolean): DeleteResult {
            deleted.add(postNo)
            if (solveCaptcha) automaticAttempts.add(postNo)
            val result = if (postNo == post.postNo) {
                if (autoSolve && solveCaptcha && configuredKey.isNotBlank()) DeleteResult.Success(emptyMap()) else outcome
            } else DeleteResult.Success(emptyMap())
            if (result is DeleteResult.Success) successfulDeletes.add(postNo)
            return result
        }
        val cleaner = Proxy.newProxyInstance(CleanerPort::class.java.classLoader,
            arrayOf(CleanerPort::class.java)) { _, method, args ->
            when (method.name) {
                "getUserId" -> "test-user"
                "has2CaptchaKey" -> configuredKey.isNotBlank()
                "isPostDccon" -> false
                "restore2CaptchaKey" -> { configuredKey = args[0] as String; Unit }
                "resetCaptchaState" -> Unit
                "getPageCount" -> 1
                "getPostUrl" -> "https://example.invalid/${args[0]}"
                "getPostDetails" -> if ((args[0] as String).endsWith(post.postNo)) firstPostDetails else PostDetails(0, 0, 0)
                "getPostWriterUid" -> if ((args[0] as String).endsWith(post.postNo)) null else "test-user"
                "getPostList" -> if (args.isNullOrEmpty()) queue.toList() else {
                    val posts = if ((args[2] as Int) > 1) emptyList() else posts.filterNot { it.postNo in successfulDeletes }
                    PostListResult.Success(posts.map { it.postNo }, matched, posts.size, posts)
                }
                "exportCollectedPosts" -> posts.filter { it.postNo in (args[0] as List<*>) }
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
                "deletePost" -> delete(args[0] as String, solveCaptcha = args[2] == true)
                // 캡챠 대기 중 자동 확인(재시도 없는 한 번 시도).
                "deletePostOnce" -> { onceAttempts.add(args[0] as String); delete(args[0] as String, solveCaptcha = false) }
                else -> error("Unexpected call: ${method.name}")
            }
        } as CleanerPort
    }

    @Test fun galleryMismatchStopsBothOrdersBeforeDeletion() = runBlocking {
        for (newest in listOf(false, true)) withEngine(Fake(matched = false)) { engine, store, fake ->
            engine.resumeDeletion(task(newest))
            awaitIdle(engine)
            assertTrue(fake.deleted.isEmpty())
            assertFalse(engine.isCompleted.value)
            assertEquals(DeleteTaskState.NETWORK_ERROR, store.getAll().single().state)
        }
    }

    @Test fun itemFailuresAreCountedAsExcludedAndDoNotStopEitherOrder() = runBlocking {
        for (newest in listOf(false, true)) {
            for (failure in listOf(DeleteResult.Failed, DeleteResult.Blocked, DeleteResult.Error("server error"))) {
                withEngine(Fake(outcome = failure, posts = twoPosts)) { engine, store, fake ->
                    engine.resumeDeletion(task(newest))
                    awaitIdle(engine)
                    assertTrue(engine.isCompleted.value)
                    assertTrue(store.getAll().isEmpty())
                    assertEquals(listOf("post-1", "post-2"), fake.deleted)
                    assertEquals(listOf("post-2"), fake.successfulDeletes)
                    assertEquals(DeleteItemCounts(1, 1, failed = 1), engine.itemCounts.value)
                    assertTrue(engine.deleteLog.value.any { "삭제 완료 (삭제 1개 · 못 지움 1개)" in it }, "${engine.deleteLog.value}")
                }
            }
        }
    }

    @Test fun partialGalleryProgressContributesToOverallPercentInBothOrders() = runBlocking {
        for (newest in listOf(false, true)) for (galleryCount in listOf(1, 2)) {
            withEngine(Fake(outcome = DeleteResult.Failed, posts = twoPosts)) { engine, _, fake ->
                val secondRequest = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                var attempts = 0
                engine.setCleaner(object : CleanerPort by fake.cleaner {
                    override suspend fun deletePost(postNo: String, postType: String,
                        solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                        if (++attempts == 2) {
                            secondRequest.complete(Unit)
                            release.await()
                        }
                        return fake.cleaner.deletePost(postNo, postType, solveCaptcha, deleteQuestionPosts)
                    }
                })
                val galleries = (1..galleryCount).map { "gallery-$it" }
                engine.resumeDeletion(task(newest).copy(selectedGalleries = galleries,
                    galleryMap = galleries.associateWith { it }))
                try {
                    withTimeout(5_000) { secondRequest.await() }
                    assertEquals(0.5f / galleryCount, engine.progress.value)
                } finally { release.complete(Unit) }
                awaitIdle(engine)
            }
        }
    }

    @Test fun itemTotalsSurviveGalleryTransitionsAndResume() = runBlocking {
        for (newest in listOf(false, true)) {
            withEngine(Fake(outcome = DeleteResult.Failed, posts = twoPosts)) { engine, _, _ ->
                engine.resumeDeletion(task(newest).copy(selectedGalleries = listOf("one", "two"),
                    galleryMap = mapOf("one" to "One", "two" to "Two")))
                awaitIdle(engine)
                // 가짜는 두 갤러리에 같은 번호를 보여 준다. 두 번 못 지운 같은 번호는 한 번만 센다.
                assertEquals(DeleteItemCounts(1, 1, failed = 1), engine.itemCounts.value)
            }
            withEngine(Fake(outcome = DeleteResult.Failed, posts = twoPosts)) { engine, store, _ ->
                val checkpoint = task(newest).copy(selectedGalleries = listOf("done", "chosen"),
                    currentGalleryIndex = 1, completedGalleries = 1, totalDeleted = 10, totalSkipped = 4)
                assertTrue(store.save(checkpoint))
                engine.resumeDeletion(store.getAll().single())
                awaitIdle(engine)
                // 예전 기록의 건너뜀 4개는 이유를 몰라 조건으로 남김으로 본다. 새로 못 지운 1개만 못 지움.
                // 이번 실행에서 지운 것은 1개뿐이다(이어 하기 전 10개는 로그인 정보의 글 수에 이미 빠져 있어 남은 개수에서 또 빼면 안 된다).
                assertEquals(DeleteItemCounts(11, 5, failed = 1, deletedThisRun = 1), engine.itemCounts.value)
            }
        }
    }

    @Test fun acknowledgingDeletionClearsRetainedCompletionWithoutClearingSessionOrCheckpoint() = runBlocking {
        for (type in listOf("posting", "comment")) withEngine(Fake()) { engine, store, fake ->
            engine.resumeDeletion(task().copy(deleteType = type))
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value)
            val counts = engine.itemCounts.value
            val logs = engine.deleteLog.value
            val checkpoint = task().copy(id = "unrelated-interrupted-task", state = DeleteTaskState.INTERRUPTED)
            assertTrue(store.save(checkpoint))
            // 저장소가 저장 시각을 새로 찍으므로 저장된 그대로를 기준으로 본다.
            val saved = store.get(checkpoint.id)

            engine.acknowledgeDeletionResult()
            engine.acknowledgeDeletionResult()

            assertFalse(engine.isCompleted.value)
            assertFalse(engine.isDeleting.value)
            assertEquals("test-user", fake.cleaner.getUserId())
            assertEquals("test-user", engine.currentTaskLoginId.value)
            assertEquals(counts, engine.itemCounts.value)
            assertEquals(logs, engine.deleteLog.value)
            assertEquals(saved, store.get(checkpoint.id))
        }
    }

    @Test fun explicitExclusionsStillComplete() = runBlocking {
        for (newest in listOf(false, true)) withEngine(Fake(outcome = DeleteResult.Excluded("question post"))) { engine, store, _ ->
            engine.resumeDeletion(task(newest))
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value)
            assertTrue(store.getAll().isEmpty())
        }
    }

    @Test fun missingFilterDataSkipsWithoutDeletingAndCountsExclusionsInBothOrders() = runBlocking {
        for (newest in listOf(false, true)) {
            for (details in listOf(null, PostDetails(null, null, null))) {
                for (filteredTask in listOf(
                    task(newest).copy(recommendFilterEnabled = true, minRecommendToKeep = 10),
                    task(newest).copy(commentFilterEnabled = true, minCommentToKeep = 10),
                    task(newest).copy(viewFilterEnabled = true, minViewToKeep = 10),
                    task(newest).copy(deleteType = "comment", myPostFilterEnabled = true)
                )) withEngine(Fake(posts = twoPosts, firstPostDetails = details)) { engine, store, fake ->
                    engine.resumeDeletion(filteredTask)
                    awaitIdle(engine)
                    assertTrue(engine.isCompleted.value)
                    assertTrue(store.getAll().isEmpty())
                    assertEquals(listOf("post-2"), fake.deleted)
                    // 원글을 못 읽은 댓글은 남김이 아니라 못 지움(원글 확인 필요)이다. 글 조건을 못 본 글은 지금처럼 남김.
                    val unreadComment = filteredTask.deleteType == "comment"
                    val line = if (unreadComment) "삭제 완료 (삭제 1개 · 못 지움 1개)" else "삭제 완료 (삭제 1개 · 남김 1개)"
                    assertTrue(engine.deleteLog.value.any { line in it }, "${engine.deleteLog.value}")
                    assertEquals(DeleteItemCounts(1, 1, failed = if (unreadComment) 1 else 0), engine.itemCounts.value)
                    if (unreadComment) assertEquals(setOf("post-1"), engine.runResult.value!!.failures.postChecks.keys)
                }
            }
        }
    }

    @Test fun manualCaptchaKeepsCheckpointAndCanResume() = runBlocking {
        withEngine(Fake(outcome = DeleteResult.Error("captcha required"))) { engine, store, fake ->
            engine.resumeDeletion(task())
            withTimeout(5_000) {
                while (store.getAll().singleOrNull()?.state != DeleteTaskState.CAPTCHA_REQUIRED) delay(5)
            }
            assertTrue(engine.showCaptchaDialog.value)
            assertEquals(0, store.getAll().single().queueCursor)
            fake.outcome = DeleteResult.Success(emptyMap())
            engine.resolveCaptcha()
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value)
            assertTrue(store.getAll().isEmpty())
        }
    }

    @Test fun captchaRetriesTheSameItemWhenTheUserComesBackAndClosesItself() = runBlocking {
        ScreenInView.foreground = false
        try {
            withEngine(Fake(outcome = DeleteResult.Error("captcha required"))) { engine, store, fake ->
                engine.resumeDeletion(task())
                withTimeout(5_000) {
                    while (store.getAll().singleOrNull()?.state != DeleteTaskState.CAPTCHA_REQUIRED) delay(5)
                }
                // 돌아왔지만 아직 안 풀었다: 같은 대상을 한 번 다시 지워 보고 캡챠 화면은 그대로.
                val before = fake.deleted.size
                ScreenInView.foreground = true
                withTimeout(5_000) { while (fake.deleted.size == before) delay(5) }
                delay(50)
                assertEquals(listOf("post-1"), fake.deleted.drop(before).distinct())
                assertTrue(engine.showCaptchaDialog.value)
                assertEquals(DeleteTaskState.CAPTCHA_REQUIRED, store.getAll().single().state)
                // 갤로그에서 풀고 다시 돌아오면 캡챠 없이 지워져 화면을 닫고 끝까지 이어 간다(재개 버튼 없이).
                fake.outcome = DeleteResult.Success(emptyMap())
                ScreenInView.foreground = false
                delay(50)
                ScreenInView.foreground = true
                awaitIdle(engine)
                assertFalse(engine.showCaptchaDialog.value)
                assertTrue(engine.isCompleted.value)
                assertEquals(listOf("post-1"), fake.successfulDeletes.toList())
                assertTrue(store.getAll().isEmpty())
            }
        } finally { ScreenInView.foreground = false }
    }

    @Test fun captchaRecheckKeepsWaitingOnNonCaptchaFailureAndResumesOnLaterSuccess() = runBlocking {
        ScreenInView.foreground = false
        try {
            withEngine(Fake(outcome = DeleteResult.Error("captcha required"), posts = twoPosts)) { engine, store, fake ->
                engine.resumeDeletion(task())
                withTimeout(5_000) {
                    while (store.getAll().singleOrNull()?.state != DeleteTaskState.CAPTCHA_REQUIRED) delay(5)
                }
                // 돌아와 다시 지워 봤는데 네트워크 끊김·빈 응답·다른 오류: 못 지움으로 넘기지 않고 같은 대상에서 계속 기다린다.
                for (failure in listOf(DeleteResult.Failed, DeleteResult.Excluded("삭제 응답이 비어 있음"), DeleteResult.Error("login"))) {
                    fake.outcome = failure
                    val before = fake.deleted.size
                    ScreenInView.foreground = true
                    withTimeout(5_000) { while (fake.deleted.size == before) delay(5) }
                    delay(50)
                    ScreenInView.foreground = false
                    delay(50)
                    assertEquals(listOf("post-1"), fake.deleted.drop(before).distinct())
                    assertTrue(engine.showCaptchaDialog.value)
                    assertEquals(DeleteTaskState.CAPTCHA_REQUIRED, store.getAll().single().state)
                    assertEquals(0, engine.itemCounts.value.failed)
                    assertEquals(0, engine.itemCounts.value.skipped)
                }
                // 다음 확인에서 지워지면 창을 닫고 다음 대상까지 이어 간다.
                fake.outcome = DeleteResult.Success(emptyMap())
                ScreenInView.foreground = true
                awaitIdle(engine)
                assertFalse(engine.showCaptchaDialog.value)
                assertTrue(engine.isCompleted.value)
                assertEquals(listOf("post-1", "post-2"), fake.successfulDeletes.toList())
                assertEquals(0, engine.itemCounts.value.failed)
                assertEquals(0, engine.itemCounts.value.skipped)
            }
        } finally { ScreenInView.foreground = false }
    }

    @Test fun captchaRecheckTriesOnceAndHandsADefiniteRefusalToTheNormalFlow() = runBlocking {
        ScreenInView.foreground = false
        try {
            withEngine(Fake(outcome = DeleteResult.Error("captcha required"), posts = twoPosts)) { engine, store, fake ->
                engine.resumeDeletion(task())
                withTimeout(5_000) {
                    while (store.getAll().singleOrNull()?.state != DeleteTaskState.CAPTCHA_REQUIRED) delay(5)
                }
                // 로그인이 풀렸다는 실패 응답은 캡챠를 통과했는지 몰라 계속 기다린다.
                fake.outcome = DeleteResult.Error("""{"result":"fail","msg":"로그인 후 이용해 주세요."}""")
                var before = fake.deleted.size
                ScreenInView.foreground = true
                withTimeout(5_000) { while (fake.deleted.size == before) delay(5) }
                delay(50)
                ScreenInView.foreground = false
                assertTrue(engine.showCaptchaDialog.value)
                // 디시가 이 대상을 거절했다(캡챠 통과): 창을 닫고 평소처럼 못 지움으로 넘긴 뒤 다음 대상을 지운다.
                fake.outcome = DeleteResult.Error("""{"result":"fail","msg":"삭제할 수 없는 글입니다."}""")
                before = fake.deleted.size
                delay(50)
                ScreenInView.foreground = true
                awaitIdle(engine)
                assertFalse(engine.showCaptchaDialog.value)
                assertTrue(engine.isCompleted.value)
                assertEquals(listOf("post-2"), fake.successfulDeletes.toList())
                assertEquals(1, engine.itemCounts.value.failed)
                // 자동 확인은 늘 재시도 없는 한 번 시도이고, 거절된 대상을 또 지우지 않는다.
                assertEquals(listOf("post-1", "post-1"), fake.onceAttempts.toList())
                assertEquals(listOf("post-1", "post-1", "post-1", "post-2"), fake.deleted.toList())
            }
        } finally { ScreenInView.foreground = false }
    }

    @Test fun keyConfiguredDuringCaptchaEnablesAutomaticRetryForCurrentTask() = runBlocking {
        withEngine(Fake(outcome = DeleteResult.Error("captcha required"), autoSolve = true)) { engine, store, fake ->
            engine.resumeDeletion(task())
            withTimeout(5_000) {
                while (store.getAll().singleOrNull()?.state != DeleteTaskState.CAPTCHA_REQUIRED) delay(5)
            }
            assertTrue(engine.useTwoCaptchaKey("test-key"))
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value)
            assertTrue(fake.automaticAttempts.contains("post-1"))
            assertTrue(store.getAll().isEmpty())
        }
    }

    @Test fun reRegisteringTheSameKeyDuringManualCaptchaRetriesAutomatically() = runBlocking {
        // 2Captcha 잔액이 떨어져 직접 풀기로 넘어간 뒤 충전하고 같은 키를 다시 넣는 경우. 글을 제외하지 않고 자동으로 풀어 지운다.
        withEngine(Fake(outcome = DeleteResult.Error("captcha required"))) { engine, store, fake ->
            var charged = false
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    if (solveCaptcha && charged) fake.outcome = DeleteResult.Success(emptyMap())
                    return fake.cleaner.deletePost(postNo, postType, solveCaptcha, deleteQuestionPosts)
                }
            })
            engine.resumeDeletion(task().copy(twoCaptchaApiKey = "test-key"))
            withTimeout(5_000) {
                while (store.getAll().singleOrNull()?.state != DeleteTaskState.CAPTCHA_REQUIRED) delay(5)
            }
            val attemptsBefore = fake.automaticAttempts.size
            charged = true
            assertTrue(engine.useTwoCaptchaKey("test-key"))
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value)
            assertTrue(fake.automaticAttempts.size > attemptsBefore)
            assertTrue(fake.successfulDeletes.contains("post-1"))
        }
    }

    /** 2Captcha로 풀었는데 캡챠가 아닌 거절이 오면 2Captcha를 더 쓰지 않고 캡챠 화면도 띄우지 않고 못 지움으로 넘긴다. */
    @Test fun nonCaptchaRefusalAfter2CaptchaIsFailedWithoutMoreSolving() = runBlocking {
        for (newest in listOf(false, true)) withEngine(Fake(outcome = DeleteResult.Error("captcha required"), posts = twoPosts)) { engine, store, fake ->
            val solved = CopyOnWriteArrayList<String>()
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    if (postNo != "post-1") return fake.cleaner.deletePost(postNo, postType, solveCaptcha, deleteQuestionPosts)
                    if (solveCaptcha) solved += postNo
                    return if (solveCaptcha) DeleteResult.Error("""{"result":"fail","msg":"삭제 권한이 없습니다."}""")
                        else DeleteResult.Error("captcha required")
                }
            })
            engine.resumeDeletion(task(newest).copy(twoCaptchaApiKey = "test-key"))
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value, "newest=$newest ${engine.deleteLog.value}")
            assertEquals(listOf("post-1"), solved.toList(), "newest=$newest 2Captcha를 또 씀")
            assertFalse(engine.showCaptchaDialog.value)
            assertTrue(store.getAll().isEmpty())
            assertEquals(DeleteItemCounts(1, 1, failed = 1), engine.itemCounts.value)
        }
    }

    /** 2Captcha 뒤 로그인이 풀린 답이면 평소 로그인 풀림처럼 연속 3번에서 멈춘다(캡챠 화면이 아니라). */
    @Test fun loginLossAfter2CaptchaStopsLikeOtherLoginLoss() = runBlocking {
        val threePosts = listOf(CollectedPost("post-1"), CollectedPost("post-2"), CollectedPost("post-3"))
        for (newest in listOf(false, true)) withEngine(Fake(outcome = DeleteResult.Error("captcha required"), posts = threePosts)) { engine, store, fake ->
            val solved = CopyOnWriteArrayList<String>()
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    if (solveCaptcha) solved += postNo
                    return DeleteResult.Error(if (solveCaptcha) "로그인 필요" else "captcha required")
                }
            })
            engine.resumeDeletion(task(newest).copy(twoCaptchaApiKey = "test-key"))
            awaitIdle(engine)
            assertFalse(engine.isCompleted.value)
            assertEquals(listOf("post-1", "post-2", "post-3"), solved.toList(), "newest=$newest")
            val saved = store.getAll().single()
            assertEquals(DeleteTaskState.NETWORK_ERROR, saved.state)
            assertEquals(FAILURE_STREAK_PAUSE_MESSAGE, saved.statusMessage)
            assertFalse(engine.showCaptchaDialog.value)
        }
    }

    @Test fun removingTheKeyMidRunSwitchesTheRunningTaskToManualCaptcha() = runBlocking {
        withEngine(Fake()) { engine, _, fake ->
            val entered = CompletableDeferred<Unit>()
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    entered.complete(Unit)
                    awaitCancellation()
                }
            })
            engine.resumeDeletion(task().copy(twoCaptchaApiKey = "test-key"))
            withTimeout(5_000) { entered.await() }
            assertTrue(engine.isTwoCaptchaConfigured.value)
            assertFalse(engine.useTwoCaptchaKey(""))
            assertFalse(engine.isTwoCaptchaConfigured.value)
            assertEquals("", fake.configuredKey)
        }
    }

    @Test fun initialSaveFailureDoesNotStartDeletion() = runBlocking {
        withEngine(Fake()) { _, store, fake ->
            val rejectingStore = object : DeleteTaskStorePort by store {
                override fun save(task: DeleteTaskProgress): Boolean = false
            }
            val engine = DccleanerExecutionEngine(rejectingStore, timing = DccleanerExecutionTiming.Immediate)
            try {
                engine.setCleaner(fake.cleaner)
                engine.resumeDeletion(task())
                assertFalse(engine.isDeleting.value)
                assertFalse(engine.isCompleted.value)
                assertNotNull(engine.errorMessage.value)
                assertTrue(fake.deleted.isEmpty())
            } finally { engine.close() }
        }
    }

    @Test fun restartWaitsForCancelledRequestToFinish() = runBlocking {
        withEngine(Fake()) { engine, store, fake ->
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val finished = CompletableDeferred<Unit>()
            var requests = 0
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    if (++requests == 1) {
                        entered.complete(Unit)
                        try { awaitCancellation() }
                        finally { withContext(NonCancellable) { release.await(); finished.complete(Unit) } }
                    }
                    assertTrue(finished.isCompleted, "A replacement must not overlap the old request")
                    return fake.cleaner.deletePost(postNo, postType, solveCaptcha, deleteQuestionPosts)
                }
            })
            engine.resumeDeletion(task())
            withTimeout(5_000) { entered.await() }
            engine.stopDeletion()
            engine.resumeDeletion(task())
            try {
                delay(50)
                assertEquals(1, requests)
            } finally { release.complete(Unit) }
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value)
            assertEquals(2, requests)
            assertTrue(store.getAll().isEmpty())
        }
    }

    @Test fun logoutWaitsForCancellationAndPreservesResumeRecord() = runBlocking {
        withEngine(Fake()) { engine, store, fake ->
            val entered = CompletableDeferred<Unit>()
            val cleanedUp = CompletableDeferred<Unit>()
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    entered.complete(Unit)
                    try { awaitCancellation() }
                    finally { cleanedUp.complete(Unit) }
                }
            })
            engine.resumeDeletion(task())
            withTimeout(5_000) { entered.await(); engine.stopForLogout() }
            assertTrue(cleanedUp.isCompleted)
            assertFalse(engine.isDeleting.value)
            assertNull(engine.getCurrentTaskId())
            assertEquals("", engine.getCurrentTaskLoginId())
            val checkpoint = store.getAll().single()
            assertEquals(DeleteTaskState.INTERRUPTED, checkpoint.state)
            assertEquals(0, checkpoint.queueCursor)
            engine.setCleaner(fake.cleaner)
            engine.resumeDeletion(checkpoint)
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value)
        }
    }

    @Test fun handOffStopWaitsForInFlightRequestAndKeepsAResumableRecord() = runBlocking {
        withEngine(Fake()) { engine, store, fake ->
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    entered.complete(Unit)
                    try { awaitCancellation() }
                    finally { withContext(NonCancellable) { release.await() } }
                }
            })
            // 최근 글부터 삭제처럼 서버가 못 하는 조건이어도 똑같이 끝낸다. 조건 안내는 삭제 시작 창이 한다.
            engine.resumeDeletion(task(newest = true))
            withTimeout(5_000) { entered.await() }
            val stop = async { engine.stopForHandOff() }
            delay(50)
            // 보내던 삭제 요청이 끝나기 전에는 서버 작업을 시작할 수 없게 기다린다.
            assertFalse(stop.isCompleted)
            release.complete(Unit)
            val stoppedId = withTimeout(5_000) { stop.await() }
            assertFalse(engine.isDeleting.value)
            // 초고속 시작을 취소해도 이어서 할 수 있게 기록을 남긴다(초고속이 시작되면 화면이 이 ID로 지운다).
            val kept = store.getAll().single()
            assertEquals(stoppedId, kept.id)
            assertEquals(DeleteTaskState.INTERRUPTED, kept.state)
            assertEquals(HAND_OFF_PAUSE_MESSAGE, kept.statusMessage)
            // 멈춘 뒤에는 그 기록을 건드리지 않는다(키 바꾸기·다시 멈추기).
            engine.useTwoCaptchaKey("test-key")
            assertEquals("", store.getAll().single().twoCaptchaApiKey)
            assertNull(engine.stopForHandOff())
        }
    }

    @Test fun failedLogoutCheckpointCanBeRetriedWithoutDiscardingTheTask() = runBlocking {
        withEngine(Fake()) { _, store, fake ->
            var allowSave = true
            val guardedStore = object : DeleteTaskStorePort by store {
                override fun save(task: DeleteTaskProgress) = allowSave && store.save(task)
            }
            val engine = DccleanerExecutionEngine(guardedStore, timing = DccleanerExecutionTiming.Immediate)
            val entered = CompletableDeferred<Unit>()
            try {
                engine.setCleaner(object : CleanerPort by fake.cleaner {
                    override suspend fun deletePost(postNo: String, postType: String,
                        solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                        entered.complete(Unit)
                        awaitCancellation()
                    }
                })
                engine.resumeDeletion(task())
                withTimeout(5_000) { entered.await() }
                allowSave = false
                assertFailsWith<IllegalStateException> { engine.stopForLogout() }
                assertNotNull(engine.getCurrentTaskId())
                assertFalse(engine.isDeleting.value)
                allowSave = true
                engine.stopForLogout()
                assertNull(engine.getCurrentTaskId())
                assertEquals(DeleteTaskState.INTERRUPTED, store.getAll().single().state)
            } finally { engine.close() }
        }
    }

    private val twoPosts = listOf(CollectedPost("post-1"), CollectedPost("post-2"))

    private fun task(newest: Boolean = false) = DeleteTaskProgress(
        loginId = "test-user", deleteType = "posting", selectedGalleries = listOf("chosen"),
        galleryMap = mapOf("chosen" to "Chosen"), deleteNewestFirst = newest, recordGuestbookLog = false)

    private suspend fun awaitIdle(engine: DccleanerExecutionEngine) {
        withTimeout(5_000) { while (engine.isDeleting.value) delay(5) }
    }

    private suspend fun withEngine(fake: Fake,
        verify: suspend (DccleanerExecutionEngine, DesktopDeleteTaskStore, Fake) -> Unit) {
        val root = Files.createTempDirectory("dccleaner-execution-test").toFile()
        val store = DesktopDeleteTaskStore(root)
        val engine = DccleanerExecutionEngine(store, timing = DccleanerExecutionTiming.Immediate)
        try {
            engine.setCleaner(fake.cleaner)
            verify(engine, store, fake)
        } finally {
            engine.close()
            root.deleteRecursively()
        }
    }
}

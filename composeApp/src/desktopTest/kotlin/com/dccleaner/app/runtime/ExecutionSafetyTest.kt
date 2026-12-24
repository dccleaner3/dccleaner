package com.dccleaner.app.runtime

import com.dccleaner.app.model.*
import com.dccleaner.app.network.CleanerPort
import kotlinx.coroutines.*
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.*

class ExecutionSafetyTest {
    private class Fake(
        var matched: Boolean = true,
        var outcome: DeleteResult = DeleteResult.Success(emptyMap()),
        val posts: List<CollectedPost> = listOf(CollectedPost("1", text = "selected item")),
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
                "getPageCount" -> 1
                "getPostUrl" -> "https://example.invalid/${args[0]}"
                "getPostDetails" -> if ((args[0] as String).endsWith(post.postNo)) firstPostDetails else PostDetails(0, 0, 0)
                "getPostWriterUid" -> if ((args[0] as String).endsWith(post.postNo)) null else "test-user"
                // 엔진은 readPostList(인터페이스 기본 구현, 프록시는 기본 구현을 부르지 않는다)로 읽는다.
                "getPostList", "readPostList" -> if (args.isNullOrEmpty()) queue.toList() else {
                    val posts = if ((args[2] as Int) > 1) emptyList() else posts.filterNot { it.postNo in successfulDeletes }
                    PostListResult.Success(posts.map { it.postNo }, matched, posts.size, posts)
                        .let { if (method.name == "readPostList") com.dccleaner.app.network.GallogListRead(it) else it }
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
        for (newest in listOf(false, true)) withEngine(Fake(matched = false)) { engine, fake ->
            engine.startTask(task(newest))
            awaitIdle(engine)
            assertTrue(fake.deleted.isEmpty())
            assertFalse(engine.isCompleted.value)
            assertNotNull(engine.stopReason.value)
        }
    }

    @Test fun itemFailuresAreCountedAsExcludedAndDoNotStopEitherOrder() = runBlocking {
        for (newest in listOf(false, true)) {
            for (failure in listOf(DeleteResult.Failed, DeleteResult.Blocked, DeleteResult.Error("server error"))) {
                withEngine(Fake(outcome = failure, posts = twoPosts)) { engine, fake ->
                    engine.startTask(task(newest))
                    awaitIdle(engine)
                    assertTrue(engine.isCompleted.value)
                    assertEquals(listOf("1", "2"), fake.deleted)
                    assertEquals(listOf("2"), fake.successfulDeletes)
                    assertEquals(DeleteItemCounts(1, 1, failed = 1), engine.itemCounts.value)
                    assertTrue(engine.deleteLog.value.any { "삭제 완료 (삭제 1개 · 못 지움 1개)" in it }, "${engine.deleteLog.value}")
                }
            }
        }
    }

    @Test fun partialGalleryProgressContributesToOverallPercentInBothOrders() = runBlocking {
        for (newest in listOf(false, true)) for (galleryCount in listOf(1, 2)) {
            withEngine(Fake(outcome = DeleteResult.Failed, posts = twoPosts)) { engine, fake ->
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
                engine.startTask(task(newest).copy(selectedGalleries = galleries,
                    galleryMap = galleries.associateWith { it }))
                try {
                    withTimeout(5_000) { secondRequest.await() }
                    assertEquals(0.5f / galleryCount, engine.progress.value)
                } finally { release.complete(Unit) }
                awaitIdle(engine)
            }
        }
    }

    @Test fun itemTotalsSurviveGalleryTransitions() = runBlocking {
        for (newest in listOf(false, true)) {
            withEngine(Fake(outcome = DeleteResult.Failed, posts = twoPosts)) { engine, _ ->
                engine.startTask(task(newest).copy(selectedGalleries = listOf("one", "two"),
                    galleryMap = mapOf("one" to "One", "two" to "Two")))
                awaitIdle(engine)
                // 가짜는 두 갤러리에 같은 번호를 보여 준다. 두 번 못 지운 같은 번호는 한 번만 센다.
                assertEquals(DeleteItemCounts(1, 1, failed = 1), engine.itemCounts.value)
            }
        }
    }

    @Test fun acknowledgingDeletionClearsRetainedCompletionWithoutClearingSession() = runBlocking {
        for (type in listOf("posting", "comment")) withEngine(Fake()) { engine, fake ->
            engine.startTask(task().copy(deleteType = type))
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value)
            val counts = engine.itemCounts.value
            val logs = engine.deleteLog.value

            engine.acknowledgeDeletionResult()
            engine.acknowledgeDeletionResult()

            assertFalse(engine.isCompleted.value)
            assertFalse(engine.isDeleting.value)
            assertEquals("test-user", fake.cleaner.getUserId())
            assertEquals("test-user", engine.currentTaskLoginId.value)
            assertEquals(counts, engine.itemCounts.value)
            assertEquals(logs, engine.deleteLog.value)
        }
    }

    @Test fun explicitExclusionsStillComplete() = runBlocking {
        for (newest in listOf(false, true)) withEngine(Fake(outcome = DeleteResult.Excluded("question post"))) { engine, _ ->
            engine.startTask(task(newest))
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value)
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
                )) withEngine(Fake(posts = twoPosts, firstPostDetails = details)) { engine, fake ->
                    engine.startTask(filteredTask)
                    awaitIdle(engine)
                    assertTrue(engine.isCompleted.value)
                    assertEquals(listOf("2"), fake.deleted)
                    // 원글을 못 읽은 댓글·글을 못 연 글은 남김이 아니라 못 지움(원글·조건 확인 필요)이다.
                    // 글은 열었는데 기준 값이 없으면 지금처럼 남김.
                    val unreadComment = filteredTask.deleteType == "comment"
                    val unread = unreadComment || details == null
                    val line = if (unread) "삭제 완료 (삭제 1개 · 못 지움 1개)" else "삭제 완료 (삭제 1개 · 남김 1개)"
                    assertTrue(engine.deleteLog.value.any { line in it }, "${engine.deleteLog.value}")
                    assertEquals(DeleteItemCounts(1, 1, failed = if (unread) 1 else 0), engine.itemCounts.value)
                    if (unreadComment) assertEquals(setOf("1"), engine.runResult.value!!.failures.postChecks.keys)
                    else if (unread) assertEquals(setOf("1"), engine.runResult.value!!.failures.countChecks.keys)
                }
            }
        }
    }

    @Test fun keyAddedWhileWaitingThatNeverSolvesAsksAgainForTheSameItem() = runBlocking {
        val posts = listOf(CollectedPost("1", text = "a"), CollectedPost("2", text = "b"))
        try {
            withEngine(Fake(outcome = DeleteResult.Error("captcha required"), posts = posts)) { engine, fake ->
                engine.startTask(task())
                awaitCaptcha(engine)
                engine.useTwoCaptchaKey("test-key")
                withTimeout(5_000) { while (fake.automaticAttempts.size < 3) delay(5) }
                awaitCaptcha(engine)
                assertEquals(List(3) { "1" }, fake.automaticAttempts.toList())
                assertEquals(setOf("1"), fake.deleted.toSet(), "캡챠 창을 다시 띄우기 전에 다음 글로 넘어감")
                fake.outcome = DeleteResult.Success(emptyMap())
                ScreenInView.foreground = true
                awaitIdle(engine)
                assertEquals(DeleteItemCounts(2, 0, failed = 0), engine.runResult.value?.counts)
            }
        } finally { ScreenInView.foreground = false }
    }

    @Test fun captchaRetriesTheSameItemWhenTheUserComesBackAndClosesItself() = runBlocking {
        ScreenInView.foreground = false
        try {
            withEngine(Fake(outcome = DeleteResult.Error("captcha required"))) { engine, fake ->
                engine.startTask(task())
                awaitCaptcha(engine)
                // 돌아왔지만 아직 안 풀었다: 같은 대상을 한 번 다시 지워 보고 캡챠 화면은 그대로.
                val before = fake.deleted.size
                ScreenInView.foreground = true
                withTimeout(5_000) { while (fake.deleted.size == before) delay(5) }
                delay(50)
                assertEquals(listOf("1"), fake.deleted.drop(before).distinct())
                assertTrue(engine.showCaptchaDialog.value)
                assertTrue(engine.showCaptchaDialog.value)
                // 갤로그에서 풀고 다시 돌아오면 캡챠 없이 지워져 화면을 닫고 끝까지 이어 간다(재개 버튼 없이).
                fake.outcome = DeleteResult.Success(emptyMap())
                ScreenInView.foreground = false
                delay(50)
                ScreenInView.foreground = true
                awaitIdle(engine)
                assertFalse(engine.showCaptchaDialog.value)
                assertTrue(engine.isCompleted.value)
                assertEquals(listOf("1"), fake.successfulDeletes.toList())
                }
        } finally { ScreenInView.foreground = false }
    }

    @Test fun captchaRecheckKeepsWaitingOnNonCaptchaFailureAndResumesOnLaterSuccess() = runBlocking {
        ScreenInView.foreground = false
        try {
            withEngine(Fake(outcome = DeleteResult.Error("captcha required"), posts = twoPosts)) { engine, fake ->
                engine.startTask(task())
                awaitCaptcha(engine)
                // 돌아와 다시 지워 봤는데 네트워크 끊김·빈 응답·다른 오류: 못 지움으로 넘기지 않고 같은 대상에서 계속 기다린다.
                for (failure in listOf(DeleteResult.Failed, DeleteResult.Excluded("삭제 응답이 비어 있음"), DeleteResult.Error("login"))) {
                    fake.outcome = failure
                    val before = fake.deleted.size
                    ScreenInView.foreground = true
                    withTimeout(5_000) { while (fake.deleted.size == before) delay(5) }
                    delay(50)
                    ScreenInView.foreground = false
                    delay(50)
                    assertEquals(listOf("1"), fake.deleted.drop(before).distinct())
                    assertTrue(engine.showCaptchaDialog.value)
                    assertTrue(engine.showCaptchaDialog.value)
                    assertEquals(0, engine.itemCounts.value.failed)
                    assertEquals(0, engine.itemCounts.value.skipped)
                }
                // 다음 확인에서 지워지면 창을 닫고 다음 대상까지 이어 간다.
                fake.outcome = DeleteResult.Success(emptyMap())
                ScreenInView.foreground = true
                awaitIdle(engine)
                assertFalse(engine.showCaptchaDialog.value)
                assertTrue(engine.isCompleted.value)
                assertEquals(listOf("1", "2"), fake.successfulDeletes.toList())
                assertEquals(0, engine.itemCounts.value.failed)
                assertEquals(0, engine.itemCounts.value.skipped)
            }
        } finally { ScreenInView.foreground = false }
    }

    @Test fun captchaRecheckTriesOnceAndHandsADefiniteRefusalToTheNormalFlow() = runBlocking {
        ScreenInView.foreground = false
        try {
            withEngine(Fake(outcome = DeleteResult.Error("captcha required"), posts = twoPosts)) { engine, fake ->
                engine.startTask(task())
                awaitCaptcha(engine)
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
                assertEquals(listOf("2"), fake.successfulDeletes.toList())
                assertEquals(1, engine.itemCounts.value.failed)
                // 자동 확인은 늘 재시도 없는 한 번 시도이고, 거절된 대상을 또 지우지 않는다.
                assertEquals(listOf("1", "1"), fake.onceAttempts.toList())
                assertEquals(listOf("1", "1", "1", "2"), fake.deleted.toList())
            }
        } finally { ScreenInView.foreground = false }
    }

    @Test fun keyConfiguredDuringCaptchaEnablesAutomaticRetryForCurrentTask() = runBlocking {
        withEngine(Fake(outcome = DeleteResult.Error("captcha required"), autoSolve = true)) { engine, fake ->
            engine.startTask(task())
            awaitCaptcha(engine)
            assertTrue(engine.useTwoCaptchaKey("test-key"))
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value)
            assertTrue(fake.automaticAttempts.contains("1"))
        }
    }

    @Test fun reRegisteringTheSameKeyDuringManualCaptchaRetriesAutomatically() = runBlocking {
        // 2Captcha 잔액이 떨어져 직접 풀기로 넘어간 뒤 충전하고 같은 키를 다시 넣는 경우. 글을 제외하지 않고 자동으로 풀어 지운다.
        withEngine(Fake(outcome = DeleteResult.Error("captcha required"))) { engine, fake ->
            var charged = false
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    if (solveCaptcha && charged) fake.outcome = DeleteResult.Success(emptyMap())
                    return fake.cleaner.deletePost(postNo, postType, solveCaptcha, deleteQuestionPosts)
                }
            })
            engine.startTask(task().copy(twoCaptchaApiKey = "test-key"))
            awaitCaptcha(engine)
            val attemptsBefore = fake.automaticAttempts.size
            charged = true
            assertTrue(engine.useTwoCaptchaKey("test-key"))
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value)
            assertTrue(fake.automaticAttempts.size > attemptsBefore)
            assertTrue(fake.successfulDeletes.contains("1"))
        }
    }

    /** 2Captcha로 풀었는데 캡챠가 아닌 거절이 오면 2Captcha를 더 쓰지 않고 캡챠 화면도 띄우지 않고 못 지움으로 넘긴다. */
    @Test fun nonCaptchaRefusalAfter2CaptchaIsFailedWithoutMoreSolving() = runBlocking {
        for (newest in listOf(false, true)) withEngine(Fake(outcome = DeleteResult.Error("captcha required"), posts = twoPosts)) { engine, fake ->
            val solved = CopyOnWriteArrayList<String>()
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    if (postNo != "1") return fake.cleaner.deletePost(postNo, postType, solveCaptcha, deleteQuestionPosts)
                    if (solveCaptcha) solved += postNo
                    return if (solveCaptcha) DeleteResult.Error("""{"result":"fail","msg":"삭제 권한이 없습니다."}""")
                        else DeleteResult.Error("captcha required")
                }
            })
            engine.startTask(task(newest).copy(twoCaptchaApiKey = "test-key"))
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value, "newest=$newest ${engine.deleteLog.value}")
            assertEquals(listOf("1"), solved.toList(), "newest=$newest 2Captcha를 또 씀")
            assertFalse(engine.showCaptchaDialog.value)
            assertEquals(DeleteItemCounts(1, 1, failed = 1), engine.itemCounts.value)
        }
    }

    /**
     * 2Captcha 잔액 0·키 오류(엔진에는 CAPTCHA_ACCOUNT_PROBLEM으로 온다)는 첫 실패에 알리고 그 작업에서 2Captcha를 끈다:
     * 3번 다시 풀지 않고, 다음 캡챠도 2Captcha로 풀지 않고 직접 풀게 한다. 키를 다시 넣으면 다시 쓴다.
     */
    @Test fun aTwoCaptchaBalanceOrKeyErrorTurnsTwoCaptchaOffForTheTask() = runBlocking {
        withEngine(Fake(outcome = DeleteResult.Error("captcha required"), posts = twoPosts)) { engine, fake ->
            val solved = CopyOnWriteArrayList<String>()
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    if (!solveCaptcha) return DeleteResult.Error("captcha required")
                    solved += postNo
                    return DeleteResult.Error(com.dccleaner.app.network.CAPTCHA_ACCOUNT_PROBLEM)
                }
            })
            engine.startTask(task().copy(twoCaptchaApiKey = "test-key"))
            awaitCaptcha(engine)
            assertEquals(listOf("1"), solved.toList(), "잔액·키 오류에 다시 풀기")
            assertFalse(engine.isTwoCaptchaConfigured.value)
            assertTrue(engine.deleteLog.value.any { TWO_CAPTCHA_ACCOUNT_NOTICE in it }, "${engine.deleteLog.value}")
            engine.stopDeletion()
        }
    }

    @Test fun twoCaptchaAccountProblemsAreTheBalanceAndKeyErrorsOnly() {
        assertTrue(com.dccleaner.app.network.twoCaptchaAccountProblem("ERROR_ZERO_BALANCE"))
        assertTrue(com.dccleaner.app.network.twoCaptchaAccountProblem("ERROR_KEY_DOES_NOT_EXIST"))
        assertTrue(com.dccleaner.app.network.twoCaptchaAccountProblem("ERROR_WRONG_USER_KEY"))
        assertFalse(com.dccleaner.app.network.twoCaptchaAccountProblem("ERROR_CAPTCHA_UNSOLVABLE"))
        assertFalse(com.dccleaner.app.network.twoCaptchaAccountProblem("Timeout 180 seconds reached"))
        assertFalse(com.dccleaner.app.network.twoCaptchaAccountProblem(null))
    }

    /** 2Captcha 뒤 로그인이 풀린 답이면 평소 로그인 풀림처럼 연속 3번에서 멈춘다(캡챠 화면이 아니라). */
    @Test fun loginLossAfter2CaptchaStopsLikeOtherLoginLoss() = runBlocking {
        val threePosts = listOf(CollectedPost("1"), CollectedPost("2"), CollectedPost("3"))
        for (newest in listOf(false, true)) withEngine(Fake(outcome = DeleteResult.Error("captcha required"), posts = threePosts)) { engine, fake ->
            val solved = CopyOnWriteArrayList<String>()
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    if (solveCaptcha) solved += postNo
                    return DeleteResult.Error(if (solveCaptcha) "로그인 필요" else "captcha required")
                }
            })
            engine.startTask(task(newest).copy(twoCaptchaApiKey = "test-key"))
            awaitIdle(engine)
            assertFalse(engine.isCompleted.value)
            assertEquals(listOf("1", "2", "3"), solved.toList(), "newest=$newest")
            assertEquals(LOGIN_LOST_STOP_MESSAGE, engine.stopReason.value)
            assertFalse(engine.showCaptchaDialog.value)
        }
    }

    @Test fun removingTheKeyMidRunSwitchesTheRunningTaskToManualCaptcha() = runBlocking {
        withEngine(Fake()) { engine, fake ->
            val entered = CompletableDeferred<Unit>()
            engine.setCleaner(object : CleanerPort by fake.cleaner {
                override suspend fun deletePost(postNo: String, postType: String,
                    solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
                    entered.complete(Unit)
                    awaitCancellation()
                }
            })
            engine.startTask(task().copy(twoCaptchaApiKey = "test-key"))
            withTimeout(5_000) { entered.await() }
            assertTrue(engine.isTwoCaptchaConfigured.value)
            assertFalse(engine.useTwoCaptchaKey(""))
            assertFalse(engine.isTwoCaptchaConfigured.value)
            assertEquals("", fake.configuredKey)
        }
    }

    @Test fun restartWaitsForCancelledRequestToFinish() = runBlocking {
        withEngine(Fake()) { engine, fake ->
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
            engine.startTask(task())
            withTimeout(5_000) { entered.await() }
            engine.stopDeletion()
            // 같은 설정으로 다시 시작하면 남은 것부터 지운다.
            engine.startTask(task())
            try {
                delay(50)
                assertEquals(1, requests)
            } finally { release.complete(Unit) }
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value)
            assertEquals(2, requests)
        }
    }

    @Test fun logoutWaitsForCancellationAndASecondStartDeletesWhatIsLeft() = runBlocking {
        withEngine(Fake()) { engine, fake ->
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
            engine.startTask(task())
            withTimeout(5_000) { entered.await(); engine.stopForLogout() }
            assertTrue(cleanedUp.isCompleted)
            assertFalse(engine.isDeleting.value)
            assertNull(engine.getCurrentTaskId())
            assertEquals("", engine.getCurrentTaskLoginId())
            assertTrue(fake.successfulDeletes.isEmpty())
            engine.setCleaner(fake.cleaner)
            engine.startTask(task())
            awaitIdle(engine)
            assertTrue(engine.isCompleted.value)
            assertEquals(listOf("1"), fake.successfulDeletes.toList())
        }
    }

    @Test fun handOffStopWaitsForInFlightRequest() = runBlocking {
        withEngine(Fake()) { engine, fake ->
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
            engine.startTask(task(newest = true))
            withTimeout(5_000) { entered.await() }
            val stop = async { engine.stopForHandOff() }
            delay(50)
            // 보내던 삭제 요청이 끝나기 전에는 서버 작업을 시작할 수 없게 기다린다.
            assertFalse(stop.isCompleted)
            release.complete(Unit)
            assertTrue(withTimeout(5_000) { stop.await() })
            assertFalse(engine.isDeleting.value)
            assertEquals(HAND_OFF_PAUSE_MESSAGE, engine.stopReason.value)
            // 멈춘 뒤에는 멈출 것이 없다(키를 바꿔도 되살아나지 않는다).
            engine.useTwoCaptchaKey("test-key")
            assertFalse(engine.isDeleting.value)
            assertFalse(engine.stopForHandOff())
        }
    }

    private val twoPosts = listOf(CollectedPost("1"), CollectedPost("2"))

    private fun task(newest: Boolean = false) = DeleteTaskProgress(
        loginId = "test-user", deleteType = "posting", selectedGalleries = listOf("chosen"),
        galleryMap = mapOf("chosen" to "Chosen"), deleteNewestFirst = newest, recordGuestbookLog = false)

    private suspend fun awaitCaptcha(engine: DccleanerExecutionEngine) {
        withTimeout(5_000) { while (!engine.showCaptchaDialog.value) delay(5) }
    }

    private suspend fun awaitIdle(engine: DccleanerExecutionEngine) {
        withTimeout(5_000) { while (engine.isDeleting.value) delay(5) }
    }

    private suspend fun withEngine(fake: Fake, verify: suspend (DccleanerExecutionEngine, Fake) -> Unit) {
        val engine = DccleanerExecutionEngine(timing = DccleanerExecutionTiming.Immediate)
        try {
            engine.setCleaner(fake.cleaner)
            verify(engine, fake)
        } finally {
            engine.close()
        }
    }
}

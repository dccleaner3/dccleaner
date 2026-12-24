package com.dccleaner.app.runtime

import com.dccleaner.app.ui.card.showsStoppedDeleteNotice
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 멈춤 표시: 일반 삭제를 시작하면 남기고, 끝까지 지웠거나 사용자가 멈추면(중단·초고속으로 넘기기) 지우고,
 * 앱이 꺼지거나(일시정지) 오류로 멈추면 남긴다. 디시 요청만 가짜로 두고 실제 엔진을 돌린다. 삭제 중 PC 잠자기 막기도 본다.
 */
class StopTraceTest {
    private val root: File = Files.createTempDirectory("dccleaner-stop-trace").toFile()
    private val store = StopTraceStore(File(root, "delete_stop_trace"))

    @AfterTest fun cleanUp() {
        KeepAwake.platform = null
        KeptPosts.storeFile = null
        root.deleteRecursively()
    }

    private fun controllerFor(fake: FakePagedGallog) =
        DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate, stopTrace = store).also { it.setCleaner(fake) }

    private fun DccleanerTaskController.start() = startDeletion(listOf("g"), "posting", mapOf("g" to "갤"), recordGuestbookLog = false)

    private suspend fun awaitStopped(controller: DccleanerTaskController) = withTimeout(30_000) {
        delay(20)
        while (controller.isDeleting.value) delay(5)
    }

    private suspend fun waitFor(check: () -> Boolean) = withTimeout(10_000) { while (!check()) delay(5) }

    /** 첫 목록 요청에서 [release]까지 붙잡아 두는 가짜 갤로그(삭제가 도는 도중에 멈추려고). */
    private class Blocked {
        val reached = CountDownLatch(1)
        val release = CountDownLatch(1)
        val fake = FakePagedGallog((0 until 6).map { "${100 - it}" to 10L }).also { fake ->
            fake.onList = { reached.countDown(); release.await(); true }
        }
    }

    private fun Blocked.awaitReached() = assertTrue(reached.await(10, java.util.concurrent.TimeUnit.SECONDS))

    @Test fun storeRoundTripsAndTreatsBrokenFileAsNone() {
        assertNull(store.load())
        store.save(StopTrace("tester", 123L))
        assertEquals(StopTrace("tester", 123L), store.load())
        store.save(null)
        assertNull(store.load())
        File(root, "delete_stop_trace").writeText("tester\nnot-a-number")
        assertNull(store.load())
        store.save(StopTrace("tester", 5L))
        store.markStopped()
        assertEquals(StopTrace("tester", 5L, running = false), store.load())
        store.save(null)
        store.markStopped()
        assertNull(store.load())
    }

    @Test fun completedRunClearsTheTrace() = runBlocking {
        val controller = controllerFor(FakePagedGallog((0 until 4).map { "${100 - it}" to 10L }))
        try {
            controller.start()
            awaitStopped(controller)
            assertTrue(controller.isCompleted.value)
            assertNull(store.load())
        } finally { controller.close() }
    }

    @Test fun userStopClearsButAppClosingKeepsTheTrace() = runBlocking {
        for (userStop in listOf(true, false)) {
            val blocked = Blocked()
            val controller = controllerFor(blocked.fake)
            try {
                controller.start()
                blocked.awaitReached()
                assertEquals("tester", store.load()?.loginId)
                if (userStop) controller.stopDeletion() else controller.interruptDeletion(notify = false)
                blocked.release.countDown()
                awaitStopped(controller)
                // 앱이 꺼져 멈춘 것은 남기되, 그때 알렸으니 다시 살아날 때 또 알리지 않는다.
                if (userStop) assertNull(store.load()) else assertEquals(false, store.load()?.running)
            } finally { controller.close() }
            store.save(null)
        }
    }

    @Test fun handOffClearsTheTrace() = runBlocking {
        val blocked = Blocked()
        val controller = controllerFor(blocked.fake)
        try {
            controller.start()
            blocked.awaitReached()
            val handOff = async { controller.stopForHandOff() }
            delay(50)
            blocked.release.countDown()
            assertTrue(handOff.await())
            assertNull(store.load())
        } finally { controller.close() }
    }

    @Test fun errorStopKeepsTheTrace() = runBlocking {
        val fake = FakePagedGallog((0 until 4).map { "${100 - it}" to 10L }).also { it.onList = { false } }
        val controller = controllerFor(fake)
        try {
            controller.start()
            awaitStopped(controller)
            assertFalse(controller.isCompleted.value)
            assertEquals(StopTrace("tester", store.load()!!.startedAtMillis, running = false), store.load())
        } finally { controller.close() }
    }

    @Test fun guestbookStepAfterDeletingEverythingIsNotAStop() = runBlocking {
        val reached = CountDownLatch(1)
        val release = CountDownLatch(1)
        val fake = FakePagedGallog((0 until 4).map { "${100 - it}" to 10L }).also {
            it.onGuestbook = { reached.countDown(); release.await() }
        }
        val controller = controllerFor(fake)
        try {
            controller.startDeletion(listOf("g"), "posting", mapOf("g" to "갤"), recordGuestbookLog = true)
            assertTrue(reached.await(10, java.util.concurrent.TimeUnit.SECONDS))
            // 방명록을 쓰는 동안 앱이 꺼져도 다 지운 사람에게 멈춤 줄이 뜨지 않는다.
            assertNull(store.load())
            release.countDown()
            awaitStopped(controller)
            assertNull(store.load())
        } finally { release.countDown(); controller.close() }
    }

    @Test fun logoutWhileDeletingClearsButIdleLogoutKeepsTheTrace() = runBlocking<Unit> {
        val blocked = Blocked()
        val engine = DccleanerExecutionEngine(timing = DccleanerExecutionTiming.Immediate, stopTrace = store).also { it.setCleaner(blocked.fake) }
        try {
            engine.startDeletion(listOf("g"), "posting", mapOf("g" to "갤"), recordGuestbookLog = false)
            blocked.awaitReached()
            val logout = async { engine.stopForLogout() }
            delay(50)
            blocked.release.countDown()
            logout.await()
            assertNull(store.load())
            // 쉬던 중 로그아웃은 지난번(앱이 꺼져 멈춘) 표시를 둔다.
            store.save(StopTrace("tester", 1L, running = false))
            engine.setCleaner(blocked.fake)
            engine.stopForLogout()
            assertNotNull(store.load())
        } finally { engine.close() }
    }

    @Test fun captchaWaitStaysRunningAndLetsThePcSleep() = runBlocking {
        awaitNoKeepAwakeHolders()
        val starts = AtomicInteger()
        val stops = AtomicInteger()
        KeepAwake.platform = { starts.incrementAndGet(); AutoCloseable { stops.incrementAndGet() } }
        val captcha = java.util.concurrent.atomic.AtomicBoolean(true)
        val fake = FakePagedGallog((0 until 4).map { "${100 - it}" to 10L }).also {
            it.deleteAnswer = { if (captcha.get()) com.dccleaner.app.model.DeleteResult.Error("captcha required") else com.dccleaner.app.model.DeleteResult.Success(emptyMap()) }
        }
        val controller = controllerFor(fake)
        try {
            controller.start()
            waitFor { controller.showCaptchaDialog.value }
            // 사람이 캡챠를 풀기를 기다리는 동안 잠자기 막기를 놓지만, 삭제는 돌던 중이다(꺼지면 다시 살아날 때 알린다).
            waitFor { stops.get() == 1 }
            assertTrue(controller.isDeleting.value)
            assertEquals(true, store.load()?.running)
            captcha.set(false)
            // 앱으로 돌아오면 바로 다시 지워 본다.
            ScreenInView.foreground = false
            ScreenInView.foreground = true
            awaitStopped(controller)
            assertTrue(controller.isCompleted.value)
            waitFor { starts.get() >= 2 && stops.get() == starts.get() }
        } finally { ScreenInView.foreground = false; controller.close() }
    }

    /** 앞 테스트의 엔진이 늦게 놓은 hold가 남아 있으면 첫 hold가 플랫폼을 부르지 않으므로 기다린다. */
    private suspend fun awaitNoKeepAwakeHolders() {
        val holders = KeepAwake::class.java.getDeclaredField("holders").apply { isAccessible = true }
        waitFor { holders.getInt(KeepAwake) == 0 }
    }

    @Test fun keepsThePcAwakeOnlyWhileDeleting() = runBlocking {
        awaitNoKeepAwakeHolders()
        val starts = AtomicInteger()
        val stops = AtomicInteger()
        KeepAwake.platform = { starts.incrementAndGet(); AutoCloseable { stops.incrementAndGet() } }
        val blocked = Blocked()
        val controller = controllerFor(blocked.fake)
        try {
            controller.start()
            blocked.awaitReached()
            waitFor { starts.get() == 1 }
            assertEquals(0, stops.get())
            controller.stopDeletion()
            blocked.release.countDown()
            awaitStopped(controller)
            waitFor { stops.get() == 1 }
            assertEquals(1, starts.get())
        } finally { controller.close() }
    }

    @Test fun restartNotifiesOnlyARunThatWasCutOff() {
        val running = StopTrace("tester", 1L)
        assertTrue(notifiesStopOnRestart(running, deleting = false, appInFront = false))
        assertFalse(notifiesStopOnRestart(running.copy(running = false), deleting = false, appInFront = false))
        assertFalse(notifiesStopOnRestart(null, deleting = false, appInFront = false))
        assertFalse(notifiesStopOnRestart(running, deleting = true, appInFront = false))
        assertFalse(notifiesStopOnRestart(running, deleting = false, appInFront = true))
    }

    @Test fun fastJobOfTheSameAccountSupersedesTheTrace() {
        val trace = StopTrace("Tester", 1L, running = false)
        assertTrue(stopTraceSupersededByFast(trace, "tester", fastJobActive = true))
        assertFalse(stopTraceSupersededByFast(trace, "tester", fastJobActive = false))
        assertFalse(stopTraceSupersededByFast(trace, "other", fastJobActive = true))
        assertFalse(stopTraceSupersededByFast(null, "tester", fastJobActive = true))
    }

    @Test fun noticeShowsOnlyForTheSameAccountWhenIdle() {
        assertTrue(showsStoppedDeleteNotice("Tester", "tester", deleting = false, ranThisSession = false))
        assertFalse(showsStoppedDeleteNotice(null, "tester", deleting = false, ranThisSession = false))
        assertFalse(showsStoppedDeleteNotice("other", "tester", deleting = false, ranThisSession = false))
        assertFalse(showsStoppedDeleteNotice("tester", null, deleting = false, ranThisSession = false))
        assertFalse(showsStoppedDeleteNotice("tester", "tester", deleting = true, ranThisSession = false))
        assertFalse(showsStoppedDeleteNotice("tester", "tester", deleting = false, ranThisSession = true))
    }
}

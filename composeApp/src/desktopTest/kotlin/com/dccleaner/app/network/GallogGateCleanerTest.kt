package com.dccleaner.app.network

import com.dccleaner.app.runtime.GallogWork
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 진짜 [Cleaner]로 여러 기능의 갤로그 요청이 겹쳐도 한 번에 하나씩, 간격을 두고 나가는지(문을 거치지 않는 경로가 생기면 여기서 잡힌다). */
class GallogGateCleanerTest {
    @Test
    fun overlappingGallogCallsFromCleanerAreSpacedOneByOne() = runBlocking {
        val times = CopyOnWriteArrayList<Long>()
        val dc = FakeDc { request ->
            if (request.url.host == "gallog.dcinside.com") times += System.nanoTime() / 1_000_000
            FakeDc.ok("<html></html>")
        }
        val cleaner = Cleaner()
        FakeDc.attach(cleaner, dc, "tester")
        GallogWork.gapMillis = 100
        GallogWork.startGapMillis = 100
        try {
            // 창으로 돌아올 때 새로고침(내 정보·갤러리 목록 둘)이 한꺼번에 나가는 경우.
            listOf(
                async { runCatching { cleaner.fetchUserInfo() } },
                async { runCatching { cleaner.getGallList("posting") } },
                async { runCatching { cleaner.getGallList("comment") } }
            ).awaitAll()
        } finally {
            GallogWork.gapMillis = 0
            GallogWork.startGapMillis = 0
            FakeDc.close(dc)
        }
        assertEquals(3, times.size, "갤로그 요청 수: ${dc.requests}")
        times.sorted().zipWithNext().forEach { (a, b) -> assertTrue(b - a >= 95, "갤로그 요청 간격: ${b - a}ms") }
    }

    /** 방명록 보내기는 앞 답이 오면 바로 다음 사람에게 간다. 막힌 적 있는 기기에서만 간격을 둔다. 그 뒤 다른 갤로그 읽기는 간격을 지킨다. */
    @Test
    fun guestbookWritesAreNotSpacedUnlessTheDeviceWasBlocked() = runBlocking {
        val times = CopyOnWriteArrayList<Long>()
        val dc = FakeDc { request ->
            times += System.nanoTime() / 1_000_000
            FakeDc.ok(if (request.method == "POST") """{"result":"success"}""" else "<html></html>")
        }
        val cleaner = Cleaner()
        FakeDc.attach(cleaner, dc, "tester")
        val saved = java.io.File.createTempFile("gallog", ".txt")
        GallogWork.gapMillis = 700
        GallogWork.startGapMillis = 700
        GallogWork.guestbookGapMillis = 700
        try {
            repeat(3) { assertEquals(GuestbookSendResult.Sent, cleaner.writeGuestbook("you$it", "안녕")) }
            runCatching { cleaner.getGallList("posting") }
            val gaps = times.zipWithNext { a, b -> b - a }
            assertTrue(gaps[0] < 600 && gaps[1] < 600, "$gaps")
            assertTrue(gaps[2] >= 650, "$gaps")
            times.clear()
            saved.writeText("slow\n\n")
            GallogWork.storeFile = saved
            repeat(2) { cleaner.writeGuestbook("you$it", "안녕") }
            assertTrue(times[1] - times[0] >= 650, "$times")
        } finally {
            GallogWork.storeFile = null
            GallogWork.resetForTest()
            GallogWork.gapMillis = 0
            GallogWork.startGapMillis = 0
            GallogWork.guestbookGapMillis = 0
            saved.delete()
            FakeDc.close(dc)
        }
    }
}

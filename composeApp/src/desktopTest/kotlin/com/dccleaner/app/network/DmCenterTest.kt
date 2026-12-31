package com.dccleaner.app.network

import com.dccleaner.app.dm.*
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.runtime.ScreenInView
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** 디엠이 언제 디시에 요청하는지. 디시는 가짜, 시간은 진짜다. */
class DmCenterTest {
    private val guestbookRequests = AtomicInteger()
    private val dc = FakeDc { request ->
        val url = request.url.toString()
        when {
            "login_box" in url -> FakeDc.ok("""<div id="login_box"><a class="logout">로그아웃</a></div>""")
            "/guestbook" in url -> {
                guestbookRequests.incrementAndGet()
                FakeDc.ok("""<div class="cmt_write_box"><form id="gb_form"><a class="writer_info" href="/tester"></a></form></div><div id="gb_comments"></div>""")
            }
            else -> FakeDc.ok("ok")
        }
    }
    private val dir = Files.createTempDirectory("dm-center").toFile()

    @AfterTest fun close() { DmCenter.setWatching(false); DmCenter.logout(); ScreenInView.foreground = false; FakeDc.close(dc); dir.deleteRecursively() }

    @Test fun nothingIsAskedByItselfWhileTheAppIsDeleting() = runBlocking {
        val cleaner = Cleaner().also { FakeDc.attach(it, dc, ""); assertTrue(it.login("Tester", "pw")) }
        DmCenter.configure(DmStore(dir) { ByteArray(32) }, DesktopDmCurve, idleMillis = 60_000L) { null }
        ScreenInView.foreground = true
        DmCenter.attach(cleaner)
        withTimeout(5_000) { while (DmCenter.myId == null) delay(20) }
        DmCenter.setEnabled(true)
        withTimeout(5_000) { DmCenter.state.first { it.enabled && it.lastCheckedAt > 0 } }
        GallogWork.during {
            withTimeout(5_000) { DmCenter.paused.first { it } }
            val before = guestbookRequests.get()
            DmCenter.setWatching(true); DmCenter.attach(cleaner); DmCenter.checkInBackground { cleaner }
            delay(6_500) // 디엠 화면의 확인 간격(5초)보다 길게
            assertEquals(before, guestbookRequests.get())
            DmCenter.refresh() // 사용자가 누른 것은 한다
            withTimeout(5_000) { while (guestbookRequests.get() == before) delay(20) }
        }
        // 끝나면 간격을 기다리지 않고 바로 확인한다.
        val after = guestbookRequests.get()
        withTimeout(4_000) { while (guestbookRequests.get() == after) delay(20) }
    }

    @Test fun aCancelledReplyWithoutTextIsForgotten() = runBlocking {
        val cleaner = Cleaner().also { FakeDc.attach(it, dc, ""); assertTrue(it.login("Tester", "pw")) }
        DmCenter.configure(DmStore(dir) { ByteArray(32) }, DesktopDmCurve, idleMillis = 60_000L) { null }
        DmCenter.attach(cleaner)
        withTimeout(5_000) { while (DmCenter.myId == null) delay(20) }
        DmCenter.setEnabled(true); DmCenter.send("friend", "안녕")
        suspend fun reply(id: String?) = withTimeout(5_000) { DmCenter.state.first { s -> s.chats.any { it.peer == "friend" && it.draftReply == id } } }
        reply(null); DmCenter.saveDraft("friend", null, "1"); reply("1")
        DmCenter.saveDraft("friend", null, null); reply(null); Unit
    }

    @Test fun siteRecentDcconsAreRead() {
        assertEquals(listOf("62b5df2b"), parseRecentDccons("""{"target":"recent","list":{"detail":[{"package_idx":"1","list_img":"\/\/dcimg5.dcinside.com\/dccon.php?no=62b5df2b"}],"detail_page":1}}"""))
        assertEquals(emptyList(), parseRecentDccons("""{"target":"recent","list":""}""")); assertNull(parseRecentDccons("<html>점검</html>"))
    }

    @Test fun myDcconListIsReadAndAnEmptyOneIsNotAFailure() {
        val packs = parseMyDccons("""{"target":"icon","list":[{"title":"밤우","detail":[{"list_img":"\/\/dcimg5.dcinside.com\/dccon.php?no=62b5df2b"},{"list_img":""}]},{"title":"빈 묶음","detail":[]}],"max_page":0}""")
        assertEquals(listOf(DmDcconPack("밤우", listOf("62b5df2b"))), packs)
        assertEquals(emptyList(), parseMyDccons("""{"list":[]}""")); assertNull(parseMyDccons("<html>점검</html>"))
    }
}

package com.dccleaner.app.dm

import com.dccleaner.app.network.GuestbookSendResult
import com.dccleaner.app.network.WebCleaner
import com.dccleaner.app.network.parseDmPage
import com.dccleaner.app.ui.dm.plainJpeg
import com.dccleaner.app.web.WebPicture
import com.dccleaner.app.web.WebReply
import com.dccleaner.app.web.jpeg
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.*
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

// 디시 대신 답하고, 확장이 받은 요청을 글자로 적어 둔다.
@JsFun("""() => { window.__asked = [];
  window.__dccGM = { xmlHttpRequest: o => { (async () => {
    const fields = o.data instanceof FormData ? await Promise.all([...o.data.entries()].map(async ([k, v]) => k + '=' + (typeof v === 'string' ? v : v.name + ',' + v.type + ',' + v.size))) : [];
    window.__asked.push([o.method, o.url, o.headers['User-Agent'] ? 'pc' : '', ...fields].join(' '));
    o.onload({ status: 200, responseURL: o.url, response: o.method === 'GET' ? '<input type="hidden" name="_GALLTYPE_" value="MI"><input type="hidden" name="gallery_no" value="3430"><input type="hidden" name="r_key" value="abc">' : 'answer' });
  })(); return { abort() {} } } } }""")
private external fun fakeDc()
@JsFun("() => window.__asked.join('\\n')") private external fun asked(): String
@JsFun("(w, h) => { const c = document.createElement('canvas'); c.width = w; c.height = h; const g = c.getContext('2d'); g.fillStyle = '#48f'; g.fillRect(0, 0, w, h); return { w, h, draw: (a, b, q) => Int8Array.from(atob(c.toDataURL('image/jpeg', q).split(',')[1]), x => x.charCodeAt(0)) } }")
private external fun picture(w: Int, h: Int): WebPicture

/** 아이폰 디엠에서만 다른 것: 암호, 기다려야 하는 저장소, 탭 하나만 쓰기, 방명록 읽기. */
class WebDmTest {
    @Test fun theIphoneMakesTheAgreedBytes() = DmVectors.check(WebDmCurve)

    @Test fun theIphoneOpensALockedPhotoInTime() {
        // 640×480이라고 적힌 300KB짜리 JPEG 모양.
        val jpeg = ByteArray(300 * 1024) { (it * 31).toByte() }.also { byteArrayOf(-1, 0xd8.toByte(), -1, 0xc0.toByte(), 0, 17, 8, 1, 0xe0.toByte(), 2, 0x80.toByte(), 3).copyInto(it); byteArrayOf(-1, 0xda.toByte(), 0, 12, 3).copyInto(it, 21) }
        val (key, sealed) = sealPhoto(jpeg); val png = photoPng(sealed)
        val opened = measureTimedValue { openPhoto(DmPhoto(key, "ab".repeat(100), 640, 480), photoFromPng(png)!!) }
        assertContentEquals(jpeg, opened.value); println("사진 열기 ${opened.duration}"); assertTrue(opened.duration < 3.seconds, "${opened.duration}")
    }

    @Test fun theIphoneUploadsThroughTheExtension() = runTest {
        fakeDc()
        assertEquals("answer", WebDm.webPhotos.upload("byung1234", ByteArray(9)))
        assertEquals("POST https://upimg.dcinside.com/upimg_file.php?id=byung1234&r_key=abc pc r_key=abc gall_id=byung1234 gall_no=3430 post_no= upload_ing=N _GALLTYPE_=MI files[]=image.png,image/png,9", asked().lines().last())
    }

    @Test fun aPictureDrawnByTheBrowserIsOneTheOtherAppsOpen() {
        val drawn = picture(64, 48).jpeg(64, 48, 85); assertEquals(64 to 48, jpegSize(plainJpeg(drawn)))
        // 사파리는 촬영 정보(APP1)와 덧글을 붙인다.
        val extra = byteArrayOf(-1, 0xe1.toByte(), 0, 6, 1, 2, 3, 4, -1, 0xfe.toByte(), 0, 3, 9)
        val safari = drawn.copyOf(2) + extra + drawn.copyOfRange(2, drawn.size)
        assertNull(jpegSize(safari)); assertContentEquals(plainJpeg(drawn), plainJpeg(safari))
    }

    /** Userscripts 저장소. 탭끼리 같이 쓴다. */
    private class Gm { val values = HashMap<String, String>(); var broken = false; var keeps = false; var writes = 0; var slow: CompletableDeferred<Unit>? = null }
    private class Tab(private val desk: Desk) : DmTab {
        override var visible = true
        var wanted = true
        override val held get() = desk.holder === this
        override suspend fun take(): Boolean { if (held) return true; if (!wanted || !visible) return false; desk.holder?.wanted = false; desk.holder = this; return true }
        override fun release() { if (held) desk.holder = null }
    }
    private class Desk { var holder: Tab? = null }
    private fun TestScope.store(gm: Gm, tab: Tab) = WebDmStore(tab, { gm.values[it] }, { k, v -> gm.slow?.await(); if (gm.broken) false else { gm.values[k] = v; gm.writes++; true } }, { val no = gm.keeps; gm.slow?.await(); if (no) false else { gm.values.remove(it); true } }, CoroutineScope(coroutineContext))
    private val key = "dcc-dm:alice"

    @Test fun whatIsSavedIsThereAfterReopening() = runTest {
        val gm = Gm(); val desk = Desk(); val first = store(gm, Tab(desk)); first.open("alice"); assertEquals(DmState(), first.load("alice"))
        val state = DmState(enabled = true, chats = listOf(DmChat("bob", nick = "밥", draft = "쓰다 만 \"글\"\n둘째 줄", accepted = true)))
        first.save("alice", state.copy(lastNo = 1)); first.save("alice", state); first.settle()
        assertEquals(1, gm.writes, "여러 번 바뀌면 마지막 것만 적는다")
        val again = store(gm, Tab(desk).also { desk.holder = null }); again.open("alice"); assertEquals(state, again.load("alice"))
    }

    @Test fun aBrokenRecordIsNotReplacedByAnEmptyOne() = runTest {
        val gm = Gm().apply { values[key] = "{망가짐" }; val store = store(gm, Tab(Desk()))
        assertFails { store.open("alice") }; assertFails { store.load("alice") }; assertFails { store.save("alice", DmState()) }
        assertEquals("{망가짐", gm.values[key])
        store.delete("alice"); store.settle(); assertNull(gm.values[key]); store.open("alice"); assertEquals(DmState(), store.load("alice"))
    }

    @Test fun settleWaitsAndTellsWhenSavingFails() = runTest {
        val gm = Gm(); val store = store(gm, Tab(Desk())); store.open("alice"); store.load("alice")
        val gate = CompletableDeferred<Unit>(); gm.slow = gate
        store.save("alice", DmState(lastNo = 1)); val settled = async { store.settle() }
        testScheduler.runCurrent(); assertFalse(settled.isCompleted); gate.complete(Unit); settled.await()
        gm.slow = null; gm.broken = true; store.save("alice", DmState(lastNo = 2)); assertFails { store.settle() }
        gm.broken = false; store.settle(); assertEquals(2L, decodeDmState(gm.values[key]!!).lastNo)
    }

    @Test fun theTabThatLostItsPlaceCannotOverwrite() = runTest {
        val gm = Gm(); val desk = Desk(); val oldTab = Tab(desk); val newTab = Tab(desk)
        val old = store(gm, oldTab); old.open("alice"); old.load("alice"); old.save("alice", DmState(lastNo = 1)); old.settle(); assertFalse(old.open("alice"))
        val new = store(gm, newTab); new.open("alice"); assertEquals(1L, new.load("alice").lastNo); new.save("alice", DmState(lastNo = 2)); new.settle()
        assertFailsWith<DmElsewhere> { old.save("alice", DmState(lastNo = 9)) }; assertFailsWith<DmElsewhere> { old.settle() }; assertFailsWith<DmElsewhere> { old.open("alice") }
        assertEquals(2L, decodeDmState(gm.values[key]!!).lastNo)
        // 그 탭을 다시 누르면 새로 읽고 나서야 고칠 수 있다.
        oldTab.wanted = true; assertTrue(old.open("alice")); assertFailsWith<DmElsewhere> { old.save("alice", DmState(lastNo = 9)) }
        assertTrue(old.open("alice")); assertEquals(2L, old.load("alice").lastNo); old.save("alice", DmState(lastNo = 3)); old.settle()
        // 가려지면 다 적고 자리를 내준다.
        oldTab.visible = false; old.save("alice", DmState(lastNo = 4)); old.rest(); assertNull(desk.holder); assertEquals(4L, decodeDmState(gm.values[key]!!).lastNo)
    }

    @Test fun settleDoesNotPassWhileAnotherWriteIsStillGoing() = runTest {
        val gm = Gm().apply { broken = true }; val store = store(gm, Tab(Desk())); store.open("alice"); store.load("alice")
        store.save("alice", DmState(lastNo = 1)); testScheduler.runCurrent() // 첫 저장이 실패한다
        gm.broken = false; val gate = CompletableDeferred<Unit>(); gm.slow = gate
        store.save("alice", DmState(lastNo = 2)); val settled = async { store.settle() }
        testScheduler.runCurrent(); assertFalse(settled.isCompleted); assertNull(gm.values[key])
        gate.complete(Unit); settled.await(); assertEquals(2L, decodeDmState(gm.values[key]!!).lastNo)
    }

    /** 멈췄다 깨어나 자리를 빼앗긴 줄 모르는 탭도, 새 탭이 적은 대화를 덮지 못한다. */
    @Test fun aTabThatStillThinksItHoldsThePlaceCannotOverwrite() = runTest {
        val gm = Gm(); val store = store(gm, Tab(Desk())); store.open("alice"); store.load("alice"); store.save("alice", DmState(lastNo = 1)); store.settle()
        gm.values[key] = encodeDmState(DmState(lastNo = 7))
        store.save("alice", DmState(lastNo = 2)); assertFailsWith<DmElsewhere> { store.settle() }; assertEquals(7L, decodeDmState(gm.values[key]!!).lastNo)
        assertTrue(store.open("alice")); assertEquals(7L, store.load("alice").lastNo)
    }

    /** 답 없는 저장이 늦게 닿아도 내가 적은 것으로 알아보고, 그 뒤의 글을 버리지 않는다. */
    @Test fun aLateWriteOfMyOwnDoesNotDropTheNextOne() = runTest {
        val gm = Gm(); val store = store(gm, Tab(Desk())); store.open("alice"); store.load("alice"); store.save("alice", DmState(lastNo = 1)); store.settle()
        gm.slow = CompletableDeferred(); store.save("alice", DmState(lastNo = 2)); testScheduler.advanceTimeBy(10_001); testScheduler.runCurrent()
        store.save("alice", DmState(lastNo = 3)); testScheduler.advanceTimeBy(10_001); testScheduler.runCurrent()
        gm.slow = null; gm.values[key] = encodeDmState(DmState(lastNo = 2)) // 앞의 것만 늦게 닿았다
        store.settle(); assertEquals(3L, decodeDmState(gm.values[key]!!).lastNo)
    }

    @Test fun deletingWhileASaveFailsDoesNotBringTheChatsBack() = runTest {
        val gm = Gm(); val store = store(gm, Tab(Desk())); store.open("alice"); store.load("alice"); store.save("alice", DmState(lastNo = 1)); store.settle()
        val gate = CompletableDeferred<Unit>(); gm.slow = gate; store.save("alice", DmState(lastNo = 2)); testScheduler.runCurrent()
        store.delete("alice"); gm.broken = true; gate.complete(Unit); store.settle(); assertNull(gm.values[key])
        gm.broken = false; store.save("alice", DmState(enabled = true)); store.settle(); assertEquals(DmState(enabled = true), decodeDmState(gm.values[key]!!))
    }

    @Test fun aFailedDeleteIsNotTakenForAnotherTab() = runTest {
        val gm = Gm(); val store = store(gm, Tab(Desk())); store.open("alice"); store.load("alice"); store.save("alice", DmState(lastNo = 1)); store.settle()
        gm.keeps = true; store.delete("alice"); store.save("alice", DmState(lastNo = 3))
        assertFailsWith<IllegalStateException> { store.settle() }; assertEquals(1L, decodeDmState(gm.values[key]!!).lastNo)
        // 첫 지우기가 늦게 실패해도 두 번째가 지웠으면 오류가 아니다.
        val gate = CompletableDeferred<Unit>(); gm.slow = gate; store.delete("alice"); testScheduler.runCurrent(); gm.keeps = false; store.delete("alice"); gate.complete(Unit); store.settle(); assertNull(gm.values[key])
    }

    @Test fun aLateWriteIsStillMineAfterManyFailures() = runTest {
        val gm = Gm(); val store = store(gm, Tab(Desk())); store.open("alice"); store.load("alice"); store.save("alice", DmState(lastNo = 1)); store.settle()
        gm.broken = true; store.save("alice", DmState(lastNo = 2)); testScheduler.runCurrent(); gm.values[key] = encodeDmState(DmState(lastNo = 2)) // 답은 없었지만 닿았다
        for (n in 3L..7L) { store.save("alice", DmState(lastNo = n)); testScheduler.runCurrent() }
        gm.broken = false; store.settle(); assertEquals(7L, decodeDmState(gm.values[key]!!).lastNo)
    }

    @Test fun startingAgainWhileASlowDeleteIsStillGoingIsKept() = runTest {
        val gm = Gm(); val store = store(gm, Tab(Desk())); store.open("alice"); store.load("alice"); store.save("alice", DmState(lastNo = 1)); store.settle()
        store.delete("alice"); store.save("alice", DmState(lastNo = 2)); store.delete("alice"); store.save("alice", DmState(enabled = true)); store.settle()
        assertEquals(DmState(enabled = true), decodeDmState(gm.values[key]!!))
    }

    @Test fun aWokenTabDoesNotBringBackChatsDeletedElsewhere() = runTest {
        val gm = Gm(); val store = store(gm, Tab(Desk())); store.open("alice"); store.load("alice"); store.save("alice", DmState(lastNo = 1)); store.settle()
        gm.values.remove(key); store.save("alice", DmState(lastNo = 2)); assertFailsWith<DmElsewhere> { store.settle() }; assertNull(gm.values[key])
    }

    /** 방명록 두 개짜리 가짜 디시. */
    private class Dc {
        class Post(val no: Long, val owner: String, val writer: String, val memo: String)
        val posts = mutableListOf<Post>(); private var last = 0L
        fun viewOf(me: String, store: WebDmStore) = object : DmGuestbook {
            override suspend fun read(owner: String, page: Int) = DmPage(posts.filter { it.owner == owner && (owner == me || it.writer == me) }.sortedByDescending { it.no }
                .map { DmEntry(it.no, it.writer, "닉", it.memo.replace("\n", " "), it.no * 1000, "h${it.no}") }, false, me, true)
            override suspend fun write(owner: String, memo: String): GuestbookSendResult { store.settle(); posts += Post(++last, owner, me, memo); return GuestbookSendResult.Sent }
            override suspend fun delete(owner: String, post: String): Boolean { store.settle(); return posts.removeAll { "h${it.no}" == post } }
        }
    }

    @Test fun twoIphonesTalkAndNothingGoesOutUnsaved() = runTest {
        var clock = 1_700_000_000_000L
        val dc = Dc(); val gmA = Gm(); val storeA = store(gmA, Tab(Desk())); storeA.open("alice"); val storeB = store(Gm(), Tab(Desk())); storeB.open("bob")
        val a = DmEngine("alice", dc.viewOf("alice", storeA), storeA, WebDmCurve) { clock }; val b = DmEngine("bob", dc.viewOf("bob", storeB), storeB, WebDmCurve) { clock }
        a.enable(); b.enable(); a.queue("bob", "안녕 👋")
        // 새 키를 기기에 못 적었으면 디시에 올리지 않는다.
        gmA.broken = true; assertEquals(DmProblem.STORAGE, a.sync()); assertEquals(0, dc.posts.size); gmA.broken = false
        suspend fun round() = repeat(4) { clock += 25_000; assertEquals(DmProblem.NONE, a.sync()); assertEquals(DmProblem.NONE, b.sync()) }
        clock += 11 * 60_000; round(); b.accept("alice"); b.markRead("alice"); b.queue("alice", "가".repeat(DM_MAX_CHARS)); round()
        assertEquals(listOf("안녕 👋", "가".repeat(DM_MAX_CHARS)), a.state.value.chats.single().messages.map { it.text })
        assertEquals(a.state.value.chats.single().safetyNumber, b.state.value.chats.single().safetyNumber)
        storeA.settle(); assertEquals(a.state.value, decodeDmState(gmA.values["dcc-dm:alice"]!!))
    }

    private val page = """<div class="cmt_write_box"><form id="gb_form"><a class="writer_info" href="/Me1"></a></form></div><ul id="gb_comments">
        <li data-no="7" data-headnum="h7"><div class="user_data_list"><a href="/You1/posting"></a></div><span class="nickname"> 닉  네임 </span><span class="date">2026.12.24 09:30:00</span><div class="txt memo">[디시클리너 디엠]<br>DCDM1K.abc</div></li>
        <li data-no="5"><span class="nickname">ㅇㅇ</span><p class="memo">비회원 글</p></li></ul><div class="bottom_paging_box"><em>1</em><a href="?p=2">2</a></div>"""

    @Test fun theGuestbookIsReadLikeTheApp() {
        val read = parseDmPage(page, 1)!!; val entry = read.entries.single()
        assertEquals(listOf(7L, 5L), read.numbers); assertEquals("me1", read.viewer); assertTrue(read.writable && read.hasNext); assertFalse(parseDmPage(page, 2)!!.hasNext)
        assertEquals("you1", entry.writer); assertEquals("닉 네임", entry.nick); assertEquals("h7", entry.post); assertEquals("[디시클리너 디엠] DCDM1K.abc", entry.memo)
        assertEquals(1_798_072_200_000L, entry.at)
        assertNull(parseDmPage("<html>점검</html>", 1)); assertNull(parseDmPage("""<ul id="gb_comments"></ul>""", 1)!!.viewer)
    }

    @Test fun secretWritesAndRefusedDeletesAreJudgedLikeTheApp() = runTest {
        val forms = mutableListOf<String>(); var answer = """{"result":"success"}"""
        val cleaner = WebCleaner("me1", get = { WebReply(200, page, it) }, cookie = { "tok" }, postFrom = { url, form, _ -> forms += "$url|$form"; WebReply(200, answer, url) })
        assertEquals(GuestbookSendResult.Sent, cleaner.writeDmMemo("you1", "글")); assertTrue("is_secret=1" in forms.last())
        assertEquals(true, cleaner.deleteDmPost("me1", "h7")); assertTrue("headnum=h7" in forms.last())
        answer = """{"result":"fail","msg":"권한이 없습니다."}"""; assertEquals(false, cleaner.deleteDmPost("me1", "h7"))
        assertEquals(1, cleaner.readDmPage("me1", 1)!!.entries.size)
    }
}

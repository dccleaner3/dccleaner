package com.dccleaner.app.dm

import com.dccleaner.app.network.GuestbookSendResult
import java.nio.file.Files
import kotlin.test.*
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking

/** 방명록만 가짜로 두고 두 사람의 앱을 실제 엔진으로 돌린다. */
@OptIn(ExperimentalStdlibApi::class)
class DmEngineTest {
    private class FakeDc {
        class Post(val no: Long, val owner: String, val writer: String, val memo: String)
        val posts = mutableListOf<Post>()
        val closed = mutableSetOf<String>()
        val loggedOut = mutableSetOf<String>()
        /** 지워진 글 번호. [posts]에는 남겨 두어 모두 몇 번 썼는지 센다. */
        val gone = mutableSetOf<Long>()
        var reads = 0
        /** 한 번만 빈 목록을 준다 / 읽히지 않는 방명록 / 지우기 답이 오지 않는 글. */
        var emptyOnce = false
        var emptyPage = 0
        /** "guest"의 글은 작성자 링크가 없는 비회원 글이다. */
        var guests = false
        var beforeRead: (Int) -> Unit = {}
        val dead = mutableSetOf<String>()
        var mute: Long? = null
        fun left(owner: String) = posts.filter { it.owner == owner && it.no !in gone && "DCDM1M" in it.memo }
        /** 다음 쓰기의 답을 바꾼다. 둘째 값은 그래도 글이 올라갔는지. */
        var nextWrite: Pair<GuestbookSendResult, Boolean>? = null
        fun viewOf(me: String) = object : DmGuestbook {
            override suspend fun read(owner: String, page: Int): DmPage? {
                reads++
                if (owner in dead) return null
                beforeRead(page)
                if (page == emptyPage) { emptyPage = 0; return DmPage(emptyList(), false, me, true) }
                if (emptyOnce && owner != me) { emptyOnce = false; return DmPage(emptyList(), false, me, true) }
                val out = me in loggedOut
                val all = posts.filter { it.owner == owner && it.no !in gone && !out && (owner == me || it.writer == me) }.sortedByDescending { it.no }
                val shown = all.drop((page - 1) * 20).take(20).map { DmEntry(it.no, it.writer, "닉$${it.writer}", it.memo.replace("\n", " "), it.no * 1000, "h${it.no}") }
                if (guests) return DmPage(shown.filter { it.writer != "guest" }, all.size > page * 20, me, true, shown.map { it.no })
                return DmPage(shown, all.size > page * 20, me.takeIf { !out && (owner == me || owner !in closed) }, owner == me || owner !in closed)
            }
            override suspend fun write(owner: String, memo: String): GuestbookSendResult {
                assertTrue(memo.length <= 1000, "방명록 한도 ${memo.length}")
                if (owner in closed) return GuestbookSendResult.Failed(GuestbookSendResult.RECIPIENT_REFUSED_REASON, true)
                val (answer, stored) = nextWrite ?: (GuestbookSendResult.Sent to true)
                nextWrite = null
                if (stored) posts += Post(posts.size + 1L, owner, me, memo)
                return answer
            }
            override suspend fun delete(owner: String, post: String): Boolean? {
                val found = posts.firstOrNull { "h${it.no}" == post && it.owner == owner && it.no !in gone && (owner == me || it.writer == me) } ?: return false
                return if (found.no == mute) null else gone.add(found.no)
            }
        }
    }

    private val dir = Files.createTempDirectory("dm-test").toFile()
    private val fileKey = ByteArray(32) { 7 }
    @AfterTest fun clean() { dir.deleteRecursively() }
    private var folder = 0
    private var clock = 1_700_000_000_000L
    private fun engine(dc: FakeDc, id: String, name: String = "d${folder++}") =
        DmEngine(id, dc.viewOf(id), DmStore(dir.resolve(name)) { fileKey }, DesktopDmCurve) { clock }
    private fun DmEngine.chat(peer: String) = state.value.chats.first { it.peer == peer }
    private fun DmEngine.texts(peer: String) = chat(peer).messages.filter { !it.notice }.map { it.text }
    private fun syncAll(vararg engines: DmEngine) = runBlocking { repeat(4) { clock += 25_000; engines.forEach { assertEquals(DmProblem.NONE, it.sync()) } } }

    private val day = 86_400L
    @Test fun timedMessagesDisappearFromBothSidesAfterSendingAndReading() {
        val (dc, a, b) = acquainted(); b.markRead("alice"); syncAll(a, b)
        val kept = b.texts("alice")
        a.setTimer("bob", day); a.queue("bob", "사라질 글"); a.queue("bob", "사라질 답장", a.chat("bob").messages.first().id); syncAll(a, b)
        assertEquals(day, b.chat("alice").timer); assertTrue(b.chat("alice").messages.any { it.notice && "1일" in it.text })
        assertEquals(kept + listOf("사라질 글", "사라질 답장"), b.texts("alice")); assertNotNull(b.chat("alice").messages.last { !it.notice }.replyTo)
        clock += day * 1000 + 100_000; a.expire(); b.expire()
        assertFalse("사라질 글" in a.texts("bob")); assertTrue("사라질 글" in b.texts("alice"), "안 읽은 글은 남는다")
        b.markRead("alice"); clock += day * 1000 - 1; b.expire(); assertTrue("사라질 글" in b.texts("alice"))
        clock += 1; b.expire(); assertEquals(kept, b.texts("alice"))
        syncAll(a, b); assertEquals(kept, b.texts("alice")); runBlocking { repeat(6) { b.cleanOne() } }; assertEquals(0, dc.left("bob").size)
        // 답하는 쪽도 같은 시간을 쓰고, 끄면 다시 남는다.
        b.queue("alice", "나도 사라져"); syncAll(b, a); assertEquals(day, a.chat("bob").messages.last { !it.notice }.ttl)
        b.setTimer("alice", 0); b.queue("alice", "이건 남아"); syncAll(b, a); assertEquals(0, a.chat("bob").timer); assertEquals(0, a.chat("bob").messages.last { !it.notice }.ttl)
    }

    @Test fun timersChangedAtTheSameTimeEndUpEqual() {
        val (_, a, b) = acquainted()
        a.setTimer("bob", day); clock += 5; b.setTimer("alice", 7 * day); syncAll(a, b)
        assertEquals(7 * day, a.chat("bob").timer); assertEquals(7 * day, b.chat("alice").timer)
        // 상대 시계가 빨라도 나중에 바꾼 것이 이긴다.
        a.setTimer("bob", 0); syncAll(a, b); assertEquals(0, b.chat("alice").timer)
        // 이리저리 바꾸면 마지막 것만 간다.
        a.setTimer("bob", day); a.setTimer("bob", 30 * day); assertEquals(1, a.chat("bob").ops.size); assertEquals(1, a.chat("bob").messages.takeLast(2).count { "30" in it.text || "1달" in it.text })
        syncAll(a, b); assertEquals(30 * day, b.chat("alice").timer)
    }

    @Test fun strangersAreIgnoredWhenOnlyMyChatsAreAllowed() {
        val dc = FakeDc(); val a = engine(dc, "alice"); val b = engine(dc, "bob"); val c = engine(dc, "carol"); a.enable(); b.enable(); c.enable()
        b.setOnlyMine(true); a.queue("bob", "모르는 사람"); syncAll(a, b); assertTrue(b.state.value.chats.isEmpty()); assertEquals(0, dc.posts.count { it.writer == "bob" })
        b.queue("carol", "내가 건 말"); syncAll(b, c); c.queue("bob", "답"); syncAll(c, b); assertEquals("답", b.texts("carol").last())
        b.setOnlyMine(false); clock += 11 * 60_000; a.queue("bob", "다시"); syncAll(a, b); assertEquals(listOf("모르는 사람", "다시"), b.texts("alice"))
    }

    @Test fun requestsAlreadyHereStopTooAndTheirTimersDoNotRun() {
        val dc = FakeDc(); val a = engine(dc, "alice"); val b = engine(dc, "bob"); a.enable(); b.enable()
        a.queue("bob", "안녕"); a.setTimer("bob", day); a.queue("bob", "하루짜리"); syncAll(a, b); b.markRead("alice")
        clock += 2 * day * 1000; b.expire(); assertTrue("하루짜리" in b.texts("alice"), "받아들이기 전에는 세지 않는다"); assertTrue(b.state.value.trash.isEmpty())
        b.accept("alice"); clock += day * 1000; b.expire(); assertFalse("하루짜리" in b.texts("alice"))
        val c = engine(dc, "carol"); c.enable(); c.queue("bob", "첫 요청"); syncAll(c, b); b.setOnlyMine(true)
        c.queue("bob", "또 요청"); syncAll(c, b); assertEquals(listOf("첫 요청"), b.texts("carol"))
        c.deleteMessage("bob", c.chat("bob").messages.first { it.text == "첫 요청" }.id); syncAll(c, b); assertFalse("첫 요청" in b.texts("carol"), "지운 글은 요청에서도 사라진다")
    }

    @Test fun aHiddenKeyDoesNotBecomeARequestAfterClosingRequests() {
        val dc = FakeDc(); val a = engine(dc, "alice"); val b = engine(dc, "bob"); a.enable(); b.enable()
        a.queue("bob", "안녕"); runBlocking { a.sync(); b.sync() }; b.setOnlyMine(true)
        a.setTimer("bob", day); syncAll(a, b); assertTrue(b.state.value.chats.all { it.messages.isEmpty() })
    }

    @Test fun aChatStaysInTheListAfterEverythingExpires() {
        val (_, a, b) = acquainted(); a.setTimer("bob", day); syncAll(a, b); a.clearChat("bob")
        a.queue("bob", "하루 뒤 사라져요"); syncAll(a, b); clock += 2 * day * 1000; a.expire()
        assertEquals(listOf(true), a.chat("bob").messages.map { it.notice }); assertTrue(a.chat("bob").messages.single().at < clock - day * 1000, "목록 위로 올라오지 않는다"); a.expire(); assertEquals(1, a.chat("bob").messages.size)
    }

    @Test fun aDcconKeepsTheDraft() {
        val (_, a, _) = acquainted(); a.saveDraft("bob", "쓰던 글"); a.queueDccon("bob", "62b5df2be09d3ca567b1c5bc12d46b39"); assertEquals("쓰던 글", a.chat("bob").draft)
    }

    @Test fun chatSettingsSurviveARestart() {
        val dc = FakeDc(); val a = engine(dc, "alice", "same"); a.enable(); a.saveDraft("bob", "대화 없음"); assertTrue(a.state.value.chats.isEmpty())
        a.queue("bob", "글"); a.setPinned("bob", true); a.setMuted("bob", true); a.saveDraft("bob", "쓰다 만 글"); a.setTimer("bob", day); a.setOnlyMine(true); a.setShowNick(true)
        a.queue("carol", "글"); a.saveDraft("carol", "보낼 글"); a.queue("carol", "보낼 글"); assertEquals("", a.chat("carol").draft)
        a.saveDraft("bob", null, "답하던 글"); assertEquals("쓰다 만 글", a.chat("bob").draft)
        a.saveDraft("carol", "답장", "1"); a.queueDccon("carol", "62b5df2be09d3ca567b1c5bc12d46b39", "1"); assertEquals("답장", a.chat("carol").draft); assertNull(a.chat("carol").draftReply)
        assertEquals(a.state.value, engine(dc, "alice", "same").state.value)
        assertEquals("답하던 글", a.chat("bob").draftReply)
        a.clearChat("bob"); assertEquals("", a.chat("bob").draft); assertNull(a.chat("bob").draftReply); assertFalse(a.chat("bob").pinned); assertEquals(1, a.chat("bob").ops.size)
    }

    @Test fun inviteLinksGiveOnlyAnId() {
        assertEquals("sample00", dmPeerId(dmInviteLink("sample00"))); assertEquals("sample00", dmPeerId(" dccleaner://dm/Sample00 ")); assertEquals("sample00", dmInviteId("dccleaner://dm/sample00/"))
        for (bad in listOf("dccleaner://dm/", "dccleaner://pay/sample00", "https://gallog.dcinside.com/sample00", "dccleaner://dm/a b", "sample00")) assertNull(dmInviteId(bad), bad)
    }

    @Test fun x25519AndHkdfMatchTheRfcs() {
        // RFC 7748 5.2 첫 벡터
        val alice = "a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"
        val u = "e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c"
        assertEquals("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552", DesktopDmCurve.shared(alice.hexToByteArray(), u.hexToByteArray()).toHexString())
        // RFC 5869 A.1의 앞 32바이트
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf",
            hkdf32(ByteArray(22) { 0x0b }, "000102030405060708090a0b0c".hexToByteArray(), "f0f1f2f3f4f5f6f7f8f9".hexToByteArray()).toHexString())
    }

    @Test fun firstMessageWaitsForTheKeyThenEverythingArrivesInOrder() {
        val dc = FakeDc(); val a = engine(dc, "alice"); val b = engine(dc, "bob")
        a.enable(); b.enable()
        a.queue("bob", "첫 글"); a.queue("bob", "둘째 글")
        runBlocking { a.sync() }
        assertEquals(1, dc.posts.size) // 키만 나갔다
        assertTrue(a.chat("bob").messages.all { it.state == DmSendState.WAITING })
        syncAll(b, a)
        assertEquals(listOf("첫 글", "둘째 글"), b.texts("alice"))
        assertFalse(b.chat("alice").accepted); assertEquals(1, b.state.value.requests.size)
        assertTrue(a.chat("bob").messages.all { it.state == DmSendState.SENT })
        b.queue("alice", "답장 🙂"); syncAll(b, a)
        assertEquals("답장 🙂", a.texts("bob").last()); assertEquals(1, a.chat("bob").unread)
        assertEquals(a.chat("bob").safetyNumber, b.chat("alice").safetyNumber); assertNotNull(a.chat("bob").safetyNumber)
        assertTrue(dc.posts.none { "첫 글" in it.memo || "답장" in it.memo })
        val quiet = dc.posts.size; syncAll(a, b); assertEquals(quiet, dc.posts.size) // 키를 서로 끝없이 주고받지 않는다
    }

    @Test fun longKoreanMessageIsSplitAndJoined() {
        val dc = FakeDc(); val a = engine(dc, "alice"); val b = engine(dc, "bob"); a.enable(); b.enable()
        val text = "가나다라마바사아자차🙂🙂".repeat(80).take(DM_MAX_CHARS)
        a.queue("bob", text); syncAll(a, b)
        assertEquals(listOf(text), b.texts("alice"))
    }

    @Test fun resendAfterAnUnknownAnswerShowsTheMessageOnce() {
        val dc = FakeDc(); val a = engine(dc, "alice"); val b = engine(dc, "bob"); a.enable(); b.enable()
        a.queue("bob", "하나"); syncAll(a, b)
        a.queue("bob", "둘"); dc.nextWrite = GuestbookSendResult.Unknown() to true
        syncAll(a, b)
        assertEquals(listOf("하나", "둘"), b.texts("alice"))
        assertEquals(DmSendState.SENT, a.chat("bob").messages.last().state)
    }

    @Test fun loggedOutPageIsNotTakenAsNoNews() {
        val dc = FakeDc(); val a = engine(dc, "alice"); val b = engine(dc, "bob"); a.enable(); b.enable()
        a.queue("bob", "안녕"); syncAll(a, b)
        val before = b.state.value.lastNo
        a.queue("bob", "놓치면 안 되는 글"); runBlocking { a.sync() }
        dc.loggedOut += "bob"
        assertEquals(DmProblem.LOGIN, runBlocking { b.sync() }); assertEquals(before, b.state.value.lastNo)
        dc.loggedOut -= "bob"; syncAll(b)
        assertEquals("놓치면 안 되는 글", b.texts("alice").last())
    }

    @Test fun closedGuestbookFailsWithTheReason() {
        val dc = FakeDc(); dc.closed += "bob"; val a = engine(dc, "alice"); a.enable()
        a.queue("bob", "안녕"); syncAll(a)
        assertEquals(DmSendState.FAILED, a.chat("bob").messages.single().state); assertEquals(DmEngine.PEER_CLOSED, a.chat("bob").problem)
        dc.closed -= "bob"; a.retry("bob", a.chat("bob").messages.single().id); runBlocking { a.sync() }
        assertEquals(1, dc.posts.size)
    }

    @Test fun secondDeviceDoesNotAnswerWithAnotherKey() {
        val dc = FakeDc(); val a = engine(dc, "alice"); val phone = engine(dc, "bob"); val pc = engine(dc, "bob")
        listOf(a, phone, pc).forEach { it.enable() }
        a.queue("bob", "안녕"); syncAll(a, phone, pc)
        assertEquals(listOf("안녕"), phone.texts("alice")); assertTrue(pc.chat("alice").otherDevice)
        assertEquals(1, dc.posts.count { it.writer == "bob" })
        pc.takeOver("alice"); syncAll(pc, a)
        a.queue("bob", "PC로"); syncAll(a, pc)
        assertEquals("PC로", pc.texts("alice").last())
    }

    @Test fun reinstalledPeerReconnectsAndAVerifiedChatWaitsForTheUser() {
        val dc = FakeDc(); val a = engine(dc, "alice"); val b = engine(dc, "bob"); a.enable(); b.enable()
        a.queue("bob", "안녕"); syncAll(a, b); a.setVerified("bob", true)
        val b2 = engine(dc, "bob"); b2.enable(); b2.queue("alice", "새 폰이야"); syncAll(b2, a)
        assertEquals("새 폰이야", a.texts("bob").last())
        assertFalse(a.chat("bob").verified); assertTrue(a.chat("bob").holdForNewKey)
        a.queue("bob", "정말 너야?"); syncAll(a, b2); assertEquals(DmSendState.WAITING, a.chat("bob").messages.last().state)
        a.acceptNewKey("bob"); syncAll(a, b2); assertEquals("정말 너야?", b2.texts("alice").last())
    }

    @Test fun blockedAndTamperedPostsAreIgnoredAndDisabledDoesNothing() {
        val dc = FakeDc(); val a = engine(dc, "alice"); val b = engine(dc, "bob"); a.enable()
        a.queue("bob", "안녕"); syncAll(a, b); assertEquals(1, dc.posts.size) // 디엠을 안 켠 사람의 앱은 답하지 않는다
        b.enable(); syncAll(b, a)
        val real = dc.posts.last { it.owner == "bob" }
        // 다른 사람이 같은 암호문을 옮겨 붙이거나 한 글자를 바꿔도 읽히지 않는다.
        dc.posts += FakeDc.Post(dc.posts.size + 1L, "bob", "mallory", real.memo)
        dc.posts += FakeDc.Post(dc.posts.size + 1L, "bob", "alice", real.memo.dropLast(4) + "AAAA")
        syncAll(b); assertEquals(listOf("안녕"), b.texts("alice")); assertTrue(b.state.value.chats.none { it.peer == "mallory" && it.messages.isNotEmpty() })
        b.setBlocked("alice", true); a.queue("bob", "차단됐나"); syncAll(a, b); assertEquals(listOf("안녕"), b.texts("alice"))
    }

    @Test fun stateSurvivesRestartAndABrokenFileIsKept() {
        val dc = FakeDc(); val a = engine(dc, "alice", "same"); val b = engine(dc, "bob"); a.enable(); b.enable()
        a.queue("bob", "안녕"); syncAll(a, b)
        val again = engine(dc, "alice", "same"); assertEquals(a.state.value, again.state.value)
        val file = dir.resolve("same").listFiles()!!.single(); assertFalse("안녕" in file.readText())
        val broken = file.readBytes().also { it[40] = (it[40] + 1).toByte() }; file.writeBytes(broken)
        assertFails { engine(dc, "alice", "same") }; assertContentEquals(broken, file.readBytes())
    }

    private fun later(minutes: Int) { clock += minutes * 60_000L }
    private fun pair(): Triple<FakeDc, DmEngine, DmEngine> { val dc = FakeDc(); return Triple(dc, engine(dc, "alice").apply { enable() }, engine(dc, "bob").apply { enable() }) }

    @Test fun refusedKeyReplyIsRetriedAndConnectsOnceMyGuestbookOpens() {
        val (dc, a, b) = pair()
        dc.closed += "alice"; a.queue("bob", "안녕"); syncAll(a, b)
        assertEquals(0, dc.posts.count { it.owner == "alice" })
        dc.closed -= "alice"; later(31); syncAll(b, a)
        assertEquals(listOf("안녕"), b.texts("alice"))
    }

    @Test fun sendingAgainAsksAgainWhenTheFirstRequestWasMissed() {
        val dc = FakeDc(); val a = engine(dc, "alice"); a.enable()
        a.queue("bob", "하나"); syncAll(a)
        repeat(61) { dc.posts += FakeDc.Post(dc.posts.size + 1L, "bob", "stranger$it", "그냥 방명록") }
        val b = engine(dc, "bob"); b.enable(); syncAll(b, a); assertTrue(b.state.value.chats.isEmpty())
        later(11); a.queue("bob", "둘"); syncAll(a, b)
        assertEquals(listOf("하나", "둘"), b.texts("alice"))
    }

    @Test fun unknownAnswersNeverFloodTheOtherGuestbook() {
        // 글이 올라가지 않은 때: 몇 번만 해 보고 실패로 알린다.
        val dc = FakeDc(); val a = engine(dc, "alice"); a.enable(); a.queue("bob", "안녕")
        var writes = 0
        repeat(200) { if (dc.nextWrite == null) { writes++; dc.nextWrite = GuestbookSendResult.Unknown() to false }; runBlocking { a.sync() }; later(5) }
        assertTrue(writes <= DmEngine.MAX_TRIES + 1, "$writes"); assertEquals(DmSendState.FAILED, a.chat("bob").messages.single().state)
        // 실제로는 올라간 때: 한 번만 쓰고 이어진다.
        val (dc2, c, d) = pair(); c.queue("bob", "안녕"); dc2.nextWrite = GuestbookSendResult.Unknown() to true
        repeat(5) { syncAll(c, d); later(5) }
        assertEquals(1, dc2.posts.count { it.owner == "bob" && "DCDM1K" in it.memo }); assertEquals(listOf("안녕"), d.texts("alice"))
    }

    @Test fun afterTheKeyReplyFailsTheKeyGoesBeforeTheNextMessage() {
        val (dc, a, b) = pair(); a.queue("bob", "안녕"); syncAll(a, b)
        val b2 = engine(dc, "bob"); b2.enable(); b2.queue("alice", "새 폰"); runBlocking { b2.sync() }
        dc.nextWrite = GuestbookSendResult.Failed("잠시 후 다시 해 주세요", true) to false
        a.queue("bob", "받았어?"); runBlocking { a.sync() }
        assertEquals(DmSendState.FAILED, a.chat("bob").messages.last { it.mine }.state)
        a.retry("bob", a.chat("bob").messages.last { it.mine }.id); syncAll(a, b2)
        assertEquals("받았어?", b2.texts("alice").last()); assertEquals("새 폰", a.texts("bob").last { it != "받았어?" })
    }

    @Test fun theOldDeviceSaysTheChatMovedAndDoesNotTakeItBack() {
        val (dc, a, phone) = pair(); a.queue("bob", "안녕"); syncAll(a, phone); phone.accept("alice")
        val pc = engine(dc, "bob"); pc.enable(); syncAll(pc)
        pc.takeOver("alice"); assertNotNull(pc.chat("alice").safetyNumber)
        syncAll(pc, a, phone); a.queue("bob", "PC로 가는 글"); syncAll(a, pc, phone)
        assertEquals("PC로 가는 글", pc.texts("alice").last()); assertFalse(pc.chat("alice").otherDevice); assertTrue(phone.chat("alice").otherDevice)
        assertEquals(pc.chat("alice").safetyNumber, a.chat("bob").safetyNumber)
        val quiet = dc.posts.size; later(60); syncAll(a, pc, phone); assertEquals(quiet, dc.posts.size)
    }

    @Test fun deletingDuringACheckStaysDeletedAndOldPostsDoNotComeBack() {
        val (dc, a, b) = pair(); a.queue("bob", "안녕"); syncAll(a, b)
        b.clearChat("alice"); val old = dc.posts.last { it.owner == "bob" }
        dc.posts += FakeDc.Post(dc.posts.size + 1L, "bob", "alice", old.memo); syncAll(b)
        assertTrue(b.texts("alice").isEmpty())
        val slow = object : DmGuestbook {
            override suspend fun read(owner: String, page: Int): DmPage? { kotlinx.coroutines.delay(300); return dc.viewOf("bob").read(owner, page) }
            override suspend fun write(owner: String, memo: String) = dc.viewOf("bob").write(owner, memo)
            override suspend fun delete(owner: String, post: String) = dc.viewOf("bob").delete(owner, post)
        }
        val c = DmEngine("bob", slow, DmStore(dir.resolve("slow")) { fileKey }, DesktopDmCurve); c.enable()
        runBlocking {
            val sync = async { c.sync() }; kotlinx.coroutines.delay(50); c.deleteEverything()
            assertEquals(DmProblem.NONE, sync.await()); assertEquals(DmState(), c.state.value)
        }
        assertTrue(dir.resolve("slow").listFiles().orEmpty().isEmpty())
    }

    @Test fun oneStrangerCannotUseUpRepliesOrRequests() {
        val dc = FakeDc(); val b = engine(dc, "bob"); b.enable()
        fun key(writer: String) { dc.posts += FakeDc.Post(dc.posts.size + 1L, "bob", writer, keyMemo(DesktopDmCurve.publicOf(DesktopDmCurve.newPrivate()), null)) }
        repeat(40) { key("mallory"); syncAll(b) }
        assertEquals(DmEngine.MAX_CHAT_REPLIES, dc.posts.count { it.owner == "mallory" })
        key("friend"); syncAll(b); assertEquals(1, dc.posts.count { it.owner == "friend" })
        repeat(110) { key("crowd$it"); if (it % 15 == 0) syncAll(b) }
        syncAll(b); assertTrue(b.state.value.chats.any { it.peer == "crowd109" }); assertTrue(b.state.value.chats.size <= 101)
    }

    @Test fun brokenSecureStoreIsReportedNotThrown() {
        val dc = FakeDc(); var broken = false; var bad = false
        val store = DmStore(dir.resolve("bad")) { if (broken) error("keychain") else fileKey }
        broken = true
        val a = DmEngine("alice", dc.viewOf("alice"), store, DesktopDmCurve)
        try { a.enable() } catch (_: IllegalStateException) { bad = true }
        assertTrue(bad); assertFalse(a.state.value.enabled)
        broken = false; a.enable(); dir.resolve("bad").deleteRecursively(); dir.resolve("bad").writeText("폴더 대신 파일")
        assertEquals(DmProblem.STORAGE, runBlocking { a.sync() })
    }

    @Test fun aKeyThatChangedWhileBlockedStillConnectsAfterUnblocking() {
        val (dc, a, b) = pair(); a.queue("bob", "안녕"); syncAll(a, b); b.queue("alice", "응"); syncAll(b, a)
        a.setBlocked("bob", true)
        val b2 = engine(dc, "bob"); b2.enable(); b2.queue("alice", "새 폰"); syncAll(b2, a)
        assertEquals(listOf("안녕", "응"), a.texts("bob"))
        val quiet = dc.posts.count { it.writer == "alice" }; later(60); syncAll(a); assertEquals(quiet, dc.posts.count { it.writer == "alice" })
        a.setBlocked("bob", false); a.queue("bob", "풀었어"); syncAll(a, b2)
        assertEquals("풀었어", b2.texts("alice").last())
    }

    @Test fun messagesThePeerMayHaveLostAreNotShownAsSent() {
        val (dc, a, b) = pair(); a.queue("bob", "안녕"); syncAll(a, b); b.accept("alice"); b.markRead("alice"); b.queue("alice", "응"); syncAll(b, a)
        a.queue("bob", "못 볼 글"); runBlocking { a.sync() }
        val b2 = engine(dc, "bob"); b2.enable(); b2.queue("alice", "새 폰"); syncAll(b2, a)
        val lost = a.chat("bob").messages.single { it.state == DmSendState.FAILED }
        assertEquals("못 볼 글", lost.text); assertEquals(DmEngine.MAYBE_LOST, lost.failReason)
        a.retry("bob", lost.id); syncAll(a, b2); assertEquals("못 볼 글", b2.texts("alice").last())
    }

    @Test fun waitingMessagesTakeThePlaceTheyWereReallySent() {
        val (dc, a, b) = pair(); a.queue("bob", "안녕"); syncAll(a, b)
        b.queue("alice", "먼저 간 글"); runBlocking { b.sync() }
        a.queue("bob", "하나"); a.queue("bob", "둘"); runBlocking { a.sync() }
        assertEquals(listOf("안녕", "먼저 간 글", "하나", "둘"), a.texts("bob"))
        val b2 = engine(dc, "bob"); b2.enable(); b2.queue("alice", "새 폰"); syncAll(b2, a)
        assertEquals(listOf("안녕", "하나", "둘"), a.chat("bob").messages.filter { it.state == DmSendState.FAILED }.map { it.text }) // 안 읽힌 글 모두
    }

    @Test fun blockingStopsTheRestOfTheQueue() {
        val (dc, a, b) = pair(); a.queue("bob", "안녕"); syncAll(a, b)
        lateinit var c: DmEngine
        val real = dc.viewOf("alice")
        c = DmEngine("alice", object : DmGuestbook by real {
            override suspend fun write(owner: String, memo: String) = real.write(owner, memo).also { c.setBlocked("bob", true) }
        }, DmStore(dir.resolve("d0")) { fileKey }, DesktopDmCurve) { clock }
        val before = dc.posts.size
        repeat(4) { c.queue("bob", "글$it") }; runBlocking { c.sync() }
        assertEquals(before + 1, dc.posts.size)
    }

    private fun DmEngine.clean() = runBlocking { while (state.value.trash.isNotEmpty()) cleanOne() }
    private fun DmEngine.look(peer: String) = runBlocking { checkRead(peer); checkRead(peer) } // 두 번 이어서 안 보여야 읽음
    /** 둘이 받아들인 대화. 첫 글까지 읽고 치웠다. */
    private fun talking(): Triple<FakeDc, DmEngine, DmEngine> = pair().also { (_, a, b) ->
        a.queue("bob", "첫 글"); syncAll(a, b); b.accept("alice"); b.markRead("alice"); b.clean()
    }

    @Test fun readMessagesLeaveMyGuestbookAndShowAsReadOnTheOtherSide() {
        val (dc, a, b) = pair(); a.queue("bob", "안녕"); a.queue("bob", "가".repeat(DM_MAX_CHARS)); syncAll(a, b)
        assertEquals(3, dc.left("bob").size) // 짧은 글 1 + 긴 글 2
        b.clean(); a.look("bob")
        assertEquals(3, dc.left("bob").size); assertTrue(a.chat("bob").messages.all { it.state == DmSendState.SENT })
        // 받아들이지 않은 사람의 글은 열어 봐도 읽은 티가 나지 않는다.
        b.markRead("alice"); b.clean(); a.look("bob"); assertEquals(3, dc.left("bob").size)
        dc.posts += FakeDc.Post(dc.posts.size + 1L, "bob", "guest", "그냥 방명록")
        b.accept("alice"); b.clean(); assertEquals(0, dc.left("bob").size)
        // 다른 사람 글은 그대로 있다.
        assertEquals(listOf("그냥 방명록"), dc.posts.filter { it.owner == "bob" && it.no !in dc.gone }.map { it.memo })
        a.look("bob"); assertTrue(a.chat("bob").messages.all { it.state == DmSendState.READ })
        val quiet = dc.reads; a.look("bob"); assertEquals(quiet, dc.reads) // 다 읽혔으면 더 보지 않는다
        assertEquals(listOf("안녕", "가".repeat(DM_MAX_CHARS)), b.texts("alice"))
    }

    @Test fun aHiddenOrBuriedMessageIsNotCalledRead() {
        val (dc, a, b) = talking(); a.queue("bob", "아직 안 읽음"); runBlocking { a.sync() }
        dc.closed += "bob"; a.look("bob"); dc.closed -= "bob"
        dc.loggedOut += "alice"; a.look("bob"); dc.loggedOut -= "alice"
        assertEquals(DmSendState.SENT, a.chat("bob").messages.last().state)
        // 상대 방명록에는 남의 비밀글이 내게 안 보여도 번호는 이어진다. 내 글이 뒤쪽으로 밀려도 끝까지 못 봤으면 읽음이 아니다.
        repeat(80) { dc.posts += FakeDc.Post(dc.posts.size + 1L, "bob", "alice", "다른 글 $it") }
        a.look("bob"); assertEquals(DmSendState.SENT, a.chat("bob").messages.last().state)
        syncAll(b); b.markRead("alice"); b.clean(); b.queue("alice", "답"); syncAll(b, a)
        assertEquals(DmSendState.READ, a.chat("bob").messages.last { it.mine }.state)
    }

    @Test fun aReplyMarksReadWithoutLookingButACrossingOneDoesNot() {
        val (dc, a, b) = talking(); a.queue("bob", "하나"); syncAll(a, b); b.markRead("alice")
        a.queue("bob", "엇갈린 글"); runBlocking { a.sync() }
        b.queue("alice", "답"); runBlocking { b.sync() } // 이 확인에서 "엇갈린 글"도 받지만 아직 안 열었다
        runBlocking { a.sync() }
        val mine = a.chat("bob").messages.filter { it.mine }
        assertEquals(DmSendState.SENT, mine.last().state)
        b.markRead("alice"); b.queue("alice", "이제 봤어"); syncAll(b, a)
        assertTrue(a.chat("bob").messages.filter { it.mine }.all { it.state == DmSendState.READ })
        assertTrue(dc.posts.none { "답" in it.memo })
    }

    @Test fun deletingMyMessageRemovesItOnBothSides() {
        val (dc, a, b) = talking()
        a.queue("bob", "아직 안 받은 글"); runBlocking { a.sync() }; a.deleteMessage("bob", a.chat("bob").messages.last().id); syncAll(a, b)
        assertEquals(listOf("첫 글"), b.texts("alice")); assertEquals(0, b.chat("alice").unread)
        a.queue("bob", "받았지만 안 읽은 글"); a.queue("bob", "남는 글"); syncAll(a, b); assertEquals(2, b.chat("alice").unread)
        a.deleteMessage("bob", a.chat("bob").messages.first { it.text == "받았지만 안 읽은 글" }.id); syncAll(a, b)
        assertEquals(listOf("첫 글", "남는 글"), b.texts("alice")); assertEquals(1, b.chat("alice").unread)
        b.markRead("alice"); b.clean(); a.look("bob")
        a.deleteMessage("bob", a.chat("bob").messages.first { it.text == "첫 글" }.id); syncAll(a, b); b.clean()
        assertEquals(listOf("남는 글"), b.texts("alice")); assertEquals(listOf("남는 글"), a.texts("bob"))
        assertTrue(a.chat("bob").recalls.isEmpty()); assertEquals(0, dc.left("bob").size)
        // 상대가 보낸 글은 못 지우고, 나간 적 없는 글은 아무 요청 없이 없앤다.
        b.queue("alice", "상대 글"); syncAll(b, a); a.deleteMessage("bob", a.chat("bob").messages.last().id); assertEquals("상대 글", a.texts("bob").last())
        dc.closed += "bob"; val before = dc.posts.size; a.queue("bob", "취소"); a.deleteMessage("bob", a.chat("bob").messages.last().id); syncAll(a)
        assertTrue(a.chat("bob").recalls.isEmpty()); assertEquals(before, dc.posts.size)
    }

    @Test fun aDeletionThatCannotReachThePeerIsReported() {
        val (dc, a, b) = talking(); a.queue("bob", "지울 글"); syncAll(a, b); a.deleteMessage("bob", a.chat("bob").messages.last().id)
        dc.closed += "bob"; repeat(20) { syncAll(a); later(10) }
        assertTrue(a.chat("bob").recalls.isEmpty()); assertTrue(a.chat("bob").messages.last().notice)
    }

    @Test fun aFloodBlockKeepsMessagesWaitingAndSendsThemLater() {
        val (dc, a, b) = talking(); a.queue("bob", "막힘"); a.queue("bob", "그다음")
        dc.nextWrite = GuestbookSendResult.Failed("도배로 인해 차단된 IP입니다.") to false
        val before = dc.posts.size
        repeat(20) { assertEquals(DmProblem.FLOODED, runBlocking { a.sync() }) }
        assertEquals(before, dc.posts.size); assertNull(dc.nextWrite); assertTrue(a.chat("bob").messages.takeLast(2).all { it.state == DmSendState.WAITING })
        b.queue("alice", "받기는 된다"); syncAll(b); runBlocking { a.sync() }; assertTrue("받기는 된다" in a.texts("bob"))
        clock += DmEngine.FLOOD_WAIT; syncAll(a, b); assertEquals(listOf("막힘", "그다음"), b.texts("alice").filter { it != "받기는 된다" }.takeLast(2))
        // 처음 거는 말이 계속 막혀도 하루 답 횟수를 다 쓰지 않는다.
        a.queue("carol", "안녕")
        repeat(10) { dc.nextWrite = GuestbookSendResult.Failed("도배로 인해 차단된 IP입니다.") to false; runBlocking { a.sync() }; clock += DmEngine.FLOOD_WAIT }
        dc.nextWrite = null; syncAll(a); assertEquals(1, dc.posts.count { it.owner == "carol" })
    }

    @Test fun manyQuickMessagesAreBundledAndNeverPassTheLimit() {
        val (dc, a, b) = talking(); clock += 70_000
        val times = mutableListOf<Long>(); var count = dc.posts.size
        for (second in 0 until 300) {
            if (second < 120 && second % 3 == 0) a.queue("bob", "글${second / 3}")
            runBlocking { a.sync() }
            repeat(dc.posts.size - count) { times += clock }; count = dc.posts.size
            clock += 1_000
        }
        assertTrue(times.all { t -> times.count { it in t..t + 60_000 } <= 5 }, "$times")
        assertTrue(times.size < 20, "${times.size}"); assertEquals(2, times.count { it <= times[0] + 5_000 })
        syncAll(b); assertEquals(listOf("첫 글") + (0 until 40).map { "글$it" }, b.texts("alice"))
        // 묶인 글에서 하나만 지워도 안 읽은 나머지는 남는다.
        a.deleteMessage("bob", a.chat("bob").messages.last { it.mine }.id); a.queue("bob", "묶음 하나"); a.queue("bob", "묶음 둘"); syncAll(a)
        a.deleteMessage("bob", a.chat("bob").messages.last { it.mine }.id); syncAll(a, b); b.clean()
        assertEquals(listOf("글38", "묶음 하나"), b.texts("alice").takeLast(2)); assertTrue(dc.left("bob").isNotEmpty())
        b.markRead("alice"); b.clean(); assertEquals(0, dc.left("bob").size)
        a.look("bob"); assertTrue(a.chat("bob").messages.filter { it.mine }.all { it.state == DmSendState.READ })
    }

    @Test fun dcconGoesAsItsNumberAndBadOnesAreNotFetched() {
        val (dc, a, b) = talking(); val path = "62b5df2be09d3ca567b1".repeat(9)
        a.queueDccon("bob", path); syncAll(a, b)
        assertEquals(path, b.chat("alice").messages.last().dccon); assertTrue(dc.posts.none { path in it.memo })
        assertFails { a.queueDccon("bob", "../../evil?x=1") }
    }

    @Test fun denseTextGivesTheSameBytesBack() {
        val random = kotlin.random.Random(1)
        for (size in 0..200) random.nextBytes(size).let { assertContentEquals(it, it.dense().undense()) }
        assertNull("".undense()); assertNull(ByteArray(20) { 1 }.dense().dropLast(1).undense())
        assertEquals(1, fitInOneMemo(List(3) { ByteArray(1696).dense() })); assertTrue(messageMemo(List(fitInOneMemo(List(99) { "가".repeat(35) })) { "가".repeat(35) }).length <= 1000)
        assertTrue(ByteArray(1696).dense().length <= 1000 - 8)
        // 메시지 글은 암호만, 예전 판이 제목을 붙여 보낸 글도 그대로 읽는다.
        val sealed = ByteArray(60) { 7 }.also { it[16] = 0; it[17] = 1 }.dense()
        assertEquals("DCDM1M.$sealed\nDCDM1M.$sealed", messageMemo(listOf(sealed, sealed)))
        for (memo in listOf(messageMemo(listOf(sealed, sealed)), "$DM_TITLE\n" + messageMemo(listOf(sealed, sealed)))) assertEquals(2, parseDmMemo(memo).size)
    }

    @Test fun olderSavedChatsStillOpen() {
        val saved = decodeDmState("""{"v":1,"enabled":true,"lastNo":5,"chats":[{"peer":"bob","posted":true,"accepted":true,"messages":[{"id":"x","mine":true,"text":"안녕","at":1,"state":"SENT"}]}]}""")
        assertEquals(-1L, saved.chats.single().peerTopNo); assertTrue(saved.trash.isEmpty()); assertNull(saved.chats.single().messages.single().after)
    }

    @Test fun peerIdFromCodeOrGallogAddress() {
        assertEquals("abc123", dmPeerId(" ABC123 ")); assertEquals("abc123", dmPeerId("https://gallog.dcinside.com/abc123/guestbook"))
        assertNull(dmPeerId("한글 닉네임")); assertNull(dmPeerId(""))
    }

    // 2026-12-24 독립 검증에서 나온 것들.
    @Test fun manyKeysInOnePostCountOnce() {
        val dc = FakeDc(); val b = engine(dc, "bob"); b.enable()
        fun key() = keyMemo(DesktopDmCurve.publicOf(DesktopDmCurve.newPrivate()), null).substringAfterLast("\n")
        dc.posts += FakeDc.Post(1, "bob", "stranger", "$DM_TITLE\n${key()}\n${key()}\n${key()}"); syncAll(b)
        assertTrue(b.chat("stranger").messages.isEmpty()) // 안내 줄 번호가 겹치면 화면이 꺼진다
    }

    @Test fun recallToAGuestbookThatNeverOpensGivesUp() {
        val (dc, a, b) = talking(); a.queue("bob", "지울 글"); syncAll(a, b)
        a.deleteMessage("bob", a.chat("bob").messages.last().id); dc.dead += "bob"
        val before = dc.reads
        repeat(500) { clock += 5_000; runBlocking { a.sync() } }
        assertEquals(5, dc.reads - before - 500); assertTrue(a.chat("bob").recalls.isEmpty()); assertTrue(a.chat("bob").messages.last().notice)
        assertFalse(a.chat("bob").hasOutgoing(clock))
    }

    @Test fun oneEmptyListIsNotTakenAsRead() {
        val (dc, a, _) = talking(); a.queue("bob", "안 읽음"); syncAll(a)
        dc.emptyOnce = true; a.look("bob"); a.look("bob")
        assertEquals(DmSendState.SENT, a.chat("bob").messages.last().state)
    }

    @Test fun messagesNotSeenBecauseOfABlockNeverShowAsRead() {
        val (_, a, b) = talking(); a.queue("bob", "안 연 글"); syncAll(a, b)
        b.setBlocked("alice", true); a.queue("bob", "차단 중 글"); syncAll(a, b)
        b.setBlocked("alice", false); b.clean(); a.look("bob")
        assertTrue(a.chat("bob").messages.takeLast(2).all { it.state == DmSendState.SENT })
        a.queue("bob", "푼 뒤 글"); syncAll(a, b); b.markRead("alice"); b.clean(); b.queue("alice", "답"); syncAll(b, a); a.look("bob")
        assertEquals(mapOf("안 연 글" to DmSendState.READ, "차단 중 글" to DmSendState.SENT, "푼 뒤 글" to DmSendState.READ),
            a.chat("bob").messages.filter { it.mine }.drop(1).associate { it.text to it.state })
    }

    @Test fun oneStuckDeleteDoesNotHoldTheOthers() {
        val (dc, a, b) = talking(); repeat(3) { a.queue("bob", "글$it"); syncAll(a, b) }
        val stuck = dc.left("bob").first().no; dc.mute = stuck; b.markRead("alice"); repeat(10) { runBlocking { b.cleanOne() } }
        assertEquals(listOf(stuck), dc.left("bob").map { it.no })
    }

    @Test fun restartingTheAppKeepsTheWriteLimit() {
        val dc = FakeDc(); engine(dc, "alice", "same").apply { enable() }; val b = engine(dc, "bob"); b.enable()
        engine(dc, "alice", "same").queue("bob", "첫 글"); repeat(4) { clock += 25_000; runBlocking { engine(dc, "alice", "same").sync(); b.sync() } }
        clock += 70_000; val times = mutableListOf<Long>()
        repeat(60) { val a = engine(dc, "alice", "same"); a.queue("bob", "글$it"); val n = dc.posts.size; runBlocking { a.sync() }; repeat(dc.posts.size - n) { times += clock }; clock += 2_000 }
        assertTrue(times.size > 5); assertTrue(times.all { t -> times.count { it in t..t + 60_000 } <= 5 }, "$times")
    }

    @Test fun clearingAChatDoesNotLoseWhatTheOtherSideHasNotSeen() {
        val (_, a, b) = talking(); clock += 70_000
        a.queue("bob", "지울 글"); a.queue("bob", "남을 글"); runBlocking { a.sync() }
        a.deleteMessage("bob", a.chat("bob").messages.first { it.text == "지울 글" }.id); a.clearChat("bob"); syncAll(a, b)
        assertEquals("남을 글", b.texts("alice").last()); assertFalse("지울 글" in b.texts("alice"))
        // 긴 글이 반만 온 채 받은 쪽이 대화를 지워도 나머지가 오면 보인다.
        a.queue("bob", "하나"); runBlocking { a.sync() }; a.queue("bob", "가".repeat(DM_MAX_CHARS)); runBlocking { a.sync(); b.sync() }
        assertEquals(1, b.chat("alice").partial.size); b.clearChat("alice"); b.clean(); syncAll(a, b)
        assertEquals("가".repeat(DM_MAX_CHARS), b.texts("alice").last())
    }

    @Test fun aNewDeviceDoesNotMarkOldUnseenMessagesAsRead() {
        val (dc, a, b) = talking(); a.queue("bob", "옛 기기만 받은 글"); syncAll(a, b); b.queue("alice", "사이 글"); syncAll(b, a)
        a.queue("bob", "안 연 글"); syncAll(a, b); b.queue("alice", "안 열고 답"); syncAll(b, a)
        val b2 = engine(dc, "bob"); b2.enable(); b2.queue("alice", "새 기기"); syncAll(b2, a, b2, a)
        a.queue("bob", "새 기기가 본 글"); syncAll(a, b2); b2.markRead("alice"); b2.queue("alice", "답"); syncAll(b2, a)
        val states = a.chat("bob").messages.filter { it.mine }.associate { it.text to it.state }
        assertEquals(DmSendState.READ, states["새 기기가 본 글"]); assertNotEquals(DmSendState.READ, states["옛 기기만 받은 글"]); assertNotEquals(DmSendState.READ, states["안 연 글"])
    }

    @Test fun aMessageSentBlindToAnOldKeyIsNotShownAsSent() {
        val (dc, a, b) = talking(); clock += 70_000
        b.queue("alice", "옛 기기 글"); runBlocking { b.sync() }
        val b2 = engine(dc, "bob"); b2.enable(); b2.queue("alice", "새 기기"); runBlocking { b2.sync() }
        a.queue("bob", "삭제 중에 보낸 글"); runBlocking { a.sendWaiting() } // 받지 않고 보낸다
        syncAll(a, b2)
        assertEquals(DmSendState.FAILED, a.chat("bob").messages.first { it.text == "삭제 중에 보낸 글" }.state)
    }

    @Test fun lostConnectionNeverGivesUpCleaning() {
        val (dc, a, b) = talking(); a.queue("bob", "글"); syncAll(a, b); b.markRead("alice")
        dc.mute = dc.left("bob").single().no; repeat(20) { assertFalse(runBlocking { b.cleanOne() }) }
        dc.mute = null; b.clean(); assertEquals(0, dc.left("bob").size)
    }

    @Test fun readMarkComesEvenInABusyGuestbook() {
        val (dc, a, b) = talking(); fun crowd(n: Int) = repeat(n) { dc.posts += FakeDc.Post(dc.posts.size + 1L, "bob", "alice", "다른 글 $it") }
        crowd(80); clock += 11 * 60_000; a.queue("bob", "오랜만"); syncAll(a, b); a.look("bob"); crowd(80)
        b.markRead("alice"); b.clean(); repeat(3) { a.look("bob") }
        assertEquals(DmSendState.SENT, a.chat("bob").messages.last().state) // 80개 밀린 것은 3쪽 안에서 모른다
        dc.gone += dc.posts.filter { it.memo.startsWith("다른 글") }.takeLast(40).map { it.no }; a.look("bob")
        assertEquals(DmSendState.READ, a.chat("bob").messages.last().state)
    }

    @Test fun deletingBundledMessagesOneByOneOrHalfSentLeavesNothing() {
        val (dc, a, b) = talking(); clock += 70_000
        a.queue("bob", "하나"); a.queue("bob", "둘"); runBlocking { a.sync() }
        for (text in listOf("하나", "둘")) { a.deleteMessage("bob", a.chat("bob").messages.first { it.text == text }.id); syncAll(a) }
        a.queue("bob", "셋"); runBlocking { a.sync() }; a.queue("bob", "가".repeat(DM_MAX_CHARS)); runBlocking { a.sync() }
        assertTrue(a.chat("bob").messages.last().sentParts > 0); a.clearChat("bob"); syncAll(a, b); b.markRead("alice"); b.clean()
        assertEquals(listOf("첫 글", "셋"), b.texts("alice")); assertEquals(0, dc.left("bob").size)
    }

    @Test fun aBlockedPersonCanStillTakeBackAMessage() {
        val (_, a, b) = talking(); a.queue("bob", "취소할 글"); syncAll(a, b); b.setBlocked("alice", true)
        a.deleteMessage("bob", a.chat("bob").messages.last().id); syncAll(a, b)
        assertEquals(listOf("첫 글"), b.texts("alice")); assertFalse(b.chat("alice").dropped)
    }

    @Test fun ackOfAMessageThatSecretlyArrivedDoesNotCoverEarlierRetries() {
        val (dc, a, b) = talking(); clock += 70_000
        a.queue("bob", "거절된 글"); dc.nextWrite = GuestbookSendResult.Failed("잠시 후") to false; runBlocking { a.sync() }
        a.queue("bob", "몰래 간 글"); dc.nextWrite = GuestbookSendResult.Unknown() to true; runBlocking { a.sync(); b.sync() }
        b.markRead("alice"); b.queue("alice", "답"); runBlocking { b.sync() } // "몰래 간 글"까지 읽었다고 적힌다
        a.retry("bob", a.chat("bob").messages.first { it.text == "거절된 글" }.id); clock += 70_000
        runBlocking { a.sendWaiting(); a.sync() }
        assertEquals(mapOf("몰래 간 글" to DmSendState.READ, "거절된 글" to DmSendState.SENT), a.chat("bob").messages.filter { it.mine }.drop(1).associate { it.text to it.state })
    }

    @Test fun clearingAChatKeepsWhatWasNeverSentOutOfTheRecalls() {
        val (_, a, _) = talking(); repeat(25) { a.queue("bob", "가$it".repeat(200)) }; runBlocking { a.sync() }
        a.clearChat("bob"); assertTrue(a.chat("bob").recalls.size <= 1, "${a.chat("bob").recalls.size}")
    }

    @Test fun resentAfterANewDeviceIsShownAsReadOnceRead() {
        val (dc, a, b) = talking(); a.queue("bob", "다시 갈 글"); syncAll(a, b); a.look("bob")
        val b2 = engine(dc, "bob"); b2.enable(); b2.queue("alice", "새 기기"); syncAll(b2, a)
        a.retry("bob", a.chat("bob").messages.first { it.text == "다시 갈 글" }.id); syncAll(a, b2)
        a.look("bob"); assertEquals(DmSendState.SENT, a.chat("bob").messages.last().state)
        b2.markRead("alice"); b2.clean(); a.look("bob"); assertEquals(DmSendState.READ, a.chat("bob").messages.last().state)
    }

    @Test fun anEmptySecondPageDoesNotSkipMessages() {
        val (dc, a, b) = talking(); a.queue("bob", "밀린 글"); syncAll(a)
        repeat(30) { dc.posts += FakeDc.Post(dc.posts.size + 1L, "bob", "guest", "보통 글") }
        dc.emptyPage = 2; assertEquals(DmProblem.OFFLINE, runBlocking { b.sync() }); syncAll(b)
        assertEquals("밀린 글", b.texts("alice").last())
    }

    @Test fun aPostRemovedBetweenPagesDoesNotHideAMessage() {
        val (dc, a, b) = talking(); dc.posts += FakeDc.Post(dc.posts.size + 1L, "bob", "guest", "옛 글"); a.queue("bob", "밀린 글"); syncAll(a)
        repeat(20) { dc.posts += FakeDc.Post(dc.posts.size + 1L, "bob", "guest", "보통 글") }
        dc.beforeRead = { page -> if (page == 2) { dc.beforeRead = {}; dc.gone += dc.posts.last().no } }
        syncAll(b); assertEquals("밀린 글", b.texts("alice").last())
    }

    @Test fun aPageFullOfGuestPostsDoesNotStopReceiving() {
        val (dc, a, b) = talking(); a.queue("bob", "밀린 글"); syncAll(a); dc.guests = true
        repeat(45) { dc.posts += FakeDc.Post(dc.posts.size + 1L, "bob", "guest", "비회원 글") }
        syncAll(b); assertEquals("밀린 글", b.texts("alice").last())
        val page = parseDmPage("""<div class="cmt_write_box"></div><ul id="gb_comments"><li data-no="5"><span class="nickname">ㅇㅇ</span><p class="memo">비회원 글</p></li></ul>""", 1)!!
        assertEquals(0, page.entries.size); assertEquals(listOf(5L), page.numbers)
        val reads = dc.reads; runBlocking { b.sync() }; assertEquals(1, dc.reads - reads) // 비회원 글이 위에 쌓여도 매번 다시 넘겨 보지 않는다
    }

    private fun FakeDc.keys(owner: String) = posts.count { it.owner == owner && it.no !in gone && "DCDM1K" in it.memo }

    @Test fun keyPostsLeaveBothGuestbooksOnceTheChatIsLinked() {
        val (dc, a, b) = pair(); a.queue("bob", "안녕"); syncAll(a, b); a.clean(); b.clean()
        assertEquals(listOf(1, 1), listOf(dc.keys("bob"), dc.keys("alice"))) // 상대가 받아들이고 읽기 전에는 그대로 둔다
        b.accept("alice"); b.markRead("alice"); b.clean(); assertEquals(0, dc.keys("bob")); assertEquals(0, dc.left("bob").size)
        a.look("bob"); a.clean(); assertEquals(0, dc.keys("alice"))
        val quiet = dc.posts.size; later(60); syncAll(a, b); assertEquals(quiet, dc.posts.size)
        b.queue("alice", "답"); a.queue("bob", "또"); syncAll(a, b); assertEquals(listOf("안녕", "또"), b.texts("alice").filter { it != "답" }); assertEquals("답", a.texts("bob").last { it != "또" })
        assertEquals(quiet + 2, dc.posts.size)
    }

    @Test fun aKeyPostDcRefusesToDeleteIsNotTriedForever() {
        val dc = FakeDc(); var deletes = 0; val real = dc.viewOf("bob")
        val a = engine(dc, "alice"); a.enable()
        val b = DmEngine("bob", object : DmGuestbook by real { override suspend fun delete(owner: String, post: String): Boolean? { deletes++; return false } }, DmStore(dir.resolve("r")) { fileKey }, DesktopDmCurve) { clock }
        b.enable(); a.queue("bob", "안녕"); syncAll(a, b); b.accept("alice"); b.markRead("alice")
        repeat(10) { syncAll(b); b.clean() }
        assertEquals(2 * DmEngine.MAX_TRIES, deletes)
    }

    @Test fun aLateSecondDeviceDoesNotTakeAChatWhoseKeyPostsAreHalfGone() {
        // 받는 쪽이 받기 전에, 보낸 쪽이 첫 글을 지웠다.
        val (dc, a, phone) = pair(); a.queue("bob", "안녕"); syncAll(a, phone); a.deleteMessage("bob", a.chat("bob").messages.last().id)
        repeat(3) { syncAll(a, phone); a.clean(); phone.clean() }; assertEquals(0, dc.left("bob").size)
        val pc = engine(dc, "bob"); pc.enable(); val before = dc.posts.size; syncAll(pc)
        assertTrue(pc.chat("alice").otherDevice); assertEquals(before, dc.posts.size)
        // 키 글 지우기가 안 되면 읽은 글도 두고 기다린다. 키 글만 남지 않는다.
        val (dc3, e, f) = pair(); e.queue("bob", "안녕"); syncAll(e, f); f.accept("alice"); f.markRead("alice")
        dc3.mute = dc3.posts.first { it.owner == "bob" }.no; repeat(5) { runBlocking { f.cleanOne() } }; assertEquals(1, dc3.left("bob").size)
        val f2 = engine(dc3, "bob"); f2.enable(); val still = dc3.posts.size; e.look("bob"); syncAll(e); e.clean(); syncAll(f2)
        assertTrue(f2.chat("alice").otherDevice); assertEquals(still, dc3.posts.size)
        dc3.mute = null; f.clean(); assertEquals(0, dc3.left("bob").size + dc3.keys("bob"))
        // 받는 쪽이 신청 글을 지웠고, 말을 건 쪽은 앱을 닫아 답이 남아 있을 때 말을 건 쪽의 다른 기기가 켜졌다.
        val (dc2, c, d) = pair(); c.queue("bob", "안녕"); runBlocking { c.sync(); d.sync(); clock += 25_000; c.sync(); d.sync() }
        d.accept("alice"); d.markRead("alice"); d.clean(); assertEquals(0, dc2.keys("bob")); assertEquals(1, dc2.keys("alice"))
        val c2 = engine(dc2, "alice"); c2.enable(); val quiet = dc2.posts.size; syncAll(c2)
        assertTrue(c2.chat("bob").otherDevice); assertEquals(quiet, dc2.posts.size)
    }

    @Test fun aNewDeviceTakesOverWithoutAnyKeyPostLeft() {
        val (dc, a, b) = talking(); a.look("bob"); syncAll(a, b); a.clean(); b.clean(); assertEquals(0, dc.keys("alice") + dc.keys("bob"))
        a.queue("bob", "옛 기기에 간 글"); runBlocking { a.sync() }
        val b2 = engine(dc, "bob"); b2.enable(); syncAll(b2); assertTrue(b2.chat("alice").otherDevice)
        b2.takeOver("alice"); a.queue("bob", "엇갈린 글"); clock += 25_000; runBlocking { a.sendWaiting() }
        syncAll(b2, a); assertFalse(b2.chat("alice").otherDevice); assertTrue(b2.chat("alice").connected)
        a.queue("bob", "새 기기로"); syncAll(a, b2); assertEquals("새 기기로", b2.texts("alice").last())
        // 새 기기에서 먼저 말을 걸 때도 옛 글이 남아 있어도 이어진다.
        val b3 = engine(dc, "bob"); b3.enable(); b3.queue("alice", "세 번째 기기"); syncAll(b3, a)
        assertEquals("세 번째 기기", a.texts("bob").last())
        // 새 기기에서 쓰다 만 글을 지웠으면 옛 기기로 오는 글을 조용히 넘기지 않고 알린다.
        val b4 = engine(dc, "bob"); b4.enable(); b4.queue("alice", "쓰다 만 글"); b4.deleteMessage("alice", b4.chat("alice").messages.single().id)
        a.queue("bob", "못 볼 뻔한 글"); syncAll(a, b4); assertTrue(b4.chat("alice").otherDevice)
    }

    private fun acquainted(): Triple<FakeDc, DmEngine, DmEngine> {
        val dc = FakeDc(); val a = engine(dc, "alice"); val b = engine(dc, "bob"); a.enable(); b.enable()
        a.queue("bob", "안녕"); syncAll(a, b); b.accept("alice"); b.markRead("alice"); return Triple(dc, a, b)
    }

    @Test fun replyPointsAtTheSameMessageOnBothSides() {
        val (_, a, b) = acquainted()
        val first = b.chat("alice").messages.last().id
        b.queue("alice", "반가워", first); b.queueDccon("alice", "62b5df2be09d3ca567b1c5bc12d46b394aa3b1058c6e4d0ca41648b65fea246eb8", first); syncAll(b, a)
        val got = a.chat("bob").messages.filter { !it.mine && !it.notice }
        assertEquals(listOf(first, first), got.map { it.replyTo }); assertEquals("반가워", got[0].text); assertNotNull(got[1].dccon)
        assertEquals("안녕", a.chat("bob").messages.first { it.id == got[0].replyTo }.text)
    }

    @Test fun editReachesTheOtherSideAndOnlyTheLastOneCounts() {
        val (dc, a, b) = acquainted()
        val id = a.chat("bob").messages.first { it.mine }.id
        a.edit("bob", id, "하나"); a.edit("bob", id, "둘"); assertEquals(1, a.chat("bob").ops.size)
        val before = dc.posts.size; syncAll(a, b)
        val got = b.chat("alice").messages.first { it.id == id }
        assertEquals("둘", got.text); assertTrue(got.edited); assertEquals(0, b.chat("alice").unread); assertEquals(before + 1, dc.posts.size); assertTrue(a.chat("bob").ops.isEmpty())
        // 상대 글은 못 고친다. 아직 안 나간 글은 그 자리에서 바뀌고 "수정됨"이 붙지 않는다.
        b.edit("alice", id, "내 글 아님"); assertEquals("둘", b.chat("alice").messages.first { it.id == id }.text)
        a.queue("bob", "아직"); val waiting = a.chat("bob").messages.last(); a.edit("bob", waiting.id, "바꿈"); syncAll(a, b)
        assertEquals("바꿈" to false, b.chat("alice").messages.last().let { it.text to it.edited })
    }

    @Test fun lateFirstEditDoesNotCoverTheSecond() {
        val (dc, a, b) = acquainted()
        val id = a.chat("bob").messages.first { it.mine }.id
        a.edit("bob", id, "하나"); dc.nextWrite = GuestbookSendResult.Unknown() to false; clock += 60_000; runBlocking { a.sync() }
        a.edit("bob", id, "둘"); repeat(4) { syncAll(a, b) }
        assertEquals("둘", b.chat("alice").messages.first { it.id == id }.text); assertTrue(a.chat("bob").ops.isEmpty())
    }

    @Test fun reactionsGoBothWaysAndQuickChangesCostOneWrite() {
        val (dc, a, b) = acquainted()
        val id = b.chat("alice").messages.last().id
        val before = dc.posts.size
        b.react("alice", id, "👍"); b.react("alice", id, null); b.react("alice", id, "❤️"); syncAll(b, a)
        assertEquals("❤️", a.chat("bob").messages.first { it.id == id }.peerReaction); assertEquals(before + 1, dc.posts.size)
        b.react("alice", id, null); b.react("alice", id, "❤️"); assertTrue(b.chat("alice").ops.isEmpty())
        b.react("alice", id, null); syncAll(b, a); assertNull(a.chat("bob").messages.first { it.id == id }.peerReaction)
        assertEquals(0, a.chat("bob").unread)
    }

    @Test fun aNewReactionShowsInTheListUntilTheChatIsOpenedOrSomethingNewArrives() {
        val (_, a, b) = acquainted()
        val mine = a.chat("bob").messages.first { it.mine }.id
        // 이 앱의 목록에 없는 이모지도 보인다. 글자는 안 받는다.
        b.react("alice", mine, "🔥"); syncAll(b, a)
        assertEquals("🔥", a.chat("bob").newReaction); assertEquals("🔥", a.chat("bob").messages.first { it.id == mine }.peerReaction); assertEquals(0, a.chat("bob").unread)
        assertEquals("🔥", decodeDmState(encodeDmState(a.state.value)).chats.first().newReaction)
        a.markRead("bob"); assertNull(a.chat("bob").newReaction)
        b.react("alice", mine, "광고"); syncAll(b, a); assertEquals("🔥", a.chat("bob").messages.first { it.id == mine }.peerReaction); assertNull(a.chat("bob").newReaction)
        b.react("alice", mine, "❤️"); syncAll(b, a); b.react("alice", mine, null); syncAll(b, a); assertNull(a.chat("bob").newReaction)
        b.react("alice", mine, "❤️"); syncAll(b, a); b.queue("alice", "새 글"); syncAll(b, a); assertNull(a.chat("bob").newReaction)
        // 다른 글의 반응을 빼도 아직 안 본 반응은 남는다.
        val second = a.queue("bob", "둘째"); repeat(2) { syncAll(a, b) }
        b.react("alice", second, "👍"); syncAll(b, a); b.react("alice", mine, "🔥"); syncAll(b, a); b.react("alice", second, null); syncAll(b, a); assertEquals("🔥", a.chat("bob").newReaction)
        b.react("alice", second, "🔥"); syncAll(b, a); b.react("alice", mine, null); syncAll(b, a); assertEquals("🔥", a.chat("bob").newReaction)
        // 보던 대화를 나가거나 내가 글을 보내면 이미 본 것이다.
        a.sawReaction("bob"); assertNull(a.chat("bob").newReaction)
        b.react("alice", mine, "👍"); syncAll(b, a); assertEquals("👍", a.chat("bob").newReaction); a.queue("bob", "봤어"); assertNull(a.chat("bob").newReaction)
        // 상대가 자기 글에 단 것은 알리지 않는다.
        a.markRead("bob"); b.react("alice", b.chat("alice").messages.last { it.mine }.id, "👍"); syncAll(b, a); assertNull(a.chat("bob").newReaction)
    }

    @Test fun linkTitlesTravelWithTheMessageAndKeepTheOrder() {
        val (_, a, b) = acquainted()
        val link = "https://youtu.be/dQw4w9WgXcQ"
        val reply = a.chat("bob").messages.last().id
        a.setTimer("bob", 86_400L)
        val id = a.queue("bob", "이거 봐 $link", reply)
        runBlocking { a.withLinkTitle("bob", id) {
            assertEquals(link, it)
            // 제목을 읽는 동안에는 이 글도, 뒤에 쓴 글도 나가지 않는다.
            a.queue("bob", "ㅋㅋ"); a.sync(); assertEquals(2, a.chat("bob").messages.count { m -> m.state == DmSendState.WAITING })
            "제목\n  둘째 줄" + "가".repeat(200)
        } }
        repeat(3) { syncAll(a, b) }
        val got = b.chat("alice").messages.filter { !it.notice }.takeLast(2)
        assertEquals(listOf("이거 봐 $link", "ㅋㅋ"), got.map { it.text })
        assertTrue(got[0].linkTitle!!.startsWith("제목 둘째 줄가")); assertEquals(80, got[0].linkTitle!!.length); assertEquals(reply, got[0].replyTo); assertEquals(86_400L, got[0].ttl)
        assertEquals(got[0].linkTitle, a.chat("bob").messages.first { it.id == id }.linkTitle); assertNull(got[1].linkTitle)
        assertEquals(b.state.value, decodeDmState(encodeDmState(b.state.value)))
        // 링크가 그대로면 제목도 그대로, 다른 링크로 고치면 양쪽에서 뺀다.
        a.edit("bob", id, "고침 $link"); repeat(3) { syncAll(a, b) }; assertNotNull(b.chat("alice").messages.first { it.id == id }.linkTitle)
        a.edit("bob", id, "https://example.com"); repeat(3) { syncAll(a, b) }
        for (m in listOf(a.chat("bob"), b.chat("alice")).map { c -> c.messages.first { it.id == id } }) { assertEquals("https://example.com", m.text); assertNull(m.linkTitle) }
    }

    @Test fun deletingEverythingWhileATitleIsReadLeavesNothingBehind() {
        val (_, a) = acquainted()
        val id = a.queue("bob", "https://example.com/"); runBlocking { a.withLinkTitle("bob", id) { a.deleteEverything(); "제목" } }
        assertTrue(a.state.value.chats.isEmpty())
    }

    @Test fun aLinkStillGoesWhenTheTitleCannotBeRead() {
        val (_, a, b) = acquainted()
        val long = "https://example.com/" + "가".repeat(DM_MAX_CHARS - 20)
        val id = a.queue("bob", long); runBlocking { a.withLinkTitle("bob", id) { null } }
        val full = a.queue("bob", long); runBlocking { a.withLinkTitle("bob", full) { "가".repeat(80) } }
        repeat(5) { syncAll(a, b) }
        assertEquals(listOf(null, "가".repeat(80)), b.chat("alice").messages.takeLast(2).map { assertEquals(long, it.text); it.linkTitle })
    }

    @Test fun editingAMessageThatIsStuckOrFailedStillArrives() {
        val (dc, a, b) = acquainted(); clock += 70_000
        a.queue("bob", "옛 글"); dc.nextWrite = GuestbookSendResult.Unknown() to true; runBlocking { a.sync() }
        val id = a.chat("bob").messages.last().id
        a.edit("bob", id, "새 글"); repeat(4) { syncAll(a, b) }
        assertEquals("새 글", b.chat("alice").messages.first { it.id == id }.text); assertTrue(a.chat("bob").ops.isEmpty())
        a.queue("bob", "막힌 글"); dc.nextWrite = GuestbookSendResult.Failed("잠시 후") to false; clock += 70_000; runBlocking { a.sync() }
        val failed = a.chat("bob").messages.last().also { assertEquals(DmSendState.FAILED, it.state) }.id
        a.edit("bob", failed, "고친 막힌 글"); a.retry("bob", failed); repeat(4) { syncAll(a, b) }
        assertEquals("고친 막힌 글", b.chat("alice").messages.first { it.id == failed }.text)
    }

    @Test fun droppingAHalfSentEditLeavesNothing() {
        val (dc, a, b) = acquainted(); clock += 70_000
        val id = a.chat("bob").messages.first { it.mine }.id
        fun half() { a.edit("bob", id, "가".repeat(DM_MAX_CHARS)); runBlocking { a.sync() }; assertTrue(a.chat("bob").ops.single().sentParts > 0) }
        a.edit("bob", id, "나".repeat(DM_MAX_CHARS)); repeat(4) { syncAll(a, b) }
        assertEquals("나".repeat(DM_MAX_CHARS), b.chat("alice").messages.first { it.id == id }.text)
        // 1분 한도를 거의 채워 첫 조각만 나가게 한다.
        clock += 70_000; repeat(3) { a.queue("bob", "글 $it"); runBlocking { a.sync() }; clock += 20_000 }
        half()
        a.deleteMessage("bob", id); repeat(5) { syncAll(a, b) }; b.markRead("alice"); repeat(3) { b.clean() }
        assertEquals(0, dc.left("bob").size)
    }

    @Test fun changesWhileBlockedDoNotTurnReadMarksOff() {
        val (_, a, b) = acquainted()
        val id = a.chat("bob").messages.first { it.mine }.id
        b.setBlocked("alice", true); a.edit("bob", id, "고침"); a.react("bob", id, "👍"); repeat(3) { syncAll(a, b) }
        assertFalse(b.chat("alice").dropped)
        b.chat("alice").messages.first { it.id == id }.let { assertEquals("고침", it.text); assertNull(it.peerReaction) }
        val long = "다".repeat(DM_MAX_CHARS); a.edit("bob", id, long); repeat(4) { syncAll(a, b) }
        assertEquals(long, b.chat("alice").messages.first { it.id == id }.text); assertFalse(b.chat("alice").dropped)
        a.queue("bob", long); repeat(4) { syncAll(a, b) }; assertTrue(b.chat("alice").dropped); assertTrue(b.chat("alice").partial.isEmpty())
    }

    @Test fun aRepeatedMessageWhileBlockedIsNotCountedAsDropped() {
        val (dc, a, b) = acquainted(); clock += 70_000
        a.queue("bob", "도착한 글"); dc.nextWrite = GuestbookSendResult.Unknown() to true; runBlocking { a.sync(); b.sync() }
        b.markRead("alice"); b.setBlocked("alice", true); repeat(3) { syncAll(a, b) }
        assertFalse(b.chat("alice").dropped); assertEquals(1, b.texts("alice").count { it == "도착한 글" })
    }

    @Test fun waitingChangesAreSealedAgainForANewKey() {
        val (dc, a, b) = acquainted()
        val id = a.chat("bob").messages.first { it.mine }.id
        a.edit("bob", id, "고침"); dc.nextWrite = GuestbookSendResult.Unknown() to false; clock += 60_000; runBlocking { a.sync() }
        assertTrue(a.chat("bob").ops.single().parts.isNotEmpty())
        val b2 = engine(dc, "bob"); b2.enable(); b2.queue("alice", "새 기기"); runBlocking { b2.sync(); a.sync() }
        syncAll(b2, a)
        // 새 기기는 원래 글을 못 봤다. 다시 보낸 뒤에 고친 것이 간다.
        assertTrue(a.chat("bob").ops.single().parts.isEmpty()); assertEquals(DmSendState.FAILED, a.chat("bob").messages.first { it.id == id }.state)
        a.retry("bob", id); repeat(3) { syncAll(a, b2) }
        assertTrue(a.chat("bob").ops.isEmpty()); assertEquals("고침", b2.chat("alice").messages.first { it.id == id }.text)
    }

    @Test fun changesSurviveARestart() {
        val dc = FakeDc(); val a = engine(dc, "alice", "keep"); val b = engine(dc, "bob"); a.enable(); b.enable()
        a.queue("bob", "안녕"); syncAll(a, b); b.accept("alice")
        val id = a.chat("bob").messages.first { it.mine }.id
        a.edit("bob", id, "고침"); a.react("bob", id, "👍")
        val again = engine(dc, "alice", "keep"); assertEquals(a.state.value, again.state.value)
        syncAll(again, b)
        b.chat("alice").messages.first { it.id == id }.let { assertEquals("고침", it.text); assertEquals("👍", it.peerReaction) }
    }

    @Test fun reactionsLeaveRoomForMessages() {
        val (dc, a, _) = acquainted()
        clock += 120_000
        val id = a.chat("bob").messages.first { it.mine }.id
        val before = dc.posts.size
        runBlocking { repeat(12) { a.react("bob", id, DM_REACTIONS[it % 2]); clock += 4_500; a.sync() } }
        assertTrue(dc.posts.size - before <= 3, "반응이 1분에 ${dc.posts.size - before}번")
        a.queue("bob", "이건 바로"); clock += 16_000; runBlocking { a.sync() }
        assertEquals(DmSendState.SENT, a.chat("bob").messages.last().state)
    }
}

package com.dccleaner.app.dm

import com.dccleaner.app.network.GuestbookSendResult
import com.dccleaner.app.ui.dm.readPhoto
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicLong
import javax.imageio.ImageIO
import kotlin.random.Random
import kotlin.test.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

/** 사진 올리기: 디시만 가짜로 두고 잠그기·올리기·보내기·받기·지우기를 실제 코드로 돌린다. */
class DmPhotoTest {
    private val dir = Files.createTempDirectory("dm-photo").toFile()
    private val fileKey = ByteArray(32) { 3 }
    @AfterTest fun clean() { reset(); dir.deleteRecursively() }
    /** 앱에 하나뿐이라, 다음 시험이 자기 것으로 다시 시작할 수 있게 비운다. */
    private fun reset() {
        DmCenter.logout()
        DmCenter::class.java.getDeclaredField("loop").apply { isAccessible = true; (get(DmCenter) as Job?)?.cancel(); set(DmCenter, null) }
        DmCenter::class.java.getDeclaredField("engines").apply { isAccessible = true; (get(DmCenter) as MutableMap<*, *>).clear() }
    }

    private fun picture(width: Int, height: Int, noise: Boolean = false) = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB).apply {
        val random = Random(1); for (y in 0 until height) for (x in 0 until width) setRGB(x, y, if (noise) random.nextInt() else if (x < width / 2) 0xff0000 else 0x0000ff) }
    private fun file(name: String, type: String, image: BufferedImage) = File(dir, name).also { ImageIO.write(image, type, it) }
    private val jpeg by lazy { file("p.jpg", "jpg", picture(640, 480)).readBytes() }
    private val no = "24b0d769".repeat(25)

    /** 디시의 글쓰기 페이지·사진 올리기·그림 주소. */
    private inner class FakeDc {
        val stored = HashMap<String, ByteArray>()
        val seen = mutableListOf<Request>()
        var settings = "{}"; var remakes = false; var page = """<input type="hidden" name="_GALLTYPE_" id="_GALLTYPE_" value="MI" /><input type="hidden" name="gallery_no" id="gallery_no" value="3430" /><input type="hidden" name="r_key" id="r_key" value="abc123" />"""
        var beforeAnswer: () -> Unit = {}
        val host = PhotoHost(File(dir, "store"), OkHttpClient.Builder().addInterceptor { chain ->
            // 쿠키는 그물망 단계에서 붙으므로 연결을 흉내 내는 자리에서는 cookieJar가 고른 것을 직접 본다.
            val request = chain.request(); synchronized(seen) { seen += request }
            val url = request.url.toString()
            var code = 200
            val body: ByteArray = when {
                "pricing.json" in url -> settings.toByteArray()
                "/board/write/" in url -> page.toByteArray()
                "upimg_file.php" in url -> {
                    val raw = Buffer().also { request.body!!.writeTo(it) }.readByteArray()
                    val from = String(raw, Charsets.ISO_8859_1).let { it.indexOf("\r\n\r\n", it.indexOf("files[]")) + 4 }
                    val png = raw.copyOfRange(from, String(raw, Charsets.ISO_8859_1).lastIndexOf("\r\n--"))
                    val id = no.dropLast(4) + "%04x".format(stored.size)
                    stored[id] = if (remakes) png.copyOf().also { it[5_000] = (it[5_000] + 1).toByte() } else png
                    beforeAnswer()
                    """{"files":[{"name":"image.png","url":"https://dcimg2.dcinside.co.kr/viewimage.php?id=2fa4&no=$id"}]}""".toByteArray()
                }
                else -> stored[request.url.queryParameter("no")] ?: ByteArray(0).also { code = 404 }
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("").body(body.toResponseBody("text/html".toMediaType())).build()
        })
    }

    @Test fun aLockedPhotoFitsInAPictureAndComesBackTheSame() {
        for (size in listOf(29, 767, 768, 73_724, 73_725, 65_535, 300_000, 1_500_000)) {
            val sealed = Random(size).nextBytes(size); val png = photoPng(sealed)
            assertContentEquals(sealed, photoFromPng(png), "$size"); assertNotNull(ImageIO.read(png.inputStream()), "디시가 받는 진짜 PNG여야 한다")
        }
        for (bad in listOf(ByteArray(0), jpeg, photoPng(ByteArray(99)).copyOf(500), photoPng(ByteArray(99)).also { it[20] = 0x7f })) assertNull(photoFromPng(bad))
        val (key, sealed) = sealPhoto(jpeg); val photo = DmPhoto(key, no, 640, 480)
        assertContentEquals(jpeg, openPhoto(photo, sealed)); assertFalse(String(sealed, Charsets.ISO_8859_1).contains("JFIF"))
        assertNull(openPhoto(photo, sealed.copyOf().also { it[50] = (it[50] + 1).toByte() })); assertNull(openPhoto(photo.copy(key = sealPhoto(jpeg).first), sealed))
        assertFalse(key in photo.toString())
    }

    @Test fun onlySmallJpegsAreOpened() {
        fun opens(bytes: ByteArray) = sealPhoto(bytes).let { (key, sealed) -> openPhoto(DmPhoto(key, no, 1, 1), sealed) != null }
        assertTrue(opens(jpeg)); assertFalse(opens(file("a.png", "png", picture(10, 10)).readBytes()))
        // 가로세로 60,000인 척하는 그림.
        val at = (2 until jpeg.size).first { jpeg[it] == 0xff.toByte() && jpeg[it + 1] == 0xc0.toByte() }
        assertFalse(opens(jpeg.copyOf().also { for (i in 5..8) it[at + i] = 0xea.toByte() })); assertFalse(opens(jpeg.copyOf(20)))
        // 두 번째 그림을 가리킬 수 있는 정보 조각은 거절하고, 색 정보는 받는다.
        fun with(kind: Int, body: String, from: Int = 2) = jpeg.copyOf(from) + byteArrayOf(-1, kind.toByte(), 0, (body.length + 2).toByte()) + body.encodeToByteArray() + jpeg.copyOfRange(from, jpeg.size)
        assertNull(jpegSize(with(0xe1, "http://ns.adobe.com/xap/1.0/\u0000"))); assertNull(jpegSize(with(0xe2, "MPF\u0000"))); assertNull(jpegSize(with(0xe2, "urn:iso:std:iso:ts:21496:-1\u0000")))
        assertEquals(jpegSize(jpeg), jpegSize(with(0xe2, "ICC_PROFILE\u0000x")))
        // 크기 조각 바로 뒤에 숨긴 것과 색을 나눠 그리는 것도.
        assertEquals(jpegSize(jpeg), jpegSize(with(0xfe, "memo", at + 19))); assertNull(jpegSize(with(0xe1, "http://ns.adobe.com/xap/1.0/\u0000", at + 19))); assertNull(jpegSize(with(0xe2, "MPF\u0000", at + 19)))
        val scan = (at until jpeg.size).first { jpeg[it] == 0xff.toByte() && jpeg[it + 1] == 0xda.toByte() }
        assertEquals(3, jpeg[scan + 4].toInt()); assertNull(jpegSize(jpeg.copyOf().also { it[scan + 4] = 1 }))
        // 길이 없는 표시를 끼워, 여기서는 10×10으로 읽히고 푸는 쪽은 진짜 크기로 읽는 그림.
        val small = jpeg.copyOfRange(at, at + 19).also { for (i in 5..8) it[i] = if (i % 2 == 1) 0 else 10 }
        for (mark in listOf(0x01, 0xd0, 0xd7, 0x00)) assertNull(jpegSize(jpeg.copyOf(2) + byteArrayOf(-1, mark.toByte(), -1, 0xfe.toByte()) + small + jpeg.copyOfRange(2, jpeg.size)), "$mark")
    }

    @Test fun thePeerCanOnlyPointAtDc() {
        val photo = DmPhoto(ByteArray(32) { 1 }.b64(), no, 1200, 900)
        assertEquals(photo, DmPhoto.of(photo.bytes())); assertTrue(photo.url.startsWith("https://dcimg2.dcinside.co.kr/"))
        for (bad in listOf("https://evil.com/", "$no&x=1", no.uppercase(), "", "ab")) assertNull(DmPhoto.of(photo.copy(no = bad).bytes()), bad)
        assertNull(DmPhoto.of(photo.copy(width = 0).bytes())); assertNull(DmPhoto.of(photo.copy(width = 9000).bytes())); assertNull(DmPhoto.of(ByteArray(10)))
        assertNull(photoNo("""{"files":[{"url":"https://evil.com/viewimage.php?no=$no"}]}""")); assertNull(photoNo("<html>점검</html>")); assertNull(photoNo("""{"files":[{"error":"x"}]}"""))
    }

    @Test fun theSwitchCanMoveOrStopUploads() {
        assertEquals("byung1234", photoGallery("""{"baseUnitPrice":1}""")); assertNull(photoGallery("")); assertNull(photoGallery("<html>")); assertNull(photoGallery("""{"dmPhotoGallery":null}"""))
        assertEquals("other", photoGallery("""{"dmPhotoGallery":"other"}""")); assertNull(photoGallery("""{"dmPhotoGallery":""}""")); assertNull(photoGallery("""{"dmPhotoGallery":"a/../b"}"""))
    }

    @Test fun picturesAreMadeSmallAndLosePlaceData() {
        for ((w, h) in listOf(4000 to 3000, 1080 to 9000, 200 to 100)) {
            val out = readPhoto(file("n.png", "png", picture(w, h, noise = true)))!!; val (width, height) = jpegSize(out)!!
            assertTrue(out.size <= 300 * 1024, "${out.size}"); assertEquals(w.toDouble() / h, width.toDouble() / height, 0.02 * w / h)
            if (w == 200) assertEquals(200 to 100, width to height)
        }
        // 위치가 적히고 옆으로 누운 폰 사진: 세워지고 위치는 사라진다.
        val exif = "Exif\u0000\u0000MM\u0000*\u0000\u0000\u0000\b\u0000\u0001\u0001\u0012\u0000\u0003\u0000\u0000\u0000\u0001\u0000\u0006\u0000\u0000\u0000\u0000\u0000\u0000GPS37.5".toByteArray(Charsets.ISO_8859_1)
        val turned = File(dir, "turned.jpg").apply { writeBytes(jpeg.copyOf(2) + byteArrayOf(0xff.toByte(), 0xe1.toByte(), 0, (exif.size + 2).toByte()) + exif + jpeg.copyOfRange(2, jpeg.size)) }
        val out = readPhoto(turned)!!; assertEquals(480 to 640, jpegSize(out)); assertFalse("GPS" in String(out, Charsets.ISO_8859_1)); assertFalse("Exif" in String(out, Charsets.ISO_8859_1))
        assertNull(runCatching { readPhoto(File(dir, "x.jpg").apply { writeText("글") }) }.getOrNull())
    }

    @Test fun uploadsCarryNothingFromTheLogin() = runBlocking {
        val dc = FakeDc(); val answer = dc.host.upload("byung1234", photoPng(ByteArray(99)))
        assertNotNull(photoNo(answer!!)); val post = dc.seen.last(); assertNull(post.header("Cookie")); assertEquals("abc123", post.url.queryParameter("r_key"))
        val sent = Buffer().also { post.body!!.writeTo(it) }.readByteArray().toString(Charsets.ISO_8859_1)
        for ((name, value) in mapOf("gall_id" to "byung1234", "gall_no" to "3430", "_GALLTYPE_" to "MI", "upload_ing" to "N", "post_no" to "")) assertTrue(Regex("name=\"$name\"(\r\nContent-[^\r]*)*\r\n\r\n$value\r\n").containsMatchIn(sent), name)
        // 막는 화면이 오면 풀려 하지 않고 그만둔다.
        dc.page = "<html>Just a moment...</html>"; val before = dc.seen.size; assertNull(dc.host.upload("byung1234", ByteArray(9))); assertEquals(before + 1, dc.seen.size)
    }

    // ── 앱 전체 흐름 ─────────────────────────────────────────

    private class Post(val no: Long, val owner: String, val writer: String, val memo: String)
    private val posts = mutableListOf<Post>()
    private val numbers = AtomicLong()
    private fun book(me: String) = object : DmGuestbook {
        override suspend fun read(owner: String, page: Int) = synchronized(posts) { DmPage(posts.filter { it.owner == owner && (owner == me || it.writer == me) }.sortedByDescending { it.no }.map { DmEntry(it.no, it.writer, it.writer, it.memo.replace("\n", " "), it.no * 1000, "h${it.no}") }, false, me, true) }
        override suspend fun write(owner: String, memo: String): GuestbookSendResult = synchronized(posts) { assertTrue(memo.length <= 1000); posts += Post(numbers.incrementAndGet(), owner, me, memo); GuestbookSendResult.Sent }
        override suspend fun delete(owner: String, post: String): Boolean? = synchronized(posts) { posts.removeAll { "h${it.no}" == post } }
    }
    private fun account(me: String) = book(me).let { b -> object : DmAccount {
        override fun getUserId() = me
        override suspend fun readDmPage(owner: String, page: Int) = b.read(owner, page)
        override suspend fun writeDmMemo(owner: String, memo: String) = b.write(owner, memo)
        override suspend fun deleteDmPost(owner: String, headnum: String) = b.delete(owner, headnum)
        override suspend fun myDccons() = null
        override suspend fun recentDccons() = null
    } }
    private var clock = System.currentTimeMillis()
    private fun engine(id: String) = DmEngine(id, book(id), DmStore(dir.resolve(id)) { fileKey }, DesktopDmCurve) { clock }
    private fun talk(a: DmEngine, b: DmEngine) = runBlocking {
        fun go() = repeat(4) { clock += 25_000; runBlocking { a.sync(); b.sync() } }
        a.enable(); b.enable(); a.queue("bob", "안녕"); go(); assertFalse(a.takesPhotos("bob"), "상대가 아직 받아들이지 않았다"); assertFalse(b.takesPhotos("alice"))
        b.accept("alice"); b.queue("alice", "응"); go(); assertTrue(a.takesPhotos("bob")); assertTrue(b.takesPhotos("alice"))
    }
    /** 앱에 하나뿐인 디엠을 이 시험의 가짜 디시로 새로 시작한다. */
    private fun start(photos: DmPhotoHost) {
        reset()
        DmCenter.configure(DmStore(dir.resolve("alice")) { fileKey }, DesktopDmCurve, object : DmHost { override val deleting = false; override val gallogSlowed = false; override val foreground = true; override val photos = photos }, null) { null }
        DmCenter.attach(account("alice")); runBlocking { withTimeout(5_000) { DmCenter.state.first { it.enabled } } }
    }
    private fun send(to: String = "bob", replyTo: String? = null): String? = runBlocking { val done = CompletableDeferred<String?>(); DmCenter.sendPhoto(to, jpeg, replyTo) { done.complete(it) }; withTimeout(10_000) { done.await() } }
    private fun mine() = DmCenter.state.value.chats.first { it.peer == "bob" }.messages.filter { it.photo != null }

    @Test fun aPhotoGoesFromOneAppToTheOther() = runBlocking {
        val dc = FakeDc(); val bob = engine("bob"); talk(engine("alice"), bob); start(dc.host)
        val first = DmCenter.state.value.chats.single().messages.first { !it.mine }.id
        DmCenter.setTimer("bob", 86_400); assertNull(send(replyTo = first))
        withTimeout(10_000) { DmCenter.state.first { s -> s.chats.single().messages.any { it.photo != null && it.state == DmSendState.SENT } } }
        clock += 60_000; bob.sync(); val got = bob.state.value.chats.single().messages.last { it.photo != null }
        assertEquals("사진", got.text); assertEquals(first, got.replyTo); assertEquals(86_400, got.ttl); assertFalse(bob.state.value.chats.single().canEdit(got))
        // 방명록과 디시에는 열쇠도 사진도 그대로 보이지 않는다.
        assertTrue(posts.none { got.photo!!.no in it.memo || got.photo!!.key in it.memo }); assertTrue(dc.stored.values.none { "JFIF" in String(it, Charsets.ISO_8859_1) })
        assertContentEquals(jpeg, openPhoto(got.photo!!, photoFromPng(dc.host.download(got.photo!!.url)!!)!!))
        // 앱을 다시 켜도 남아 있다.
        assertEquals(got, engine("bob").state.value.chats.single().messages.last { it.photo != null })
        // 내 것은 기기에서 바로 열리고, 글을 지우면 기기에 둔 잠긴 파일도 지운다.
        val asked = dc.seen.size; assertContentEquals(jpeg, DmCenter.photo(mine().single().photo!!, false)); assertEquals(asked, dc.seen.size)
        fun kept() = dir.resolve("store").walk().filter { it.isFile }.toList()
        assertEquals(1, kept().size); assertFalse("JFIF" in String(kept().single().readBytes(), Charsets.ISO_8859_1))
        val gone = mine().single(); DmCenter.deleteMessage("bob", gone.id); withTimeout(5_000) { while (kept().isNotEmpty()) delay(20) }
        assertNull(DmCenter.photo(gone.photo!!, false))
    }

    @Test fun photosAreNotSentWhenTheyShouldNotBe() = runBlocking {
        val dc = FakeDc(); val bob = engine("bob"); talk(engine("alice"), bob); start(dc.host)
        fun uploads() = dc.seen.count { "upimg" in it.url.toString() }
        assertNotNull(send("stranger")); assertEquals(0, uploads())
        dc.settings = """{"dmPhotoGallery":""}"""; assertEquals("지금은 사진 보내기를 쉬고 있어요.", send()); assertEquals(0, uploads()); dc.settings = "{}"
        dc.remakes = true; assertNotNull(send()); assertEquals(0, mine().size, "디시가 다시 만든 그림은 보내지 않는다"); dc.remakes = false
        // 올리는 사이 차단했다.
        dc.beforeAnswer = { DmCenter.setBlocked("bob", true) }; assertNotNull(send()); assertEquals(0, mine().size); assertTrue(DmCenter.state.value.chats.single().blocked)
        dc.beforeAnswer = {}; DmCenter.setBlocked("bob", false); withTimeout(5_000) { DmCenter.state.first { !it.chats.single().blocked } }
        // 하루에 보내는 수에는 제한이 없다.
        repeat(25) { assertNull(send()) }; withTimeout(5_000) { while (mine().size < 25) delay(20) }; assertEquals(25, mine().map { it.id }.toSet().size)
    }

    @Test fun aPeerWhoOnlyErasedMyMessageHasNotAccepted() {
        val a = engine("alice"); val b = engine("bob"); a.enable(); b.enable(); a.queue("bob", "안녕"); runBlocking { repeat(4) { clock += 25_000; a.sync(); b.sync() } }
        synchronized(posts) { posts.removeAll { it.owner == "bob" } }; runBlocking { repeat(3) { a.checkRead("bob") } }
        assertTrue(a.state.value.chats.single().linked, "읽은 것으로는 보인다"); assertFalse(a.takesPhotos("bob"))
    }

    @Test fun theSwitchHoldsWhenItCannotBeRead() = runBlocking {
        val dc = FakeDc(); talk(engine("alice"), engine("bob")); start(dc.host)
        DmCenter::class.java.getDeclaredField("lastSettings").apply { isAccessible = true; set(DmCenter, null) }
        dc.settings = ""; assertNotNull(send()); dc.settings = "<html>"; assertNotNull(send()); assertEquals(0, dc.seen.count { "upimg" in it.url.toString() })
    }

    @Test fun showingPhotosIsRememberedPerChatUntilBlockedOrTheKeyChanges() {
        val a = engine("alice"); fun chat() = decodeDmState(encodeDmState(a.state.value)).chats.single()
        talk(a, engine("bob")); assertNull(chat().showsPhotos); assertTrue(chat().firstPhotoShowsRest)
        a.openedPhoto("bob"); assertEquals(true, chat().showsPhotos); assertFalse(chat().firstPhotoShowsRest)
        a.setBlocked("bob", true); a.openedPhoto("bob"); a.setBlocked("bob", false); assertNull(chat().showsPhotos)
        // 메뉴에서 끈 것은 차단했다 풀어도 그대로라, 사진을 눌러도 켜지지 않는다.
        a.setShowsPhotos("bob", false); a.setBlocked("bob", true); a.setBlocked("bob", false); a.openedPhoto("bob"); assertEquals(false, chat().showsPhotos)
        // 상대가 앱을 다시 깔았다. 새 키로 계속하기 전에는 눌러도 켜지지 않는다.
        a.setShowsPhotos("bob", true); a.setVerified("bob", true); val again = engine("bob"); runBlocking { again.deleteEverything() }; again.enable(); again.queue("alice", "나야")
        runBlocking { repeat(6) { clock += 25_000; again.sync(); a.sync() } }
        assertTrue(chat().messages.any { it.notice && it.id.startsWith("key:") }); assertNull(chat().showsPhotos)
        assertTrue(chat().holdForNewKey); a.openedPhoto("bob"); assertNull(chat().showsPhotos)
    }

    @Test fun theSamePictureWithAnotherKeyIsAnotherPhoto() = assertNotEquals(DmPhoto("a", no, 1, 1).file, DmPhoto("b", no, 1, 1).file)

    @Test fun cancellingStopsBeforeSending() = runBlocking {
        val dc = FakeDc(); talk(engine("alice"), engine("bob")); start(dc.host)
        val uploading = CompletableDeferred<Unit>(); var told = false
        dc.beforeAnswer = { uploading.complete(Unit); Thread.sleep(300) }
        val job = DmCenter.sendPhoto("bob", jpeg) { told = true }; withTimeout(5_000) { uploading.await() }; job.cancel(); job.join(); delay(500)
        assertEquals(0, mine().size); assertFalse(told)
    }

    @Test fun thePeerCannotTurnAPhotoIntoText() {
        val a = engine("alice"); val b = engine("bob"); talk(a, b)
        val id = a.queuePhoto("bob", DmPhoto(ByteArray(32) { 1 }.b64(), no, 10, 10)); runBlocking { repeat(3) { clock += 25_000; a.sync(); b.sync() } }
        a.edit("bob", id, "바뀐 글"); assertEquals("사진", a.state.value.chats.single().messages.last().text)
        assertNotNull(b.state.value.chats.single().messages.last().photo)
    }
}

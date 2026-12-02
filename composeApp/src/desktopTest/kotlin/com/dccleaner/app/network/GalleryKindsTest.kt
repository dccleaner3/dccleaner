package com.dccleaner.app.network

import com.dccleaner.app.model.GalleryBadges
import com.dccleaner.app.model.GalleryKindProgress
import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.runtime.GallogWork
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.util.Collections
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GalleryKindsTest {
    /** 갤로그 글 목록. [filter]는 디시가 실제로 보여 준 갤러리 번호(목록에 없는 번호를 물으면 전체 ""). */
    private fun page(href: String?, filter: String = "7", options: List<String> = listOf("7")) = """
        <div class="option_sort gallog"><div><ul><li data-value="">전체 보기</li>${options.joinToString("") { """<li data-value="$it">갤</li>""" }}</ul></div></div>
        <script>select_ul('.option_sort','filter','$filter');</script>
        <ul class="cont_listbox">${href?.let { """<li data-no="1"><div class="gall_linkbox"><a class="link" href="$it">글</a></div></li>""" }.orEmpty()}</ul>"""

    private lateinit var dir: File

    @BeforeTest fun setUp() {
        dir = kotlin.io.path.createTempDirectory().toFile()
        GalleryKinds.resetForTest()
        GalleryKinds.storeFile = File(dir, "kinds.tsv")
        GalleryKinds.intervalMillis = 10
    }

    @AfterTest fun tearDown() {
        GalleryKinds.resetForTest()
        GalleryKinds.storeFile = null
        dir.deleteRecursively()
    }

    private fun awaitLabels(expected: Map<String, String>) = runBlocking {
        withTimeout(5_000) { while (GalleryBadges.labels.value != expected) delay(10) }
    }

    @Test fun readsKindFromFirstPostLink() {
        assertEquals(GalleryKindLookup.Found(GalleryKind.MAJOR, "baseball_new13"),
            parseGalleryKind(page("https://gall.dcinside.com/board/view?id=baseball_new13&no=1"), "7"))
        assertEquals(GalleryKindLookup.Found(GalleryKind.MINOR, "projectmx"),
            parseGalleryKind(page("https://gall.dcinside.com/mgallery/board/view?id=projectmx&amp;no=2"), "7"))
        assertEquals(GalleryKindLookup.Found(GalleryKind.MINI, "highspeeed"),
            parseGalleryKind(page("/mini/board/view?id=highspeeed&no=65"), "7"))
        assertEquals(GalleryKindLookup.Empty, parseGalleryKind(page(null), "7"))
    }

    @Test fun doesNotTrustOtherListsOrNonGallogPages() {
        val other = "https://gall.dcinside.com/mgallery/board/view?id=other&no=1"
        // 목록에서 빠진 번호를 물으면 디시는 전체 목록을 준다. 거기 첫 글은 다른 갤러리 것이다.
        assertEquals(GalleryKindLookup.Empty, parseGalleryKind(page(other, filter = "", options = listOf("8")), "7"))
        assertEquals(GalleryKindLookup.Failed, parseGalleryKind(page(other, filter = "8", options = listOf("7", "8")), "7"))
        assertEquals(GalleryKindLookup.Failed, parseGalleryKind("<html><body>잠시 후 다시 시도해 주세요</body></html>", "7"))
    }

    @Test fun dropsGalleriesThatLeftTheListAndStopsOnLogout() = runBlocking {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        GalleryKinds.onGalleryList("me", "posting", listOf("1", "2", "3")) { _, _, gno ->
            asked += gno
            if (gno == "1") { started.complete(Unit); release.await() }
            GalleryKindLookup.Found(GalleryKind.MINI, "m")
        }
        started.await()
        // 1을 확인하는 사이 2를 다 지워 목록에서 빠졌다.
        GalleryKinds.onGalleryList("me", "posting", listOf("1", "3")) { _, _, gno -> asked += gno; GalleryKindLookup.Found(GalleryKind.MINI, "m") }
        release.complete(Unit)
        awaitLabels(mapOf("1" to "미니", "3" to "미니"))
        assertEquals(listOf("1", "3"), asked)

        GalleryKinds.onGalleryList("me", "posting", listOf("1", "3", "4", "5")) { _, _, gno -> asked += gno; GalleryKindLookup.Found(GalleryKind.MINOR, "m") }
        GalleryKinds.stop()
        assertEquals(emptyMap(), GalleryBadges.labels.value)
        delay(300)
        assertEquals(listOf("1", "3"), asked) // 로그아웃하면 남은 것을 묻지 않는다
    }

    @Test fun looksUpOnlyUnknownGalleriesAndRemembersThem() {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        val kinds = mapOf("1" to GalleryKind.MINOR, "2" to GalleryKind.MAJOR, "3" to GalleryKind.MINI)
        GalleryKinds.onGalleryList("me", "posting", kinds.keys) { uid, type, gno ->
            asked += "$uid/$type/$gno"
            GalleryKindLookup.Found(kinds.getValue(gno), "g$gno")
        }
        awaitLabels(mapOf("1" to "마이너", "3" to "미니"))
        assertEquals(listOf("me/posting/1", "me/posting/2", "me/posting/3"), asked)

        // 다시 켜도(파일에서 읽어) 묻지 않고 바로 보여 준다. 새 갤러리만 묻는다.
        GalleryKinds.resetForTest()
        GalleryKinds.onGalleryList("me", "comment", listOf("1", "2", "3", "4")) { uid, type, gno ->
            asked += "$uid/$type/$gno"
            GalleryKindLookup.Found(GalleryKind.MINOR, "g$gno")
        }
        awaitLabels(mapOf("1" to "마이너", "3" to "미니", "4" to "마이너"))
        assertEquals("me/comment/4", asked.last())
        assertEquals(4, asked.size)
    }

    @Test fun keepsAccountsApartAndRetriesEmptyGalleriesAfterADay() {
        GalleryKinds.onGalleryList("a", "posting", listOf("1")) { _, _, _ -> GalleryKindLookup.Found(GalleryKind.MINI, "x") }
        awaitLabels(mapOf("1" to "미니"))
        // 다른 계정의 1번은 다른 갤러리다.
        val asked = Collections.synchronizedList(mutableListOf<String>())
        GalleryKinds.onGalleryList("b", "posting", listOf("1")) { uid, _, gno -> asked += "$uid/$gno"; GalleryKindLookup.Empty }
        runBlocking { withTimeout(5_000) { while (asked.isEmpty()) delay(10) } }
        assertEquals(emptyMap(), GalleryBadges.labels.value)
        runBlocking { delay(100) }
        // 글이 없어 몰랐던 갤러리는 하루가 지나기 전엔 다시 묻지 않는다.
        GalleryKinds.onGalleryList("b", "posting", listOf("1")) { uid, _, gno -> asked += "$uid/$gno"; GalleryKindLookup.Empty }
        runBlocking { delay(200) }
        assertEquals(listOf("b/1"), asked)
        GalleryKinds.onGalleryList("b", "posting", listOf("1"), now = System.currentTimeMillis() + GalleryKinds.RETRY_UNKNOWN_MILLIS) { uid, _, gno ->
            asked += "$uid/$gno"; GalleryKindLookup.Found(GalleryKind.MINOR, "y")
        }
        awaitLabels(mapOf("1" to "마이너"))
    }

    @Test fun reportsProgressWhileFillingAndClearsWhenDone() = runBlocking {
        val first = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        GalleryKinds.onGalleryList("me", "posting", listOf("1", "2", "3")) { _, _, gno ->
            if (gno == "1") { first.complete(Unit); release.await() }
            GalleryKindLookup.Found(GalleryKind.MAJOR, "g")
        }
        assertEquals(GalleryKindProgress(0, 3), GalleryBadges.progress.value)
        first.await()
        assertEquals(GalleryKindProgress(0, 3), GalleryBadges.progress.value) // 묻는 중인 것도 남은 수에 든다
        release.complete(Unit)
        withTimeout(5_000) { while (GalleryBadges.progress.value != null) delay(10) }
        assertEquals(3, GalleryKindProgress(0, 2).secondsLeft)
    }

    @Test fun showsPausedWhileDeletingAndStoppedAfterFailure() = runBlocking {
        val deleting = CompletableDeferred<Unit>()
        val work = async { GallogWork.during { deleting.await() } }
        delay(50)
        GalleryKinds.onGalleryList("me", "posting", listOf("1", "2")) { _, _, gno ->
            if (gno == "1") GalleryKindLookup.Found(GalleryKind.MINI, "m") else GalleryKindLookup.Failed
        }
        withTimeout(5_000) { while (GalleryBadges.progress.value?.paused != true) delay(10) }
        assertEquals(GalleryKindProgress(0, 2, paused = true), GalleryBadges.progress.value)
        deleting.complete(Unit)
        work.await()
        withTimeout(5_000) { while (GalleryBadges.progress.value?.stopped != true) delay(10) }
        assertEquals(GalleryKindProgress(1, 2, stopped = true), GalleryBadges.progress.value) // 1개는 다음에
        // 다음에 목록을 불러오면 새로 시작한다.
        GalleryKinds.onGalleryList("me", "posting", listOf("1", "2")) { _, _, _ -> GalleryKindLookup.Found(GalleryKind.MINOR, "m") }
        assertEquals(GalleryKindProgress(1, 2), GalleryBadges.progress.value)
    }

    @Test fun stopsOnFailureAndWaitsWhileDeleting() = runBlocking {
        val asked = Collections.synchronizedList(mutableListOf<String>())
        GalleryKinds.onGalleryList("me", "posting", listOf("1", "2")) { _, _, gno -> asked += gno; GalleryKindLookup.Failed }
        // 첫 요청이 나갈 때까지 기다린 뒤(느린 기계), 다음 것이 안 나가는지 잠깐 더 본다.
        withTimeout(5_000) { while (asked.isEmpty()) delay(10) }
        delay(200)
        assertEquals(listOf("1"), asked) // 막히면 남은 것은 다음 목록 때

        val deleting = CompletableDeferred<Unit>()
        val work = async { GallogWork.during { deleting.await() } }
        delay(50)
        GalleryKinds.onGalleryList("me", "posting", listOf("1", "2")) { _, _, gno -> asked += gno; GalleryKindLookup.Found(GalleryKind.MINI, "m") }
        delay(300)
        assertEquals(listOf("1"), asked) // 삭제 중엔 묻지 않는다
        deleting.complete(Unit)
        work.await()
        awaitLabels(mapOf("1" to "미니", "2" to "미니"))
        assertTrue(asked.containsAll(listOf("1", "2")))
    }
}

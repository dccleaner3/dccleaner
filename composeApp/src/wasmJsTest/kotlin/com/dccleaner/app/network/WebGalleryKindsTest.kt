package com.dccleaner.app.network

import com.dccleaner.app.model.GalleryBadges
import com.dccleaner.app.model.GalleryKindProgress
import com.dccleaner.app.proxy.WebSecureStore
import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.web.WebReply
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 아이폰 사파리판 갤러리 종류 채우기: 앱(desktopTest GalleryKindsTest)과 같은 판정·간격·저장인지 가짜 응답으로. */
class WebGalleryKindsTest {
    /** 앱 GalleryKindsTest와 같은 갤로그 글 목록 견본. */
    private fun page(href: String?, filter: String = "7", options: List<String> = listOf("7")) = """
        <div class="option_sort gallog"><div><ul><li data-value="">전체 보기</li>${options.joinToString("") { """<li data-value="$it">갤</li>""" }}</ul></div></div>
        <script>select_ul('.option_sort','filter','$filter');</script>
        <ul class="cont_listbox">${href?.let { """<li data-no="1"><div class="gall_linkbox"><a class="link" href="$it">글</a></div></li>""" }.orEmpty()}</ul>"""

    private class MemoryStore(var failReads: Boolean = false, var failWrites: Boolean = false) : WebSecureStore {
        val values = mutableMapOf<String, String>()
        override suspend fun get(key: String): String? { check(!failReads); return values[key] }
        override suspend fun set(key: String, value: String): Boolean { if (failWrites) return false; values[key] = value; return true }
    }

    private val made = mutableListOf<WebGalleryKinds>()
    private val deleting = MutableStateFlow(0)
    private val reading = MutableStateFlow(0)
    private var blockedLeft: Long? = null

    private fun TestScope.kinds(store: WebSecureStore) = WebGalleryKinds(store, StandardTestDispatcher(testScheduler), { testScheduler.currentTime },
        deleting, reading, { blockedLeft }).also { made += it }

    @AfterTest fun tearDown() = made.forEach { it.filler.reset() }

    @Test fun readsKindLikeTheApp() {
        assertEquals(GalleryKindLookup.Found(GalleryKind.MAJOR, "baseball_new13"),
            parseGalleryKind(page("https://gall.dcinside.com/board/view?id=baseball_new13&no=1"), "7"))
        assertEquals(GalleryKindLookup.Found(GalleryKind.MINOR, "projectmx"),
            parseGalleryKind(page("https://gall.dcinside.com/mgallery/board/view?id=projectmx&amp;no=2"), "7"))
        assertEquals(GalleryKindLookup.Found(GalleryKind.MINI, "highspeeed"), parseGalleryKind(page("/mini/board/view?id=highspeeed&no=65"), "7"))
        assertEquals(GalleryKindLookup.Empty, parseGalleryKind(page(null), "7"))
        assertEquals(GalleryKindLookup.Empty, parseGalleryKind(page("/board/view?no=1"), "7")) // 갤러리 ID 없음
        val other = "https://gall.dcinside.com/mgallery/board/view?id=other&no=1"
        // 목록에서 빠진 번호면 디시가 전체 목록을 준다(그 첫 글은 다른 갤러리 것).
        assertEquals(GalleryKindLookup.Empty, parseGalleryKind(page(other, filter = "", options = listOf("8")), "7"))
        assertEquals(GalleryKindLookup.Failed, parseGalleryKind(page(other, filter = "8", options = listOf("7", "8")), "7"))
        assertEquals(GalleryKindLookup.Failed, parseGalleryKind("<html><body>잠시 후 다시 시도해 주세요</body></html>", "7"))
    }

    @Test fun asksTheSameGallogPageAsTheApp() = runTest {
        val calls = mutableListOf<String>()
        val ok = WebCleaner("me", get = { calls += it; WebReply(200, page("/mgallery/board/view?id=m1&no=3"), it) })
        assertEquals(GalleryKindLookup.Found(GalleryKind.MINOR, "m1"), ok.lookupGalleryKind("me", "comment", "7"))
        assertEquals(listOf("/me/comment/index?cno=7"), calls)
        assertEquals(GalleryKindLookup.Failed, WebCleaner("me", get = { WebReply(500, "", it) }).lookupGalleryKind("me", "posting", "7"))
        assertEquals(GalleryKindLookup.Failed, WebCleaner("me", get = { error("갤로그 막힘") }).lookupGalleryKind("me", "posting", "7"))
    }

    @Test fun asksOnlyUnknownGalleriesOneSecondApartAndSavesInTheAppFormat() = runTest {
        val store = MemoryStore().apply { values[WebGalleryKinds.KEY] = "me\t1\tMINOR\tg1\t0\n" }
        val asked = mutableListOf<Pair<String, Long>>()
        val k = kinds(store)
        k.onGalleryList("me", "posting", listOf("1", "2", "3")) { _, _, gno ->
            asked += gno to testScheduler.currentTime
            GalleryKindLookup.Found(if (gno == "2") GalleryKind.MINI else GalleryKind.MAJOR, "g$gno")
        }
        // 저장소에 있던 것은 묻지 않고 바로 보인다.
        assertEquals(mapOf("1" to "마이너"), GalleryBadges.labels.value)
        assertEquals(GalleryKindProgress(0, 2), GalleryBadges.progress.value)
        advanceUntilIdle()
        // 앱과 같이 처음엔 3초(목록 요청이 끝나길), 그 뒤 1초 간격.
        assertEquals(listOf("2" to 3_000L, "3" to 4_000L), asked)
        assertEquals(mapOf("1" to "마이너", "2" to "미니"), GalleryBadges.labels.value)
        assertNull(GalleryBadges.progress.value)
        assertEquals(setOf("me\t1\tMINOR\tg1\t0", "me\t2\tMINI\tg2\t3000", "me\t3\tMAJOR\tg3\t4000"),
            store.values.getValue(WebGalleryKinds.KEY).lines().filter(String::isNotEmpty).toSet())

        // 다시 열어도(새 실행) 알아낸 것은 다시 묻지 않는다.
        k.filler.reset()
        val again = kinds(store)
        again.onGalleryList("me", "posting", listOf("1", "2", "3")) { _, _, gno -> asked += gno to -1L; GalleryKindLookup.Empty }
        advanceUntilIdle()
        assertEquals(2, asked.size)
        assertEquals(mapOf("1" to "마이너", "2" to "미니"), GalleryBadges.labels.value)
    }

    @Test fun emptyGalleryIsRetriedAfterADay() = runTest {
        val store = MemoryStore().apply { values[WebGalleryKinds.KEY] = "me\t5\t\t\t0\n" }
        val asked = mutableListOf<String>()
        val k = kinds(store)
        k.onGalleryList("me", "posting", listOf("5")) { _, _, gno -> asked += gno; GalleryKindLookup.Found(GalleryKind.MINI, "x") }
        advanceUntilIdle()
        assertEquals(emptyList(), asked) // 하루가 안 지남
        advanceTimeBy(GalleryKindFiller.RETRY_UNKNOWN_MILLIS)
        k.onGalleryList("me", "posting", listOf("5")) { _, _, gno -> asked += gno; GalleryKindLookup.Found(GalleryKind.MINI, "x") }
        advanceUntilIdle()
        assertEquals(listOf("5"), asked)
    }

    @Test fun restsWhileDeletingReadingOrBlockedAndStopsOnFailure() = runTest {
        val asked = mutableListOf<String>()
        val k = kinds(MemoryStore())
        deleting.value = 1
        k.onGalleryList("me", "posting", listOf("1", "2")) { _, _, gno -> asked += gno; GalleryKindLookup.Found(GalleryKind.MINI, "m") }
        advanceTimeBy(60_000); runCurrent()
        assertEquals(emptyList(), asked)
        assertEquals(GalleryKindProgress(0, 2, paused = true), GalleryBadges.progress.value)
        // 삭제가 끝나도 리캡이 읽는 중이면 계속 쉰다.
        reading.value = 1
        deleting.value = 0
        advanceTimeBy(60_000); runCurrent()
        assertEquals(emptyList(), asked)
        reading.value = 0
        advanceUntilIdle()
        assertEquals(listOf("1", "2"), asked)

        // 막힘이 아닌 실패면 이번엔 그만두고 남은 것은 다음 목록 때.
        asked.clear()
        k.onGalleryList("me", "posting", listOf("1", "2", "3", "4")) { _, _, gno -> asked += gno; GalleryKindLookup.Failed }
        advanceUntilIdle()
        assertEquals(listOf("3"), asked)
        assertEquals(GalleryKindProgress(0, 2, stopped = true), GalleryBadges.progress.value)

        // 갤로그가 막혔으면 풀릴 때까지 묻지 않는다.
        asked.clear()
        blockedLeft = 5 * 60_000L
        k.onGalleryList("me", "posting", listOf("3", "4")) { _, _, gno -> asked += gno; GalleryKindLookup.Found(GalleryKind.MAJOR, "g") }
        advanceTimeBy(60_000); runCurrent()
        assertEquals(emptyList(), asked)
        blockedLeft = null
        advanceUntilIdle()
        assertEquals(listOf("3", "4"), asked)
    }

    @Test fun keepsBadgesForThisRunWithoutTheUserscriptsStore() = runTest {
        val k = kinds(MemoryStore(failReads = true, failWrites = true))
        k.onGalleryList("me", "posting", listOf("1")) { _, _, _ -> GalleryKindLookup.Found(GalleryKind.MINOR, "m") }
        advanceUntilIdle()
        assertEquals(mapOf("1" to "마이너"), GalleryBadges.labels.value)
        assertTrue(GalleryBadges.progress.value == null)
    }
}

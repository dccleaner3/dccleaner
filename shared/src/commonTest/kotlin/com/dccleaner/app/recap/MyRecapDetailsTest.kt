package com.dccleaner.app.recap

import com.dccleaner.app.ranking.GalleryKind
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 갤로그 줄 주소로 새로 세는 것들(추가 디시 요청 없음)과 유형. */
class MyRecapDetailsTest {
    private val from = LocalDate(2026, 1, 1)
    private val to = LocalDate(2026, 12, 8)
    private fun d(m: Int, day: Int) = LocalDate(2026, m, day)
    private fun e(date: LocalDate, id: String, no: Long, name: String = id, kind: GalleryKind = GalleryKind.MAJOR, text: String = "") =
        RecapEntry(date, name, text, kind = kind, galleryId = id, postNo = no)

    @Test
    fun readsGallogLinks() {
        assertEquals(Triple(GalleryKind.MAJOR, "singlebungle", 123L), parseRecapPostUrl("https://gall.dcinside.com/board/view?id=singlebungle&no=123"))
        assertEquals(Triple(GalleryKind.MINOR, "tft", 5L), parseRecapPostUrl("https://gall.dcinside.com/mgallery/board/view/?id=tft&amp;no=5&page=1"))
        assertEquals(Triple(GalleryKind.MINI, "abc", 9L), parseRecapPostUrl("/mini/board/view/?id=abc&no=9"))
        assertNull(parseRecapPostUrl(null))
        assertNull(parseRecapPostUrl("https://gall.dcinside.com/board/view?id=x"))
    }

    @Test
    fun sameNameDifferentGalleriesAreCountedApartAndLabelled() {
        val posts = List(3) { e(d(1, 1), "stock", it + 1L, "주식") } + List(2) { e(d(1, 1), "stock_new", it + 1L, "주식", GalleryKind.MINOR) }
        val r = buildMyRecap(posts, emptyList(), from, to)
        assertEquals(listOf("주식" to 3, "주식 (마이너)" to 2), r.topGalleries.map { it.name to it.count })
        assertEquals(2, r.galleryCount)
        assertEquals(listOf(GalleryKind.MAJOR to 60, GalleryKind.MINOR to 40), r.kindShares)
    }

    @Test
    fun firstCommentIsTheOldestAndTheLastOfTheSameDayInGallogOrder() {
        // 갤로그 순서(최신 먼저): 같은 날이면 목록에서 뒤가 먼저 쓴 것.
        val comments = listOf(e(d(3, 1), "a", 10, text = "셋째"), e(d(1, 2), "b", 11, "비갤", text = "둘째"), e(d(1, 2), "a", 12, "에이갤", text = "첫째"))
        val posts = listOf(e(d(2, 1), "a", 20, "에이갤", text = "첫 글"))
        val r = buildMyRecap(posts, comments, from, to)
        assertEquals(RecapMoment(d(1, 2), "에이갤", "첫째"), r.firstComment)
        assertEquals(RecapMoment(d(2, 1), "에이갤", "첫 글"), r.firstPost)
        // 글만 있는 계정은 첫 댓글이 없다.
        assertNull(buildMyRecap(posts, emptyList(), from, to).firstComment)
    }

    @Test
    fun dcconFirstCommentKeepsItsPicture() {
        // 디시콘 댓글은 글자를 세지 않아 비어 있다: 카드가 그림을 보이도록 그림 주소를 들고 간다.
        val con = RecapEntry(d(1, 1), "에이갤", recapRowText("ㅁㄴㅇㄹ", dccon = true), dccon = true, galleryId = "a", postNo = 1, dcconUrl = "https://dcimg5.dcinside.com/dccon.php?no=abc")
        val r = buildMyRecap(emptyList(), listOf(e(d(2, 1), "a", 2, text = "글자"), con), from, to)
        assertEquals(RecapMoment(d(1, 1), "a", "", "https://dcimg5.dcinside.com/dccon.php?no=abc"), r.firstComment)
    }

    @Test
    fun busiestDayLaughsAndCommentHabits() {
        val posts = listOf(e(d(5, 5), "g", 100, text = "ㅋㅋㅋ 질문"), e(d(5, 6), "g", 200))
        val comments = listOf(
            e(d(5, 5), "g", 100, text = "ㅋㅋ"), e(d(5, 5), "g", 100), e(d(5, 5), "g", 100), // 내 글에 3개
            e(d(5, 6), "g", 300), e(d(5, 7), "h", 100) // 같은 번호라도 다른 갤
        )
        val r = buildMyRecap(posts, comments, from, to)
        assertEquals(d(5, 5), r.busiestDay)
        assertEquals(4, r.busiestDayCount)
        assertEquals(5, r.laughs)
        assertEquals(3, r.mostCommentsOnOnePost)
        assertEquals(60, r.ownPostCommentPercent)
        // 같은 개수면 앞 날.
        assertEquals(d(1, 1), buildMyRecap(listOf(e(d(1, 2), "g", 1), e(d(1, 1), "g", 2)), emptyList(), from, to).busiestDay)
        // 댓글이 없으면 댓글 습관 값도 없다.
        val postsOnly = buildMyRecap(posts, emptyList(), from, to)
        assertNull(postsOnly.ownPostCommentPercent)
    }

    @Test
    fun galleryShareNeedsSixMonthsOfPosts() {
        // 1월 1일 1,000번 ~ 8월 1일 21,000번에 내 글 100개 → 100 / 20,001 ≈ 0.5%.
        val posts = listOf(e(d(1, 1), "g", 1_000), e(d(8, 1), "g", 21_000)) + List(98) { e(d(3, 1), "g", 2_000L + it) }
        val r = buildMyRecap(posts, emptyList(), from, to)
        assertEquals(100 * 100.0 / 20_001, r.topGalleryShare!!, 1e-9)
        assertEquals("0.50%", formatShare(r.topGalleryShare!!))
        // 6개월이 안 되면 내지 않는다.
        assertNull(galleryShare(listOf(e(d(1, 1), "g", 1), e(d(6, 30), "g", 99))))
        assertNull(galleryShare(listOf(e(d(1, 1), "g", 1))))
        assertEquals("12%", formatShare(12.4))
        assertEquals("3.2%", formatShare(3.24))
        assertNull(formatShare(0.004))
        assertEquals("싱글벙글갤", galleryShortName("싱글벙글"))
        assertEquals("국내야구갤", galleryShortName("국내야구 갤러리"))
        assertEquals("만갤", galleryShortName("만갤"))
        // 같은 이름 갤이 함께 오르면 붙는 "(마이너)"는 "주식 (마이너)갤"이 아니라 "주식 마이너갤"로.
        assertEquals("주식 마이너갤", galleryShortName("주식 (마이너)"))
        assertEquals("주식 미니갤", galleryShortName("주식 갤러리 (미니)"))
    }

    @Test
    fun typesAndTitles() {
        // 같은 갤 id면 이름이 달라도 한 갤로 센다(갤마다 글 1·댓글 2 → 3개).
        val posts = List(15) { e(d(1 + it % 12, 1), "g$it", it.toLong()) }
        val comments = List(30) { e(d(1 + it % 12, 2), "g${it % 15}", 100L + it, "이름$it") }
        val base = buildMyRecap(posts, comments, from, to)
        assertEquals(15, base.activeGalleryCount)
        assertEquals(RecapType.NOMAD, base.type)
        // 한 갤 유형 이름은 갤 이름을 넣고, 가리면 "한 갤".
        val loyal = buildMyRecap(List(30) { e(d(1 + it % 12, 3), "sb", it.toLong(), "싱글벙글") }, emptyList(), from, to)
        assertEquals(RecapType.LOYAL, loyal.type)
        assertEquals("싱글벙글갤 고인물", recapTypeTitle(loyal))
        assertEquals("한 갤 고인물", recapTypeTitle(loyal, hideGalleries = true))
        // 가리면 머리말·칭호·이유 어디에도 갤 이름이 남지 않는다(공유 이미지 칭호 칸).
        val shown = recapTypeHead(loyal, true) + recapTypeTitle(loyal, true) + recapTypeReason(loyal, true)
        assertEquals(false, "싱글벙글" in shown)
        assertEquals("2026년의 나는", recapTypeHead(loyal))
        assertEquals("눈팅 고수", recapTypeTitle(buildMyRecap(emptyList(), emptyList(), from, to)))
    }
}

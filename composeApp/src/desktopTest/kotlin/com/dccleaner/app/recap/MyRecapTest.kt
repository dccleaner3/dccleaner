package com.dccleaner.app.recap

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MyRecapTest {
    private val from = LocalDate.of(2026, 1, 1)
    private val to = LocalDate.of(2026, 12, 7)
    private fun d(m: Int, day: Int) = LocalDate.of(2026, m, day)
    private fun e(m: Int, day: Int, gallery: String = "싱글벙글", text: String = "", dccon: Boolean = false) =
        RecapEntry(d(m, day), gallery, text, dccon)

    @Test
    fun emptyAccountHasNoBusiestMonthNoRatioAndIsQuiet() {
        val r = buildMyRecap(emptyList(), emptyList(), from, to)
        assertEquals(0, r.total)
        assertNull(r.busiestMonth)
        assertNull(r.commentsPerPost)
        assertNull(r.dcconPercent)
        assertNull(r.ratioText)
        assertEquals(0, r.activeDays)
        assertEquals(0, r.longestStreak)
        assertTrue(r.topGalleries.isEmpty())
        assertEquals(RecapType.QUIET, r.type)
    }

    @Test
    fun entriesOutsideTheYearAreIgnored() {
        val posts = listOf(RecapEntry(LocalDate.of(2025, 12, 31), "a"), e(1, 1), RecapEntry(LocalDate.of(2026, 12, 8), "a"))
        val r = buildMyRecap(posts, emptyList(), from, to)
        assertEquals(1, r.posts)
        assertEquals(1, r.activeDays)
    }

    @Test
    fun longestStreakCountsConsecutiveDaysAcrossMonthsAndIgnoresDuplicates() {
        val days = listOf(d(1, 30), d(1, 31), d(2, 1), d(2, 1), d(2, 3), d(3, 1), d(3, 2))
        assertEquals(3, longestStreak(days))
        assertEquals(1, longestStreak(listOf(d(5, 5))))
        assertEquals(0, longestStreak(emptyList()))
        val r = buildMyRecap(days.map { RecapEntry(it, "a") }, emptyList(), from, to)
        assertEquals(6, r.activeDays)
        assertEquals(3, r.longestStreak)
    }

    @Test
    fun busiestMonthPicksTheEarlierMonthOnATie() {
        val posts = listOf(e(3, 1), e(3, 2), e(7, 1))
        val comments = listOf(e(7, 2))
        val r = buildMyRecap(posts, comments, from, to)
        assertEquals(3, r.busiestMonth)
        assertEquals(2, r.busiestMonthCount)
        assertEquals(12, r.monthly.size)
        assertEquals(2, r.monthly[6])
    }

    @Test
    fun ratioAndDcconPercent() {
        val posts = listOf(e(1, 1), e(1, 2))
        val comments = List(5) { e(2, it + 1, dccon = it < 2) }
        val r = buildMyRecap(posts, comments, from, to)
        assertEquals(2.5, r.commentsPerPost)
        assertEquals("1 : 2.5", r.ratioText)
        assertEquals(40, r.dcconPercent)
    }

    @Test
    fun postsOnlyAndCommentsOnly() {
        val postsOnly = buildMyRecap(List(12) { e(1, it + 1) }, emptyList(), from, to)
        assertEquals("1 : 0", postsOnly.ratioText)
        assertNull(postsOnly.dcconPercent)
        assertEquals(RecapType.WRITER, postsOnly.type)

        val commentsOnly = buildMyRecap(emptyList(), List(12) { e(1, it + 1) }, from, to)
        assertNull(commentsOnly.ratioText)
        assertEquals(RecapType.COMMENTER, commentsOnly.type)
        assertEquals("글 없이 댓글로만 12개", recapTypeReason(commentsOnly))
    }

    @Test
    fun topFiveGalleriesSortByCountThenName() {
        val names = listOf("가" to 3, "나" to 5, "다" to 3, "라" to 1, "마" to 2, "바" to 4)
        val posts = names.flatMap { (n, c) -> List(c) { e(1, 1, n) } }
        val r = buildMyRecap(posts, emptyList(), from, to)
        assertEquals(listOf("나" to 5, "바" to 4, "가" to 3, "다" to 3, "마" to 2), r.topGalleries.map { it.name to it.count })
        assertEquals(6, r.galleryCount)
    }

    @Test
    fun frequentWordsComeFromTitlesAndTextCommentsButNotDccons() {
        val posts = listOf(e(1, 1, text = "롤토체스 질문"), e(1, 2, text = "롤토체스 공략"))
        val comments = listOf(e(1, 3, text = "공략 감사"), e(1, 4, text = "질문", dccon = true), e(1, 5, text = "ㅋㅋㅋ 감사"))
        val r = buildMyRecap(posts, comments, from, to)
        assertEquals(listOf("감사" to 2, "공략" to 2, "롤토체스" to 2), r.words)
    }

    @Test
    fun hidingGalleriesAlsoHidesWordsThatNameThem() {
        val posts = listOf(e(1, 1, "국내 주식", "주식 존버"), e(1, 2, "롤토체스", "롤토체스 존버 공략"), e(1, 3, "롤토체스", "공략 주식"))
        val r = buildMyRecap(posts, emptyList(), from, to)
        // "주식"은 "국내 주식" 갤 이름에 들어 있어 뺀다.
        assertEquals(listOf("공략", "존버"), recapWords(r, hideGalleries = true))
        assertEquals(listOf("공략", "존버", "주식"), recapWords(r, hideGalleries = false))
    }

    @Test
    fun typeRulesInOrder() {
        // 적게 쓴 사람: 남은 개수를 그대로
        val quiet = buildMyRecap(List(3) { e(it + 1, 1) }, emptyList(), from, to)
        assertEquals(RecapType.QUIET, quiet.type)
        assertEquals("남은 글·댓글이 3개뿐이에요", recapTypeReason(quiet))
        // 30일 연속(여러 갤)
        val regular = buildMyRecap(List(30) { RecapEntry(from.plusDays(it.toLong()), "g${it % 3}") }, emptyList(), from, to)
        assertEquals(RecapType.REGULAR, regular.type)
        assertEquals("30일 연속으로 글·댓글을 썼어요", recapTypeReason(regular))
        // 디시콘 절반 이상
        assertEquals(RecapType.DCCON, buildMyRecap(emptyList(), List(20) { e(1 + it % 12, 1, dccon = it % 2 == 0) }, from, to).type)
        // 한 갤에서 매일 디시콘만 단 사람: 고인물·개근러보다 디시콘 장인이 먼저
        assertEquals(RecapType.DCCON, buildMyRecap(emptyList(), List(40) { RecapEntry(from.plusDays(it.toLong()), "a", dccon = true) }, from, to).type)
        // 한 갤러리 70% 이상
        val loyal = buildMyRecap(List(16) { e(1 + it % 12, 1) } + List(4) { e(1 + it, 2, "b") }, List(80) { e(1 + it % 12, 3) }, from, to)
        assertEquals(RecapType.LOYAL, loyal.type)
        assertEquals("활동의 96%가 한 갤러리예요", recapTypeReason(loyal))
        // 한 갤에서 30일 연속: 개근러보다 고인물이 먼저
        assertEquals(RecapType.LOYAL, buildMyRecap(List(30) { RecapEntry(from.plusDays(it.toLong()), "a") }, emptyList(), from, to).type)
        // 3개 이상 남긴 갤러리 10곳
        val nomad = buildMyRecap(List(30) { e(1 + it % 12, 1, "g${it % 10}") }, emptyList(), from, to)
        assertEquals(RecapType.NOMAD, nomad.type)
        assertEquals(10, nomad.activeGalleryCount)
        assertEquals("글·댓글을 3개 이상 남긴 갤러리가 10곳이에요", recapTypeReason(nomad))
        // 한 번씩 들른 갤 9곳은 세지 않는다
        val visits = buildMyRecap(List(9) { e(it + 1, 5, "once$it") } + List(12) { e(it + 1, 1, "a") } + List(12) { e(it + 1, 2, "b") }, emptyList(), from, to)
        assertEquals(11, visits.galleryCount)
        assertEquals(2, visits.activeGalleryCount)
        assertEquals(RecapType.WRITER, visits.type)
        // 고루
        assertEquals(RecapType.BALANCED, buildMyRecap(List(5) { e(it + 1, 1, "g${it % 3}") }, List(6) { e(it + 1, 2, "g${it % 3}") }, from, to).type)
    }
}

package com.dccleaner.app.recap

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MyRecapTest {
    private val from = LocalDate(2026, 1, 1)
    private val to = LocalDate(2026, 12, 7)
    private fun d(m: Int, day: Int) = LocalDate(2026, m, day)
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
        val posts = listOf(RecapEntry(LocalDate(2025, 12, 31), "a"), e(1, 1), RecapEntry(LocalDate(2026, 12, 8), "a"))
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

        val commentsOnly = buildMyRecap(emptyList(), List(25) { e(1 + it / 28, 1 + it % 28, "g$it") }, from, to)
        assertNull(commentsOnly.ratioText)
        assertEquals(RecapType.COMMENTER, commentsOnly.type)
        assertEquals("글 없이 댓글로만 25개", recapTypeReason(commentsOnly))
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
    fun frequentWordsComeFromTitlesAndCommentTextIncludingDcconComments() {
        val posts = listOf(e(1, 1, text = "롤토체스 질문"), e(1, 2, text = "롤토체스 공략"))
        // 디시콘과 함께 쓴 글자도 내가 쓴 말이다(갤로그 줄 글자에 디시콘 이름은 들지 않는다).
        val comments = listOf(e(1, 3, text = "공략 감사"), e(1, 4, text = "질문", dccon = true), e(1, 5, text = "ㅋㅋㅋ 감사"), e(1, 6, dccon = true))
        val r = buildMyRecap(posts, comments, from, to)
        assertEquals(listOf("감사" to 2, "공략" to 2, "롤토체스" to 2, "질문" to 2), r.words)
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
        fun daily(days: Int, start: LocalDate = from, gallery: (Int) -> String = { "a" }) = List(days) { RecapEntry(start.plus(it.toLong(), DateTimeUnit.DAY), gallery(it)) }
        // 적게 쓴 사람(20개 미만): 남은 개수를 그대로
        val quiet = buildMyRecap(List(19) { e(1 + it % 12, 1 + it / 12, "g$it") }, emptyList(), from, to)
        assertEquals(RecapType.QUIET, quiet.type)
        assertEquals("남은 글·댓글이 19개뿐이에요", recapTypeReason(quiet))
        // 개근러: 기간의 모든 날(오늘은 아직 안 써도 된다). 한 갤에서 매일 쓴 사람도 고인물보다 개근러가 먼저(사용자 2026-12-10).
        val regular = buildMyRecap(daily(340), emptyList(), from, to)
        assertEquals(RecapType.REGULAR, regular.type)
        assertEquals("341일 중 340일 글·댓글을 썼어요", recapTypeReason(regular))
        assertEquals(RecapType.REGULAR, buildMyRecap(daily(341), emptyList(), from, to).type)
        // 30일만 매일 쓰고 그친 사람·한가운데 하루 빠진 사람은 개근이 아니다.
        assertEquals(RecapType.LOYAL, buildMyRecap(daily(30), emptyList(), from, to).type)
        assertEquals(RecapType.LOYAL, buildMyRecap(daily(340).filterIndexed { i, _ -> i != 100 }, emptyList(), from, to).type)
        // 기간이 30일이 안 되면(1월 초) 매일 써도 개근러로 보지 않는다.
        val shortTo = from.plus(9, DateTimeUnit.DAY)
        assertEquals(RecapType.LOYAL, buildMyRecap(List(30) { RecapEntry(from.plus(it % 10L, DateTimeUnit.DAY), "a") }, emptyList(), from, shortTo).type)
        // 디시콘 장인: 댓글 100개 이상, 60% 이상 디시콘
        val cons = { count: Int, every: Int -> List(count) { RecapEntry(from.plus(it * 2L, DateTimeUnit.DAY), "g${it % 9}", dccon = it % every != 0) } }
        assertEquals(RecapType.DCCON, buildMyRecap(emptyList(), List(100) { RecapEntry(from.plus(it * 2L, DateTimeUnit.DAY), "g${it % 9}", dccon = it % 5 < 3) }, from, to).type)
        assertEquals("댓글의 60%가 디시콘이에요", recapTypeReason(buildMyRecap(emptyList(), List(100) { RecapEntry(from.plus(it * 2L, DateTimeUnit.DAY), "g${it % 9}", dccon = it % 5 < 3) }, from, to)))
        assertEquals(RecapType.NOMAD, buildMyRecap(emptyList(), cons(99, 10), from, to).type)
        assertEquals(RecapType.NOMAD, buildMyRecap(emptyList(), List(100) { RecapEntry(from.plus(it * 2L, DateTimeUnit.DAY), "g${it % 9}", dccon = it % 100 < 59) }, from, to).type)
        // 고인물: 한 갤 90% 이상
        val loyal = buildMyRecap(List(90) { e(1 + it % 12, 1 + it / 12) } + List(10) { e(1 + it, 2, "b") }, emptyList(), from, to)
        assertEquals(RecapType.LOYAL, loyal.type)
        assertEquals("활동의 90%가 한 갤러리예요", recapTypeReason(loyal))
        // 89%면 고인물이 아니다(글만 100개라 다음 순서의 리젠 담당).
        assertEquals(RecapType.WRITER, buildMyRecap(List(89) { e(1 + it % 12, 1 + it / 12) } + List(11) { e(1 + it, 2, "b") }, emptyList(), from, to).type)
        // 갤러리 유목민: 1위 갤 60% 미만 + 3개 이상 남긴 갤 5곳
        val nomad = buildMyRecap(List(30) { e(1 + it % 12, 1 + it / 12, "g${it % 5}") }, emptyList(), from, to)
        assertEquals(RecapType.NOMAD, nomad.type)
        assertEquals("갤러리 5곳에 나눠 썼어요 · 1위 갤도 20%", recapTypeReason(nomad))
        // 한 번씩 들른 갤은 세지 않는다(3개 이상 남긴 갤 2곳뿐).
        val visits = buildMyRecap(List(9) { e(it + 1, 5, "once$it") } + List(12) { e(it + 1, 1, "a") } + List(12) { e(it + 1, 2, "b") }, emptyList(), from, to)
        assertEquals(2, visits.activeGalleryCount)
        assertEquals(RecapType.BALANCED, visits.type)
        // 리젠 담당: 글 100개 이상, 댓글이 글의 3.5배 이하(갤러리를 모르는 빠른 리캡 모양으로 본다)
        val writer = buildCalendarRecap(mapOf(d(3, 2) to RecapDay(300, 1_050)), from, to).copy(commentsPerPost = 3.5)
        assertEquals(RecapType.WRITER, recapType(writer))
        assertEquals("글을 300개 썼어요 · 글댓비 1 : 3.5", recapTypeReason(writer.copy(type = RecapType.WRITER)))
        assertEquals(RecapType.BALANCED, recapType(writer.copy(comments = 1_051)))
        // 만능 디시인 이유는 숫자 없이(바로 아래 합계 칸과 같은 숫자를 되풀이하지 않게).
        assertEquals("글과 댓글을 고루 썼어요", recapTypeReason(writer.copy(comments = 1_051, type = RecapType.BALANCED)))
        assertEquals(RecapType.BALANCED, recapType(writer.copy(posts = 99, comments = 300)))
        // 나머지 칭호라 고루 쓰지 않은 사람도 받는다: 적은 쪽이 1/5 미만이면 숫자로.
        val balanced = writer.copy(type = RecapType.BALANCED)
        assertEquals("글 40개 · 댓글 0개", recapTypeReason(balanced.copy(posts = 40, comments = 0)))
        assertEquals("글 50개 · 댓글 300개", recapTypeReason(balanced.copy(posts = 50, comments = 300)))
        assertEquals("글과 댓글을 고루 썼어요", recapTypeReason(balanced.copy(posts = 10, comments = 30)))
        // 댓글 장인: 댓글이 글의 8배 이상
        assertEquals(RecapType.COMMENTER, recapType(writer.copy(posts = 100, comments = 800)))
        assertEquals("댓글 800개 · 글댓비 1 : 8", recapTypeReason(writer.copy(posts = 100, comments = 800, commentsPerPost = 8.0, type = RecapType.COMMENTER)))
        assertEquals(RecapType.BALANCED, recapType(writer.copy(posts = 100, comments = 799)))
    }
}

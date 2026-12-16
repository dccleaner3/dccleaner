package com.dccleaner.app.recap

import com.dccleaner.app.ranking.GalleryKind
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/** 여러 계정 리캡 합치기: 원본 목록으로 한 번에 만든 것과 같아야 하는 값은 같은지, 상위 목록은 같은 것끼리 더하는지. */
class MyRecapMergeTest {
    private val from = LocalDate(2026, 1, 1)
    private val to = LocalDate(2026, 12, 16)
    private fun d(m: Int, day: Int) = LocalDate(2026, m, day)
    private fun e(date: LocalDate, id: String, no: Long, text: String = "", kind: GalleryKind = GalleryKind.MAJOR, replies: Int = 0, dccon: String? = null) =
        RecapEntry(date, id, text, dccon != null, kind, id, no, dccon, replies)

    private val aPosts = listOf(e(d(1, 3), "lol", 1, "롤 패치 롤 패치", replies = 5), e(d(1, 4), "lol", 2, "롤 패치"), e(d(3, 1), "stock", 3))
    private val aComments = listOf(e(d(1, 4), "lol", 9, "ㅋㅋ 맞음?"), e(d(1, 5), "lol", 9, "개추", dccon = null), e(d(1, 5), "lol", 9, "개추"), e(d(1, 5), "lol", 9, "개추"))
    private val bPosts = listOf(e(d(1, 2), "stock", 10, "주식 폭락", replies = 9), e(d(1, 6), "stock", 11, "주식 폭락!"), e(d(2, 1), "stock", 12, "주식"))
    private val bComments = listOf(e(d(1, 6), "stock", 10, "ㅠㅠ"), e(d(1, 7), "lol", 20, "개추"), e(d(1, 7), "lol", 20, "개추"), e(d(1, 8), "lol", 21, "개추"), e(d(6, 30), "stock", 12, "ㄹㅇ"))

    @Test
    fun countsAndDayFiguresMatchBuildingFromAllRows() {
        val a = buildMyRecap(aPosts, aComments, from, to)
        val b = buildMyRecap(bPosts, bComments, from, to)
        val whole = buildMyRecap(aPosts + bPosts, aComments + bComments, from, to)
        val m = mergeRecaps(a, listOf(b))
        assertEquals(whole.posts, m.posts)
        assertEquals(whole.comments, m.comments)
        assertEquals(whole.monthly, m.monthly)
        assertEquals(whole.weekdays, m.weekdays)
        assertEquals(whole.daily, m.daily)
        assertEquals(whole.activeDays, m.activeDays)
        assertEquals(whole.longestStreak, m.longestStreak)
        assertEquals(whole.longestBreak, m.longestBreak)
        assertEquals(whole.busiestDay to whole.busiestDayCount, m.busiestDay to m.busiestDayCount)
        assertEquals(whole.busiestMonth, m.busiestMonth)
        assertEquals(whole.laughs, m.laughs)
        assertEquals(whole.marks, m.marks)
        assertEquals(whole.receivedReplies, m.receivedReplies)
        assertEquals(whole.commentsPerPost, m.commentsPerPost)
        assertEquals(whole.firstPost, m.firstPost)
        assertEquals(whole.firstComment, m.firstComment)
        assertEquals(whole.topPost, m.topPost)
        assertEquals(whole.topGalleries.map { it.key to it.count }, m.topGalleries.map { it.key to it.count })
        assertEquals(whole.words, m.words)
        assertEquals(whole.repeatedComment, m.repeatedComment)
        assertEquals(recapType(m), m.type)
        assertEquals(2, m.accounts)
        assertNull(m.topGalleryShare)
    }

    @Test
    fun aloneIsUnchanged() {
        val a = buildMyRecap(aPosts, aComments, from, to)
        assertSame(a, mergeRecaps(a, emptyList()))
        assertEquals(1, a.accounts)
    }

    @Test
    fun ratiosAreWeightedAndUnknownsStayUnknown() {
        val a = buildMyRecap(aPosts, aComments, from, to).copy(dcconPercent = 50, guestbook = null, ownPostCommentPercent = null)
        val b = buildMyRecap(bPosts, bComments, from, to).copy(dcconPercent = 0, guestbook = 7)
        val m = mergeRecaps(a, listOf(b))
        // 댓글 4개 중 50% + 5개 중 0% = 9개 중 2개.
        assertEquals(22, m.dcconPercent)
        assertEquals(7, m.guestbook)
        assertEquals(b.ownPostCommentPercent, m.ownPostCommentPercent)
    }

    @Test
    fun dcconsOnlyFromPicturesThisAccountHasAndAddedUp() {
        val a = buildMyRecap(aPosts, aComments, from, to).copy(topDccons = listOf("x" to 3, "y" to 2))
        val b = buildMyRecap(bPosts, bComments, from, to).copy(topDccons = listOf("y" to 5, "z" to 9))
        assertEquals(listOf("y" to 7, "x" to 3), mergeRecaps(a, listOf(b)).topDccons)
    }

    @Test
    fun busiestDayGalleryOnlyWhenOneAccountWroteThatDay() {
        val a = buildMyRecap(listOf(e(d(3, 14), "lol", 1), e(d(3, 14), "lol", 2)), emptyList(), from, to)
        val b = buildMyRecap(listOf(e(d(3, 14), "lol", 5), e(d(5, 1), "stock", 6), e(d(5, 1), "stock", 7), e(d(5, 1), "stock", 8)), emptyList(), from, to)
        // 3월 14일: 둘 다 써서 4개가 가장 많은 날이지만 갤 개수는 모른다.
        val m = mergeRecaps(a, listOf(b))
        assertEquals(d(3, 14) to 3, m.busiestDay to m.busiestDayCount)
        assertNull(m.busiestDayGallery)
        val c = buildMyRecap(listOf(e(d(7, 1), "x", 9)), emptyList(), from, to)
        assertEquals("lol" to 2, mergeRecaps(a, listOf(c)).busiestDayGallery?.let { it.key.substringAfter(':') to it.count })
    }

    @Test
    fun laterEndWinsAndSameNameLabelsAreRedone() {
        val a = buildMyRecap(listOf(e(d(1, 1), "stock", 1), e(d(1, 1), "stock", 2), e(d(1, 1), "stock2", 1, kind = GalleryKind.MINOR)), emptyList(), from, d(12, 10))
            .let { r -> r.copy(topGalleries = r.topGalleries.map { it.copy(name = if (it.kind == GalleryKind.MINOR) "주식 (마이너)" else "주식") }) }
        val b = buildMyRecap(listOf(e(d(12, 15), "stock2", 5, kind = GalleryKind.MINOR)), emptyList(), from, to)
            .let { r -> r.copy(topGalleries = r.topGalleries.map { it.copy(name = "주식") }) }
        val m = mergeRecaps(a, listOf(b))
        assertEquals(to, m.to)
        assertEquals(listOf("주식" to 2, "주식 (마이너)" to 2), m.topGalleries.map { it.name to it.count })
    }
}

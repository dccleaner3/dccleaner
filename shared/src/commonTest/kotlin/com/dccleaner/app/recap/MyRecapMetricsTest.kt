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

/** 2026-12-10 새 지표: 올해의 글·갤러리 이동·가장 오래 쉰 기간·같은 말 반복·말버릇·몰아 쓴 날·받은 방명록. */
class MyRecapMetricsTest {
    private val from = LocalDate(2026, 1, 1)
    private val to = LocalDate(2026, 12, 10)
    private fun d(m: Int, day: Int) = LocalDate(2026, m, day)
    private fun post(date: LocalDate, gall: String, title: String, replies: Int = 0, no: Long = 1) =
        RecapEntry(date, gall, title, kind = GalleryKind.MAJOR, galleryId = gall, postNo = no, replies = replies)
    private fun comment(date: LocalDate, gall: String, text: String, dccon: Boolean = false) =
        RecapEntry(date, gall, text, dccon, kind = GalleryKind.MAJOR, galleryId = gall, postNo = 9)

    @Test
    fun longestBreakStaysInsideTheYear() {
        // 가운데 3월 3일~6월 9일(99일)보다 마지막 뒤 6월 11일~12월 10일(183일)이 길다.
        assertEquals(d(6, 11) to d(12, 10), longestBreak(listOf(d(3, 2), d(6, 10)), from, to))
        // 첫 활동 전(1월 1일~4월 30일, 120일)은 쉰 게 아니라 아직 시작 안 한 것이라 세지 않는다.
        assertEquals(d(5, 2) to d(5, 31), longestBreak(listOf(d(5, 1), d(6, 1), d(12, 10)) + (6..12).flatMap { m -> (1..28).map { d(m, it) } }, from, to))
        assertNull(longestBreak(listOf(d(5, 1), d(5, 2)), from, d(5, 2)))
        // 첫날·오늘에 썼으면 앞뒤 끝은 쉰 기간이 아니다.
        assertEquals(d(3, 3) to d(6, 9), longestBreak(listOf(d(1, 1), d(3, 2), d(6, 10), d(7, 1), d(12, 10)) + (7..12).map { d(it, 2) }, from, to))
        // 기간 밖 활동은 보지 않는다(지난해 12월 31일을 첫 활동으로 치지 않아 3월 2일 전은 세지 않는다).
        assertNull(longestBreak(listOf(LocalDate(2025, 12, 31), d(3, 2), d(3, 3)), from, d(3, 3)))
        assertEquals(d(3, 4) to d(3, 10), longestBreak(listOf(LocalDate(2025, 12, 31), d(3, 2), d(3, 3)), from, d(3, 10)))
        assertNull(longestBreak(emptyList(), from, to))
        assertNull(longestBreak(listOf(d(1, 1), d(1, 2)), from, d(1, 2)))
        // 같은 길이면 앞의 것.
        assertEquals(d(1, 2) to d(1, 3), longestBreak(listOf(d(1, 1), d(1, 4), d(1, 7)), from, d(1, 7)))
    }

    @Test
    fun bestPostIsTheMostRepliedAndRepliesAreSummed() {
        val posts = listOf(post(d(3, 1), "롤", "첫 글", 5), post(d(2, 1), "만화", "질문 있음", 14), post(d(1, 1), "롤", "빈 글"),
            post(d(4, 1), "롤", "같은 수 나중 글", 14))
        val r = buildMyRecap(posts, emptyList(), from, to)
        assertEquals(RecapTopPost(d(2, 1), "만화", "질문 있음", 14), r.topPost)
        assertEquals(33, r.receivedReplies)
        // 댓글 달린 글이 없으면 카드가 없다.
        assertNull(buildMyRecap(listOf(post(d(1, 1), "롤", "a")), emptyList(), from, to).topPost)
    }

    @Test
    fun repeatedCommentSkipsLaughsCriesPunctuationAndDcconOnly() {
        val c = List(5) { comment(d(1, 1), "롤", "ㅋㅋㅋㅋ") } + List(5) { comment(d(1, 1), "롤", "ㅇㅇ") } +
            List(4) { comment(d(1, 1), "롤", "굿굿") } + List(6) { comment(d(1, 1), "롤", "", dccon = true) } +
            List(3) { comment(d(1, 1), "롤", "  이거  맞냐 ") } + List(3) { comment(d(1, 1), "롤", "개추요") } +
            List(2) { comment(d(1, 1), "롤", "두 번만 단 말") }
        // 웃음만인 "ㅋㅋㅋㅋ"·디시콘만은 빠지고, 뜻 있는 짧은 말 "ㅇㅇ"은 센다.
        assertEquals("ㅇㅇ" to 5, repeatedComment(c))
        assertEquals("굿굿" to 4, repeatedComment(c.filter { it.text != "ㅇㅇ" }))
        // 같은 3번이면 가나다순, 띄어쓰기는 하나로.
        assertEquals("개추요" to 3, repeatedComment(c.filter { it.text != "ㅇㅇ" && it.text != "굿굿" }))
        assertNull(repeatedComment(c.filter { it.text != "ㅇㅇ" && it.text != "굿굿" && it.text != "개추요" && "맞냐" !in it.text }))
        assertEquals("ㅇㅇ" to 312, repeatedComment(List(312) { comment(d(1, 1), "롤", "ㅇㅇ") }))
        // 자음만이어도 웃음·울음 말고 남는 글자가 있으면 센다.
        assertEquals("ㄹㅇㅋㅋ" to 4, repeatedComment(List(4) { comment(d(1, 1), "롤", "ㄹㅇㅋㅋ") } + List(5) { comment(d(1, 1), "롤", "ㅋㅋㅎㅎ") }))
        assertEquals(listOf(true, false, true, true, true, false, false, false, false),
            listOf("ㅇㅇ", "ㅋㅋㅋㅋ", "굿굿", "ㄹㅇㅋㅋ", "개추요", "ㅠㅠ!!", "ㅠㅠ", "??", "ㅎㅎ...").map(::repeatCounts))
    }

    @Test
    fun marksAndLines() {
        assertEquals(RecapMarks(cries = 3, questions = 2, exclaims = 1), recapMarks(sequenceOf("ㅠㅠ 왜?", "ㅠ!", "https://x.com/?a=1", "진짜？")))
        assertEquals("ㅠ 3번 · ? 2번 · ! 1번", recapMarksLine(RecapMarks(3, 2, 1)))
        assertEquals("? 1,200번", recapMarksLine(RecapMarks(0, 1_200, 0)))
        assertNull(recapMarksLine(RecapMarks()))
    }

    @Test
    fun busiestDayNamesItsGallery() {
        val all = List(3) { post(d(3, 14), "리그 오브 레전드", "a") } + post(d(3, 14), "만화", "b") + post(d(5, 1), "만화", "c")
        val r = buildMyRecap(all, emptyList(), from, to)
        assertEquals("가장 많이 쓴 날 3월 14일 · 4개 · 리그 오브 레전드갤에 3개", recapBusiestDayLine(r))
        val one = buildMyRecap(List(2) { post(d(3, 14), "만화", "a") }, emptyList(), from, to)
        assertEquals("가장 많이 쓴 날 3월 14일 · 만화갤에 2개", recapBusiestDayLine(one))
        // 폰 폭에서 넘치면 갤 꼬리를 뺀 줄.
        assertEquals("가장 많이 쓴 날 3월 14일 · 4개", recapBusiestDayLine(r, withGallery = false))
        assertEquals("가장 많이 쓴 날 3월 14일 · 2개", recapBusiestDayLine(one, withGallery = false))
        // 달력만이면 갤 없이.
        val quick = buildCalendarRecap(mapOf(d(3, 14) to RecapDay(2, 3)), from, to)
        assertEquals("가장 많이 쓴 날 3월 14일 · 5개", recapBusiestDayLine(quick))
    }

    @Test
    fun guestbookAndBreakComeFromTheCalendarToo() {
        val quick = buildCalendarRecap(mapOf(d(1, 1) to RecapDay(1, 0, 2), d(1, 5) to RecapDay(0, 0, 3), d(12, 10) to RecapDay(0, 1)), from, to)
        assertEquals(5, quick.guestbook)
        // 방명록만 받은 날은 활동한 날이 아니다.
        assertEquals(2, quick.activeDays)
        assertEquals("받은 방명록 5개", recapGuestbookLine(quick))
        assertEquals("342일 · 1월 2일~12월 9일", recapBreakText(quick))
        assertNull(recapGuestbookLine(quick.copy(guestbook = 0)))
        assertNull(recapGuestbookLine(quick.copy(guestbook = null)))
        // 하루 거른 것은 쉰 것으로 치지 않는다.
        assertNull(recapBreakText(buildCalendarRecap(mapOf(d(1, 1) to RecapDay(1, 0), d(1, 3) to RecapDay(1, 0)), from, d(1, 3))))
    }
}

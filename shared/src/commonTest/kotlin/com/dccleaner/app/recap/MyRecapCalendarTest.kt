package com.dccleaner.app.recap

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 갤로그 달력 풀기·목록 멈춤 규칙·자주 쓴 말·디시콘·숫자 표(앱과 유저스크립트가 같은 결과를 내는지 jvm·js 둘 다에서 돈다). */
class MyRecapCalendarTest {
    private val from = LocalDate(2026, 1, 1)
    private val to = LocalDate(2026, 12, 10)
    private val today = LocalDate(2026, 12, 7)

    private fun calendarHtml(year: Int, month: Int, days: Map<Int, Pair<Int, Int>>) = buildString {
        append("""<div class="cal_topbox"><div class="tit_box"><strong>$year.${month.toString().padStart(2, '0')}</strong></div></div><table class="calendar_box"><tbody><tr>""")
        days.forEach { (day, counts) ->
            append("""<td><div class="daybox"><span class="$day day writing_day"><button type="button">$day</button></span><script>set_day_popup($day, {"day_class":"mix_day","day_link":"\/tester?date=x","show_album":true,"show_scrap":false,"write_cnt":${counts.first},"comment_cnt":${counts.second},"scrap_cnt":0,"guestbook_cnt":1});</script></div></td>""")
        }
        append("</tr></tbody></table>")
    }

    private fun quick(posts: Int, comments: Int) = buildCalendarRecap(
        mapOf(LocalDate(2026, 3, 2) to RecapDay(posts, comments)), from, to)

    @Test
    fun readsTheCalendarFragment() {
        val html = calendarHtml(2026, 5, mapOf(1 to (13 to 50), 2 to (0 to 0), 17 to (14 to 137), 40 to (1 to 1)))
        val days = parseRecapCalendar(html, 2026, 5)!!
        // 글·댓글이 없어도 방명록을 받은 날은 남긴다(받은 방명록 합에 쓴다).
        assertEquals(mapOf(LocalDate(2026, 5, 1) to RecapDay(13, 50, 1), LocalDate(2026, 5, 2) to RecapDay(0, 0, 1),
            LocalDate(2026, 5, 17) to RecapDay(14, 137, 1)), days)
        // 방명록 칸이 없어도 글·댓글 수만으로 읽는다.
        assertEquals(RecapDay(13, 50), parseRecapCalendar(html.replace(",\"guestbook_cnt\":1", ""), 2026, 5)!![LocalDate(2026, 5, 1)])
        // 다른 달·빈 응답·오류 페이지는 못 읽은 것으로.
        assertNull(parseRecapCalendar(html, 2026, 6))
        assertNull(parseRecapCalendar("", 2026, 5))
        assertNull(parseRecapCalendar("<html>500 Internal Server Error</html>", 2026, 5))
        // 활동 없는 달은 빈 지도.
        assertEquals(emptyMap(), parseRecapCalendar(calendarHtml(2026, 3, emptyMap()), 2026, 3))
        // 숫자 칸 이름이 바뀌면 0이 아니라 못 읽은 것으로(목록 읽기로 넘어간다).
        assertNull(parseRecapCalendar(html.replace("comment_cnt", "reply_cnt"), 2026, 5))
    }

    @Test
    fun stopRuleUsesOnlyRowsWithKnownDates() {
        val old = LocalDate(2025, 5, 1)
        assertTrue(recapPageIsPast(listOf(old, null, old), from))
        assertFalse(recapPageIsPast(listOf(null, null), from))
        assertFalse(recapPageIsPast(listOf(old, from), from))
        assertFalse(recapPageIsPast(emptyList(), from))
    }

    @Test
    fun countsDcconsByTheWholeAddress() {
        fun c(url: String?) = RecapEntry(from, "갤", dccon = url != null, dcconUrl = url)
        val a = "https://dcimg5.dcinside.com/dccon.php?no=aaa"
        val b = "https://dcimg5.dcinside.com/dccon.php?no=bbb"
        val once = "https://dcimg5.dcinside.com/dccon.php?no=ccc"
        val comments = List(3) { c(a) } + List(3) { c(b) } + c(once) + c(null) + List(5) { c("https://dcimg5.dcinside.com/dccon.php?no=d$it") }
        // 같은 수면 주소순, 한 번만 쓴 것은 뺀다.
        assertEquals(listOf(a to 3, b to 3), topDccons(comments))
        assertEquals(listOf(a to 3, b to 3), buildMyRecap(emptyList(), comments, from, today).topDccons)
    }

    @Test
    fun mergesDcconsWhosePicturesAreTheSameBytes() {
        val candidates = listOf("a" to 9, "b" to 6, "c" to 5, "d" to 4, "e" to 3, "f" to 2)
        val images = mapOf("a" to byteArrayOf(1, 2), "b" to byteArrayOf(3), "c" to byteArrayOf(1, 2), "d" to byteArrayOf(3), "e" to byteArrayOf(1, 2), "f" to byteArrayOf(7))
        // a·c·e는 같은 그림(9+5+3), b·d도(6+4). 합친 줄은 앞 주소, 다시 많은 순 3개.
        assertEquals(listOf("a" to 17, "b" to 10, "f" to 2), mergeSameDccons(candidates, images))
        // 4위 밖 후보끼리 합쳐 3위를 넘어설 수 있다(그래서 3개보다 많이 받는다).
        val late = listOf("a" to 9, "b" to 6, "c" to 5, "d" to 4, "e" to 3)
        val lateImages = mapOf("a" to byteArrayOf(1), "b" to byteArrayOf(2), "c" to byteArrayOf(3), "d" to byteArrayOf(4), "e" to byteArrayOf(4))
        assertEquals(listOf("a" to 9, "d" to 7, "b" to 6), mergeSameDccons(late, lateImages))
        // 그림을 못 받은 주소는 합치지 않고 제 횟수로 남는다(1위를 못 받았으면 화면이 카드를 뺀다). 같은 횟수면 후보 순서.
        assertEquals(listOf("a" to 9, "b" to 6, "c" to 6), mergeSameDccons(listOf("a" to 9, "b" to 6, "c" to 3, "d" to 3), mapOf("b" to byteArrayOf(5), "c" to byteArrayOf(8), "d" to byteArrayOf(8))))
        assertEquals(emptyList(), mergeSameDccons(emptyList(), emptyMap()))
    }

    @Test
    fun frequentWordsDropLinksAppTailsScreenTextAndCommonWords() {
        val texts = listOf(
            "https://gall.dcinside.com/board/view/?id=singlebungle&no=1 이거 봐라 롤토체스",
            "gall.dcinside.com/mgallery/board/view?id=tft 롤토체스 image.jpg",
            "엥  - dc App", "나도 고마워-dcapp", "나도 그래 - dc official App",
            "본문 바로보기", "본문 바로보기", "익명 사용 미니갤에 남긴 글은 작성자만 볼 수 있습니다.", "익명 사용 미니갤에 남긴 글은 작성자만 볼 수 있습니다.",
            "고마워 형님", "형님 ㅋㅋ", "@고닉형 ㄹㅇ", "@고닉형 맞음"
        )
        assertEquals(listOf("고마워" to 2, "롤토체스" to 2, "형님" to 2), recapTopWords(texts.asSequence()))
        // 걸러 낼 것이 없는 글은 예전 세기와 같다(한 줄 안에서 겹친 말은 한 번).
        assertEquals(listOf("공략" to 2, "질문" to 2), recapTopWords(sequenceOf("질문 공략 공략", "질문 공략", "기타")))
        assertEquals("엥", cleanRecapText("엥  - dc App").trim())
        assertEquals("ㄹㅇ 그건 아님", cleanRecapText("@고닉형 ㄹㅇ @유동닉 그건 아님").replace(Regex("\\s+"), " ").trim())
    }

    @Test
    fun numbersTableHidesRowsWithoutValues() {
        val q = quick(4, 10)
        // 빠른 리캡은 표가 없다(목록 숫자 0을 보이지 않게, 댓글 습관 카드도 다 읽은 뒤에만이었다).
        assertTrue(recapNumberRows(q).isEmpty())
        val full = q.copy(detailed = true, mostCommentsOnOnePost = 23, ownPostCommentPercent = 12,
            marks = RecapMarks(cries = 3), receivedReplies = 1_820)
        // 이름 글자 폭이 좁은 순(한글 2·그 밖 1). 쉰 기간은 잔디, 댓글 단 글 수는 뺐다(사용자 2026-12-10).
        assertEquals(listOf("글댓비" to "1 : 2.5", "말버릇" to "ㅠ 3번", "내 글에 단 댓글" to "12%", "내 글에 달린 댓글" to "1,820개",
            "한 글에 가장 많이 단 댓글" to "23개"), recapNumberRows(full))
        assertEquals(listOf(6, 6, 15, 17, 25), recapNumberRows(full).map { recapLabelWidth(it.first) })
        // 같은 폭이면 원래 순서(글댓비 → 말버릇).
        assertEquals(5, recapLabelWidth("ab 가"))
        // 글이 없으면 글댓비·내 글 줄이 없고, 한 글 최다 1개는 숨긴다.
        val noPosts = full.copy(posts = 0, commentsPerPost = null, mostCommentsOnOnePost = 1)
        assertEquals(listOf("말버릇"), recapNumberRows(noPosts).map { it.first })
        // 글은 있는데 달린 댓글이 0이면 그 줄은 숨긴다(예전에도 안 보였다).
        assertFalse(recapNumberRows(full.copy(receivedReplies = 0)).any { it.first == "내 글에 달린 댓글" })
    }
}

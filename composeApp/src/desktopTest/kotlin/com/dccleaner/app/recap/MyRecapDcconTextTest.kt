package com.dccleaner.app.recap

import com.dccleaner.app.network.gallogListItemText
import org.jsoup.Jsoup
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 로그인한 본인 갤로그는 디시콘 댓글 줄의 `p.txt`에 디시콘 이름을 글자로 넣는다(사용자 2026-12-10 폰). 리캡은 디시콘 줄 글자를 세지 않는다. */
class MyRecapDcconTextTest {
    private fun recapText(body: String): String {
        val link = Jsoup.parse("""<li data-no="1"><div class="gall_linkbox"><a class="link" href="x">$body</a></div></li>""").selectFirst(".gall_linkbox .link")
        val dccon = link?.selectFirst(".comment_dccon") != null || link?.selectFirst(".written_dccon") != null
        return recapRowText(gallogListItemText(link, "comment"), dccon)
    }

    private val con = """<div class="comment_dccon"><img class="written_dccon" src="s" conalt="ㅁㄴㅇㄹ" alt="ㅁㄴㅇㄹ" title="ㅁㄴㅇㄹ"></div>"""

    @Test
    fun dcconRowTextIsNotCounted() {
        assertEquals("", recapText("""<p class="txt">ㅁㄴㅇㄹ</p>$con"""))
        assertEquals("", recapText(con))
        // 디시콘이 아닌 줄은 그대로.
        assertEquals("ㅁㄴㅇㄹ 진짜", recapText("""<p class="txt">ㅁㄴㅇㄹ 진짜</p>"""))
    }

    @Test
    fun dcconNameNeverReachesWordsRepeatsOrMarks() {
        val d = LocalDate(2026, 3, 1)
        val comments = List(5) { RecapEntry(d, "a", recapText("""<p class="txt">ㅁㄴㅇㄹ?ㅠ</p>$con"""), dccon = true) } +
            List(3) { RecapEntry(d, "a", recapText("""<p class="txt">좋네</p>"""), dccon = false) }
        val r = buildMyRecap(emptyList(), comments, LocalDate(2026, 1, 1), LocalDate(2026, 12, 10))
        assertTrue(r.words.none { "ㅁㄴㅇㄹ" in it.first })
        assertEquals("좋네" to 3, r.repeatedComment)
        assertEquals(RecapMarks(), r.marks)
        assertEquals(63, r.dcconPercent)
    }
}

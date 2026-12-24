package com.dccleaner.app.network

import com.dccleaner.app.model.GallListResult
import com.dccleaner.app.model.UserInfo
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** 아이폰 사파리(브라우저 DOM)가 앱(jsoup)과 같은 견본을 같은 결과로 푸는지(desktopTest GallogPageParityTest와 같은 기대값). */
class WebGallogParseTest {
    private val today = LocalDate(2026, 12, 13)

    @Test fun webReadsEveryListFixtureLikeTheApp() {
        for (f in GALLOG_PAGE_FIXTURES) assertEquals(f.expected, parseGallogListPage(f.html, f.type, today).summary(), f.name)
    }

    @Test fun countsAreFoundByHeadingNotByPosition() {
        fun box(name: String, n: String) = "<section><div><header><div><h2 class='tit'>$name<span class='num'>($n)</span></h2></div></header></div></section>"
        val html = "<div id='top_bg'><div class='galler_info'><strong>닉네임</strong></div></div><main id='container'><section><section><h2>2026 리캡</h2></section>" +
            box("게시물", "1,234") + box("댓글", "56") + "</section></main>"
        assertEquals(UserInfo("닉네임", "1,234", "56", "abc"), parseGallogUserInfo(html, "abc"))
        val list = "<button>전체<span class='num'>(1,234)</span></button><button>갤러리<span class='num'>(9)</span></button><div class='option_sort gallog'></div>"
        assertEquals(GallListResult.Success(emptyMap(), 1234), parseGallList(list))
    }

    @Test fun shortDatesFollowTheAppRules() {
        assertEquals(LocalDate(2026, 12, 13), parseGallogDate("13:45", today))
        assertEquals(LocalDate(2026, 12, 1), parseGallogDate("12.01", today))
        // 오늘보다 뒤 날짜면 지난해.
        assertEquals(LocalDate(2025, 12, 20), parseGallogDate("12.20", today))
        assertEquals(null, parseGallogDate("02.30", today))
        assertEquals(LocalDate(2024, 2, 29), parseGallogDate("24.02.29", today))
        assertEquals(null, parseGallogDate("", today))
    }
}

package com.dccleaner.app.network

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

/** 아이폰 사파리(브라우저 DOM)가 앱(jsoup)과 같은 견본을 같은 결과로 푸는지(desktopTest GallogPageParityTest와 같은 기대값). */
class WebGallogParseTest {
    private val today = LocalDate(2026, 12, 13)

    @Test fun webReadsEveryListFixtureLikeTheApp() {
        for (f in GALLOG_PAGE_FIXTURES) assertEquals(f.expected, parseGallogListPage(f.html, f.type, f.guest, today).summary(), f.name)
    }

    @Test fun webReadsEveryHomeFixtureLikeTheApp() {
        for ((html, expected) in GALLOG_HOME_FIXTURES) assertEquals(expected, parseGuestHomePage(html).toString())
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

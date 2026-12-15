package com.dccleaner.app.ui.ranking

import com.dccleaner.app.ranking.RankingPeriod
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class RangeTitleTest {
    private val today = LocalDate(2026, 12, 10) // 목요일

    @Test fun yearTitleSaysThisYearOnlyForTheCurrentYear() {
        val thisYear = RankingPeriod.YEAR.range(today, today)
        assertEquals("2026년 · 올해", rangeTitle(RankingPeriod.YEAR, thisYear, today))
        assertEquals("1월 1일 (목) ~ 12월 10일 (목)", rangeDetail(RankingPeriod.YEAR, thisYear))
        val lastYear = RankingPeriod.YEAR.range(LocalDate(2025, 5, 1), today)
        assertEquals("2025년", rangeTitle(RankingPeriod.YEAR, lastYear, today))
        assertEquals("1월 1일 (수) ~ 12월 31일 (수)", rangeDetail(RankingPeriod.YEAR, lastYear))
    }

    @Test fun chipLabelsAndArrowUnits() {
        assertEquals(listOf("일간", "주간", "월간", "연간"), RankingPeriod.entries.map { it.label })
        assertEquals(listOf("날", "주", "달", "해"), RankingPeriod.entries.map { it.unit })
    }
}

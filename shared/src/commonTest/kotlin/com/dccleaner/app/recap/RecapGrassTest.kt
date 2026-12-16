package com.dccleaner.app.recap

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 1년 잔디: 날짜 → (주, 요일), 수 → 농도 단계. */
class RecapGrassTest {
    private fun d(y: Int, m: Int, day: Int) = LocalDate(y, m, day)
    private fun recapPercentSample(activeDays: Int, to: LocalDate) = buildCalendarRecap(
        (0 until activeDays).associate { d(2026, 1, 1).plus(it, DateTimeUnit.DAY) to RecapDay(1, 0) }, d(2026, 1, 1), to)

    @Test fun activeDaysPercentReaches100OnlyWhenEveryDayIsUsed() {
        val year = recapPercentSample(activeDays = 348, to = d(2026, 12, 15))
        assertEquals(349, recapPeriodDays(year))
        assertEquals(99L, recapActiveDaysPercent(year))
        assertEquals(100L, recapActiveDaysPercent(recapPercentSample(activeDays = 349, to = d(2026, 12, 15))))
        assertEquals(50L, recapActiveDaysPercent(recapPercentSample(activeDays = 5, to = d(2026, 1, 10))))
    }

    @Test fun januaryFirstSitsOnItsWeekdayInTheFirstColumn() {
        // 2026-01-01은 목요일, 2025-01-01은 수요일, 2024-01-01은 월요일.
        assertEquals(0 to 3, grassPosition(d(2026, 1, 1), d(2026, 1, 1)))
        assertEquals(0 to 2, grassPosition(d(2025, 1, 1), d(2025, 1, 1)))
        assertEquals(0 to 0, grassPosition(d(2024, 1, 1), d(2024, 1, 1)))
        // 2026-01-05(월)은 둘째 열 맨 위.
        assertEquals(1 to 0, grassPosition(d(2026, 1, 5), d(2026, 1, 1)))
        assertEquals(0 to 6, grassPosition(d(2026, 1, 4), d(2026, 1, 1)))
    }

    @Test fun thisYearStopsAtTodayInTheMiddleOfTheWeek() {
        // 오늘 2026-12-10(목): 1월 1일~오늘 344칸, 금~일과 그 뒤는 빈 자리. 판은 12월 31일까지 53열.
        val g = recapGrass(mapOf(d(2026, 12, 10) to 3), d(2026, 1, 1), d(2026, 12, 10))
        assertEquals(53, g.weeks)
        assertEquals(344, g.cells.size)
        val last = g.cells.last()
        assertEquals(grassPosition(d(2026, 12, 10), d(2026, 1, 1)), last.week to last.weekday)
        assertEquals(3, last.weekday)
        assertTrue(g.cells.none { it.week > last.week || (it.week == last.week && it.weekday > 3) })
        assertEquals(4, last.level)
    }

    @Test fun lastYearFillsTheWholeYear() {
        // 1월 1~10일에 보는 지난해 리캡: 2025-01-01~12-31 365칸, 12월 31일(수)이 마지막 열.
        val g = recapGrass(emptyMap(), d(2025, 1, 1), d(2025, 12, 31))
        assertEquals(365, g.cells.size)
        assertEquals(53, g.weeks)
        assertEquals(52 to 2, g.cells.last().week to g.cells.last().weekday)
        assertTrue(g.cells.all { it.level == 0 })
    }

    @Test fun leapYearHas366DaysAndCanNeed54Columns() {
        val g2024 = recapGrass(mapOf(d(2024, 2, 29) to 1), d(2024, 1, 1), d(2024, 12, 31))
        assertEquals(366, g2024.cells.size)
        assertEquals(53, g2024.weeks)
        assertEquals(grassPosition(d(2024, 2, 29), d(2024, 1, 1)), g2024.cells.single { it.level > 0 }.let { it.week to it.weekday })
        // 2012: 1월 1일 일요일 + 윤년이라 12월 31일(월)이 54번째 열.
        val g2012 = recapGrass(emptyMap(), d(2012, 1, 1), d(2012, 12, 31))
        assertEquals(366, g2012.cells.size)
        assertEquals(54, g2012.weeks)
        assertEquals(0 to 6, g2012.cells.first().week to g2012.cells.first().weekday)
        assertEquals(53 to 0, g2012.cells.last().week to g2012.cells.last().weekday)
    }

    @Test fun eachDayHasItsOwnCell() {
        val g = recapGrass(emptyMap(), d(2024, 1, 1), d(2024, 12, 31))
        assertEquals(g.cells.size, g.cells.map { it.week to it.weekday }.toSet().size)
    }

    @Test fun levelBoundsAreQuartilesOfActiveDays() {
        // 쓴 날 1~100개: 경계 25·50·75, 경계와 같으면 아래 단계.
        val bounds = grassBounds((1..100).toList() + listOf(0, 0))
        assertEquals(listOf(25, 50, 75), bounds)
        assertEquals(0, grassLevel(0, bounds))
        assertEquals(1, grassLevel(1, bounds))
        assertEquals(1, grassLevel(25, bounds))
        assertEquals(2, grassLevel(26, bounds))
        assertEquals(3, grassLevel(75, bounds))
        assertEquals(4, grassLevel(76, bounds))
        assertEquals(4, grassLevel(10_000, bounds))
    }

    @Test fun oneHugeDayDoesNotFadeTheRest() {
        // 하루 500개가 있어도 나머지 날이 모두 1단계로 깔리지 않는다.
        val counts = List(30) { 3 } + List(30) { 8 } + listOf(500)
        val bounds = grassBounds(counts)
        assertEquals(1, grassLevel(3, bounds))
        assertEquals(2, grassLevel(8, bounds))
        assertEquals(4, grassLevel(500, bounds))
    }

    @Test fun noActiveDaysMeansEveryCellIsEmpty() {
        assertEquals(listOf(0, 0, 0), grassBounds(emptyList()))
    }

    @Test fun theBusiestDayIsAlwaysTheDarkest() {
        // 날마다 같은 수(1개씩)만 썼어도 옅은 칸으로 깔리지 않고 가장 진하게.
        assertEquals(listOf(4, 4, 4), grassBounds(listOf(5)))
        assertEquals(4, grassLevel(5, grassBounds(listOf(5))))
        assertEquals(4, grassLevel(1, grassBounds(List(40) { 1 })))
        val mostlyOnes = grassBounds(List(30) { 1 } + listOf(2))
        assertEquals(1, grassLevel(1, mostlyOnes))
        assertEquals(4, grassLevel(2, mostlyOnes))
    }

    @Test fun quickAndFullRecapsCarryTheDailyCounts() {
        val from = d(2026, 1, 1)
        val to = d(2026, 12, 10)
        val quick = buildCalendarRecap(mapOf(d(2026, 3, 2) to RecapDay(2, 5), d(2026, 3, 3) to RecapDay(0, 0, guestbook = 1)), from, to)
        assertEquals(mapOf(d(2026, 3, 2) to 7), quick.daily)
        val full = buildMyRecap(listOf(RecapEntry(d(2026, 3, 2), "롤"), RecapEntry(d(2025, 12, 31), "롤")),
            listOf(RecapEntry(d(2026, 3, 2), "롤"), RecapEntry(d(2026, 4, 1), "롤")), from, to)
        assertEquals(mapOf(d(2026, 3, 2) to 2, d(2026, 4, 1) to 1), full.daily)
    }
}

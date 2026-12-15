package com.dccleaner.app.recap

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.math.ceil

/** 잔디 한 칸: [week]번째 주(0부터, 가로) · [weekday](0=월 … 6=일, 세로) · 농도 [level](0=안 쓴 날, 1~4). */
data class GrassCell(val week: Int, val weekday: Int, val level: Int)

/**
 * 1년 잔디 달력. 판은 늘 그해 1월 1일이 든 주부터 12월 31일이 든 주까지([weeks]열)이고,
 * [cells]는 리캡 기간 안의 날만 담는다(오늘 뒤는 빈 자리).
 */
class RecapGrass(val weeks: Int, val cells: List<GrassCell>)

/** [date]가 [yearStart](1월 1일) 판에서 놓이는 (주, 요일). 주는 월요일에 시작한다(요일 카드와 같은 월~일). */
fun grassPosition(date: LocalDate, yearStart: LocalDate): Pair<Int, Int> {
    val firstMonday = yearStart.minus(yearStart.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)
    return firstMonday.daysUntil(date) / 7 to date.dayOfWeek.isoDayNumber - 1
}

/**
 * 농도 단계 경계 3개: 글·댓글을 쓴 날의 수를 줄 세운 1/4·2/4·3/4 자리 값(GitHub 잔디처럼).
 * 하루만 크게 튄 날이 있어도 나머지가 모두 옅어지지 않는다. 가장 많이 쓴 날은 늘 가장 진하게(경계를 최댓값 아래로):
 * 날마다 1개씩만 쓴 사람의 잔디가 모두 옅은 칸이 되지 않게.
 */
fun grassBounds(counts: Collection<Int>): List<Int> {
    val sorted = counts.filter { it > 0 }.sorted()
    if (sorted.isEmpty()) return listOf(0, 0, 0)
    return (1..3).map { k -> sorted[(ceil(k * sorted.size / 4.0).toInt() - 1).coerceAtLeast(0)].coerceAtMost(sorted.last() - 1) }
}

/** 0이면 0, 아니면 경계를 넘은 수 + 1(1~4). 경계 값과 같으면 아래 단계. */
fun grassLevel(count: Int, bounds: List<Int>): Int = if (count <= 0) 0 else 1 + bounds.count { count > it }

/** [daily](날짜별 글·댓글 수)로 [from]~[to] 잔디를 만든다. 판은 [from]의 해 1년. */
fun recapGrass(daily: Map<LocalDate, Int>, from: LocalDate, to: LocalDate): RecapGrass {
    val start = LocalDate(from.year, 1, 1)
    val end = LocalDate(from.year, 12, 31)
    val first = maxOf(from, start)
    val last = minOf(to, end)
    val bounds = grassBounds(daily.filterKeys { it >= first && it <= last }.values)
    val cells = generateSequence(first) { it.plus(1, DateTimeUnit.DAY) }.takeWhile { it <= last }.map { day ->
        val (week, weekday) = grassPosition(day, start)
        GrassCell(week, weekday, grassLevel(daily[day] ?: 0, bounds))
    }.toList()
    return RecapGrass(grassPosition(end, start).first + 1, cells)
}

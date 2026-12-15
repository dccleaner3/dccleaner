package com.dccleaner.app.ranking

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.asTimeZone
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

// 갤창랭킹 날짜 계산(앱·아이폰 사파리 공용). 예전 java.time 이름 그대로 두어 옮긴 코드·테스트가 같은 뜻으로 읽힌다.

/** 디시 시각은 한국 시간(UTC+9, 서머타임 없음). 사파리(Wasm)엔 시간대 표가 없어 고정 오프셋으로 둔다. */
private val KST_ZONE = UtcOffset(hours = 9).asTimeZone()

internal fun kstNow(): LocalDateTime = Clock.System.now().toLocalDateTime(KST_ZONE)
internal fun kstToday(): LocalDate = kstNow().date

internal fun LocalDate.plusDays(n: Long): LocalDate = plus(n, DateTimeUnit.DAY)
internal fun LocalDate.minusDays(n: Long): LocalDate = minus(n, DateTimeUnit.DAY)
internal fun LocalDate.plusWeeks(n: Long): LocalDate = plus(n * 7, DateTimeUnit.DAY)
internal fun LocalDate.minusWeeks(n: Long): LocalDate = minus(n * 7, DateTimeUnit.DAY)
internal fun LocalDate.plusMonths(n: Long): LocalDate = plus(n, DateTimeUnit.MONTH)
internal fun LocalDate.minusMonths(n: Long): LocalDate = minus(n, DateTimeUnit.MONTH)
internal fun LocalDate.plusYears(n: Long): LocalDate = plus(n, DateTimeUnit.YEAR)
internal fun LocalDate.minusYears(n: Long): LocalDate = minus(n, DateTimeUnit.YEAR)
internal fun LocalDate.withDayOfMonth(day: Int): LocalDate = LocalDate(year, month, day)
internal fun LocalDate.withDayOfYear1(): LocalDate = LocalDate(year, 1, 1)
/** 이 날이 든 주의 월요일(java.time `with(DayOfWeek.MONDAY)`와 같다). */
internal fun LocalDate.mondayOfWeek(): LocalDate = minusDays((dayOfWeek.isoDayNumber - 1).toLong())
internal fun LocalDate.isBefore(other: LocalDate) = this < other
internal fun LocalDate.isAfter(other: LocalDate) = this > other
internal fun LocalDate.atStartOfDay(): LocalDateTime = LocalDateTime(this, LocalTime(0, 0))
internal fun LocalDate.toEpochDay(): Long = toEpochDays()
internal val LocalDate.monthValue: Int get() = month.number
internal val LocalDate.dayOfMonth: Int get() = day
internal fun LocalDate.lengthOfMonth(): Int = withDayOfMonth(1).plusMonths(1).minusDays(1).day

internal fun LocalDateTime.isBefore(other: LocalDateTime) = this < other
internal fun LocalDateTime.isAfter(other: LocalDateTime) = this > other
internal fun LocalDateTime.toLocalDate(): LocalDate = date
internal fun LocalDateTime.plusDays(n: Long): LocalDateTime = LocalDateTime(date.plusDays(n), time)
internal fun LocalDateTime.minusYears(n: Long): LocalDateTime = LocalDateTime(date.minusYears(n), time)
/** UTC로 본 초(java.time `toEpochSecond(ZoneOffset.UTC)`). 같은 시간대끼리 앞뒤를 비교하는 데만 쓴다. */
internal fun LocalDateTime.utcSeconds(): Long = toInstant(UtcOffset.ZERO).epochSeconds
/** 두 시각 사이 분(초를 다 센 뒤 60으로 나눈다, java.time Duration.between(...).seconds / 60.0과 같다). */
internal fun minutesBetween(older: LocalDateTime, newer: LocalDateTime) = (newer.utcSeconds() - older.utcSeconds()) / 60.0

/** "월"·"화"… (java.time TextStyle.SHORT, Locale.KOREAN과 같다). */
internal val DayOfWeek.koreanShort: String get() = "월화수목금토일"[isoDayNumber - 1].toString()

/** "yyyy-MM-dd HH:mm:ss"(디시 목록의 시각). 못 읽으면 null. */
internal fun parseDcDateTime(text: String): LocalDateTime? =
    if (!DC_DATE_TIME.matches(text)) null else runCatching { LocalDateTime.parse(text.replace(' ', 'T')) }.getOrNull()

private val DC_DATE_TIME = Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""")

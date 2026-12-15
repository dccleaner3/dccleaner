package com.dccleaner.app.ranking

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

// 테스트에서 예전 java.time 이름으로 날짜를 만든다(집계는 kotlinx.datetime으로 옮겼다).
internal fun LocalDate.atTime(h: Int, m: Int): LocalDateTime = LocalDateTime(this, LocalTime(h, m))
internal fun LocalDateTime.plusSeconds(n: Long): LocalDateTime =
    kotlin.time.Instant.fromEpochSeconds(utcSeconds() + n).toLocalDateTime(TimeZone.UTC)
internal fun LocalDateTime.minusSeconds(n: Long): LocalDateTime = plusSeconds(-n)
internal fun LocalDateTime.plusMinutes(n: Long): LocalDateTime = plusSeconds(n * 60)
internal fun LocalDateTime.minusMinutes(n: Long): LocalDateTime = plusSeconds(-n * 60)
internal fun LocalDateTime.plusHours(n: Long): LocalDateTime = plusSeconds(n * 3600)
internal fun LocalDateTime.minusDays(n: Long): LocalDateTime = LocalDateTime(date.minusDays(n), time)
internal fun LocalDateTime.withSecond(s: Int): LocalDateTime = LocalDateTime(date, LocalTime(hour, minute, s))
internal fun LocalDateTime.toLocalTime(): LocalTime = time

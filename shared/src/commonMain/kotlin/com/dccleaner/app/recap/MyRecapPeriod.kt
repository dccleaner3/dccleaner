package com.dccleaner.app.recap

import kotlinx.datetime.LocalDate
import kotlinx.datetime.number

/** 더보기에 리캡이 보이는 날: 해마다 12월 1일~1월 10일(사용자 2026-12-08, 기기 날짜, 원격으로 바꾸지 않음). */
fun recapOpen(today: LocalDate): Boolean = today.month.number == 12 || (today.month.number == 1 && today.day <= 10)

/** 리캡이 다루는 기간. 1월 1~10일엔 지난해 1월 1일~12월 31일, 그 밖엔 올해 1월 1일~오늘. */
fun recapRange(today: LocalDate): Pair<LocalDate, LocalDate> =
    if (today.month.number == 1 && today.day <= 10) LocalDate(today.year - 1, 1, 1) to LocalDate(today.year - 1, 12, 31)
    else LocalDate(today.year, 1, 1) to today

/** 진행 막대에서 글 목록의 몫: 글·댓글 쪽 수 비율. 모르면 반반. */
fun recapPostWeight(posts: Int, comments: Int): Float {
    if (posts + comments <= 0) return 0.5f
    val p = posts / 20 + 1f
    val c = comments / 20 + 1f
    return (p / (p + c)).coerceIn(0.05f, 0.95f)
}

/**
 * 달력으로 만든 빠른 리캡을 먼저 보여 줄지(그 뒤 목록 읽기는 늘 자동으로 이어진다). 달력을 못 받았거나 모두 0이면
 * 보여 줄 것이 없어 처음부터 목록을 읽는 화면으로 간다.
 */
fun recapShowsQuick(quick: MyRecap?): Boolean = quick != null && quick.total > 0

package com.dccleaner.app.util

import kotlin.test.Test
import kotlin.test.assertEquals

class DurationFormatterTest {
    @Test fun longTimesDropSmallUnits() {
        assertEquals("4분 11초", formatDuration(251))
        assertEquals("0분 0초", formatDuration(-5))
        // 1시간이 넘으면 초를 뺀다.
        assertEquals("16시간 2분", formatDuration(57_720))
        assertEquals("2시간", formatDuration(7_230))
        // 하루가 넘으면 날만(반올림).
        assertEquals("1일", formatDuration(86_400))
        assertEquals("668일", formatDuration(57_720_000))
    }
}

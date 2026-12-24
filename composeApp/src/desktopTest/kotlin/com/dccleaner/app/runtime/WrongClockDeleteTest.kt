package com.dccleaner.app.runtime

import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.network.FakeGallog
import com.dccleaner.app.network.clockOffsetMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.toKotlinLocalDate
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/** 작성일 조건의 "오늘"은 기기 시계가 틀려도 디시 응답의 Date로 맞춘다. 기기 시계는 그대로 두고 디시 쪽 시각을 옮겨 본다. */
class WrongClockDeleteTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private fun httpDate(at: Instant) = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).withZone(ZoneOffset.UTC).format(at)

    /** 실제 나이가 [ages]인 글을 두고 지운 뒤, 지워진 글의 나이를 돌려준다. [deviceAhead]는 기기 시계가 빠른 만큼(늦으면 음수). */
    private fun deletedAges(deviceAhead: Duration, ages: List<Int>, days: Int, recentOnly: Boolean, header: ((Instant) -> String)? = ::httpDate): Set<Int> = runBlocking {
        fun realNow() = Instant.now().minus(deviceAhead)
        val today = LocalDate.ofInstant(realNow(), seoul)
        val gallog = FakeGallog("tester").apply {
            for (age in ages.sortedDescending()) add("posting", "22", "프로그래밍", "programming", 1, date = today.minusDays(age.toLong()).toKotlinLocalDate(), text = "$age")
        }
        val dc = FakeDc { gallog.route(it) ?: FakeDc.Reply(404, "") }
        header?.let { h -> dc.dateHeader = { h(realNow()) } }
        val cleaner = Cleaner().also { FakeDc.attach(it, dc, "tester") }
        val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate).also { it.setCleaner(cleaner) }
        try {
            controller.startDeletion(listOf("22"), "posting", mapOf("22" to "갤러리22"), recordGuestbookLog = false,
                dateFilterEnabled = true, minPostAgeDaysToDelete = days, dateRecentOnly = recentOnly)
            withTimeout(20_000) { delay(30); while (controller.isDeleting.value) delay(5) }
            ages.toSet() - gallog.live("posting").map { it.text.toInt() }.toSet()
        } finally {
            controller.close(); FakeDc.close(dc)
        }
    }

    private val ages = listOf(3, 6, 7, 16, 20, 29, 30, 40)
    private val older = setOf(30, 40)
    private val recent = setOf(3, 6)

    @Test fun fastClockDoesNotDeletePostsThatAreNotOldEnough() {
        assertEquals(older, deletedAges(Duration.ofDays(10), ages, 30, recentOnly = false))
        assertEquals(recent, deletedAges(Duration.ofDays(10), ages, 7, recentOnly = true))
    }

    @Test fun slowClockDoesNotDeleteOlderPostsAsRecent() {
        assertEquals(recent, deletedAges(Duration.ofDays(-10), ages, 7, recentOnly = true))
        assertEquals(older, deletedAges(Duration.ofDays(-10), ages, 30, recentOnly = false))
    }

    /** 요청 도중 기기 시계가 고쳐지면, 고쳐진 시계에 고치기 전의 차이를 남기지 않는다. */
    @Test fun clockCorrectedDuringTheRequestLeavesNoOffset() {
        val now = 1_800_000_000_000L
        val days = 3 * 86_400_000L
        assertEquals(0L, clockOffsetMillis(server = now, sent = now + days, received = now + 200))
        assertEquals(0L, clockOffsetMillis(server = now, sent = now - days, received = now + 200))
        // 몇 ms 뒤로 맞춰진 것은 고쳐진 게 아니다: 틀린 시계의 차이는 그대로 잰다.
        assertEquals(-days, clockOffsetMillis(server = now, sent = now + days, received = now + days - 5))
    }

    @Test fun rightClockAndMissingOrBrokenHeaderKeepTheDeviceDate() {
        for (header in listOf<((Instant) -> String)?>(::httpDate, null, { "yesterday" })) {
            assertEquals(older, deletedAges(Duration.ZERO, ages, 30, recentOnly = false, header))
            assertEquals(recent, deletedAges(Duration.ZERO, ages, 7, recentOnly = true, header))
        }
        // 머리가 없으면 틀린 시계도 전과 같다(실제 20일 된 글이 기기 시계로는 30일).
        assertEquals(setOf(20, 29, 30, 40), deletedAges(Duration.ofDays(10), ages, 30, recentOnly = false, header = null))
    }
}

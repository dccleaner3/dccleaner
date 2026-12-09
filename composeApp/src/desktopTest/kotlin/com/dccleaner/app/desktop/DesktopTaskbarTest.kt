package com.dccleaner.app.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopTaskbarTest {
    @Test
    fun deletingShowsPercentOrIndeterminate() {
        assertEquals(TaskbarStatus(TaskbarMode.NORMAL, 42), taskbarStatus(true, 0.425f, 10, false, null))
        assertEquals(TaskbarStatus(TaskbarMode.INDETERMINATE), taskbarStatus(true, 0f, 0, false, null))
        assertEquals(TaskbarStatus(TaskbarMode.NORMAL, 100), taskbarStatus(true, 1.3f, 1, false, null))
    }

    @Test
    fun captchaKeepsPercentAndBeatsFast() {
        assertEquals(TaskbarStatus(TaskbarMode.CAPTCHA, 50), taskbarStatus(true, 0.5f, 4, true, 0.9f))
        assertEquals(TaskbarStatus(TaskbarMode.CAPTCHA, 0), taskbarStatus(true, 0f, 0, true, null))
    }

    @Test
    fun fastJobOnlyWhenNotDeletingAndOffOtherwise() {
        assertEquals(TaskbarStatus(TaskbarMode.NORMAL, 30), taskbarStatus(false, 0.8f, 5, false, 0.3f))
        assertEquals(TaskbarStatus(TaskbarMode.OFF), taskbarStatus(false, 0.8f, 5, false, null))
        // 멈춘 뒤 남은 캡챠 값은 무시.
        assertEquals(TaskbarStatus(TaskbarMode.OFF), taskbarStatus(false, 0.8f, 5, true, null))
    }

    @Test
    fun attentionOncePerCaptchaAndOnlyWhenNotLooking() {
        assertTrue(needsAttention(captchaWaiting = true, foreground = false, episode = 7, alertedEpisode = 0))
        assertFalse(needsAttention(captchaWaiting = true, foreground = true, episode = 7, alertedEpisode = 0))
        assertFalse(needsAttention(captchaWaiting = true, foreground = false, episode = 7, alertedEpisode = 7))
        assertFalse(needsAttention(captchaWaiting = false, foreground = false, episode = 8, alertedEpisode = 7))
    }

    @Test
    fun tooltipShowsProgressOrCaptchaOrIdle() {
        val counts = com.dccleaner.app.model.DeleteItemCounts(deleted = 3000, skipped = 210)
        val line = com.dccleaner.app.ui.screen.sharedDeleteProgressLine(counts, mapOf("posting" to 12400), "posting", 1, 3)
        assertEquals("디시클리너 · 삭제 중 약 3,210 / 12,400개", trayTooltip(true, false, line))
        assertEquals("디시클리너 · 삭제 중 1 / 3 갤러리 완료", trayTooltip(true, false,
            com.dccleaner.app.ui.screen.sharedDeleteProgressLine(counts, emptyMap(), "posting", 1, 3)))
        assertEquals("디시클리너 · 갤러리 목록을 모으는 중", trayTooltip(true, false,
            com.dccleaner.app.ui.screen.sharedDeleteProgressLine(counts, emptyMap(), "posting", 0, 0)))
        assertEquals("디시클리너 · 캡챠를 풀면 이어서 지워요", trayTooltip(true, true, line))
        assertEquals("디시클리너", trayTooltip(false, true, line))
    }
}

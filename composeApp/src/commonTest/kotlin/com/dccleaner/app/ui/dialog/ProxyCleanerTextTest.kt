package com.dccleaner.app.ui.dialog

import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.dccleaner.app.ui.proxy.ULTRA_COLORS
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProxyCleanerTextTest {
    @Test fun ultraGradientKeepsWhiteTextReadable() {
        ULTRA_COLORS.zipWithNext().forEach { (start, end) ->
            for (step in 0..20) {
                val background = lerp(start, end, step / 20f)
                assertTrue(1.05f / (background.luminance() + 0.05f) >= 4.5f)
            }
        }
    }

    @Test fun captchaIntervalsStayAsDecided() {
        // 표시용 5분은 운영자가 정한 값(2026-11-24). 삭제 엔진의 캡챠 간격(200개)은 그대로.
        assertEquals(5, CAPTCHA_INTERVAL_MINUTES)
        assertEquals(200, CAPTCHA_DELETE_INTERVAL)
    }

    @Test fun fastEstimateRoundsUp() {
        // 41,402개 ÷ 시간당 9,000개 = 4.6시간: 내림·반올림하면 4시간 30분이라 실제보다 짧다.
        assertEquals("4시간 40분", formatProxyDuration(16_561))
        assertEquals("4시간 30분", formatProxyDuration(16_200))
        // 1만 개(시간당 9,000개) = 4,000초 → 10분 단위로 올려 1시간 10분(30분 단위면 1시간 30분이었다).
        assertEquals("1시간 10분", formatProxyDuration(4_000))
        assertEquals("23시간 50분", formatProxyDuration(85_799))
        assertEquals("17분", formatProxyDuration(16 * 60 + 1))
        assertEquals("1시간", formatProxyDuration(3_599))
        assertEquals("약 1.1일", formatProxyDuration(86_401))
        assertEquals("0분", formatProxyDuration(0))
    }

    @Test
    fun showsGeneralComparisonOnlyWhenItLooksSlower() {
        // 14개: 초고속은 "1분"으로 올려 보이고 일반은 28초("1분 미만")라 비교하면 초고속이 느려 보인다.
        assertFalse(generalShownSlower(proxySeconds = 6, generalSeconds = 28))
        // 일반이 70초여도 보이는 값은 둘 다 "1분"이다.
        assertFalse(generalShownSlower(proxySeconds = 50, generalSeconds = 70))
        // 1시간 10분(올림) vs 1시간 10분(반올림): 같아 보이면 숨긴다.
        assertFalse(generalShownSlower(proxySeconds = 3_601, generalSeconds = 4_250))
        assertTrue(generalShownSlower(proxySeconds = 4_000, generalSeconds = 20_000))
        assertTrue(generalShownSlower(proxySeconds = 50, generalSeconds = 200))
    }

    @Test
    fun derivesHourlySpeedFromPricingRate() {
        assertEquals(6_336, hourlyDeletionCount(1.76))
        assertEquals(3_600, hourlyDeletionCount(1.0))
    }

    @Test
    fun roundsDisplayedTimesWithoutSeconds() {
        assertEquals("1일 6시간", formatApproximateDuration(29L * 3_600 + 56 * 60 + 26))
        assertEquals("1일", formatApproximateDuration(24L * 3_600))
        assertEquals("2일", formatApproximateDuration(48L * 3_600))
        assertEquals("2일 7시간 30분", formatApproximateDuration(55L * 3_600 + 30 * 60))
        assertEquals("1일 5시간", formatApproximateDuration(29L * 3_600))
        assertEquals("8시간 30분", formatApproximateDuration(8L * 3_600 + 30 * 60 + 26))
        assertEquals("21시간 30분", formatApproximateDuration(21L * 3_600 + 26 * 60))
        assertEquals("1분 미만", formatApproximateDuration(30))
    }

    @Test
    fun applicationMessageOmitsDeletionDetails() {
        assertEquals(
            """잔고 충전하기
총 삭제 대상: 2400개
총 견적 금액: 1700원
결제 방식: 오픈채팅 송금하기""",
            buildProxyCleanerApplicationMessage(
                totalCount = 2400,
                finalPrice = 1700
            )
        )
    }

}

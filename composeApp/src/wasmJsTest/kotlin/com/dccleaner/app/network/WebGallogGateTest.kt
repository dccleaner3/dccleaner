package com.dccleaner.app.network

import kotlin.test.Test
import kotlin.test.assertEquals

class WebGallogGateTest {
    @Test fun reservesTheNextStartAfterTheGapAcrossTabs() {
        assertEquals(10_000.0, reserveStart(null, 10_000.0, 1_300))
        assertEquals(10_800.0, reserveStart(9_500.0, 10_000.0, 1_300))
        assertEquals(10_000.0, reserveStart(5_000.0, 10_000.0, 1_300))
    }

    @Test fun twoTabsReservingAtOnceGetSpacedStarts() {
        val first = reserveStart(9_500.0, 10_000.0, 1_300)
        assertEquals(first + 1_300, reserveStart(first, 10_000.0, 1_300))
    }

    @Test fun threeTabsQueueOneGapApart() {
        val a = reserveStart(null, 10_000.0, 1_300)
        val b = reserveStart(a, 10_000.0, 1_300)
        val c = reserveStart(b, 10_000.0, 1_300)
        assertEquals(listOf(10_000.0, 11_300.0, 12_600.0), listOf(a, b, c))
    }

    @Test fun clockGoingBackDoesNotStallForLong() {
        assertEquals(12_000.0, reserveStart(99_999_999.0, 10_000.0, 2_000))
    }

    @Test fun lateWakeRetakesOnlyWhenAnotherTabReservedAfter() {
        // 0.2초 넘게 늦었고 뒤 탭의 시작이 1.3초 안이면 다시 잡는다(앞이든 뒤든).
        assertEquals(true, retakeSlot(10_000.0, 10_500.0, 11_300.0, 1_300))
        assertEquals(true, retakeSlot(10_000.0, 12_000.0, 11_300.0, 1_300))
        // 뒤 탭이 이미 1.3초 넘게 지났거나 아직 1.3초 넘게 남았으면 그대로 보낸다(자리를 버리지 않게).
        assertEquals(false, retakeSlot(10_000.0, 13_000.0, 11_300.0, 1_300))
        assertEquals(false, retakeSlot(10_000.0, 10_500.0, 12_000.0, 1_300))
        // 늦었어도 뒤에 잡은 탭이 없으면 그대로.
        assertEquals(false, retakeSlot(10_000.0, 10_500.0, 10_000.0, 1_300))
        // 0.2초 안이면 그대로.
        assertEquals(false, retakeSlot(10_000.0, 10_150.0, 11_300.0, 1_300))
    }

    @Test fun loggedInRootTellsMyGallog() {
        // 실제 응답(2026-12-14): 200 + location.replace 한 줄, 주소는 / 그대로.
        assertEquals("example123", loggedInUidFrom("https://gallog.dcinside.com/",
            "<script type=\"text/javascript\">location.replace(\"https://gallog.dcinside.com/example123\");</script>"))
        assertEquals("abc_1", loggedInUidFrom("https://gallog.dcinside.com/ABC_1", ""))
        assertEquals("abc", loggedInUidFrom("https://gallog.dcinside.com/", "<img src=\"/gallog_upimg.php?mode=profile&amp;gid=ABC\">"))
        // 로그인 안 했을 때(알림 뒤 로그인 화면으로)는 모른다.
        assertEquals(null, loggedInUidFrom("https://gallog.dcinside.com/",
            "<script>alert('로그인을 해야 이용 가능합니다.');location.replace(\"https://sign.dcinside.com/login\");</script>"))
    }
}

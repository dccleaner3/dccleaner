package com.dccleaner.app.ui.screen

import com.dccleaner.app.ui.card.guestbookCopyIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GuestbookKeepIdsTest {
    private val sent = listOf("a", "b", "c", "d", "e")

    @Test
    fun keepsFailedPeopleOnlyAfterAnAutomaticStop() {
        // 연달아 실패해 멈춤: 실패한 b·c와 아직 안 보낸 d·e를 보낸 순서대로 남긴다.
        assertEquals(listOf("b", "c", "d", "e"), guestbookKeepIds(sent, done = 3, total = 5, failedIds = listOf("b", "c"), autoStopped = true))
        // 직접 그만둠: 안 보낸 사람만(실패한 사람은 "실패한 N명 다시 보내기"로).
        assertEquals(listOf("d", "e"), guestbookKeepIds(sent, done = 3, total = 5, failedIds = listOf("b", "c"), autoStopped = false))
    }

    @Test
    fun forgottenListHidesTheButton() {
        assertNull(guestbookKeepIds(emptyList(), done = 3, total = 5, failedIds = emptyList(), autoStopped = true))
    }

    @Test
    fun copiedListMatchesTheKeepListOnlyAfterAnAutomaticStop() {
        val failed = listOf("b", "c")
        val keep = guestbookKeepIds(sent, done = 3, total = 5, failedIds = failed, autoStopped = true)
        // 연달아 실패해 멈춤: "못 보낸 N명 받는 사람에 넣기"와 같은 명단.
        assertEquals(listOf("b", "c", "d", "e"), guestbookCopyIds(failed, keep, autoStopped = true))
        // 명단을 잊었으면 아는 만큼(실패한 사람).
        assertEquals(failed, guestbookCopyIds(failed, null, autoStopped = true))
        // 직접 그만뒀으면 지금처럼 실패한 사람만.
        assertEquals(failed, guestbookCopyIds(failed, listOf("d", "e"), autoStopped = false))
    }
}

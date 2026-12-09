package com.dccleaner.app.ui.proxy

import com.dccleaner.app.ui.dialog.keepWords
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ChargeReminderTest {
    private val closed = 1_000_000L
    private val later = closed + CHARGE_REMINDER_DELAY_MILLIS

    private fun remind(
        stage: ChargeStage = ChargeStage.SEND_REQUEST, now: Long = later, expiresAt: Long? = later + 1,
        status: String? = "pending", seen: Boolean = false, reminded: Boolean = false, viewing: Boolean = false,
        canNotify: Boolean = true
    ) = shouldRemindCharge(stage, closed, now, expiresAt, status, seen, reminded, viewing, canNotify)

    @Test
    fun remindsOnceAfterClosingBeforeTheRequestWasSeen() {
        assertTrue(remind())
        assertTrue(remind(expiresAt = null))
        assertFalse(remind(now = later - 1), "15분이 안 됐다")
        assertFalse(remind(reminded = true), "같은 신청에 이미 보냈다")
        assertFalse(remind(viewing = true), "충전 화면을 보고 있다")
        assertFalse(remind(canNotify = false), "알림이 꺼져 있어 보이지 않는다")
    }

    @Test
    fun skipsWhenTheRequestMovedOnOrEnded() {
        assertFalse(remind(stage = ChargeStage.TRANSFER), "신청서가 확인된 뒤에 닫았다")
        assertFalse(remind(stage = ChargeStage.CHARGED))
        assertFalse(remind(seen = true), "닫은 뒤 신청서가 확인됐다")
        assertFalse(remind(status = "credited"))
        assertFalse(remind(status = null), "신청을 읽지 못했다")
        assertFalse(remind(expiresAt = later), "신청이 만료됐다")
    }

    @Test
    fun timeLeftUsesHoursThenMinutes() {
        assertEquals("24시간 남음", chargeTimeLeftText(24 * 3_600_000L - 1))
        assertEquals("1시간 남음", chargeTimeLeftText(3_600_000L))
        assertEquals("1시간 남음", chargeTimeLeftText(3_600_000L - 1))
        assertEquals("1분 남음", chargeTimeLeftText(1))
        assertEquals("3시간 12분 남음", chargeTimeLeftText((3 * 60 + 11) * 60_000L + 1))
        assertEquals("59분 남음", chargeTimeLeftText(59 * 60_000L))
        assertEquals("신청 시간이 지났어요", chargeTimeLeftText(0))
    }

    @Test
    fun transferNoteShowsTheRealTimeLeftAndKeepsTheNoChargeLine() {
        // 남은 시간은 한 덩어리(가운데 빈칸도 줄바꿈 안 되는 칸), "송금 전엔 돈이 안 나가요"는 늘 남는다.
        assertEquals("3시간\u00A012분\u00A0남음\u00A0· $CHARGE_REASSURANCE".keepWords(),
            transferDeadlineNote((3 * 60 + 11) * 60_000L + 1))
        assertEquals(CHARGE_REASSURANCE.keepWords(), transferDeadlineNote(null))
        // 줄은 가운뎃점 뒤 한 곳에서만 바뀐다.
        assertEquals(1, transferDeadlineNote(23 * 3_600_000L).count { it == ' ' })
    }
}

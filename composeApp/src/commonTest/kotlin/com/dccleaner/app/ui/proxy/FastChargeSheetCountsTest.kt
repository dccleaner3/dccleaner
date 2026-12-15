package com.dccleaner.app.ui.proxy

import com.dccleaner.app.model.CreditPurchase
import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.model.ProxyCleanerPricingTier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FastChargeSheetCountsTest {
    @Test fun editedFieldsWinOverTheDefaultAndBlanksCountAsZero() {
        val defaults = 4_812 to 36_590
        // 고치기 전에는 기본값(계정 전체 − 잔고)을 따라간다.
        assertEquals(defaults, sheetCounts(null, defaults))
        // 고치면 기본값이 바뀌어도 그 값으로 신청한다.
        assertEquals(100 to 2_000, sheetCounts("100" to "2000", defaults))
        // 빈 칸·숫자 아닌 값은 0개(버튼이 꺼진다), 넘치는 수도 0.
        assertEquals(0 to 500, sheetCounts("" to "500", defaults))
        assertEquals(0 to 0, sheetCounts("abc" to "99999999999", defaults))
    }

    @Test fun balanceCoveringTheWholeAccountOffersStartInsteadOfCharge() {
        val none = 0 to 0
        // 잔고로 계정 전체를 지울 수 있고 개수를 안 넣었으면 "삭제 시작하기", 칸은 접어 둔다.
        assertEquals(FastSheetPrimary.START_DELETE, fastSheetPrimary(12_345, none, count = 0, canStart = true))
        assertFalse(fastSheetStartsEditing(false, 12_345, none, canStart = true))
        // 펼쳐 개수를 넣으면 충전.
        assertEquals(FastSheetPrimary.CHARGE, fastSheetPrimary(12_345, none, count = 3_000, canStart = true))
        // 삭제가 도는 중이면 시작 버튼 없이 지금처럼(칸 펼침, 0개면 꺼진 충전 버튼).
        assertEquals(FastSheetPrimary.CHARGE, fastSheetPrimary(12_345, none, count = 0, canStart = false))
        assertTrue(fastSheetStartsEditing(false, 12_345, none, canStart = false))
        // 잔고가 없거나(계정 수를 모름) 아직 지울 것이 남았으면 시작 버튼이 아니다.
        assertEquals(FastSheetPrimary.CHARGE, fastSheetPrimary(0, none, count = 0, canStart = true))
        assertTrue(fastSheetStartsEditing(false, 0, none, canStart = true))
        assertEquals(FastSheetPrimary.CHARGE, fastSheetPrimary(5_000, 100 to 200, count = 0, canStart = true))
        assertFalse(fastSheetStartsEditing(false, 5_000, 100 to 200, canStart = true))
        // 충전 탭에서 개수 칸을 펼쳐 달라고 열면 그대로 펼친다.
        assertTrue(fastSheetStartsEditing(true, 12_345, none, canStart = true))
    }

    // 계정 글·댓글 수를 모르면(0으로 들어온다) 잔고가 있어도 "계정 전체를 지울 수 있어요"·"삭제 시작하기"가 아니다. 칸을 펼쳐 개수를 받는다.
    @Test fun unknownAccountCountsAreNotCoveredByTheBalance() {
        val none = 0 to 0
        assertTrue(balanceCoversAccount(12_345, none))
        assertFalse(balanceCoversAccount(12_345, none, countsKnown = false))
        assertEquals(FastSheetPrimary.CHARGE, fastSheetPrimary(12_345, none, count = 0, canStart = true, countsKnown = false))
        assertTrue(fastSheetStartsEditing(false, 12_345, none, canStart = true, countsKnown = false))
        // 진행 중인 신청 개수도 그대로 칸에 넣는다(다 지울 수 있다고 보고 버리지 않는다).
        assertEquals("0" to "5000", pendingSheetEdit(5_000, none, balance = 12_345, countsKnown = false))
        assertNull(pendingSheetEdit(5_000, none, balance = 12_345))
    }

    // 신청 창 카카오톡 버튼: 메시지 단계는 신청 메시지, 송금 단계는 "금액 복사"와 같은 송금 금액(넣어 둔 금액을 메시지로 덮지 않게).
    @Test fun kakaoButtonCopiesTheMessageThenTheTransferAmount() {
        assertEquals("메시지", chargeKakaoClip(ChargeStage.SEND_REQUEST, 4_500) { "메시지" })
        assertEquals("4500", chargeKakaoClip(ChargeStage.TRANSFER, 4_500) { "메시지" })
        assertEquals(chargeTransferAmountClip(4_500), chargeKakaoClip(ChargeStage.TRANSFER, 4_500) { error("송금 단계에선 메시지를 만들지 않는다") })
    }

    @Test fun pendingRequestCountIsPrefilledSoTheSameCountReusesIt() {
        val defaults = 4_812 to 36_590
        // 신청이 없으면 기본값 그대로.
        assertNull(pendingSheetEdit(null, defaults, balance = 0))
        // 기본값과 같은 개수면 칸을 고친 것으로 보지 않는다(기본값 설명·개수 그대로).
        assertNull(pendingSheetEdit(41_402, defaults, balance = 0))
        // 다른 개수면 합이 신청 개수가 되게 넣는다(금액은 합으로만 정해진다).
        val edit = pendingSheetEdit(5_000, defaults, balance = 0)!!
        assertEquals(4_812 to 188, sheetCounts(edit, defaults))
        assertEquals(1_000 to 0, sheetCounts(pendingSheetEdit(1_000, defaults, balance = 0), defaults))
        // 계정 수를 모르면(0·0) 게시글 칸은 0, 나머지는 댓글 칸에.
        assertEquals(0 to 3_000, sheetCounts(pendingSheetEdit(3_000, 0 to 0, balance = 0), 0 to 0))
        // 잔고로 계정 전체를 지울 수 있으면 "삭제 시작하기"가 먼저라 넣지 않는다.
        assertNull(pendingSheetEdit(3_000, 0 to 0, balance = 12_345))
        // 계정 전체보다 많은 신청도 그대로 넣는다(시트 칸은 계정 수로 자르지 않고, 더 많이 넣어도 그 개수로 신청한다).
        assertEquals(4_812 to 45_188, sheetCounts(pendingSheetEdit(50_000, defaults, balance = 0), defaults))
    }

    @Test fun onlyARequestThatWouldReallyBeReusedIsPrefilled() {
        val hour = 60 * 60_000L
        val now = 1_000_000_000L
        // 1개 0.3원, 최소 3,000원: 1만 개 = 3,000원.
        val pricing = ProxyCleanerPricing(0.3, 3_000, 3.0, listOf(ProxyCleanerPricingTier(1, null, 1.0)), "")
        fun request(expiresIn: Long?, won: Int = 3_000) =
            CreditPurchase("p", 10_000, 10_000L, won, "v", expiresAtMillis = expiresIn?.let { now + it })
        // 만료까지 1시간 넘게 남았고 지금 가격과 같은 금액이면 다시 쓴다.
        assertEquals("p", reusablePendingPurchase(request(2 * hour), pricing, now)?.id)
        assertEquals("p", reusablePendingPurchase(request(hour), pricing, now)?.id)
        assertEquals("p", reusablePendingPurchase(request(null), pricing, now)?.id)
        // 만료가 1시간 안이거나 가격이 바뀌었으면 같은 개수로 충전해도 새 신청이 생긴다: 신청이 없는 것처럼 연다.
        assertNull(reusablePendingPurchase(request(hour - 1), pricing, now))
        assertNull(reusablePendingPurchase(request(2 * hour, won = 4_000), pricing, now))
        // 가격을 모르면 금액은 보지 않는다(신청 만들 때와 같다).
        assertEquals("p", reusablePendingPurchase(request(2 * hour, won = 4_000), null, now)?.id)
        assertNull(reusablePendingPurchase(null, pricing, now))
        // 충전 탭은 같은 기준으로, 이어 쓸 수 없는 신청에 새로 충전하라는 한 줄을 붙인다.
        assertNull(pendingNotReusableNote(request(2 * hour), pricing, now))
        assertEquals(StaleRequestNote("이전 신청이 곧 자동 취소돼요", "운영자 확인까지 시간이 모자라 이어서 송금할 수 없어요", false), pendingNotReusableNote(request(hour - 1), pricing, now))
        assertEquals(StaleRequestNote("더 싸게 새로 충전할 수 있어요", "같은 10,000개가 이제 3,000원이에요", false, priceChanged = true), pendingNotReusableNote(request(2 * hour, won = 4_000), pricing, now))
        assertEquals(StaleRequestNote("가격이 바뀌어 새로 충전해야 해요", "같은 10,000개가 이제 3,000원이에요", true, priceChanged = true), pendingNotReusableNote(request(2 * hour, won = 2_000), pricing, now))
        // 운영자가 확인해 송금만 남은 신청은 만료 전까지 가격이 바뀌었거나 1시간 안이어도 이어 쓴다.
        assertEquals("p", reusablePendingPurchase(request(hour - 1), pricing, now, seen = true)?.id)
        assertEquals("p", reusablePendingPurchase(request(2 * hour, won = 4_000), pricing, now, seen = true)?.id)
        assertNull(reusablePendingPurchase(request(0), pricing, now, seen = true))
        // 만료 10분 안이면 확인된 신청도 송금·승인 여유가 없어 새로 충전한다.
        assertNull(reusablePendingPurchase(request(10 * 60_000L - 1), pricing, now, seen = true))
        assertNull(pendingNotReusableNote(request(hour - 1), pricing, now, seen = true))
        // 이미 만료됐으면 만료 카드가 따로 알린다.
        assertNull(pendingNotReusableNote(request(0), pricing, now))
        assertNull(pendingNotReusableNote(null, pricing, now))
    }
}

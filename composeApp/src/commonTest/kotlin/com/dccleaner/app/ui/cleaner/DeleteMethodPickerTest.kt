package com.dccleaner.app.ui.cleaner

import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.model.ProxyCleanerPricingTier
import com.dccleaner.app.ui.cleaner.DeleteMethod.FAST
import com.dccleaner.app.ui.cleaner.DeleteMethod.GENERAL
import com.dccleaner.app.ui.cleaner.DeleteMethod.TWO_CAPTCHA
import kotlin.test.Test
import com.dccleaner.app.ui.card.MIN_TRUSTED_SPEED_PER_HOUR
import com.dccleaner.app.model.calculateQuote
import com.dccleaner.app.model.CaptchaWaitAllowance
import com.dccleaner.app.model.DeleteTimeEstimator
import com.dccleaner.app.model.formatWon
import com.dccleaner.app.model.fastBudgetCounts
import com.dccleaner.app.ui.dialog.ProxyStartSummary
import com.dccleaner.app.ui.dialog.directDeletionsPerHour
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeleteMethodPickerTest {
    // 0.4원, 1만 5천까지 ×1 · 5만까지 ×0.5 · 그 위 ×0.3, 최소 1,000원, 초당 2.5개(시간당 9,000개 = 일반의 5배).
    private val pricing = ProxyCleanerPricing(
        baseUnitPrice = 0.4, minimumPrice = 1_000, deletionsPerSecond = 2.5,
        tiers = listOf(ProxyCleanerPricingTier(1, 15_000, 1.0), ProxyCleanerPricingTier(15_001, 50_000, 0.5),
            ProxyCleanerPricingTier(50_001, null, 0.3)),
        kakaoOpenChatUrl = "https://open.kakao.com/o/test"
    )

    @Test fun currentModeFollowsFastSwitchThenTwoCaptchaKey() {
        assertEquals(FAST, currentDeleteMethod(useProxy = true, hasTwoCaptchaKey = true, twoCaptchaOff = false))
        assertEquals(TWO_CAPTCHA, currentDeleteMethod(false, hasTwoCaptchaKey = true, twoCaptchaOff = false))
        // 키를 두고 "쓰지 않음"이면 일반.
        assertEquals(GENERAL, currentDeleteMethod(false, hasTwoCaptchaKey = true, twoCaptchaOff = true))
        assertEquals(GENERAL, currentDeleteMethod(false, hasTwoCaptchaKey = false, twoCaptchaOff = false))
    }

    @Test fun cleanerTabPicks() {
        fun pick(picked: DeleteMethod, current: DeleteMethod = GENERAL, key: Boolean = false, balance: Long? = null) =
            methodAction(picked, current, deleting = false, hasTwoCaptchaKey = key, balance = balance, remaining = null, canHandOff = false)
        assertEquals(MethodAction.USE_GENERAL, pick(GENERAL, current = TWO_CAPTCHA, key = true))
        assertEquals(MethodAction.USE_TWO_CAPTCHA, pick(TWO_CAPTCHA, key = true))
        assertEquals(MethodAction.OPEN_TWO_CAPTCHA_SETUP, pick(TWO_CAPTCHA, key = false))
        // 이미 2Captcha면 다시 눌러 키를 고친다.
        assertEquals(MethodAction.OPEN_TWO_CAPTCHA_SETUP, pick(TWO_CAPTCHA, current = TWO_CAPTCHA, key = true))
        assertEquals(MethodAction.USE_FAST, pick(FAST, balance = 1))
        assertEquals(MethodAction.CHARGE, pick(FAST, balance = 0))
        assertEquals(MethodAction.CHARGE, pick(FAST, balance = null))
        // 이미 초고속을 쓰는 중이면("N개 부족" 포함) 충전 시트.
        assertEquals(MethodAction.CHARGE, pick(FAST, current = FAST, balance = 100))
    }

    @Test fun deletingFastHandsOffWheneverThereIsBalance() {
        fun pick(balance: Long?, remaining: Long?, canHandOff: Boolean = true) =
            methodAction(FAST, GENERAL, deleting = true, hasTwoCaptchaKey = false, balance = balance, remaining = remaining, canHandOff = canHandOff)
        assertEquals(MethodAction.HAND_OFF, pick(8_420, 6_210))
        // 잔고가 남은 대상보다 적어도 넘긴다(남은 잔고만큼 지우고 멈춘다고 넘기기 창이 알린다, 사용자 2026-11-26).
        assertEquals(MethodAction.HAND_OFF, pick(100, 6_210))
        assertEquals(MethodAction.HAND_OFF, pick(10_000, null))
        // 잔고가 없으면 지울 수 있는 게 없으니 충전.
        assertEquals(MethodAction.CHARGE, pick(0, 6_210))
        assertEquals(MethodAction.CHARGE, pick(null, 6_210))
        // 충전 창·중단 창이 열려 있는 등 바꿀 수 없는 상황이면 이유를 알린다.
        assertEquals(MethodAction.CANT_SWITCH, pick(100, 6_210, canHandOff = false))
        // 삭제 중에도 일반·2Captcha는 클리너 탭과 같다.
        assertEquals(MethodAction.USE_GENERAL, methodAction(GENERAL, TWO_CAPTCHA, true, true, 0, 10, true))
        assertEquals(MethodAction.USE_TWO_CAPTCHA, methodAction(TWO_CAPTCHA, GENERAL, true, true, 0, 10, true))
    }

    @Test fun fastPriceUsesQuoteOrBalance() {
        // 15,000×0.4 + 26,402×0.2 = 11,280.4 → 100원 미만 절사 11,200원.
        assertEquals("11,200원", fastPriceText(pricing, 4_812L + 36_590, balance = null))
        assertEquals("11,200원", fastPriceText(pricing, 41_402, balance = 0))
        // 최소 결제.
        assertEquals("1,000원", fastPriceText(pricing, 100, null))
        assertEquals("남은 30,000개", fastPriceText(pricing, 41_402, balance = 30_000))
        assertEquals("—", fastPriceText(null, 41_402, null))
        assertEquals("—", fastPriceText(pricing, null, null))
        assertEquals("—", fastPriceText(pricing, 0, null))
    }

    @Test fun fastRowDoesNotSendToChargeBeforeBalanceIsReadOrWhileAFastJobRuns() {
        // 로그인 직후 잔고를 못 읽었으면 금액 대신 "확인 중", 누르면 먼저 잔고를 확인한다(클리너 탭·삭제 중 모두).
        assertEquals("확인 중", fastPriceText(pricing, 41_402, balance = null, balanceChecked = false))
        assertEquals("확인 중", fastPriceText(pricing, 41_402, balance = 0, balanceChecked = false))
        // 읽다가 실패했으면 "확인 못 함"(다시 읽는 동안은 "확인 중").
        assertEquals("확인 못 함", fastPriceText(pricing, 41_402, balance = null, balanceChecked = false, checkFailed = true))
        assertEquals(MethodAction.CHECK_BALANCE, methodAction(FAST, GENERAL, false, false, null, null, false, balanceChecked = false))
        assertEquals(MethodAction.CHECK_BALANCE, methodAction(FAST, GENERAL, true, false, null, 6_210, true, balanceChecked = false))
        // 초고속 작업이 도는 중이면 잔고가 0으로 읽혀도 "진행 중"이고 누르면 진행 화면(삭제 중이면 바꿀 수 없는 이유).
        assertEquals("진행 중", fastPriceText(pricing, 41_402, balance = 0, fastRunning = true))
        assertEquals(MethodAction.OPEN_FAST_PROGRESS, methodAction(FAST, FAST, false, false, 0, null, false, fastRunning = true))
        assertEquals(MethodAction.CANT_SWITCH, methodAction(FAST, GENERAL, true, false, 0, 6_210, false, fastRunning = true))
        // 클리너 탭에서 초고속이 도는 중에 다른 줄을 누르면 진행 화면처럼 초고속을 먼저 멈출지 묻는다.
        assertEquals(MethodAction.STOP_FAST_FIRST, methodAction(GENERAL, FAST, false, false, 0, null, false, balanceChecked = false, fastRunning = true))
        // 정산을 기다리면 "마무리 중"이고, 다른 줄은 멈출 게 없어 기다리라고 알린다.
        assertEquals("마무리 중", fastPriceText(pricing, 41_402, balance = 0, fastRunning = true, fastSettling = true))
        // 중단을 요청해 멈추는 중이면 "중단하는 중"(화면은 정산 대기처럼 다른 줄을 막는다).
        assertEquals("중단하는 중", fastPriceText(pricing, 41_402, balance = 0, fastRunning = true, fastSettling = true, fastStopping = true))
        assertEquals(MethodAction.FAST_FINISHING, methodAction(GENERAL, FAST, false, false, 0, null, false, fastRunning = true, fastSettling = true))
        assertEquals(MethodAction.OPEN_FAST_PROGRESS, methodAction(FAST, FAST, false, false, 0, null, false, fastRunning = true, fastSettling = true))
    }

    @Test fun newestFirstHalvesOnlyTheFastEstimate() {
        val pricing = ProxyCleanerPricing(0.3, 3_000, 10.0, emptyList(), "")
        // 최근부터면 초고속 예상 속도만 낮추고(시간당 36,000 → 18,000) 금액은 그대로다.
        assertEquals(36_000, fastDeletionsPerHour(pricing.forFastEstimate(false)))
        assertEquals(18_000, fastDeletionsPerHour(pricing.forFastEstimate(true)))
        assertEquals(pricing.calculateQuote(5_000, 0).finalPrice, pricing.forFastEstimate(true).calculateQuote(5_000, 0).finalPrice)
        assertEquals(pricing.calculateQuote(5_000, 0).estimatedSeconds * 2, pricing.forFastEstimate(true).calculateQuote(5_000, 0).estimatedSeconds)
        // 3줄·시작 창 배수도 같이 낮아진다.
        val base = directDeletionsPerHour(false)
        assertEquals(speedTimes(36_000, base, minimum = 2), methodSpeedTexts(null, pricing)[FAST]?.removePrefix("×")?.toIntOrNull())
        assertEquals(speedTimes(18_000, base, minimum = 2), methodSpeedTexts(null, pricing.forFastEstimate(true))[FAST]?.removePrefix("×")?.toIntOrNull())
    }

    @Test fun engineGetsTheTwoCaptchaKeyOnlyWhenTheRowShowsTwoCaptcha() {
        for (valid in listOf(true, false, null)) for (off in listOf(false, true)) {
            val key = twoCaptchaKeyForTask("k", valid, off)
            val shown = currentDeleteMethod(useProxy = false, hasTwoCaptchaKey = valid == true, twoCaptchaOff = off)
            assertEquals(shown == TWO_CAPTCHA, key.isNotBlank(), "valid=$valid off=$off")
        }
        // 확인 전·확인 실패(네트워크 포함)면 빈 키.
        assertEquals("", twoCaptchaKeyForTask("k", null, false))
        assertEquals("", twoCaptchaKeyForTask("k", false, false))
        assertEquals("k", twoCaptchaKeyForTask("k", true, false))
    }

    @Test fun checkedKeyIsAppliedOnlyWhenValidCurrentAndNotOff() {
        // 확인 성공 + 지금 키와 같음이면 그 키, 쓰지 않음이면 빈 키(키 확인이 Cleaner에 키를 남기지 않게).
        assertEquals("k", twoCaptchaKeyAfterCheck("k", "k", valid = true, off = false))
        assertEquals("", twoCaptchaKeyAfterCheck("k", "k", valid = true, off = true))
        // 확인하는 사이 키를 고쳤으면 늦게 끝난 옛 키 확인은 아무것도 바꾸지 않는다.
        assertNull(twoCaptchaKeyAfterCheck("old", "new", valid = true, off = false))
        assertNull(twoCaptchaKeyAfterCheck("old", "new", valid = true, off = true))
        // 틀림·확인 못 함이면 손대지 않는다.
        for (off in listOf(false, true)) {
            assertNull(twoCaptchaKeyAfterCheck("k", "k", valid = false, off = off))
            assertNull(twoCaptchaKeyAfterCheck("k", "k", valid = null, off = off))
        }
    }

    @Test fun fastBudgetIsTheWholeAccountMinusBalance() {
        // 고른 종류와 상관없이 계정 전체(글 4,812 + 댓글 36,590)에서 잔고를 뺀다. 잔고는 댓글에서 먼저.
        assertEquals(4_812 to 36_590, fastBudgetCounts(4_812, 36_590, null))
        assertEquals(4_812 to 36_590, fastBudgetCounts(4_812, 36_590, 0))
        assertEquals(4_812 to 26_590, fastBudgetCounts(4_812, 36_590, 10_000))
        assertEquals(4_402 to 0, fastBudgetCounts(4_812, 36_590, 37_000))
        // 잔고로 다 지울 수 있으면 0·0.
        assertEquals(0 to 0, fastBudgetCounts(4_812, 36_590, 41_402))
        assertEquals(0 to 0, fastBudgetCounts(4_812, 36_590, 50_000))
    }

    @Test fun afterSwitchingAccountsTheOldAccountsFastJobIsNotShownAsRunning() {
        // 예전 계정의 작업이 돌고 있어도 지금 계정 작업이 아니면 "진행 중"이 아니다.
        assertEquals(false, fastJobRunning(starting = false, jobForCurrentAccount = false, active = true, needsSettlement = true))
        assertEquals(true, fastJobRunning(starting = false, jobForCurrentAccount = true, active = true, needsSettlement = false))
        assertEquals(true, fastJobRunning(starting = false, jobForCurrentAccount = true, active = false, needsSettlement = true))
        assertEquals(true, fastJobRunning(starting = true, jobForCurrentAccount = false, active = false, needsSettlement = false))
        // 새 계정 잔고를 읽기 전이면 작업이 돌아 보여도 먼저 잔고를 확인하고 금액 자리는 "—".
        assertEquals(MethodAction.CHECK_BALANCE, methodAction(FAST, GENERAL, false, false, 0, null, false, balanceChecked = false, fastRunning = true))
        assertEquals(MethodAction.CHECK_BALANCE, methodAction(FAST, GENERAL, true, false, 0, 6_210, true, balanceChecked = false, fastRunning = true))
        assertEquals("확인 중", fastPriceText(pricing, 41_402, balance = 0, balanceChecked = false, fastRunning = true))
    }

    @Test fun startDialogChargeQuoteIsTheAccountMinusBalance() {
        fun summary(balance: Long?) = ProxyStartSummary(estimatedCount = 4_812, estimateIsUpperBound = false, balance = balance,
            activeJob = false, starting = false, speedMultiplier = null, pricing = pricing, chargePostCount = 4_812, chargeCommentCount = 36_590)
        // 잔고 없음: 계정 전체 41,402개 = 3줄 금액과 같은 11,200원.
        assertEquals(fastPriceText(pricing, 41_402, null), formatWon(summary(0).chargeQuote!!.finalPrice.toDouble()))
        // 잔고 10,000개: 31,402개 견적.
        assertEquals(pricing.calculateQuote(4_812, 26_590).finalPrice, summary(10_000).chargeQuote!!.finalPrice)
        // 잔고로 다 지울 수 있으면 충전 견적이 없다.
        assertNull(summary(41_402).chargeQuote)
    }

    @Test fun fastRowShowsShortfallOnlyWhileInUseAndShort() {
        assertEquals("11,402개 부족", fastShortText(inUse = true, count = 41_402, balance = 30_000))
        assertNull(fastShortText(inUse = false, count = 41_402, balance = 30_000))
        assertNull(fastShortText(inUse = true, count = 30_000, balance = 30_000))
        assertNull(fastShortText(inUse = true, count = 41_402, balance = 0))
        assertNull(fastShortText(inUse = true, count = 41_402, balance = null))
        assertNull(fastShortText(inUse = true, count = null, balance = 30_000))
        assertNull(fastShortText(inUse = true, count = 41_402, balance = 30_000, balanceChecked = false))
        assertNull(fastShortText(inUse = true, count = 41_402, balance = 30_000, fastRunning = true))
    }

    @Test fun unverifiedTwoCaptchaKeyIsShownAndRecheckedAtMostOncePerMinute() {
        // 키는 있는데 확인 못 함(연결 문제 null·틀림 false): "키 확인", 지금 모드는 일반, 엔진에는 빈 키.
        for (valid in listOf(null, false)) {
            assertTrue(twoCaptchaNeedsCheck("k", valid, checking = false, off = false))
            assertEquals(GENERAL, currentDeleteMethod(false, hasTwoCaptchaKey = valid == true, twoCaptchaOff = false))
            assertEquals("", twoCaptchaKeyForTask("k", valid, off = false))
        }
        assertFalse(twoCaptchaNeedsCheck("k", true, checking = false, off = false))
        assertFalse(twoCaptchaNeedsCheck("k", null, checking = true, off = false))
        assertFalse(twoCaptchaNeedsCheck("k", null, checking = false, off = true))
        assertFalse(twoCaptchaNeedsCheck("", null, checking = false, off = false))
        // 누르면 설정 창(키가 확인된 게 아니라서).
        assertEquals(MethodAction.OPEN_TWO_CAPTCHA_SETUP, methodAction(TWO_CAPTCHA, GENERAL, false, hasTwoCaptchaKey = false, null, null, false))
        // 앱으로 돌아올 때: 연결 문제로 못 확인한 그 키만, 마지막 확인 뒤 1분이 지났을 때.
        assertTrue(twoCaptchaRecheckDue("k", "k", null, checking = false, sinceLastCheckMillis = 60_000))
        assertFalse(twoCaptchaRecheckDue("k", "k", null, checking = false, sinceLastCheckMillis = 59_999))
        assertFalse(twoCaptchaRecheckDue("k", null, null, checking = false, sinceLastCheckMillis = 600_000))
        assertFalse(twoCaptchaRecheckDue("k2", "k", null, checking = false, sinceLastCheckMillis = 600_000))
        assertFalse(twoCaptchaRecheckDue("k", "k", false, checking = false, sinceLastCheckMillis = 600_000))
        assertFalse(twoCaptchaRecheckDue("k", "k", null, checking = true, sinceLastCheckMillis = 600_000))
    }

    @Test fun speedMultiplierUsesCurrentMethodSpeed() {
        // 지우는 중이 아니면(잰 속도 없음) 기준 1,800개: 초고속 9,000 ÷ 1,800 = ×5, 일반·2Captcha ×1.
        assertEquals(mapOf(GENERAL to "×1", FAST to "×5", TWO_CAPTCHA to "×1"), methodSpeedTexts(null, pricing))
        // 일반이 실제로 시간당 900개(캡챠 기다림)면 초고속 ×10, 2Captcha(1,800) ×2, 지금 쓰는 일반은 ×1.
        assertEquals(mapOf(GENERAL to "×1", FAST to "×10", TWO_CAPTCHA to "×2"), methodSpeedTexts(900, pricing))
        // 2Captcha로 지우는 중(잰 속도 1,500): 초고속 ×6, 일반·2Captcha ×1.
        assertEquals(mapOf(GENERAL to "×1", FAST to "×6", TWO_CAPTCHA to "×1"), methodSpeedTexts(1_500, pricing))
        assertEquals(mapOf(GENERAL to "×1", FAST to "×5", TWO_CAPTCHA to "×1"), methodSpeedTexts(null, pricing))
        // 내림(과장 없음): 9,000 ÷ 1,300 = 6.9 → ×6.
        assertEquals("×6", methodSpeedTexts(1_300, pricing)[FAST])
        // 상한: 9,000 ÷ 100 = 90 → "×50+", 딱 50배는 "×50".
        assertEquals("×50+", methodSpeedTexts(100, pricing)[FAST])
        assertEquals("×50", methodSpeedTexts(180, pricing)[FAST])
        // 하한: 초고속은 최소 ×2. 잰 속도가 예상보다 빨라도 2Captcha는 일반보다 느리지 않아 ×1.
        assertEquals("×2", methodSpeedTexts(5_000, pricing)[FAST])
        assertEquals("×1", methodSpeedTexts(2_000, pricing)[TWO_CAPTCHA])
        // 초고속을 골라도(또는 초고속 진행 중이어도) 일반 ×1 기준 배수가 그대로 보인다(사용자 2026-11-26).
        assertEquals(mapOf(GENERAL to "×1", FAST to "×5", TWO_CAPTCHA to "×1"), methodSpeedTexts(null, pricing))
        // 가격을 모르면 초고속 배수 없음.
        assertNull(methodSpeedTexts(null, null)[FAST])
    }

    @Test fun captchaIdleCountsAtMostTwoMinutesPerWait() {
        // 150개를 5분에 지우고(시간당 1,800개 → 초고속 ×5) 캡챠가 떠서 [waitMinutes]분 뒤에 풀렸을 때 초고속 배수.
        fun fastAfterCaptcha(waitMinutes: Long): String? {
            val wait = CaptchaWaitAllowance()
            val run = 5 * 60_000L
            wait.start(run)
            assertTrue(wait.waiting) // 기다리는 동안 엔진은 배수용 속도를 다시 재지 않는다.
            val end = run + waitMinutes * 60_000L
            wait.end(end)
            assertFalse(wait.waiting)
            return methodSpeedTexts(DeleteTimeEstimator.estimateHourlyDeletionRate(wait.countedMillis(end), 0, 150), pricing)[FAST]
        }
        assertEquals("×5", methodSpeedTexts(1_800, pricing)[FAST])
        // 예전(대기 전부 셈): 51분 방치면 150 ÷ 56분 = 시간당 160개 → "×50+".
        assertEquals("×50+", methodSpeedTexts(DeleteTimeEstimator.estimateHourlyDeletionRate(56 * 60_000L, 0, 150), pricing)[FAST])
        // 2분까지만 세서 51분·30분 방치 모두 7분에 150개(시간당 1,285개) → ×7.
        assertEquals("×7", fastAfterCaptcha(51))
        assertEquals("×7", fastAfterCaptcha(30))
        // 짧은 캡챠(1분)는 그대로 센다: 6분에 150개(시간당 1,500개) → ×6.
        assertEquals("×6", fastAfterCaptcha(1))
        // 여러 번이면 한 번마다 2분까지: 10분 + 1분 → 2분 + 1분.
        val wait = CaptchaWaitAllowance()
        wait.start(0); wait.end(10 * 60_000L)
        wait.start(20 * 60_000L); wait.end(21 * 60_000L)
        assertEquals(13 * 60_000L, wait.countedMillis(21 * 60_000L))
    }

    @Test fun conditionSlowdownIsNotCountedAsSpeedup() {
        // 조건 때문에 절반(일반 예상 900개)인데 실제로 900개: 2Captcha도 같은 조건이면 900개라 ×1, 초고속도 절반(4,500)이라 ×5.
        assertEquals(mapOf(GENERAL to "×1", FAST to "×5", TWO_CAPTCHA to "×1"), methodSpeedTexts(900, pricing, halved = true))
        // 조건이 없는데 900개면 캡챠 기다림 탓이라 2Captcha ×2, 초고속 ×10.
        assertEquals(mapOf(GENERAL to "×1", FAST to "×10", TWO_CAPTCHA to "×2"), methodSpeedTexts(900, pricing, halved = false))
        // 조건 + 캡챠 기다림(450개): 2Captcha 900 ÷ 450 = ×2.
        assertEquals("×2", methodSpeedTexts(450, pricing, halved = true)[TWO_CAPTCHA])
        assertEquals(4_500, fastDeletionsPerHour(pricing, halved = true))
    }

    @Test fun startDialogMultiplierMatchesRows() {
        // 시작 창은 3줄(클리너 탭)과 같은 내림: 9,000 ÷ 1,800 = 5. 예전 0.1 반올림(6,336 ÷ 1,800 = 3.5)이 아니라 3.
        assertEquals(5, speedTimes(fastDeletionsPerHour(pricing), 1_800, minimum = 2))
        assertEquals(3, speedTimes(6_336, 1_800, minimum = 2))
        assertEquals("×3", methodSpeedText(6_336, 1_800, current = false, minimum = 2))
        assertNull(speedTimes(1_000, 1_800, minimum = 2))
        assertNull(speedTimes(null, 1_800))
    }

    @Test fun speedBaseRefreshesOnlyOncePerMinute() {
        val base = MethodSpeedBase(startedAtMillis = 0)
        assertNull(base.perHour)
        // 시작 직후(1분 전)에는 실제 속도가 있어도 기본값.
        assertFalse(base.update(59_999, measuredPerHour = 900, processedThisPhase = 100, phase = "posting"))
        assertNull(base.perHour)
        // 1분이 지나도 이번 단계에서 처리한 개수가 적으면 기본값.
        assertFalse(base.update(60_000, 900, processedThisPhase = METHOD_SPEED_MIN_PROCESSED - 1, phase = "posting"))
        assertNull(base.perHour)
        // 앞 갱신에서 1분이 안 지났으면 바꾸지 않는다.
        assertFalse(base.update(119_999, 900, 100, "posting"))
        assertTrue(base.update(120_000, 900, 100, "posting"))
        assertEquals(900, base.perHour)
        // 1분 안에 속도가 바뀌어도 그대로, 1분 뒤 같은 값이면 바뀐 것 없음.
        assertFalse(base.update(150_000, 700, 120, "posting"))
        assertEquals(900, base.perHour)
        assertFalse(base.update(180_000, 900, 130, "posting"))
        assertTrue(base.update(240_000, 700, 140, "posting"))
        assertEquals(700, base.perHour)
        // 속도를 아직 모르면(0) 기본값으로 돌아간다.
        assertTrue(base.update(300_000, 0, 140, "posting"))
        assertNull(base.perHour)
    }

    @Test fun speedBaseIgnoresCaptchaIdleAndResetsPerPhase() {
        val base = MethodSpeedBase(startedAtMillis = 0)
        base.update(0, 0, 0, "comment")
        assertTrue(base.update(60_000, 900, 300, "comment"))
        assertEquals(900, base.perHour)
        // 캡챠를 오래 기다려 평균이 시간당 60개 밑(진행 카드 "계산 중")이면 쓰지 않는다("×50+" 방지).
        assertTrue(base.update(120_000, MIN_TRUSTED_SPEED_PER_HOUR - 1, 400, "comment"))
        assertNull(base.perHour)
        assertTrue(base.update(180_000, MIN_TRUSTED_SPEED_PER_HOUR, 400, "comment"))
        assertEquals(MIN_TRUSTED_SPEED_PER_HOUR, base.perHour)
        // 댓글 → 글 단계: 기준을 버리고 다시 1분을 기다린다.
        assertTrue(base.update(190_000, 900, 0, "posting"))
        assertNull(base.perHour)
        assertFalse(base.update(249_999, 900, 50, "posting"))
        assertTrue(base.update(250_000, 900, 50, "posting"))
        assertEquals(900, base.perHour)
    }

    @Test fun afterStoppingFastThePickedMethodIsApplied() {
        // 멈춘 직후 잔고를 다시 읽지 않아 지금 모드가 이미 2Captcha로 읽히면 methodAction은 설정 창을 연다(이게 결함이었다).
        assertEquals(MethodAction.OPEN_TWO_CAPTCHA_SETUP,
            methodAction(TWO_CAPTCHA, current = TWO_CAPTCHA, deleting = false, hasTwoCaptchaKey = true, balance = 0, remaining = null, canHandOff = false))
        // 멈춘 뒤에는 지금 모드와 상관없이 고른 방식을 그대로 쓴다: 확인된 키가 있으면 2Captcha 모드.
        assertEquals(MethodAction.USE_TWO_CAPTCHA, methodAfterFastStop(TWO_CAPTCHA, hasTwoCaptchaKey = true))
        assertEquals(MethodAction.OPEN_TWO_CAPTCHA_SETUP, methodAfterFastStop(TWO_CAPTCHA, hasTwoCaptchaKey = false))
        assertEquals(MethodAction.USE_GENERAL, methodAfterFastStop(GENERAL, hasTwoCaptchaKey = true))
        assertEquals(MethodAction.USE_GENERAL, methodAfterFastStop(GENERAL, hasTwoCaptchaKey = false))
    }

    @Test fun stopFastDialogClosesWhenJobEndsOrProgressCloses() {
        assertTrue(stopFastDialogStillValid(pickerVisible = true, jobForCurrentAccount = true, jobActive = true))
        assertFalse(stopFastDialogStillValid(pickerVisible = true, jobForCurrentAccount = true, jobActive = false))
        assertFalse(stopFastDialogStillValid(pickerVisible = false, jobForCurrentAccount = true, jobActive = true))
        assertFalse(stopFastDialogStillValid(pickerVisible = true, jobForCurrentAccount = false, jobActive = true))
    }

    @Test fun fastProgressAsksToStopBeforeSwitching() {
        // 초고속 진행 화면: 다른 줄은 초고속을 먼저 멈출지 묻고, 초고속 줄은 그대로(진행 화면).
        assertEquals(MethodAction.STOP_FAST_FIRST,
            methodAction(GENERAL, FAST, false, false, 0, null, false, fastRunning = true, fastDeleting = true))
        assertEquals(MethodAction.STOP_FAST_FIRST,
            methodAction(TWO_CAPTCHA, FAST, false, hasTwoCaptchaKey = true, 0, null, false, fastRunning = true, fastDeleting = true))
        assertEquals(MethodAction.STOP_FAST_FIRST,
            methodAction(TWO_CAPTCHA, FAST, false, hasTwoCaptchaKey = false, 0, null, false, balanceChecked = false, fastDeleting = true))
        assertEquals(MethodAction.OPEN_FAST_PROGRESS,
            methodAction(FAST, FAST, false, false, 0, null, false, fastRunning = true, fastDeleting = true))
        // 클리너 탭도 같다(이 계정 초고속이 도는 동안).
        assertEquals(MethodAction.STOP_FAST_FIRST, methodAction(GENERAL, FAST, false, false, 0, null, false, fastRunning = true))
        assertEquals(MethodAction.STOP_FAST_FIRST, methodAction(TWO_CAPTCHA, FAST, false, true, 0, null, false, fastRunning = true))
        assertEquals(MethodAction.STOP_FAST_FIRST, methodAction(TWO_CAPTCHA, FAST, false, false, 0, null, false, fastRunning = true))
        // 초고속이 돌지 않으면 그 방식으로 모드만 바꾼다.
        assertEquals(MethodAction.USE_GENERAL, methodAction(GENERAL, FAST, false, false, 0, null, false))
        assertEquals(MethodAction.USE_TWO_CAPTCHA, methodAction(TWO_CAPTCHA, FAST, false, true, 0, null, false))
    }

    @Test fun cleanerTabShowsFastWhileItRunsOrTheBalanceIsUnknown() {
        // 이 계정 초고속이 돌면 고른 방식과 상관없이 초고속 "사용 중".
        assertTrue(fastShownInCleaner(runOnServer = false, fastRunning = true, fastPicked = false, balanceChecked = true))
        // 초고속을 골랐는데 잔고를 아직 모르면 초고속(일반으로 보이지 않게).
        assertTrue(fastShownInCleaner(runOnServer = false, fastRunning = false, fastPicked = true, balanceChecked = false))
        // 잔고 0으로 확인된 사람은 지금처럼 일반.
        assertFalse(fastShownInCleaner(runOnServer = false, fastRunning = false, fastPicked = true, balanceChecked = true))
        // 일반을 골랐으면 잔고를 몰라도 일반.
        assertFalse(fastShownInCleaner(runOnServer = false, fastRunning = false, fastPicked = false, balanceChecked = false))
        assertTrue(fastShownInCleaner(runOnServer = true, fastRunning = false, fastPicked = true, balanceChecked = true))
    }

    @Test fun startButtonOpensFastProgressOrRechecksTheBalance() {
        assertEquals("진행 상황 보기" to StartButtonOverride.OPEN_FAST_PROGRESS,
            startButtonOverride(fastRunning = true, fastSettling = false, fastPicked = false, balanceChecked = true))
        assertEquals("진행 상황 보기" to StartButtonOverride.OPEN_FAST_PROGRESS,
            startButtonOverride(fastRunning = true, fastSettling = true, fastPicked = true, balanceChecked = false))
        assertEquals("남은 개수 다시 확인" to StartButtonOverride.CHECK_BALANCE,
            startButtonOverride(fastRunning = false, fastSettling = false, fastPicked = true, balanceChecked = false))
        assertNull(startButtonOverride(fastRunning = false, fastSettling = false, fastPicked = true, balanceChecked = true))
        assertNull(startButtonOverride(fastRunning = false, fastSettling = false, fastPicked = false, balanceChecked = false))
    }

    @Test
    fun twoCaptchaPriceIsWhatYouActuallyPutIn() {
        // 200개마다 캡챠 1번, 1번 4원. 최소 충전 4,500원보다 적으면 4,500원.
        assertEquals(4_500, twoCaptchaPriceWon(null))
        assertEquals(4_500, twoCaptchaPriceWon(30_000))
        assertEquals(4_500, twoCaptchaPriceWon(225_000))
        assertEquals(4_504, twoCaptchaPriceWon(225_001))
        assertEquals(5_000, twoCaptchaPriceWon(250_000))
        assertEquals(6_000, twoCaptchaPriceWon(300_000))
    }

    @Test fun fastRowWithoutBalanceOpensTheSheetOnTheCleanerTab() {
        // 낼 수 있는 신청이 있어도 시트(개수를 바꿀 수 있게, 시트가 그 신청 개수를 넣어 둔다, 사용자 2026-12-01).
        assertEquals(FastChargeEntry.SHEET, fastChargeEntry(kakaoReady = true, overDeleteScreen = false))
        // 가격·카톡 주소를 모르면 충전 탭(삭제 화면 위여도).
        assertEquals(FastChargeEntry.CHARGE_TAB, fastChargeEntry(false, false))
        assertEquals(FastChargeEntry.CHARGE_TAB, fastChargeEntry(false, true))
        // 삭제 화면(진행·캡챠·시작 창) 위면 시트 대신 같은 내용의 창.
        assertEquals(FastChargeEntry.DIALOG, fastChargeEntry(true, true))
    }

    @Test fun startDeleteAfterChargeReturnsToTheStartDialogItCameFrom() {
        // 시작 창에서 충전하러 왔다(시트·신청 창이 그 위에 떠 있었다): 다시 열지 않고 그 창을 그대로 보인다.
        assertEquals(AfterChargeStart.KEEP_START_DIALOG, afterChargeStart(startDialogOpen = true))
        // 초고속 줄·충전 탭·멈춘 작업에서 왔다: 클리너 탭에서 시작 창을 새로 연다.
        assertEquals(AfterChargeStart.OPEN_START_DIALOG, afterChargeStart(startDialogOpen = false))
    }

    @Test fun chargeWindowOverDeletionSaysKeepGeneralOnlyWhileGeneralRuns() {
        assertEquals("일반 삭제 계속하기", fastChargeDismissLabel(deleting = true, running = GENERAL))
        assertEquals("닫기", fastChargeDismissLabel(deleting = true, running = TWO_CAPTCHA))
        // 시작 창 위(아직 안 지우는 중)는 그냥 닫기.
        assertEquals("닫기", fastChargeDismissLabel(deleting = false, running = GENERAL))
    }

    @Test fun payButtonOpensKakaoAtOnceOnlyOnPhoneWithCode() {
        assertTrue(opensKakaoRightAway(onPhone = true, code = "K7Q3"))
        // PC는 신청 창(QR·PC 카카오톡 버튼)만, 코드를 주지 않는 이전 서버도 신청 창만.
        assertFalse(opensKakaoRightAway(onPhone = false, code = "K7Q3"))
        assertFalse(opensKakaoRightAway(onPhone = true, code = null))
        // 버튼 금액과 서버 신청 금액이 같을 때만 바로 넘긴다(가격을 바꾼 직후 어긋나면 신청 창에서 서버 금액을 먼저 본다).
        assertTrue(opensKakaoRightAway(onPhone = true, code = "K7Q3", shownWon = 8_400, requestWon = 8_400))
        assertFalse(opensKakaoRightAway(onPhone = true, code = "K7Q3", shownWon = 2_000, requestWon = 3_000))
    }

    @Test fun resumeNoteNeedsAPendingRequestAndNoRunningJob() {
        assertEquals("충전 이어서 ›", resumeChargeNote(pendingResumable = true, kakaoReady = true, balanceChecked = true, fastRunning = false))
        assertNull(resumeChargeNote(false, true, true, false))
        assertNull(resumeChargeNote(true, false, true, false))
        assertNull(resumeChargeNote(true, true, false, false))
        assertNull(resumeChargeNote(true, true, true, true))
    }
}

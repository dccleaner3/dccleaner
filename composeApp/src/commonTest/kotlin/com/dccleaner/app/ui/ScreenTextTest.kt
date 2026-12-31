package com.dccleaner.app.ui

import com.dccleaner.app.model.DeleteConditions
import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.model.ProxyCleanerPricingTier
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.model.calculateQuote
import com.dccleaner.app.model.conditionLines
import com.dccleaner.app.model.creditLedgerKindLabel
import com.dccleaner.app.model.priceBreakdownText
import com.dccleaner.app.model.proxyBandText
import com.dccleaner.app.model.shouldShowFinishedJob
import com.dccleaner.app.model.addSeenJobId
import com.dccleaner.app.model.parseSeenJobIds
import com.dccleaner.app.ui.card.progressCountText
import com.dccleaner.app.ui.cleaner.DeleteTargetSummary
import com.dccleaner.app.ui.cleaner.conditionNames
import com.dccleaner.app.ui.cleaner.summaryText
import com.dccleaner.app.ui.cleaner.tileConditionText
import com.dccleaner.app.ui.dialog.directEstimateText
import com.dccleaner.app.ui.dialog.DeleteScope
import com.dccleaner.app.ui.dialog.deleteScopeTitle
import com.dccleaner.app.ui.dialog.recipientsLine
import com.dccleaner.app.ui.dialog.formatQuoteDuration
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.dialog.newestFirstSlowNotice
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import com.dccleaner.app.ui.proxy.minimumBonusText
import kotlin.test.assertTrue

class ScreenTextTest {
    private val pricing = ProxyCleanerPricing(
        baseUnitPrice = 0.1, minimumPrice = 1_000, deletionsPerSecond = 2.0,
        tiers = listOf(ProxyCleanerPricingTier(1, 15_000, 1.0), ProxyCleanerPricingTier(15_001, 50_000, 0.5),
            ProxyCleanerPricingTier(50_001, null, 0.3)),
        kakaoOpenChatUrl = "https://open.kakao.com/o/test"
    )

    private fun job(status: String = "completed", reserved: Long = 1_500, consumed: Long? = 600, deleted: Int = 600,
        progress: Float = 1f, heartbeat: Long? = null) = ProxyJob(
        id = "job-1", status = status, deleteType = "posting", reservedCount = reserved, consumedCount = consumed,
        deletedCount = deleted, skippedCount = 0, progress = progress, galleriesDone = 0, galleriesTotal = 0,
        currentGallery = "", speedPerHour = 0, recentSpeedPerHour = 0, etaSeconds = 0, statusMessage = "", logTail = emptyList(),
        cancelRequested = false, error = null, heartbeatAtMillis = heartbeat
    )

    @Test fun progressLineFollowsWhatThePercentCounts() {
        assertEquals("약 900 / 1,000개", progressCountText(900 to 1_000, 1, 10))
        // 로그인 때 개수라 처리한 수가 넘칠 수 있다.
        assertEquals("약 1,000 / 1,000개", progressCountText(1_200 to 1_000, 1, 10))
        assertEquals("1 / 10 갤러리 완료", progressCountText(null, 1, 10))
        assertEquals("1 / 10 갤러리 완료", progressCountText(5 to 0, 1, 10))
    }

    @Test fun priceLineShowsBulkNoteAndUnitPrice() {
        assertEquals("많이 지울수록 싸져요 · 1개당\u00A0약\u00A00.06원", priceBreakdownText(3_000, 1_800, 40, 30_000))
        val bulk = pricing.calculateQuote(30_000, 0)
        assertEquals("많이 지울수록 싸져요 · 1개당\u00A0약\u00A00.07원",
            priceBreakdownText(bulk.originalPrice, bulk.finalPrice, bulk.discountPercent, bulk.creditedCount))
        // 최소 결제: 100개를 넣어도 1,000원에 10,000개가 충전된다.
        val small = pricing.calculateQuote(100, 0)
        assertEquals("1개당\u00A0약\u00A00.1원", priceBreakdownText(small.originalPrice, small.finalPrice, small.discountPercent, small.creditedCount))
        assertNull(priceBreakdownText(0, 1_000, 0, 0))
    }

    @Test fun minimumChargeReadsAsABonus() {
        // 최소 결제: 100개를 넣어도 1,000원에 10,000개가 충전된다. 더 받는 개수를 덤으로 알린다.
        val small = pricing.calculateQuote(100, 0)
        assertEquals("최소 1,000원이라 10,000개를 드려요 (9,900개 더)", minimumBonusText(pricing.minimumPrice, small.creditedCount, 100))
    }

    @Test fun finishedJobNoticeShowsOncePerSettledJob() {
        val now = 10L * 24 * 3_600_000
        assertTrue(shouldShowFinishedJob(job(), emptyList(), now))
        assertTrue(shouldShowFinishedJob(job(status = "failed", heartbeat = now - 3_600_000), listOf("older-job"), now))
        assertFalse(shouldShowFinishedJob(job(), listOf("job-1"), now))
        // 다른 계정의 작업을 본 뒤에도 이 계정에서 본 작업은 다시 알리지 않는다.
        assertFalse(shouldShowFinishedJob(job(), listOf("job-1", "other-account-job"), now))
        assertFalse(shouldShowFinishedJob(job(status = "running"), emptyList(), now))
        // 중단 뒤 정산 전에는 결과가 바뀔 수 있어 아직 알리지 않는다.
        assertFalse(shouldShowFinishedJob(job(status = "cancelled", consumed = null), emptyList(), now))
        assertFalse(shouldShowFinishedJob(job(heartbeat = now - 8L * 24 * 3_600_000), emptyList(), now))
        assertFalse(shouldShowFinishedJob(null, emptyList(), now))
    }

    @Test fun seenJobIdsKeepRecentTwentyAndReadOldSingleId() {
        assertEquals(listOf("old-job"), parseSeenJobIds("old-job"))
        assertEquals(emptyList(), parseSeenJobIds(null))
        assertEquals(listOf("a", "b"), parseSeenJobIds("a,b"))
        assertEquals(listOf("b", "a"), addSeenJobId(listOf("a", "b"), "a"))
        val full = (1..20).map { "j$it" }
        assertEquals((2..21).map { "j$it" }, addSeenJobId(full, "j21"))
    }

    @Test fun keepWordsJoinsLettersButNotInsideEmoji() {
        assertEquals("가\u2060나 다", "가나 다".keepWords())
        assertEquals("[\u2060😀\u2060]", "[😀]".keepWords())
        for (emoji in listOf("👍🏽", "🇰🇷", "1️⃣")) assertEquals(emoji, emoji.keepWords())
        assertEquals("", "".keepWords())
    }

    @Test fun recipientsShowThreeThenCount() {
        assertEquals("a, b, c", recipientsLine(listOf("a", "b", "c")))
        assertEquals("a, b, c 외\u00A01명", recipientsLine(listOf("a", "b", "c", "d")))
    }

    @Test fun targetRowNamesConditionKinds() {
        val two = DeleteConditions(recommendFilterEnabled = true, dateFilterEnabled = true).conditionLines("posting", false)
        assertEquals("갤러리 3개 · 조건 2개 · 추천\u00A0수·작성일".keepWords(), summaryText(DeleteTargetSummary(3, 5, two)))
        val many = DeleteConditions(recommendFilterEnabled = true, commentFilterEnabled = true, viewFilterEnabled = true,
            postContentFilterEnabled = true, postContentRegex = "광고").conditionLines("posting", true)
        assertEquals("추천\u00A0수·댓글\u00A0수…", conditionNames(many))
        assertEquals("추천\u00A0수·작성일 조건".keepWords(), tileConditionText(DeleteTargetSummary(3, 5, two)))
        assertEquals("야구 갤러리 · 조건 없음".keepWords(), summaryText(DeleteTargetSummary(1, 5, emptyList(), "야구 갤러리")))
        assertEquals("추천\u00A0수·댓글\u00A0수 외\u00A03개".keepWords(), tileConditionText(DeleteTargetSummary(3, 5, many)))
        // 이름 안에 "·"가 있어도 하나로 센다.
        val either = listOf("내 글에 단 댓글 또는 디시콘 댓글만 지워요", "최근 7일 안에 쓴 댓글만 지워요")
        assertEquals("내\u00A0글·디시콘\u00A0댓글 외\u00A01개".keepWords(), tileConditionText(DeleteTargetSummary(3, 5, either)))
        val comments = DeleteConditions(myPostFilterEnabled = true, commentContentFilterEnabled = true, commentContentRegex = "x",
            editedType = "comment", deleteNewestFirst = true).conditionLines("comment", false)
        assertEquals("내\u00A0글\u00A0댓글·내용…", conditionNames(comments))
        // 지울 글을 거르지 않는 "최근부터"는 개수에 넣지 않는다(설정 시트의 "조건 N개"와 같게).
        assertEquals("갤러리 3개 · 조건 2개 · 내\u00A0글\u00A0댓글·내용…".keepWords(), summaryText(DeleteTargetSummary(3, 5, comments)))
        assertEquals("최근부터", conditionNames(listOf("최근 댓글부터 지워요")))
        assertEquals("작성일", conditionNames(listOf("최근 7일 안에 쓴 댓글만 지워요")))
    }

    @Test fun fastStartWarnsThatNewestFirstIsSlow() {
        // 조건 문장이 바뀌면 안내가 조용히 사라지므로 실제 문장으로 본다.
        val on = DeleteConditions(deleteNewestFirst = true, dateFilterEnabled = true, dateRecentOnly = true)
        val posts = on.copy(editedType = "posting").conditionLines("posting", false)
        val comments = on.copy(editedType = "comment").conditionLines("comment", false)
        assertEquals("최근 글부터라 느려요\n다 지울 거면 꺼 주세요", newestFirstSlowNotice(posts))
        assertEquals("최근 댓글부터라 느려요\n다 지울 거면 꺼 주세요", newestFirstSlowNotice(comments))
        assertEquals("최근 글·댓글부터라 느려요\n다 지울 거면 꺼 주세요", newestFirstSlowNotice(posts + comments))
        assertNull(newestFirstSlowNotice(on.copy(editedType = "posting", deleteNewestFirst = false).conditionLines("posting", true)))
    }

    @Test fun directStartEstimateUsesTwoCaptchaSpeed() {
        // 시간 덩어리("예상 약 2시간")는 띄어쓰기도 줄바꿈 안 되는 칸으로 바꿔 한 줄에 둔다.
        assertEquals("삭제 대상 최대 3,600개".keepWords() + "\n" + "예상\u00A0약\u00A02시간".keepWords() + "\n" + "(캡챠를 직접 풀면 더 걸려요)".keepWords(),
            directEstimateText(3_600 to true, twoCaptchaConfigured = false))
        assertEquals("삭제 대상 900개".keepWords() + "\n" + "예상\u00A0약\u00A030분".keepWords(), directEstimateText(900 to false, twoCaptchaConfigured = true))
        // 조건 카드가 "조건 때문에 절반"이라 한 대상은 시간당 900개로 센다: 1,800개 중 900개가 절반 속도면 30분 + 1시간.
        assertEquals("삭제 대상 1,800개".keepWords() + "\n" + "예상\u00A0약\u00A01시간\u00A030분".keepWords(),
            directEstimateText(1_800 to false, twoCaptchaConfigured = true, halvedCount = 900))
        // 갤러리를 일부만 고르면 계정 전체 수를 지울 개수처럼 보이지 않는다.
        assertEquals("삭제 대상 고른 갤러리 글만".keepWords() + "\n" + "예상\u00A0최대\u00A0약\u00A030분".keepWords(),
            directEstimateText(900 to true, twoCaptchaConfigured = true, subset = deleteScopeTitle(DeleteScope(someGalleries = true, filtered = false), null)))
        // 한쪽이 전체면 줄여 말하지 않는다.
        val all = DeleteScope(someGalleries = false, filtered = false)
        val some = DeleteScope(someGalleries = true, filtered = true)
        val matching = DeleteScope(someGalleries = false, filtered = true)
        assertEquals("고른 갤러리 글·댓글만", deleteScopeTitle(some, some))
        assertEquals("글 일부·댓글 전체", deleteScopeTitle(some, all))
        assertEquals("글 전체·댓글 일부", deleteScopeTitle(all, matching))
        assertEquals("글·댓글 일부", deleteScopeTitle(matching, some))
        assertEquals("조건에 맞는 댓글만", deleteScopeTitle(null, matching))
        assertNull(deleteScopeTitle(all, all))
        assertNull(deleteScopeTitle(all, null))
        assertNull(directEstimateText(0 to false, false))
        assertNull(directEstimateText(null, false))
    }

    @Test fun cleanerBandShowsPercentAndDeletedCount() {
        assertEquals("초고속 삭제 42% · 1,234개 지움 ›", proxyBandText(job(status = "running", progress = 0.42f, deleted = 1_234)))
        assertEquals("초고속 삭제 대기 중 ›", proxyBandText(job(status = "queued")))
        // 중단 뒤 정산을 기다리면 3줄·시작 버튼과 같게 "마무리 중".
        assertEquals("초고속 삭제 마무리 중 ›", proxyBandText(job(status = "cancelled", consumed = null)))
        // 중단을 요청해 러너가 멈추는 중이면 진행 창 제목과 같은 "중단하는 중".
        assertEquals("초고속 삭제 중단하는 중 ›", proxyBandText(job(status = "running").copy(cancelRequested = true)))
    }

    @Test fun ledgerLabelsAndLongDurations() {
        assertEquals("삭제에 씀", creditLedgerKindLabel("reserve"))
        assertEquals("돌려받음", creditLedgerKindLabel("refund"))
        assertEquals("충전", creditLedgerKindLabel("charge"))
        assertEquals("조정", creditLedgerKindLabel("adjust"))
        assertEquals("약 2.3일", formatQuoteDuration(55L * 3_600 + 30 * 60))
        assertEquals("약 2일", formatQuoteDuration(48L * 3_600))
        assertEquals("8시간 30분", formatQuoteDuration(8L * 3_600 + 30 * 60))
    }
}

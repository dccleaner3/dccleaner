package com.dccleaner.app.ui.proxy

import com.dccleaner.app.platform.codePointLength
import com.dccleaner.app.platform.takeCodePoints
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FastReviewRulesTest {
    @Test fun asksOnlyOnceAfterAFinishedJobThatDeletedSomething() {
        assertTrue(shouldAskFastReview(asked = false, status = "completed", deletedCount = 1))
        assertFalse(shouldAskFastReview(asked = true, status = "completed", deletedCount = 1))
        assertFalse(shouldAskFastReview(asked = false, status = "completed", deletedCount = 0))
        assertFalse(shouldAskFastReview(asked = false, status = "running", deletedCount = 100))
        assertFalse(shouldAskFastReview(asked = false, status = "failed", deletedCount = 100))
        assertFalse(shouldAskFastReview(asked = false, status = "cancelled", deletedCount = 100))
    }

    @Test fun onlyAFinalServerRefusalStopsAsking() {
        assertTrue(reviewRejectedForGood("review_not_allowed"))
        assertTrue(reviewRejectedForGood("invalid_rating"))
        // 연결 실패, 서버 오류, 후기 함수가 아직 없는 서버, 로그인 풀림은 다음에 다시 묻는다.
        assertFalse(reviewRejectedForGood("network"))
        assertFalse(reviewRejectedForGood("http_500"))
        assertFalse(reviewRejectedForGood("server_upgrade_required"))
        assertFalse(reviewRejectedForGood("not_authenticated"))
    }

    @Test fun starsSaveAtOnceAndOnlyRetryableFailuresLetYouTapAgain() {
        assertEquals(FastReviewStep.Body, stepAfterRating(null))
        assertEquals(FastReviewStep.Thanks, stepAfterRating("review_not_allowed"))
        assertEquals(FastReviewStep.Thanks, stepAfterRating("invalid_rating"))
        assertEquals(FastReviewStep.Stars, stepAfterRating("network"))
        assertEquals(FastReviewStep.Stars, stepAfterRating("server_upgrade_required"))
    }

    @Test fun aFailedLineStaysUnlessTheServerCannotTakeIt() {
        assertEquals(FastReviewStep.Thanks, stepAfterReviewBody(null))
        // 한마디 함수가 없는 이전 서버·후기 없음은 칸을 숨기고 "고마워요"만.
        assertEquals(FastReviewStep.Thanks, stepAfterReviewBody("server_upgrade_required"))
        assertEquals(FastReviewStep.Thanks, stepAfterReviewBody("review_not_found"))
        assertEquals(FastReviewStep.Body, stepAfterReviewBody("network"))
        assertEquals(FastReviewStep.Body, stepAfterReviewBody("http_500"))
        assertEquals(FastReviewStep.Body, stepAfterReviewBody("not_authenticated"))
    }

    @Test fun reviewLinesAreCutByCharactersLikeTheServer() {
        val line = "가".repeat(59) + "😀" + "끝"
        assertEquals(61, line.codePointLength())
        assertEquals("가".repeat(59) + "😀", line.takeCodePoints())
        assertEquals("가".repeat(59), ("가".repeat(59) + "😀").takeCodePoints(59))
        assertEquals("짧음", "짧음".takeCodePoints())
        // 짝 없는 반쪽 글자는 한 글자로 센다.
        assertEquals("\uD83D", "\uD83Dx".takeCodePoints(1))
    }
}

package com.dccleaner.app.model

import androidx.compose.runtime.Immutable
import kotlin.math.ceil
import kotlin.math.roundToInt

@Immutable
data class ProxyCleanerPricing(
    val baseUnitPrice: Double,
    val minimumPrice: Int,
    val deletionsPerSecond: Double,
    val tiers: List<ProxyCleanerPricingTier>,
    val kakaoOpenChatUrl: String
)

@Immutable
data class ProxyCleanerPricingTier(
    val minCount: Int,
    val maxCount: Int?,
    val unitPriceMultiplier: Double,
    val fixedPrice: Int? = null
)

@Immutable
data class ProxyCleanerQuote(
    val totalCount: Int,
    val originalPrice: Int,
    val finalPrice: Int,
    val discountPercent: Int,
    val estimatedSeconds: Long,
    /** Preview only. Purchases use the server's confirmed count and payment amount. */
    val creditedCount: Long
)

fun ProxyCleanerPricing.calculateQuote(postCount: Int, commentCount: Int): ProxyCleanerQuote {
    val totalCount = (postCount.coerceAtLeast(0).toLong() + commentCount.coerceAtLeast(0))
        .coerceAtMost(Int.MAX_VALUE.toLong())
        .toInt()
    val calculatedPrice = tiers.sumOf { tier ->
        if (totalCount < tier.minCount) {
            0.0
        } else {
            val tierEnd = minOf(totalCount, tier.maxCount ?: totalCount)
            val countInTier = (tierEnd - tier.minCount + 1).coerceAtLeast(0)
            tier.fixedPrice?.toDouble() ?: countInTier * baseUnitPrice * tier.unitPriceMultiplier
        }
    }
    // 서버 _deletion_quote와 같다: 원 단위로 올린 뒤 100원 미만 절사, 최소 결제액 아래로는 내리지 않는다.
    val finalPrice = (ceil(calculatedPrice.coerceAtLeast(minimumPrice.toDouble())).toInt() / 100 * 100)
        .coerceAtLeast(minimumPrice)
    val originalPrice = ceil(totalCount * baseUnitPrice).toInt()
    val discountPercent = if (originalPrice > 0 && finalPrice < originalPrice) {
        ((1.0 - finalPrice.toDouble() / originalPrice) * 100).roundToInt().coerceIn(0, 100)
    } else {
        0
    }
    val estimatedSeconds = if (totalCount == 0 || deletionsPerSecond <= 0.0) {
        0L
    } else {
        ceil(totalCount / deletionsPerSecond).toLong()
    }
    val creditedCount = if (totalCount == 0) 0L else if (calculatedPrice < minimumPrice && baseUnitPrice > 0) {
        maxOf(totalCount.toLong(), kotlin.math.floor(minimumPrice / baseUnitPrice + 1e-7).toLong())
    } else totalCount.toLong()
    return ProxyCleanerQuote(totalCount, originalPrice, finalPrice, discountPercent, estimatedSeconds, creditedCount)
}

/** 대량 할인 안내(충전 탭). */
const val BULK_PRICE_NOTE = "많이 지울수록 싸져요"

/**
 * 충전 탭 금액 아래 줄. 대량 할인이 붙으면 "많이 지울수록 싸져요 · 1개당 약 0.06원", 없으면 "1개당 약 0.1원".
 * 기간 세일처럼 읽히는 "정가·N% 할인"은 쓰지 않는다(운영자 2026-11-25). 1개당 가격은 줄이 바뀌어도 갈라지지 않게 붙인다.
 * 1개당 가격은 실제로 내는 금액 ÷ 충전되는 개수(최소 결제로 더 받는 개수 포함). 충전 개수가 없으면 null.
 */
fun priceBreakdownText(originalPrice: Int, finalPrice: Int, discountPercent: Int, creditedCount: Long): String? {
    if (creditedCount <= 0 || finalPrice <= 0) return null
    val unit = "1개당\u00A0약\u00A0${formatUnitPrice(finalPrice.toDouble() / creditedCount)}"
    return if (discountPercent > 0 && originalPrice > finalPrice) "$BULK_PRICE_NOTE · $unit" else unit
}

/**
 * 초고속 금액·충전 개수의 기준(사용자 2026-11-26): 계정 전체 글·댓글 수에서 남은 초고속 잔고를 뺀 개수.
 * 고른 종류·이번 작업의 남은 개수가 아니라 늘 계정 전체다. 잔고는 댓글에서 먼저 빼고, 잔고가 더 많으면 0·0.
 */
fun fastBudgetCounts(accountPosts: Int, accountComments: Int, balance: Long?): Pair<Int, Int> {
    val posts = accountPosts.coerceAtLeast(0)
    val comments = accountComments.coerceAtLeast(0)
    if (balance == null || balance <= 0) return posts to comments
    return shortfallChargeCounts(posts, comments, balance) ?: (0 to 0)
}

/**
 * 미리 채운 글·댓글 수에서 남은 삭제 개수 [balance]만큼 뺀 (게시글, 댓글).
 * 값은 합계로만 쓰이므로 댓글 칸에서 먼저 빼고 모자라면 게시글 칸에서 뺀다. 남은 개수가 없거나 이미 충분하면 null.
 */
fun shortfallChargeCounts(postCount: Int, commentCount: Int, balance: Long?): Pair<Int, Int>? {
    val posts = postCount.coerceAtLeast(0)
    val comments = commentCount.coerceAtLeast(0)
    if (balance == null || balance <= 0 || balance >= posts.toLong() + comments) return null
    val fromComments = minOf(balance, comments.toLong()).toInt()
    return (posts - (balance - fromComments).toInt()) to (comments - fromComments)
}

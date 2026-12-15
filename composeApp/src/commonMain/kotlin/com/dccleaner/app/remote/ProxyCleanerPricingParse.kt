package com.dccleaner.app.remote

import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.model.ProxyCleanerPricingTier
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 초고속 가격 파일(앱·아이폰 사파리판이 같은 것을 받는다). */
internal const val PROXY_PRICING_URL =
    "https://raw.githubusercontent.com/dccleaner3/dccleaner/main/pricing.json"
internal const val PROXY_PRICING_MAX_LENGTH = 32 * 1024

/** 형식이 틀리면 null. */
internal fun parseProxyCleanerPricing(response: String): ProxyCleanerPricing? = runCatching {
    val json = Json.parseToJsonElement(response).jsonObject
    val tiers = json["tiers"]?.jsonArray?.map { element ->
        val tier = element.jsonObject
        ProxyCleanerPricingTier(
            minCount = tier["minCount"]?.jsonPrimitive?.intOrNull ?: return null,
            maxCount = tier["maxCount"]?.jsonPrimitive?.contentOrNull?.toIntOrNull(),
            unitPriceMultiplier = tier["unitPriceMultiplier"]?.jsonPrimitive?.doubleOrNull
                ?: return null,
            fixedPrice = tier["fixedPrice"]?.jsonPrimitive?.intOrNull
        )
    }.orEmpty()
    val baseUnitPrice = json["baseUnitPrice"]?.jsonPrimitive?.doubleOrNull ?: return null
    val minimumPrice = json["minimumPrice"]?.jsonPrimitive?.intOrNull ?: return null
    val deletionsPerSecond = json["deletionsPerSecond"]?.jsonPrimitive?.doubleOrNull ?: return null
    val kakaoOpenChatUrl = json["kakaoOpenChatUrl"]?.jsonPrimitive?.contentOrNull
        ?.takeIf { it.startsWith("https://open.kakao.com/") }
        .orEmpty()
    if (baseUnitPrice <= 0.0 || minimumPrice < 0 || deletionsPerSecond <= 0.0) return null
    val sortedTiers = tiers.sortedBy(ProxyCleanerPricingTier::minCount)
    if (sortedTiers.isEmpty() || sortedTiers.first().minCount != 1 || sortedTiers.last().maxCount != null ||
        sortedTiers.any {
            it.minCount < 1 || it.unitPriceMultiplier < 0.0 ||
                (it.maxCount != null && it.maxCount < it.minCount) ||
                (it.fixedPrice != null && it.fixedPrice < 0)
        } || sortedTiers.zipWithNext().any { (current, next) ->
            current.maxCount == null || next.minCount != current.maxCount + 1
        }
    ) return null
    ProxyCleanerPricing(
        baseUnitPrice,
        minimumPrice,
        deletionsPerSecond,
        sortedTiers,
        kakaoOpenChatUrl
    )
}.getOrNull()

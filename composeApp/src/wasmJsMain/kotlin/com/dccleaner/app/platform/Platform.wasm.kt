package com.dccleaner.app.platform

import androidx.compose.runtime.Composable
import com.dccleaner.app.model.ProxyCleanerException
import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.proxy.webProxyFetch
import com.dccleaner.app.remote.PROXY_PRICING_MAX_LENGTH
import com.dccleaner.app.remote.PROXY_PRICING_URL
import com.dccleaner.app.remote.parseProxyCleanerPricing
import com.dccleaner.app.model.RemoteBannerConfig
import com.dccleaner.app.remote.REMOTE_BANNER_MAX_LENGTH
import com.dccleaner.app.remote.REMOTE_BANNER_URL
import com.dccleaner.app.remote.parseRemoteBanner
import com.dccleaner.app.web.webCrossRequest
import kotlinx.coroutines.withTimeoutOrNull

// 아이폰 사파리는 휴대폰 화면 배치를 쓴다.
actual val currentPlatform: RuntimePlatform = RuntimePlatform(PlatformFamily.Android, "iPhone Safari", "페이지를 새로고침해 주세요.")
// 앱처럼 UUID(서버 충전 신청 p_request_id가 uuid 열이라 다른 모양은 거절된다).
actual fun generateDeleteTaskId(): String = randomUuid()
actual fun currentTimeMillis(): Long = nowMillis().toLong()
/** 앱과 같은 공지 띠 파일을 Userscripts 요청으로 받는다(앱처럼 연결 5초·읽기 5초 → 합쳐 10초). 링크는 https만(누른 순간 새 탭으로 연다). */
actual suspend fun fetchRemoteBannerConfig(localJson: String?): RemoteBannerConfig? {
    val reply = withTimeoutOrNull(APP_FETCH_TIMEOUT_MILLIS) {
        webCrossRequest("GET", REMOTE_BANNER_URL, mapOf("Accept" to "application/json", "Cache-Control" to "no-cache"))
    }
    if (reply?.status == 404) return null // 파일을 지워 공지를 내렸다.
    check(reply != null && reply.status in 200..299) { "공지를 받지 못했어요" }
    return reply.takeIf { it.text.isNotBlank() && it.text.length <= REMOTE_BANNER_MAX_LENGTH }
        ?.let { parseRemoteBanner(it.text) }
        ?.let { banner -> banner.copy(actionUrl = banner.actionUrl?.takeIf { it.startsWith("https://") }) }
}

/** 앱 가격·공지 파일 받기의 연결 5초 + 읽기 5초. 사파리는 둘을 나눌 수 없어 합쳐 끊는다. */
private const val APP_FETCH_TIMEOUT_MILLIS = 10_000L

/**
 * 아이폰 사파리판 초고속 가격: 앱과 같은 가격 파일·같은 계산. 아이폰만 가격을 달리하려면 여기 한 곳에서 바꾼다
 * (충전 금액은 서버가 정하므로 서버 가격도 같이 바꿔야 한다). 못 받거나 형식이 틀리면 null(앱과 같다).
 */
actual suspend fun fetchProxyCleanerPricing(): ProxyCleanerPricing? = try {
    withTimeoutOrNull(APP_FETCH_TIMEOUT_MILLIS) { webProxyFetch(PROXY_PRICING_URL, emptyMap(), null) }
        ?.takeIf { it.code in 200..299 && it.text.isNotBlank() && it.text.length <= PROXY_PRICING_MAX_LENGTH }
        ?.let { parseProxyCleanerPricing(it.text) }
} catch (_: ProxyCleanerException) {
    null
}

private fun nowMillis(): Double = js("Date.now()")
private fun randomUuid(): String = js("crypto.randomUUID()")

@Composable
actual fun FullScreenDialogWindow() = Unit

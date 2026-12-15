package com.dccleaner.app.remote

import com.dccleaner.app.model.ProxyCleanerPricing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI

object ProxyCleanerPricingFetcher {
    /** 가격 파일을 못 받거나 형식이 틀리면 null. 앱에 내장 가격은 두지 않는다. */
    suspend fun fetchRemote(): ProxyCleanerPricing? = withContext(Dispatchers.IO) {
        val connection = URI(PROXY_PRICING_URL).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Cache-Control", "no-cache")
        connection.setRequestProperty("User-Agent", "DCCleaner")

        try {
            if (connection.responseCode !in 200..299) return@withContext null
            if (connection.contentLengthLong > PROXY_PRICING_MAX_LENGTH) return@withContext null
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            if (response.isBlank() || response.length > PROXY_PRICING_MAX_LENGTH) null else parse(response)
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    internal fun parse(response: String): ProxyCleanerPricing? = parseProxyCleanerPricing(response)
}

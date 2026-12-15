package com.dccleaner.app.remote

import com.dccleaner.app.model.RemoteBannerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI

private const val MAX_RESPONSE_LENGTH = REMOTE_BANNER_MAX_LENGTH

object RemoteBannerFetcher {
    suspend fun fetchRemote(): RemoteBannerConfig? = withContext(Dispatchers.IO) {
        val connection = URI(REMOTE_BANNER_URL).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Cache-Control", "no-cache")
        connection.setRequestProperty("User-Agent", "DCCleaner")

        try {
            if (connection.responseCode !in 200..299) return@withContext null
            if (connection.contentLengthLong > MAX_RESPONSE_LENGTH) return@withContext null
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            if (response.length > MAX_RESPONSE_LENGTH) return@withContext null
            if (response.isBlank()) return@withContext null
            parse(response)
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    internal fun parse(response: String): RemoteBannerConfig? = parseRemoteBanner(response)
}

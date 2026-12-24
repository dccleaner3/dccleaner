package com.dccleaner.app.remote

import com.dccleaner.app.model.RemoteBannerConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

private const val MAX_RESPONSE_LENGTH = REMOTE_BANNER_MAX_LENGTH

object RemoteBannerFetcher {
    /** 공지가 없으면 null. 받지 못했으면 던진다(떠 있던 공지를 지우지 않게). */
    suspend fun fetchRemote(): RemoteBannerConfig? = withContext(Dispatchers.IO) {
        val connection = URI(REMOTE_BANNER_URL).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Cache-Control", "no-cache")
        connection.setRequestProperty("User-Agent", "DCCleaner")

        try {
            if (connection.responseCode == 404) return@withContext null // 파일을 지워 공지를 내렸다.
            if (connection.responseCode !in 200..299) throw IOException("공지 응답 ${connection.responseCode}")
            if (connection.contentLengthLong > MAX_RESPONSE_LENGTH) return@withContext null
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            if (response.length > MAX_RESPONSE_LENGTH) return@withContext null
            if (response.isBlank()) return@withContext null
            parse(response)
        } finally {
            connection.disconnect()
        }
    }

    internal fun parse(response: String): RemoteBannerConfig? = parseRemoteBanner(response)
}

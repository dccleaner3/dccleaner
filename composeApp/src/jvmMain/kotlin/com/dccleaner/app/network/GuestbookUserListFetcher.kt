package com.dccleaner.app.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.net.URI
import java.util.concurrent.TimeUnit

object GuestbookUserListFetcher {
    /** 명단 사이트를 읽는 이름. 아이폰판(WebGuestbook fetchGuestbookUserList)도 같은 이름을 보낸다. */
    const val USER_AGENT = "DCCleaner"

    // HttpURLConnection과 달리 http → https 넘겨주기(301)도 따라간다. 로그인 쿠키는 달지 않는다.
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(10, TimeUnit.SECONDS).build()
    }

    suspend fun fetch(url: String): String = withContext(Dispatchers.IO) {
        val trimmed = url.trim()
        val scheme = URI(trimmed).scheme?.lowercase()
        require(scheme == "https" || scheme == "http") {
            "http 또는 https 링크만 사용할 수 있어요."
        }

        fetchFirst(listUrlCandidates(trimmed), ::fetchOnce)
    }

    internal fun fetchFirst(candidates: List<String>, load: (String) -> String): String {
        // 안드로이드(targetSdk 28+)는 http 요청을 넘겨주기(301)를 받기 전에 막으므로 https로 먼저 해 본다.
        var firstError: Exception? = null
        for (candidate in candidates) {
            try {
                return load(candidate)
            } catch (e: Exception) {
                // 같은 사이트라 http로 또 물으면 더 막힌다. 부른 쪽이 쉬었다 다시 한다. 503은 https만 고장일 수 있어 http도 해 본다.
                if (e is ListSiteBusyException && e.status == 429) throw e
                if (firstError == null || e is ListSiteBusyException) firstError = e
            }
        }
        throw firstError!!
    }

    /** http 주소면 https 주소를 먼저, 그다음 원래 주소. */
    internal fun listUrlCandidates(url: String): List<String> =
        if (url.startsWith("http://", ignoreCase = true)) listOf("https://" + url.substring("http://".length), url) else listOf(url)

    internal fun fetchOnce(url: String): String {
        val request = Request.Builder().url(url)
            .header("Accept", "text/plain,text/html,*/*")
            .header("User-Agent", USER_AGENT)
            .build()
        return client.newCall(request).execute().use { response ->
            if (isListSiteBusy(response.code)) throw ListSiteBusyException(response.code)
            if (!response.isSuccessful) {
                error("유저 리스트를 불러오지 못했어요. (${response.code})")
            }
            extractUserListText(response.body.string()).takeIf { it.isNotBlank() }
                ?: error("링크에서 유저 ID를 찾지 못했어요.")
        }
    }

    internal fun extractUserListText(response: String): String {
        val preText = Jsoup.parse(response).selectFirst("pre")?.wholeText()
        val source = preText ?: response
        return source.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }
}

package com.dccleaner.app.dm

import java.net.InetAddress
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Call
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/** 디엠 링크 미리보기. 로그인 쿠키가 없는 따로 만든 연결로만 읽는다. */
internal class LinkReader(builder: OkHttpClient.Builder = OkHttpClient.Builder()) {
    private val client = builder.followRedirects(false).dns(OutsideOnly).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun title(url: String): String? = if (youtubeId(url) != null)
        // 유튜브 페이지는 제목이 640KB 뒤에 있어 무겁다. 제목만 주는 주소를 쓴다.
        get("https://www.youtube.com/oembed?format=json&url=" + URLEncoder.encode(url, "UTF-8"), TITLE_MILLIS) { bytes, _ -> Json.parseToJsonElement(bytes.decodeToString()).jsonObject["title"]?.jsonPrimitive?.contentOrNull }
    else get(url, TITLE_MILLIS) { bytes, type -> if (type.contains("html", ignoreCase = true)) pageTitle(String(bytes, charsetOf(bytes, type))) else null }

    suspend fun youtubeImage(id: String): ByteArray? = get("https://i.ytimg.com/vi/$id/mqdefault.jpg", IMAGE_MILLIS) { bytes, _ -> bytes }

    /** 이름 찾기처럼 중간에 못 끊는 일이 있어, 따로 돌리고 [millis]만 기다린다. */
    private suspend fun <T> get(url: String, millis: Long, read: (ByteArray, type: String) -> T?): T? {
        val running = AtomicReference<Call?>()
        val job = scope.async { runCatching { load(url, running, read) }.getOrNull() }
        return try { withTimeoutOrNull(millis) { job.await() } } finally { job.cancel(); running.get()?.cancel() }
    }

    private fun <T> CoroutineScope.load(url: String, running: AtomicReference<Call?>, read: (ByteArray, type: String) -> T?): T? {
        var next = url.toHttpUrlOrNull()
        repeat(MAX_HOPS) {
            // 짧은 주소가 디시나 집 안 기기로 넘기면 따라가지 않는다.
            val at = next?.takeIf { mayReadTitle(it.toString()) } ?: return null
            val call = client.newCall(Request.Builder().url(at).header("User-Agent", "Mozilla/5.0 (compatible; LinkPreview)").header("Accept-Language", "ko").build())
            call.timeout().timeout(IMAGE_MILLIS, TimeUnit.MILLISECONDS)
            running.set(call)
            ensureActive()
            call.execute().use { response ->
                if (response.isRedirect) next = response.header("Location")?.let(at::resolve)
                else {
                    if (!response.isSuccessful) return null
                    val source = response.body.source()
                    source.request(MAX_BYTES)
                    return read(source.buffer.readByteArray(minOf(source.buffer.size, MAX_BYTES)), response.header("Content-Type").orEmpty())
                }
            }
        }
        return null
    }

    /** 이름이 집 안이나 이 기기를 가리키면 붙지 않는다. */
    internal object OutsideOnly : Dns {
        override fun lookup(hostname: String) = Dns.SYSTEM.lookup(hostname).filterNot(::inside).ifEmpty { throw UnknownHostException(hostname) }
        fun inside(address: InetAddress): Boolean {
            val b = address.address
            return address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress || address.isAnyLocalAddress || address.isMulticastAddress ||
                b.size == 16 && b[0].toInt() and 0xfe == 0xfc || b.size == 4 && b[0].toInt() == 100 && b[1].toInt() and 0xc0 == 64
        }
    }

    companion object {
        private val CHARSET = Regex("charset\\s*=\\s*[\"']?([A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE)
        internal fun charsetOf(bytes: ByteArray, type: String) =
            (CHARSET.find(type) ?: CHARSET.find(String(bytes, 0, minOf(bytes.size, 4096), Charsets.ISO_8859_1)))?.let { runCatching { charset(it.groupValues[1]) }.getOrNull() } ?: Charsets.UTF_8
        private const val MAX_BYTES = 512 * 1024L
        private const val MAX_HOPS = 5
        private const val TITLE_MILLIS = 2_000L
        private const val IMAGE_MILLIS = 10_000L
    }
}

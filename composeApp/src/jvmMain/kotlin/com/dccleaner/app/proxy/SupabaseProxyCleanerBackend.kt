package com.dccleaner.app.proxy

import com.dccleaner.app.model.ProxyCleanerException
import com.dccleaner.app.platform.ProxyCleanerStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

private val JSON = "application/json".toMediaType()

/** 앱(안드로이드·PC)의 초고속 서버 연결: 규칙은 [SupabaseProxyBackendCore], 요청은 OkHttp. */
class SupabaseProxyCleanerBackend(
    storage: ProxyCleanerStorage,
    baseUrl: String = SUPABASE_URL,
    anonKey: String = SUPABASE_ANON_KEY,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
        .build()
) : SupabaseProxyBackendCore(storage, baseUrl, anonKey, Dispatchers.IO), AutoCloseable {

    override suspend fun request(url: String, headers: Map<String, String>, body: String?): ProxyHttpReply =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .apply {
                    headers.forEach { (name, value) -> header(name, value) }
                    if (body != null) post(body.toRequestBody(JSON)) else get()
                }
                .build()
            try {
                client.newCall(request).execute().use { response ->
                    ProxyHttpReply(response.code, response.body.string(), response.headers.getDate("Date")?.time)
                }
            } catch (_: IOException) {
                throw ProxyCleanerException("network")
            }
        }

    override fun canonicalUuid(id: String): String = java.util.UUID.fromString(id).toString()

    override suspend fun accountHashOf(userId: String): String = accountHash(userId)

    override suspend fun sealCredentials(userId: String, password: String): String =
        withContext(Dispatchers.Default) { CredentialEnvelope.seal(userId, password) }

    override fun isoInstant(epochMillis: Long): String = java.time.Instant.ofEpochMilli(epochMillis).toString()

    override val funnelPlatform: String get() = jvmFunnelPlatform

    override fun close() {
        cancelEvents()
        // 화면 재생성 중에도 NonCancellable 토큰 갱신/저장을 마치게 한다. 취소하면 기존 잔고 계정을 잃을 수 있다.
        // 연결을 닫을 때 TLS 종료 신호를 보내므로 네트워크를 쓴다. 화면이 닫힐 때(onDispose, 메인 스레드) 부르면
        // 안드로이드가 NetworkOnMainThreadException으로 앱을 죽이므로 따로 돈다(로그아웃 때 튕김, 2026-11-22).
        Thread {
            runCatching { client.connectionPool.evictAll() }
            client.dispatcher.executorService.shutdown()
        }.apply { isDaemon = true }.start()
    }
}

/** 서버와 같은 DC 계정 식별자: 소문자 아이디의 SHA-256 hex. 아이디 원문은 보내지 않는다. */
internal fun accountHash(userId: String): String =
    java.security.MessageDigest.getInstance("SHA-256").digest(userId.lowercase().toByteArray())
        .joinToString("") { "%02x".format(it) }

/** 하루 횟수에 붙이는 플랫폼. 서버 허용 목록과 같은 값이어야 한다. */
private val jvmFunnelPlatform: String by lazy {
    val os = System.getProperty("os.name").orEmpty().lowercase()
    when {
        "dalvik" in System.getProperty("java.vm.name").orEmpty().lowercase() -> "android"
        "win" in os -> "windows"
        "mac" in os -> "macos"
        else -> "other"
    }
}

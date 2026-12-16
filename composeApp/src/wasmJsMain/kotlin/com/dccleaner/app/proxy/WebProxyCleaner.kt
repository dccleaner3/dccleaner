package com.dccleaner.app.proxy

import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.AnnotatedString
import com.dccleaner.app.model.ProxyCleanerException
import com.dccleaner.app.platform.ProxyCleanerStorage
import kotlinx.browser.window
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.js.Promise
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

// 아이폰 사파리판(유저스크립트) 초고속 삭제: 서버 규칙은 앱과 같은 [SupabaseProxyBackendCore], 요청은 fetch,
// 암호화는 브라우저 WebCrypto, 토큰·설정은 Userscripts 저장소(디시 페이지 스크립트가 못 읽는다)에만 둔다.

@OptIn(ExperimentalTime::class)
internal actual fun isoToEpochMillis(iso: String): Long = Instant.parse(iso).toEpochMilliseconds()

@JsFun("""(ms) => { const d = new Date(ms); const p = n => String(n).padStart(2, '0');
  return d.getFullYear() + '.' + p(d.getMonth() + 1) + '.' + p(d.getDate()) + ' ' + p(d.getHours()) + ':' + p(d.getMinutes()) }""")
private external fun jsLocalMinute(ms: Double): String

internal actual fun ledgerTimestamp(iso: String): String =
    runCatching { jsLocalMinute(isoToEpochMillis(iso).toDouble()) }.getOrDefault(iso)

@JsFun("(a, i) => a[i]") private external fun jsAt(array: JsAny, index: Int): JsAny?

// 쿠키 없이(credentials: omit) 보낸다. 앱 OkHttp처럼 옮겨 가지 않고(redirect error) 35초에 끊는다. Date 머리는 서버가 열어 줄 때만 읽힌다.
@JsFun("""(url, headers, body) => fetch(url, { method: body === null ? 'GET' : 'POST', credentials: 'omit', cache: 'no-store',
    redirect: 'error', headers: JSON.parse(headers), body: body === null ? undefined : body,
    signal: typeof AbortSignal !== 'undefined' && AbortSignal.timeout ? AbortSignal.timeout(35000) : undefined })
  .then(r => r.text().then(t => { const d = Date.parse(r.headers.get('date') || ''); return [r.status, t, isNaN(d) ? -1 : d] }))
  .catch(e => [0, String(e && e.name || e), -1])""")
private external fun jsFetch(url: String, headers: String, body: String?): Promise<JsAny>

/** 다른 사이트 요청(Supabase·가격 파일, 둘 다 모든 출처 허용). 연결이 안 되면 ProxyCleanerException("network"). */
internal suspend fun webProxyFetch(url: String, headers: Map<String, String>, body: String?): ProxyHttpReply {
    val r = jsFetch(url, JsonObject(headers.mapValues { JsonPrimitive(it.value) }).toString(), body).await<JsAny>()
    val status = (jsAt(r, 0) as JsNumber).toInt()
    if (status == 0) throw ProxyCleanerException("network")
    val date = (jsAt(r, 2) as JsNumber).toDouble()
    return ProxyHttpReply(status, (jsAt(r, 1) as JsString).toString(), if (date < 0) null else date.toLong())
}

@JsFun("(text) => crypto.subtle.digest('SHA-256', new TextEncoder().encode(text)).then(b => Array.from(new Uint8Array(b), x => x.toString(16).padStart(2, '0')).join(''))")
private external fun jsSha256Hex(text: String): Promise<JsString>

/** 앱 accountHash와 같다: 소문자 아이디의 SHA-256 hex. */
internal suspend fun webAccountHash(userId: String): String = jsSha256Hex(userId.lowercase()).await<JsString>().toString()

// 앱 CredentialEnvelope와 같은 봉투: AES-256-GCM(12바이트 IV, 128비트 태그)으로 잠그고 그 키를 RSA-OAEP(SHA-256, MGF1 SHA-256)로 잠근다.
@JsFun("""(plain, spki) => (async () => {
  const b64 = buf => { let s = ''; const a = new Uint8Array(buf); for (let i = 0; i < a.length; i++) s += String.fromCharCode(a[i]); return btoa(s) };
  const der = Uint8Array.from(atob(spki), c => c.charCodeAt(0));
  const pub = await crypto.subtle.importKey('spki', der, { name: 'RSA-OAEP', hash: 'SHA-256' }, false, ['encrypt']);
  const aes = await crypto.subtle.generateKey({ name: 'AES-GCM', length: 256 }, true, ['encrypt']);
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const bytes = new TextEncoder().encode(plain);
  const c = await crypto.subtle.encrypt({ name: 'AES-GCM', iv: iv, tagLength: 128 }, aes, bytes);
  bytes.fill(0);
  const raw = new Uint8Array(await crypto.subtle.exportKey('raw', aes));
  const k = await crypto.subtle.encrypt({ name: 'RSA-OAEP' }, pub, raw);
  raw.fill(0);
  return JSON.stringify({ v: 1, k: b64(k), iv: b64(iv), c: b64(c) });
})()""")
private external fun jsSeal(plain: String, spki: String): Promise<JsString>

internal suspend fun webSealCredentials(userId: String, password: String, publicKey: String = SERVER_PUBLIC_KEY): String =
    jsSeal(buildJsonObject { put("id", userId); put("pw", password) }.toString(), publicKey).await<JsString>().toString()

/** 비밀을 두는 저장소. [get]은 못 읽으면 던진다(없음과 구분한다). [set]은 저장했으면 true. */
internal interface WebSecureStore {
    suspend fun get(key: String): String?
    suspend fun set(key: String, value: String): Boolean
}

// Userscripts 저장소 읽기. 못 읽으면 [false, null](없을 때 [true, null]과 구분한다), 권한 모드가 아니면 null.
@JsFun("(k) => window.__dccGM ? Promise.resolve(window.__dccGM.getValue(k, null)).then(v => [true, v == null ? null : String(v)], () => [false, null]) : Promise.resolve(null)")
private external fun jsGmGetStrict(key: String): Promise<JsAny?>
@JsFun("(k, v) => window.__dccGM ? Promise.resolve(window.__dccGM.setValue(k, v)).then(() => true, () => false) : Promise.resolve(false)")
private external fun jsGmSet(key: String, value: String): Promise<JsBoolean>

internal object GmSecureStore : WebSecureStore {
    override suspend fun get(key: String): String? {
        val r = jsGmGetStrict(key).await<JsAny?>() ?: error("Userscripts 저장소가 없어요")
        check((jsAt(r, 0) as JsBoolean).toBoolean()) { "Userscripts 저장소를 읽지 못했어요" }
        return (jsAt(r, 1) as? JsString)?.toString()
    }
    override suspend fun set(key: String, value: String): Boolean = jsGmSet(key, value).await<JsBoolean>().toBoolean()
}

/**
 * 초고속 저장소. 화면이 바로(동기로) 읽는 설정은 [load]로 한 번 읽어 두고 바꾸면 곧바로 적는다(못 적어도 화면은 그대로).
 * 갱신 토큰은 늘 저장소에서 새로 읽고 다 적을 때까지 기다린다([WebProxyCleanerBackend]): 다른 탭이 바꿨을 수 있고, 못 적으면 잔고 계정을 잃는다.
 */
internal class WebProxyCleanerStorage(private val store: WebSecureStore) : ProxyCleanerStorage {
    private val cache = mutableMapOf<String, String>()
    private val writes = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    suspend fun load() {
        for (key in listOf(CONSENT, SEEN_JOBS, REVIEW_ASKED, OPT_OUT, CHARGE_REQUEST)) {
            runCatching { store.get(key) }.getOrNull()?.let { cache[key] = it }
        }
    }

    suspend fun freshToken(): String? = store.get(TOKEN)?.ifBlank { null }
    suspend fun saveToken(token: String) = check(store.set(TOKEN, token)) { "Userscripts 저장소에 적지 못했어요" }

    // 토큰은 위 suspend 함수로만 다룬다(화면이 부르지 않는다).
    override fun readRefreshToken(): String? = error("freshToken()을 써요")
    override fun writeRefreshToken(token: String) = error("saveToken()을 써요")

    override fun hasConsent() = cache[CONSENT] == "1"
    override fun saveConsent() = put(CONSENT, "1")
    override fun seenFinishedJobId() = cache[SEEN_JOBS]?.ifBlank { null }
    override fun saveSeenFinishedJobId(jobId: String) = put(SEEN_JOBS, jobId)
    override fun fastReviewAsked() = cache[REVIEW_ASKED] == "1"
    override fun saveFastReviewAsked() = put(REVIEW_ASKED, "1")
    override fun fastOptOut() = cache[OPT_OUT] == "1"
    override fun saveFastOptOut(off: Boolean) = put(OPT_OUT, if (off) "1" else "")
    override fun chargeRequestId() = cache[CHARGE_REQUEST]?.ifBlank { null }
    override fun saveChargeRequestId(id: String?) = put(CHARGE_REQUEST, id.orEmpty())

    private fun put(key: String, value: String) {
        cache[key] = value
        // 부른 순서대로 저장소에 닿게 바로 보낸다.
        writes.launch(start = CoroutineStart.UNDISPATCHED) { runCatching { store.set(key, value) } }
    }

    private companion object {
        const val TOKEN = "dcc-fast-refresh-token"
        const val CONSENT = "dcc-fast-consent"
        const val SEEN_JOBS = "dcc-fast-seen-jobs"
        const val REVIEW_ASKED = "dcc-fast-review-asked"
        const val OPT_OUT = "dcc-fast-opt-out"
        const val CHARGE_REQUEST = "dcc-fast-charge-request"
    }
}

private val UUID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

internal class WebProxyCleanerBackend(
    private val webStorage: WebProxyCleanerStorage,
    baseUrl: String = SUPABASE_URL,
    anonKey: String = SUPABASE_ANON_KEY,
    private val http: suspend (String, Map<String, String>, String?) -> ProxyHttpReply = ::webProxyFetch,
    private val publicKey: String = SERVER_PUBLIC_KEY
) : SupabaseProxyBackendCore(webStorage, baseUrl, anonKey, Dispatchers.Default) {
    override suspend fun request(url: String, headers: Map<String, String>, body: String?): ProxyHttpReply =
        http(url, if (body != null) headers + ("Content-Type" to "application/json") else headers, body)

    override fun canonicalUuid(id: String): String = id.lowercase().also { require(UUID.matches(it)) { "UUID가 아니에요" } }
    override suspend fun accountHashOf(userId: String): String = webAccountHash(userId)
    override suspend fun sealCredentials(userId: String, password: String): String = webSealCredentials(userId, password, publicKey)
    override fun isoInstant(epochMillis: Long): String = jsIso(epochMillis.toDouble())
    // 서버 허용 목록(android·windows·macos·other)에 아이폰이 없어 other로 센다.
    override val funnelPlatform: String = "other"
    override val eventPlatform: String = "ios"
    override suspend fun readRefreshToken(): String? = webStorage.freshToken()
    override suspend fun writeRefreshToken(token: String) = webStorage.saveToken(token)
}

@JsFun("(ms) => new Date(ms).toISOString()") private external fun jsIso(ms: Double): String

@JsFun("(t) => { try { navigator.clipboard.writeText(t).catch(() => {}) } catch (e) {} }")
private external fun jsCopy(text: String)

/** 복사는 누른 그 순간에 navigator.clipboard로(사파리는 누름 안에서만 받는다). */
@Suppress("DEPRECATION")
internal object WebClipboard : ClipboardManager {
    override fun getText(): AnnotatedString? = null
    override fun setText(annotatedString: AnnotatedString) = jsCopy(annotatedString.text)
}

/** 링크(카카오톡 오픈채팅·도움말)는 새 탭으로 연다(갤로그 페이지와 앱을 그대로 둔다). */
internal object WebUriHandler : UriHandler {
    // 새 탭이 이 탭을 건드리지 못하게 이어 둔 참조를 끊는다(캡챠 탭과 같음).
    override fun openUri(uri: String) { window.open(uri, "_blank")?.opener = null }
}

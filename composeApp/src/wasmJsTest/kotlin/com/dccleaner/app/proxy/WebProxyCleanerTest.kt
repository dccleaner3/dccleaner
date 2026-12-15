package com.dccleaner.app.proxy

import com.dccleaner.app.model.PROXY_BALANCE_EXHAUSTED_MESSAGE
import com.dccleaner.app.model.ProxyCleanerException
import com.dccleaner.app.model.ProxyJobConfig
import com.dccleaner.app.ui.proxy.ProxyCleanerController
import com.dccleaner.app.ui.proxy.ProxyStartResult
import kotlinx.coroutines.await
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.js.Promise
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 메모리 저장소(Userscripts 저장소 대신). [failReads]면 읽기가 던진다. */
private class MemoryStore : WebSecureStore {
    val values = mutableMapOf<String, String>()
    var failReads = false
    var failWrites = false
    override suspend fun get(key: String): String? { check(!failReads); return values[key] }
    override suspend fun set(key: String, value: String): Boolean { if (failWrites) return false; values[key] = value; return true }
}

/**
 * 가짜 Supabase: 익명 가입·갱신 토큰 회전(쓴 토큰은 다시 못 씀)·잔고·충전 신청·작업. 사람 하나 = 사용자 코드 하나.
 * 실제 서버 규칙 중 이 흐름에 필요한 것만 흉내 낸다.
 */
private class FakeSupabase {
    private var nextId = 0
    val refreshOwner = mutableMapOf<String, String>()   // 살아 있는 갱신 토큰 → 사용자
    private val accessOwner = mutableMapOf<String, String>()
    val balance = mutableMapOf<String, Long>()
    var signups = 0
    var startBody: JsonObject? = null
    var lastStartHeaders: Map<String, String> = emptyMap()
    var jobStatus = "running"
    var jobMessage = ""
    var deleted = 0
    var reserved = 0L
    val requests = mutableListOf<String>()

    fun issue(user: String): String {
        val n = ++nextId
        refreshOwner["r$n"] = user
        accessOwner["a$n"] = user
        return """{"access_token":"a$n","refresh_token":"r$n","expires_in":3600}"""
    }

    suspend fun handle(url: String, headers: Map<String, String>, body: String?): ProxyHttpReply {
        val path = url.removePrefix("https://fake.test/")
        requests += path
        assertEquals("anon", headers["apikey"])
        if (body != null) assertEquals("application/json", headers["Content-Type"])
        val args = body?.let { Json.parseToJsonElement(it).jsonObject }
        if (path == "auth/v1/signup") { signups++; return ProxyHttpReply(200, issue("CODE${signups}"), null) }
        if (path == "auth/v1/token?grant_type=refresh_token") {
            val token = args!!["refresh_token"]!!.jsonPrimitive.content
            val user = refreshOwner.remove(token) ?: return ProxyHttpReply(400, """{"error_code":"refresh_token_already_used"}""", null)
            return ProxyHttpReply(200, issue(user), null)
        }
        if (path == "rest/v1/rpc/credit_purchase_activity") return ProxyHttpReply(200, """{"buyers_24h":0,"buyers_7d":0,"recent":[]}""", null)
        if (path == "rest/v1/rpc/bump_funnel" || path == "rest/v1/events") return ProxyHttpReply(204, "", null)
        val user = accessOwner[headers["Authorization"]?.removePrefix("Bearer ")] ?: return ProxyHttpReply(401, "{}", null)
        return when {
            path == "rest/v1/rpc/ensure_profile" -> ProxyHttpReply(200, "\"$user\"", null)
            path == "rest/v1/rpc/my_deletion_balance" -> ProxyHttpReply(200, (balance[user] ?: 0L).toString(), null)
            path.startsWith("rest/v1/deletion_ledger") -> ProxyHttpReply(200, "[]", null)
            path.startsWith("rest/v1/credit_purchases?") -> ProxyHttpReply(200, "[]", null)
            path == "rest/v1/rpc/create_credit_purchase" -> {
                val count = args!!["p_requested_count"]!!.jsonPrimitive.intOrNull!!
                // 실제 서버처럼 요청 ID가 uuid가 아니면 거절한다(schema.sql create_credit_purchase p_request_id uuid).
                val requestId = args["p_request_id"]?.jsonPrimitive?.content.orEmpty()
                if (!Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$").matches(requestId))
                    return ProxyHttpReply(400, """{"message":"invalid input syntax for type uuid"}""", null)
                ProxyHttpReply(200, """{"id":"0b3c7a52-6f0e-4a8e-9a77-5d1b2c3d4e5f","requested_count":$count,"credited_count":$count,""" +
                    """"amount_won":3000,"pricing_version":"v1","code":"K7Q3"}""", null)
            }
            path == "rest/v1/rpc/start_deletion_job" -> {
                startBody = args; lastStartHeaders = headers
                reserved = balance[user] ?: 0L
                balance[user] = 0L
                ProxyHttpReply(200, "\"job-1\"", null)
            }
            path.startsWith("rest/v1/jobs?") -> ProxyHttpReply(200, if (startBody == null) "[]" else
                """[{"id":"job-1","status":"$jobStatus","delete_type":"posting","reserved_count":$reserved,"deleted_count":$deleted,""" +
                    """"skipped_count":0,"failed_count":0,"progress":0.5,"galleries_done":0,"galleries_total":1,"current_gallery":"",""" +
                    """"speed_per_hour":0,"recent_speed_per_hour":0,"eta_seconds":0,"status_message":"$jobMessage","cancel_requested":false,""" +
                    """"error":null,"consumed_count":${if (jobStatus == "completed") deleted else null},"heartbeat_at":"2026-12-14T03:04:05.123456+00:00","config":{}}]""", null)
            else -> ProxyHttpReply(404, "{}", null)
        }
    }
}

private fun config() = ProxyJobConfig(
    galleries = listOf("programming"), deleteNewestFirst = false, deleteQuestionPosts = false,
    recommendFilterEnabled = false, minRecommendToKeep = 1, commentFilterEnabled = false, minCommentToKeep = 1,
    viewFilterEnabled = false, minViewToKeep = 1, postContentFilterEnabled = false, postContentRegex = "",
    commentContentFilterEnabled = false, commentContentRegex = "", myPostFilterEnabled = false,
    dcconOnlyFilterEnabled = false, dateFilterEnabled = false, minPostAgeDays = 0, excludedPostNumbers = emptyList(),
    recordGuestbookLog = false
)

// 시험용 RSA 열쇠 한 쌍을 만들어 [공개 키 base64, 비밀 키]를 준다. 봉투를 비밀 키로 열어 앱과 같은 모양인지 본다.
@JsFun("""() => crypto.subtle.generateKey({ name: 'RSA-OAEP', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: 'SHA-256' }, true, ['encrypt', 'decrypt'])
  .then(p => crypto.subtle.exportKey('spki', p.publicKey).then(s => { let t = ''; const a = new Uint8Array(s); for (let i = 0; i < a.length; i++) t += String.fromCharCode(a[i]); return [btoa(t), p.privateKey] }))""")
private external fun jsTestKeys(): Promise<JsAny>
@JsFun("(a, i) => a[i]") private external fun jsTestAt(a: JsAny, i: Int): JsAny
@JsFun("""(envelope, key) => (async () => {
  const e = JSON.parse(envelope); const d = s => Uint8Array.from(atob(s), c => c.charCodeAt(0));
  const raw = await crypto.subtle.decrypt({ name: 'RSA-OAEP' }, key, d(e.k));
  const aes = await crypto.subtle.importKey('raw', raw, 'AES-GCM', false, ['decrypt']);
  const plain = await crypto.subtle.decrypt({ name: 'AES-GCM', iv: d(e.iv) }, aes, d(e.c));
  return e.v + '|' + d(e.iv).length + '|' + new TextDecoder().decode(plain);
})()""")
private external fun jsTestOpen(envelope: String, key: JsAny): Promise<JsString>

class WebProxyCleanerTest {
    private fun backend(server: FakeSupabase, store: MemoryStore, key: String = SERVER_PUBLIC_KEY) =
        WebProxyCleanerStorage(store).let { it to WebProxyCleanerBackend(it, "https://fake.test", "anon", server::handle, key) }

    @Test fun accountHashMatchesTheAppSha256OfTheLowercasedId() = runTest {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", webAccountHash("abc"))
        assertEquals(webAccountHash("abc"), webAccountHash("ABC"))
    }

    @Test fun sealedCredentialsOpenWithTheServerKeyLikeTheApp() = runTest {
        val keys = jsTestKeys().await<JsAny>()
        val envelope = webSealCredentials("tester", "p@ss \"word\" 한글", (jsTestAt(keys, 0) as JsString).toString())
        assertEquals(setOf("v", "k", "iv", "c"), Json.parseToJsonElement(envelope).jsonObject.keys)
        assertEquals("1|12|{\"id\":\"tester\",\"pw\":\"p@ss \\\"word\\\" 한글\"}", jsTestOpen(envelope, jsTestAt(keys, 1)).await<JsString>().toString())
        // 실제 서버 공개 키도 읽힌다(모양만, 열 수는 없다).
        assertEquals(setOf("v", "k", "iv", "c"), Json.parseToJsonElement(webSealCredentials("a", "b")).jsonObject.keys)
    }

    @Test fun serverTimesReadLikeTheApp() {
        assertEquals(1_759_554_310_123L, isoToEpochMillis("2025-10-04T05:05:10.123456+00:00"))
        assertEquals(1_759_554_310_000L, isoToEpochMillis("2025-10-04T14:05:10+09:00"))
        assertEquals("garbage", ledgerTimestamp("garbage"))
        assertTrue(Regex("""\d{4}\.\d{2}\.\d{2} \d{2}:\d{2}""").matches(ledgerTimestamp("2026-10-04T05:05:10.123456+00:00")))
    }

    @Test fun noAccountUntilChargingThenTheSameAccountAfterReopening() = runTest {
        val server = FakeSupabase()
        val store = MemoryStore()
        val (storage, first) = backend(server, store)
        val controller = ProxyCleanerController(first, storage)
        // 충전 전에는 가입하지 않는다.
        controller.refresh()
        assertNull(controller.userCode)
        assertEquals(0L, controller.balance)
        assertEquals(0, server.signups)
        // 충전 신청에서 익명 계정을 만들고 갱신 토큰을 Userscripts 저장소에 둔다.
        val (purchase, error) = controller.createPurchase(5_000)
        assertNull(error, server.requests.joinToString(" / "))
        assertEquals("K7Q3", purchase!!.code)
        assertEquals("CODE1", controller.userCode)
        assertEquals(1, server.signups)
        val saved = store.values["dcc-fast-refresh-token"]!!
        assertTrue(saved in server.refreshOwner)
        // 운영자가 충전했다 → 페이지를 다시 열면(새 저장소·백엔드) 같은 계정·잔고.
        server.balance["CODE1"] = 5_000
        val (storage2, second) = backend(server, store)
        storage2.load()
        val reopened = ProxyCleanerController(second, storage2)
        reopened.refresh()
        assertEquals("CODE1", reopened.userCode)
        assertEquals(5_000L, reopened.balance)
        assertEquals(1, server.signups)
        // 서버가 토큰을 바꿨으면 새 토큰을 적어 둔다(옛 토큰은 이제 안 된다).
        assertNotEquals(saved, store.values["dcc-fast-refresh-token"])
        assertTrue(store.values["dcc-fast-refresh-token"] in server.refreshOwner)
    }

    @Test fun anotherTabsRotatedTokenIsReadFresh() = runTest {
        val server = FakeSupabase()
        val store = MemoryStore()
        store.values["dcc-fast-refresh-token"] = server.issue("CODE9").let { Json.parseToJsonElement(it).jsonObject["refresh_token"]!!.jsonPrimitive.content }
        val (_, tabA) = backend(server, store)
        val (_, tabB) = backend(server, store)
        assertEquals("CODE9", tabA.ensureUserCode())
        // A가 토큰을 바꾼 뒤에 B가 처음 읽어도 저장소의 새 토큰을 쓴다.
        assertEquals("CODE9", tabB.ensureUserCode())
        assertEquals(0, server.signups)
    }

    @Test fun unreadableStorageNeverSignsUpAgain() = runTest {
        val server = FakeSupabase()
        val store = MemoryStore().apply { failReads = true }
        val (_, backend) = backend(server, store)
        val e = assertFailsWith<ProxyCleanerException> { backend.createUserCode() }
        assertEquals("token_read_failed", e.code)
        assertEquals(0, server.signups)
    }

    @Test fun unsavedRotatedTokenIsReported() = runTest {
        val server = FakeSupabase()
        val store = MemoryStore().apply { failWrites = true }
        val (_, backend) = backend(server, store)
        assertEquals("token_storage_failed", assertFailsWith<ProxyCleanerException> { backend.createUserCode() }.code)
    }

    @Test fun startsPollsAndStopsWhenTheBalanceRunsOut() = runTest {
        val server = FakeSupabase()
        val store = MemoryStore()
        val keys = jsTestKeys().await<JsAny>()
        val (storage, backend) = backend(server, store, (jsTestAt(keys, 0) as JsString).toString())
        val controller = ProxyCleanerController(backend, storage)
        controller.createPurchase(5_000)
        server.balance["CODE1"] = 5_000
        controller.refresh()
        assertEquals(5_000L, controller.balance)

        val result = controller.submit("posting", config(), "MyId", "pw1")
        assertEquals(ProxyStartResult.Started, result)
        val body = server.startBody!!
        assertEquals("posting", body["p_delete_type"]!!.jsonPrimitive.content)
        assertEquals(webAccountHash("myid"), body["p_account_hash"]!!.jsonPrimitive.content)
        assertEquals("1|12|{\"id\":\"MyId\",\"pw\":\"pw1\"}",
            jsTestOpen(body["p_credentials"]!!.jsonPrimitive.content, jsTestAt(keys, 1)).await<JsString>().toString())
        assertFalse("pw1" in body.toString())
        assertEquals("running", controller.job!!.status)
        assertTrue(controller.hasActiveJob)

        // 서버가 다 쓰고 멈췄다 → 잔고 소진으로 끝(화면이 "일반 삭제로 이어서"를 보인다).
        server.deleted = 5_000
        server.jobStatus = "completed"
        server.jobMessage = PROXY_BALANCE_EXHAUSTED_MESSAGE
        controller.pollActiveJob()
        assertTrue(controller.job!!.stoppedByBalance)
        assertFalse(controller.hasActiveJob)
        assertEquals(0L, controller.balance)
    }

    @Test fun settingsSurviveReopeningAndStayOutOfTheTokenKey() = runTest {
        val store = MemoryStore()
        val storage = WebProxyCleanerStorage(store)
        storage.saveConsent(); storage.saveFastOptOut(true); storage.saveChargeRequestId("x1"); storage.saveSeenFinishedJobId("j1,j2")
        val again = WebProxyCleanerStorage(store).apply { load() }
        assertTrue(again.hasConsent()); assertTrue(again.fastOptOut())
        assertEquals("x1", again.chargeRequestId()); assertEquals("j1,j2", again.seenFinishedJobId())
        again.saveChargeRequestId(null); again.saveFastOptOut(false)
        val third = WebProxyCleanerStorage(store).apply { load() }
        assertNull(third.chargeRequestId()); assertFalse(third.fastOptOut()); assertFalse(third.fastReviewAsked())
        assertNull(store.values["dcc-fast-refresh-token"])
    }

    @Test fun badPurchaseIdIsRefusedBeforeAnyRequest() = runTest {
        val backend = WebProxyCleanerBackend(WebProxyCleanerStorage(MemoryStore()), "https://fake.test", "anon", { _, _, _ -> error("no request") })
        assertFailsWith<IllegalArgumentException> { backend.purchaseProgress("not-a-uuid") }
    }
}

package com.dccleaner.app.proxy

import com.dccleaner.app.model.CreditLedgerEntry
import com.dccleaner.app.model.CreditPurchase
import com.dccleaner.app.model.ProxyCleanerException
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.model.ProxyJobConfig
import com.dccleaner.app.model.PurchaseActivity
import com.dccleaner.app.model.RecentCreditPurchase
import com.dccleaner.app.platform.FastReview
import com.dccleaner.app.platform.FastReviewSummary
import com.dccleaner.app.platform.FunnelStep
import com.dccleaner.app.platform.ProxyCleanerBackend
import com.dccleaner.app.platform.ProxyCleanerStorage
import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.platform.takeCodePoints
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.concurrent.Volatile

const val SUPABASE_URL = "https://swmfyjvwrvpmtbvhtirc.supabase.co"
const val SUPABASE_ANON_KEY =
    "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InN3bWZ5anZ3cnZwbXRidmh0aXJjIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTExMDc5MjYsImV4cCI6MjEwNjY4MzkyNn0.He-DXWlk57fDf4FQsItHD9479CTBxBNFQ6itACH8Aq0"

/** 로그인 정보를 서버만 열 수 있게 잠그는 공개 키(RSA, X.509 DER base64). */
const val SERVER_PUBLIC_KEY =
    "MIIBojANBgkqhkiG9w0BAQEFAAOCAY8AMIIBigKCAYEAqh4tUDPO5bLSaUI5PM1UWova8rJzPQv8qsD9WAIZhQdxLEV/CP8QVWB87ziojghhvPtqVbDswKtmSP2WGixqZsJ5GVlO2rfi1GL9O0ZpqT+nqonNL1dx1C6c7sbETR9R/BDzHbtJvEzXcCDecpJm8herM78CNXqGDTBcyW6KJErV2x90JymNk8v3SUX3camfo5Xsose/4vjmC3ZU6G2EEGetrmhcSL2I9qZJNXFbkntMeGN5yfX5e1fM4FW8+SqZWDnu27rffHsVEdXELaX3LlOdhf9Dzf+bj1/FxOJ6wLP9cXUKKi3FBpXWeOQ95DISSovAdRl5vU9QnIpEwcKIvhyMAiS7b6UnoovMrblIAZatp66pJDK5pnL2ZvZkzKEQlwT/qsfLPuQRN0476TGML01egJsY07OytvjhMAld9YbZKXrZT0zxN8aI2AdftjNT7oz9GCjO/IGoVflfrijiaVwgAKdEq/DKtR0aAAIFkx8lx56ftIVhcl8dWlQzJja1AgMBAAE="

/** 서버 응답 하나. [serverDateMillis]는 Date 머리(모르면 null). */
class ProxyHttpReply(val code: Int, val text: String, val serverDateMillis: Long?)

/**
 * Talks to the proxy cleaner's Supabase project over plain REST. Deletion itself runs on the
 * operator's private server; this client only requests jobs and reads their rows.
 * 앱(OkHttp)과 아이폰 사파리판(fetch)이 같은 규칙을 쓰도록 요청 보내기·암호화·플랫폼 이름만 플랫폼이 채운다.
 */
abstract class SupabaseProxyBackendCore(
    protected val storage: ProxyCleanerStorage,
    private val baseUrl: String,
    private val anonKey: String,
    private val ioDispatcher: CoroutineDispatcher
) : ProxyCleanerBackend {
    /** [headers]를 실어 [url]로 보낸다([body]가 있으면 JSON POST, 없으면 GET). 연결이 안 되면 ProxyCleanerException("network"). */
    protected abstract suspend fun request(url: String, headers: Map<String, String>, body: String?): ProxyHttpReply
    /** UUID 모양이면 표준 글자로, 아니면 IllegalArgumentException. */
    protected abstract fun canonicalUuid(id: String): String
    /** 서버와 같은 DC 계정 식별자: 소문자 아이디의 SHA-256 hex. */
    protected abstract suspend fun accountHashOf(userId: String): String
    protected abstract suspend fun sealCredentials(userId: String, password: String): String
    protected abstract fun isoInstant(epochMillis: Long): String
    /** 하루 횟수에 붙이는 플랫폼. 서버 허용 목록과 같은 값이어야 한다. */
    protected abstract val funnelPlatform: String
    /** 초고속 이벤트에 붙이는 기기 종류. 이벤트 칸은 허용 목록이 없어 아이폰을 따로 적을 수 있다. */
    protected open val eventPlatform: String get() = funnelPlatform
    /** Returns null only when no token was ever saved; throws when secure storage can't be read. */
    protected open suspend fun readRefreshToken(): String? = withContext(ioDispatcher) { storage.readRefreshToken() }
    protected open suspend fun writeRefreshToken(token: String) = withContext(ioDispatcher) { storage.writeRefreshToken(token) }

    private val sessionMutex = Mutex()
    private var accessToken: String? = null
    private var accessTokenExpiresAt = 0L
    private val eventScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    override suspend fun ensureUserCode(): String = rpc("ensure_profile").stringValue()

    override suspend fun createUserCode(): String =
        send("rest/v1/rpc/ensure_profile", JsonObject(emptyMap()), allowSignup = true).stringValue()

    override suspend fun balance(): Long = rpc("my_deletion_balance").jsonPrimitive.content.toLongOrNull()
        ?.takeIf { it >= 0 } ?: throw ProxyCleanerException("invalid_server_response")

    override suspend fun createPurchase(requestedCount: Int, requestId: String): CreditPurchase {
        require(requestedCount > 0)
        val purchase = rpc("create_credit_purchase", buildJsonObject {
            put("p_requested_count", requestedCount)
            put("p_request_id", requestId)
        }).jsonObject.toCreditPurchase().onDeviceClock()
        if (purchase.requestedCount != requestedCount) throw ProxyCleanerException("invalid_server_response")
        return purchase
    }

    /**
     * 서버 시계 − 기기 시계(서버 응답의 Date 헤더로 잰다, 초 단위라 1초쯤 어긋난다). 모르면 0으로 본다.
     * 기기 시계가 빠르면 서버가 아직 받아 주는 신청을 앱이 먼저 만료로 보고 새 신청을 만들게 했다(유효한 신청 둘이면 운영자 폰 자동 충전이 멈춘다).
     */
    @Volatile private var clockOffsetMillis = 0L

    /** 서버가 준 만료 시각(서버 시계)을 기기 시계로 바꾼다. */
    private fun CreditPurchase.onDeviceClock() = copy(expiresAtMillis = expiresAtMillis?.minus(clockOffsetMillis))

    override suspend fun pendingPurchase(requestedCount: Int?, minRemainingMillis: Long): Pair<CreditPurchase, Boolean>? {
        // 서버 시계 기준으로 거른다(기기 시계가 틀려도 서버가 받아 주는 신청만 고른다).
        val now = isoInstant(currentTimeMillis() + clockOffsetMillis + minRemainingMillis.coerceAtLeast(0))
        val row = (get("credit_purchases?select=id,requested_count,credited_count,amount_won,pricing_version," +
            "code:short_code,request_seen_at,expires_at&status=eq.pending&expires_at=gt.$now" +
            (requestedCount?.let { "&requested_count=eq.$it" } ?: "") + "&order=created_at.desc&limit=1") as JsonArray)
            .firstOrNull()?.jsonObject ?: return null
        return row.toCreditPurchase().onDeviceClock() to ((row["request_seen_at"] as? JsonPrimitive)?.contentOrNull != null)
    }

    override suspend fun purchaseRequestSeen(purchaseId: String): Boolean = purchaseProgress(purchaseId)?.second == true

    override suspend fun purchaseProgress(purchaseId: String): Pair<String, Boolean>? {
        val id = canonicalUuid(purchaseId)
        val row = (get("credit_purchases?select=status,request_seen_at&id=eq.$id") as JsonArray).firstOrNull()?.jsonObject ?: return null
        val status = (row["status"] as? JsonPrimitive)?.contentOrNull ?: return null
        return status to ((row["request_seen_at"] as? JsonPrimitive)?.contentOrNull != null)
    }

    override suspend fun ledger(): List<CreditLedgerEntry> =
        (get("deletion_ledger?select=delta_count,kind,note,created_at&order=created_at.desc&limit=50") as JsonArray)
            .map { it.jsonObject.toLedgerEntry() }

    override suspend fun purchaseActivity(): PurchaseActivity {
        // 계정 없는 사람에게도 보여 주는 공개 기록이라 세션 없이 anon 키로 읽는다(가입·토큰 갱신을 일으키지 않는다).
        val body = execute("rest/v1/rpc/credit_purchase_activity", JsonObject(emptyMap()), prefer = null, bearer = anonKey)
            .parse() as? JsonObject ?: throw ProxyCleanerException("invalid_server_response")
        fun count(key: String) = (body[key] as? JsonPrimitive)?.longOrNull?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt() ?: 0
        val now = currentTimeMillis()
        val recent = (body["recent"] as? JsonArray).orEmpty().take(5).mapNotNull { row ->
            val fields = row as? JsonObject ?: return@mapNotNull null
            // 서버는 7일 안의 기록만 준다. 그 밖의 값(음수·터무니없이 큰 값)은 시각 계산이 넘쳐 '방금'으로 보일 수 있어 버린다.
            val secondsAgo = (fields["seconds_ago"] as? JsonPrimitive)?.longOrNull?.takeIf { it in 0..MAX_ACTIVITY_AGE_SECONDS }
                ?: return@mapNotNull null
            RecentCreditPurchase(creditedAtMillis = now - secondsAgo * 1_000)
        }
        val deletedTotal = (body["deleted_total_floor"] as? JsonPrimitive)?.longOrNull?.coerceAtLeast(0) ?: 0
        return PurchaseActivity(buyers24h = count("buyers_24h"), buyers7d = count("buyers_7d"), recent = recent,
            deletedTotalFloor = deletedTotal)
    }

    override suspend fun submitFastReview(jobId: String, rating: Int, body: String): Boolean {
        require(rating in 1..5)
        val result = rpc("submit_fast_review", buildJsonObject {
            put("p_job", canonicalUuid(jobId))
            put("p_rating", rating)
            put("p_body", body.replace(Regex("\\s+"), " ").trim().takeCodePoints())
        }) as? JsonObject
        return when ((result?.get("status") as? JsonPrimitive)?.contentOrNull) {
            "saved" -> true
            "already_reviewed" -> false
            else -> throw ProxyCleanerException("invalid_server_response")
        }
    }

    override suspend fun addFastReviewBody(body: String): Boolean {
        val result = rpc("add_fast_review_body", buildJsonObject {
            put("p_body", body.replace(Regex("\\s+"), " ").trim().takeCodePoints())
        }) as? JsonObject
        return when ((result?.get("status") as? JsonPrimitive)?.contentOrNull) {
            "saved" -> true
            "empty", "already_has_body", "hidden" -> false
            else -> throw ProxyCleanerException("invalid_server_response")
        }
    }

    override suspend fun fetchFastReviewSummary(): FastReviewSummary? {
        // 충전 활동처럼 계정 없는 사람도 보는 공개 기록이라 anon 키로 읽는다. 함수가 없는 서버(404)면 null.
        val body = (try {
            execute("rest/v1/rpc/fast_review_summary", JsonObject(emptyMap()), prefer = null, bearer = anonKey).parse()
        } catch (e: ProxyCleanerException) {
            if (e.code == "server_upgrade_required") return null else throw e
        }) as? JsonObject ?: throw ProxyCleanerException("invalid_server_response")
        val count = (body["count"] as? JsonPrimitive)?.longOrNull?.coerceIn(0, Int.MAX_VALUE.toLong())?.toInt() ?: 0
        val average = (body["average"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.takeIf { it in 1.0..5.0 } ?: 0.0
        val recent = (body["recent"] as? JsonArray).orEmpty().take(3).mapNotNull { row ->
            val fields = row as? JsonObject ?: return@mapNotNull null
            val rating = (fields["rating"] as? JsonPrimitive)?.longOrNull?.takeIf { it in 1..5 } ?: return@mapNotNull null
            val text = (fields["body"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeCodePoints()
                ?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val deleted = (fields["deleted_floor"] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 } ?: return@mapNotNull null
            val day = (fields["day"] as? JsonPrimitive)?.contentOrNull?.takeIf { DAY.matches(it) } ?: return@mapNotNull null
            FastReview(rating.toInt(), text, deleted, day)
        }
        return FastReviewSummary(average, count, recent)
    }

    /** 아직 failed_count 열이 없는 서버(마이그레이션 전)면 예전 열로 바꿔 이번 실행 동안 그대로 쓴다. */
    @Volatile private var jobColumns = JOB_COLUMNS

    override suspend fun latestJob(accountId: String?): ProxyJob? {
        val query = (accountId?.takeIf(String::isNotBlank)?.let { "&dc_account_hash=eq.${accountHashOf(it)}" } ?: "") +
            "&order=created_at.desc&limit=1"
        val rows = try {
            get("jobs?select=$jobColumns$query")
        } catch (e: ProxyCleanerException) {
            // PostgREST는 없는 열을 고르면 "column jobs.failed_count does not exist"로 거절한다.
            if (jobColumns == JOB_COLUMNS_WITHOUT_FAILED || "failed_count" !in e.code) throw e
            jobColumns = JOB_COLUMNS_WITHOUT_FAILED
            get("jobs?select=$jobColumns$query")
        }
        return (rows as JsonArray).firstOrNull()?.jsonObject?.toProxyJob()
    }

    override suspend fun startJob(deleteType: String, config: ProxyJobConfig, userId: String, password: String): String {
        require(deleteType == "posting" || deleteType == "comment")
        if (config.followUp != null && config.followUp.deleteType !in setOf("posting", "comment") - deleteType) {
            throw ProxyCleanerException("invalid_config")
        }
        val envelope = sealCredentials(userId, password)
        val hash = accountHashOf(userId)
        return rpc("start_deletion_job", buildJsonObject {
            put("p_delete_type", deleteType)
            put("p_config", config.toJson())
            put("p_credentials", envelope)
            // 같은 DC 계정의 중복 시작만 막는다. 서버가 인수 후 같은 방식(소문자 아이디의 SHA-256)으로 다시 기록한다.
            put("p_account_hash", hash)
        }).stringValue()
    }

    override suspend fun cancelJob(jobId: String) {
        rpc("cancel_deletion_job", buildJsonObject { put("p_job", jobId) })
    }

    override suspend fun answerRestricted(jobId: String, gallery: String, delete: Boolean) {
        rpc("answer_restricted_posts", buildJsonObject {
            put("p_job", jobId); put("p_gallery", gallery); put("p_delete", delete)
        })
    }

    override fun logEvent(name: String, props: Map<String, String>) {
        eventScope.launch {
            runCatching {
                send("rest/v1/events", buildJsonObject {
                    put("name", name)
                    put("props", JsonObject((props + ("platform" to eventPlatform)).mapValues { JsonPrimitive(it.value) }))
                }, prefer = "return=minimal")
            }
        }
    }

    override fun countStep(step: FunnelStep) {
        eventScope.launch { runCatching { sendStep(step) } }
    }

    /** [countStep]과 같지만 보낼 때까지 기다린다. 곧 닫을 백엔드(Android 예약 작업)에서 쓴다([cancelEvents]가 [countStep]을 취소한다). */
    suspend fun sendStep(step: FunnelStep) {
        // 계정이 없는(첫 충전 전) 사람도 세야 해서 세션 없이 anon 키로 보낸다(가입·토큰 갱신을 일으키지 않는다).
        execute("rest/v1/rpc/bump_funnel", buildJsonObject {
            put("p_name", step.key); put("p_platform", funnelPlatform)
        }, prefer = null, bearer = anonKey)
    }

    /** 보내던 이벤트·하루 횟수를 그만둔다. */
    protected fun cancelEvents() = eventScope.cancel()

    private suspend fun rpc(name: String, args: JsonObject = JsonObject(emptyMap())): JsonElement =
        send("rest/v1/rpc/$name", args)

    private suspend fun get(path: String): JsonElement = send("rest/v1/$path", body = null)

    private suspend fun send(
        path: String,
        body: JsonObject?,
        prefer: String? = null,
        allowSignup: Boolean = false
    ): JsonElement {
        val first = execute(path, body, prefer, authorizedToken(allowSignup = allowSignup))
        if (first.code != 401) return first.parse()
        // The access token can expire between our clock check and the request; refresh once.
        return execute(path, body, prefer, authorizedToken(forceRefresh = true)).parse()
    }

    private suspend fun authorizedToken(forceRefresh: Boolean = false, allowSignup: Boolean = false): String = sessionMutex.withLock {
        val current = accessToken
        if (!forceRefresh && current != null && currentTimeMillis() < accessTokenExpiresAt) {
            return@withLock current
        }
        val stored = try {
            readRefreshToken()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw ProxyCleanerException("token_read_failed")
        }
        // Accounts are created only when the user asks to charge credits; until then account reads report
        // "no_account" without touching the network (only the public purchaseActivity is read without one). Signing up again would also hand out a new
        // code and orphan purchased credits, so a failing refresh token is reported, not replaced.
        if (stored.isNullOrBlank() && !allowSignup) throw ProxyCleanerException("no_account")
        // Once the server rotates the refresh token, saving the new one must not be cancelled
        // (e.g. by a tab change), or the old token stops working and the balance is unreachable.
        withContext(NonCancellable) {
            val session = if (stored.isNullOrBlank()) {
                authRequest("auth/v1/signup", JsonObject(emptyMap()), failureCode = "signup_failed")
            } else {
                authRequest(
                    "auth/v1/token?grant_type=refresh_token",
                    buildJsonObject { put("refresh_token", stored) },
                    failureCode = "session_invalid"
                )
            }
            val refreshToken = session["refresh_token"]?.jsonPrimitive?.contentOrNull
            val token = session["access_token"]?.jsonPrimitive?.contentOrNull
            if (refreshToken.isNullOrBlank() || token.isNullOrBlank()) throw ProxyCleanerException("session_invalid")
            try {
                writeRefreshToken(refreshToken)
            } catch (_: Exception) {
                throw ProxyCleanerException("token_storage_failed")
            }
            val expiresIn = session["expires_in"]?.jsonPrimitive?.longOrNull ?: 3_600L
            accessToken = token
            accessTokenExpiresAt = currentTimeMillis() + (expiresIn - 60).coerceAtLeast(30) * 1_000
            token
        }
    }

    private suspend fun authRequest(path: String, body: JsonObject, failureCode: String): JsonObject {
        val response = execute(path, body, prefer = null, bearer = null)
        if (response.code in 400..499) {
            val errorCode = runCatching {
                Json.parseToJsonElement(response.text).jsonObject["error_code"]?.jsonPrimitive?.contentOrNull
            }.getOrNull()
            // A disabled anonymous provider is an operator setting, not a lost session.
            throw ProxyCleanerException(if (errorCode == "anonymous_provider_disabled") errorCode else failureCode)
        }
        return response.parse().jsonObject
    }

    private suspend fun execute(path: String, body: JsonObject?, prefer: String?, bearer: String?): ProxyHttpReply {
        val headers = buildMap {
            put("apikey", anonKey)
            if (bearer != null) put("Authorization", "Bearer $bearer")
            if (prefer != null) put("Prefer", prefer)
        }
        return request("$baseUrl/$path", headers, body?.toString()).also { reply ->
            reply.serverDateMillis?.let { clockOffsetMillis = it - currentTimeMillis() }
        }
    }

    private fun ProxyHttpReply.parse(): JsonElement {
        val element = runCatching { Json.parseToJsonElement(text) }.getOrNull()
        if (code in 200..299) return element ?: JsonObject(emptyMap())
        if (code == 404) throw ProxyCleanerException("server_upgrade_required")
        val message = (element as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
        throw ProxyCleanerException(message?.takeIf(String::isNotBlank) ?: "http_$code")
    }
}

private val DAY = Regex("""\d{4}-\d{2}-\d{2}""")

/** 최근 충전 활동의 경과 시간 상한(서버는 7일 안만 준다). 하루 여유를 둔다. */
private const val MAX_ACTIVITY_AGE_SECONDS = 8L * 86_400

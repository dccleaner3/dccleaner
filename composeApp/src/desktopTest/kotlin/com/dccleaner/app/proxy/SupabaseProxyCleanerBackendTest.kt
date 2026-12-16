package com.dccleaner.app.proxy

import com.dccleaner.app.model.ProxyCleanerException
import com.dccleaner.app.model.ProxyJobConfig
import com.dccleaner.app.platform.ProxyCleanerStorage
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SupabaseProxyCleanerBackendTest {
    private class MemoryStorage(var token: String? = null, val failRead: Boolean = false) : ProxyCleanerStorage {
        override fun readRefreshToken(): String? = if (failRead) error("keystore unavailable") else token
        override fun writeRefreshToken(token: String) { this.token = token }
        override fun hasConsent() = false
        override fun saveConsent() = Unit
    }

    private val requests = mutableListOf<Request>()

    private fun backend(storage: ProxyCleanerStorage, respond: (Request) -> Pair<Int, String>): SupabaseProxyCleanerBackend {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val (code, body) = respond(request)
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(code).message("x").body(body.toResponseBody()).build()
        }.build()
        return SupabaseProxyCleanerBackend(storage, baseUrl = "https://example.test", anonKey = "anon", client = client)
    }

    private fun session(refresh: String) =
        """{"access_token":"access-$refresh","refresh_token":"$refresh","expires_in":3600,"user":{"id":"u1"}}"""

    @Test
    fun readsWithoutAccountNeverCreateOne(): Unit = runBlocking {
        val storage = MemoryStorage()
        val backend = backend(storage) { 200 to session("r1") }

        assertEquals("no_account", assertFailsWith<ProxyCleanerException> { backend.balance() }.code)
        assertEquals("no_account", assertFailsWith<ProxyCleanerException> { backend.ensureUserCode() }.code)
        backend.logEvent("proxy_tab_view")
        Thread.sleep(200)
        assertTrue(requests.isEmpty())
        assertEquals(null, storage.token)
    }

    @Test
    fun eventsCarryDevicePlatform(): Unit = runBlocking {
        val backend = backend(MemoryStorage(token = "r1")) { if ("/auth/" in it.url.encodedPath) 200 to session("r2") else 201 to "" }

        backend.logEvent("proxy_start_success", mapOf("delete_type" to "posting"))
        val deadline = System.currentTimeMillis() + 5_000
        while (requests.none { it.url.encodedPath == "/rest/v1/events" } && System.currentTimeMillis() < deadline) Thread.sleep(20)

        val sent = Json.parseToJsonElement(Buffer().also { requests.last { it.url.encodedPath == "/rest/v1/events" }.body!!.writeTo(it) }.readUtf8()).jsonObject
        val props = sent["props"]!!.jsonObject
        assertEquals("proxy_start_success", sent["name"]!!.jsonPrimitive.content)
        assertEquals("posting", props["delete_type"]!!.jsonPrimitive.content)
        // PC 시험에서는 그 OS 이름, 아이폰판은 "ios"(WebProxyCleaner).
        assertTrue(props["platform"]!!.jsonPrimitive.content in setOf("android", "windows", "macos", "other"))
    }

    @Test
    fun purchaseActivityIsReadWithoutAccountAndDropsMalformedRows(): Unit = runBlocking {
        val storage = MemoryStorage()
        val backend = backend(storage) {
            200 to """{"buyers_24h":12,"buyers_7d":"x","recent":[{"seconds_ago":30},{"seconds_ago":-1},""" +
                """{"seconds_ago":9223372036854775807},{"seconds_ago":"x"},{"seconds_ago":7200}]}"""
        }
        val before = System.currentTimeMillis()

        val activity = backend.purchaseActivity()
        val rows = activity.recent

        assertEquals(12, activity.buyers24h)
        assertEquals(0, activity.buyers7d) // 숫자가 아니면 0으로 보고 요약에서 빠진다.
        // 경과 시간이 음수·터무니없는 값·숫자가 아닌 줄은 버린다. 개수는 서버가 주지 않는다.
        assertEquals(2, rows.size)
        val age = (System.currentTimeMillis() - rows[1].creditedAtMillis) / 1_000
        assertTrue(age in 7_200..7_200 + (System.currentTimeMillis() - before) / 1_000 + 1, "age=$age")
        // 계정을 만들거나 토큰을 갱신하지 않고 anon 키로 공개 함수만 부른다.
        val request = requests.single()
        assertEquals("/rest/v1/rpc/credit_purchase_activity", request.url.encodedPath)
        assertEquals("Bearer anon", request.header("Authorization"))
        assertEquals(null, storage.token)
    }

    @Test
    fun fastReviewSummaryIsPublicAndDropsMalformedRows(): Unit = runBlocking {
        val storage = MemoryStorage()
        val backend = backend(storage) {
            200 to """{"average":4.6,"count":38,"recent":[""" +
                """{"rating":5,"body":"빨랐어요","deleted_floor":30000,"day":"2026-11-28"},""" +
                """{"rating":9,"body":"x","deleted_floor":1,"day":"2026-11-28"},{"rating":4,"body":"  ","deleted_floor":1,"day":"2026-11-28"},""" +
                """{"rating":4,"body":"ok","deleted_floor":-1,"day":"2026-11-28"},{"rating":4,"body":"ok","deleted_floor":1,"day":"어제"}]}"""
        }

        val summary = backend.fetchFastReviewSummary()!!

        assertEquals(4.6, summary.average)
        assertEquals(38, summary.count)
        // 서버는 3개까지만 주고, 앞 3개 중 별점·글이 잘못된 줄은 버린다.
        assertEquals(listOf("빨랐어요"), summary.recent.map { it.body })
        assertEquals(30_000L, summary.recent.single().deletedFloor)
        val request = requests.single()
        assertEquals("/rest/v1/rpc/fast_review_summary", request.url.encodedPath)
        assertEquals("Bearer anon", request.header("Authorization"))
        assertEquals(null, storage.token)
        // 평균이 없는(후기 0개) 응답과 함수가 없는 이전 서버.
        assertEquals(0.0, backend(storage) { 200 to """{"average":null,"count":0,"recent":[]}""" }.fetchFastReviewSummary()!!.average)
        assertEquals(null, backend(storage) { 404 to "{}" }.fetchFastReviewSummary())
    }

    @Test
    fun fastReviewSubmitSendsOneLineAndReadsStatus(): Unit = runBlocking {
        val job = "11111111-2222-3333-4444-555555555555"
        var status = "saved"
        val backend = backend(MemoryStorage(token = "r0")) { request ->
            when (request.url.encodedPath) {
                "/auth/v1/token" -> 200 to session("r1")
                "/rest/v1/rpc/submit_fast_review" -> 200 to """{"status":"$status"}"""
                else -> 404 to "{}"
            }
        }

        assertTrue(backend.submitFastReview(job, 5, "  빨랐어요\n좋아요 " + "가".repeat(80)))
        val sent = Json.parseToJsonElement(Buffer().also { requests.last().body!!.writeTo(it) }.readUtf8()).jsonObject
        assertEquals(job, sent["p_job"]!!.jsonPrimitive.content)
        assertEquals("5", sent["p_rating"]!!.jsonPrimitive.content)
        val body = sent["p_body"]!!.jsonPrimitive.content
        assertTrue(body.startsWith("빨랐어요 좋아요 가") && body.length == 60, body)
        assertEquals("Bearer access-r1", requests.last().header("Authorization"))
        // 이미 남겼으면 false(다시 안 묻기), 모르는 응답은 오류.
        status = "already_reviewed"
        assertEquals(false, backend.submitFastReview(job, 3, ""))
        status = "x"
        assertEquals("invalid_server_response", assertFailsWith<ProxyCleanerException> { backend.submitFastReview(job, 3, "") }.code)
        assertFailsWith<IllegalArgumentException> { backend.submitFastReview(job, 0, "") }
    }

    @Test
    fun fastReviewBodyIsAddedAsOneLine(): Unit = runBlocking {
        var status = "saved"
        val backend = backend(MemoryStorage(token = "r0")) { request ->
            when (request.url.encodedPath) {
                "/auth/v1/token" -> 200 to session("r1")
                "/rest/v1/rpc/add_fast_review_body" -> 200 to """{"status":"$status"}"""
                else -> 404 to "{}"
            }
        }

        assertTrue(backend.addFastReviewBody("  빨랐어요\n좋아요 " + "가".repeat(80)))
        val sent = Json.parseToJsonElement(Buffer().also { requests.last().body!!.writeTo(it) }.readUtf8()).jsonObject
        assertEquals(setOf("p_body"), sent.keys)
        val body = sent["p_body"]!!.jsonPrimitive.content
        assertTrue(body.startsWith("빨랐어요 좋아요 가") && body.length == 60, body)
        assertEquals("Bearer access-r1", requests.last().header("Authorization"))
        // 빈 글·이미 글 있음·숨긴 후기는 안 붙임(false), 모르는 응답은 오류.
        for (s in listOf("empty", "already_has_body", "hidden")) { status = s; assertEquals(false, backend.addFastReviewBody("x")) }
        status = "x"
        assertEquals("invalid_server_response", assertFailsWith<ProxyCleanerException> { backend.addFastReviewBody("x") }.code)
        // 함수가 없는 이전 서버.
        val old = backend(MemoryStorage(token = "r0")) { request ->
            if (request.url.encodedPath == "/auth/v1/token") 200 to session("r1") else 404 to "{}"
        }
        assertEquals("server_upgrade_required", assertFailsWith<ProxyCleanerException> { old.addFastReviewBody("x") }.code)
    }

    @Test
    fun fastReviewLabels() {
        assertEquals("3만 개", com.dccleaner.app.ui.proxy.fastReviewCountLabel(30_000))
        assertEquals("15만 개", com.dccleaner.app.ui.proxy.fastReviewCountLabel(150_000))
        assertEquals("3천 개", com.dccleaner.app.ui.proxy.fastReviewCountLabel(3_000))
        assertEquals("30개", com.dccleaner.app.ui.proxy.fastReviewCountLabel(30))
        assertEquals("11월 8일", com.dccleaner.app.ui.proxy.fastReviewDayLabel("2026-11-08"))
        assertEquals("", com.dccleaner.app.ui.proxy.fastReviewDayLabel("어제"))
        assertEquals("4.6", com.dccleaner.app.ui.proxy.fastReviewAverageLabel(4.56))
        assertEquals("5.0", com.dccleaner.app.ui.proxy.fastReviewAverageLabel(5.0))
        val one = com.dccleaner.app.platform.FastReview(5, "좋아요", 30_000, "2026-11-28")
        val summary = com.dccleaner.app.platform.FastReviewSummary(4.6, 5, listOf(one))
        assertTrue(com.dccleaner.app.ui.proxy.shouldShowFastReviews(summary))
        // 4개 이하이거나 글 있는 후기가 없으면 숨긴다.
        assertEquals(false, com.dccleaner.app.ui.proxy.shouldShowFastReviews(summary.copy(count = 4)))
        assertEquals(false, com.dccleaner.app.ui.proxy.shouldShowFastReviews(summary.copy(recent = emptyList())))
        assertEquals(false, com.dccleaner.app.ui.proxy.shouldShowFastReviews(null))
    }

    @Test
    fun chargeRequestSignsUpOnceAndKeepsRefreshToken(): Unit = runBlocking {
        val storage = MemoryStorage()
        val backend = backend(storage) { request ->
            when (request.url.encodedPath) {
                "/auth/v1/signup" -> 200 to session("r1")
                "/rest/v1/rpc/ensure_profile" -> 200 to "\"K7M2-9PXQ\""
                "/rest/v1/rpc/my_deletion_balance" -> 200 to "1499"
                else -> 404 to "{}"
            }
        }

        assertEquals("K7M2-9PXQ", backend.createUserCode())
        assertEquals(1499L, backend.balance())
        assertEquals("K7M2-9PXQ", backend.createUserCode())
        assertEquals("r1", storage.token)
        assertEquals(1, requests.count { it.url.encodedPath == "/auth/v1/signup" })
        val rpc = requests.last()
        assertEquals("anon", rpc.header("apikey"))
        assertEquals("Bearer access-r1", rpc.header("Authorization"))
    }

    @Test
    fun jobReadFallsBackOnceWhenServerHasNoFailedCountColumn(): Unit = runBlocking {
        val row = """[{"id":"j","status":"running","delete_type":"posting","reserved_count":10,"deleted_count":1,"skipped_count":3%s}]"""
        val backend = backend(MemoryStorage(token = "r0")) { request ->
            val select = request.url.queryParameter("select").orEmpty()
            when {
                request.url.encodedPath == "/auth/v1/token" -> 200 to session("r1")
                "failed_count" in select -> 400 to """{"code":"42703","message":"column jobs.failed_count does not exist"}"""
                else -> 200 to row.format("")
            }
        }

        assertEquals(0, backend.latestJob(null)!!.failedCount)
        assertEquals(0, backend.latestJob(null)!!.failedCount)
        val reads = requests.filter { it.url.encodedPath == "/rest/v1/jobs" }
        // 열 오류는 처음 한 번뿐이고, 그 뒤로는 예전 열만 고른다.
        assertEquals(listOf(true, false, false), reads.map { "failed_count" in it.url.queryParameter("select").orEmpty() })
        val migrated = backend(MemoryStorage(token = "r0")) { request ->
            if (request.url.encodedPath == "/auth/v1/token") 200 to session("r1") else 200 to row.format(""","failed_count":2""")
        }
        assertEquals(2, migrated.latestJob(null)!!.failedCount)
        // 다른 오류는 그대로 알린다.
        val broken = backend(MemoryStorage(token = "r0")) { request ->
            if (request.url.encodedPath == "/auth/v1/token") 200 to session("r1") else 500 to """{"message":"boom"}"""
        }
        assertEquals("boom", assertFailsWith<ProxyCleanerException> { broken.latestJob(null) }.code)
    }

    @Test
    fun rejectedRefreshTokenIsNeverReplacedBySignup(): Unit = runBlocking {
        val storage = MemoryStorage(token = "old")
        val backend = backend(storage) { request ->
            if (request.url.encodedPath == "/auth/v1/token") 400 to """{"error":"invalid_grant"}""" else 200 to session("new")
        }

        val error = assertFailsWith<ProxyCleanerException> { backend.ensureUserCode() }
        assertEquals("session_invalid", error.code)
        assertEquals("old", storage.token)
        assertTrue(requests.none { it.url.encodedPath == "/auth/v1/signup" })
    }

    @Test
    fun unreadableStorageStopsBeforeAnyRequest(): Unit = runBlocking {
        val backend = backend(MemoryStorage(failRead = true)) { 200 to session("r1") }

        assertEquals("token_read_failed", assertFailsWith<ProxyCleanerException> { backend.ensureUserCode() }.code)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun startJobSendsEnvelopeAndMapsServerErrorCode(): Unit = runBlocking {
        val backend = backend(MemoryStorage(token = "r0")) { request ->
            when (request.url.encodedPath) {
                "/auth/v1/token" -> 200 to session("r1")
                "/rest/v1/rpc/start_deletion_job" -> 400 to """{"message":"insufficient_credits","code":"P0001"}"""
                else -> 404 to "{}"
            }
        }

        val error = assertFailsWith<ProxyCleanerException> {
            backend.startJob("posting", config(), "Tester", "secret")
        }
        assertEquals("insufficient_credits", error.code)
        val body = Buffer().also { requests.last().body!!.writeTo(it) }.readUtf8()
        val args = Json.parseToJsonElement(body).jsonObject
        assertEquals("posting", args["p_delete_type"]?.jsonPrimitive?.content)
        val envelope = Json.parseToJsonElement(args["p_credentials"]!!.jsonPrimitive.content).jsonObject
        assertEquals(setOf("v", "k", "iv", "c"), envelope.keys)
        assertTrue("secret" !in body)
        // 서버와 같은 계정 식별자(소문자 아이디의 SHA-256)만 보내고 아이디 원문은 보내지 않는다.
        val expectedHash = java.security.MessageDigest.getInstance("SHA-256").digest("tester".toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals(expectedHash, args["p_account_hash"]?.jsonPrimitive?.content)
        assertTrue("Tester" !in body && "\"tester\"" !in body)
    }

    @Test
    fun newestFirstIsSentForBothPhasesAndOldServerRejectionReadsAsCondition(): Unit = runBlocking {
        // 최근부터를 아직 모르는 예전 서버는 unsupported_option으로 거절한다.
        val backend = backend(MemoryStorage(token = "r0")) { request ->
            if (request.url.encodedPath == "/auth/v1/token") 200 to session("r1")
            else 400 to """{"code":"P0001","message":"unsupported_option"}"""
        }
        val next = com.dccleaner.app.model.ProxyFollowUp("posting", emptyList(), false, 5, deleteNewestFirst = true)
        val error = assertFailsWith<ProxyCleanerException> {
            backend.startJob("comment", config().copy(deleteNewestFirst = true, followUp = next), "a", "b")
        }
        assertEquals("unsupported_option", error.code)
        assertEquals("초고속 삭제에서 쓸 수 없는 조건이에요. 삭제 조건을 확인해 주세요.",
            com.dccleaner.app.model.proxyCleanerErrorMessage(error.code))
        val sent = Json.parseToJsonElement(Buffer().also { requests.last().body!!.writeTo(it) }.readUtf8()).jsonObject["p_config"]!!.jsonObject
        assertEquals("true", sent["delete_newest_first"]?.jsonPrimitive?.content)
        assertEquals("true", sent["follow_up"]!!.jsonObject["delete_newest_first"]?.jsonPrimitive?.content)
    }

    @Test
    fun regexIsSentToServerAndItsRejectionIsShownInKorean(): Unit = runBlocking {
        val backend = backend(MemoryStorage(token = "r0")) { request ->
            if (request.url.encodedPath == "/auth/v1/token") 200 to session("r1")
            else 400 to """{"code":"P0001","message":"invalid_regex_filter"}"""
        }
        val next = com.dccleaner.app.model.ProxyFollowUp("posting", emptyList(), false, 5)
        val error = assertFailsWith<ProxyCleanerException> {
            backend.startJob("comment", config().copy(postContentFilterEnabled = true, postContentRegex = "광고", followUp = next), "a", "b")
        }
        assertEquals("invalid_regex_filter", error.code)
        assertTrue("200자" in com.dccleaner.app.model.proxyCleanerErrorMessage(error.code))
        val sent = Json.parseToJsonElement(Buffer().also { requests.last().body!!.writeTo(it) }.readUtf8()).jsonObject
        assertEquals("광고", sent["p_config"]!!.jsonObject["post_content_regex"]?.jsonPrimitive?.content)
    }

    @Test
    fun phasedJobsRejectBadTypeBeforeContactingServer(): Unit = runBlocking {
        val backend = backend(MemoryStorage(token = "r0")) { 200 to session("r1") }
        val next = com.dccleaner.app.model.ProxyFollowUp("posting", emptyList(), false, 5)
        // 두 단계가 같은 종류면 잘못된 설정이다.
        assertEquals("invalid_config", assertFailsWith<ProxyCleanerException> {
            backend.startJob("posting", config().copy(followUp = next), "a", "b")
        }.code)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun purchasesOnlySendQuantityAndIdAndUseServerQuote(): Unit = runBlocking {
        val backend = backend(MemoryStorage(token = "r0")) { request ->
            if (request.url.encodedPath == "/auth/v1/token") 200 to session("r1") else 200 to
                """{"id":"purchase-id","requested_count":1000,"credited_count":20000,"amount_won":5999,"pricing_version":"v2"}"""
        }
        val purchase = backend.createPurchase(1_000, "request-id")
        assertEquals(20_000L, purchase.creditedCount)
        assertEquals(5_999, purchase.amountWon)
        val request = requests.last()
        assertEquals("/rest/v1/rpc/create_credit_purchase", request.url.encodedPath)
        val args = Json.parseToJsonElement(Buffer().also { request.body!!.writeTo(it) }.readUtf8()).jsonObject
        assertEquals(setOf("p_requested_count", "p_request_id"), args.keys)
        assertEquals("1000", args["p_requested_count"]?.jsonPrimitive?.content)
        assertEquals("request-id", args["p_request_id"]?.jsonPrimitive?.content)
    }

    @Test
    fun missingNewApiNeverFallsBackToWonRpc(): Unit = runBlocking {
        val backend = backend(MemoryStorage(token = "r0")) { request ->
            if (request.url.encodedPath == "/auth/v1/token") 200 to session("r1") else 404 to "{}"
        }
        assertEquals("server_upgrade_required", assertFailsWith<ProxyCleanerException> { backend.balance() }.code)
        assertEquals("server_upgrade_required", assertFailsWith<ProxyCleanerException> { backend.createPurchase(1_000, "id") }.code)
        assertTrue(requests.none { it.url.encodedPath.endsWith("my_credit_balance") })
    }

    @Test
    fun rejectsFractionalBalancesAndMalformedQuotes(): Unit = runBlocking {
        val fractional = backend(MemoryStorage(token = "r0")) { request ->
            if (request.url.encodedPath == "/auth/v1/token") 200 to session("r1") else 200 to "1499.7"
        }
        assertEquals("invalid_server_response", assertFailsWith<ProxyCleanerException> { fractional.balance() }.code)
        listOf(
            """{"id":"p","requested_count":1000,"credited_count":999,"amount_won":5000,"pricing_version":"v1"}""",
            """{"id":"p","requested_count":1001,"credited_count":20000,"amount_won":5000,"pricing_version":"v1"}""",
            """{"id":"p","requested_count":1000,"credited_count":20000.5,"amount_won":5000,"pricing_version":"v1"}""",
            """{"id":"p","requested_count":1000,"credited_count":20000,"amount_won":0,"pricing_version":"v1"}"""
        ).forEach { response ->
            val malformed = backend(MemoryStorage(token = "r0")) { request ->
                if (request.url.encodedPath == "/auth/v1/token") 200 to session("r1") else 200 to response
            }
            assertEquals("invalid_server_response", assertFailsWith<ProxyCleanerException> { malformed.createPurchase(1000, "id") }.code)
        }
    }

    @Test
    fun pendingPurchaseExpiryFollowsServerClock(): Unit = runBlocking {
        // 서버 시계가 기기보다 2시간 빠르다(= 기기 시계가 2시간 느리다). 만료는 서버 기준 30분 뒤.
        val skew = 2 * 3_600_000L
        val httpDate = java.time.format.DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", java.util.Locale.US)
            .withZone(java.time.ZoneOffset.UTC)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            requests += request
            val serverNow = System.currentTimeMillis() + skew
            val body = if (request.url.encodedPath == "/auth/v1/token") session("r1") else
                """[{"id":"p","requested_count":100,"credited_count":10000,"amount_won":1000,"pricing_version":"v1",""" +
                    """"code":"K7Q3","request_seen_at":null,"expires_at":"${java.time.Instant.ofEpochMilli(serverNow + 30 * 60_000L)}"}]"""
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("x")
                .header("Date", httpDate.format(java.time.Instant.ofEpochMilli(serverNow))).body(body.toResponseBody()).build()
        }.build()
        val backend = SupabaseProxyCleanerBackend(MemoryStorage(token = "r0"), baseUrl = "https://example.test", anonKey = "anon", client = client)

        backend.pendingPurchase(null, 0L) // 앱에서는 잔고 등 먼저 받은 응답으로 시계 차이를 안다.
        val (purchase, _) = backend.pendingPurchase(null, 0L)!!
        // 기기 시계로 약 30분 뒤(초 단위 Date 헤더라 1초쯤 어긋난다).
        val left = purchase.expiresAtMillis!! - System.currentTimeMillis()
        assertTrue(left in 28 * 60_000L..31 * 60_000L, "left=$left")
        // 거르는 기준도 서버 시계다(기기 시계로 거르면 2시간 전 시각을 보내 이미 지난 신청까지 고른다).
        val sent = java.time.Instant.parse(requests.last().url.queryParameter("expires_at")!!.removePrefix("gt.")).toEpochMilli()
        assertTrue(sent - System.currentTimeMillis() in skew - 5_000L..skew + 5_000L, "sent=$sent")
    }

    private fun config() = ProxyJobConfig(
        galleries = emptyList(), deleteNewestFirst = false, deleteQuestionPosts = false,
        recommendFilterEnabled = false, minRecommendToKeep = 1, commentFilterEnabled = false, minCommentToKeep = 1,
        viewFilterEnabled = false, minViewToKeep = 1, postContentFilterEnabled = false, postContentRegex = "",
        commentContentFilterEnabled = false, commentContentRegex = "", myPostFilterEnabled = false,
        dcconOnlyFilterEnabled = false, dateFilterEnabled = false, minPostAgeDays = 5,
        excludedPostNumbers = emptyList(), recordGuestbookLog = false
    )
}

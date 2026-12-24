package com.dccleaner.app.network

import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.GallListResult
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.runtime.CAPTCHA_RECHECK_FOREGROUND_MILLIS
import com.dccleaner.app.runtime.captchaRecheckInterval
import com.dccleaner.app.runtime.deleteEngineHost
import com.dccleaner.app.runtime.DccleanerExecutionTiming
import com.dccleaner.app.runtime.DccleanerTaskController
import com.dccleaner.app.runtime.WebScreen
import com.dccleaner.app.web.WebReply
import com.dccleaner.app.web.webGet
import com.dccleaner.app.web.webPost
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val TODAY = LocalDate(2026, 12, 14)

/** 가짜 갤로그: 글 목록 GET·삭제 POST에 앱이 받는 것과 같은 모양으로 답하고, 받은 삭제 요청을 적는다. */
internal class FakeGallog(val uid: String = "me1") {
    class Post(val no: String, val date: String, val gno: String, val gname: String, val dccon: Boolean = false, val restricted: Boolean = false)
    val posts = mutableMapOf("posting" to mutableListOf<Post>(), "comment" to mutableListOf<Post>())
    val deleteForms = mutableListOf<Map<String, String>>()
    val getUrls = mutableListOf<String>()
    var pageSize = 3
    /** 이만큼 지운 뒤부터는 캡챠 토큰이 있어야 지운다. */
    var captchaAfter = Int.MAX_VALUE
    var loggedOut = false
    var listBlank = false
    var deleted = 0
    /** 지울 때마다 부른다(시험이 그 순간에 로그인 풀림·중단을 일으킨다). */
    var afterDelete: () -> Unit = {}

    private fun decode(form: String) = form.split('&').associate { kv ->
        val (k, v) = kv.split('=', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        decodeURIComponent(k) to decodeURIComponent(v)
    }

    fun get(path: String): WebReply {
        getUrls += path
        if (loggedOut) return WebReply(200, page("", loggedOut = true), "https://gallog.dcinside.com$path")
        if (listBlank) return WebReply(200, "", "https://gallog.dcinside.com$path")
        val seg = path.substringBefore('?').split('/').filter(String::isNotEmpty)
        val query = path.substringAfter('?', "").split('&').filter(String::isNotEmpty).associate { it.substringBefore('=') to it.substringAfter('=') }
        val type = seg.getOrNull(1) ?: return WebReply(200, page(""), "https://gallog.dcinside.com$path")
        val gno = query["cno"].orEmpty()
        val all = posts.getValue(type).filter { gno.isEmpty() || it.gno == gno }.asReversed() // 최신 먼저
        val p = query["p"]?.toInt() ?: 1
        val pages = maxOf(1, (all.size + pageSize - 1) / pageSize)
        if (p > pages && all.isNotEmpty()) return WebReply(200, "<script>location.replace(\"?p=$pages\");</script>", "")
        val rows = all.drop((p - 1) * pageSize).take(pageSize).joinToString("") { post ->
            val body = if (type == "posting") "<div class=\"galltit\"><strong>글 ${post.no}</strong></div>"
                else "<p class=\"txt\">${if (post.dccon) "<span class=\"comment_dccon\"></span>" else "댓글 ${post.no}"}</p>"
            "<li data-no=\"${post.no}\"><div class=\"gall_linkbox\"><a class=\"link\" href=\"https://gall.dcinside.com/board/view/?id=${post.gno}&no=${post.no}\">$body" +
                "<div class=\"nameday\"><span class=\"gall_name\">${post.gname}</span><span class=\"date\">${post.date}</span></div></a></div></li>"
        }
        val paging = (1..pages).joinToString("") { if (it == p) "<em>$it</em>" else "<a href=\"?p=$it\">$it</a>" }
        val body = "<ul class=\"cont_listbox\">$rows</ul><div class=\"bottom_paging_box\">$paging</div>"
        return WebReply(200, page(body, total = all.size, gno = gno, type = type), "https://gallog.dcinside.com$path")
    }

    private fun page(body: String, loggedOut: Boolean = false, total: Int = 0, gno: String = "", type: String = "posting"): String {
        val button = if (loggedOut) "<a class=\"btn_top_loginout\" href=\"https://sign.dcinside.com/login\">로그인</a>"
            else "<a class=\"btn_top_loginout\">로그아웃</a>"
        val galleries = posts.getValue(type).map { it.gno to it.gname }.distinct()
            .joinToString("") { (no, name) -> "<li data-value=\"$no\">$name</li>" }
        return "<html><body>$button<div class=\"option_sort gallog\"><div><ul><li data-value=\"\">전체</li>$galleries</ul></div>" +
            "<span class=\"num\">($total)</span></div><script>select_ul(this, 'filter', '$gno');</script>$body</body></html>"
    }

    fun post(url: String, form: String): WebReply {
        val f = decode(form)
        deleteForms += f
        if (loggedOut) return WebReply(200, "<script>location.href='https://sign.dcinside.com/login'</script>", url)
        if (deleted >= captchaAfter && f["g-recaptcha-response"].isNullOrEmpty())
            return WebReply(200, "{\"result\":\"fail\",\"msg\":\"captcha\"}", url)
        // 캡챠를 풀면 한동안 다시 묻지 않는다(디시처럼).
        if (!f["g-recaptcha-response"].isNullOrEmpty()) captchaAfter = Int.MAX_VALUE
        val type = if (posts.getValue("posting").any { it.no == f["no"] }) "posting" else "comment"
        val target = posts.getValue(type).firstOrNull { it.no == f["no"] }
            ?: return WebReply(200, "{\"result\":\"fail\",\"msg\":\"글 번호가 올바르지 않습니다.\"}", url)
        if (target.restricted && f["del_limit_ok"] != "1") return WebReply(200, "{\"result\":\"confirm\",\"msg\":\"삭제 제한\"}", url)
        posts.getValue(type).remove(target)
        deleted++
        afterDelete()
        return WebReply(200, "{\"result\":\"success\"}", url)
    }
}

@JsFun("(s) => decodeURIComponent(s.replace(/\\+/g, ' '))")
private external fun decodeURIComponent(s: String): String

@JsFun("""(shift, dated) => { window.__fetch0 = window.__fetch0 || window.fetch; window.fetch = () => Promise.resolve(
  new Response('x', { headers: dated ? { 'Date': new Date(Date.now() + shift).toUTCString() } : {} })) }""")
private external fun fakeFetch(shift: Double, dated: Boolean)
@JsFun("() => { window.fetch = window.__fetch0 }") private external fun restoreFetch()

private fun FakeGallog.cleaner(cross: suspend (String) -> WebReply = { WebReply(0, "막힘", "") }) = WebCleaner(
    uid, get = { get(it) }, post = { url, form -> post(url, form) }, crossGet = cross, cookie = { if (it == "ci_c") "ci+tok/en" else null },
    today = { TODAY }, retryDelayMillis = 10_000L, twoCaptchaPollMillis = 10_000L, nowSeconds = { 0L }
)

class WebCleanerTest {
    @Test fun deleteFormMatchesTheAppFieldsAndOrder() {
        assertEquals(listOf("ci_t", "no", "service_code"), deleteForm("t", "1", false, null).keys.toList())
        assertEquals(listOf("ci_t", "no", "service_code", "del_limit_ok", "g-recaptcha-response"), deleteForm("t", "1", true, "x").keys.toList())
        assertEquals("ci_t=a%2Bb%2Fc&no=12&service_code=undefined", formBody(deleteForm("a+b/c", "12", false, "")))
    }

    @Test fun deleteSendsTheAppRequestAndReadsSuccess() = runTest {
        val fake = FakeGallog().apply { posts.getValue("posting") += FakeGallog.Post("10", "2026.01.01", "g1", "갤1") }
        val result = fake.cleaner().deletePost("10", "posting", solveCaptcha = false, deleteQuestionPosts = false)
        assertTrue(result is DeleteResult.Success)
        assertEquals(mapOf("ci_t" to "ci+tok/en", "no" to "10", "service_code" to "undefined"), fake.deleteForms.single())
    }

    @Test fun responsesAreJudgedLikeTheApp() = runTest {
        fun cleanerAnswering(status: Int, text: String, calls: MutableList<String> = mutableListOf()) = WebCleaner(
            "me1", get = { WebReply(200, "", it) }, post = { url, _ -> calls += url; WebReply(status, text, url) },
            cookie = { "c" }, today = { TODAY }, retryDelayMillis = 10_000L
        )
        // 200 + 빈 본문: 그 글만 제외(막힘으로 보지 않는다).
        assertTrue(cleanerAnswering(200, "").deletePost("1", "posting") is DeleteResult.Excluded)
        // 캡챠 응답: 다시 보내지 않고 캡챠로.
        val captchaCalls = mutableListOf<String>()
        assertEquals(DeleteResult.Error("captcha required"), cleanerAnswering(200, "{\"result\":\"fail\",\"msg\":\"recaptcha\"}", captchaCalls).deletePost("1", "posting"))
        assertEquals(1, captchaCalls.size)
        // 로그인 페이지: 로그인 필요.
        assertEquals(DeleteResult.Error("로그인 필요"), cleanerAnswering(200, "<a href='https://sign.dcinside.com/login'>").deletePost("1", "comment"))
        // 이미 지운 글은 지운 것으로.
        assertTrue(cleanerAnswering(200, "{\"result\":\"fail\",\"msg\":\"글 번호가 올바르지 않습니다.\"}").deletePost("1", "posting") is DeleteResult.Success)
        // 삭제 제한 말머리(확인을 묻는 답)는 글이면 제한 글로 남긴다.
        val confirm = cleanerAnswering(200, "{\"result\":\"confirm\",\"msg\":\"m\"}").deletePost("1", "posting")
        assertTrue(confirm is DeleteResult.Excluded && confirm.restricted && confirm.confirm)
        // 다른 실패 응답은 다섯 번까지 10초 간격으로 다시 보내고 그 답을 오류로 준다.
        val failCalls = mutableListOf<String>()
        val fail = cleanerAnswering(200, "{\"result\":\"fail\",\"msg\":\"권한 없음\"}", failCalls).deletePost("1", "posting")
        assertTrue(fail is DeleteResult.Error && "권한 없음" in fail.message)
        assertEquals(5, failCalls.size)
        // 연결이 안 되면(사파리 status 0) 다섯 번 뒤 실패, 한 번만 보는 확인은 한 번.
        val netCalls = mutableListOf<String>()
        assertEquals(DeleteResult.Failed, cleanerAnswering(0, "TypeError", netCalls).deletePost("1", "posting"))
        assertEquals(5, netCalls.size)
        val onceCalls = mutableListOf<String>()
        assertEquals(DeleteResult.Failed, cleanerAnswering(0, "TypeError", onceCalls).deletePostOnce("1", "posting", false))
        assertEquals(1, onceCalls.size)
    }

    @Test fun retryWaitsTenSecondsBetweenAttemptsLikeTheApp() = runTest {
        val times = mutableListOf<Long>()
        val c = WebCleaner("me1", get = { WebReply(200, "", it) }, post = { url, _ -> times += testScheduler.currentTime; WebReply(500, "", url) },
            cookie = { "c" }, today = { TODAY })
        c.deletePost("1", "posting")
        assertEquals(listOf(0L, 10_000L, 20_000L, 30_000L, 40_000L), times)
    }

    /** 삭제 확인 재전송은 1초씩 띄우고(앱과 같음), 한 번 시도(deletePostOnce)도 확인 단계 3번 요청에서 끝난다. */
    @Test fun confirmationResendsAreSpacedAndBounded() = runTest {
        val sentAt = mutableListOf<Long>()
        val c = WebCleaner("me1", get = { WebReply(200, "", it) },
            post = { url, _ -> sentAt += testScheduler.currentTime; WebReply(200, "{\"result\":\"confirm\",\"msg\":\"m\"}", url) },
            cookie = { "c" }, today = { TODAY })
        assertTrue(c.deletePostOnce("1", "posting", deleteQuestionPosts = true) is DeleteResult.Excluded)
        assertEquals(listOf(0L, 1_000L, 2_000L), sentAt)
    }

    @Test fun restrictedPostsAreConfirmedOnlyWhenAsked() = runTest {
        val fake = FakeGallog().apply { posts.getValue("posting") += FakeGallog.Post("20", "2026.01.01", "g1", "갤1", restricted = true) }
        val c = fake.cleaner()
        val skipped = c.deletePost("20", "posting", deleteQuestionPosts = false)
        assertTrue(skipped is DeleteResult.Excluded && skipped.restricted)
        assertTrue(c.deletePost("20", "posting", deleteQuestionPosts = true) is DeleteResult.Success)
        assertEquals("1", fake.deleteForms.last()["del_limit_ok"])
    }

    @Test fun twoCaptchaUsesTheOldApiWithBrowserAccessAndPolls() = runTest {
        val urls = mutableListOf<String>()
        val replies = ArrayDeque(listOf(WebReply(200, "OK|777", ""), WebReply(200, "CAPCHA_NOT_READY", ""), WebReply(500, "", ""),
            WebReply(200, "OK|SOLVED", "")))
        val fake = FakeGallog().apply { posts.getValue("posting") += FakeGallog.Post("5", "2026.01.01", "g1", "갤1") }
        val c = fake.cleaner(cross = { urls += it; replies.removeFirst() })
        c.restore2CaptchaKey("KEY")
        assertTrue(c.deletePost("5", "posting", solveCaptcha = true) is DeleteResult.Success)
        assertEquals("SOLVED", fake.deleteForms.single()["g-recaptcha-response"])
        assertTrue(urls[0].startsWith("https://2captcha.com/in.php?key=KEY&method=userrecaptcha&googlekey=$DCINSIDE_SITE_KEY&pageurl="))
        assertTrue("invisible=1&action=verify&json=0&soft_id=4581&header_acao=1" in urls[0])
        assertTrue(urls.drop(1).all { it.startsWith("https://2captcha.com/res.php?key=KEY&action=get&id=777&json=0&header_acao=1") })
        assertEquals(30_000L, testScheduler.currentTime)
    }

    @Test fun twoCaptchaErrorsGiveNoTokenAndNoKeySendsNothing() = runTest {
        val urls = mutableListOf<String>()
        val c = FakeGallog().cleaner(cross = { urls += it; WebReply(200, "ERROR_ZERO_BALANCE", "") })
        c.restore2CaptchaKey("KEY")
        assertNull(c.solveCaptcha("https://gallog.dcinside.com/me1/posting"))
        assertEquals(1, urls.size)
        c.restore2CaptchaKey("")
        assertNull(c.solveCaptcha("https://gallog.dcinside.com/me1/posting"))
        assertEquals(1, urls.size)
        assertEquals(TwoCaptchaPoll.Failed, twoCaptchaResult(WebReply(200, "ERROR_CAPTCHA_UNSOLVABLE", "")))
        assertEquals(false, c.check2CaptchaKeyWith(WebReply(200, "ERROR_WRONG_USER_KEY", "")))
    }

    /** 토큰을 못 받으면 삭제 요청을 보내지 않는다. 잔액 0·키 오류면 그렇다고 알린다(엔진이 그 작업에서 2Captcha를 끈다). */
    @Test fun noTokenSendsNoDeleteAndTellsABalanceOrKeyError() = runTest {
        val fake = FakeGallog().apply { posts.getValue("posting") += FakeGallog.Post("5", "2026.01.01", "g1", "갤1") }
        var reply = WebReply(200, "ERROR_ZERO_BALANCE", "")
        val c = fake.cleaner(cross = { reply })
        c.restore2CaptchaKey("KEY")
        assertEquals(DeleteResult.Error(CAPTCHA_ACCOUNT_PROBLEM), c.deletePost("5", "posting", solveCaptcha = true))
        reply = WebReply(200, "ERROR_CAPTCHA_UNSOLVABLE", "")
        assertEquals(DeleteResult.Error(CAPTCHA_TOKEN_MISSING), c.deletePost("5", "posting", solveCaptcha = true))
        assertTrue(fake.deleteForms.isEmpty())
    }

    /** 쪽 수 403은 막힘(다시 받지 않음)으로, 다른 실패는 -1로(앱과 같음). */
    @Test fun aBlockedPageCountIsTold() = runTest {
        fun answering(status: Int) = WebCleaner("me1", get = { WebReply(status, "", it) }, cookie = { "c" }, today = { TODAY })
        assertEquals(PAGE_COUNT_BLOCKED, answering(403).getPageCount("", "posting"))
        assertEquals(-1, answering(500).getPageCount("", "posting"))
    }

    @Test fun listAndPageCountAndGalleriesReadTheGallogLikeTheApp() = runTest {
        val fake = FakeGallog().apply {
            pageSize = 2
            posts.getValue("posting") += listOf(
                FakeGallog.Post("1", "2026.01.01", "g1", "갤1"), FakeGallog.Post("2", "26.06.01", "g2", "갤2"),
                FakeGallog.Post("3", "12.10", "g1", "갤1"), FakeGallog.Post("4", "10:30", "g1", "갤1"))
        }
        val c = fake.cleaner()
        assertEquals(2, c.getPageCount("", "posting"))
        val first = c.getPostList("", "posting", 1) as PostListResult.Success
        // 한 쪽 안은 오래된 것부터(앱과 같음).
        assertEquals(listOf("3", "4"), first.posts)
        assertEquals(4, first.totalCount)
        assertEquals(4L, c.getPostAgeDays("3"))
        assertEquals(0L, c.getPostAgeDays("4"))
        val g1 = c.getPostList("g1", "posting", 1) as PostListResult.Success
        assertTrue(g1.requestedGalleryMatched)
        assertEquals("갤1", c.getPostGalleryName("3"))
        assertEquals(GallListResult.Success(mapOf("g1" to "갤1", "g2" to "갤2")), c.getGallList("posting"))
        fake.loggedOut = true
        assertEquals(GallListResult.SessionExpired, c.getGallList("posting"))
        assertEquals(PostListResult.Failed, c.getPostList("", "posting", 1))
        assertEquals(PAGE_COUNT_LOGGED_OUT, c.getPageCount("", "posting"))
    }

    // ----- 엔진까지 붙여 웹 판 일반 삭제를 끝까지 돌린다(가짜 갤로그, 가상 시간). -----

    private suspend fun TestScope.runUntilStopped(controller: DccleanerTaskController, onTick: () -> Unit = {}) {
        var guard = 0
        while (controller.isDeleting.value && guard++ < 20_000) {
            advanceTimeBy(500); runCurrent(); onTick()
        }
        assertFalse(controller.isDeleting.value, "삭제가 끝나지 않음")
    }

    @Test fun engineDeletesOnlyWhatMatchesTheDateCondition() = runTest {
        val fake = FakeGallog().apply {
            posts.getValue("posting") += listOf(
                FakeGallog.Post("1", "2026.01.01", "g1", "갤1"), FakeGallog.Post("2", "2026.11.01", "g1", "갤1"),
                FakeGallog.Post("3", "2026.12.10", "g1", "갤1"), FakeGallog.Post("4", "2026.12.13", "g2", "갤2"),
                FakeGallog.Post("5", "2025.05.05", "g2", "갤2"))
        }
        val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate, scope = backgroundScope)
        controller.setCleaner(fake.cleaner())
        // 갤1만, 30일 지난 글만.
        controller.startDeletion(listOf("g1"), "posting", mapOf("g1" to "갤1"), dateFilterEnabled = true, minPostAgeDaysToDelete = 30)
        runUntilStopped(controller)
        assertEquals(listOf("1", "2"), fake.deleteForms.map { it["no"] })
        assertEquals(setOf("3", "4", "5"), fake.posts.getValue("posting").map { it.no }.toSet())
        assertEquals(2, controller.runResult.value?.counts?.deleted)
    }

    /** 실제 날짜는 [TODAY], 기기 시계는 [deviceAheadDays]일 빠르다(늦으면 음수). 지워진 글의 실제 나이를 돌려준다. */
    private suspend fun TestScope.deletedAges(deviceAheadDays: Int, days: Int, recentOnly: Boolean, header: Boolean = true): Set<Int> {
        val ages = listOf(40, 30, 29, 20, 16, 7, 6, 3)
        // 번호는 디시처럼 나중에 쓴 글일수록 크다(1000 - 나이).
        fun dateOf(age: Int) = TODAY.minus(age, DateTimeUnit.DAY).toString()
        val fake = FakeGallog().apply { posts.getValue("posting") += ages.map { FakeGallog.Post("${1000 - it}", dateOf(it).replace('-', '.'), "g1", "갤1") } }
        // 실제 시각은 한국 0시 10분: 날짜 경계를 서울 시간으로 세는지도 본다.
        val realNow = TODAY.toEpochDays().toLong() * 86_400 - 9 * 3600 + 600
        val deviceNow = realNow + deviceAheadDays * 86_400L
        fun WebReply.dated() = WebReply(status, text, url, if (header) clockOffsetMillis(realNow * 1000, deviceNow * 1000, deviceNow * 1000) else null)
        val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate, scope = backgroundScope)
        controller.setCleaner(WebCleaner(fake.uid, get = { fake.get(it).dated() }, post = { u, f -> fake.post(u, f).dated() }, cookie = { "c" },
            today = { TODAY.plus(deviceAheadDays, DateTimeUnit.DAY) }, nowSeconds = { deviceNow }))
        controller.startDeletion(listOf("g1"), "posting", mapOf("g1" to "갤1"), dateFilterEnabled = true, minPostAgeDaysToDelete = days, dateRecentOnly = recentOnly)
        runUntilStopped(controller)
        return fake.deleteForms.map { 1000 - it.getValue("no").toInt() }.toSet()
    }

    @Test fun wrongDeviceClockDoesNotChangeWhatTheDateConditionDeletes() = runTest {
        for (ahead in listOf(10, -10, 0)) {
            assertEquals(setOf(30, 40), deletedAges(ahead, 30, recentOnly = false), "$ahead")
            assertEquals(setOf(3, 6), deletedAges(ahead, 7, recentOnly = true), "$ahead")
        }
        // Date 머리가 없으면 전처럼 기기 시계.
        assertEquals(setOf(30, 40), deletedAges(0, 30, recentOnly = false, header = false))
        assertEquals(setOf(20, 29, 30, 40), deletedAges(10, 30, recentOnly = false, header = false))
    }

    @Test fun clockOffsetIsZeroWheneverTheDeviceClockCouldBeRight() {
        assertEquals(0L, clockOffsetMillis(1_000_000, 1_000_400, 1_001_000))
        // 답을 받고 탭이 두 시간 멈췄다 깼다: 시계는 맞다.
        assertEquals(0L, clockOffsetMillis(1_000_000, 999_000, 8_200_000))
        assertEquals(864_000_000L, clockOffsetMillis(865_000_000, 999_000, 1_000_000))
        assertEquals(-864_000_000L, clockOffsetMillis(1_000_000, 865_000_000, 865_001_000))
    }

    @Test fun gallogRequestsReadTheDateHeader() = runTest {
        try {
            fakeFetch(864_000_000.0, true)
            for (reply in listOf(webGet("/me1", false), webPost("/me1", "a=1"))) assertTrue(reply.clockOffset!! in 863_990_000L..864_010_000L)
            fakeFetch(0.0, true)
            assertEquals(0L, webGet("/me1", false).clockOffset)
            fakeFetch(0.0, false)
            assertNull(webGet("/me1", false).clockOffset)
        } finally { restoreFetch() }
    }

    // 아이폰판 캡챠: 덮개를 닫고 이 갤로그에서 하나를 지운 뒤(디시가 캡챠를 풀어 줌) 덮개를 다시 열면 바로 다시 지워 이어 간다(앱으로 돌아온 것과 같음).
    private fun TestScope.resumeDelayAfterGallogDelete(): Long {
        val fake = FakeGallog().apply {
            captchaAfter = 1
            posts.getValue("comment") += (1..4).map { FakeGallog.Post("$it", "2026.01.0$it", "g1", "갤1") }
        }
        val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate, scope = backgroundScope)
        controller.setCleaner(fake.cleaner())
        controller.startDeletion(listOf("g1"), "comment", mapOf("g1" to "갤1"))
        var solvedAt = -1L
        var resumedAt = -1L
        var guard = 0
        while (controller.isDeleting.value && guard++ < 20_000) {
            advanceTimeBy(100); runCurrent()
            if (controller.showCaptchaDialog.value && solvedAt < 0 && testScheduler.currentTime > 3_000) {
                solvedAt = testScheduler.currentTime
                fake.captchaAfter = Int.MAX_VALUE
                WebScreen.returned()
            }
            if (solvedAt >= 0 && resumedAt < 0 && !controller.showCaptchaDialog.value) resumedAt = testScheduler.currentTime
        }
        assertFalse(controller.isDeleting.value, "삭제가 끝나지 않음")
        assertTrue(fake.deleteForms.none { !it["g-recaptcha-response"].isNullOrEmpty() })
        assertTrue(fake.posts.getValue("comment").isEmpty())
        assertEquals(4, controller.runResult.value?.counts?.deleted)
        return resumedAt - solvedAt
    }

    // 덮개를 닫아도 탭이 보이는 동안은 앱을 보는 중과 같은 10초 간격(엔진 간격은 벽시계라 가상 시간으로 못 돌려 간격만 본다).
    @Test fun closedAppStillRechecksTheCaptchaEveryTenSeconds() {
        assertEquals(CAPTCHA_RECHECK_FOREGROUND_MILLIS, captchaRecheckInterval(60_000, deleteEngineHost().foreground))
    }

    @Test fun reopeningTheAppRetriesTheCaptchaRightAway() = runTest {
        assertTrue(resumeDelayAfterGallogDelete() <= 1_000)
    }

    @Test fun engineStopsWhenLoggedOutWithoutDeletingTheRest() = runTest {
        val fake = FakeGallog().apply { posts.getValue("posting") += (1..6).map { FakeGallog.Post("$it", "2026.01.01", "g1", "갤1") } }
        val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate, scope = backgroundScope)
        controller.setCleaner(fake.cleaner())
        controller.startDeletion(listOf("g1"), "posting", mapOf("g1" to "갤1"))
        fake.afterDelete = { if (fake.deleted == 2) fake.loggedOut = true }
        runUntilStopped(controller)
        assertEquals(4, fake.posts.getValue("posting").size)
        assertTrue(controller.runResult.value == null)
        assertTrue(controller.stopReason.value.orEmpty().isNotEmpty())
    }

    @Test fun engineStopsWhenTheGallogListCannotBeRead() = runTest {
        val fake = FakeGallog().apply { listBlank = true; posts.getValue("posting") += FakeGallog.Post("1", "2026.01.01", "g1", "갤1") }
        val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate, scope = backgroundScope)
        controller.setCleaner(fake.cleaner())
        controller.startDeletion(listOf("g1"), "posting", mapOf("g1" to "갤1"))
        runUntilStopped(controller)
        assertTrue(fake.deleteForms.isEmpty())
        assertTrue(controller.stopReason.value.orEmpty().isNotEmpty())
    }

    @Test fun userStopEndsTheRunAndSendsNoMore() = runTest {
        val fake = FakeGallog().apply { posts.getValue("posting") += (1..6).map { FakeGallog.Post("$it", "2026.01.01", "g1", "갤1") } }
        val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate, scope = backgroundScope)
        controller.setCleaner(fake.cleaner())
        controller.startDeletion(listOf("g1"), "posting", mapOf("g1" to "갤1"))
        fake.afterDelete = { if (fake.deleted == 2) controller.stopDeletion() }
        runUntilStopped(controller)
        val sent = fake.deleteForms.size
        advanceTimeBy(60_000); runCurrent()
        assertEquals(sent, fake.deleteForms.size)
        assertEquals(4, fake.posts.getValue("posting").size)
    }
}

private suspend fun WebCleaner.check2CaptchaKeyWith(reply: WebReply): Boolean? =
    WebCleaner("x", crossGet = { reply }, cookie = { null }, today = { TODAY }).check2CaptchaKey("k")

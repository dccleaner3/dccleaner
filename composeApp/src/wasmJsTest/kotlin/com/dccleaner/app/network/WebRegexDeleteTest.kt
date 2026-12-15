package com.dccleaner.app.network

import com.dccleaner.app.runtime.DccleanerExecutionTiming
import com.dccleaner.app.runtime.DccleanerTaskController
import com.dccleaner.app.runtime.deleteEngineHost
import com.dccleaner.app.runtime.deletionRegexProblemCode
import com.dccleaner.app.runtime.validateDeletionRegex
import com.dccleaner.app.web.WebReply
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** 가짜 갤로그(글 제목·댓글 내용을 정할 수 있다). 목록 GET·삭제 POST에 앱이 받는 모양으로 답하고 받은 삭제 요청을 적는다. */
private class TextGallog(val uid: String = "me1") {
    class Item(val no: String, val text: String)
    val items = mutableMapOf("posting" to mutableListOf<Item>(), "comment" to mutableListOf<Item>())
    val deleted = mutableListOf<String>()

    fun get(path: String): WebReply {
        val cno = path.substringAfter("cno=", "").substringBefore('&')
        val type = path.substringBefore('?').split('/').filter(String::isNotEmpty).getOrNull(1)
        val all = type?.let { items.getValue(it).asReversed() }.orEmpty()
        val rows = all.joinToString("") { item ->
            val body = if (type == "posting") "<div class=\"galltit\"><strong>${item.text}</strong></div>" else "<p class=\"txt\">${item.text}</p>"
            "<li data-no=\"${item.no}\"><div class=\"gall_linkbox\"><a class=\"link\" href=\"https://gall.dcinside.com/board/view/?id=g1&no=${item.no}\">$body" +
                "<div class=\"nameday\"><span class=\"gall_name\">갤1</span><span class=\"date\">2026.01.01</span></div></a></div></li>"
        }
        val list = if (type == null) "" else "<ul class=\"cont_listbox\">$rows</ul><div class=\"bottom_paging_box\"><em>1</em></div>"
        val html = "<html><body><a class=\"btn_top_loginout\">로그아웃</a><div class=\"option_sort gallog\"><div><ul><li data-value=\"\">전체</li>" +
            "<li data-value=\"g1\">갤1</li></ul></div><span class=\"num\">(${all.size})</span></div><script>select_ul(this, 'filter', '$cno');</script>$list</body></html>"
        return WebReply(200, html, "https://gallog.dcinside.com$path")
    }

    fun post(url: String, form: String): WebReply {
        val no = form.split('&').firstOrNull { it.startsWith("no=") }?.substringAfter('=').orEmpty()
        deleted += no
        for (list in items.values) list.removeAll { it.no == no }
        return WebReply(200, "{\"result\":\"success\"}", url)
    }

    fun cleaner() = WebCleaner(
        uid, get = { get(it) }, post = { url, form -> post(url, form) }, crossGet = { WebReply(0, "막힘", "") }, cookie = { if (it == "ci_c") "tok" else null },
        today = { LocalDate(2026, 12, 14) }, retryDelayMillis = 10_000L, twoCaptchaPollMillis = 10_000L, nowSeconds = { 0L }
    )
}

/** 웹 판 정규식 조건: 앱과 같은 검사·같은 판정으로, 조건 밖 글·댓글에는 삭제 요청을 하나도 보내지 않는다. */
class WebRegexDeleteTest {
    private suspend fun TestScope.runUntilStopped(controller: DccleanerTaskController) {
        var guard = 0
        while (controller.isDeleting.value && guard++ < 20_000) { advanceTimeBy(500); runCurrent() }
        assertFalse(controller.isDeleting.value, "삭제가 끝나지 않음")
    }

    private val titles = listOf("1" to "[공지] 이벤트", "2" to "오늘 점심 광고", "3" to "AD 홍보", "4" to "일기", "5" to "무료 ad 나눔", "6" to "ㅋㅋㅋ")

    private suspend fun TestScope.runPosts(regex: String, negate: Boolean): Pair<List<String>, Set<String>> {
        val fake = TextGallog().apply { items.getValue("posting") += titles.map { (no, t) -> TextGallog.Item(no, t) } }
        val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate, scope = backgroundScope)
        controller.setCleaner(fake.cleaner())
        controller.startDeletion(listOf("g1"), "posting", mapOf("g1" to "갤1"), postContentFilterEnabled = true, postContentRegex = regex,
            postContentRegexNegate = negate)
        runUntilStopped(controller)
        return fake.deleted to fake.items.getValue("posting").map { it.no }.toSet()
    }

    @Test fun postTitleRegexDeletesOnlyMatchingPosts() = runTest {
        val (deleted, left) = runPosts("/광고|홍보|ad/i", negate = false)
        assertEquals(setOf("2", "3", "5"), deleted.toSet())
        assertEquals(3, deleted.size)
        assertEquals(setOf("1", "4", "6"), left)
    }

    @Test fun negateDeletesOnlyPostsThatDoNotMatch() = runTest {
        val (deleted, left) = runPosts("^\\[공지\\]", negate = true)
        assertEquals(setOf("2", "3", "4", "5", "6"), deleted.toSet())
        assertEquals(setOf("1"), left)
    }

    @Test fun longCommentsMayBeCutAndAreKeptWhenNegated() = runTest {
        val fake = TextGallog().apply {
            items.getValue("comment") += listOf(TextGallog.Item("11", "ㅋㅋㅋ"), TextGallog.Item("12", "좋은 글이네요"),
                TextGallog.Item("13", "가".repeat(185)), TextGallog.Item("14", "ㅎㅎ"))
        }
        val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate, scope = backgroundScope)
        controller.setCleaner(fake.cleaner())
        controller.startDeletion(listOf("g1"), "comment", mapOf("g1" to "갤1"), commentContentFilterEnabled = true, commentRegexFilter = "좋은",
            commentContentRegexNegate = true)
        runUntilStopped(controller)
        // 맞지 않는 것만: 11·14만. 12는 맞아서, 13은 180자 넘어 뒤가 잘렸을 수 있어 남긴다(앱과 같음).
        assertEquals(setOf("11", "14"), fake.deleted.toSet())
        assertEquals(2, fake.deleted.size)
    }

    @Test fun startCheckAndHostUseTheAppRules() {
        assertNull(deletionRegexProblemCode("광고|홍보"))
        assertEquals("syntax", deletionRegexProblemCode("(?=광고)광고"))
        assertEquals("too_large", deletionRegexProblemCode("(a{100}){100}"))
        assertEquals("matches_empty", deletionRegexProblemCode("광고|"))
        assertEquals("ambiguous_flags", deletionRegexProblemCode("/board/view"))
        assertEquals("댓글 내용 정규식의 반복이 너무 많아요. 더 짧게 바꿔 주세요.",
            assertFailsWith<IllegalArgumentException> { "(a{100}){100}".validateDeletionRegex(enabled = true, label = "댓글 내용") }.message)
        val host = deleteEngineHost()
        assertEquals(true, host.regexSelects("/AD/i", "ad 나눔", negate = false, mayBeCut = false) {})
        assertEquals(false, host.regexSelects("/AD/i", "일기", negate = false, mayBeCut = false) {})
        // 쓸 수 없는 식(예전 저장분)은 남긴다.
        assertNull(host.regexSelects("(.)\\1", "aa", negate = true, mayBeCut = false) {})
    }
}

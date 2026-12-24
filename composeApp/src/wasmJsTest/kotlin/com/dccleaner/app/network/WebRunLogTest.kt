package com.dccleaner.app.network

import com.dccleaner.app.web.WebReply
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@JsFun("(s) => decodeURIComponent(s.replace(/\\+/g, ' '))")
private external fun decodeForm(s: String): String

private fun field(body: String, name: String): String? =
    body.split('&').firstOrNull { decodeForm(it.substringBefore('=')) == name }?.let { decodeForm(it.substringAfter('=')) }

class WebRunLogTest {
    @Test fun logTextMatchesTheAppFormat() {
        // 앱 formatCleanerRunLog("%04d.%02d - 글 %s개, 댓글 %s개", Locale.KOREA 쉼표)와 같은 글자.
        val text = nextRunLogText(
            "[디시클리너 모바일 & PC 가동 내역]\n2026.11 - 글 1,234개, 댓글 2개\n2025.03 - 글 5개, 댓글 0개\n\n총합 – 글 1,239개, 댓글 2개",
            2026, 12, 3, 4_000
        )
        assertEquals(
            "[디시클리너 모바일 & PC 가동 내역]\n2025.03 - 글 5개, 댓글 0개\n2026.11 - 글 1,234개, 댓글 2개\n2026.12 - 글 3개, 댓글 4,000개\n\n총합 – 글 1,242개, 댓글 4,002개",
            text
        )
        // 같은 달은 더한다. 없는 달(13월)은 버린다(앱 YearMonth.of 실패와 같음).
        assertEquals(mapOf((2026 to 12) to (5 to 6)), parseRunLog(nextRunLogText("2026.12 - 글 2개, 댓글 2개\n2026.13 - 글 9개, 댓글 9개", 2026, 12, 3, 4)))
        assertEquals("a\nb", normalizeRunLogText(" a \r\n b \r"))
    }

    @Test fun onlyMyOwnRunLogsAreRead() {
        val html = """<ul id="gb_comments">""" +
            entry("2", "me1", "[디시클리너 모바일 & PC 가동 내역]<br />2026.11 - 글 1개, 댓글 2개") +
            entry("1", "other", "[디시클리너 모바일 & PC 가동 내역]<br />남이 쓴 것") +
            entry("0", "me1", "그냥 인사") +
            """</ul><div class="bottom_paging_box iconpaging"><em>1</em><a href="?p=2">2</a></div>"""
        val page = parseRunLogPage(html, 1, "me1")
        assertEquals(listOf(RunLogEntry("2", "[디시클리너 모바일 & PC 가동 내역]\n2026.11 - 글 1개, 댓글 2개")), page.entries)
        assertTrue(page.hasNextPage)
        assertFalse(parseRunLogPage(html, 2, "me1").hasNextPage)
    }

    /** 앱 OddDcResponseCleanerTest.guestbookRunLogReadsOnlyExistingPagesAndDeletesOldEntriesOnce와 같은 사례(가짜 디시). */
    @Test fun runLogIsWrittenAndOnlyMyOldEntryIsDeletedOnce() = runTest {
        val entries = mutableListOf(
            Triple("93001", "tester", "[디시클리너 모바일 & PC 가동 내역]<br />2026.11 - 글 1개, 댓글 2개<br /><br />총합 – 글 1개, 댓글 2개"),
            Triple("93000", "other", "안녕하세요")
        )
        val deletes = mutableListOf<String>()
        val written = mutableListOf<String>()
        val reads = mutableListOf<String>()
        fun page(p: Int): String = if (p > 1) """<script type="text/javascript">location.replace("?p=1");</script>""" else
            """<html><body><ul id="gb_comments" class="cont_listbox">""" + entries.joinToString("") { (head, writer, memo) -> entry(head, writer, memo) } +
                """</ul><div class="bottom_paging_box iconpaging"><em>1</em></div></body></html>"""
        val cleaner = WebCleaner(
            "tester",
            get = { url -> reads += url; if (url.startsWith("/tester/guestbook")) WebReply(200, page(url.substringAfter("?p=", "1").toInt()), url) else WebReply(404, "", url) },
            post = { u, _ -> WebReply(500, "", u) },
            cookie = { if (it == "ci_c") "fake" else null },
            today = { LocalDate(2026, 12, 14) },
            runLogRecheckMillis = 1_500L,
            postFrom = { url, body, _ ->
                when {
                    url.endsWith("/guestbook_ajax/write") -> {
                        val memo = field(body, "memo").orEmpty()
                        written += memo
                        entries.add(0, Triple("93002", "tester", memo.replace("\n", "<br />")))
                        WebReply(200, """{"result":"success"}""", url)
                    }
                    url.endsWith("/guestbook_ajax/delete") -> {
                        val head = field(body, "headnum").orEmpty()
                        assertEquals("fake", field(body, "ci_t"))
                        deletes += head
                        entries.removeAll { it.first == head }
                        WebReply(200, """{"result":"success"}""", url)
                    }
                    else -> WebReply(404, "", url)
                }
            }
        )
        val log = mutableListOf<String>()
        assertTrue(cleaner.recordCleanerRunGuestbookLog(3, 4) { log += it })
        assertEquals(listOf("93001"), deletes) // 남의 글은 두고 내 이전 기록만 한 번
        assertTrue(reads.size <= 2, "한 쪽뿐인 방명록을 ${reads.size}번 읽음: $reads")
        assertEquals("[디시클리너 모바일 & PC 가동 내역]\n2026.11 - 글 1개, 댓글 2개\n2026.12 - 글 3개, 댓글 4개\n\n총합 – 글 4개, 댓글 6개", written.single())
        assertEquals("✅ 이전 가동 기록 1개 삭제 완료", log.last())
    }

    @Test fun nothingDeletedMeansNothingWritten() = runTest {
        val cleaner = WebCleaner("tester", get = { error("읽으면 안 됨") }, post = { u, _ -> WebReply(500, "", u) }, cookie = { null },
            postFrom = { _, _, _ -> error("보내면 안 됨") })
        assertTrue(cleaner.recordCleanerRunGuestbookLog(0, 0) {})
    }

    @Test fun firstPageFailureStopsBeforeWriting() = runTest {
        val cleaner = WebCleaner("tester", get = { WebReply(500, "", it) }, post = { u, _ -> WebReply(500, "", u) }, cookie = { "c" },
            postFrom = { _, _, _ -> error("보내면 안 됨") })
        val log = mutableListOf<String>()
        assertFalse(cleaner.recordCleanerRunGuestbookLog(1, 0) { log += it })
        assertEquals("⚠️ 기존 방명록 가동 기록 조회 실패", log.last())
    }

    /** 앱 OddDcResponseCleanerTest.runLogIsNotRewrittenWhenALaterGuestbookPageCannotBeRead와 같은 사례. */
    @Test fun laterPageFailureStopsBeforeWriting() = runTest {
        val first = """<ul id="gb_comments">""" + entry("93009", "other", "안녕하세요") +
            """</ul><div class="bottom_paging_box iconpaging"><em>1</em><a href="?p=2">2</a></div>"""
        for (broken in listOf(WebReply(500, "", ""), WebReply(200, "", ""), WebReply(200, "<html><body>점검 중</body></html>", ""))) {
            val cleaner = WebCleaner("tester", get = { if ("?p=" in it) broken else WebReply(200, first, it) }, post = { u, _ -> WebReply(500, "", u) },
                cookie = { "c" }, postFrom = { _, _, _ -> error("보내면 안 됨") })
            val log = mutableListOf<String>()
            assertFalse(cleaner.recordCleanerRunGuestbookLog(1, 0) { log += it })
            assertEquals("⚠️ 기존 방명록 가동 기록 조회 실패", log.last())
        }
    }

    @Test fun twoRecordsKeepTheLargerOldTotals() {
        assertEquals(mapOf((2025 to 3) to (500 to 7), (2026 to 11) to (90 to 2)),
            parseRunLog("2026.11 - 글 1개, 댓글 2개\n2025.03 - 글 500개, 댓글 7개\n2026.11 - 글 90개, 댓글 1개"))
    }

    /** 앱 OddDcResponseCleanerTest의 runLogIsNotWrittenWhenTheFirstPageIsNotAGuestbook·firstRunLogIsWrittenToAnEmptyGuestbook과 같은 사례. */
    @Test fun firstPageMustBeAGuestbookButMayBeEmpty() = runTest {
        suspend fun record(first: String): Pair<Boolean, List<String>> {
            val written = mutableListOf<String>()
            val cleaner = WebCleaner("tester",
                get = { WebReply(200, if (written.isEmpty()) "<html><body>$first</body></html>" else """<ul id="gb_comments">${entry("1", "tester", written.last().replace("\n", "<br />"))}</ul>""", it) },
                post = { u, _ -> WebReply(500, "", u) }, cookie = { "c" },
                postFrom = { url, body, _ ->
                    assertTrue(url.endsWith("/guestbook_ajax/write"), url)
                    written += field(body, "memo").orEmpty()
                    WebReply(200, """{"result":"success"}""", url)
                })
            return cleaner.recordCleanerRunGuestbookLog(3, 4) {} to written
        }
        assertEquals(false to emptyList(), record("점검 중"))
        val writeBox = """<div class="cmt_write_box gallog clear"></div>"""
        for (empty in listOf("""$writeBox<div class="gallog_empty"> 방명록이 없습니다. </div>""", writeBox, """<div class="gallog_empty"> 방명록이 없습니다. </div>""")) {
            val (ok, written) = record(empty)
            assertTrue(ok)
            assertTrue("총합 – 글 3개, 댓글 4개" in written.single())
        }
    }
}

private fun entry(head: String, writer: String, memo: String) =
    """<li id="guestbook_$head" data-no="$head" data-headnum="$head" class=" "><div class="inr clear"><div class="cont box1">
    <button type="button" class="writer_info"><em class='nickname in' title='닉'>닉</em></button>
    <div class="user_data" style="display:none"><ul class="user_data_list"><li class="bg_grey"><a href="/$writer" target="_blank">갤로그 가기</a></li></ul></div>
    </div><div class="cont box2"><p class="txt memo">$memo</p></div></div></li>"""

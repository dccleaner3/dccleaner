package com.dccleaner.app.network

import com.dccleaner.app.dm.DmEntry
import com.dccleaner.app.dm.DmPage
import com.dccleaner.app.web.parseHtml
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.toInstant
import org.w3c.dom.Element
import org.w3c.dom.asList

// 아이폰 사파리용 방명록 풀기·쓰기 글자: 앱 Cleaner(방명록 가동 기록)·GuestbookUserListFetcher와 같은 규칙을 브라우저 DOM으로.
// 바꾸면 앱 쪽과 같이 바꾼다.

/** 앱 Cleaner의 CleanerRunLogEntry와 같음. */
internal data class RunLogEntry(val headnum: String, val memo: String)

/** 방명록 한 쪽에서 읽은 내 가동 기록과 다음 쪽이 있는지. */
internal class RunLogPage(val entries: List<RunLogEntry>, val hasNextPage: Boolean)

/** 끝을 넘은 쪽은 `location.replace("?p=1")`만 온다(앱 Cleaner와 같은 식). */
internal val GUESTBOOK_PAST_END_SCRIPT = Regex("""location\.replace\(\s*["']\?p=\d+["']\s*\)""")

private val RUN_LOG_MARKERS = listOf("[디시클리너 모바일 & PC 가동 내역]", "[디시클리너 모바일 가동 내역]", "[디시클리너 가동내역]", "디시클리너 가동로그")

/** 앱 loadCleanerRunLogEntries의 한 쪽 풀기: [targetUserId]가 쓴 가동 기록만. */
internal fun parseRunLogPage(html: String, page: Int, targetUserId: String): RunLogPage {
    val doc = parseHtml(html)
    // 다음 쪽 링크가 없으면 마지막 쪽이다(한 쪽뿐이면 쪽 칸이 <em>1</em>뿐).
    val hasNextPage = doc.querySelectorAll(".bottom_paging_box a").asList().filterIsInstance<Element>()
        .any { it.jsoupText() == "${page + 1}" || it.classList.contains("page_next") }
    val entries = doc.querySelectorAll("#gb_comments li").asList().filterIsInstance<Element>().mapNotNull { item ->
        val writerHref = item.querySelector(".user_data_list a[href]")?.getAttribute("href").orEmpty()
        val writerId = writerHref.trim('/').substringBefore('/').substringBefore('?')
        val memo = item.querySelector(".txt.memo") ?: item.querySelector(".memo")
        val memoText = memo?.let(::memoTextWithLineBreaks).orEmpty()
        val headnum = item.getAttribute("data-headnum").orEmpty()
        val isMyLog = writerId == targetUserId && RUN_LOG_MARKERS.any { it in memoText }
        if (isMyLog && headnum.isNotBlank()) RunLogEntry(headnum, memoText) else null
    }
    return RunLogPage(entries, hasNextPage)
}

/** 앱 memoTextWithLineBreaks: br은 줄바꿈, 줄마다 jsoup text()처럼. */
private fun memoTextWithLineBreaks(element: Element): String =
    element.innerHTML.replace(Regex("(?i)<br\\s*/?>"), "\n").lines()
        .joinToString("\n") { line -> parseHtml("<body>$line</body>").body?.jsoupText().orEmpty() }
        .trim()

internal fun normalizeRunLogText(text: String): String =
    text.replace("\r\n", "\n").replace('\r', '\n').lines().joinToString("\n") { it.trim() }.trim()

/** 연·월 → (글, 댓글). 앱 parseCleanerRunLog와 같은 식. 없는 달(13월 등)은 버린다. 같은 달이 여러 번이면(기록이 둘 이상) 큰 수. */
internal fun parseRunLog(text: String): Map<Pair<Int, Int>, Pair<Int, Int>> {
    val lineRegex = Regex("""(20\d{2})\.(\d{2})\s*[-–]\s*글\s*([\d,]+)개,\s*댓글\s*([\d,]+)개""")
    return lineRegex.findAll(text).mapNotNull { match ->
        val (year, month, posts, comments) = match.destructured
        val m = month.toInt()
        if (m !in 1..12) return@mapNotNull null
        (year.toInt() to m) to ((posts.replace(",", "").toIntOrNull() ?: 0) to (comments.replace(",", "").toIntOrNull() ?: 0))
    }.groupBy({ it.first }, { it.second }).mapValues { (_, counts) -> counts.maxOf { it.first } to counts.maxOf { it.second } }
}

/** 앱 formatCleanerRunLog와 같은 글자(달은 오래된 순, 수는 쉼표). */
internal fun formatRunLog(rows: Map<Pair<Int, Int>, Pair<Int, Int>>): String {
    fun count(n: Int) = com.dccleaner.app.text.grouped(n.toLong())
    val sorted = rows.entries.sortedWith(compareBy({ it.key.first }, { it.key.second }))
    return buildString {
        appendLine("[디시클리너 모바일 & PC 가동 내역]")
        sorted.forEach { (month, c) ->
            appendLine("${month.first.toString().padStart(4, '0')}.${month.second.toString().padStart(2, '0')} - 글 ${count(c.first)}개, 댓글 ${count(c.second)}개")
        }
        appendLine()
        append("총합 – 글 ${count(sorted.sumOf { it.value.first })}개, 댓글 ${count(sorted.sumOf { it.value.second })}개")
    }
}

/** 지난 기록에 이번 달(한국 시간) 지운 수를 더한 새 기록 글자. */
internal fun nextRunLogText(existingMemo: String?, year: Int, month: Int, deletedPosts: Int, deletedComments: Int): String {
    val rows = existingMemo?.let(::parseRunLog).orEmpty().toMutableMap()
    val current = rows[year to month] ?: (0 to 0)
    rows[year to month] = (current.first + deletedPosts) to (current.second + deletedComments)
    return formatRunLog(rows)
}

/** 방명록 쓰기 폼(앱 Cleaner.writeGuestbook과 같은 칸·순서). ci_t는 있을 때만. */
internal fun guestbookWriteForm(ciT: String, memo: String, secret: Boolean = false): LinkedHashMap<String, String> =
    linkedMapOf<String, String>().apply {
        if (ciT.isNotBlank()) put("ci_t", ciT)
        put("memo", memo)
        put("is_secret", if (secret) "1" else "0")
    }

/** 앱 GuestbookUserListFetcher.extractUserListText: 페이지에 pre가 있으면 그 글자, 없으면 받은 글자 그대로에서 빈 줄을 뺀다. */
internal fun extractUserListText(response: String): String {
    val source = parseHtml(response).querySelector("pre")?.textContent ?: response
    return source.lines().map { it.trim() }.filter { it.isNotBlank() }.joinToString("\n")
}

private val DM_DATE = Regex("""(\d{4})\.(\d{2})\.(\d{2}) (\d{2}:\d{2}:\d{2})""")

/** 앱 parseDmPage와 같은 답. 방명록 화면이 아니면 null. */
internal fun parseDmPage(html: String, page: Int): DmPage? {
    val doc = parseHtml(html)
    val items = doc.querySelectorAll("#gb_comments li[data-no]").asList().filterIsInstance<Element>()
    if (doc.querySelector(".cmt_write_box") == null && items.isEmpty() && doc.querySelector(".gallog_empty, #gb_comments") == null) return null
    fun idOf(href: String) = href.trim('/').substringBefore('/').substringBefore('?').lowercase()
    fun numberOf(item: Element) = item.getAttribute("data-no")?.toLongOrNull()
    val form = doc.querySelector("form#gb_form")
    return DmPage(
        entries = items.mapNotNull { li ->
            val no = numberOf(li) ?: return@mapNotNull null
            val writer = idOf(li.querySelector(".user_data_list a[href]")?.getAttribute("href").orEmpty())
            if (writer.isEmpty()) return@mapNotNull null
            val memo = li.querySelector(".txt.memo") ?: li.querySelector(".memo") ?: return@mapNotNull null
            val at = DM_DATE.matchEntire(li.querySelector(".date")?.jsoupText().orEmpty())?.destructured?.let { (y, m, d, time) ->
                runCatching { LocalDateTime.parse("$y-$m-${d}T$time").toInstant(UtcOffset(hours = 9)).toEpochMilliseconds() }.getOrNull()
            } ?: 0L
            DmEntry(no, writer, li.querySelector(".nickname")?.jsoupText().orEmpty(), memo.jsoupText(), at, li.getAttribute("data-headnum").orEmpty())
        },
        hasNext = doc.querySelectorAll(".bottom_paging_box a").asList().filterIsInstance<Element>().any { it.jsoupText() == "${page + 1}" || it.classList.contains("page_next") },
        viewer = form?.querySelector("a.writer_info[href]")?.getAttribute("href")?.let(::idOf)?.ifEmpty { null },
        writable = form != null,
        numbers = items.mapNotNull(::numberOf)
    )
}

package com.dccleaner.app.dm

import org.jsoup.Jsoup
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd HH:mm:ss")
private val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")

/** 방명록 화면이 아니면 null. */
internal fun parseDmPage(html: String, page: Int): DmPage? {
    val doc = Jsoup.parse(html)
    val box = doc.selectFirst(".cmt_write_box")
    val items = doc.select("#gb_comments li[data-no]")
    if (box == null && items.isEmpty() && doc.selectFirst(".gallog_empty, #gb_comments") == null) return null
    fun idOf(href: String) = href.trim('/').substringBefore('/').substringBefore('?').lowercase()
    val form = doc.selectFirst("form#gb_form")
    return DmPage(
        entries = items.mapNotNull { li ->
            val no = li.attr("data-no").toLongOrNull() ?: return@mapNotNull null
            val writer = idOf(li.selectFirst(".user_data_list a[href]")?.attr("href").orEmpty())
            if (writer.isEmpty()) return@mapNotNull null
            val memo = li.selectFirst(".txt.memo") ?: li.selectFirst(".memo") ?: return@mapNotNull null
            val at = runCatching { LocalDateTime.parse(li.selectFirst(".date")!!.text().trim(), DATE).atZone(SEOUL).toInstant().toEpochMilli() }.getOrDefault(0L)
            DmEntry(no, writer, li.selectFirst(".nickname")?.text().orEmpty(), memo.text(), at, li.attr("data-headnum"))
        },
        hasNext = doc.select(".bottom_paging_box a").any { it.text().trim() == "${page + 1}" || it.hasClass("page_next") },
        viewer = form?.selectFirst("a.writer_info[href]")?.attr("href")?.let(::idOf)?.ifEmpty { null },
        writable = form != null,
        numbers = items.mapNotNull { it.attr("data-no").toLongOrNull() }
    )
}

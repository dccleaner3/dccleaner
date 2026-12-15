package com.dccleaner.app.ranking

import com.dccleaner.app.network.jsoupText
import com.dccleaner.app.text.urlDecode
import com.dccleaner.app.web.WebReply
import com.dccleaner.app.web.parseHtml
import com.dccleaner.app.web.webCrossBytes
import com.dccleaner.app.web.webCrossRequest
import com.dccleaner.app.web.webEncodeUri
import com.dccleaner.app.web.webHoldAwake
import org.w3c.dom.Element
import org.w3c.dom.asList

/*
 * 아이폰 사파리의 갤창랭킹 요청·풀기. 앱(OkHttp·Jsoup, GalleryRankingJvm.kt)과 같은 주소·같은 칸을 읽는다.
 * 사파리(Userscripts 요청)는 아이폰 UA라 PC 게시판 주소가 page·list_num을 버린 채 모바일 목록으로 옮겨 간다
 * (2026-12-14 확인: gall.dcinside.com/mgallery/board/lists/?id=github&page=1&list_num=100 → m.dcinside.com/board/github).
 * 모바일 목록은 지난 글의 시각이 날짜뿐이라 활동시간을 앱처럼 셀 수 없다. 그래서 앱과 같은 PC 브라우저 이름(User-Agent)을 실어 보낸다
 * (WebKit은 XHR의 User-Agent 머리를 막지 않는다 — Playwright WebKit으로 확인). 그래도 모바일로 옮겨 가면 멈추고 알린다.
 * 댓글 API(POST /board/comment/)는 쿠키·Referer 없이 X-Requested-With만 있어도 답한다(2026-12-14 공개 글로 확인).
 */

private val PC_HEADERS = mapOf("User-Agent" to GalleryRankingCrawler.USER_AGENT)

/** 사파리가 PC 화면 대신 모바일 화면을 받았다(브라우저 이름을 못 바꿈). 다시 해도 같다. */
internal const val MOBILE_REDIRECT_MESSAGE = "아이폰에서 갤러리 목록을 PC 화면으로 받지 못했어요. PC나 안드로이드 앱에서 만들어 주세요"

internal actual fun defaultRankingHttp(): RankingHttp = WebRankingHttp()

internal actual fun holdRankingAwake(): AutoCloseable = webHoldAwake()

/** 갤 대문 그림 한도(디시콘 그림과 같음). */
private const val COVER_MAX_BYTES = 4 * 1024 * 1024

/** [send]는 테스트가 가짜 응답으로 바꿔 끼운다(method, url, headers, body). */
internal class WebRankingHttp(
    private val send: suspend (String, String, Map<String, String>, String?) -> WebReply = ::webCrossRequest,
    private val sendBytes: suspend (String, Map<String, String>) -> ByteArray? = { url, headers -> webCrossBytes(url, headers, COVER_MAX_BYTES) }
) : RankingHttp {
    override suspend fun get(url: String): RankingHttp.Reply? = send("GET", url, PC_HEADERS, null).toReply(url)

    override suspend fun post(url: String, form: List<Pair<String, String>>, headers: Map<String, String>): RankingHttp.Reply? {
        val body = form.joinToString("&") { (k, v) -> webEncodeUri(k) + "=" + webEncodeUri(v) }
        val all = PC_HEADERS + headers + ("Content-Type" to "application/x-www-form-urlencoded; charset=UTF-8")
        return send("POST", url, all, body).toReply(url)
    }

    override suspend fun bytes(url: String): ByteArray? = sendBytes(url, PC_HEADERS)

    private fun WebReply.toReply(asked: String): RankingHttp.Reply? {
        if (status == 0) return null
        val finalUrl = url.ifEmpty { asked }
        if (RankingHtml.splitUrl(finalUrl)?.first == "m.dcinside.com" && RankingHtml.splitUrl(asked)?.first != "m.dcinside.com")
            throw GalleryRankingException(MOBILE_REDIRECT_MESSAGE)
        return RankingHttp.Reply(status, text, finalUrl)
    }
}

private fun Element.all(selector: String): List<Element> = querySelectorAll(selector).asList().filterIsInstance<Element>()
private fun Element.first(selector: String): Element? = querySelector(selector)
/** jsoup attr처럼: 없으면 빈 칸. */
private fun Element.attr(name: String): String = getAttribute(name).orEmpty()

// 자바 URI가 받지 않는 글자(띄어쓰기 등)가 있으면 앱처럼 주소로 보지 않는다.
private val URI_ILLEGAL = Regex("""[\s"<>\\^`{|}]""")
private val COVER_STYLE = Regex("""background-image\s*:\s*url\(\s*['"]?([^'")\s]+)""")

internal actual object RankingHtml {
    actual fun listPage(html: String): List<RankingPost> =
        parseHtml(html).querySelectorAll("tbody.listwrap2 tr.us-post, .gall_list tbody tr.us-post").asList()
            .filterIsInstance<Element>().mapNotNull { row ->
                if (row.attr("data-type") == "icon_notice" || row.first("em.icon_notice") != null) return@mapNotNull null
                val no = row.first(".gall_num")?.jsoupText()?.trim()?.toLongOrNull() ?: return@mapNotNull null
                val writer = row.first(".gall_writer") ?: return@mapNotNull null
                val time = row.first(".gall_date")?.getAttribute("title")?.let(::parseDcDateTime) ?: return@mapNotNull null
                val uid = writer.attr("data-uid").trim()
                val icon = writer.first("a.writer_nikcon img")?.attr("src").orEmpty()
                RankingPost(
                    title = row.all(".gall_tit > a").firstOrNull { !it.classList.contains("reply_numbox") }?.jsoupText()?.trim().orEmpty(),
                    views = row.first(".gall_count")?.jsoupText()?.trim()?.replace(",", "")?.toIntOrNull() ?: 0,
                    concept = isConceptType(row.attr("data-type")),
                    recommendConcept = "recom" in row.attr("data-type"),
                    recommends = row.first(".gall_recommend")?.jsoupText()?.trim()?.replace(",", "")?.toIntOrNull() ?: 0,
                    no = no,
                    nick = writer.attr("data-nick").ifBlank { writer.first("em")?.jsoupText().orEmpty() }.trim(),
                    uid = uid,
                    ip = if (uid.isBlank()) writer.attr("data-ip").trim() else "",
                    nickType = GalleryRankingCrawler.nickType(uid, icon),
                    iconUrl = iconUrl(icon),
                    time = time,
                    commentCount = row.first(".reply_numbox .reply_num")?.jsoupText()
                        ?.trim('[', ']', ' ')?.substringBefore('/')?.toIntOrNull() ?: 0
                )
            }.distinctBy { it.no }

    actual fun coverUrl(html: String): String? {
        val doc = parseHtml(html)
        doc.querySelectorAll(".mintro_imgbox span.cover[style]").asList().filterIsInstance<Element>()
            .firstNotNullOfOrNull { COVER_STYLE.find(it.attr("style"))?.groupValues?.get(1) }?.let { return it.trim() }
        return (doc.querySelector(".gall_info .imgbox img[data-src]"))?.attr("data-src")?.trim()?.takeIf { it.startsWith("http") }
    }

    actual fun titleName(html: String): String? =
        parseHtml(html).querySelector("title")?.jsoupText().orEmpty().substringBefore(" - ").trim().takeIf(String::isNotEmpty)

    actual fun defaultNick(html: String): String? =
        parseHtml(html).querySelector("#gall_nick_name")?.attr("value")?.trim()?.takeIf(String::isNotEmpty)

    actual fun iconUrl(raw: String): String {
        val src = if ('<' in raw) parseHtml(raw).querySelector("img")?.attr("src").orEmpty() else raw.trim()
        if (src.isEmpty() || URI_ILLEGAL.containsMatchIn(src)) return ""
        val resolved = resolveUrl(src) ?: return ""
        val host = splitUrl(resolved)?.first ?: return ""
        return if (GalleryRankingCrawler.isDcHost(host)) resolved.replaceFirst("http://", "https://") else ""
    }

    /** 자바 URI처럼 글자로 나눈다(사파리 URL은 주소를 고쳐 써서 앱과 달라질 수 있다). */
    actual fun splitUrl(text: String): Triple<String, String, String?>? {
        if (URI_ILLEGAL.containsMatchIn(text) || "://" !in text) return null
        val afterScheme = text.substringAfter("://")
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val host = authority.substringAfterLast('@').substringBefore(':').lowercase().ifEmpty { return null }
        val rest = afterScheme.removePrefix(authority)
        val path = runCatching { urlDecode(rest.substringBefore('?').substringBefore('#').replace("+", "%2B")) }.getOrNull() ?: return null
        val query = if ('?' in rest.substringBefore('#')) rest.substringAfter('?').substringBefore('#') else null
        return Triple(host, path, query)
    }

    actual fun decodeQueryValue(text: String): String = urlDecode(text)

    /** gall.dcinside.com 기준으로 상대 주소를 푼다(자바 URI.resolve처럼 "//"·"/"·"http" 시작만 쓰인다). */
    private fun resolveUrl(src: String): String? = when {
        src.startsWith("http://") || src.startsWith("https://") -> src
        src.startsWith("//") -> "https:$src"
        src.startsWith("/") -> "https://gall.dcinside.com$src"
        "://" in src -> null
        else -> "https://gall.dcinside.com/$src"
    }
}

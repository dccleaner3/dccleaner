package com.dccleaner.app.network

import com.dccleaner.app.model.CollectedPost
import com.dccleaner.app.model.GallListResult
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.recap.RecapGuestHome
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.datetime.DateTimeUnit
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.w3c.dom.asList

// 아이폰 사파리용 갤로그 풀기: 앱(jsoup, Cleaner.readGallogList)과 같은 규칙을 브라우저 DOM으로. 바꾸면 앱 쪽과 같이 바꾼다.

private fun parse(html: String): Document = com.dccleaner.app.web.parseHtml(html)

private fun Element.all(selector: String): List<Element> = querySelectorAll(selector).asList().filterIsInstance<Element>()

private val BLOCK_TAGS = setOf("P", "DIV", "LI", "UL", "OL", "TABLE", "TR", "TD", "TH", "H1", "H2", "H3", "H4", "H5", "H6", "SECTION", "ARTICLE", "BLOCKQUOTE", "PRE", "DL", "DT", "DD")

// jsoup StringUtil.isInvisibleChar: 0폭 공백·소프트 하이픈은 글자에서 뺀다(필터 우회로 디시 글에 섞인다).
private fun Char.isJsoupInvisible() = this == '\u200B' || this == '\u00AD'

private fun Char.isJsoupSpace() = this == ' ' || this == '\t' || this == '\n' || this == '\r' || this == '\u000C' || this == ' '

/** jsoup Element.text()처럼: 공백 줄이기, br·블록 앞뒤는 띄어쓰기, 앞뒤 공백 없앰. */
internal fun Element.jsoupText(): String {
    val out = StringBuilder()
    fun space() { if (out.isNotEmpty() && !out.last().isJsoupSpace()) out.append(' ') }
    fun walk(node: Node) {
        when (node.nodeType) {
            Node.TEXT_NODE -> for (ch in node.nodeValue.orEmpty()) {
                if (ch.isJsoupSpace()) space() else if (!ch.isJsoupInvisible()) out.append(ch)
            }
            Node.ELEMENT_NODE -> {
                val tag = (node as Element).tagName.uppercase()
                if (tag == "BR" || tag in BLOCK_TAGS) space()
                node.childNodes.asList().forEach(::walk)
                if (tag in BLOCK_TAGS && node.nextSibling?.nodeType == Node.TEXT_NODE) space()
            }
        }
    }
    childNodes.asList().forEach(::walk)
    return out.toString().trim { it.isJsoupSpace() }
}

/** jsoup Element.ownText(): 바로 아래 글자만. */
private fun Element.jsoupOwnText(): String {
    val out = StringBuilder()
    childNodes.asList().forEach { node ->
        if (node.nodeType == Node.TEXT_NODE) for (ch in node.nodeValue.orEmpty()) {
            if (ch.isJsoupSpace()) { if (out.isNotEmpty() && !out.last().isJsoupSpace()) out.append(' ') } else if (!ch.isJsoupInvisible()) out.append(ch)
        } else if (node.nodeType == Node.ELEMENT_NODE && (node as Element).tagName.uppercase() == "BR" && out.isNotEmpty() && !out.last().isJsoupSpace()) out.append(' ')
    }
    return out.toString().trim { it.isJsoupSpace() }
}

private val GALLOG_PAST_END_SCRIPT = Regex("""location\.replace\(\s*["']\?p=\d+["']\s*\)""")

private fun gallogLoggedOut(doc: Document): Boolean {
    val button = doc.querySelector("a.btn_top_loginout")
    return button?.let { (it as Element).jsoupText() } == "로그인" || button?.getAttribute("href")?.contains("sign.dcinside.com/login") == true
}

/** 오늘(한국 시간)을 기준으로 갤로그 날짜 칸을 푼다(앱의 parseGallogDate와 같은 규칙). */
internal fun parseGallogDate(dateText: String?, today: LocalDate): LocalDate? {
    val text = dateText?.trim().orEmpty()
    if (text.isEmpty()) return null
    fun date(y: Int, m: Int, d: Int) = runCatching { LocalDate(y, m, d) }.getOrNull()
    return when {
        Regex("""\d{4}\.\d{2}\.\d{2}""").matches(text) -> text.split('.').let { date(it[0].toInt(), it[1].toInt(), it[2].toInt()) }
        // 자바 "yy"는 2000~2099년으로 푼다.
        Regex("""\d{2}\.\d{2}\.\d{2}""").matches(text) -> text.split('.').let { date(2000 + it[0].toInt(), it[1].toInt(), it[2].toInt()) }
        Regex("""\d{2}\.\d{2}""").matches(text) -> text.split('.').let { parts ->
            date(today.year, parts[0].toInt(), parts[1].toInt())?.let { if (it > today) it.plus(-1, DateTimeUnit.YEAR) else it }
        }
        Regex("""\d{2}:\d{2}""").matches(text) -> today
        else -> runCatching { LocalDate.parse(text) }.getOrNull()
    }
}

/**
 * 갤로그 목록 한 쪽을 푼다([gno]가 있으면 그 갤러리). [guest]면 로그인 없이 남의 공개 갤로그를 읽는 중.
 * 앱 Cleaner.readGallogList(gno, type, page)와 같은 결과를 낸다([gno]가 비면 전체 목록이라 갤러리 맞춤 검사는 늘 맞음).
 */
internal fun parseGallogListPage(html: String, postType: String, guest: Boolean, today: LocalDate, gno: String = ""): GallogListRead {
    val doc = parse(html)
    val privateMark = doc.documentElement!!.all("div.option_sort.gallog span.greybox").any { it.jsoupText() == "비공개" }
    if (guest && privateMark) return GallogListRead(PostListResult.Failed, "비공개", privateGallog = true, loggedOut = true)
    val list = doc.querySelector(".cont_listbox, .gallog_empty, div.option_sort.gallog") != null
    when {
        !guest && gallogLoggedOut(doc) || !list && !GALLOG_PAST_END_SCRIPT.containsMatchIn(html) ->
            return if (!guest && gallogLoggedOut(doc)) GallogListRead(PostListResult.Failed, "로그인 풀림", privateMark, loggedOut = true)
            else GallogListRead(PostListResult.Failed, if (html.isBlank()) "빈 응답" else "읽을 수 없는 페이지", privateMark)
        !list -> return GallogListRead(PostListResult.Success(emptyList()))
    }
    if (requestedGalleryUnavailable(doc, html, gno)) return GallogListRead(PostListResult.Success(emptyList(), totalCount = 0), privateGallog = privateMark)
    val matched = gno.isEmpty() || selectedGalleryNo(html) == gno
    val totalCount = (doc.querySelector("div.option_sort.gallog > span.num") as? Element)?.jsoupText()
        ?.filter(Char::isDigit)?.takeIf(String::isNotEmpty)?.toIntOrNull()
    val rows = doc.documentElement!!.all(".cont_listbox > li")
    if (rows.isEmpty()) return GallogListRead(PostListResult.Success(emptyList(), requestedGalleryMatched = matched, totalCount = totalCount), privateGallog = privateMark)
    val collected = rows.reversed().mapNotNull { row ->
        val postNo = row.getAttribute("data-no").orEmpty()
        if (postNo.isEmpty()) return@mapNotNull null
        val link = row.querySelector(".gall_linkbox .link") as? Element
        val dccon = link?.querySelector(".written_dccon") as? Element
        CollectedPost(
            postNo = postNo,
            // jsoup attr()는 없는 속성이면 빈 글자를 준다.
            postUrl = link?.let { it.getAttribute("href").orEmpty() },
            isDccon = link?.querySelector(".comment_dccon") != null,
            text = (link?.querySelector(if (postType == "posting") ".galltit strong" else "p.txt") as? Element)?.jsoupText().orEmpty(),
            date = parseGallogDate((link?.querySelector(".date") as? Element)?.jsoupText(), today)?.toString(),
            galleryName = (link?.querySelector(".gall_name") as? Element)?.jsoupOwnText()?.takeIf(String::isNotEmpty),
            dcconUrl = dccon?.let {
                it.getAttribute("src").orEmpty().ifBlank { it.getAttribute("data-src").orEmpty() }
                    .ifBlank { it.querySelector("source")?.getAttribute("src").orEmpty() }
            }?.takeIf(String::isNotBlank),
            commentCount = if (postType == "posting") gallogCommentNum((link?.querySelector(".comment_num") as? Element)?.jsoupText()) else null
        )
    }
    return GallogListRead(PostListResult.Success(collected.map(CollectedPost::postNo), requestedGalleryMatched = matched, totalCount = totalCount, collectedPosts = collected),
        privateGallog = privateMark)
}

/** 목록 위 갤러리 고르기에서 지금 고른 갤러리 번호(앱 selectedGallogGalleryNo와 같음). */
private fun selectedGalleryNo(html: String): String? =
    Regex("""select_ul\([^;]*['"]filter['"]\s*,\s*['"]([^'"]*)['"]\s*\)""").find(html)?.groupValues?.getOrNull(1)

/** 고른 갤러리가 목록에 없어 디시가 전체를 보여 준 응답(앱 gallogRequestedGalleryUnavailable과 같음). */
private fun requestedGalleryUnavailable(doc: Document, html: String, gno: String): Boolean {
    if (gno.isEmpty() || selectedGalleryNo(html) != "") return false
    val options = doc.documentElement!!.all("div.option_sort.gallog > div > ul > li[data-value]")
    return options.any { it.getAttribute("data-value").orEmpty().isEmpty() } && options.none { it.getAttribute("data-value") == gno }
}

/** 목록 쪽 수(앱 Cleaner.getPageCount와 같은 규칙). 못 읽으면 -1. */
internal fun parseGallogPageCount(html: String, gno: String): Int {
    val doc = parse(html)
    val list = doc.querySelector(".cont_listbox, .gallog_empty, div.option_sort.gallog") != null
    when {
        gallogLoggedOut(doc) -> return PAGE_COUNT_LOGGED_OUT
        !list -> return if (GALLOG_PAST_END_SCRIPT.containsMatchIn(html)) 1 else -1
    }
    if (requestedGalleryUnavailable(doc, html, gno)) return 1
    val paging = doc.documentElement!!.all(".bottom_paging_box > a")
    if (paging.isEmpty()) return 1
    val last = paging.last()
    return if (last.jsoupText() == "끝") last.getAttribute("href").orEmpty().split("&p=").lastOrNull()?.toIntOrNull() ?: 1
        else last.jsoupText().toIntOrNull() ?: 1
}

/** 갤로그 글·댓글 목록의 갤러리 고르기(앱 Cleaner.getGallList와 같은 규칙). */
internal fun parseGallList(html: String): GallListResult {
    val doc = parse(html)
    if (gallogLoggedOut(doc)) return GallListResult.SessionExpired
    val list = doc.querySelector(".cont_listbox, .gallog_empty, div.option_sort.gallog") != null
    if (!list) return GallListResult.Blocked
    val items = doc.documentElement!!.all("div.option_sort.gallog > div > ul > li")
    if (items.size <= 1) return GallListResult.Success(emptyMap())
    val galleries = LinkedHashMap<String, String>()
    items.drop(1).forEach { li -> li.getAttribute("data-value")?.takeIf(String::isNotEmpty)?.let { galleries[it] = li.jsoupText() } }
    return GallListResult.Success(galleries)
}

/** 갤로그 첫 화면의 닉네임·글·댓글 수(앱 parseUserInfo와 같은 규칙). 닉네임 자리가 없으면 null. */
internal fun parseGallogUserInfo(html: String, userId: String): UserInfo? {
    val doc = parse(html)
    val nickname = (doc.querySelector("#top_bg > div.galler_info > strong") as? Element)?.jsoupText()?.takeIf(String::isNotBlank) ?: return null
    fun count(section: Int) = (doc.querySelector(
        "#container > article > div > div.wrap_right > section > section:nth-child($section) > div > header > div > h2 > span"
    ) as? Element)?.jsoupText().orEmpty().let { if (it.length > 2 && it.startsWith("(") && it.endsWith(")")) it.substring(1, it.length - 1) else it }
    return UserInfo(nickname = nickname, article_num = count(2), comment_num = count(3), userId = userId)
}

/** 갤로그 첫 화면(앱 parseRecapGuestHome과 같은 규칙). */
internal fun parseGuestHomePage(html: String): RecapGuestHome? {
    val doc = parse(html)
    val nickname = (doc.querySelector(".galler_info .nick_name") as? Element)?.jsoupText()?.takeIf(String::isNotEmpty) ?: return null
    fun private(kind: String): Boolean? = doc.documentElement!!.all("div.cont_head")
        .firstOrNull { it.querySelector("h2.tit")?.getAttribute("onclick")?.contains("/$kind'") == true }
        ?.all("span.greybox")?.any { it.jsoupText() == "비공개" }
    return RecapGuestHome(nickname, private("posting") ?: return null, private("comment") ?: return null)
}

/**
 * 갤로그 갤러리 [gno]의 글·댓글 목록 첫 쪽에서 첫 글 주소로 갤러리 종류(앱 parseGalleryKind와 같은 규칙).
 * 목록에서 빠진 번호면 디시가 전체 목록을 주니 그 갤러리 목록이 맞는지 먼저 본다.
 */
internal fun parseGalleryKind(html: String, gno: String): GalleryKindLookup {
    val doc = parse(html)
    if (requestedGalleryUnavailable(doc, html, gno)) return GalleryKindLookup.Empty
    // 갤로그 목록이 아니거나(차단·로그인·점검 페이지) 다른 갤러리 목록이면 믿지 않는다.
    if (doc.querySelector("div.option_sort.gallog") == null || gno.isNotEmpty() && selectedGalleryNo(html) != gno) return GalleryKindLookup.Failed
    val href = doc.querySelector(".cont_listbox > li .gall_linkbox .link")?.getAttribute("href") ?: return GalleryKindLookup.Empty
    val url = runCatching {
        org.w3c.dom.url.URL(if (href.startsWith("http")) href else "https://gall.dcinside.com${if (href.startsWith('/')) href else "/$href"}")
    }.getOrNull() ?: return GalleryKindLookup.Empty
    val id = url.searchParams.get("id") ?: return GalleryKindLookup.Empty
    return GalleryKindLookup.Found(galleryKindOfPath(url.pathname.split('/').getOrNull(1)?.takeIf(String::isNotEmpty)), id)
}

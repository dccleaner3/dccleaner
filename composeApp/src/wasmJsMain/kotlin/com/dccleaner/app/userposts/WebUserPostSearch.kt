package com.dccleaner.app.userposts

import com.dccleaner.app.network.jsoupText
import com.dccleaner.app.network.CommentListPace
import com.dccleaner.app.network.DC_WALL_MESSAGE
import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.ranking.RankingGallery
import com.dccleaner.app.network.WebGallogGate
import com.dccleaner.app.text.urlDecode
import com.dccleaner.app.web.WebReply
import com.dccleaner.app.web.parseHtml
import com.dccleaner.app.web.webCrossRequest
import com.dccleaner.app.web.webEncodeUri
import com.dccleaner.app.web.webHoldAwake
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import org.w3c.dom.Element
import org.w3c.dom.asList

/*
 * 아이폰 사파리의 반고닉 글 찾기: 앱(UserPostSearchCrawler, PC 페이지)과 같은 순서·판정을 모바일 페이지로 한다.
 * 사파리(Userscripts 요청)는 아이폰 UA라 PC 게시판 주소가 검색 조건을 버린 채 모바일 목록으로 옮겨 가서(2026-12-14 확인:
 * gall.dcinside.com/mgallery/board/lists/?id=programming&s_type=search_name… → m.dcinside.com/board/programming), 처음부터 모바일 주소로 묻는다.
 * 2026-12-14 실제 모바일 페이지로 확인한 구조:
 * - 글쓴이 검색 m.dcinside.com/board/{id}?s_type=name&serval=닉&page=N(&s_pos=다음 범위). 한 페이지 30개, "게시물은 1만 개 단위로 검색됩니다".
 * - 글마다 숨은 span.blockInfo의 data-name(전체 닉)·data-info(식별코드, 유동이면 IP 앞 두 자리).
 * - 쪽 칸 #pagination_div: 지금 쪽은 strong, 다음 범위는 범위 마지막 쪽의 a.next에 s_pos(음수)로(모바일 common.min.js와 같은 규칙).
 * - 목록 시각은 오늘이면 "HH:mm", 그 밖엔 날짜만 보인다(앱 화면도 오늘만 시각, 그 밖엔 날짜만 보인다).
 * 바꾸면 앱 쪽과 같이 본다.
 */

internal actual fun userPostSearchSource(): UserPostSearchSource = WebUserPostSearchSource()
internal actual fun holdAwakeWhileSearching(): AutoCloseable = webHoldAwake()
internal actual fun resultFilesReady(): Boolean = true
internal actual fun isGalleryInput(input: String): Boolean = parseGalleryInput(input) != null

private val ID_REGEX = Regex("[A-Za-z0-9_]{2,40}")
// 자바 URI가 받지 않는 글자(띄어쓰기 등)가 있으면 앱처럼 주소로 보지 않는다.
private val URI_ILLEGAL = Regex("""[\s"<>\\^`{|}]""")

/** 앱 GalleryRankingCrawler.parseGalleryInput과 같은 판정: PC·모바일 주소, 또는 ID만. 종류를 알 수 없으면 kind가 null. */
internal fun parseGalleryInput(input: String): Pair<String, GalleryKind?>? {
    val text = input.trim()
    if (text.matches(ID_REGEX)) return text to null
    if (URI_ILLEGAL.containsMatchIn(text)) return null
    val afterScheme = if ("://" in text) text.substringAfter("://") else text
    val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
    val host = authority.substringAfterLast('@').substringBefore(':').lowercase().ifEmpty { return null }
    val rest = afterScheme.removePrefix(authority)
    val path = rest.substringBefore('?').substringBefore('#')
    val query = rest.substringAfter('?', "").substringBefore('#')
    val id = query.split('&').firstNotNullOfOrNull { part ->
        part.split('=', limit = 2).takeIf { it.size == 2 && it[0] == "id" }?.get(1)
            ?.let { runCatching { urlDecode(it) }.getOrNull() ?: return null }
    }
    return when {
        isPersonGalleryAddress(text) -> null
        host == "gall.dcinside.com" && id != null -> id to when {
            path.startsWith("/mgallery/") -> GalleryKind.MINOR
            path.startsWith("/mini/") -> GalleryKind.MINI
            else -> null
        }
        host == "m.dcinside.com" -> {
            val segments = path.split('/').filter(String::isNotEmpty)
            when (segments.firstOrNull()) {
                "mini" -> segments.getOrNull(1)?.let { it to GalleryKind.MINI }
                "board", "write" -> segments.getOrNull(1)?.let { it to null }
                else -> null
            }
        }
        else -> null
    }?.takeIf { it.first.matches(ID_REGEX) }
}

/** 모바일 갤러리 목록 주소(정식·마이너는 board, 미니는 mini). */
internal fun mobileListUrl(id: String, kind: GalleryKind): String =
    if (kind == GalleryKind.MINI) "https://m.dcinside.com/mini/$id" else "https://m.dcinside.com/board/$id"

/** 모바일 글쓴이 검색 주소. 닉네임은 보통 주소 글자로(모바일은 디시 PC의 '.XX' 인코딩을 쓰지 않는다). */
internal fun mobileSearchUrl(gallery: RankingGallery, nickname: String, window: String, page: Int): String =
    mobileListUrl(gallery.id, gallery.kind) + "?s_type=name&serval=" + webEncodeUri(nickname) + "&page=$page" +
        (if (window.isNotEmpty()) "&s_pos=$window" else "")

private fun Element.all(selector: String): List<Element> = querySelectorAll(selector).asList().filterIsInstance<Element>()

private fun query(href: String, name: String): String? =
    href.substringAfter('?', "").substringBefore('#').replace("&amp;", "&").split('&').firstNotNullOfOrNull { part ->
        part.split('=', limit = 2).takeIf { it.size == 2 && it[0] == name }?.get(1)?.let { runCatching { urlDecode(it) }.getOrDefault(it) }
    }

private val TIME = Regex("""^(\d{1,2}):(\d{2})$""")
private val MONTH_DAY = Regex("""^(\d{1,2})\.(\d{1,2})$""")
private val FULL_DATE = Regex("""^(\d{2}|\d{4})\.(\d{1,2})\.(\d{1,2})$""")

/** 모바일 목록의 시각 칸. 오늘은 "HH:mm", 올해는 "MM.dd", 그 전은 "yy.MM.dd". 모르는 모양이면 null(그 줄은 날짜 없이 둔다). */
internal fun parseMobileListTime(text: String, today: LocalDate): LocalDateTime? = runCatching {
    val t = text.trim()
    TIME.matchEntire(t)?.let { m -> return@runCatching LocalDateTime(today.year, today.month, today.day, m.groupValues[1].toInt(), m.groupValues[2].toInt()) }
    MONTH_DAY.matchEntire(t)?.let { m -> return@runCatching LocalDateTime(today.year, m.groupValues[1].toInt(), m.groupValues[2].toInt(), 0, 0) }
    FULL_DATE.matchEntire(t)?.let { m ->
        val y = m.groupValues[1].toInt().let { if (it < 100) 2000 + it else it }
        return@runCatching LocalDateTime(y, m.groupValues[2].toInt(), m.groupValues[3].toInt(), 0, 0)
    }
    null
}.getOrNull()

private val IP_PART = Regex("""^\d{1,3}\.\d{1,3}$""")

/**
 * 모바일 글 목록(검색 결과·일반 목록) 한 페이지. 앱 parseSearchPage와 같은 값을 모바일 칸에서 읽는다.
 * [window]는 지금 범위(쪽 링크 중 다른 범위로 가는 것을 가른다).
 * 시각을 못 읽어도 줄을 버리지 않는다(날짜 없음). 글쓴이 칸(.blockInfo)이 없는 줄은 식별코드·IP 없는 글로 세어,
 * 앱처럼 "글쓴이를 숨긴 갤러리" 안내가 나오게 한다(줄을 버리면 글이 없는 것으로 보여 끝까지 헛돈다).
 */
internal fun parseMobileSearchPage(html: String, window: String, today: LocalDate): SearchPage {
    val doc = parseHtml(html)
    val root = doc.documentElement ?: return SearchPage(emptyList(), false, 1, null)
    val posts = root.all("ul.gall-detail-lst > li").mapNotNull { row ->
        val link = row.querySelector(".gall-detail-lnktb a.lt") ?: return@mapNotNull null
        val icon = row.querySelector(".sp-lst")?.className.orEmpty()
        if ("notice" in icon) return@mapNotNull null
        val no = link.getAttribute("href").orEmpty().substringBefore('?').substringBefore('#').trimEnd('/')
            .substringAfterLast('/').toLongOrNull() ?: return@mapNotNull null
        val block = row.querySelector(".blockInfo")
        val info = block?.getAttribute("data-info").orEmpty().trim()
        val ginfo = row.all("ul.ginfo > li")
        val nickIndex = ginfo.indexOfFirst { it.classList.contains("list-nick") }
        val after = if (nickIndex >= 0) ginfo.drop(nickIndex + 1).map { it.jsoupText() } else ginfo.map { it.jsoupText() }
        val time = after.firstNotNullOfOrNull { parseMobileListTime(it, today) }
        fun count(label: String) = after.firstOrNull { it.startsWith(label) }?.filter(Char::isDigit)?.toIntOrNull() ?: 0
        val isIp = IP_PART.matches(info)
        FoundPost(
            no = no,
            title = row.querySelector(".subjectin")?.jsoupText().orEmpty(),
            subject = if (nickIndex > 0) ginfo[0].jsoupText() else "",
            kind = when {
                "play" in icon || "movie" in icon -> PostKind.MOVIE
                "img" in icon || "pic" in icon -> PostKind.IMAGE
                else -> PostKind.TEXT
            },
            // 개념글 아이콘(reco)·실베(best). 앱은 PC 목록의 data-type(recom·timebest)으로 본다.
            recommended = "reco" in icon || "best" in icon,
            commentCount = row.querySelector(".rt .ct")?.jsoupText()?.filter(Char::isDigit)?.toIntOrNull() ?: 0,
            nick = block?.getAttribute("data-name")?.trim() ?: ginfo.getOrNull(nickIndex)?.jsoupText()?.trim().orEmpty(),
            uid = if (isIp) "" else info,
            ip = if (isIp) info else "",
            time = time,
            views = count("조회"),
            recommends = count("추천")
        )
    }.distinctBy { it.no }
    val box = root.querySelector("#pagination_div")
    val current = box?.querySelector("strong")?.jsoupText()?.toIntOrNull()
    val links = box?.all("a[href]").orEmpty()
    // 다른 범위로 가는 링크(앞뒤 범위)는 지금 범위의 쪽이 아니다.
    val linkedPages = links.filter { (query(it.getAttribute("href").orEmpty(), "s_pos") ?: "") == window }
        .mapNotNull { query(it.getAttribute("href").orEmpty(), "page")?.toIntOrNull() }
    val hasNextPage = current != null && linkedPages.any { it > current }
    val lastPage = maxOf(current ?: 1, linkedPages.maxOrNull() ?: 1)
    val nextLink = links.firstOrNull { it.classList.contains("next") && (query(it.getAttribute("href").orEmpty(), "s_pos") ?: window) != window }
    val nextWindow = nextLink?.let { query(it.getAttribute("href").orEmpty(), "s_pos") }?.takeIf { it.isNotEmpty() }
    // 다음 범위 링크가 있는데 위치(숫자)를 못 읽으면 끝으로 보지 않는다(앱과 같음).
    if (nextLink != null && nextWindow?.toLongOrNull() == null) throw UserPostSearchException("디시 검색 결과를 읽지 못했어요. 잠시 후 다시 시도해 주세요")
    return SearchPage(posts, hasNextPage, lastPage, nextWindow)
}

/** 모바일 목록 페이지가 끝까지 왔는지(오류를 200과 알림으로 주는 일이 있다). 검색 칸은 목록 맨 아래에 있다. */
private fun isListPage(html: String) = "gall-detail-lst" in html || "con-search-box" in html

/**
 * [board]: 게시판(다른 사이트) 요청 — Userscripts(사파리 로그인 쿠키가 붙는다). 모바일 화면을 읽으니 아이폰 브라우저 이름을 직접 싣는다:
 * 아이패드·"데스크톱 웹사이트 요청"이면 페이지 이름이 PC라 PC 목록으로 옮겨 가 갤러리를 못 찾는다. [gallog]: 갤로그(같은 사이트) 요청 — 갤로그 문을 지난다.
 * 시험은 둘을 가짜로 바꿔 끼운다.
 */
internal class WebUserPostSearchSource(
    private val board: suspend (String) -> WebReply = { webCrossRequest("GET", it, mapOf("User-Agent" to MOBILE_USER_AGENT)) },
    private val gallog: suspend (String) -> WebReply = { WebGallogGate.get(it) },
    private val today: () -> LocalDate = ::todayInKorea,
    private val retryDelayMillis: Long = 1_500L
) : UserPostSearchSource {
    /** 막혔으면 풀릴 때까지 기다렸다 다시 받는다(앱과 같음). */
    private suspend fun boardPage(url: String): WebReply =
        CommentListPace.boardPages.whenOpen(blank = { CommentListPace.blankPage(it.status, it.text) }) { board(url) }
            ?: throw UserPostSearchException("디시인사이드가 응답하지 않아요. 인터넷 연결을 확인하고 잠시 후 다시 시도해 주세요", blocked = true)

    override suspend fun resolveGallery(input: String): RankingGallery {
        val (id, kind) = parseGalleryInput(input) ?: throw UserPostSearchException("갤러리 주소나 ID를 확인해 주세요")
        // 모바일은 정식·마이너가 같은 board 주소다. 종류를 모르면 board, 그다음 미니를 본다(앱은 정식→마이너→미니).
        val candidates = when (kind) {
            GalleryKind.MINI -> listOf(GalleryKind.MINI)
            null -> listOf(GalleryKind.MAJOR, GalleryKind.MINI)
            else -> listOf(kind)
        }
        for (candidate in candidates) {
            val reply = fetchOrNull(mobileListUrl(id, candidate)) { isListPage(it) } ?: continue
            val html = reply.text
            // 없는 갤러리면 다른 곳(첫 화면 등)으로 옮겨 간다. 글이 한 줄도 없는 갤러리는 앱처럼 찾지 못한 것으로 본다.
            if ("/$id" !in reply.url.substringBefore('?') || "gall-detail-lnktb" !in html) continue
            val name = parseHtml(html).title.substringBefore(" - ").trim().ifEmpty { id }
            val resolved = if (candidate == GalleryKind.MAJOR && "sp-mgallinfo" in html) GalleryKind.MINOR else candidate
            return RankingGallery(id, resolved, name)
        }
        throw UserPostSearchException("갤러리를 찾지 못했어요. 주소나 ID를 확인해 주세요")
    }

    override suspend fun gallogNickname(uid: String): String {
        val reply = try {
            retrying({ it.status in 200..299 || it.status == 404 }) { gallog("/$uid") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: UserPostSearchException) {
            WebGallogGate.blockedLeftMillis()?.let { left ->
                throw UserPostSearchException("디시가 갤로그를 잠시 막았어요 · 약 ${((left + 59_999) / 60_000).coerceAtLeast(1)}분 뒤 다시 시도해 주세요")
            }
            throw e
        }
        if (reply.status == 404) throw UserPostSearchException("이 식별코드의 갤로그를 찾지 못했어요. 식별코드가 틀렸거나 탈퇴한 계정이에요")
        return parseHtml(reply.text).querySelector(".nick_name")?.jsoupText()?.trim()?.takeIf(String::isNotEmpty)
            ?: throw UserPostSearchException("갤로그에서 닉네임을 읽지 못했어요. 잠시 후 다시 시도해 주세요")
    }

    override suspend fun searchPage(gallery: RankingGallery, nickname: String, window: String, page: Int): SearchPage {
        val url = mobileSearchUrl(gallery, nickname, window, page)
        val reply = retrying({ it.status in 200..299 && isListPage(it.text) }) { boardPage(url) }
        val parsed = parseMobileSearchPage(reply.text, window, today())
        // 마지막 쪽 너머라 다른 쪽으로 돌려보내졌으면 이 범위는 끝난 것이다(앱과 같음). 다음 범위 링크는 그대로 쓴다.
        val landed = query(reply.url, "page")?.toIntOrNull() ?: page
        return if (landed != page) parsed.copy(posts = emptyList(), hasNextPage = false, lastPage = page) else parsed
    }

    override suspend fun hidesWriters(gallery: RankingGallery): Boolean {
        val reply = retrying({ it.status in 200..299 && isListPage(it.text) }) { boardPage(mobileListUrl(gallery.id, gallery.kind)) }
        val posts = parseMobileSearchPage(reply.text, "", today()).posts
        return posts.isNotEmpty() && posts.none { it.uid.isNotEmpty() || it.ip.isNotEmpty() }
    }

    /** 앱 requireFetched와 같다: 세 번까지(1.5초·3초 쉬고) 다시 받고, 그래도 안 되면 멈춘다. */
    private suspend fun retrying(isComplete: (WebReply) -> Boolean, fetch: suspend () -> WebReply): WebReply {
        var walls = 0
        repeat(RETRIES) { attempt ->
            val reply = try { fetch() } catch (e: CancellationException) { throw e } catch (e: UserPostSearchException) { throw e } catch (_: Exception) { null }
            if (reply != null && isComplete(reply)) return reply
            if (reply != null && CommentListPace.walled(reply.status, reply.text)) walls++
            if (attempt < RETRIES - 1) delay(retryDelayMillis * (attempt + 1))
        }
        throw UserPostSearchException(if (walls == RETRIES) DC_WALL_MESSAGE else "디시인사이드가 응답하지 않아요. 인터넷 연결을 확인하고 잠시 후 다시 시도해 주세요", blocked = walls == RETRIES)
    }

    private suspend fun fetchOrNull(url: String, isComplete: (String) -> Boolean): WebReply? {
        var answered = false
        return try {
            retrying({ it.status in 200..299 && isComplete(it.text) }) {
                boardPage(url).also { if (it.status in 200..499 && it.status != 429 && !CommentListPace.walled(it.status, it.text)) answered = true }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: UserPostSearchException) {
            // 막혔거나 디시가 답하지 않아 못 본 것은 '없는 갤러리'가 아니다.
            if (e.blocked || !answered) throw e
            null
        }
    }

    private companion object {
        const val RETRIES = 3
    }
}

/** 모바일 디시 화면을 받을 아이폰 사파리 이름(아이패드·데스크톱 요청 설정에서도 모바일 목록이 오게). */
private const val MOBILE_USER_AGENT =
    "Mozilla/5.0 (iPhone; CPU iPhone OS 18_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.2 Mobile/15E148 Safari/604.1"

internal actual fun todayInKorea(): LocalDate = LocalDate.parse(com.dccleaner.app.web.webSeoulDate())

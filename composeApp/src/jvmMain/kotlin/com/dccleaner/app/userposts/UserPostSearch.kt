package com.dccleaner.app.userposts

import com.dccleaner.app.ranking.isConceptType
import com.dccleaner.app.ranking.GalleryRankingException
import com.dccleaner.app.ranking.GalleryRankingCrawler
import com.dccleaner.app.runtime.GallogBlockedException
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.network.CommentListPace
import com.dccleaner.app.network.DC_WALL_MESSAGE
import com.dccleaner.app.runtime.gallogBlockedRetryMessage
import com.dccleaner.app.ranking.RankingGallery
import kotlinx.coroutines.delay
import kotlinx.datetime.toKotlinLocalDateTime
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** 앱(PC 페이지·OkHttp·Jsoup)의 [UserPostSearchSource]. */
internal class UserPostSearchCrawler(private val client: OkHttpClient = defaultClient) : UserPostSearchSource {
    private val galleryResolver = GalleryRankingCrawler(client)

    // 갤러리 확인 실패(GalleryRankingException)는 찾기 화면의 말로 넘긴다(같은 말 그대로).
    override suspend fun resolveGallery(input: String): RankingGallery = try {
        galleryResolver.resolve(input)
    } catch (e: GalleryRankingException) {
        throw UserPostSearchException(e.message.orEmpty())
    }

    /** 갤로그의 지금 닉네임. 없는 식별코드면 404가 온다. */
    override suspend fun gallogNickname(uid: String): String {
        val html = requireHtml("https://gallog.dcinside.com/$uid", notFound = "이 식별코드의 갤로그를 찾지 못했어요. 식별코드가 틀렸거나 탈퇴한 계정이에요")
        return Jsoup.parse(html).selectFirst(".nick_name")?.text()?.trim()?.takeIf(String::isNotEmpty)
            ?: throw UserPostSearchException("갤로그에서 닉네임을 읽지 못했어요. 잠시 후 다시 시도해 주세요")
    }

    /** [window]가 빈칸이면 가장 최근 범위. 마지막 페이지 너머라 돌려보내졌으면 빈 페이지로 본다. */
    override suspend fun searchPage(gallery: RankingGallery, nickname: String, window: String, page: Int): SearchPage {
        val url = "https://gall.dcinside.com/${gallery.kind.listPath}/lists/?id=${gallery.id}&s_type=search_name" +
            "&s_keyword=${dcKeyword(nickname)}&page=$page&search_pos=$window"
        // 오류를 200과 알림 스크립트로 주는 일이 있다. 목록이 없는 페이지를 '끝'으로 보지 않고 실패로 다시 시도한다.
        val fetched = requireFetched(url, isComplete = { "gall_list" in it })
        val parsed = parseSearchPage(fetched.body.orEmpty())
        // 범위의 페이지 수가 그새 줄어 다른 페이지로 돌려보내졌다면, 이 범위는 끝난 것이다. 다음 범위 링크는 그대로 쓴다.
        return if (fetched.redirected) parsed.copy(posts = emptyList(), hasNextPage = false, lastPage = page) else parsed
    }

    /** 갤러리 일반 목록 첫 페이지의 글이 모두 식별코드·IP 없이 오면 작성자를 숨긴 갤러리다(검색 결과가 0개여도 알 수 있게). */
    override suspend fun hidesWriters(gallery: RankingGallery): Boolean {
        val html = requireHtml("https://gall.dcinside.com/${gallery.kind.listPath}/lists/?id=${gallery.id}&page=1&list_num=50",
            isComplete = { "gall_list" in it })
        val posts = parseSearchPage(html).posts
        return posts.isNotEmpty() && posts.none { it.uid.isNotEmpty() || it.ip.isNotEmpty() }
    }

    /** 일시적인 실패는 잠깐 쉬었다가 다시 시도하고, 그래도 안 되면 멈춘다. */
    private suspend fun requireHtml(url: String, notFound: String? = null, isComplete: (String) -> Boolean = { true }): String =
        requireFetched(url, notFound, isComplete).body.orEmpty()

    private suspend fun requireFetched(url: String, notFound: String? = null, isComplete: (String) -> Boolean = { true }): Fetched {
        var walls = 0
        repeat(RETRIES) { attempt ->
            val result = fetch(url)
            if (result.walled) walls++
            if (result.code == 404 && notFound != null) throw UserPostSearchException(notFound)
            if (result.body != null && isComplete(result.body)) return result
            // 마지막 시도 뒤에는 기다리지 않고 바로 알린다.
            if (attempt < RETRIES - 1) delay(1_500L * (attempt + 1))
        }
        throw UserPostSearchException(if (walls == RETRIES) DC_WALL_MESSAGE else NO_ANSWER_MESSAGE, blocked = walls == RETRIES)
    }

    private class Fetched(val code: Int, val body: String?, val redirected: Boolean = false, val walled: Boolean = false)

    /** 갤러리 쪽이 막혔으면 풀릴 때까지 기다렸다 다시 받는다([CommentListPace.boardPages]). 갤로그 주소면 앱의 다른 갤로그 요청과 한 줄로 서고, 막혔으면 보내지 않고 그렇게 알린다([GallogWork.send]). */
    private suspend fun fetch(url: String): Fetched {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        if (!GallogWork.isGallog(request.url.host))
            return CommentListPace.boardPages.whenOpen(blank = { CommentListPace.blankPage(it.code, it.body) }) { send(request) }
                ?: throw UserPostSearchException(NO_ANSWER_MESSAGE, blocked = true)
        return try {
            GallogWork.send<Fetched>(get = true, blank = { if (it.code == 200) it.body.isNullOrBlank() else null },
                confirm = {
                    send(Request.Builder().url("https://gallog.dcinside.com/").header("User-Agent", USER_AGENT).build())
                        .let { if (it.code == 200) it.body.isNullOrBlank() else null }
                }) { send(request) }
        } catch (e: GallogBlockedException) {
            throw UserPostSearchException(gallogBlockedRetryMessage(e.leftMillis))
        } catch (e: IOException) {
            // 한 쪽만 빈 응답(첫 화면은 정상, GallogWork)은 막힘이 아니다: 못 받은 것으로 두고 requireFetched가 다시 받는다.
            Fetched(0, null)
        }
    }

    /** 취소되면 보내 놓은 요청도 바로 끊는다(기다리지 않는다). */
    private suspend fun send(request: Request): Fetched = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resume(Fetched(0, null))
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        when {
                            !it.isSuccessful -> Fetched(it.code, null, walled = it.code == 403 && CommentListPace.walled(it.code, it.body.string()))
                            // 마지막 페이지 너머를 달라면 다른 페이지로 돌려보낸다.
                            else -> Fetched(it.code, it.body.string(),
                                redirected = it.request.url.queryParameter("page") != request.url.queryParameter("page"))
                        }
                    }
                }.getOrElse { Fetched(0, null) }
                continuation.resume(result)
            }
        })
    }

    companion object {
        private const val RETRIES = 3
        private const val NO_ANSWER_MESSAGE = "디시인사이드가 응답하지 않아요. 인터넷 연결을 확인하고 잠시 후 다시 시도해 주세요"
        private const val USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"
        private val defaultClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
        private val listDate = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        internal fun parseSearchPage(html: String): SearchPage {
            val doc = Jsoup.parse(html)
            val posts = doc.select(".gall_list tbody tr.us-post").mapNotNull { row ->
                val type = row.attr("data-type")
                if ("notice" in type || "survey" in type) return@mapNotNull null
                val no = row.selectFirst(".gall_num")?.text()?.trim()?.toLongOrNull() ?: return@mapNotNull null
                val writer = row.selectFirst(".gall_writer") ?: return@mapNotNull null
                val time = row.selectFirst(".gall_date")?.attr("title")
                    ?.let { runCatching { LocalDateTime.parse(it, listDate) }.getOrNull() } ?: return@mapNotNull null
                val titleLink = row.select(".gall_tit > a").firstOrNull { !it.hasClass("reply_numbox") } ?: return@mapNotNull null
                val uid = writer.attr("data-uid").trim()
                FoundPost(
                    no = no,
                    title = titleLink.text().trim(),
                    subject = row.selectFirst(".gall_subject")?.text()?.trim().orEmpty(),
                    kind = when {
                        "movie" in type -> PostKind.MOVIE
                        "pic" in type || "img" in type -> PostKind.IMAGE
                        else -> PostKind.TEXT
                    },
                    recommended = isConceptType(type),
                    commentCount = row.selectFirst(".reply_numbox .reply_num")?.text()
                        ?.trim('[', ']', ' ')?.substringBefore('/')?.toIntOrNull() ?: 0,
                    nick = writer.attr("data-nick").ifBlank { writer.selectFirst("em")?.text().orEmpty() }.trim(),
                    uid = uid,
                    ip = if (uid.isEmpty()) writer.attr("data-ip").trim() else "",
                    time = time.toKotlinLocalDateTime(),
                    views = row.selectFirst(".gall_count")?.text()?.trim()?.toIntOrNull() ?: 0,
                    recommends = row.selectFirst(".gall_recommend")?.text()?.trim()?.toIntOrNull() ?: 0
                )
            }.distinctBy { it.no }
            // 아래쪽 페이지 칸(즐겨찾기 칸에도 빈 페이지 칸이 있다)에서 지금 페이지보다 뒤 페이지 링크가 있는지 본다.
            val box = doc.select(".bottom_paging_box").firstOrNull { it.selectFirst("em") != null }
            val current = box?.selectFirst("em")?.text()?.trim()?.toIntOrNull()
            val linkedPages = box?.select("a[href]").orEmpty().filterNot { it.hasClass("search_next") }
                .mapNotNull { query(it.attr("href"), "page")?.toIntOrNull() }
            val hasNextPage = current != null && linkedPages.any { it > current }
            val lastPage = maxOf(current ?: 1, linkedPages.maxOrNull() ?: 1)
            val nextLink = doc.selectFirst("a.search_next")
            val nextWindow = nextLink?.attr("href")?.let { query(it, "search_pos") }?.takeIf { it.isNotEmpty() }
            // 다음 검색 링크가 있는데 위치(숫자)를 못 읽으면 끝으로 보지 않는다. '처음 글까지 다 확인했어요'로 잘못 알리지 않고,
            // 읽은 값을 그대로 주소에 붙이므로 숫자가 아닌 값은 쓰지 않는다.
            if (nextLink != null && nextWindow?.toLongOrNull() == null) throw UserPostSearchException("디시 검색 결과를 읽지 못했어요. 잠시 후 다시 시도해 주세요")
            return SearchPage(posts, hasNextPage, lastPage, nextWindow)
        }

        private fun query(href: String, name: String): String? = runCatching {
            URI("https://gall.dcinside.com").resolve(href.replace(" ", "%20")).rawQuery
        }.getOrNull()?.split('&')?.firstNotNullOfOrNull { part ->
            part.split('=', limit = 2).takeIf { it.size == 2 && it[0] == name }?.get(1)
                ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
        }

        /**
         * 디시 검색어 인코딩. 디시는 받은 검색어의 '.'을 '%'로 바꿔 한 번 더 풀어서, 일반 URL 인코딩이면 '.'·'+'가 든 닉네임을
         * 못 찾는다. 디시가 만드는 링크와 같이 모든 바이트를 '.XX'로 쓴다(예: ㅇㅇ → .E3.85.87.E3.85.87).
         */
        internal fun dcKeyword(text: String): String =
            text.toByteArray(Charsets.UTF_8).joinToString("") { ".%02X".format(it.toInt() and 0xFF) }
    }
}

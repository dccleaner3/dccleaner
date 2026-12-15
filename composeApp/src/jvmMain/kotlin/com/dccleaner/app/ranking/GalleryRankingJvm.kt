package com.dccleaner.app.ranking

import com.dccleaner.app.network.CommentListPace
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.datetime.toKotlinLocalDateTime
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.Jsoup
import java.io.OutputStream
import java.net.URI
import java.net.URLDecoder
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

// 갤창랭킹의 앱(JVM) 쪽: OkHttp 요청, Jsoup 풀기, PNG 쓰기, 글꼴 파일. 집계·수집 흐름은 commonMain에 있다.

/** 디시 시각은 한국 시간이라 기기 시간대와 상관없이 KST로 계산한다(반고닉 글 찾기 화면이 쓴다). */
internal val KST: ZoneId = ZoneId.of("Asia/Seoul")

private val defaultClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

internal actual fun defaultRankingHttp(): RankingHttp = OkHttpRankingHttp(defaultClient)

/** 앱 크롤러. 테스트는 가짜 디시 서버를 붙인 [client]를 넣는다. */
internal fun GalleryRankingCrawler(
    client: OkHttpClient = defaultClient,
    ownPace: CommentListPace? = null,
    listGiveUpMillis: Long = 3 * 60_000L,
    listBlockGiveUpMillis: Long = 12 * 60_000L,
    listBlockRetryMillis: Long = CommentListPace.BLOCK_PAUSE_MILLIS,
    commentOutageGiveUpMillis: Long = GalleryRankingCrawler.MAX_BLOCK_MILLIS
) = GalleryRankingCrawler(OkHttpRankingHttp(client), ownPace, listGiveUpMillis, listBlockGiveUpMillis, listBlockRetryMillis,
    commentOutageGiveUpMillis)

internal class OkHttpRankingHttp(private val client: OkHttpClient) : RankingHttp {
    override suspend fun get(url: String): RankingHttp.Reply? =
        send(Request.Builder().url(url).header("User-Agent", GalleryRankingCrawler.USER_AGENT).build()) { it.reply() }

    override suspend fun post(url: String, form: List<Pair<String, String>>, headers: Map<String, String>): RankingHttp.Reply? {
        val body = FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build()
        val request = Request.Builder().url(url).post(body).header("User-Agent", GalleryRankingCrawler.USER_AGENT)
            .apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        return send(request) { it.reply() }
    }

    override suspend fun bytes(url: String): ByteArray? =
        send(Request.Builder().url(url).header("User-Agent", GalleryRankingCrawler.USER_AGENT).build()) { response ->
            if (response.isSuccessful) response.body.bytes() else null
        }

    // 실패 응답은 본문을 읽지 않는다(예전처럼 응답 코드만 본다).
    private fun Response.reply() = RankingHttp.Reply(code, if (isSuccessful) body.string() else "", request.url.toString())

    /**
     * 요청을 보내 [read]로 읽는다. 실패하면 null. OkHttp execute()는 코루틴 취소로 멈추지 않아, 취소되면 요청을 끊고(call.cancel)
     * 스레드도 깨운다. 그래서 목록이 실패하거나 만들기를 멈추면 받던 댓글 요청을 기다리지 않고 바로 끝난다.
     */
    private suspend fun <T> send(request: Request, read: (Response) -> T): T? = coroutineScope {
        val call = client.newCall(request)
        val canceller = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            runInterruptible(Dispatchers.IO) { runCatching { call.execute().use(read) }.getOrNull() }
                .also { ensureActive() }
        } finally {
            canceller.cancel()
        }
    }
}

internal actual object RankingHtml {
    private val listDate = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val COVER_STYLE = Regex("""background-image\s*:\s*url\(\s*['"]?([^'")\s]+)""")

    actual fun listPage(html: String): List<RankingPost> =
        Jsoup.parse(html).select("tbody.listwrap2 tr.us-post, .gall_list tbody tr.us-post").mapNotNull { row ->
            if (row.attr("data-type") == "icon_notice" || row.selectFirst("em.icon_notice") != null) return@mapNotNull null
            val no = row.selectFirst(".gall_num")?.text()?.trim()?.toLongOrNull() ?: return@mapNotNull null
            val writer = row.selectFirst(".gall_writer") ?: return@mapNotNull null
            val time = row.selectFirst(".gall_date")?.attr("title")
                ?.let { runCatching { LocalDateTime.parse(it, listDate).toKotlinLocalDateTime() }.getOrNull() } ?: return@mapNotNull null
            val uid = writer.attr("data-uid").trim()
            val icon = writer.selectFirst("a.writer_nikcon img")?.attr("src").orEmpty()
            // 제목·조회수·개념글 표시는 반고닉 글 찾기(UserPostSearch.parseSearchPage)와 같은 칸에서 읽는다.
            RankingPost(
                title = row.select(".gall_tit > a").firstOrNull { !it.hasClass("reply_numbox") }?.text()?.trim().orEmpty(),
                views = row.selectFirst(".gall_count")?.text()?.trim()?.replace(",", "")?.toIntOrNull() ?: 0,
                concept = isConceptType(row.attr("data-type")),
                recommendConcept = "recom" in row.attr("data-type"),
                recommends = row.selectFirst(".gall_recommend")?.text()?.trim()?.replace(",", "")?.toIntOrNull() ?: 0,
                no = no,
                nick = writer.attr("data-nick").ifBlank { writer.selectFirst("em")?.text().orEmpty() }.trim(),
                uid = uid,
                ip = if (uid.isBlank()) writer.attr("data-ip").trim() else "",
                nickType = GalleryRankingCrawler.nickType(uid, icon),
                iconUrl = iconUrl(icon),
                time = time,
                commentCount = row.selectFirst(".reply_numbox .reply_num")?.text()
                    ?.trim('[', ']', ' ')?.substringBefore('/')?.toIntOrNull() ?: 0
            )
        }.distinctBy { it.no }

    /** 갤러리 정보의 대문 이미지 주소. 마이너·미니는 소개 칸(`.mintro_imgbox`) `span.cover`의 배경, 정식은 정보 창 그림(`data-src`). 없으면 null. */
    actual fun coverUrl(html: String): String? {
        val doc = Jsoup.parse(html)
        doc.select(".mintro_imgbox span.cover[style]").firstNotNullOfOrNull { COVER_STYLE.find(it.attr("style"))?.groupValues?.get(1) }
            ?.let { return it.trim() }
        return doc.selectFirst(".gall_info .imgbox img[data-src]")?.attr("data-src")?.trim()?.takeIf { it.startsWith("http") }
    }

    actual fun titleName(html: String): String? =
        Jsoup.parse(html).title().substringBefore(" - ").trim().takeIf(String::isNotEmpty)

    actual fun defaultNick(html: String): String? =
        Jsoup.parse(html).selectFirst("#gall_nick_name")?.attr("value")?.trim()?.takeIf(String::isNotEmpty)

    actual fun iconUrl(raw: String): String {
        val src = if ('<' in raw) Jsoup.parse(raw).selectFirst("img")?.attr("src").orEmpty() else raw.trim()
        if (src.isEmpty()) return ""
        val uri = runCatching { URI("https://gall.dcinside.com/").resolve(src) }.getOrNull() ?: return ""
        return if (GalleryRankingCrawler.isDcHost(uri.host.orEmpty())) uri.toString().replaceFirst("http://", "https://") else ""
    }

    actual fun splitUrl(text: String): Triple<String, String, String?>? {
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        return Triple(host, uri.path.orEmpty(), uri.rawQuery)
    }

    actual fun decodeQueryValue(text: String): String = URLDecoder.decode(text, Charsets.UTF_8)
}

/**
 * Pretendard Medium에서 영문·숫자·기호·자주 쓰는 한글 2,350자만 남긴 글꼴(SIL OFL 1.1, 옆의 DCCleanerRanking-OFL.txt).
 * OFL 예약 이름이라 고친 글꼴 이름은 'DCCleaner Ranking'이다. 빠진 글자는 기기 글꼴로 그려진다.
 * 굵은 글씨는 Medium을 굵게 합성한다.
 */
internal fun rankingFontBytes(): ByteArray =
    requireNotNull(GalleryRankingResult::class.java.getResourceAsStream("/dccleaner/DCCleanerRanking-Medium.ttf")) {
        "DCCleanerRanking-Medium.ttf is missing"
    }.use { it.readBytes() }

/** [page]번째 장을 PNG로 [out]에 쓴다. 띠를 다 쓸 때마다 [onProgress]로 0~100을 알린다. 시작하면 화면을 떠나도 끝까지 쓴다. */
internal fun RankingImage.writePng(out: OutputStream, page: Int = 0, stripRows: Int = RankingImage.STRIP_ROWS, onProgress: (Int) -> Unit = {}) {
    require(stripRows % SCALE_ROWS == 0) { "stripRows must be a multiple of ${SCALE_ROWS}" }
    val rows = pageRows(page)
    val width = OUTPUT_WIDTH
    val strip = androidx.compose.ui.graphics.ImageBitmap(width, stripRows)
    val row = IntArray(width)
    PngWriter(out, width, rows).use { png ->
        for (start in 0 until rows step stripRows) {
            drawPage(strip, page, start)
            for (y in 0 until minOf(strip.height, rows - start)) {
                strip.readPixels(row, startY = y, width = width, height = 1)
                png.writeRow(row)
            }
            onProgress(((start + strip.height).coerceAtMost(rows).toLong() * 100 / rows).toInt())
        }
        png.finish()
    }
}

internal actual fun holdRankingAwake(): AutoCloseable = com.dccleaner.app.runtime.KeepAwake.hold()

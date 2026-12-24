package com.dccleaner.app.network

import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toJavaLocalDate
import kotlinx.datetime.toKotlinLocalDate
import java.time.format.DateTimeFormatter
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 가짜 디시. 앱의 OkHttp 클라이언트에 끼워 진짜 디시에는 아무 요청도 보내지 않는다(proceed를 부르지 않는다).
 * HTTP 리다이렉트(301·302)는 OkHttp처럼 따라가고, 최종 응답의 request를 따라간 주소로 둔다(앱이 그것으로 리다이렉트를 알아챈다).
 * [maxRequests]를 넘으면 [capHit]을 켜고 503을 준다 — 끝없이 도는 흐름을 잡는다.
 */
internal class FakeDc(val maxRequests: Int = 3_000, var route: (Request) -> Reply) : Interceptor {
    class Reply(val code: Int = 200, val body: String = "", val location: String? = null)

    init { noCommentListPace() }

    val requests = CopyOnWriteArrayList<String>()
    @Volatile var capHit = false
    /** 응답의 Date 머리. null이면 머리가 없다. */
    @Volatile var dateHeader: (() -> String)? = null

    val client: OkHttpClient = OkHttpClient.Builder().addInterceptor(this).build()

    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        var hops = 0
        while (true) {
            if (requests.size >= maxRequests) {
                capHit = true
                return build(request, Reply(503, ""))
            }
            requests += "${request.method} ${request.url}"
            val reply = route(request)
            val location = reply.location
            if (reply.code in 301..308 && location != null && hops < 10) {
                hops++
                request = request.newBuilder().url(request.url.resolve(location)!!).get().build()
                continue
            }
            return build(request, reply)
        }
    }

    private fun build(request: Request, reply: Reply) = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
        .code(reply.code).message("fake").body(reply.body.toResponseBody())
        .sentRequestAtMillis(System.currentTimeMillis()).receivedResponseAtMillis(System.currentTimeMillis())
        .apply { dateHeader?.let { header("Date", it()) } }.build()

    fun count(predicate: (String) -> Boolean) = requests.count(predicate)

    companion object {
        fun ok(body: String) = Reply(200, body)
        fun form(request: Request, name: String): String? =
            (request.body as? FormBody)?.let { body -> (0 until body.size).firstOrNull { body.name(it) == name }?.let(body::value) }

        /** 디시 서버에 연결하지 않도록 [cleaner]의 클라이언트를 바꾸고 로그인 아이디를 넣는다. */
        fun attach(cleaner: Cleaner, dc: FakeDc, userId: String) {
            Cleaner::class.java.getDeclaredField("client").apply { isAccessible = true }.set(cleaner, dc.client)
            Cleaner::class.java.getDeclaredField("userId").apply { isAccessible = true }.set(cleaner, userId)
            // 갤로그 문의 1.3·2·0.9초를 실제로 기다리지 않게(간격은 GallogGateTest가 따로 본다). 앞 시험의 막힘도 지운다.
            com.dccleaner.app.runtime.GallogWork.gapMillis = 0
            com.dccleaner.app.runtime.GallogWork.startGapMillis = 0
            com.dccleaner.app.runtime.GallogWork.guestbookGapMillis = 0
            com.dccleaner.app.runtime.GallogWork.blockMillis = com.dccleaner.app.runtime.GallogWork.BLOCK_MILLIS
            com.dccleaner.app.runtime.GallogWork.resetForTest()
            noCommentListPace()
        }

        /** 댓글 목록 간격을 실제로 기다리지 않게(간격은 CommentListPaceTest가 따로 본다). */
        fun noCommentListPace() {
            CommentListPace.shared = CommentListPace(gapMillis = 0, pauseMillis = 0)
            CommentListPace.boardPages = CommentListPace(gapMillis = 0, pauseMillis = 20, giveUpMillis = 1_000)
        }

        fun close(dc: FakeDc) {
            dc.client.dispatcher.executorService.shutdown()
            dc.client.connectionPool.evictAll()
        }
    }
}

/**
 * 갤로그 한 계정. 2026-12-05 공개 갤로그(로그인 없이)에서 본 실제 모양을 따른다:
 * - 쪽마다 20개, 쪽 칸 `<div class="bottom_paging_box iconpaging">`, 10쪽 묶음 + "다음"·"끝" 링크
 *   (갤러리 고름 없음: `?p=1&amp;p=N`, 갤러리 고름: `?cno=X&amp;p=N`).
 * - 끝을 넘은 쪽은 HTTP 200에 본문 `<script type="text/javascript">location.replace("?p=마지막");</script>`만 온다(갤러리 번호는 빠짐).
 * - 목록에 없는 갤러리 번호(cno)를 달라면 전체 목록과 `select_ul(..., 'filter', '')`가 온다.
 * - 갤러리를 고르면 `<span class="num">(N)</span>`(그 갤러리 글 수)가 붙고, 전체 보기엔 없다.
 * - 로그인하지 않고 비공개 갤로그를 보면 갤러리 선택지 없이 "비공개"·"게시물이 없습니다."만 보이고 쪽 칸도 없다.
 * 삭제 응답(로그인 필요)은 실제로 확인하지 못해 코드·기존 시험의 모양을 쓴다.
 */
internal class FakeGallog(val uid: String) {
    data class Item(
        val no: Int,
        val type: String,
        val cno: String,
        val galleryName: String,
        val galleryId: String,
        val postNo: Long,
        val date: LocalDate,
        val text: String,
        /** 삭제에 성공했다고 답해도 목록에서 사라지지 않는 항목(디시 쪽 지연 가정). */
        val sticky: Boolean = false,
        /** 글 줄의 댓글 수 칸(`[N]`, 2026-12-10 갤로그 글 목록 샘플과 같은 모양). 0이면 칸이 없다. */
        val replies: Int = 0
    )

    val items = mutableListOf<Item>() // 최신(번호 큰 것)부터
    @Volatile var loggedIn = true
    @Volatile var privateGallog = true
    val deleteCalls = CopyOnWriteArrayList<String>()
    /** 목록 요청 전마다 불린다. null이 아니면 그 응답을 그대로 돌려준다(이상한 응답 끼우기). */
    var beforeList: (type: String, cno: String?, page: Int) -> FakeDc.Reply? = { _, _, _ -> null }
    /** 삭제 응답을 바꾼다. null이면 기본 동작. */
    var deleteReply: (no: String) -> FakeDc.Reply? = { null }
    /** 갤로그 첫 화면(/)도 비게(진짜 IP 막힘 흉내). 목록 한 쪽만 비고 첫 화면이 정상이면 앱은 막힘으로 보지 않는다. */
    @Volatile var homeBlank = false

    private var nextNo = 1

    @Synchronized fun add(type: String, cno: String, galleryName: String, galleryId: String, count: Int, date: LocalDate = java.time.LocalDate.now().toKotlinLocalDate(), sticky: Boolean = false, text: String? = null, replies: Int = 0) {
        repeat(count) {
            val no = nextNo++
            items.add(0, Item(no, type, cno, galleryName, galleryId, 1_000_000L + no, date, text ?: "${type}-$no", sticky, replies))
        }
    }

    @Synchronized fun live(type: String, cno: String? = null) = items.filter { it.type == type && (cno == null || it.cno == cno) }

    fun route(request: Request): FakeDc.Reply? {
        val url = request.url
        if (url.host != "gallog.dcinside.com") return null
        val segments = url.pathSegments.filter(String::isNotEmpty)
        if (segments.isEmpty() && request.method == "GET") return FakeDc.ok(if (homeBlank) "" else "<html>갤로그</html>")
        if (segments.firstOrNull() != uid) return FakeDc.Reply(404, NOT_FOUND)
        return when {
            request.method == "POST" && segments.drop(1) == listOf("ajax", "log_list_ajax", "delete") -> delete(FakeDc.form(request, "no").orEmpty())
            segments.size >= 2 && segments[1] in setOf("posting", "comment") ->
                list(segments[1], url.queryParameter("cno"), url.queryParameter("p")?.toIntOrNull() ?: 1)
            else -> FakeDc.Reply(404, NOT_FOUND)
        }
    }

    @Synchronized private fun delete(no: String): FakeDc.Reply {
        deleteCalls += no
        deleteReply(no)?.let { return it }
        if (!loggedIn) return FakeDc.ok("""{"result":"fail","msg":"로그인 후 이용해 주세요."}""")
        val item = items.firstOrNull { it.no.toString() == no }
            ?: return FakeDc.ok("""{"result":"fail","msg":"글 번호가 올바르지 않습니다."}""")
        if (!item.sticky) items.remove(item)
        return FakeDc.ok("""{"result":"success"}""")
    }

    @Synchronized private fun list(type: String, cno: String?, page: Int): FakeDc.Reply {
        beforeList(type, cno, page)?.let { return it }
        val loginButton = if (loggedIn) """<a class="btn_top_loginout" href="https://sign.dcinside.com/logout">로그아웃</a>"""
            else """<a class="btn_top_loginout" href="https://sign.dcinside.com/login?s_url=https%3A%2F%2Fgallog.dcinside.com%2F$uid">로그인</a>"""
        if (!loggedIn && privateGallog) return FakeDc.ok(privatePage(type, loginButton))
        val ofType = items.filter { it.type == type }
        val galleries = ofType.groupBy { it.cno }.mapValues { it.value.first().galleryName }
        val selected = cno?.takeIf { it in galleries }
        val shown = if (selected != null) ofType.filter { it.cno == selected } else ofType
        val pages = maxOf(1, (shown.size + PER_PAGE - 1) / PER_PAGE)
        if (page > pages) return FakeDc.ok("""<script type="text/javascript">location.replace("?p=$pages");</script>""")
        val options = galleries.entries.joinToString("\n") { (gno, name) ->
            """<li data-value="$gno" onclick="location.href='/$uid/$type/index?cno=$gno'">$name</li>"""
        }
        val num = if (selected != null) """<span class="num">(${"%,d".format(shown.size)})</span>""" else ""
        val rows = shown.drop((page - 1) * PER_PAGE).take(PER_PAGE).joinToString("\n") { item ->
            val replies = if (item.replies > 0) """<span class="comment_num">[${item.replies}]</span>""" else ""
            val body = if (type == "posting") """<div class="galltit"><strong>${item.text}</strong>$replies</div>"""
                else """<p class="txt">${item.text}</p>"""
            """
  <li class="" data-no="${item.no}">
	  <div class="cont">
		<div class="gall_linkbox">
		  <a class="link " href="https://gall.dcinside.com/board/view?id=${item.galleryId}&no=${item.postNo}" target="_blank">
			$body
			<div class="nameday "><span class="gall_name">
								${item.galleryName}</span>
				<span class="date">${item.date.toJavaLocalDate().format(DOT_DATE)}</span>
			</div>
		  </a>
		</div>
	  </div>
  </li>"""
        }
        val list = if (rows.isEmpty()) """<div class="gallog_empty ">
  게시물이 없습니다.
</div>""" else """<ul class="cont_listbox">$rows
</ul>${paging(type, selected, page, pages)}"""
        return FakeDc.ok("""<!DOCTYPE html><html><head><title>갤로그</title></head><body>
$loginButton
<button type="button" class="on" onclick="location.href='/$uid/$type'">전체<span class="num">(${"%,d".format(ofType.size)})</span></button>
<div class="cont_box">
  <div class="option_sort gallog">
	<div class="select_box select_arraybox">
	  <div class="select_area">전체 보기</div>
	  <ul class="option_box" style="display:none">
	<li data-value="" onclick="location.href='/$uid/$type/index'">전체 보기</li>
	$options
	  </ul>
	</div>
	$num
	<span class="whitebox">일부공개</span>          </div>
  <script>select_ul($('.option_sort .select_box'), 'filter', '${selected.orEmpty()}');</script>
  $list
</div>
</body></html>""")
    }

    private fun paging(type: String, selected: String?, page: Int, pages: Int): String {
        val base = if (selected != null) "/$uid/$type/index?cno=$selected&amp;p=" else "/$uid/$type/index?p=$page&amp;p="
        val start = (page - 1) / 10 * 10 + 1
        val end = minOf(start + 9, pages)
        return buildString {
            append("""<div class="bottom_paging_box iconpaging">""")
            if (start > 1) append("""<a  class="sp_pagingicon page_first" href="${base}1">처음</a><a  class="sp_pagingicon page_prev" href="$base${start - 1}">이전</a>""")
            for (p in start..end) append(if (p == page) "<em>$p</em>" else """<a href="$base$p">$p</a>""")
            if (end < pages) append("""<a  class="sp_pagingicon page_next" href="$base${end + 1}">다음</a><a  class="sp_pagingicon page_end" href="$base$pages">끝</a>""")
            append("</div>")
        }
    }

    private fun privatePage(type: String, loginButton: String) = """<!DOCTYPE html><html><head><title>갤로그</title></head><body>
$loginButton
<div class="cont_box">
  <div class="option_sort gallog">
	<div class="select_box select_arraybox">
	  <div class="select_area">전체 보기</div>
	  <ul class="option_box" style="display:none">
	<li data-value="" onclick="location.href='/$uid/$type/index'">전체 보기</li>
	  </ul>
	</div>
	<span class="greybox">비공개</span>          </div>
  <script>select_ul($('.option_sort .select_box'), 'filter', '');</script>
<div class="gallog_empty ">
  게시물이 없습니다.
</div>
</div>
</body></html>"""

    companion object {
        const val PER_PAGE = 20
        private val DOT_DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd")
        /** 없는 식별코드 갤로그: 실제는 HTTP 404에 CodeIgniter "404 Page Not Found" 페이지. */
        const val NOT_FOUND = "<!DOCTYPE html><html lang=\"en\"><head><title>404 Page Not Found</title></head><body><h1>404 Page Not Found</h1></body></html>"
    }
}

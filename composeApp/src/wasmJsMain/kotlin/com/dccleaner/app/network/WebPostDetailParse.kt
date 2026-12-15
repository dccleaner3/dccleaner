package com.dccleaner.app.network

import com.dccleaner.app.model.PostDetails
import org.w3c.dom.Element
import org.w3c.dom.asList

// 아이폰 사파리용 글 보기 풀기: 앱 Cleaner.getPostDetails·getPostWriterUid와 같은 판정.
// 사파리(아이폰 UA)는 PC 글 주소가 모바일 글 보기(m.dcinside.com)로 옮겨 가므로 모바일 쪽 같은 값을 읽는다.
// 아이패드(데스크톱 UA)처럼 PC 페이지가 오면 앱과 같은 선택자로 읽는다. 바꾸면 앱 쪽과 같이 바꾼다.

/**
 * 지워진(또는 없는) 글: 앱처럼 PC 글 보기의 404로만 안다(글 보기는 PC 브라우저 이름을 실어 PC 페이지를 받는다).
 * 모바일 글 보기로 옮겨 가 403 + 안내 문구가 와도 지워진 글로 보지 않는다 — 폐쇄된 마이너 갤러리의 멀쩡한 글도
 * 모바일은 같은 403 문구("숨김 또는 삭제되었습니다" 등)로 답해서(2026-12-14 확인), 앱이 남기는 글을 지우게 된다. 그때는 못 읽음(남김).
 */
internal fun postPageGone(status: Int, html: String): Boolean = status == 404

/**
 * 모바일 글 보기의 403 안내(penalty-box: "작성자가 삭제했거나…"·"숨김 또는 삭제되었습니다"). 디시가 그 글에 답한 것이라 연결 실패가 아니다:
 * 앱의 "수 칸 없는 글"처럼 조용히 남기고 연속 실패(3번이면 "연결 끊김"으로 멈춤)에 세지 않는다. 안내 없는 403(차단 등)은 그대로 못 읽음.
 */
internal fun mobilePostRefused(status: Int, html: String): Boolean =
    status == 403 && "penalty-box" in html && REFUSED_POST_PHRASES.any { it in html }

/** 그 글에 대한 답이라고 아는 모바일 403 문구. 같은 틀의 다른 안내(차단 등)는 모르는 것이라 못 읽음(실패)으로 둔다. */
private val REFUSED_POST_PHRASES = listOf("작성자가 삭제했거나", "숨김 또는 삭제되었습니다")

private fun digits(text: String?): Int? = text?.replace(Regex("[^0-9]"), "")?.toIntOrNull()

/** 앱 getPostDetails와 같은 결과. 못 읽었으면 null(실패로 센다), 수 칸이 없는 글·모바일 403 안내면 모두 null(남김). */
internal fun parsePostDetailsPage(status: Int, html: String): PostDetails? {
    if (postPageGone(status, html)) return PostDetails(recommendCount = 0, commentCount = 0, viewCount = 0)
    if (mobilePostRefused(status, html)) return PostDetails(recommendCount = null, commentCount = null, viewCount = null)
    if (status !in 200..299 || html.isBlank()) return null
    val doc = com.dccleaner.app.web.parseHtml(html)
    // PC 글 보기(앱과 같은 선택자·규칙).
    val recommendElement = doc.querySelector(".fr .gall_reply_num")
    val commentWrap = doc.querySelector(".comment_wrap[data-comment-cnt]")
    val legacyCommentElement = doc.querySelector(".fr .gall_comment a")
    val viewElement = doc.querySelector(".fr .gall_count")
    if (recommendElement != null || commentWrap != null || legacyCommentElement != null || viewElement != null) {
        val recommendCount = digits(recommendElement?.jsoupText()) ?: if (recommendElement != null) 0 else null
        val commentCount = digits(commentWrap?.getAttribute("data-comment-cnt"))
            ?: digits(legacyCommentElement?.jsoupText())
            ?: if (commentWrap != null || legacyCommentElement != null) 0 else null
        val viewCount = digits(viewElement?.jsoupText()) ?: if (viewElement != null) 0 else null
        return PostDetails(recommendCount, commentCount, viewCount)
    }
    // 모바일 글 보기: 제목 아래 "조회수 N · 추천 N · 댓글 N" 한 줄(PC 머리의 조회·추천·댓글과 같은 값).
    val items = doc.querySelector(".gall-thum-btm-inner .ginfo2")?.querySelectorAll("li")?.asList()
        ?.filterIsInstance<Element>()?.map { it.jsoupText() }.orEmpty()
    fun count(label: String): Int? = items.firstOrNull { it.startsWith(label) }?.let { digits(it) ?: 0 }
    val recommendCount = count("추천")
    val commentCount = count("댓글")
    val viewCount = count("조회")
    // 성인 인증·차단 안내처럼 수 칸이 없는 200은 그 글만의 일이다(앱과 같음).
    return PostDetails(recommendCount, commentCount, viewCount)
}

/**
 * 앱 getPostWriterUid와 같은 결과: 지워진 글이면 [myUid](내 글로 본다 — "원글이 지워진 댓글은 지운다" 결정), 못 읽었으면 null,
 * 읽었는데 글쓴이 식별코드가 없으면(유동 글) 빈 글자. 모바일 403 안내는 글쓴이를 모르니 내 글로 보지 않고 빈 글자(남김, 실패로 세지 않음).
 */
internal fun parsePostWriterUid(status: Int, html: String, myUid: String): String? {
    if (postPageGone(status, html)) return myUid
    if (mobilePostRefused(status, html)) return ""
    if (status !in 200..299 || html.isBlank()) return null
    val doc = com.dccleaner.app.web.parseHtml(html)
    doc.querySelector(".gall_writer[data-uid]")?.let { return it.getAttribute("data-uid").orEmpty() }
    // 모바일 글 보기는 글쓴이 식별코드를 숨은 칸 board_user_id에 둔다(유동 글은 빈 값).
    return doc.querySelector("input#board_user_id")?.getAttribute("value").orEmpty()
}

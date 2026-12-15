package com.dccleaner.app.network

import com.dccleaner.app.model.PostListResult

/** 갤로그 목록 한 쪽을 읽은 결과. [failure]는 못 받은 까닭(로그용, 개인 정보 없음). */
/** [loggedOut]면 갤로그가 로그인이 풀린 화면으로 왔다(다시 받아도 같아 바로 멈춘다). [gallogBlocked]면 디시가 갤로그를 막아 쉬는 중([GallogWork]). */
class GallogListRead(
    val result: PostListResult, val failure: String? = null, val privateGallog: Boolean = false, val loggedOut: Boolean = false,
    val gallogBlocked: Boolean = false
)

/** 갤로그 첫 화면 응답(로그인 없이 만드는 리캡). [html]이 null이면 못 받은 것, [notFound]면 없는 식별코드(404). */
class GallogHomeReply(val html: String?, val notFound: Boolean = false, val blocked: Boolean = false, val failure: String? = null, val gallogBlocked: Boolean = false)

/** 갤로그 달력 한 달 응답. [html]이 null이면 못 받은 것, [blocked]면 403(다시 두드리지 않는다), [gallogBlocked]면 막혀 쉬는 중([GallogWork]). */
class GallogCalendarReply(val html: String?, val blocked: Boolean = false, val failure: String? = null, val gallogBlocked: Boolean = false)

/** 디시콘 그림 주소(`…/dccon.php?no=값`)에서 값을 꺼낸다. */
internal fun dcconPath(url: String): String? =
    url.substringAfter("dccon.php?no=", "").substringBefore('&').takeIf { it.isNotEmpty() }

/** 갤로그 글 줄의 댓글 수 칸(`[3]`, 보이스리플이 붙으면 `[3/1]`)의 앞 숫자. 칸이 없으면(댓글 없음) 0. */
internal fun gallogCommentNum(text: String?): Int = text?.let { Regex("""\d+""").find(it)?.value?.toIntOrNull() } ?: 0

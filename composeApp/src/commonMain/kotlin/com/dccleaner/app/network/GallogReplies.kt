package com.dccleaner.app.network

import com.dccleaner.app.model.PostListResult

/** 갤로그 목록 한 쪽을 읽은 결과. [failure]는 못 받은 까닭(로그용, 개인 정보 없음). */
/** [loggedOut]면 갤로그가 로그인이 풀린 화면으로 왔다(다시 받아도 같아 바로 멈춘다). [gallogBlocked]면 디시가 갤로그를 막아 쉬는 중([GallogWork]). */
class GallogListRead(
    val result: PostListResult, val failure: String? = null, val loggedOut: Boolean = false,
    val gallogBlocked: Boolean = false
)

/** 디시콘 그림 주소(`…/dccon.php?no=값`)에서 값을 꺼낸다. */
internal fun dcconPath(url: String): String? =
    url.substringAfter("dccon.php?no=", "").substringBefore('&').takeIf { it.isNotEmpty() }

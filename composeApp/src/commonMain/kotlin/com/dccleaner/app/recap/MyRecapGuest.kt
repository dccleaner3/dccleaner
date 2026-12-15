package com.dccleaner.app.recap


/*
 * 로그인 없이 만드는 리캡(사용자 2026-12-13): 갤로그 주소나 식별코드를 넣으면 그 공개 갤로그를 읽는다.
 * 먼저 갤로그 첫 화면을 한 번 받아 닉네임과 글·댓글 칸의 공개 여부를 본다(받으면 달력에 쓰는 ci_c 쿠키도 생긴다).
 */

/** 넣은 글자(PC·모바일 갤로그 주소 또는 식별코드)를 식별코드로. 못 읽으면 null. 반고닉 글 찾기와 같은 해석. */
internal fun recapGuestUid(input: String): String? = normalizeGallogUid(input)

/** 입력 칸이 틀렸을 때 칸 아래 말. 맞으면 null. */
internal fun recapGuestInputError(input: String): String? = when {
    input.isBlank() -> "갤로그 주소나 식별코드를 넣어 주세요"
    recapGuestUid(input) == null -> "식별코드는 영문·숫자로 돼 있어요. 닉네임이 아니라 갤로그 주소나 식별코드를 넣어 주세요"
    else -> null
}

// 디시 식별코드는 소문자다(대문자로 넣으면 갤로그가 소문자 주소로 보내고 data-uid도 소문자). 휴대폰 키보드의 첫 글자 대문자를 맞춘다.
// PC(gallog.dcinside.com/식별코드)·모바일(m.dcinside.com/gallog/식별코드) 갤로그 주소를 붙여 넣어도 식별코드만 꺼낸다.
internal fun normalizeGallogUid(input: String): String? {
    val text = input.trim()
    val fromGallog = GALLOG_UID_URL.matchEntire(text)?.groupValues?.get(1)
    return (fromGallog ?: text).lowercase().takeIf { it.matches(Regex("[a-z0-9_]{2,40}")) }
}

private val GALLOG_UID_URL = Regex("""(?:https?://)?(?:gallog\.dcinside\.com|m\.dcinside\.com/gallog)/([A-Za-z0-9_]+)(?:[/?#].*)?""", RegexOption.IGNORE_CASE)

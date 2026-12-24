package com.dccleaner.app.network

// 디시 식별코드는 소문자다(대문자로 넣으면 갤로그가 소문자 주소로 보내고 data-uid도 소문자). 휴대폰 키보드의 첫 글자 대문자를 맞춘다.
// PC(gallog.dcinside.com/식별코드)·모바일(m.dcinside.com/gallog/식별코드) 갤로그 주소를 붙여 넣어도 식별코드만 꺼낸다.
internal fun normalizeGallogUid(input: String): String? {
    val text = input.trim()
    val fromGallog = GALLOG_UID_URL.matchEntire(text)?.groupValues?.get(1)
    return (fromGallog ?: text).lowercase().takeIf { it.matches(Regex("[a-z0-9_]{2,40}")) }
}

private val GALLOG_UID_URL = Regex("""(?:https?://)?(?:gallog\.dcinside\.com|m\.dcinside\.com/gallog)/([A-Za-z0-9_]+)(?:[/?#].*)?""", RegexOption.IGNORE_CASE)

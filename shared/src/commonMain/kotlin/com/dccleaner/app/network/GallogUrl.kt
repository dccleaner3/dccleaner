package com.dccleaner.app.network

import com.dccleaner.app.text.urlDecode

/** 갤로그 줄 글 주소(…?id=x&no=1, `&amp;` 꼴도)에서 갤 id. 없거나 못 풀면 null. */
fun gallogPostGalleryId(postUrl: String): String? {
    val encodedId = Regex("(?:[?&]|&amp;)id=([^&#]+)")
        .find(postUrl)
        ?.groupValues
        ?.getOrNull(1)
    if (encodedId.isNullOrBlank()) return null
    return runCatching {
        urlDecode(encodedId)
    }.getOrNull()?.takeIf(String::isNotBlank)
}

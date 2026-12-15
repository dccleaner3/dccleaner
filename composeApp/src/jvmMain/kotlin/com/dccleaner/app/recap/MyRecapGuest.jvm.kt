package com.dccleaner.app.recap

import org.jsoup.Jsoup

internal actual fun parseRecapGuestHome(html: String): RecapGuestHome? {
    val doc = Jsoup.parse(html)
    val nickname = doc.selectFirst(".galler_info .nick_name")?.text()?.trim()?.takeIf(String::isNotEmpty) ?: return null
    fun private(kind: String): Boolean? = doc.select("div.cont_head")
        .firstOrNull { it.selectFirst("h2.tit")?.attr("onclick")?.contains("/$kind'") == true }
        ?.select("span.greybox")?.any { it.text().trim() == "비공개" }
    return RecapGuestHome(nickname, private("posting") ?: return null, private("comment") ?: return null)
}

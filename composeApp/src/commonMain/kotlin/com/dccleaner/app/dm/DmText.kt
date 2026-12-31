package com.dccleaner.app.dm

/** 누를 수 있는 주소. */
internal val DM_LINK = Regex("https?://[^\\s]+")
internal fun firstLink(text: String): String? = DM_LINK.find(text)?.value

/** 미리보기에 늘 같이 보이는 주소의 이름. 제목은 보낸 쪽이 적어 속일 수 있으므로 실제로 열리는 곳을 뽑는다("youtube.com@나쁜곳"이면 나쁜곳). */
internal fun linkHost(url: String): String =
    url.substringAfter("://").substringBefore('/').substringBefore('\\').substringBefore('?').substringBefore('#').substringAfterLast('@').substringBefore(':').lowercase().trimEnd('.').removePrefix("www.")

/** 카드에 보일 주소. 길면 앞을 줄인다: 어디로 가는지는 끝에 있다("youtube.com.….evil.com"). */
internal fun shownHost(url: String): String = linkHost(url).let { if (it.length > 40) "…" + it.takeLast(39) else it }

private val YOUTUBE = Regex("https?://(?:(?:www|m|music)\\.)?(?:youtube\\.com/(?:watch\\?(?:[^#\\s]*&)?v=|shorts/|live/|embed/)|youtu\\.be/)([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-]).*")
internal fun youtubeId(url: String): String? = YOUTUBE.matchEntire(url)?.groupValues?.get(1)

/** 보내는 앱이 제목을 읽으러 가도 되는 주소. 디시는 요청이 늘면 막힐 수 있어 빼고(사용자 2026-12-27), 공유기 같은 집 안 주소도 뺀다. */
internal fun mayReadTitle(url: String): Boolean {
    val host = linkHost(url)
    return url.startsWith("https://") && '.' in host && host.any { it in 'a'..'z' } && !isDcHost(host)
}
internal fun isDcHost(host: String) = host == "dcinside.com" || host.endsWith(".dcinside.com") || host == "dcinside.co.kr" || host.endsWith(".dcinside.co.kr")

private const val MAX_TITLE = 80
/** 한 줄로 짧게. 글자 방향을 뒤집는 것 같은 안 보이는 글자는 뺀다. 남는 것이 없으면 null. */
internal fun cleanTitle(raw: String): String? = raw.replace(Regex("[\\u0000-\\u0020\\u00A0\\u2028\\u2029]+"), " ")
    .filterNot { it in '\u007F'..'\u009F' || it in '\u200E'..'\u200F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }
    .trim().take(MAX_TITLE).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }.trim().ifEmpty { null }

// 길이를 막아 둔다: 닫지 않은 태그만 가득한 페이지에서 끝없이 훑지 않게.
private val META = Regex("<meta\\s[^>]{0,2000}>", RegexOption.IGNORE_CASE)
private val OG_TITLE = Regex("(?:property|name)\\s*=\\s*[\"']?og:title[\"'\\s/>]", RegexOption.IGNORE_CASE)
private val CONTENT = Regex("content\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE)
/** 사이트들이 미리보기용으로 적어 두는 공통 제목(Open Graph). 없으면 null. */
internal fun pageTitle(html: String): String? = META.findAll(html).map { it.value }.firstOrNull { OG_TITLE.containsMatchIn(it) }
    ?.let { CONTENT.find(it) }?.let { it.groupValues[1] + it.groupValues[2] }?.let(::unescapeHtml)?.let(::cleanTitle)

private val ENTITY = Regex("&(?:#(\\d{1,7})|#[xX]([0-9a-fA-F]{1,6})|(amp|lt|gt|quot|apos|nbsp));")
private fun unescapeHtml(text: String) = ENTITY.replace(text) { m ->
    val code = m.groupValues[1].toIntOrNull() ?: m.groupValues[2].toIntOrNull(16)
    if (code != null) (if (code in 1..0x10FFFF && code !in 0xD800..0xDFFF) codePoint(code) else "")
    else when (m.groupValues[3]) { "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"; else -> " " }
}
private fun codePoint(code: Int) = if (code < 0x10000) code.toChar().toString()
    else charArrayOf((0xD800 + ((code - 0x10000) shr 10)).toChar(), (0xDC00 + ((code - 0x10000) and 0x3FF)).toChar()).concatToString()

/** 빈칸을 빼고 이모지로만 된 글이면 그 수, 아니면 0. 여러 글자를 이은 것(가족·국기·피부색)은 하나로 센다. */
internal fun emojiCount(text: String): Int {
    val codes = ArrayList<Int>()
    var i = 0
    while (i < text.length) {
        val c = text[i++]
        if (c.isWhitespace()) continue
        codes += if (c.isHighSurrogate() && i < text.length && text[i].isLowSurrogate()) 0x10000 + ((c.code - 0xD800) shl 10) + (text[i++].code - 0xDC00) else c.code
    }
    var at = 0
    /** 이모지 하나를 지나간다. 이모지가 아니면 false. */
    tailrec fun one(): Boolean {
        val code = codes.getOrNull(at) ?: return false
        val next = codes.getOrNull(at + 1)
        when {
            code in FLAG_LETTERS -> { if (next == null || next !in FLAG_LETTERS) return false; at += 2; return true }
            code < 0x80 -> { if (code.toChar() !in "0123456789#*") return false; at += if (next == VARIATION) 2 else 1; return (codes.getOrNull(at) == KEYCAP).also { at++ } }
            code in PICTURES || code.toChar() in SHOWN_AS_EMOJI && code < 0x10000 -> at++
            (next == VARIATION || next in SKIN) && isSymbol(code) -> at++
            else -> return false
        }
        while (codes.getOrNull(at).let { it == VARIATION || it in SKIN || it in TAGS }) at++
        if (codes.getOrNull(at) != JOINER) return true
        at++
        return one()
    }
    var count = 0
    while (at < codes.size) { if (!one()) return 0; count++ }
    return count
}
/** 뒤에 표시나 피부색이 붙으면 그림이 되는 기호. 한글 같은 글자와 안 보이는 글자는 아니다. */
private fun isSymbol(code: Int) = code == 0xA9 || code == 0xAE || code == 0x203C || code == 0x2049 || code in 0x2100..0x27BF || code in 0x2900..0x2BFF || code == 0x3030 || code == 0x303D || code == 0x3297 || code == 0x3299
private const val VARIATION = 0xFE0F
private const val JOINER = 0x200D
private const val KEYCAP = 0x20E3
private val FLAG_LETTERS = 0x1F1E6..0x1F1FF
private val SKIN = 0x1F3FB..0x1F3FF
private val TAGS = 0xE0020..0xE007F
private val PICTURES = 0x1F000..0x1FAFF
/** 뒤에 표시가 없어도 그림으로 보이는 옛 기호. ❤는 표시를 빼고 보내는 자판이 있어 넣는다. */
private const val SHOWN_AS_EMOJI = "❤⌚⌛⏩⏪⏫⏬⏰⏳◽◾☔☕♈♉♊♋♌♍♎♏♐♑♒♓♿⚓⚡⚪⚫⚽⚾⛄⛅⛎⛔⛪⛲⛳⛵⛺⛽✅✊✋✨❌❎❓❔❕❗➕➖➗➰➿⬛⬜⭐⭕"

/** 받은 반응을 보일지. 이 앱의 목록에 없는 이모지도 보인다: 다음 판이 반응을 늘려도 이 판에서 보이게. */
internal fun isReaction(text: String) = text.length <= 32 && text.none { it.isWhitespace() } && emojiCount(text) == 1

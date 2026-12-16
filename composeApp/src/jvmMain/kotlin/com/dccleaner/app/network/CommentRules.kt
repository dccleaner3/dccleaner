package com.dccleaner.app.network

/**
 * 댓글 자동 정리의 차단 규칙. 키워드 목록 한 벌에 줄 머리로 섞어 넣어(서비스·PC까지 그대로 넘어가게) 여기서 나눈다.
 * - "정규식:…" 패턴, "유저:식별코드" 또는 "유저:닉(IP 앞자리)" 사람, "IP:앞자리" 유동 IP, "닉:닉네임" 닉네임,
 *   "디시콘:주소" 디시콘(팩 차단은 팩 안 콘마다 한 줄), 그 밖은 낱말. 디시 차단 설정(단어·식별코드·아이피·닉네임)과 같은 갈래.
 */
const val COMMENT_CLEANER_USER_PREFIX = "유저:"
const val COMMENT_CLEANER_IP_PREFIX = "IP:"
const val COMMENT_CLEANER_NICK_PREFIX = "닉:"
const val COMMENT_CLEANER_DCCON_PREFIX = "디시콘:"
/** 단어 칸에 적은 줄이 사람·디시콘 머리(`닉:` 등)로 시작해도 낱말로 쓰이게 감싸는 머리. 단어 칸만 `정규식:`을 따로 읽는다. */
const val COMMENT_CLEANER_WORD_PREFIX = "단어:"

private val RULE_PREFIXES = listOf(COMMENT_CLEANER_USER_PREFIX, COMMENT_CLEANER_IP_PREFIX, COMMENT_CLEANER_NICK_PREFIX,
    COMMENT_CLEANER_DCCON_PREFIX, COMMENT_CLEANER_WORD_PREFIX)

/** 단어 칸 한 줄 → 규칙. `정규식:` 줄과 그냥 낱말은 그대로, 다른 규칙 머리로 시작하는 줄은 낱말로 감싼다. */
fun keywordRule(line: String): String = if (RULE_PREFIXES.any(line::startsWith)) COMMENT_CLEANER_WORD_PREFIX + line else line

/** 댓글에 달린 디시콘. [path]는 그림 주소(`dccon.php?no=…`)의 값으로, 팩 목록의 콘 주소와 같아 콘마다 고정이다. */
data class DcconRef(val path: String, val alt: String = "")

private val GALLOG_ID = Regex("""(?i)(?:https?://)?(?:gallog\.dcinside\.com|m\.dcinside\.com/gallog)/([A-Za-z0-9_]+)""")
private val ANON_USER = Regex("""^(.+?)\s*\(\s*(\d{1,3}\.\d{1,3})\s*\)$""")
private val USER_ID = Regex("""^[A-Za-z0-9_]{2,}$""")
private val IP = Regex("""^(\d{1,3})\.(\d{1,3})(?:\.\d{1,3}){0,2}$""")

/** 식별코드 칸 한 줄 → "유저:소문자 식별코드". 갤로그 주소도 받는다. 알아볼 수 없으면 null. */
fun blockedIdRule(line: String): String? {
    val text = line.trim()
    val id = GALLOG_ID.find(text)?.groupValues?.get(1) ?: text.takeIf { USER_ID.matches(it) } ?: return null
    return COMMENT_CLEANER_USER_PREFIX + id.lowercase()
}

/**
 * IP 칸 한 줄 → "IP:118.235"(닉 상관없이 그 대역 유동), "닉(118.235)"이면 "유저:닉(118.235)"(닉·IP 둘 다 맞아야).
 * 댓글엔 앞 두 자리만 보여서 전체 IP를 넣어도 앞 두 자리만 쓴다. 알아볼 수 없으면 null.
 */
fun blockedIpRule(line: String): String? {
    val text = line.trim()
    ANON_USER.matchEntire(text)?.let { m ->
        val ip = ipPrefix(m.groupValues[2]) ?: return null
        return COMMENT_CLEANER_USER_PREFIX + "${m.groupValues[1].trim()}($ip)"
    }
    return ipPrefix(text)?.let { COMMENT_CLEANER_IP_PREFIX + it }
}

private fun ipPrefix(text: String): String? = IP.matchEntire(text)?.let { m ->
    val (a, b) = m.destructured
    if (a.toInt() > 255 || b.toInt() > 255) null else "$a.$b"
}

/** 닉네임 칸 한 줄 → "닉:닉네임". 고닉·유동 모두 닉이 같으면 지운다. */
fun blockedNickRule(line: String): String? = line.trim().takeIf { it.isNotEmpty() }?.let { COMMENT_CLEANER_NICK_PREFIX + it }

class CommentRules(rules: List<String>) {
    private val keywords: List<String>
    private val patterns = commentCleanerPatterns(rules)
    private val userIds = HashSet<String>()
    private val anonUsers = HashSet<String>()
    private val ips = HashSet<String>()
    private val nicks = HashSet<String>()
    private val dccons = HashSet<String>()

    init {
        val words = ArrayList<String>()
        rules.forEach { rule ->
            when {
                rule.startsWith(COMMENT_CLEANER_REGEX_PREFIX) -> Unit
                rule.startsWith(COMMENT_CLEANER_WORD_PREFIX) -> words += rule.removePrefix(COMMENT_CLEANER_WORD_PREFIX)
                rule.startsWith(COMMENT_CLEANER_USER_PREFIX) -> rule.removePrefix(COMMENT_CLEANER_USER_PREFIX).trim().let {
                    if ('(' in it) anonUsers += it else if (it.isNotEmpty()) userIds += it.lowercase()
                }
                rule.startsWith(COMMENT_CLEANER_IP_PREFIX) -> rule.removePrefix(COMMENT_CLEANER_IP_PREFIX).trim().let {
                    if (it.isNotEmpty()) ips += it
                }
                rule.startsWith(COMMENT_CLEANER_NICK_PREFIX) -> rule.removePrefix(COMMENT_CLEANER_NICK_PREFIX).trim().let {
                    if (it.isNotEmpty()) nicks += it.lowercase()
                }
                rule.startsWith(COMMENT_CLEANER_DCCON_PREFIX) -> rule.removePrefix(COMMENT_CLEANER_DCCON_PREFIX).trim().let {
                    if (it.isNotEmpty()) dccons += it
                }
                else -> words += rule
            }
        }
        keywords = words
    }

    /**
     * 차단할 댓글인지. 식별코드는 식별코드로, "닉(IP)"는 유동의 닉·IP 앞자리 둘 다, IP는 그 대역 유동이면 닉 상관없이,
     * 닉네임은 고닉·유동 상관없이 닉이 같으면(대소문자 무시).
     */
    fun matches(comment: MonitoredPostComment): Boolean =
        commentContainsBlockedKeyword(comment.content, keywords, patterns) ||
            comment.userId.isNotEmpty() && comment.userId.lowercase() in userIds ||
            comment.userId.isEmpty() && comment.ip.isNotEmpty() && "${comment.nick.trim()}(${comment.ip})" in anonUsers ||
            comment.userId.isEmpty() && comment.ip.isNotEmpty() && comment.ip in ips ||
            comment.nick.isNotBlank() && comment.nick.trim().lowercase() in nicks ||
            comment.dccons.any { it.path in dccons }
}

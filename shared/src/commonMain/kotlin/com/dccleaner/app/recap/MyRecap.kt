package com.dccleaner.app.recap

import com.dccleaner.app.network.gallogPostGalleryId
import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.ranking.RankingKeywords
import com.dccleaner.app.ranking.decimal
import com.dccleaner.app.text.fixed
import com.dccleaner.app.text.grouped
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 갤로그 목록 한 줄(글이나 댓글). 글 상세는 열지 않아 목록에 보이는 것만 담는다. [text]는 글 제목이나 댓글 본문.
 * [kind]·[galleryId]·[postNo]는 줄의 글 주소에서 꺼낸 것(댓글이면 댓글이 달린 글). 주소를 못 읽으면 null.
 */
data class RecapEntry(
    val date: LocalDate,
    val gallery: String,
    val text: String = "",
    val dccon: Boolean = false,
    val kind: GalleryKind? = null,
    val galleryId: String? = null,
    val postNo: Long? = null,
    /** 디시콘 댓글의 그림 주소(src 전체). 같은 디시콘이면 글자 그대로 같다. */
    val dcconUrl: String? = null,
    /** 글이면 목록에 보이는 댓글 수(남이 단 것과 내가 단 것 모두). 댓글은 0. */
    val replies: Int = 0
) {
    /** 갤러리를 가르는 열쇠. 이름이 같아도 다른 갤이면 다르다(주소를 모르면 이름). */
    val galleryKey: String get() = galleryId?.let { "${kind ?: GalleryKind.MAJOR}:$it" } ?: "name:$gallery"
}

/**
 * 리캡이 세는 줄 글자. 디시콘 댓글 줄은 글자를 세지 않는다(2.11.0과 같음): 디시는 디시콘과 글자를 한 댓글로 보내지 못하는데,
 * 로그인한 본인 갤로그는 디시콘 이름("ㅁㄴㅇㄹ")을 `p.txt`에 글자로 넣어 와 친 적 없는 말이 자주 쓴 말에 들어갔다(사용자 2026-12-10 폰).
 * 자주 쓴 말·같은 말 반복·ㅋ·ㅠ·? 개수가 모두 이 글자를 쓴다.
 */
fun recapRowText(text: String, dccon: Boolean): String = if (dccon) "" else text

/** 갤로그 줄 주소(…/board/view?id=x&no=1, 마이너 /mgallery/, 미니 /mini/)에서 종류·갤 id·글 번호를 꺼낸다. */
fun parseRecapPostUrl(url: String?): Triple<GalleryKind, String, Long>? {
    if (url.isNullOrBlank()) return null
    val id = gallogPostGalleryId(url) ?: return null
    val no = Regex("(?:[?&]|&amp;)no=(\\d+)").find(url)?.groupValues?.get(1)?.toLongOrNull() ?: return null
    val kind = when {
        "/mini/" in url -> GalleryKind.MINI
        "/mgallery/" in url -> GalleryKind.MINOR
        else -> GalleryKind.MAJOR
    }
    return Triple(kind, id, no)
}

data class GalleryCount(val name: String, val count: Int, val key: String = "name:$name", val kind: GalleryKind? = null)

/** 올해 첫 글·첫 댓글. [text]는 화면에만(이미지에 넣지 않는다). */
/** [dcconUrl]은 디시콘 댓글이면 그 그림 주소([text]는 비어 있다). */
data class RecapMoment(val date: LocalDate, val gallery: String, val text: String, val dcconUrl: String? = null)

/** 올해의 글: 댓글이 가장 많이 달린 내 글. */
data class RecapTopPost(val date: LocalDate, val gallery: String, val title: String, val replies: Int)

/** 말버릇: 글 제목·댓글에 친 ㅠ·?·! 개수. */
data class RecapMarks(val cries: Int = 0, val questions: Int = 0, val exclaims: Int = 0)

/** 한 줄 유형. 위에서부터 먼저 맞는 하나를 고른다([recapType]). 이름은 디시에서 널리 쓰는 말로, 당사자가 봐도 기분 나쁘지 않게(12-08 토너먼트). */
enum class RecapType(val title: String) {
    QUIET("눈팅 고수"),
    DCCON("디시콘 장인"),
    /** 제목은 갤 이름이 들어가 [recapTypeTitle]로 만든다. */
    LOYAL("고인물"),
    REGULAR("개근러"),
    NOMAD("갤러리 유목민"),
    COMMENTER("댓글 장인"),
    WRITER("리젠 담당"),
    BALANCED("만능 디시인")
}

data class MyRecap(
    val from: LocalDate,
    val to: LocalDate,
    val posts: Int,
    val comments: Int,
    /** 글·댓글을 합쳐 많이 간 갤러리 5개(같으면 이름순). 같은 이름 다른 갤은 따로 센다. */
    val topGalleries: List<GalleryCount>,
    val galleryCount: Int,
    /** 글·댓글을 [ACTIVE_GALLERY_MIN]개 이상 남긴 갤러리 수(갤러리 유목민에 쓴다, 한두 번 들른 갤은 뺀다). */
    val activeGalleryCount: Int,
    /** 1월~12월 글·댓글 수. */
    val monthly: List<Int>,
    /** 가장 바빴던 달(1~12). 같으면 앞 달. 활동이 없으면 null. */
    val busiestMonth: Int?,
    val activeDays: Int,
    val longestStreak: Int,
    /** 글 1개당 댓글 수. 글이 없으면 null. */
    val commentsPerPost: Double?,
    /** 댓글 중 디시콘 댓글 비율(0~100, 반올림). 댓글이 없으면 null. */
    val dcconPercent: Int?,
    /** 자주 쓴 말과 쓴 횟수(두 번 넘게 쓴 것만, 많은 순 5개). */
    val words: List<Pair<String, Int>>,
    val type: RecapType,
    val firstPost: RecapMoment? = null,
    val firstComment: RecapMoment? = null,
    /** 가장 많이 쓴 날(같으면 앞 날)과 그날 개수. */
    val busiestDay: LocalDate? = null,
    val busiestDayCount: Int = 0,
    /** 정식·마이너·미니 비율(0~100, 있는 것만, 이 순서). */
    val kindShares: List<Pair<GalleryKind, Int>> = emptyList(),
    /** 한 글에 단 가장 많은 댓글 수. */
    val mostCommentsOnOnePost: Int = 0,
    /** 내 글(올해 쓴 것)에 단 댓글 비율. 주소를 아는 댓글이 없으면 null. */
    val ownPostCommentPercent: Int? = null,
    /** 글 제목·댓글에 친 "ㅋ" 글자 수. */
    val laughs: Int = 0,
    /** 1위 갤러리 올해 글 중 내 글 비율(약, %). 그 갤에서 6개월 넘게 글을 쓴 경우만. */
    val topGalleryShare: Double? = null,
    /** 요일별 글·댓글 수(월요일부터 일요일까지 7칸). */
    val weekdays: List<Int> = List(7) { 0 },
    /** 갤로그 목록을 다 읽어 만든 것이면 true. 달력만으로 만든 빠른 리캡은 false(갤러리·말·디시콘이 없다). */
    val detailed: Boolean = true,
    /** 많이 쓴 디시콘 그림 주소와 쓴 횟수(많은 순 3개, 두 번 넘게 쓴 것만). */
    val topDccons: List<Pair<String, Int>> = emptyList(),
    /** 내 갤로그에 받은 방명록 수(달력, 비밀 방명록 포함). 달력을 못 받았으면 null. */
    val guestbook: Int? = null,
    /** 글·댓글이 없던 가장 긴 기간(첫날, 끝날). 첫 활동 전과 기간 밖(오늘 뒤)은 세지 않는다. 쉰 날이 없으면 null. */
    val longestBreak: Pair<LocalDate, LocalDate>? = null,
    /** 댓글이 가장 많이 달린 내 글(댓글 1개 이상). */
    val topPost: RecapTopPost? = null,
    /** 내 글에 달린 댓글 합(목록의 댓글 수 칸). */
    val receivedReplies: Int = 0,
    /** 똑같이 가장 많이 단 댓글과 횟수([repeatedComment] 기준). */
    val repeatedComment: Pair<String, Int>? = null,
    val marks: RecapMarks = RecapMarks(),
    /** 가장 많이 쓴 날 그날 가장 많이 쓴 갤러리와 그 갤 개수(목록을 읽었을 때만). */
    val busiestDayGallery: GalleryCount? = null,
    /** 날짜별 글·댓글 수(쓴 날만, 기간 안). 잔디 카드가 쓴다. */
    val daily: Map<LocalDate, Int> = emptyMap(),
    /** 로그인 없이 넣은 갤로그로 만든 리캡이면 그 갤로그 닉네임(제목을 "나" 대신 이 이름으로). 로그인 리캡은 null. */
    val owner: String? = null,
    /** 합친 계정 수([mergeRecaps]). 혼자면 1. */
    val accounts: Int = 1
) {
    /** 가장 오래 쉰 날 수. */
    val longestBreakDays: Int get() = longestBreak?.let { (a, b) -> a.daysUntil(b) + 1 } ?: 0
    val total: Int get() = posts + comments
    val busiestMonthCount: Int get() = busiestMonth?.let { monthly[it - 1] } ?: 0
    /** 1위 갤러리가 차지한 비율(0~100). */
    val topShare: Int get() = topGalleries.firstOrNull()?.let { (it.count * 100.0 / total).roundToInt() } ?: 0
    /** 글댓비 "1 : N"(갤창랭킹과 같은 모양). 글이 없으면 null. */
    val ratioText: String? get() = commentsPerPost?.let { "1 : ${decimal(it)}" }
    /** 가장 많이 쓴 요일(1=월 … 7=일, ISO 요일 번호). 같으면 앞 요일, 활동이 없으면 null. */
    val busiestWeekday: Int? get() = weekdays.indices.maxByOrNull { weekdays[it] }?.takeIf { weekdays[it] > 0 }?.plus(1)
}

private fun md(date: LocalDate) = "${date.month.number}월 ${date.day}일"

/** "가장 많이 쓴 날 3월 14일 · 100개 · 롤갤에 87개"(목록을 읽었으면 그날 가장 많이 쓴 갤, 그날 전부 그 갤이면 "롤갤에 100개"). */
fun recapBusiestDayLine(r: MyRecap, withGallery: Boolean = true): String? {
    val day = r.busiestDay ?: return null
    val g = r.busiestDayGallery?.takeIf { withGallery } ?: return "가장 많이 쓴 날 ${md(day)} · ${n(r.busiestDayCount)}개"
    val at = "${galleryShortName(g.name)}에 ${n(g.count)}개"
    return if (g.count == r.busiestDayCount) "가장 많이 쓴 날 ${md(day)} · $at" else "가장 많이 쓴 날 ${md(day)} · ${n(r.busiestDayCount)}개 · $at"
}

/** 가장 오래 쉰 기간 "45일 · 3월 2일~4월 15일". 하루뿐이거나 없으면 null(쉰 게 아니라 하루 거른 것). */
fun recapBreakText(r: MyRecap): String? {
    val (a, b) = r.longestBreak?.takeIf { r.longestBreakDays >= 2 } ?: return null
    return "${n(r.longestBreakDays)}일 · ${md(a)}~${md(b)}"
}

/**
 * "올해의 숫자들" 표의 줄(이름, 값). 값이 없는 줄은 빼고, 이름 글자 폭이 좁은 순(같으면 이 순서). 댓글 습관 카드를 바꾼 것이라 다 읽은 뒤에만(빠른 리캡은 빈 목록:
 * 목록 숫자 0을 보이지 않게, 글댓비는 요약 이미지에 있다). 받은 방명록은 총량, 가장 오래 쉰 기간은 잔디 카드에 있다.
 */
fun recapNumberRows(r: MyRecap): List<Pair<String, String>> = if (!r.detailed) emptyList() else listOfNotNull(
    r.ratioText?.let { "글댓비" to it },
    r.mostCommentsOnOnePost.takeIf { it >= 2 }?.let { "한 글에 가장 많이 단 댓글" to "${n(it)}개" },
    r.ownPostCommentPercent?.takeIf { r.posts > 0 }?.let { "${recapMyPost(r)}에 단 댓글" to "$it%" },
    recapMarksLine(r.marks)?.let { "말버릇" to it },
    r.receivedReplies.takeIf { r.posts > 0 && it > 0 }?.let { "${recapMyPost(r)}에 달린 댓글" to "${n(it)}개" }
).sortedBy { recapLabelWidth(it.first) }

/** 글자 폭: 한글 2, 영문·숫자·기호 1(표 이름을 좁은 순으로 세운다, 사용자 2026-12-10). */
fun recapLabelWidth(text: String): Int = text.sumOf { if (it in '\uAC00'..'\uD7A3' || it in '\u3131'..'\u318E') 2 else 1 }

/** 말버릇 한 줄 "ㅠ 12번 · ? 40번 · ! 8번"(0인 것은 뺀다). 모두 0이면 null. */
fun recapMarksLine(m: RecapMarks): String? =
    listOf("ㅠ" to m.cries, "?" to m.questions, "!" to m.exclaims).filter { it.second > 0 }
        .takeIf { it.isNotEmpty() }?.joinToString(" · ") { (mark, count) -> "$mark ${n(count)}번" }

/** "받은 방명록 N개". 모르거나 0이면 null(줄을 숨긴다). */
fun recapGuestbookLine(r: MyRecap): String? = r.guestbook?.takeIf { it > 0 }?.let { "받은 방명록 ${n(it)}개" }

/** 요일 이름("월요일"). [day]는 1=월 … 7=일. */
fun weekdayName(day: Int) = "${"월화수목금토일"[day - 1]}요일"

/** [days]의 요일별 합(월~일 7칸). */
fun weekdayCounts(days: Map<LocalDate, Int>): List<Int> {
    val out = IntArray(7)
    days.forEach { (day, count) -> out[day.dayOfWeek.isoDayNumber - 1] += count }
    return out.toList()
}

private const val TOP_GALLERIES = 5
private const val TOP_WORDS = 5
/** 갤러리 유목민은 이만큼(글·댓글 합) 남긴 갤러리만 센다. */
const val ACTIVE_GALLERY_MIN = 3
/** 갤 지분은 그 갤에서 첫 글과 마지막 글이 이만큼 떨어져 있어야 낸다(사용자 2026-12-08 "6개월 넘게"). */
private const val SHARE_MIN_DAYS = 183

/**
 * [from]~[to] 안의 글·댓글로 리캡을 낸다. 범위 밖 줄은 버린다(목록을 쪽 단위로 읽어 앞뒤가 섞여 온다).
 * 목록은 갤로그 순서(최신 먼저)로 받는다고 보고, 같은 날의 "첫" 줄은 목록에서 가장 뒤의 것으로 고른다.
 */
fun buildMyRecap(posts: List<RecapEntry>, comments: List<RecapEntry>, from: LocalDate, to: LocalDate): MyRecap {
    val inRange = { e: RecapEntry -> e.date >= from && e.date <= to }
    val p = posts.filter(inRange)
    val c = comments.filter(inRange)
    val all = p + c
    val byKey = all.groupBy { it.galleryKey }
    val counts = byKey.map { (key, rows) ->
        val name = rows.groupingBy { it.gallery }.eachCount().entries.maxWith(compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key }).key
        GalleryCount(name, rows.size, key, rows.first().kind)
    }
    val top = counts.sortedWith(compareByDescending<GalleryCount> { it.count }.thenBy { it.name }.thenBy { it.key }).take(TOP_GALLERIES)
        .let(::labelSameNames)
    val monthly = List(12) { m -> all.count { it.date.month.number == m + 1 } }
    val busiest = monthly.indices.maxByOrNull { monthly[it] }?.takeIf { monthly[it] > 0 }?.plus(1)
    val days = all.map { it.date }.distinct().sorted()
    val perDay = all.groupingBy { it.date }.eachCount()
    val busiestDay = perDay.entries.maxWithOrNull(compareBy<Map.Entry<LocalDate, Int>> { it.value }.thenByDescending { it.key })
    val words = recapTopWords(p.asSequence().map { it.text } + c.asSequence().map { it.text })
    val kinds = all.mapNotNull { it.kind }
    val myPosts = p.mapNotNull { e -> e.postNo?.let { e.galleryKey to it } }.toSet()
    val commentTargets = c.mapNotNull { e -> e.postNo?.let { e.galleryKey to it } }
    val perTarget = commentTargets.groupingBy { it }.eachCount()
    val recap = MyRecap(
        from = from, to = to, posts = p.size, comments = c.size, topGalleries = top, galleryCount = byKey.size,
        activeGalleryCount = byKey.values.count { it.size >= ACTIVE_GALLERY_MIN },
        monthly = monthly, busiestMonth = busiest, activeDays = days.size, longestStreak = longestStreak(days),
        commentsPerPost = if (p.isEmpty()) null else c.size.toDouble() / p.size,
        dcconPercent = if (c.isEmpty()) null else (c.count { it.dccon } * 100.0 / c.size).roundToInt(),
        words = words, type = RecapType.BALANCED,
        firstPost = firstOf(p, top), firstComment = firstOf(c, top),
        busiestDay = busiestDay?.key, busiestDayCount = busiestDay?.value ?: 0,
        kindShares = GalleryKind.entries.mapNotNull { k -> kinds.count { it == k }.takeIf { it > 0 }?.let { k to (it * 100.0 / kinds.size).roundToInt() } },
        mostCommentsOnOnePost = perTarget.values.maxOrNull() ?: 0,
        ownPostCommentPercent = if (commentTargets.isEmpty()) null else (commentTargets.count { it in myPosts } * 100.0 / commentTargets.size).roundToInt(),
        laughs = all.sumOf { e -> e.text.count { it == 'ㅋ' } },
        topGalleryShare = top.firstOrNull()?.let { g -> galleryShare(p.filter { it.galleryKey == g.key }) },
        weekdays = weekdayCounts(perDay),
        topDccons = topDccons(c),
        longestBreak = longestBreak(days, from, to),
        topPost = topPost(p, top),
        receivedReplies = p.sumOf { it.replies },
        repeatedComment = repeatedComment(c),
        marks = recapMarks(all.asSequence().map { it.text }),
        busiestDayGallery = busiestDay?.key?.let { day -> topGalleryOf(all.filter { it.date == day }, top) },
        daily = perDay
    )
    return recap.copy(type = recapType(recap))
}

/**
 * 자주 쓴 말: 글 제목·댓글에서 두 번 넘게 나온 말, 많은 순 [TOP_WORDS]개(같으면 가나다순). 한 줄 안에서 겹친 말은 한 번만 센다.
 * 단어 목록을 따로 만들지 않고 바로 센다. 디시콘 댓글도 함께 쓴 글자가 있으면 센다(갤로그 줄 글자에 디시콘 이름은 들지 않는다).
 */
fun recapTopWords(texts: Sequence<String>): List<Pair<String, Int>> {
    val counts = HashMap<String, Int>()
    for (text in texts) for (word in RankingKeywords.words(cleanRecapText(text))) {
        if (word !in RECAP_STOP_WORDS) counts[word] = (counts[word] ?: 0) + 1
    }
    return counts.entries.filter { it.value >= 2 }
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .take(TOP_WORDS).map { it.key to it.value }
}

// 주소는 통째로(https://… 와 www.… 그리고 dcinside.com/… 같은 영문 점 이름).
private val RECAP_URL = Regex("""(?:https?://|www\.)\S+|[a-z0-9-]+(?:\.[a-z0-9-]+)+(?:/\S*)?""", RegexOption.IGNORE_CASE)
// 디시 앱 꼬리말: "- dc App", "- dc official App", 띄어쓰기 없이 "-dcapp"도.
private val RECAP_APP_TAIL = Regex("""-\s*dc\s*(?:official\s*)?app\b""", RegexOption.IGNORE_CASE)
/**
 * 디시가 갤로그 줄에 대신 넣는 화면 문구(내가 쓴 말이 아니다). 2026-12-10 갤로그 댓글 목록 샘플·디시 리캡 글 66개에서 본 것:
 * 익명 미니갤 안내, "본문 바로보기"(리캡 1위로 올라온 사람이 있었다). "원문·게시물 바로 보기"처럼 띄어 쓴 꼴도 함께 지운다.
 */
private val RECAP_SCREEN_TEXT = Regex("""익명 사용 미니갤에 남긴 글은 작성자만 볼 수 있습니다\.?|\[?\s*(?:본문|원문|게시물|게시글)\s*바로\s*보기\s*\]?""")

// 답글 앞 "@닉네임"(남의 닉이 내 자주 쓴 말로 오른다, 디시 리캡 글 2026-12-11).
private val RECAP_MENTION = Regex("""@\S+""")

/** 자주 쓴 말을 세기 전에 주소·앱 꼬리말·디시 화면 문구·@닉네임을 지운다. 주소를 먼저 지워 메일 주소의 "@" 뒤는 남지 않는다. */
fun cleanRecapText(text: String): String =
    text.replace(RECAP_SCREEN_TEXT, " ").replace(RECAP_URL, " ").replace(RECAP_APP_TAIL, " ").replace(RECAP_MENTION, " ")

/** 자주 쓴 말에서 뺄 흔한 말(대명사·부사·맞장구). 갤 이야기가 아니라 누구나 쓰는 말이라 1위에 오르면 재미없다. */
private val RECAP_STOP_WORDS = setOf(
    "나도", "너도", "저도", "나는", "너는", "저는", "제가", "니들", "너희", "얘네", "걔네", "그래도", "그리고", "그런데", "하지만",
    "그러면", "그러니까", "그니까", "그래", "그치", "맞아", "맞음", "역시", "약간", "완전", "정말", "진심", "솔직히", "많이",
    "조금", "다시", "계속", "일단", "아직", "벌써", "요즘", "맨날", "항상", "가끔", "제발", "같이", "이런", "저런", "그런",
    "이렇게", "그렇게", "저렇게", "어디", "언제", "누가", "뭔가", "이건가", "있고", "없고", "있다", "없다", "한다", "했다",
    "app", "dc", "https", "http", "www", "com", "jpg", "png", "gif"
)

/** 가장 많이 쓴 디시콘(그림 주소 전체로 센다). 두 번 넘게 쓴 것만, 많은 순 [limit]개(같으면 주소순). */
fun topDccons(comments: List<RecapEntry>, limit: Int = 3): List<Pair<String, Int>> =
    comments.mapNotNull { it.dcconUrl }.groupingBy { it }.eachCount().entries.filter { it.value >= 2 }
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .take(limit).map { it.key to it.value }

/** 그림을 받아 같은 그림끼리 합쳐 볼 디시콘 후보 수(같은 그림이 다른 주소로 와 1위·3위가 겹친 일, 2026-12 projectmx). */
const val DCCON_CANDIDATES = 8

/**
 * [candidates](주소, 횟수, 많은 순)에서 받은 그림 바이트가 똑같은 것끼리 횟수를 합쳐 다시 많은 순 [limit]개.
 * 합친 줄의 주소는 그중 앞(횟수가 많은) 것. 그림을 못 받은 주소는 합치지 못해 제 횟수 그대로 순위에 남는다.
 * 같은 횟수면 [candidates] 순서.
 */
fun mergeSameDccons(candidates: List<Pair<String, Int>>, images: Map<String, ByteArray>, limit: Int = 3): List<Pair<String, Int>> {
    val merged = mutableListOf<Pair<String, Int>>()
    for ((url, count) in candidates) {
        val bytes = images[url]
        val same = if (bytes == null) -1 else merged.indexOfFirst { (u, _) -> images[u]?.contentEquals(bytes) == true }
        if (same < 0) merged += url to count else merged[same] = merged[same].let { it.first to it.second + count }
    }
    return merged.sortedByDescending { it.second }.take(limit)
}

/**
 * 글·댓글이 없던 가장 긴 기간(첫날, 끝날). [active]는 활동한 날. [from]~[to] 밖은 보지 않는다. 첫 활동 전은 쉰 게 아니라
 * 아직 시작하지 않은 것이라 세지 않고, 마지막 활동 뒤 오늘까지는 쉰 기간이다. 같은 길이면 앞의 것. 활동이 없거나 쉰 날이 없으면 null.
 */
fun longestBreak(active: Collection<LocalDate>, from: LocalDate, to: LocalDate): Pair<LocalDate, LocalDate>? {
    val days = active.filter { it >= from && it <= to }.distinct().sorted()
    if (days.isEmpty()) return null
    var best: Pair<LocalDate, LocalDate>? = null
    var prev = days.first()
    for (day in days.drop(1) + to.plus(1, DateTimeUnit.DAY)) {
        val start = prev.plus(1, DateTimeUnit.DAY)
        val end = day.minus(1, DateTimeUnit.DAY)
        if (end >= start && (best == null || start.daysUntil(end) > best.first.daysUntil(best.second))) best = start to end
        prev = day
    }
    return best
}

/** 순위 표와 같은 이름([top]에 있으면 그 이름, 같은 이름 다른 갤 구분 포함). */
private fun displayName(key: String, rows: List<RecapEntry>, top: List<GalleryCount>): String =
    top.firstOrNull { it.key == key }?.name
        ?: rows.groupingBy { it.gallery }.eachCount().entries.maxWith(compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key }).key

/** [rows]에서 가장 많이 쓴 갤러리(같으면 이름순). 비면 null. */
private fun topGalleryOf(rows: List<RecapEntry>, top: List<GalleryCount>): GalleryCount? =
    rows.groupBy { it.galleryKey }.map { (key, group) -> GalleryCount(displayName(key, group, top), group.size, key) }
        .sortedWith(compareByDescending<GalleryCount> { it.count }.thenBy { it.name }.thenBy { it.key }).firstOrNull()

/** 댓글이 가장 많이 달린 내 글(같으면 앞서 쓴 글). 댓글이 달린 글이 없으면 null. */
fun topPost(posts: List<RecapEntry>, top: List<GalleryCount>): RecapTopPost? =
    posts.filter { it.replies > 0 }.withIndex()
        .maxWithOrNull(compareBy<IndexedValue<RecapEntry>> { it.value.replies }.thenByDescending { it.value.date }.thenBy { it.index })?.value
        ?.let { RecapTopPost(it.date, top.firstOrNull { g -> g.key == it.galleryKey }?.name ?: it.gallery, it.text.trim(), it.replies) }

/**
 * 같은 말 반복으로 칠 최소 횟수. 웃음·울음·문장부호(ㅋ·ㅎ·ㅠ·ㅜ·?·!·. 등)로만 된 댓글은 빼고, 뜻 있는 말은 짧아도 센다
 * (사용자 2026-12-10 ③: "ㅇㅇ"·"굿굿"·"ㄹㅇㅋㅋ"는 세고 "ㅋㅋㅋㅋ"·"ㅠㅠ"·"??"는 뺀다).
 */
const val REPEAT_MIN_TIMES = 3
private val REPEAT_FILLER = Regex("""[\sㅋㅎㅠㅜ.,?!~^;:'"…·\-？！]""")

/** 같은 말 반복으로 셀 만한 댓글인지: 웃음·울음·문장부호를 빼고 한 글자라도 남는다. */
fun repeatCounts(text: String): Boolean = text.replace(REPEAT_FILLER, "").isNotEmpty()

/**
 * 똑같이 가장 많이 단 댓글(앞뒤·겹친 띄어쓰기 무시, 디시 화면 문구·주소는 뺀 글자)과 횟수. 디시콘만 단 댓글(글자 없음)은 빠진다.
 * [repeatCounts]를 넘는 말만, [REPEAT_MIN_TIMES]번 넘게 단 것만. 같으면 가나다순.
 */
fun repeatedComment(comments: List<RecapEntry>): Pair<String, Int>? =
    comments.asSequence().map { cleanRecapText(it.text).trim().replace(Regex("""\s+"""), " ") }
        .filter(::repeatCounts)
        .groupingBy { it }.eachCount().entries.filter { it.value >= REPEAT_MIN_TIMES }
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .firstOrNull()?.let { it.key to it.value }

/** ㅠ·?·! 개수(주소·디시 화면 문구는 빼고). */
fun recapMarks(texts: Sequence<String>): RecapMarks {
    var cries = 0; var questions = 0; var exclaims = 0
    for (text in texts) for (ch in cleanRecapText(text)) when (ch) {
        'ㅠ' -> cries++
        '?', '？' -> questions++
        '!', '！' -> exclaims++
    }
    return RecapMarks(cries, questions, exclaims)
}

/** 같은 이름의 다른 갤이 함께 오르면 정식이 아닌 쪽에 종류를 붙인다("주식 (마이너)"). */
internal fun labelSameNames(list: List<GalleryCount>): List<GalleryCount> {
    val dup = list.groupingBy { it.name }.eachCount().filterValues { it > 1 }.keys
    return list.map { g ->
        if (g.name !in dup || g.kind == null || g.kind == GalleryKind.MAJOR) g
        else g.copy(name = "${g.name} (${kindLabel(g.kind)})")
    }
}

fun kindLabel(kind: GalleryKind) = when (kind) {
    GalleryKind.MAJOR -> "정식"
    GalleryKind.MINOR -> "마이너"
    GalleryKind.MINI -> "미니"
}

/** 가장 이른 날의 줄. 같은 날이면 목록에서 뒤에 있는 것(더 먼저 쓴 것). 갤 이름은 순위 표와 같은 이름으로. */
private fun firstOf(rows: List<RecapEntry>, top: List<GalleryCount>): RecapMoment? {
    val first = rows.withIndex().minWithOrNull(compareBy<IndexedValue<RecapEntry>> { it.value.date }.thenByDescending { it.index })?.value ?: return null
    return RecapMoment(first.date, top.firstOrNull { it.key == first.galleryKey }?.name ?: first.gallery, first.text, first.dcconUrl)
}

/**
 * 한 갤에서 올해 쓴 글 중 내 글의 비율(약, %). 글 번호는 갤마다 차례로 붙으니, 내 첫 글과 마지막 글 번호 사이의 글 수로 나눈다.
 * 지워진 글 번호도 분모에 들어가 실제보다 조금 작게 나온다("약"). 두 글이 [SHARE_MIN_DAYS]일 넘게 떨어져야 낸다.
 */
fun galleryShare(posts: List<RecapEntry>): Double? {
    val numbered = posts.filter { it.postNo != null }
    if (numbered.size < 2) return null
    val first = numbered.minOf { it.date }
    val last = numbered.maxOf { it.date }
    if (first.daysUntil(last) < SHARE_MIN_DAYS) return null
    val span = numbered.maxOf { it.postNo!! } - numbered.minOf { it.postNo!! } + 1
    return (numbered.size * 100.0 / span).coerceAtMost(100.0)
}

/** 갤 지분 글자. 너무 작으면(0.01% 미만) null로 숨긴다. */
fun formatShare(percent: Double): String? = when {
    percent >= 10 -> "${percent.roundToLong()}%"
    percent >= 1 -> "${fixed(percent, 1)}%"
    percent >= 0.01 -> "${fixed(percent, 2)}%"
    else -> null
}

/** "○○갤" 꼴 짧은 이름("싱글벙글" → "싱글벙글갤", "국내야구 갤러리" → "국내야구갤", 같은 이름 구분 "주식 (마이너)" → "주식 마이너갤"). */
fun galleryShortName(name: String): String {
    SAME_NAME_LABEL.matchEntire(name.trim())?.destructured?.let { (base, kind) ->
        val short = base.removeSuffix("갤러리").trim()
        // "만갤 (마이너)"처럼 이미 "갤"로 끝나면 "만갤 마이너갤"이 되지 않게 이름표를 괄호로 둔다.
        return if (short.endsWith("갤")) "$short ($kind)" else "$short ${kind}갤"
    }
    val base = name.trim().removeSuffix("갤러리").trim()
    return if (base.endsWith("갤")) base else "${base}갤"
}

internal val SAME_NAME_LABEL = Regex("""(.+?) \((정식|마이너|미니)\)""")

/**
 * 이미지에 넣을 자주 쓴 말. 갤 이름을 가리면 많이 간 갤러리 이름과 겹치는 말(이름에 들어 있거나 이름을 품은 말)도 뺀다
 * ("국내 주식"을 가려도 "주식"이 남으면 갤이 드러난다). 띄어쓰기·대소문자는 무시하고 견준다.
 */
fun recapWords(r: MyRecap, hideGalleries: Boolean): List<String> {
    if (!hideGalleries) return r.words.map { it.first }
    val names = r.topGalleries.map { it.name.lowercase().replace(" ", "") }
    return r.words.map { it.first }.filterNot { w -> val word = w.lowercase(); names.any { word in it || it in word } }
}

/** 가장 길게 이어서 활동한 날 수. */
fun longestStreak(days: Collection<LocalDate>): Int {
    var best = 0
    var run = 0
    var last: LocalDate? = null
    for (day in days.distinct().sorted()) {
        run = if (last != null && day == last.plus(1, DateTimeUnit.DAY)) run + 1 else 1
        best = maxOf(best, run)
        last = day
    }
    return best
}

/**
 * 유형 조건 숫자(사용자 2026-12-10 "알아서 최적 밸런스": 디시에 올라온 실제 리캡 이미지 24장 + 가짜 계정 분포로 맞춤,
 * 한 유형이 30%를 넘지 않게 [MyRecapTypeSpreadTest]가 지킨다).
 */
object TypeRule {
    /** 눈팅 고수: 한 해 글·댓글이 이만큼 안 됨. */
    const val QUIET_UNDER = 20
    /** 개근러는 기간이 이만큼은 돼야(1월 초처럼 짧으면 며칠만 써도 매일이라). */
    const val REGULAR_MIN_PERIOD = 30
    const val DCCON_COMMENTS = 100
    const val DCCON_PERCENT = 60
    const val LOYAL_TOTAL = 20
    const val LOYAL_SHARE = 90
    /** 갤러리 유목민: 1위 갤 몫이 이만큼 안 되고, [ACTIVE_GALLERY_MIN]개 이상 남긴 갤이 [NOMAD_GALLERIES]곳 이상. */
    const val NOMAD_SHARE_UNDER = 60
    const val NOMAD_GALLERIES = 5
    /** 리젠 담당: 글 이만큼 이상, 댓글이 글의 [WRITER_RATIO_MAX]배 이하. */
    const val WRITER_POSTS = 100
    const val WRITER_RATIO_MAX = 3.5
    /** 댓글 장인: 댓글이 글의 이만큼 배 이상. */
    const val COMMENTER_RATIO = 8
}

/** 리캡 기간 날 수(1월 1일~오늘, 1월 초엔 지난해 1년). */
fun recapPeriodDays(r: MyRecap): Int = r.from.daysUntil(r.to) + 1

/** 기간 중 쓴 날 비율(%). 100%는 정말 모든 날 썼을 때만 보이게 내림한다(348일 / 349일이 100%로 보이지 않게). */
fun recapActiveDaysPercent(r: MyRecap): Long = r.activeDays * 100L / recapPeriodDays(r).coerceAtLeast(1)

/**
 * 한 줄 유형. 드문 것부터 보고 처음 맞는 하나(실제 리캡 이미지에서 그 사람의 가장 두드러진 점이 뽑히게).
 * 개근러는 기간의 모든 날을 쓴 사람(오늘은 아직 안 썼어도 된다: 어제까지 하루도 안 빠짐). 빠른 리캡(달력)은 갤러리·디시콘을 몰라
 * 디시콘 장인·고인물·유목민이 나오지 않는다(다 읽으면 다시 고른다).
 */
fun recapType(r: MyRecap): RecapType {
    val period = recapPeriodDays(r)
    return when {
        r.total < TypeRule.QUIET_UNDER -> RecapType.QUIET
        period >= TypeRule.REGULAR_MIN_PERIOD && r.longestStreak >= period - 1 -> RecapType.REGULAR
        r.comments >= TypeRule.DCCON_COMMENTS && (r.dcconPercent ?: 0) >= TypeRule.DCCON_PERCENT -> RecapType.DCCON
        r.total >= TypeRule.LOYAL_TOTAL && r.topShare >= TypeRule.LOYAL_SHARE -> RecapType.LOYAL
        r.topGalleries.isNotEmpty() && r.topShare < TypeRule.NOMAD_SHARE_UNDER && r.activeGalleryCount >= TypeRule.NOMAD_GALLERIES -> RecapType.NOMAD
        r.posts >= TypeRule.WRITER_POSTS && r.comments <= r.posts * TypeRule.WRITER_RATIO_MAX -> RecapType.WRITER
        r.comments >= r.posts * TypeRule.COMMENTER_RATIO -> RecapType.COMMENTER
        else -> RecapType.BALANCED
    }
}

/** 유형 이름. 한 갤 유형은 갤 이름이 들어가고, 갤 이름을 가리면 "한 갤". */
/** 유형 위 머리말 "2026년의 나는"(1월에 보는 지난해 리캡은 그해). 이미지와 같은 말. */
@Suppress("UNUSED_PARAMETER")
fun recapTypeHead(r: MyRecap, hideGalleries: Boolean = false): String = "${r.from.year}년의 ${recapWho(r)}"

/** 유형 머리말의 사람: 로그인 리캡은 "나는", 로그인 없이 넣은 갤로그면 "○○님은"(사용자 2026-12-13). */
fun recapWho(r: MyRecap): String = r.owner?.let { "${it}님은" } ?: "나는"

/** 표 이름의 "내 글": 로그인 없이 넣은 갤로그면 "자기 글". */
private fun recapMyPost(r: MyRecap) = if (r.owner != null) "자기 글" else "내 글"

fun recapTypeTitle(r: MyRecap, hideGalleries: Boolean = false): String =
    if (r.type != RecapType.LOYAL) r.type.title
    else "${if (hideGalleries) "한 갤" else r.topGalleries.firstOrNull()?.name?.let(::galleryShortName) ?: "한 갤"} ${r.type.title}"

/** 유형 아래 한 줄: 왜 그 유형인지 숫자로. */
// 이유 줄에는 갤 이름이 들지 않아 가리기와 상관없다([hideGalleries]는 이미지 쪽 호출 모양을 맞추려고 받는다).
@Suppress("UNUSED_PARAMETER")
fun recapTypeReason(r: MyRecap, hideGalleries: Boolean = false): String = when (r.type) {
    // 글·댓글 0개는 화면이 따로라 여기 오지 않는다(1~19개).
    RecapType.QUIET -> "남은 글·댓글이 ${n(r.total)}개뿐이에요"
    RecapType.REGULAR -> "${n(recapPeriodDays(r))}일 중 ${n(r.activeDays)}일 글·댓글을 썼어요"
    RecapType.DCCON -> "댓글의 ${r.dcconPercent}%가 디시콘이에요"
    RecapType.LOYAL -> "활동의 ${r.topShare}%가 한 갤러리예요"
    RecapType.NOMAD -> "갤러리 ${n(r.activeGalleryCount)}곳에 나눠 썼어요 · 1위 갤도 ${r.topShare}%"
    RecapType.WRITER -> "글을 ${n(r.posts)}개 썼어요 · 글댓비 ${r.ratioText}"
    RecapType.COMMENTER -> if (r.posts == 0) "글 없이 댓글로만 ${n(r.comments)}개" else "댓글 ${n(r.comments)}개 · 글댓비 ${r.ratioText}"
    // 다른 칭호에 안 맞은 사람이 모두 받아, 실제로 고루 썼을 때(둘 다 있고 적은 쪽이 많은 쪽의 1/5 이상)만 말로. 아니면 숫자.
    RecapType.BALANCED -> if (r.posts > 0 && r.comments > 0 && minOf(r.posts, r.comments) * 5 >= maxOf(r.posts, r.comments)) "글과 댓글을 고루 썼어요"
        else "글 ${n(r.posts)}개 · 댓글 ${n(r.comments)}개"
}

private fun n(value: Int) = grouped(value.toLong())

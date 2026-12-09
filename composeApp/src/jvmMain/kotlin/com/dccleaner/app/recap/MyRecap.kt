package com.dccleaner.app.recap

import com.dccleaner.app.network.gallogPostGalleryId
import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.ranking.RankingKeywords
import com.dccleaner.app.ranking.decimal
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale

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
    val postNo: Long? = null
) {
    /** 갤러리를 가르는 열쇠. 이름이 같아도 다른 갤이면 다르다(주소를 모르면 이름). */
    val galleryKey: String get() = galleryId?.let { "${kind ?: GalleryKind.MAJOR}:$it" } ?: "name:$gallery"
}

/** 갤로그 줄 주소(…/board/view?id=x&no=1, 마이너 /mgallery/, 미니 /mini/)에서 종류·갤 id·글 번호를 꺼낸다. */
internal fun parseRecapPostUrl(url: String?): Triple<GalleryKind, String, Long>? {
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
data class RecapMoment(val date: LocalDate, val gallery: String, val text: String)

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
    /** 댓글을 단 글 수(주소를 아는 댓글만). */
    val commentedPosts: Int = 0,
    /** 한 글에 단 가장 많은 댓글 수. */
    val mostCommentsOnOnePost: Int = 0,
    /** 내 글(올해 쓴 것)에 단 댓글 비율. 주소를 아는 댓글이 없으면 null. */
    val ownPostCommentPercent: Int? = null,
    /** 글 제목·댓글에 친 "ㅋ" 글자 수. */
    val laughs: Int = 0,
    /** 1위 갤러리 올해 글 중 내 글 비율(약, %). 그 갤에서 6개월 넘게 글을 쓴 경우만. */
    val topGalleryShare: Double? = null
) {
    val total: Int get() = posts + comments
    val busiestMonthCount: Int get() = busiestMonth?.let { monthly[it - 1] } ?: 0
    /** 1위 갤러리가 차지한 비율(0~100). */
    val topShare: Int get() = topGalleries.firstOrNull()?.let { Math.round(it.count * 100.0 / total).toInt() } ?: 0
    /** 글댓비 "1 : N"(갤창랭킹과 같은 모양). 글이 없으면 null. */
    val ratioText: String? get() = commentsPerPost?.let { "1 : ${decimal(it)}" }
}

private const val TOP_GALLERIES = 5
private const val TOP_WORDS = 5
/** 갤러리 유목민은 이만큼(글·댓글 합) 남긴 갤러리만 센다. */
internal const val ACTIVE_GALLERY_MIN = 3
/** 갤 지분은 그 갤에서 첫 글과 마지막 글이 이만큼 떨어져 있어야 낸다(사용자 2026-12-08 "6개월 넘게"). */
private const val SHARE_MIN_DAYS = 183L

/**
 * [from]~[to] 안의 글·댓글로 리캡을 낸다. 범위 밖 줄은 버린다(목록을 쪽 단위로 읽어 앞뒤가 섞여 온다).
 * 목록은 갤로그 순서(최신 먼저)로 받는다고 보고, 같은 날의 "첫" 줄은 목록에서 가장 뒤의 것으로 고른다.
 */
fun buildMyRecap(posts: List<RecapEntry>, comments: List<RecapEntry>, from: LocalDate, to: LocalDate): MyRecap {
    val inRange = { e: RecapEntry -> !e.date.isBefore(from) && !e.date.isAfter(to) }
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
    val monthly = List(12) { m -> all.count { it.date.monthValue == m + 1 } }
    val busiest = monthly.indices.maxByOrNull { monthly[it] }?.takeIf { monthly[it] > 0 }?.plus(1)
    val days = all.map { it.date }.toSortedSet()
    val perDay = all.groupingBy { it.date }.eachCount()
    val busiestDay = perDay.entries.maxWithOrNull(compareBy<Map.Entry<LocalDate, Int>> { it.value }.thenByDescending { it.key })
    val words = (p + c.filterNot { it.dccon }).flatMap { RankingKeywords.words(it.text) }.groupingBy { it }.eachCount()
        .filterValues { it >= 2 }.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .take(TOP_WORDS).map { it.key to it.value }
    val kinds = all.mapNotNull { it.kind }
    val myPosts = p.mapNotNull { e -> e.postNo?.let { e.galleryKey to it } }.toSet()
    val commentTargets = c.mapNotNull { e -> e.postNo?.let { e.galleryKey to it } }
    val perTarget = commentTargets.groupingBy { it }.eachCount()
    val recap = MyRecap(
        from = from, to = to, posts = p.size, comments = c.size, topGalleries = top, galleryCount = byKey.size,
        activeGalleryCount = byKey.values.count { it.size >= ACTIVE_GALLERY_MIN },
        monthly = monthly, busiestMonth = busiest, activeDays = days.size, longestStreak = longestStreak(days),
        commentsPerPost = if (p.isEmpty()) null else c.size.toDouble() / p.size,
        dcconPercent = if (c.isEmpty()) null else Math.round(c.count { it.dccon } * 100.0 / c.size).toInt(),
        words = words, type = RecapType.BALANCED,
        firstPost = firstOf(p, top), firstComment = firstOf(c, top),
        busiestDay = busiestDay?.key, busiestDayCount = busiestDay?.value ?: 0,
        kindShares = GalleryKind.entries.mapNotNull { k -> kinds.count { it == k }.takeIf { it > 0 }?.let { k to Math.round(it * 100.0 / kinds.size).toInt() } },
        commentedPosts = perTarget.size,
        mostCommentsOnOnePost = perTarget.values.maxOrNull() ?: 0,
        ownPostCommentPercent = if (commentTargets.isEmpty()) null else Math.round(commentTargets.count { it in myPosts } * 100.0 / commentTargets.size).toInt(),
        laughs = all.sumOf { e -> e.text.count { it == 'ㅋ' } },
        topGalleryShare = top.firstOrNull()?.let { g -> galleryShare(p.filter { it.galleryKey == g.key }) }
    )
    return recap.copy(type = recapType(recap))
}

/** 같은 이름의 다른 갤이 함께 오르면 정식이 아닌 쪽에 종류를 붙인다("주식 (마이너)"). */
private fun labelSameNames(list: List<GalleryCount>): List<GalleryCount> {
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
    return RecapMoment(first.date, top.firstOrNull { it.key == first.galleryKey }?.name ?: first.gallery, first.text)
}

/**
 * 한 갤에서 올해 쓴 글 중 내 글의 비율(약, %). 글 번호는 갤마다 차례로 붙으니, 내 첫 글과 마지막 글 번호 사이의 글 수로 나눈다.
 * 지워진 글 번호도 분모에 들어가 실제보다 조금 작게 나온다("약"). 두 글이 [SHARE_MIN_DAYS]일 넘게 떨어져야 낸다.
 */
internal fun galleryShare(posts: List<RecapEntry>): Double? {
    val numbered = posts.filter { it.postNo != null }
    if (numbered.size < 2) return null
    val first = numbered.minOf { it.date }
    val last = numbered.maxOf { it.date }
    if (ChronoUnit.DAYS.between(first, last) < SHARE_MIN_DAYS) return null
    val span = numbered.maxOf { it.postNo!! } - numbered.minOf { it.postNo!! } + 1
    return (numbered.size * 100.0 / span).coerceAtMost(100.0)
}

/** 갤 지분 글자. 너무 작으면(0.01% 미만) null로 숨긴다. */
fun formatShare(percent: Double): String? = when {
    percent >= 10 -> "${Math.round(percent)}%"
    percent >= 1 -> String.format(Locale.ROOT, "%.1f%%", percent)
    percent >= 0.01 -> String.format(Locale.ROOT, "%.2f%%", percent)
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

private val SAME_NAME_LABEL = Regex("""(.+?) \((정식|마이너|미니)\)""")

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
internal fun longestStreak(days: Collection<LocalDate>): Int {
    var best = 0
    var run = 0
    var last: LocalDate? = null
    for (day in days.toSortedSet()) {
        run = if (last != null && day == last.plusDays(1)) run + 1 else 1
        best = maxOf(best, run)
        last = day
    }
    return best
}

/** 한 줄 유형. 적게 쓴 사람은 다른 규칙이 우연히 맞기 쉬워 먼저 본다. 그다음은 드문 습관부터. */
internal fun recapType(r: MyRecap): RecapType = when {
    r.total < 10 -> RecapType.QUIET
    r.comments >= 20 && (r.dcconPercent ?: 0) >= 50 -> RecapType.DCCON
    r.total >= 20 && r.topShare >= 70 -> RecapType.LOYAL
    r.longestStreak >= 30 -> RecapType.REGULAR
    r.activeGalleryCount >= 10 -> RecapType.NOMAD
    r.comments >= r.posts * 2 -> RecapType.COMMENTER
    r.posts > r.comments -> RecapType.WRITER
    else -> RecapType.BALANCED
}

/** 유형 이름. 한 갤 유형은 갤 이름이 들어가고, 갤 이름을 가리면 "한 갤". */
fun recapTypeTitle(r: MyRecap, hideGalleries: Boolean = false): String =
    if (r.type != RecapType.LOYAL) r.type.title
    else "${if (hideGalleries) "한 갤" else r.topGalleries.firstOrNull()?.name?.let(::galleryShortName) ?: "한 갤"} ${r.type.title}"

/** 유형 아래 한 줄: 왜 그 유형인지 숫자로. */
fun recapTypeReason(r: MyRecap): String = when (r.type) {
    // 글·댓글 0개는 화면이 따로라 여기 오지 않는다(1~9개).
    RecapType.QUIET -> "남은 글·댓글이 ${n(r.total)}개뿐이에요"
    RecapType.REGULAR -> "${r.longestStreak}일 연속으로 글·댓글을 썼어요"
    RecapType.DCCON -> "댓글의 ${r.dcconPercent}%가 디시콘이에요"
    RecapType.LOYAL -> "활동의 ${r.topShare}%가 한 갤러리예요"
    RecapType.NOMAD -> "글·댓글을 ${ACTIVE_GALLERY_MIN}개 이상 남긴 갤러리가 ${n(r.activeGalleryCount)}곳이에요"
    RecapType.COMMENTER -> if (r.posts == 0) "글 없이 댓글로만 ${n(r.comments)}개" else "글·댓글 중 ${Math.round(r.comments * 100.0 / r.total)}%가 댓글이에요"
    RecapType.WRITER -> "댓글보다 글을 더 많이 썼어요"
    RecapType.BALANCED -> "글 ${n(r.posts)}개 · 댓글 ${n(r.comments)}개"
}

private fun n(value: Int) = "%,d".format(value)

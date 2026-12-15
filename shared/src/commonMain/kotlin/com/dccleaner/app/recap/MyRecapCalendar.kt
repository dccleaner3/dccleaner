package com.dccleaner.app.recap

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus

/** 갤로그 달력 하루: 그날 남아 있는 글·댓글 수와 그날 내 갤로그에 남이 남긴 방명록 수(비밀 방명록 포함). */
data class RecapDay(val posts: Int, val comments: Int, val guestbook: Int = 0) {
    val total: Int get() = posts + comments
}

private val CALENDAR_TITLE = Regex("""class="tit_box"[^>]*>\s*<strong>\s*(\d{4})\.(\d{1,2})\s*<""")
private val CALENDAR_DAY = Regex("""set_day_popup\(\s*(\d{1,2})\s*,\s*(\{[^{}]*\})\s*\)""")

/**
 * 갤로그 달력 한 달 응답(HTML 조각)을 푼다. 활동한 날마다 `set_day_popup(17, {"write_cnt":14,"comment_cnt":137,…})`이 있다.
 * 제목(`2026.05`)이 [year]년 [month]월이 아니면 다른 페이지로 보고 null(빈 응답·오류 페이지 포함). 활동이 없는 달은 빈 지도.
 * 날 하나라도 글·댓글 수 칸(`write_cnt`·`comment_cnt`)이 없거나 숫자가 아니면 모양이 바뀐 것으로 보고 null(0으로 세지 않는다).
 */
fun parseRecapCalendar(html: String, year: Int, month: Int): Map<LocalDate, RecapDay>? {
    val title = CALENDAR_TITLE.find(html) ?: return null
    if (title.groupValues[1].toInt() != year || title.groupValues[2].toInt() != month) return null
    val first = LocalDate(year, month, 1)
    val length = first.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY).day
    val days = HashMap<LocalDate, RecapDay>()
    for (match in CALENDAR_DAY.findAll(html)) {
        val day = match.groupValues[1].toInt()
        if (day !in 1..length) continue
        val json = runCatching { Json.parseToJsonElement(match.groupValues[2]).jsonObject }.getOrNull() ?: return null
        fun count(key: String) = runCatching { json[key]?.jsonPrimitive?.int }.getOrNull()?.coerceAtLeast(0)
        // 방명록 칸은 없어도 읽는다(글·댓글 수만 있으면 리캡은 된다).
        val value = RecapDay(count("write_cnt") ?: return null, count("comment_cnt") ?: return null, count("guestbook_cnt") ?: 0)
        if (value.total > 0 || value.guestbook > 0) days[LocalDate(year, month, day)] = value
    }
    return days
}

/**
 * 달력만으로 만드는 빠른 리캡: 글·댓글 수, 월별, 가장 바빴던 달·날, 활동한 날, 최장 연속, 글댓비, 요일별.
 * 갤러리·자주 쓴 말·디시콘·첫 글은 목록을 읽어야 알 수 있어 비운다([MyRecap.detailed] = false). 유형도 달력으로 정할 수 있는 것만 맞는다.
 */
fun buildCalendarRecap(days: Map<LocalDate, RecapDay>, from: LocalDate, to: LocalDate): MyRecap {
    val inRange = days.filter { (day, value) -> day >= from && day <= to && value.total > 0 }
    val posts = inRange.values.sumOf { it.posts }
    val comments = inRange.values.sumOf { it.comments }
    val perDay = inRange.mapValues { it.value.total }
    val monthly = List(12) { m -> perDay.entries.filter { it.key.month.number == m + 1 }.sumOf { it.value } }
    val busiestDay = perDay.entries.maxWithOrNull(compareBy<Map.Entry<LocalDate, Int>> { it.value }.thenByDescending { it.key })
    val recap = MyRecap(
        from = from, to = to, posts = posts, comments = comments, topGalleries = emptyList(), galleryCount = 0,
        activeGalleryCount = 0, monthly = monthly,
        busiestMonth = monthly.indices.maxByOrNull { monthly[it] }?.takeIf { monthly[it] > 0 }?.plus(1),
        activeDays = perDay.size, longestStreak = longestStreak(perDay.keys),
        commentsPerPost = if (posts == 0) null else comments.toDouble() / posts,
        dcconPercent = null, words = emptyList(), type = RecapType.BALANCED,
        busiestDay = busiestDay?.key, busiestDayCount = busiestDay?.value ?: 0,
        weekdays = weekdayCounts(perDay), detailed = false,
        guestbook = days.filter { (day, _) -> day >= from && day <= to }.values.sumOf { it.guestbook },
        longestBreak = longestBreak(perDay.keys, from, to),
        daily = perDay
    )
    return recap.copy(type = recapType(recap))
}

/**
 * 목록 한 쪽을 읽은 뒤 멈출지: 날짜를 아는 줄이 하나 이상이고 그 줄이 모두 [from] 전이면 그 뒤 쪽은 더 오래돼 멈춘다.
 * 날짜를 모르는 줄이 섞여도 멈춘다(예전엔 쪽마다 하나라도 있으면 계정 끝까지 읽었다). 날짜를 아는 줄이 없으면 계속.
 */
fun recapPageIsPast(dates: List<LocalDate?>, from: LocalDate): Boolean {
    val known = dates.filterNotNull()
    return known.isNotEmpty() && known.all { it < from }
}

/** 목록 한 쪽을 못 받았을 때 다시 받기 전에 쉬는 시간(사용자 2026-12-10: 3·10·30·60·120초). 그래도 안 되면 멈춘다. */
val RECAP_RETRY_DELAYS = listOf(3_000L, 10_000L, 30_000L, 60_000L, 120_000L)

/** 달력은 못 받으면 목록 읽기로 넘어가면 되니 짧게 두 번만 다시 받는다. */
val CALENDAR_RETRY_DELAYS = listOf(3_000L, 10_000L)

/**
 * 목록 읽기가 멈춘 까닭. [blocked]면 디시가 막았고(403, 다시 두드리지 않음), [privateGallog]면 비공개 갤로그로 보였다.
 * 모은 줄과 멈춘 쪽은 [RecapCursor]에 남아 이어서 읽을 수 있다.
 */
class RecapStop(
    val reason: String, val blocked: Boolean = false, val privateGallog: Boolean = false, val loggedOut: Boolean = false,
    /** 로그인 없이 만들 때 입력 칸 아래에 그대로 보일 말(없는 갤로그·비공개 칸). 있으면 이어서 다시 시도하지 않는다. */
    val notice: String? = null
) : Exception(reason)

/**
 * 목록 하나(글 또는 댓글)를 어디까지 읽었는지. [page]는 다음에 받을 쪽이고, 한 쪽을 다 넣은 뒤에만 넘어간다.
 * 넣은 줄의 갤로그 번호([seen])를 기억해, 이어 읽을 때 한 쪽 앞부터 다시 받아도(그사이 새 글이 생기거나 몇 개 지워져 목록이 밀리고
 * 당겨져도) 같은 줄을 두 번 세지 않고 건너뛰지도 않는다. [mark]는 마지막 쪽을 읽을 때의 삭제 표시([readRecapEntries]의 listMark).
 * 앱이 켜져 있는 동안 메모리에만 둔다.
 */
class RecapCursor {
    var page: Int = 1
    var oldest: LocalDate? = null
    var done: Boolean = false
    var mark: Long? = null
    val entries: MutableList<RecapEntry> = mutableListOf()
    val seen: MutableSet<String> = HashSet()

    /** 처음부터 다시(그사이 이 기기에서 삭제가 돌아 목록이 크게 바뀌었을 수 있을 때). */
    fun reset() {
        page = 1
        oldest = null
        done = false
        mark = null
        entries.clear()
        seen.clear()
    }
}

package com.dccleaner.app.ranking

import com.dccleaner.app.text.grouped
import kotlinx.datetime.LocalDate
import kotlin.math.roundToLong

/** 갤창랭킹 진행 화면: '다 끝나기까지 약 1시간 5분'. 1분 안이면 '곧 다 끝나요', 아직 모르면 null. */
internal fun formatTotalEta(seconds: Long?): String? =
    formatEta(seconds)?.let { if (it.endsWith(" 남았어요")) "다 끝나기까지 ${it.removeSuffix(" 남았어요")}" else "곧 다 끝나요" }

internal fun formatDate(date: LocalDate): String = "${date.monthValue}월 ${date.dayOfMonth}일"

/** 올해가 아니면 앞에 "2023년 "을 붙인다. */
private fun LocalDate.yearPrefix() = if (year != kstToday().year) "${year}년 " else ""

internal fun GalleryRankingResult.title(): String = when (period) {
    RankingPeriod.DAY -> "${dates.start.yearPrefix()}${formatDate(dates.start)} 갤창 리스트"
    RankingPeriod.WEEK -> "주간 갤창 리스트"
    RankingPeriod.MONTH -> "${dates.start.yearPrefix()}${dates.start.monthValue}월 갤창 리스트"
    // 해는 이름만으로 어느 해인지 모르니 올해도 적는다.
    RankingPeriod.YEAR -> "${dates.start.year}년 연간 갤창 리스트"
}

/** 일간은 제목에 날짜가 있어 날짜 줄을 뺀다. 하루치뿐인 주·월·연(월요일의 이번 주 등)은 제목에 날짜가 없어 적는다. */
internal val GalleryRankingResult.dateInTitle: Boolean get() = period == RankingPeriod.DAY

internal fun GalleryRankingResult.dateLabel(): String =
    if (dates.isSingleDay) dates.start.yearPrefix() + formatDate(dates.start)
    else "${dates.start.yearPrefix()}${formatDate(dates.start)} ~ ${formatDate(dates.endInclusive)}"

/** 하루면 그날 활동시간, 기간이면 하루 평균([GalleryRankingResult.averageDays]). 활동은 했는데 평균이 1분이 안 되면 0분 대신 '1분 미만'. */
internal fun GalleryRankingResult.activityValue(user: RankedUser): String {
    val minutes = (user.activityMinutes / averageDays).toInt()
    return if (minutes == 0 && user.activityMinutes > 0) "1분 미만" else formatMinutes(minutes)
}

/** 기간을 하루 평균으로 볼지. 하루짜리는 [perDay]를 무시한다. */
internal fun GalleryRankingResult.averaged(perDay: Boolean) = perDay && !dates.isSingleDay

/**
 * 순서 기준 하나의 값. 하루거나 기간 합계면 시간은 그대로, 글·댓글은 'N개'.
 * 기간 하루 평균이면 시간은 [activityValue], 글·댓글은 10 미만은 소수 한 자리(0.6개, .0은 뗀다), 10 이상은 반올림.
 * 0개도 '0개'로 준다(이미지는 따로 '−'로 바꾼다).
 */
internal fun GalleryRankingResult.metricValue(user: RankedUser, sort: RankingSort, perDay: Boolean): String {
    val average = averaged(perDay)
    val count = when (sort) {
        RankingSort.TIME -> return if (average) activityValue(user) else formatMinutes(user.activityMinutes)
        // 평균은 기간을 하루로 나누지 않는다.
        RankingSort.AVG_REPLIES -> return user.avgReplies?.let { "${decimal(it)}개" } ?: "−"
        RankingSort.AVG_VIEWS -> return user.avgViews?.let { grouped(it.roundToLong()) + "회" } ?: "−"
        RankingSort.RATIO -> return user.commentsPerPost?.let { "1 : ${decimal(it)}" } ?: "−"
        RankingSort.ANSWER_RATIO -> return user.answerPercent?.let { "$it%" } ?: "−"
        RankingSort.POST -> user.posts
        RankingSort.COMMENT -> user.comments
        RankingSort.RECEIVED -> user.received
        RankingSort.CONCEPT -> user.concepts
        RankingSort.DCCON -> user.dccons
        RankingSort.NO_REPLY -> user.noReply
        RankingSort.REAL -> user.realComments
    }
    if (!average) return "${grouped(count.toLong())}개"
    val perDay = count / averageDays
    // 활동시간의 '1분 미만'처럼, 있는데 0으로 반올림되면 0개로 보이지 않게 한다(연간이면 1년에 18개 이하).
    return if (count > 0 && perDay < 0.05) "0.1개 미만" else "${decimal(perDay)}개"
}

/** 비율: 10% 미만은 소수 한 자리. */
internal fun percent(value: Double): String = "${decimal(value)}%"

/** 기준 값 앞에 붙는 이름. 시간순은 값만. */
internal fun metricPrefix(sort: RankingSort): String = if (sort == RankingSort.TIME) "" else sort.label

/** '3시간 20분' / '글 12개' / '댓글 0.6개' / '글댓비 1 : 3.2'. 하루 평균인지는 머리말에 한 번만 적는다. */
private fun GalleryRankingResult.metricLabel(user: RankedUser, sort: RankingSort, perDay: Boolean): String {
    val value = metricValue(user, sort, perDay)
    // 하루 평균으로 볼 때는 '총'을 뗀다(머리말에 하루 평균이라고 적는다).
    val name = metricPrefix(sort).let { if (averaged(perDay)) it.removePrefix("총 ") else it }
    return if (name.isEmpty()) value else "$name $value"
}

/**
 * 복사용 글. [perDay]면 기간 값을 하루 평균으로, 아니면 기간 합계로 쓴다(하루짜리는 무시).
 * [metricOnly]면 순서마다 그 기준 값만, 아니면 기준 값 뒤에 시간·글·댓글 중 나머지도 붙인다.
 * [extras]는 앞(갤 요약)과 뒤(부문별 1위·인기글·키워드)에 붙는다. 이미지와 같은 순서다.
 */
internal fun GalleryRankingResult.toText(
    perDay: Boolean = false,
    metricOnly: Boolean = false,
    sorts: List<RankingSort> = RankingSort.entries,
    extras: Collection<RankingExtra> = emptyList()
): String = buildString {
    val shownExtras = availableExtras.filter(extras::contains)
    appendLine("${gallery.name} ${title()}")
    if (!dateInTitle) append(dateLabel()).append(" · ")
    append("글 ${grouped(postCount.toLong())}개").append(if (commentsSkipped) " · 댓글 제외" else " · 댓글 ${grouped(commentCount.toLong())}개")
    // 머리 글·댓글 수는 기간 전체라, 하루 평균인 것은 순위라고 밝힌다.
    if (averaged(perDay)) append(" · 순위는 하루 평균")
    appendLine()
    if (RankingExtra.SUMMARY in shownExtras) {
        appendLine()
        appendLine("[갤 요약]")
        appendLine(summaryLines().joinToString(" · ") { (label, value) -> "$label $value" })
    }
    sorts.filter(availableSorts::contains).forEach { sort ->
        appendLine()
        appendLine("[${sort.title}]")
        val users = users(sort)
        if (users.isEmpty()) appendLine(emptyLabel(sort))
        val others = RankingSort.MAIN.filter { it != sort && it in availableSorts }
        val shown = if (metricOnly) listOf(sort) else listOf(sort) + others
        val ranks = displayRanks(users.map { metricValue(it, sort, perDay) })
        users.forEachIndexed { index, user ->
            appendLine("${ranks[index]}. ${user.displayName} — ${shown.joinToString(" · ") { metricLabel(user, it, perDay) }}")
        }
    }
    if (RankingExtra.AWARDS in shownExtras) {
        appendLine()
        appendLine("[부문별 1위]")
        awards().forEach { (sort, user) ->
            appendLine("${sort.award} — ${awardNames(sort, awardWinners(sort, perDay)) { it.displayName }} · ${metricLabel(user, sort, perDay)}")
        }
    }
    if (RankingExtra.POPULAR in shownExtras) popularGroups().forEach { (head, posts) ->
        appendLine()
        appendLine("[인기글 · $head]")
        if (posts.isEmpty()) appendLine("해당하는 글이 없어요")
        posts.forEachIndexed { index, post -> appendLine("${index + 1}. ${post.title.ifBlank { "(제목 없음)" }} — ${post.writer} · ${popularValue(post)}") }
    }
    if (RankingExtra.KEYWORDS in shownExtras) {
        appendLine()
        appendLine("[키워드 순위]")
        keywords.take(KEYWORD_TEXT_TOP).forEachIndexed { i, (word, count) -> appendLine("${i + 1}. $word — 글 ${grouped(count.toLong())}개") }
    }
}.trimEnd()

private const val KEYWORD_TEXT_TOP = 10

/** 부문 1위들: 1위와 보이는 값이 같은 사람 모두(공동 1위). 순위가 없으면 빈 목록. */
internal fun GalleryRankingResult.awardWinners(sort: RankingSort, perDay: Boolean): List<RankedUser> {
    val users = users(sort)
    val top = users.firstOrNull()?.let { metricValue(it, sort, perDay) } ?: return emptyList()
    return users.takeWhile { metricValue(it, sort, perDay) == top }
}

/**
 * 공동 1위 이름: 한 명은 그대로, 두 명은 "A·B", 셋 이상은 "A 외 N명".
 * 순위 수로 잘린 목록이 모두 공동 1위면 더 있을 수 있어 "이상"을 붙인다.
 */
internal fun GalleryRankingResult.awardNames(sort: RankingSort, winners: List<RankedUser>, name: (RankedUser) -> String): String =
    when (winners.size) {
        0 -> ""
        1 -> name(winners[0])
        2 -> winners.joinToString("·", transform = name)
        else -> "${name(winners[0])} ${awardOthers(sort, winners)}"
    }

/** "외 N명"(셋 이상일 때). [awardNames] 설명. */
internal fun GalleryRankingResult.awardOthers(sort: RankingSort, winners: List<RankedUser>): String =
    "외 ${winners.size - 1}명" + if (winners.size == users(sort).size) " 이상" else ""

/**
 * 순위 번호를 보이는 값 기준으로 다시 매긴 결과. 카드 보조 줄의 "글 N위·댓글 N위"가 [displayRanks]와 같은 규칙(같은 값 같은 순위)을 따르게 한다.
 * 하루 평균으로 보면 반올림한 값으로 센다. 순위 수로 자르기 전의 결과에 써야 잘린 사람까지 바르게 센다.
 */
internal fun GalleryRankingResult.withShownRanks(perDay: Boolean): GalleryRankingResult {
    fun ranks(sort: RankingSort): Map<RankedUser, Int> =
        users(sort).let { list -> list.zip(displayRanks(list.map { metricValue(it, sort, perDay) })).toMap() }
    val post = ranks(RankingSort.POST)
    val comment = ranks(RankingSort.COMMENT)
    val fixed = HashMap<RankedUser, RankedUser>()
    fun fix(user: RankedUser) = fixed.getOrPut(user) {
        user.copy(postRank = post[user] ?: user.postRank, commentRank = comment[user] ?: user.commentRank)
    }
    return copy(rankings = rankings.mapValues { (_, list) -> list.map(::fix) })
}

/**
 * 보이는 값이 같으면 같은 순위 번호(1, 1, 3…). 줄 세운 순서는 그대로 두고 번호만 고친다.
 * 소수 반올림으로 같아 보이는 값도 같은 순위로 본다(보는 사람에게 다른 번호면 고장처럼 보여서).
 */
internal fun displayRanks(values: List<String>): List<Int> {
    val ranks = ArrayList<Int>(values.size)
    values.forEachIndexed { i, value -> ranks += if (i > 0 && value == values[i - 1]) ranks[i - 1] else i + 1 }
    return ranks
}

/**
 * 결과 화면 '집계 기준' 시트: (묶음 제목, (무엇, 설명) 목록). 이 결과에 해당하는 것만 담는다. 이미지·텍스트에는 넣지 않는다.
 * 이 결과에서 고를 수 없는 기준의 조건은 적지 않는다.
 */
internal fun GalleryRankingResult.countingRules(): List<Pair<String, List<Pair<String, String>>>> {
    fun has(vararg sorts: RankingSort) = sorts.any(availableSorts::contains)
    val people = listOfNotNull(
        "기본 닉 유동" to "ㅇㅇ처럼 갤 기본 닉을 쓴 유동은 누군지 가릴 수 없어 빼요. 닉을 바꾼 유동은 들어가요.",
        "값이 0인 사람" to "고른 기준의 값이 0이면 그 순위에만 나오지 않아요.",
        minPostsNote(availableSorts)?.let { "글이 ${MIN_POSTS_FOR_AVERAGE}개 미만인 사람" to "$it 글이 적으면 값이 들쭉날쭉해서예요." },
        if (has(RankingSort.ANSWER_RATIO)) "남의 댓글이 ${MIN_COMMENTS_FOR_ANSWER_RATIO}개 미만인 사람" to
            "받은 댓글에 답한 비율은 내 글에 남이 단 댓글이 ${MIN_COMMENTS_FOR_ANSWER_RATIO}개 이상일 때만 세요." else null
    )
    val posts = listOfNotNull(
        "기간 밖 글·댓글" to "고른 날짜 안에 쓴 글·댓글만 세요." +
            if (has(RankingSort.RECEIVED, RankingSort.AVG_REPLIES, RankingSort.ANSWER_RATIO)) " 받은 댓글·답한 비율은 그 글에 날짜가 지나서 달린 댓글도 세요." else "",
        if (has(RankingSort.RECEIVED, RankingSort.AVG_REPLIES, RankingSort.AVG_VIEWS)) "개념글·실베 글" to
            "총 받은 댓글·글 1개당 받은 댓글·평균 조회수에서 빼요. 개념글이 되면 댓글·조회수가 몰려서예요. " +
            "개념글에서 내려간 글은 디시에 표시가 없어, 그 기간 개념글만큼 추천을 받은 글을 내려간 것으로 보고 같이 빼요." else null,
        if (commentsSkipped) "받은 댓글" to "댓글을 건너뛰어 디시 목록의 댓글 수를 그대로 써요. 내가 단 댓글도 들어가요."
        else "내 글에 내가 단 댓글" to "받은 댓글에 넣지 않아요.",
        "삭제된 글·댓글" to "디시에서 지워진 것은 보이지 않아 순위에는 셀 수 없어요."
    )
    val gallery = listOf(
        "맨 위 글·댓글 수" to "갤 크기를 보여 주는 숫자라 기본 닉 유동까지 갤 전체로 세요. 순위와 갤 요약은 기본 닉 유동을 빼고 세요.",
        "인기글·키워드" to "인기글은 조회수 순위와 댓글 순위를 합쳐 골라요(추천 수는 보지 않아요). 둘 다 갤 전체를 보는 숫자라 기본 닉 유동의 글도 넣어요. 인기글의 '개념글 제외'에서는 개념글만큼 추천을 받은 글도 내려간 개념글로 보고 빼요.",
        "갤 요약의 삭제된 글" to "기간 첫 글과 마지막 글 번호 사이의 빈 번호를 세요(번호는 누가 썼든 이어지니 기본 닉 유동 글도 들어가요). 글쓴이·관리자·디시 도배 필터가 지운 글이 다 들어가고, " +
            "첫 글 앞·마지막 글 뒤에서 지워진 글은 못 세요. 비율은 그 사이에 쓰였던 글 전체 중 지워진 몫이에요."
    )
    // 댓글을 건너뛴 결과는 그 차이가 가장 커서 맨 위에 둔다.
    val missing = if (commentsSkipped)
        listOf("이 결과에 없는 것" to listOf("댓글이 필요한 기준" to
            "댓글을 건너뛰어 ${RankingSort.entries.filter { it.needsComments }.joinToString("·") { it.label }}은 없어요."))
        else if (commentsMissing)
        listOf("이 결과에 없는 것" to listOf("받지 못한 댓글" to
            "디시가 오래 막거나 연결이 끊기거나 알 수 없는 응답이 와서 받지 못한 댓글은 빼고 셌어요. 댓글 수가 실제보다 적을 수 있어요."))
        else emptyList()
    // 결과를 보고 바로 헷갈릴 계산법만 맨 앞에 둔다. 활동시간은 GalleryRankingAggregator.mergeBlocks, 닉은 shownNick과 같은 규칙.
    val counting = listOfNotNull(
        if (has(RankingSort.TIME)) "활동시간" to "글·댓글 하나를 1분으로 치고, 앞 활동에서 6분 안에 또 쓰면 그 사이도 이어서 세요." else null,
        "고닉·반고닉" to "닉을 바꿔도 한 줄로 세고, 그 기간에 가장 많이 쓴 닉을 적어요."
    )
    return missing + listOf("세는 방법" to counting) + listOf("순위에서 빠지는 사람" to people, "빠지는 글·댓글" to posts, "갤 전체" to gallery)
}

/** 빈 순위에 쓰는 말. 평균은 글이 모자란 사람을 빼서 비기 쉽다. */
/**
 * '글 3개 이상' 조건 한 문장. 글 1개당 받은 댓글·평균 조회수는 개념글이 아닌 글로, 글댓비는 모든 글로 센다. 해당 기준이 없으면 null.
 * 기준 시트 맨 아래 안내와 '어떻게 셌나요?' 시트가 같이 쓴다.
 */
internal fun minPostsNote(sorts: Collection<RankingSort>): String? {
    val plain = listOf(RankingSort.AVG_REPLIES, RankingSort.AVG_VIEWS).filter(sorts::contains)
    val parts = listOfNotNull(
        plain.takeIf { it.isNotEmpty() }?.let {
            "${it.joinToString("·") { s -> s.label }}${if (it.last() == RankingSort.AVG_REPLIES) "은" else "는"} 개념글이 아닌 글이"
        },
        if (RankingSort.RATIO in sorts) "${RankingSort.RATIO.label}는 글이" else null
    )
    return if (parts.isEmpty()) null else "${parts.joinToString(", ")} ${MIN_POSTS_FOR_AVERAGE}개 이상인 사람만 순위에 넣어요."
}

internal fun emptyLabel(sort: RankingSort): String = when (sort) {
    RankingSort.AVG_REPLIES, RankingSort.AVG_VIEWS -> "개념글이 아닌 글을 ${MIN_POSTS_FOR_AVERAGE}개 이상 쓴 사람 중 해당하는 사람이 없어요"
    RankingSort.RATIO -> "글 ${MIN_POSTS_FOR_AVERAGE}개 이상 쓴 사람 중 해당하는 사람이 없어요"
    RankingSort.ANSWER_RATIO -> "내 글에 남이 단 댓글이 ${MIN_COMMENTS_FOR_ANSWER_RATIO}개 이상인 사람 중 해당하는 사람이 없어요"
    RankingSort.CONCEPT -> "개념글이 없어요"
    else -> "집계할 활동이 없어요"
}

/** 갤 요약 숫자들(이름, 값). 댓글을 건너뛰었으면 댓글 쪽 숫자는 빼고, 참여(=글 쓴 사람)도 뺀다. */
internal fun GalleryRankingResult.summaryLines(): List<Pair<String, String>> = listOfNotNull(
    if (commentsSkipped) null else "참여" to grouped(summary.participants.toLong()) + "명",
    "글 쓴 사람" to grouped(summary.posters.toLong()) + "명",
    if (commentsSkipped) null else "댓글 단 사람" to grouped(summary.commenters.toLong()) + "명",
    (if (commentsSkipped) "상위 10명 글 지분" else "상위 10명 지분") to percent(summary.top10Share),
    "개념글" to grouped(summary.concepts.toLong()) + "개",
    // 글 목록만으로 세서 댓글을 건너뛰어도 보인다. 갤 크기와 상관없이 비교되게 비율을, 작은 갤에서 과장되지 않게 개수를 같이.
    "삭제된 글" to "${grouped(summary.deletedPosts.toLong())}개 · ${percent(summary.deletedShare)}"
)

/** 인기글 묶음(머리말, 글들): 개념글 포함판과 제외판. 조회수·댓글을 함께 본다. */
internal fun GalleryRankingResult.popularGroups(): List<Pair<String, List<PopularPost>>> = listOf(
    "개념글 포함" to popular.all,
    "개념글 제외" to popular.noConcept
)

internal fun popularValue(post: PopularPost): String = "조회 ${grouped(post.views.toLong())} · 댓글 ${grouped(post.comments.toLong())}"

/** 저장할 이미지 이름(확장자·쪽 번호 앞까지). 안드로이드 파일 이름은 255바이트까지라, 고른 것이 많아 길면 줄이고 겹치지 않게 해시를 붙인다. */
internal fun rankingImageName(name: String): String {
    if (name.encodeToByteArray().size <= MAX_IMAGE_NAME_BYTES) return name
    var end = name.length
    while (name.substring(0, end).encodeToByteArray().size > MAX_IMAGE_NAME_BYTES - 9) end--
    return name.substring(0, end) + "_" + name.hashCode().toUInt().toString(16)
}

/** 임시 파일 이름·쪽 번호·확장자가 더 붙어도 255바이트를 넘지 않는 길이. */
private const val MAX_IMAGE_NAME_BYTES = 200

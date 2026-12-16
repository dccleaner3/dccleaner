package com.dccleaner.app.recap

import com.dccleaner.app.ranking.GalleryKind
import kotlinx.datetime.LocalDate
import kotlin.math.roundToInt

/**
 * 여러 계정 리캡을 한 장으로 합친다(사용자 2026-12-16). 원본 글·댓글 목록이 없어 요약끼리 합친다:
 * - 그대로 더함: 글·댓글, 월별·요일별·날짜별, ㅋ, 받은 댓글, 말버릇, 방명록(아는 것만).
 * - 합친 날짜별 수로 다시 셈: 쓴 날, 최장 연속, 가장 오래 쉰 기간, 가장 많이 쓴 날·달, 유형.
 * - 계정마다 상위 몇 개만 있는 것(갤러리 5·자주 쓴 말 5·디시콘 3·같은 말 반복)은 같은 것끼리 더해 다시 고른다(계정별 상위 기준이라
 *   양쪽 다 6위였던 갤이 합치면 1위여도 빠질 수 있다). 디시콘은 [own]에 있는 그림만(다른 계정 그림은 받지 않는다).
 * - 비율(디시콘 댓글·내 글에 단 댓글·갤 종류)은 계정 크기로 나눠 맞춘 평균, 간 갤 수는 겹침을 몰라 가장 큰 계정 것.
 * - 1위 갤 지분은 뺀다(계정마다 1위 갤이 다를 수 있다). 가장 많이 쓴 날의 갤은 그날 쓴 계정이 하나일 때만.
 * - 끝날이 다르면 가장 늦은 날까지(먼저 만든 계정의 그 뒤 며칠은 쓴 게 있어도 쉰 날로 보인다, 보통 같은 날 합쳐 드묾).
 * 기간은 [own]의 시작, 끝은 가장 늦은 것. 이름(로그인 없이 만든 리캡의 닉)은 [own] 것.
 */
fun mergeRecaps(own: MyRecap, others: List<MyRecap>): MyRecap {
    if (others.isEmpty()) return own
    val all = listOf(own) + others
    val to = all.maxOf { it.to }
    val daily = HashMap<LocalDate, Int>().also { map -> all.forEach { r -> r.daily.forEach { (d, c) -> map[d] = (map[d] ?: 0) + c } } }
    val posts = all.sumOf { it.posts }
    val comments = all.sumOf { it.comments }
    val total = posts + comments
    val monthly = List(12) { m -> all.sumOf { it.monthly[m] } }
    val busiestDay = daily.entries.maxWithOrNull(compareBy<Map.Entry<LocalDate, Int>> { it.value }.thenByDescending { it.key })
    val galleries = LinkedHashMap<String, GalleryCount>()
    all.forEach { r ->
        r.topGalleries.forEach { g ->
            val plain = SAME_NAME_LABEL.matchEntire(g.name)?.groupValues?.get(1) ?: g.name
            galleries[g.key] = galleries[g.key]?.let { it.copy(count = it.count + g.count) } ?: g.copy(name = plain)
        }
    }
    val top = galleries.values.sortedWith(compareByDescending<GalleryCount> { it.count }.thenBy { it.name }.thenBy { it.key })
        .take(5).let(::labelSameNames)
    val merged = MyRecap(
        from = own.from, to = to, posts = posts, comments = comments, topGalleries = top,
        galleryCount = all.maxOf { it.galleryCount }, activeGalleryCount = all.maxOf { it.activeGalleryCount },
        monthly = monthly, busiestMonth = monthly.indices.maxByOrNull { monthly[it] }?.takeIf { monthly[it] > 0 }?.plus(1),
        activeDays = daily.size, longestStreak = longestStreak(daily.keys),
        commentsPerPost = if (posts == 0) null else comments.toDouble() / posts,
        dcconPercent = weighted(all, { it.comments }) { it.dcconPercent },
        words = topCounts(all.flatMap { it.words }, 5),
        type = RecapType.BALANCED,
        firstPost = all.mapNotNull { it.firstPost }.minByOrNull { it.date },
        firstComment = all.mapNotNull { it.firstComment }.minByOrNull { it.date },
        busiestDay = busiestDay?.key, busiestDayCount = busiestDay?.value ?: 0,
        kindShares = GalleryKind.entries.mapNotNull { k ->
            val sum = all.sumOf { r -> (r.kindShares.firstOrNull { it.first == k }?.second ?: 0).toLong() * r.total }
            if (total == 0 || sum == 0L) null else k to (sum.toDouble() / total).roundToInt()
        },
        mostCommentsOnOnePost = all.maxOf { it.mostCommentsOnOnePost },
        ownPostCommentPercent = weighted(all, { it.comments }) { it.ownPostCommentPercent },
        laughs = all.sumOf { it.laughs },
        topGalleryShare = null,
        weekdays = List(7) { d -> all.sumOf { it.weekdays[d] } },
        detailed = all.all { it.detailed },
        topDccons = own.topDccons.map { (url, _) -> url to all.sumOf { r -> r.topDccons.firstOrNull { it.first == url }?.second ?: 0 } }
            .sortedByDescending { it.second },
        guestbook = all.mapNotNull { it.guestbook }.takeIf { it.isNotEmpty() }?.sum(),
        longestBreak = longestBreak(daily.keys, own.from, to),
        topPost = all.mapNotNull { it.topPost }.maxWithOrNull(compareBy<RecapTopPost> { it.replies }.thenByDescending { it.date }),
        receivedReplies = all.sumOf { it.receivedReplies },
        repeatedComment = topCounts(all.mapNotNull { it.repeatedComment }, 1).firstOrNull(),
        marks = RecapMarks(all.sumOf { it.marks.cries }, all.sumOf { it.marks.questions }, all.sumOf { it.marks.exclaims }),
        // 그날 쓴 계정이 하나일 때만(다른 계정이 그날 쓴 갤은 모른다: 갤 개수가 실제보다 적게 나오지 않게).
        busiestDayGallery = busiestDay?.key?.let { day ->
            all.filter { (it.daily[day] ?: 0) > 0 }.singleOrNull()?.takeIf { it.busiestDay == day }?.busiestDayGallery
        },
        daily = daily,
        owner = own.owner,
        accounts = all.sumOf { it.accounts }
    )
    return merged.copy(type = recapType(merged))
}

/** 같은 말끼리 더해 많은 순 [limit]개(같으면 가나다순). */
private fun topCounts(pairs: List<Pair<String, Int>>, limit: Int): List<Pair<String, Int>> =
    pairs.groupBy({ it.first }, { it.second }).map { (k, v) -> k to v.sum() }
        .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first }).take(limit)

/** 계정마다의 비율(%)을 [size](그 비율의 분모)로 나눠 맞춘 평균. 아는 계정이 없으면 null. */
private fun weighted(all: List<MyRecap>, size: (MyRecap) -> Int, percent: (MyRecap) -> Int?): Int? {
    val known = all.mapNotNull { r -> percent(r)?.let { it to size(r) } }
    val base = known.sumOf { it.second }
    return if (known.isEmpty() || base == 0) null else (known.sumOf { it.first.toLong() * it.second }.toDouble() / base).roundToInt()
}

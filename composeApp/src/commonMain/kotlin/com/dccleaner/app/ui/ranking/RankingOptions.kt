package com.dccleaner.app.ui.ranking

import com.dccleaner.app.ranking.RankingExtra
import com.dccleaner.app.ranking.RankingSort
import com.dccleaner.app.ui.screen.KeyValueStore

/**
 * 결과 옵션. 다음 결과(새로 만들기·앱을 껐다 켜도)에도 그대로 쓰게 저장한다.
 * 기준은 하루(활동시간 포함)와 기간(빼고)의 기본이 달라 따로 둔다. 이미지/텍스트 보기는 늘 이미지로 시작해 저장하지 않는다.
 */
internal data class RankingOptions(
    val top: Int = DEFAULT_TOP,
    val daySorts: List<RankingSort> = RankingSort.MAIN,
    val periodSorts: List<RankingSort> = listOf(RankingSort.POST, RankingSort.COMMENT),
    val extras: List<RankingExtra> = listOf(RankingExtra.COVER, RankingExtra.SUMMARY, RankingExtra.AWARDS),
    val timeline: Boolean = true,
    val perDay: Boolean = false
) {
    fun sorts(singleDay: Boolean) = if (singleDay) daySorts else periodSorts

    fun withSorts(singleDay: Boolean, sorts: List<RankingSort>) = if (singleDay) copy(daySorts = sorts) else copy(periodSorts = sorts)
}

/** 저장된 값이 없거나 못 읽으면 기본값. 기준이 하나도 안 남으면 기본 기준(하나는 늘 고른다). 함께 넣기는 다 꺼도 된다. */
internal fun KeyValueStore.loadRankingOptions(): RankingOptions {
    val d = RankingOptions()
    return RankingOptions(
        top = getInt("top", d.top).takeIf { it > 0 } ?: d.top,
        daySorts = decode(getString("day_sorts", encode(d.daySorts)), RankingSort.entries).ifEmpty { d.daySorts },
        periodSorts = decode(getString("period_sorts", encode(d.periodSorts)), RankingSort.entries).ifEmpty { d.periodSorts },
        extras = decode(getString("extras", encode(d.extras)), RankingExtra.entries).let { chosen ->
            // 저장할 때 없던 항목(새로 생긴 갤 대문 등)은 끈 것이 아니라 기본값을 따른다.
            val known = decode(getString("extras_known", LEGACY_KNOWN_EXTRAS), RankingExtra.entries)
            RankingExtra.entries.filter { if (it in known) it in chosen else it in d.extras }
        },
        timeline = getBoolean("timeline", d.timeline),
        perDay = getBoolean("per_day", d.perDay)
    )
}

internal fun KeyValueStore.saveRankingOptions(options: RankingOptions) {
    putInt("top", options.top)
    putString("day_sorts", encode(options.daySorts))
    putString("period_sorts", encode(options.periodSorts))
    putString("extras", encode(options.extras))
    putString("extras_known", encode(RankingExtra.entries))
    putBoolean("timeline", options.timeline)
    putBoolean("per_day", options.perDay)
    flush()
}

/** 이 결과에서 고를 수 있는 기본 기준(기준 시트 '기본으로'). 다 빠지면 고를 수 있는 첫 기준(하나는 늘 고른다). */
internal fun defaultSorts(singleDay: Boolean, available: List<RankingSort>): List<RankingSort> =
    RankingOptions().sorts(singleDay).filter(available::contains).ifEmpty { available.take(1) }

/**
 * 이 결과에서 고친 [chosen]을 저장된 [saved]에 합친다. 이 결과에서 고를 수 없던 것(댓글을 건너뛴 결과의 댓글 기준 등)은
 * 저장된 그대로 둬, 다음 결과에서 다시 나온다.
 */
internal fun <T : Enum<T>> mergeChoice(saved: List<T>, chosen: List<T>, available: List<T>, entries: List<T>): List<T> =
    entries.filter { if (it in available) it in chosen else it in saved }

/** extras_known을 쓰기 전(갤 대문이 생기기 전)에 저장된 옵션이 알던 항목. */
private const val LEGACY_KNOWN_EXTRAS = "SUMMARY,AWARDS,POPULAR,KEYWORDS"

private fun encode(values: List<Enum<*>>) = values.joinToString(",") { it.name }

/** 이름이 바뀌었거나 없어진 값은 건너뛴다. 순서는 늘 [entries] 순서. */
private fun <T : Enum<T>> decode(value: String, entries: List<T>): List<T> {
    val names = value.split(",").toSet()
    return entries.filter { it.name in names }
}

/** 순위 칸 글자에서 저장할 순위 수. 비었거나 0이면 화면처럼 기본값(지우는 중이던 칸이 1위로 남지 않게). */
internal fun rankCountToSave(text: String): Int = text.toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_TOP

package com.dccleaner.app.ui.ranking

import com.dccleaner.app.ranking.RankingExtra
import com.dccleaner.app.ranking.RankingSort
import com.dccleaner.app.ui.screen.KeyValueStore
import kotlin.test.Test
import kotlin.test.assertEquals

class RankingOptionsTest {
    private class MapStore : KeyValueStore {
        val map = HashMap<String, Any>()
        override fun getString(key: String, default: String) = map[key] as? String ?: default
        override fun putString(key: String, value: String) { map[key] = value }
        override fun getInt(key: String, default: Int) = map[key] as? Int ?: default
        override fun putInt(key: String, value: Int) { map[key] = value }
        override fun getBoolean(key: String, default: Boolean) = map[key] as? Boolean ?: default
        override fun putBoolean(key: String, value: Boolean) { map[key] = value }
    }

    @Test fun defaultSortsFollowResultKindAndAvailability() {
        assertEquals(RankingSort.MAIN, defaultSorts(singleDay = true, RankingSort.entries))
        assertEquals(listOf(RankingSort.POST, RankingSort.COMMENT), defaultSorts(singleDay = false, RankingSort.entries))
        // 댓글을 건너뛴 결과는 고를 수 있는 기본만, 다 빠지면 고를 수 있는 첫 기준.
        val postsOnly = RankingSort.entries.filterNot { it.needsComments }
        assertEquals(listOf(RankingSort.POST), defaultSorts(singleDay = false, postsOnly))
        assertEquals(listOf(RankingSort.CONCEPT), defaultSorts(singleDay = false, listOf(RankingSort.CONCEPT)))
    }

    @Test fun quickPicksLeaveHiddenCoverAlone() {
        // 텍스트 보기: 대문은 숨어 있어 전체 선택·기본으로가 켜고 끄지 않는다.
        val available = RankingExtra.entries
        val offered = available - RankingExtra.COVER
        val current = listOf(RankingExtra.KEYWORDS)
        assertEquals(offered, mergeChoice(current, RankingExtra.entries, offered, available))
        assertEquals(listOf(RankingExtra.SUMMARY, RankingExtra.AWARDS), mergeChoice(current, RankingOptions().extras, offered, available))
        assertEquals(available, mergeChoice(listOf(RankingExtra.COVER), RankingExtra.entries, offered, available))
    }

    @Test fun emptyStoreGivesDefaults() = assertEquals(RankingOptions(), MapStore().loadRankingOptions())

    @Test fun savedOptionsComeBack() {
        val store = MapStore()
        val options = RankingOptions(top = 30, daySorts = listOf(RankingSort.CONCEPT, RankingSort.RATIO), periodSorts = listOf(RankingSort.POST),
            extras = emptyList(), timeline = false, perDay = true)
        store.saveRankingOptions(options)
        assertEquals(options, store.loadRankingOptions())
    }

    @Test fun unknownOrEmptySortsFallBackToDefault() {
        val store = MapStore().apply { putString("day_sorts", "GONE"); putString("period_sorts", "") }
        assertEquals(RankingOptions().daySorts, store.loadRankingOptions().daySorts)
        assertEquals(RankingOptions().periodSorts, store.loadRankingOptions().periodSorts)
    }

    @Test fun newExtrasFollowTheDefaultForOptionsSavedBeforeThem() {
        // 갤 대문이 생기기 전 판이 저장한 옵션: 그때 없던 대문은 꺼진 게 아니라 기본값(켜짐)을 따른다.
        val old = MapStore().apply { putString("extras", "SUMMARY") }
        assertEquals(listOf(RankingExtra.COVER, RankingExtra.SUMMARY), old.loadRankingOptions().extras)
        // 지금 판에서 대문을 끄고 저장했으면 꺼진 채로 온다.
        val now = MapStore().apply { saveRankingOptions(RankingOptions(extras = listOf(RankingExtra.SUMMARY))) }
        assertEquals(listOf(RankingExtra.SUMMARY), now.loadRankingOptions().extras)
    }

    @Test fun emptyOrZeroRankFieldSavesTheDefault() {
        assertEquals(DEFAULT_TOP, rankCountToSave(""))
        assertEquals(DEFAULT_TOP, rankCountToSave("0"))
        assertEquals(30, rankCountToSave("30"))
    }

    @Test fun choicesInSkippedResultKeepCommentSortsSaved() {
        // 댓글을 건너뛴 결과에서 글만 남겨도, 거기서 고를 수 없던 댓글·활동시간은 저장된 그대로 남는다.
        val available = RankingSort.entries.filter { !it.needsComments }
        assertEquals(listOf(RankingSort.TIME, RankingSort.POST, RankingSort.COMMENT),
            mergeChoice(RankingSort.MAIN, listOf(RankingSort.POST), available, RankingSort.entries))
        assertEquals(listOf(RankingSort.TIME, RankingSort.COMMENT, RankingSort.CONCEPT),
            mergeChoice(RankingSort.MAIN, listOf(RankingSort.CONCEPT), available, RankingSort.entries))
        assertEquals(listOf(RankingExtra.AWARDS), mergeChoice(listOf(RankingExtra.SUMMARY, RankingExtra.AWARDS), emptyList(),
            listOf(RankingExtra.SUMMARY), RankingExtra.entries))
    }
}

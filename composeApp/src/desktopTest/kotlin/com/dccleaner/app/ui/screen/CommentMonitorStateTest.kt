package com.dccleaner.app.ui.screen

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class MemoryStore : KeyValueStore {
    val values = mutableMapOf<String, Any>()
    override fun getString(key: String, default: String) = values[key] as? String ?: default
    override fun putString(key: String, value: String) { values[key] = value }
    override fun getInt(key: String, default: Int) = values[key] as? Int ?: default
    override fun putInt(key: String, value: Int) { values[key] = value }
    override fun getBoolean(key: String, default: Boolean) = values[key] as? Boolean ?: default
    override fun putBoolean(key: String, value: Boolean) { values[key] = value }
}

class CommentMonitorStateTest {
    private class Recorder {
        var started: Triple<List<String>, Int, Int>? = null
        var stops = 0
        val start: (List<String>, Int, Int) -> Unit = { k, i, m -> started = Triple(k, i, m) }
        val stop: () -> Unit = { started = null; stops++ }
    }

    @Test fun editsApplyRightAwayAndAnEmptyListStops() {
        val prefs = MemoryStore()
        val state = CommentMonitorState(prefs)
        val dc = Recorder()
        state.apply(dc.start, dc.stop)
        assertEquals(1, dc.stops) // 차단할 것이 없으면 꺼진 상태

        state.editKeywords("광고\n 광고 \n정규식:홍보\\d+\n정규식:[\n")
        state.editInterval("30")
        state.commitTimes()
        state.apply(dc.start, dc.stop)
        // 틀린 패턴 줄만 빼고 나머지로 지킨다.
        assertEquals("정규식:[", state.badKeyword)
        assertEquals(Triple(listOf("광고", "정규식:홍보\\d+"), 30, 10), dc.started)
        assertEquals(AppliedCommentCleaner(loadSavedCommentMonitor(prefs), 2, 0, 0), state.applied)
        // 다시 로그인해도 같은 규칙으로 켜진다.
        assertEquals(listOf("광고", "정규식:홍보\\d+"), loadSavedCommentMonitor(prefs).keywords)

        state.editKeywords("")
        state.apply(dc.start, dc.stop)
        assertNull(dc.started)
        assertEquals(emptyList(), loadSavedCommentMonitor(prefs).keywords)
    }

    @Test fun numbersSaveOnlyWhenLeavingTheFieldAndOnlyGoodOnes() {
        val prefs = MemoryStore()
        val state = CommentMonitorState(prefs)
        state.editInterval("3a0")
        // 고치는 도중에는 저장하지 않는다(60을 지우다 만 6으로 돌지 않게).
        assertEquals(60, loadSavedCommentMonitor(prefs).intervalSeconds)
        assertTrue(state.commitTimes())
        assertEquals(30, loadSavedCommentMonitor(prefs).intervalSeconds)
        assertEquals("30", CommentMonitorState(prefs).intervalSeconds)
        state.editInterval("3")
        state.editDuration("")
        assertTrue(state.badInterval)
        assertTrue(state.badDuration)
        assertFalse(state.commitTimes())
        assertEquals(30, loadSavedCommentMonitor(prefs).intervalSeconds)
        assertEquals(10, loadSavedCommentMonitor(prefs).monitorMinutes)
    }

    @Test fun patternsThatMatchEveryCommentAreSkipped() {
        // `광고|`를 치다 멈추면 모든 댓글에 맞는 패턴이 된다. 그런 줄은 건너뛴다.
        val state = CommentMonitorState(MemoryStore())
        state.editKeywords("광고\n정규식:광고|\n정규식:a*")
        assertEquals("정규식:광고|", state.badKeyword)
        assertEquals(1, state.keywordCount)
        assertEquals(2, state.skippedCount)
    }

    @Test fun oldSwitchOffMeansAnEmptyListOnce() {
        // 예전 판에서 꺼 두었거나 켠 적 없이 써 둔 단어로 업데이트하자마자 지우지 않는다.
        val off = MemoryStore().apply { putString("keywords", "광고"); putBoolean("enabled", false) }
        assertEquals(emptyList(), loadSavedCommentMonitor(off).keywords)
        assertEquals("", CommentMonitorState(off).keywords)
        val never = MemoryStore().apply { putString("keywords", "광고") }
        assertEquals(emptyList(), loadSavedCommentMonitor(never).keywords)
        val on = MemoryStore().apply { putString("keywords", "광고"); putBoolean("enabled", true) }
        assertEquals(listOf("광고"), loadSavedCommentMonitor(on).keywords)
        // 옮긴 뒤 새로 쓴 단어는 그대로 지킨다.
        CommentMonitorState(off).editKeywords("홍보")
        assertEquals(listOf("홍보"), loadSavedCommentMonitor(off).keywords)
    }

    @Test fun peopleAndDcconsGoIntoTheRuleListAndComeBackOnLogin() {
        val prefs = MemoryStore()
        val state = CommentMonitorState(prefs)
        val dc = Recorder()
        state.editPerson(0, "gallog.dcinside.com/ABC1234\n이상한 줄")
        state.editPerson(1, "ㅇㅇ(118.235)\n39.7.1.2")
        state.editPerson(2, "광고봇")
        state.blockDccon(BlockedDccon("aaa111", "리라"))
        state.blockDccon(BlockedDccon("aaa111", "리라"))
        state.blockPack(BlockedPack("167449", "정하연콘3", 0L, listOf("p1", "p2", "aaa111")))
        state.apply(dc.start, dc.stop)
        // 알아볼 수 없는 줄은 빼고 나머지는 지킨다.
        assertEquals(listOf("이상한 줄", null, null), state.badPeople)
        val rules = listOf("유저:abc1234", "유저:ㅇㅇ(118.235)", "IP:39.7", "닉:광고봇", "디시콘:aaa111", "디시콘:p1", "디시콘:p2")
        assertEquals(rules, dc.started?.first)
        assertEquals(state.people, CommentMonitorState(prefs).people)
        assertEquals(rules, loadSavedCommentMonitor(prefs).keywords)
        assertEquals(state.packs, CommentMonitorState(prefs).packs)
        assertEquals(state.dccons, CommentMonitorState(prefs).dccons)
        assertEquals(AppliedCommentCleaner(loadSavedCommentMonitor(prefs), 0, 4, 2), state.applied)
    }

    @Test fun wordLinesWithRulePrefixesStayWords() {
        // 단어 칸에 "닉:"·"유저:"·"IP:"·"디시콘:"으로 시작하는 줄을 써도 사람·디시콘 규칙이 되지 않고 그 글자를 찾는다. "정규식:"만 따로.
        val rules = commentCleanerRules("닉:광고봇\n유저:abc1234\nIP:39.7\n디시콘:aaa111\n단어:x\n정규식:홍보\\d+\n광고",
            listOf("", "", ""), emptyList(), emptyList())
        val split = com.dccleaner.app.network.CommentRules(rules)
        fun comment(text: String, id: String = "", nick: String = "", ip: String = "", con: String? = null) =
            com.dccleaner.app.network.MonitoredPostComment("1", text, id, nick, ip, listOfNotNull(con?.let { com.dccleaner.app.network.DcconRef(it) }))
        assertFalse(split.matches(comment("안녕", nick = "광고봇")))
        assertFalse(split.matches(comment("안녕", id = "abc1234")))
        assertFalse(split.matches(comment("안녕", nick = "ㅇㅇ", ip = "39.7")))
        assertFalse(split.matches(comment("", con = "aaa111")))
        assertTrue(split.matches(comment("저는 닉:광고봇 입니다")))
        assertTrue(split.matches(comment("단어:x")))
        assertFalse(split.matches(comment("x")))
        assertTrue(split.matches(comment("홍보12")))
        assertTrue(split.matches(comment("광고")))
    }

    @Test fun blockedListsSurviveOddNames() {
        val dccons = listOf(BlockedDccon("a", "탭\t줄\n바꿈"))
        assertEquals(listOf(BlockedDccon("a", "탭 줄 바꿈")), decodeDccons(encodeDccons(dccons)))
        val packs = listOf(BlockedPack("1", "팩", 5L, listOf("x", "y")))
        assertEquals(packs, decodePacks(encodePacks(packs)))
        assertTrue(BlockedPack("1", "팩", 0L, listOf("x")).stale(24 * 60 * 60_000L))
        assertFalse(BlockedPack("1", "팩", 0L, listOf("x")).stale(60_000L))
    }

    @Test fun pickerShowsMostReceivedDcconsFirst() {
        fun c(vararg paths: String) = com.dccleaner.app.network.MonitoredPostComment("1", "", dccons = paths.map { com.dccleaner.app.network.DcconRef(it, "콘$it") })
        val received = receivedDccons(listOf(c("a"), c("b", "b"), c("a", "b"), c("c")))
        assertEquals(listOf("b" to 3, "a" to 2, "c" to 1), received.map { it.path to it.count })
        assertEquals("콘b", received.first().alt)
    }

    @Test fun refreshingAPackNeverBringsBackOneTheUserRemoved() {
        val state = CommentMonitorState(MemoryStore())
        val old = BlockedPack("1", "팩", 0L, listOf("a"))
        state.blockPack(old)
        state.unblockPack("1") // 새로 받는 사이 사용자가 지움
        state.refreshPack(old, com.dccleaner.app.network.DcconPackage("1", "팩", listOf("a", "b")), 10L)
        assertTrue(state.packs.isEmpty())

        state.blockPack(old)
        state.refreshPack(old, null, 10L) // 못 받으면 콘은 두고 하루 뒤 다시
        assertEquals(listOf(old.copy(fetchedAt = 10L)), state.packs)
        state.refreshPack(old, com.dccleaner.app.network.DcconPackage("2", "다른 팩", listOf("z")), 20L) // 엉뚱한 팩은 받지 않음
        assertEquals(listOf("a"), state.packs.single().paths)
        state.refreshPack(old, com.dccleaner.app.network.DcconPackage("1", "팩", listOf("a", "b")), 30L)
        assertEquals(listOf("a", "b"), state.packs.single().paths)
    }
}

package com.dccleaner.app.ui.screen

import com.dccleaner.app.network.CommentRules
import com.dccleaner.app.network.MonitoredPostComment
import com.dccleaner.app.remote.parseTubeomDcAppList
import com.dccleaner.app.remote.parseTubeomList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class TubeomStore : KeyValueStore {
    val values = mutableMapOf<String, Any>()
    override fun getString(key: String, default: String) = values[key] as? String ?: default
    override fun putString(key: String, value: String) { values[key] = value }
    override fun getInt(key: String, default: Int) = values[key] as? Int ?: default
    override fun putInt(key: String, value: Int) { values[key] = value }
    override fun getBoolean(key: String, default: Boolean) = values[key] as? Boolean ?: default
    override fun putBoolean(key: String, value: Boolean) { values[key] = value }
}

class TubeomListTest {
    @Test fun parseDropsShortAndMultiLineSentences() {
        val list = parseTubeomList("""{"updated":"2026-12-20","sentences":["투표거부해라 낄낄 ^^","ㅋㅋ","투표 거부","투표안함","둘\n줄은 안 됨","투표거부해라 낄낄 ^^"," 정규식:투표는 범죄다 "]}""")
        assertEquals(listOf("투표거부해라 낄낄 ^^", "투표 거부", "정규식:투표는 범죄다"), list)
        assertNull(parseTubeomList("""{"sentences":["짧음"]}"""))
        assertNull(parseTubeomList("<html>"))
    }

    @Test fun dcAppListKeepsShortWordsButNotMultiLine() {
        val text = """{"sentences":["투표거부해라 낄낄 ^^"],"dcapp":["투표","투 범","투표","둘\n줄"," "]}"""
        assertEquals(listOf("투표", "투 범"), parseTubeomDcAppList(text))
        assertNull(parseTubeomDcAppList("""{"sentences":["투표거부해라 낄낄 ^^"]}"""))
    }

    @Test fun sentencesCountOnlyWhileSwitchedOnAndMatchLiterally() {
        val prefs = TubeomStore()
        val state = CommentMonitorState(prefs)
        state.storeTubeom(listOf("다 집어치고 투표거부해라", "정규식:투표는 범죄다"), now = 1_000L)
        assertTrue(loadSavedCommentMonitor(prefs).keywords.isEmpty()) // 꺼 두면 받아 둔 목록도 안 쓴다

        state.switchTubeom(true)
        val rules = CommentRules(loadSavedCommentMonitor(prefs).keywords)
        fun comment(text: String) = MonitoredPostComment(id = "1", content = text, nick = "ㅇㅇ", ip = "1.2")
        assertTrue(rules.matches(comment("경제 얘기... 다 집어치고 투표거부해라!! 낄낄")))
        // "정규식:"으로 시작하는 문장도 패턴이 아니라 글자 그대로 찾는다.
        assertTrue(rules.matches(comment("정규식:투표는 범죄다")))
        assertFalse(rules.matches(comment("투표는 범죄다")))
        assertFalse(rules.matches(comment("다들 투표하고 왔냐")))

        val dc = mutableListOf<List<String>>()
        state.apply({ k, _, _ -> dc += k }, {})
        assertEquals(2, state.applied?.tubeom)
    }

    @Test fun refreshIsDueDailyAndAFailedFetchKeepsTheList() {
        val prefs = TubeomStore()
        val state = CommentMonitorState(prefs)
        assertFalse(state.tubeomDue(0)) // 꺼져 있으면 받지 않는다
        state.switchTubeom(true)
        assertTrue(state.tubeomDue(0)) // 켰는데 목록이 없으면 바로

        state.storeTubeom(null, now = 5_000L)
        assertTrue(state.tubeomDue(5_000L)) // 못 받았고 가진 것도 없으면 다음에 다시

        state.storeTubeom(listOf("다 집어치고 투표거부해라"), now = 10_000L)
        assertFalse(state.tubeomDue(10_000L + 60_000L))
        state.storeTubeom(null, now = 10_000L + 24 * 60 * 60_000L)
        assertEquals(listOf("다 집어치고 투표거부해라"), CommentMonitorState(prefs).tubeomList)
        assertFalse(state.tubeomDue(10_000L + 24 * 60 * 60_000L + 1))
    }
}

package com.dccleaner.app.ui.screen

import kotlin.test.Test
import kotlin.test.assertEquals

class FastDeletedTallyTest {
    private val login = Any()

    @Test
    fun aJobAlreadyRunningWhenTheAppOpensCountsOnlyWhatItDeletesAfterwards() {
        // 앱을 다시 켜니 작업이 이미 500개 지웠다: 그 500개는 로그인 때 받은 수에 빠져 있다.
        var t = tallyFastDeleted(null, login, "j1", 500)
        t = tallyFastDeleted(t, login, "j1", 800)
        assertEquals(300L, t.unreflected)
    }

    @Test
    fun jobsStartedAfterTheLoginCountInFullAndAddUp() {
        var t = tallyFastDeleted(null, login, null, 0)
        t = tallyFastDeleted(t, login, "j1", 100)
        t = tallyFastDeleted(t, login, "j1", 400)
        // 새로고침을 못 한 채 다음 작업이 이어져도 앞 작업 몫을 덮어쓰지 않는다.
        t = tallyFastDeleted(t, login, "j2", 50)
        t = tallyFastDeleted(t, login, "j2", 200)
        assertEquals(600L, t.unreflected)
        // 작업 기록을 잠깐 못 읽어도(null) 그대로.
        assertEquals(600L, tallyFastDeleted(t, login, null, 0).unreflected)
    }

    @Test
    fun newLoginInfoStartsOver() {
        var t = tallyFastDeleted(null, login, "j1", 0)
        t = tallyFastDeleted(t, login, "j1", 400)
        val refreshed = Any()
        t = tallyFastDeleted(t, refreshed, "j1", 400)
        assertEquals(0L, t.unreflected)
        assertEquals(100L, tallyFastDeleted(t, refreshed, "j1", 500).unreflected)
    }
}

package com.dccleaner.app.runtime

import com.dccleaner.app.ui.screen.COMMENT_CLEANER_TAB
import com.dccleaner.app.ui.screen.GUESTBOOK_TAB
import com.dccleaner.app.ui.screen.RANKING_TAB
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScreenInViewTest {
    private fun screens(tab: Int, loggedIn: Boolean = true, delete: Boolean = false, guestbook: Boolean = false, proxy: Boolean = false) =
        screensInView(loggedIn, tab, delete, guestbook, proxy)

    @AfterTest fun reset() {
        ScreenInView.foreground = false
        ScreenInView.screens = emptySet()
        ScreenInView.chargeDialogShown = false
    }

    @Test fun eachTabShowsOnlyItsOwnWork() {
        assertEquals(setOf(NoticeScreen.CLEANER, NoticeScreen.FAST_DELETE), screens(0))
        assertEquals(setOf(NoticeScreen.GUESTBOOK), screens(GUESTBOOK_TAB))
        assertEquals(setOf(NoticeScreen.RANKING), screens(RANKING_TAB))
        assertEquals(setOf(NoticeScreen.CHARGE), screens(3))
        assertEquals(setOf(NoticeScreen.COMMENT_CLEANER), screens(COMMENT_CLEANER_TAB))
        assertEquals(emptySet(), screens(4))   // 더보기 목록은 아무 일도 보여 주지 않는다
    }

    @Test fun progressWindowsCountOnAnyTab() {
        // 갤창랭킹을 보다가도 삭제 진행 창이 떠 있으면 삭제 알림은 필요 없다. 캡챠는 진행 창이 보여 준다.
        assertEquals(setOf(NoticeScreen.RANKING, NoticeScreen.CLEANER), screens(RANKING_TAB, delete = true))
        assertEquals(setOf(NoticeScreen.GUESTBOOK), screens(4, guestbook = true))
        assertEquals(setOf(NoticeScreen.FAST_DELETE), screens(3, loggedIn = false, proxy = true))
    }

    @Test fun loginScreenShowsNoTab() = assertEquals(emptySet(), screens(0, loggedIn = false))

    @Test fun nothingIsShowingWhenTheAppIsInTheBackground() {
        ScreenInView.screens = screens(RANKING_TAB)
        ScreenInView.foreground = true
        assertTrue(ScreenInView.showing(NoticeScreen.RANKING))
        assertFalse(ScreenInView.showing(NoticeScreen.CLEANER))
        ScreenInView.foreground = false
        assertFalse(ScreenInView.showing(NoticeScreen.RANKING))
    }

    @Test fun chargeRequestDialogCountsAsTheChargeScreenOnAnyTab() {
        // 클리너 탭 위에 신청 창이 떠 있으면 창이 단계를 보여 주므로 충전 알림은 필요 없다.
        ScreenInView.screens = screens(0)
        ScreenInView.foreground = true
        assertFalse(ScreenInView.showing(NoticeScreen.CHARGE))
        ScreenInView.chargeDialogShown = true
        assertTrue(ScreenInView.showing(NoticeScreen.CHARGE))
        assertFalse(ScreenInView.showing(NoticeScreen.RANKING))
        ScreenInView.foreground = false
        assertFalse(ScreenInView.showing(NoticeScreen.CHARGE))
    }
}

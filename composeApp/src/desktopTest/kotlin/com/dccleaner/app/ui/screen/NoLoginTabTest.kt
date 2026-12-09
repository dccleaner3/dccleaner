package com.dccleaner.app.ui.screen

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 로그인 여부·탭 값으로 보일 화면과 뒤로 갈 곳을 정한다(로그인 없이 쓰는 갤창랭킹·반고닉 글 찾기). */
class NoLoginTabTest {
    @Test fun loggedOutShowsOnlyNoLoginSubpages() {
        assertEquals(RANKING_TAB, visibleTab(loggedIn = false, deleteBlocksScreen = false, tab = RANKING_TAB))
        assertEquals(USER_POSTS_TAB, visibleTab(false, false, USER_POSTS_TAB))
        // 그 밖의 탭 값(알림으로 바뀐 충전·댓글 자동 정리 등)은 로그인 화면.
        listOf(0, GUESTBOOK_TAB, COMMENT_CLEANER_TAB, 3, MORE_TAB).forEach { assertNull(visibleTab(false, false, it)) }
    }

    @Test fun loggedInShowsEveryTab() =
        (0..USER_POSTS_TAB).forEach { assertEquals(it, visibleTab(loggedIn = true, deleteBlocksScreen = false, tab = it)) }

    @Test fun deleteScreenHidesEveryTab() {
        assertNull(visibleTab(loggedIn = false, deleteBlocksScreen = true, tab = RANKING_TAB))
        assertNull(visibleTab(loggedIn = true, deleteBlocksScreen = true, tab = RANKING_TAB))
    }

    @Test fun backGoesToLoginScreenWhenLoggedOutAndToMoreWhenLoggedIn() {
        // 로그인 전: 갤창랭킹·반고닉 → 로그인 화면(클리너 탭 값 0, 로그인하면 클리너 탭부터).
        assertEquals(0, backTab(loggedIn = false, deleteBlocksScreen = false, tab = RANKING_TAB))
        assertEquals(0, backTab(false, false, USER_POSTS_TAB))
        assertNull(backTab(false, false, 0))   // 로그인 화면에서는 앱 기본 동작(나가기)
        assertNull(backTab(false, false, GUESTBOOK_TAB))
        // 로그인 뒤: 더보기 안 화면 → 더보기, 아래 탭은 뒤로 갈 곳 없음.
        MORE_SUBPAGES.forEach { assertEquals(MORE_TAB, backTab(true, false, it)) }
        listOf(0, 3, MORE_TAB).forEach { assertNull(backTab(true, false, it)) }
        // "삭제 작업" 화면은 뒤의 탭을 바꾸지 않는다.
        assertNull(backTab(true, true, RANKING_TAB))
        assertNull(backTab(false, true, RANKING_TAB))
    }
}

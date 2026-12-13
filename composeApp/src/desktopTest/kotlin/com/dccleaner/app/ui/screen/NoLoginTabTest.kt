package com.dccleaner.app.ui.screen

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 로그인 여부·탭 값으로 보일 화면과 뒤로 갈 곳을 정한다(로그인 없이 쓰는 갤창랭킹·반고닉 글 찾기). */
class NoLoginTabTest {
    @Test fun loggedOutShowsOnlyNoLoginSubpages() {
        assertEquals(RANKING_TAB, visibleTab(loggedIn = false, deleteBlocksScreen = false, tab = RANKING_TAB))
        assertEquals(USER_POSTS_TAB, visibleTab(false, false, USER_POSTS_TAB))
        // 리캡도 로그인 없이(갤로그 주소를 넣어) 만든다(사용자 2026-12-13).
        assertEquals(RECAP_TAB, visibleTab(false, false, RECAP_TAB))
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
        assertEquals(0, backTab(false, false, RECAP_TAB))
        assertNull(backTab(false, false, 0))   // 로그인 화면에서는 앱 기본 동작(나가기)
        assertNull(backTab(false, false, GUESTBOOK_TAB))
        // 로그인 뒤: 더보기 안 화면 → 더보기, 아래 탭은 뒤로 갈 곳 없음.
        MORE_SUBPAGES.forEach { assertEquals(MORE_TAB, backTab(true, false, it)) }
        listOf(0, 3, MORE_TAB).forEach { assertNull(backTab(true, false, it)) }
        // "삭제 작업" 화면은 뒤의 탭을 바꾸지 않는다.
        assertNull(backTab(true, true, RANKING_TAB))
        assertNull(backTab(false, true, RANKING_TAB))
    }

    @Test fun loginFromRecapReturnsToRecap() {
        // 리캡의 "로그인하고 만들기" → 로그인 화면(탭 값 0)에 있는 동안은 남고, 로그인하면 리캡을 열고 지운다.
        assertEquals(true to null, recapLoginReturnStep(pending = true, loggedIn = false, tab = 0))
        assertEquals(false to RECAP_TAB, recapLoginReturnStep(pending = true, loggedIn = true, tab = 0))
        // 로그인 화면 뒤로 가기는 리캡으로(로그인 전 리캡 화면에 오면 표시가 지워진다).
        assertEquals(RECAP_TAB, backTab(loggedIn = false, deleteBlocksScreen = false, tab = 0, recapReturn = true))
        assertEquals(false to null, recapLoginReturnStep(pending = true, loggedIn = false, tab = RECAP_TAB))
    }

    @Test fun leavingTheLoginScreenForgetsTheRecapReturn() {
        // 다른 타일(갤창랭킹·반고닉)이나 알림으로 로그인 화면을 떠나면 지운다 → 다음 로그인은 평소처럼 클리너 탭.
        listOf(RANKING_TAB, USER_POSTS_TAB, 3).forEach { assertEquals(false to null, recapLoginReturnStep(true, false, it)) }
        // 표시가 없으면 로그인해도 탭을 바꾸지 않는다(로그인 화면은 클리너 탭 값이라 클리너가 열린다).
        assertEquals(false to null, recapLoginReturnStep(pending = false, loggedIn = true, tab = 0))
        assertEquals(false to null, recapLoginReturnStep(pending = false, loggedIn = false, tab = 0))
        // 표시가 없으면 로그인 화면 뒤로 가기는 예전처럼 앱 기본 동작, 로그인 뒤·삭제 작업 화면에는 표시가 영향이 없다.
        assertNull(backTab(false, false, 0, recapReturn = false))
        assertNull(backTab(loggedIn = true, deleteBlocksScreen = false, tab = 0, recapReturn = true))
        assertNull(backTab(loggedIn = false, deleteBlocksScreen = true, tab = 0, recapReturn = true))
        // 로그인 전 리캡 화면 자체의 뒤로 가기는 그대로 로그인 화면.
        assertEquals(0, backTab(false, false, RECAP_TAB, recapReturn = true))
    }
}

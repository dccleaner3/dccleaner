package com.dccleaner.app.model

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UserInfoTest {
    @Test
    fun countsAreUnknownWhenUnreadOrFilledWithTheZeroFallback() {
        assertTrue(UserInfo("닉", "0", "0", "id1").countsKnown())
        assertTrue(UserInfo("닉", "12", "3", "id1").countsKnown())
        assertFalse(UserInfo("", "", "", "id1").countsKnown())
        // 앱이 두 번 못 읽었을 때 채우는 값(pickUserInfo 마지막 줄).
        assertFalse(UserInfo(nickname = "", article_num = "0", comment_num = "0", userId = "id1").countsKnown())
    }
}

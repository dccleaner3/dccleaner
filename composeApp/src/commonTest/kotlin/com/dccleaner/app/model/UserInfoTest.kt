package com.dccleaner.app.model

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UserInfoTest {
    @Test
    fun countsAreUnknownWhenEitherIsUnread() {
        assertTrue(UserInfo("닉", "0", "0", "id1").countsKnown())
        assertTrue(UserInfo("닉", "12", "3", "id1").countsKnown())
        assertFalse(UserInfo("", "", "", "id1").countsKnown())
        assertFalse(UserInfo("닉", "12", "", "id1").countsKnown())
    }
}

package com.dccleaner.app.platform

import kotlin.test.Test
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class PlatformWasmTest {
    // 충전 신청 요청 ID는 서버 uuid 열로 들어간다.
    @Test fun taskIdsAreUuids() {
        val a = generateDeleteTaskId()
        val b = generateDeleteTaskId()
        val uuid = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
        assertTrue(uuid.matches(a), a)
        assertNotEquals(a, b)
    }
}

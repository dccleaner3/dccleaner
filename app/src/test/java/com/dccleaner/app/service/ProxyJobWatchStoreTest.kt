package com.dccleaner.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProxyJobWatchStoreTest {
    @Test fun readsEveryWatchedJobWithItsAccount() {
        val stored = mapOf(
            "watch:job-a" to "alice", "watch:job-b" to "", "restricted:job-a" to setOf("tft"), "job_id" to "old"
        )
        assertEquals(mapOf("job-a" to "alice", "job-b" to null), watchedJobs(stored))
    }

    @Test fun movesTheOldSingleJobOver() {
        assertNull(legacyWatch(mapOf("watch:job-a" to "alice")))
        assertEquals(Triple("old", "bob", setOf("tft")),
            legacyWatch(mapOf("job_id" to "old", "account_id" to "bob", "restricted_notified" to setOf("tft"))))
        assertEquals(Triple("old", null, emptySet<String>()), legacyWatch(mapOf("job_id" to "old")))
    }

    @Test fun finishedNoticesOfDifferentJobsDoNotShareANumber() {
        val a = proxyFinishedNotificationId("3f1c2a9e-0000-4000-8000-000000000001")
        val b = proxyFinishedNotificationId("3f1c2a9e-0000-4000-8000-000000000002")
        assertNotEquals(a, b)
        assertEquals(a, proxyFinishedNotificationId("3f1c2a9e-0000-4000-8000-000000000001"))
        // 다른 알림(고정 번호 1~11·4,301~4,312, 중단 알림 10,000~1,000,009,999)과 겹치지 않는다.
        listOf(a, b, proxyFinishedNotificationId(""), proxyFinishedNotificationId("x".repeat(40)))
            .forEach { assertTrue(it in 1_100_000_000..2_099_999_999) }
    }
}

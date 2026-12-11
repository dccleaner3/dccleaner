package com.dccleaner.app.update

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReleaseRecheckTest {
    @Test
    fun checksFirstTimeThenOnlyAfterAnHour() {
        assertTrue(ReleaseVersionChecker.shouldRecheck(null, 1_000))
        assertFalse(ReleaseVersionChecker.shouldRecheck(0, ReleaseVersionChecker.RECHECK_MILLIS - 1))
        assertTrue(ReleaseVersionChecker.shouldRecheck(0, ReleaseVersionChecker.RECHECK_MILLIS))
    }
}

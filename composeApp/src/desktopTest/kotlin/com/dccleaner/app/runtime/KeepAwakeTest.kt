package com.dccleaner.app.runtime

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class KeepAwakeTest {
    @AfterTest fun reset() { KeepAwake.platform = null }

    @Test fun firstHoldStartsAndLastCloseStopsOnce() {
        var starts = 0
        var stops = 0
        KeepAwake.platform = { starts++; AutoCloseable { stops++ } }
        val a = KeepAwake.hold()
        val b = KeepAwake.hold()
        assertEquals(1, starts)
        a.close(); a.close()
        assertEquals(0, stops)
        b.close()
        assertEquals(1, stops)
        KeepAwake.hold().close()
        assertEquals(2, starts)
        assertEquals(2, stops)
    }

    @Test fun failingPlatformIsIgnored() {
        KeepAwake.platform = { error("no caffeinate") }
        KeepAwake.hold().close()
    }
}

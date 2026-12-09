package com.dccleaner.app.service

import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SessionToAdoptTest {
    private class Session(var userId: String)

    @Test fun nothingRunningShowsLogin() {
        assertNull(sessionToAdopt<Session>(null, Session::userId))
    }

    @Test fun loggedOutSessionShowsLogin() {
        assertNull(sessionToAdopt(Session(""), Session::userId))
        assertNull(sessionToAdopt(Session("  "), Session::userId))
    }

    @Test fun loggedInSessionIsAdoptedAsTheSameObject() {
        val running = Session("abc")
        assertSame(running, sessionToAdopt(running, Session::userId))
    }
}

package com.dccleaner.app.recap

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** 다시 로그인했을 때 리캡을 남길지(같은 계정) 지울지(다른 계정·로그인 풀림 실패). */
class MyRecapKeepTest {
    private val year = LocalDate(2026, 1, 1)
    private val done = MyRecapState.Done("alice", buildMyRecap(emptyList(), emptyList(), year, year.plus(364, DateTimeUnit.DAY)), run = 1)

    @AfterTest fun reset() = MyRecapRunner.cancel()

    /** 확인 창이 떠 있는 사이 다 읽었으면 "그만 읽기"가 다 읽은 리캡을 지우지 않는다. */
    @Test fun stopFillLeavesAFinishedRecapAlone() {
        MyRecapRunner.setStateForTest(done)
        MyRecapRunner.stopFill()
        assertEquals(done, MyRecapRunner.state.value)
        assertEquals(false, recapCanStopFill(done))
        assertEquals(false, recapCanStopFill(MyRecapState.Loading("alice", posts = true, reached = null, found = 0)))
        assertEquals(true, recapCanStopFill(MyRecapState.Loading("alice", posts = true, reached = null, found = 0, quick = done.recap)))
    }

    @Test fun keepsTheFinishedRecapForTheSameAccount() {
        MyRecapRunner.setStateForTest(done)
        MyRecapRunner.keepOnlyFor("ALICE")
        assertEquals(done, MyRecapRunner.state.value)
    }

    @Test fun clearsAnotherAccountsRecap() {
        MyRecapRunner.setStateForTest(done)
        MyRecapRunner.keepOnlyFor("bob")
        assertIs<MyRecapState.Idle>(MyRecapRunner.state.value)
    }

    @Test fun clearsTheLoginExpiredFailureEvenForTheSameAccount() {
        MyRecapRunner.setStateForTest(MyRecapState.Failed("alice", "로그인이 풀렸어요", loginExpired = true))
        MyRecapRunner.keepOnlyFor("alice")
        assertIs<MyRecapState.Idle>(MyRecapRunner.state.value)
    }

    @Test fun keepsOtherFailuresForTheSameAccount() {
        val failed = MyRecapState.Failed("alice", "갤로그 목록을 불러오지 못했어요")
        MyRecapRunner.setStateForTest(failed)
        MyRecapRunner.keepOnlyFor("alice")
        assertEquals(failed, MyRecapRunner.state.value)
    }

    @Test fun leavesEverythingWhenTheIdIsUnknown() {
        MyRecapRunner.setStateForTest(done)
        MyRecapRunner.keepOnlyFor("")
        assertEquals(done, MyRecapRunner.state.value)
    }

    @Test fun shortNameKeepsGalleriesAlreadyEndingInGal() {
        assertEquals("만갤 (마이너)", galleryShortName("만갤 (마이너)"))
    }
}

package com.dccleaner.app.recap

import com.dccleaner.app.ui.recap.recapEstimateLine
import com.dccleaner.app.ui.recap.recapYearLabel
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class MyRecapLinesTest {
    @Test
    fun progressSplitsByPostWeight() {
        val from = LocalDate.of(2026, 1, 1)
        val to = LocalDate.of(2026, 12, 31)
        assertEquals(0f, recapProgress(MyRecapState.Loading("u", posts = true, reached = null, found = 0), from, to))
        assertEquals(0.5f, recapProgress(MyRecapState.Loading("u", posts = true, reached = LocalDate.of(2026, 1, 1), found = 0), from, to))
        assertEquals(1f, recapProgress(MyRecapState.Loading("u", posts = false, reached = LocalDate.of(2025, 6, 1), found = 0), from, to))
        // 글이 적은 계정은 글 목록이 막대의 앞 조금만 차지한다.
        val w = recapPostWeight(1_000, 5_000)
        assertEquals(51f / (51f + 251f), w)
        assertEquals(0.05f, recapPostWeight(0, 50_000))
        assertEquals(w, recapProgress(MyRecapState.Loading("u", posts = false, reached = to, found = 0, postWeight = w), from, to))
        assertEquals(0.5f, recapPostWeight(0, 0))
        // 1월에 보는 지난해 리캡: 새해 줄(1월 3일)은 아직 0, 지난해 7월 2일이면 4분의 1쯤(글 목록이 절반).
        val (lf, lt) = recapRange(LocalDate.of(2027, 1, 5))
        assertEquals(0f, recapProgress(MyRecapState.Loading("u", posts = true, reached = LocalDate.of(2027, 1, 3), found = 0), lf, lt))
        assertEquals(0.25f, recapProgress(MyRecapState.Loading("u", posts = true, reached = LocalDate.of(2026, 7, 2), found = 0), lf, lt), 0.01f)
    }

    @Test
    fun periodAndYear() {
        // 12월 1일~1월 10일에만 입구가 보인다.
        assertEquals(false, recapOpen(LocalDate.of(2026, 11, 30)))
        assertEquals(true, recapOpen(LocalDate.of(2026, 12, 1)))
        assertEquals(true, recapOpen(LocalDate.of(2026, 12, 31)))
        assertEquals(true, recapOpen(LocalDate.of(2027, 1, 1)))
        assertEquals(true, recapOpen(LocalDate.of(2027, 1, 10)))
        assertEquals(false, recapOpen(LocalDate.of(2027, 1, 11)))
        assertEquals(false, recapOpen(LocalDate.of(2026, 6, 1)))
        // 12월엔 올해 1월 1일~오늘, 1월 1~10일엔 지난해 1년.
        assertEquals(LocalDate.of(2026, 1, 1) to LocalDate.of(2026, 12, 1), recapRange(LocalDate.of(2026, 12, 1)))
        assertEquals(LocalDate.of(2026, 1, 1) to LocalDate.of(2026, 12, 31), recapRange(LocalDate.of(2027, 1, 1)))
        assertEquals(LocalDate.of(2026, 1, 1) to LocalDate.of(2026, 12, 31), recapRange(LocalDate.of(2027, 1, 10)))
        assertEquals(LocalDate.of(2027, 1, 1) to LocalDate.of(2027, 1, 11), recapRange(LocalDate.of(2027, 1, 11)))
        assertEquals("올해", recapYearLabel(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 8)))
        assertEquals("2026년", recapYearLabel(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 3)))
    }

    @Test
    fun estimateBeforeStart() {
        assertEquals(null, recapEstimateLine(0, 0))
        assertEquals("1분 안에 끝나요", recapEstimateLine(10, 20))
        // 3,812글 + 15,204댓글 → 191 + 761 + 2쪽 × 1.3초 ≈ 1,238초 → 21분.
        assertEquals("길어도 21분 걸려요", recapEstimateLine(3_812, 15_204))
    }

    @Test
    fun notificationTextFollowsTheScreen() {
        val today = LocalDate.of(2026, 12, 31)
        val reading = recapProgressNotice(MyRecapState.Loading("u", posts = true, reached = LocalDate.of(2026, 9, 3), found = 1_234), today)
        assertEquals("글 읽는 중 · 9월 3일까지 · 남은 시간 계산 중…", reading.text)
        assertEquals(16, reading.percent)
        assertEquals("댓글 읽는 중 · 9월 3일까지 · 약 3분 남았어요",
            recapProgressNotice(MyRecapState.Loading("u", posts = false, reached = LocalDate.of(2026, 9, 3), found = 1, etaSeconds = 150), today).text)
        // 기다리는 동안·날짜를 모를 때는 움직이는 막대, 상태가 바뀌면 바로 다시 그리도록 stage가 다르다.
        val waiting = recapProgressNotice(MyRecapState.Loading("u", posts = false, reached = LocalDate.of(2026, 4, 1), found = 9, waiting = true), today)
        assertEquals(null, waiting.percent)
        assertEquals("삭제·방명록이 끝나면 이어서 읽어요", waiting.text)
        assertEquals(null, recapProgressNotice(MyRecapState.Loading("u", posts = true, reached = null, found = 0), today).percent)
        assert(reading.stage != waiting.stage)

        val from = LocalDate.of(2026, 1, 1)
        assertEquals("내 디시 리캡이 완성됐어요" to "2026년 글·댓글 1개 · 눌러서 보기",
            recapResultNotice(MyRecapState.Done("u", buildMyRecap(listOf(RecapEntry(from, "a")), emptyList(), from, today))))
        assertEquals("2026년에 남아 있는 글·댓글이 없어요", recapResultNotice(MyRecapState.Done("u", buildMyRecap(emptyList(), emptyList(), from, today)))?.second)
        assertEquals("리캡을 만들지 못했어요" to "x", recapResultNotice(MyRecapState.Failed("u", "x")))
        assertEquals(null, recapResultNotice(MyRecapState.Idle))
    }

    @Test
    fun recapScreenCountsAsSeen() {
        assertEquals(setOf(com.dccleaner.app.runtime.NoticeScreen.RECAP),
            com.dccleaner.app.runtime.screensInView(com.dccleaner.app.ui.screen.RECAP_TAB, false, false, false))
        assertEquals(com.dccleaner.app.ui.screen.RECAP_TAB, com.dccleaner.app.runtime.tabOf(com.dccleaner.app.runtime.NoticeScreen.RECAP))
    }
}

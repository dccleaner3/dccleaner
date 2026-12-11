package com.dccleaner.app.recap

import com.dccleaner.app.ui.recap.RecapTimer
import com.dccleaner.app.ui.recap.StoryKind
import com.dccleaner.app.ui.recap.recapTimerStep
import com.dccleaner.app.ui.recap.recapDurationText
import com.dccleaner.app.ui.recap.recapFillNote
import com.dccleaner.app.ui.recap.recapFillTitle
import com.dccleaner.app.ui.recap.recapFillPaused
import com.dccleaner.app.ui.recap.recapLockStatus
import com.dccleaner.app.ui.recap.recapLockText
import com.dccleaner.app.ui.recap.recapWordsLayout
import com.dccleaner.app.ui.recap.recapRemakeWarning
import com.dccleaner.app.ui.recap.recapUnlockText
import com.dccleaner.app.ui.recap.storyOrder
import com.dccleaner.app.ui.recap.recapYearLabel
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
    fun detailEstimate() {
        assertEquals(null, recapDurationText(recapEstimateSeconds(0, 0)))
        assertEquals("1분 안", recapDurationText(recapEstimateSeconds(10, 20)))
        // 3,812글 + 15,204댓글 → 191 + 761 + 2쪽 × 1.35초(갤로그 1.3초마다 하나) ≈ 1,288초 → 22분.
        assertEquals("약 22분", recapDurationText(recapEstimateSeconds(3_812, 15_204)))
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

    @Test
    fun storyOrderIsAlwaysTheFullOrder() {
        val all = StoryKind.entries.toSet() - StoryKind.LOCKED
        // 다 읽은 직후·다시 보기·처음부터 자세한 리캡 모두 같은 전체 순서(자료 있는 장만, 많으면 11장, 사용자 2026-12-10).
        // 2026-12-10 재구성: 총량 → 잔디가 맨 앞, 갤러리 이동은 갤 카드 안, 댓글 습관은 "올해의 숫자들" 표, 자주 쓴 말은 칭호 바로 앞.
        assertEquals(listOf(StoryKind.TOTAL, StoryKind.GRASS, StoryKind.FIRST, StoryKind.GALLERIES, StoryKind.MONTH, StoryKind.WEEKDAY,
            StoryKind.BEST_POST, StoryKind.DCCON, StoryKind.NUMBERS, StoryKind.WORDS, StoryKind.TYPE), storyOrder(all))
        // 자료 없는 장은 빠지고, 넣은 순서와 상관없이 같은 순서.
        assertEquals(listOf(StoryKind.TOTAL, StoryKind.MONTH, StoryKind.WEEKDAY, StoryKind.TYPE),
            storyOrder(setOf(StoryKind.TYPE, StoryKind.WEEKDAY, StoryKind.MONTH, StoryKind.TOTAL)))
    }

    private val from = LocalDate.of(2026, 1, 1)
    private val to = LocalDate.of(2026, 12, 10)
    private fun quick(posts: Int, comments: Int) = buildCalendarRecap(
        mapOf(LocalDate.of(2026, 3, 2) to RecapDay(posts, comments)), from, to)

    @Test
    fun lockedCardSitsRightBeforeTheTypeWhileReading() {
        // 빠른 리캡: 총량·잔디·바빴던 달·요일 → 잠긴 카드 → 칭호.
        val quickKinds = setOf(StoryKind.TYPE, StoryKind.LOCKED, StoryKind.GRASS, StoryKind.TOTAL, StoryKind.MONTH, StoryKind.WEEKDAY)
        assertEquals(listOf(StoryKind.TOTAL, StoryKind.GRASS, StoryKind.MONTH, StoryKind.WEEKDAY, StoryKind.LOCKED, StoryKind.TYPE), storyOrder(quickKinds))
    }

    @Test
    fun numbersTableHidesRowsWithoutValues() {
        val q = quick(4, 10)
        // 빠른 리캡은 표가 없다(목록 숫자 0을 보이지 않게, 댓글 습관 카드도 다 읽은 뒤에만이었다).
        assertTrue(recapNumberRows(q).isEmpty())
        val full = q.copy(detailed = true, mostCommentsOnOnePost = 23, ownPostCommentPercent = 12,
            marks = RecapMarks(cries = 3), receivedReplies = 1_820)
        // 이름 글자 폭이 좁은 순(한글 2·그 밖 1). 쉰 기간은 잔디, 댓글 단 글 수는 뺐다(사용자 2026-12-10).
        assertEquals(listOf("글댓비" to "1 : 2.5", "말버릇" to "ㅠ 3번", "내 글에 단 댓글" to "12%", "내 글에 달린 댓글" to "1,820개",
            "한 글에 가장 많이 단 댓글" to "23개"), recapNumberRows(full))
        assertEquals(listOf(6, 6, 15, 17, 25), recapNumberRows(full).map { recapLabelWidth(it.first) })
        // 같은 폭이면 원래 순서(글댓비 → 말버릇).
        assertEquals(5, recapLabelWidth("ab 가"))
        // 글이 없으면 글댓비·내 글 줄이 없고, 한 글 최다 1개는 숨긴다.
        val noPosts = full.copy(posts = 0, commentsPerPost = null, mostCommentsOnOnePost = 1)
        assertEquals(listOf("말버릇"), recapNumberRows(noPosts).map { it.first })
        // 글은 있는데 달린 댓글이 0이면 그 줄은 숨긴다(예전에도 안 보였다).
        assertFalse(recapNumberRows(full.copy(receivedReplies = 0)).any { it.first == "내 글에 달린 댓글" })
    }

    @Test
    fun previewLocksOnlyWhileTheListIsBeingRead() {
        val small = quick(3, 5)
        val big = quick(10, 30)
        // 읽는 중인 빠른 리캡만 덧붙일 줄 세 칸(갤러리·자주 쓴 말·디시콘)을 잠근다. 위 4:5(유형 포함)는 빠른 이미지 그대로(사용자 2026-12-10).
        assertEquals(setOf(RecapLock.GALLERIES, RecapLock.WORDS, RecapLock.DCCON), recapImageLocks(small, filling = true))
        assertEquals(setOf(RecapLock.GALLERIES, RecapLock.WORDS, RecapLock.DCCON), recapImageLocks(big, filling = true))
        // 그만 읽었거나(저장 이미지와 같은 빠른판) 다 읽었으면 잠그지 않는다.
        assertTrue(recapImageLocks(big, filling = false).isEmpty())
        val full = buildMyRecap(listOf(RecapEntry(from, "a")), emptyList(), from, to)
        assertTrue(recapImageLocks(full, filling = true).isEmpty())
        // 이미지 높이: 빠른 이미지·읽는 중 저장은 4:5, 읽는 중 미리보기(잠긴 줄)·다 읽은 것은 아래 한 줄을 덧붙인 길이.
        assertEquals(RECAP_IMAGE_HEIGHT, recapImageHeight(big, emptySet()))
        assertEquals(RECAP_IMAGE_FULL_HEIGHT, recapImageHeight(big, recapImageLocks(big, filling = true)))
        assertEquals(RECAP_IMAGE_FULL_HEIGHT, recapImageHeight(full, emptySet()))
        assertTrue(RECAP_IMAGE_FULL_HEIGHT <= 1_650)
    }

    @Test
    fun lockAndFillLinesSayHowLongIsLeft() {
        // "곧"은 쓰지 않고 남은 시간을 말한다(사용자 2026-12-10).
        assertEquals("약 12분", recapLockText(700))
        assertEquals("1분 안", recapLockText(30))
        assertEquals("1분 안", recapLockText(null))
        assertEquals("약 1시간 50분", recapLockText(6_600))
        assertEquals("약 2시간", recapLockText(7_200))
        assertEquals("약 1시간 5분이면 열려요", recapUnlockText(3_900))
        assertEquals("1분 안에 열려요", recapUnlockText(59))
        val q = quick(40, 60)
        val reading = MyRecapState.Loading("u", posts = true, reached = null, found = 0, quick = q, expected = q.total)
        // 속도를 재기 전엔 남은 줄 수로, 잰 뒤엔 잰 값으로.
        assertEquals(recapEstimateSeconds(100, 0), recapFillSeconds(reading))
        assertEquals(125L, recapFillSeconds(reading.copy(etaSeconds = 125)))
        assertNull(recapFillSeconds(reading.copy(quick = null)))
        assertEquals("갤러리·자주 쓴 말·디시콘 채우는 중", recapFillTitle(reading))
        assertEquals("약 3분 · 앱을 내려도 계속돼요", recapFillNote(reading, 125, "앱을 내려도 계속돼요"))
        assertEquals("1분 안 · 앱을 내려도 계속돼요", recapFillNote(reading, 20, "앱을 내려도 계속돼요"))
        assertEquals("삭제·방명록이 끝나면 이어서 채워요", recapFillNote(reading.copy(waiting = true), 125, "x"))
        assertEquals("디시 응답을 기다리고 있어요", recapFillTitle(reading.copy(retrying = true)))
    }

    @Test
    fun lockedTileSaysItIsReadingNotAValue() {
        // 값처럼 "1분 안"만 두지 않고 상태 문장으로, "곧"은 쓰지 않는다(사용자 2026-12-10).
        val q = quick(40, 60)
        val reading = MyRecapState.Loading("u", posts = true, reached = null, found = 0, quick = q, expected = q.total)
        assertEquals("읽는 중 · 약 12분 남음", recapLockStatus(reading, 700))
        assertEquals("읽는 중 · 약 1시간 50분 남음", recapLockStatus(reading, 6_600))
        assertEquals("읽는 중 · 1분 안에 끝나요", recapLockStatus(reading, 59))
        assertEquals("읽는 중 · 1분 안에 끝나요", recapLockStatus(reading, null))
        assertEquals("읽는 중 · 약 1분 남음", recapLockStatus(reading, 60))
        // 기다리거나 다시 받는 동안은 아래 진행 카드와 같은 까닭만, 시간은 숨긴다(도는 표시도 멈춘다).
        assertEquals("다른 작업이 끝나길 기다리고 있어요", recapLockStatus(reading.copy(waiting = true), 700))
        assertEquals("디시 응답을 기다리고 있어요", recapLockStatus(reading.copy(retrying = true), 700))
        assertTrue(recapFillPaused(reading.copy(waiting = true)))
        assertFalse(recapFillPaused(reading))
    }

    @Test
    fun lockSpotsSitInsideTheAddedRow() {
        // 잠긴 칸 값 자리(도는 표시)는 덧붙인 줄 안(빠른 이미지 아래 ~ 서명 줄 위), 폭 안에 있어야 한다.
        val spots = recapLockSpots(RecapLock.entries.toSet())
        assertEquals(3, spots.size)
        spots.forEach {
            assertTrue(it.y > RECAP_IMAGE_HEIGHT - 100 && it.y + RECAP_LOCK_SPIN < RECAP_IMAGE_FULL_HEIGHT - 60, "$it")
            assertTrue(it.x >= 72f && it.x + RECAP_LOCK_SPIN <= RECAP_IMAGE_WIDTH - 72f, "$it")
        }
        assertTrue(recapLockSpots(emptySet()).isEmpty())
    }

    @Test
    fun imageWordsFitFiveOnTwoLines() {
        // 글자 하나 폭 10, " · " 3글자.
        val w = { line: String -> line.length * 10f }
        val five = listOf("ㄹㅇㅋㅋ", "개추", "롤토체스 각", "ㅇㅈ", "주식 존버")
        val lines = recapWordLines(five, 250f, 2, w)
        assertEquals(listOf(listOf("ㄹㅇㅋㅋ", "개추", "롤토체스 각", "ㅇㅈ"), listOf("주식 존버")), lines)
        assertEquals(5, lines.sumOf { it.size })
        // 좁으면 두 줄에 들어가는 만큼만(앞에서부터), 말 중간에서 자르지 않는다.
        assertEquals(listOf(listOf("ㄹㅇㅋㅋ", "개추"), listOf("롤토체스 각", "ㅇㅈ")), recapWordLines(five, 110f, 2, w))
        // 한 줄보다 긴 말은 혼자 한 줄.
        assertEquals(listOf(listOf("아주아주긴말아주아주긴말"), listOf("ㅇㅈ")), recapWordLines(listOf("아주아주긴말아주아주긴말", "ㅇㅈ", "개추"), 50f, 2, w))
        assertEquals(emptyList(), recapWordLines(emptyList(), 100f, 2, w))
    }

    @Test
    fun wordsCardKeepsRankRowsFirst() {
        val words = listOf("ㄹㅇㅋㅋ", "개추", "ㅇㅈ", "주식", "존버", "각")
        // 낮은 카드도 1위 + 4줄(공유 이미지와 같은 5개). 순위가 꽉 차면 똑같은 댓글 줄은 뺀다.
        assertEquals(4 to false, recapWordsLayout(words, "오늘도 출근"))
        // 자리가 남으면 보인다.
        assertEquals(2 to true, recapWordsLayout(words.take(3), "오늘도 출근"))
        // 1위 말과 같으면 같은 말이라 숨긴다.
        assertEquals(2 to false, recapWordsLayout(words.take(3), " ㄹㅇㅋㅋ "))
        // 똑같은 댓글은 원문이라 자주 쓴 말과 같은 방식으로 정리해 비교한다.
        assertEquals(2 to false, recapWordsLayout(listOf("개추", "ㅇㅈ", "주식"), "개추!"))
        assertEquals(2 to false, recapWordsLayout(listOf("개추", "ㅇㅈ", "주식"), "개추ㅋㅋ"))
        assertEquals(2 to true, recapWordsLayout(listOf("개추", "ㅇㅈ", "주식"), "개추 박고 감"))
        assertEquals(1 to false, recapWordsLayout(words.take(2), null))
        assertEquals(0 to true, recapWordsLayout(emptyList(), "오늘도 출근"))
    }

    @Test
    fun lockTimerNeverCountsUpUnlessStuck() {
        // 처음은 어림 그대로.
        var t = recapTimerStep(null, 0.1f, 720)
        assertEquals(RecapTimer(0.1f, 720), t)
        // 어림이 줄면 따라 준다.
        t = recapTimerStep(t, 0.2f, 600)
        assertEquals(600L, t.seconds)
        // 조금 늘면(2분 이하) 화면 숫자는 그대로.
        t = recapTimerStep(t, 0.25f, 700)
        assertEquals(600L, t.seconds)
        t = recapTimerStep(t, 0.25f, 720)
        assertEquals(600L, t.seconds)
        // 화면보다 2분 넘게 늘면(오래 멈춤) 새 어림으로 한 번 올린다.
        t = recapTimerStep(t, 0.25f, 721)
        assertEquals(721L, t.seconds)
        // 어림을 모르면 화면 값을 둔다.
        t = recapTimerStep(t, 0.3f, null)
        assertEquals(721L, t.seconds)
        // 진행은 되돌아가지 않는다.
        t = recapTimerStep(t, 0.1f, 500)
        assertEquals(RecapTimer(0.3f, 500), t)
    }

    @Test
    fun calendarStageSaysItIsCountingThisYear() {
        val calendar = MyRecapState.Loading("u", posts = true, reached = null, found = 0, calendar = 3 to 12)
        assertEquals("올해 활동 세는 중", recapListLine(calendar, LocalDate.of(2026, 12, 10)))
        // 1월 초엔 지난해 리캡.
        assertEquals("2026년 활동 세는 중", recapListLine(calendar, LocalDate.of(2027, 1, 5)))
        // 남은 시간도 "곧" 없이.
        assertEquals("1분 안에 끝나요", recapEtaText(9))
        assertEquals("약 3분 남았어요", recapEtaText(125))
        assertEquals("글 읽는 중 · 9월 3일까지",
            recapListLine(MyRecapState.Loading("u", posts = true, reached = LocalDate.of(2026, 9, 3), found = 0), LocalDate.of(2026, 12, 10)))
    }

    @Test
    fun remakeAsksOnlyWhenThereIsSomethingToLose() {
        val q = quick(1, 1)
        assertEquals("지금 결과는 사라지고 처음 화면으로 돌아가요", recapRemakeWarning(MyRecapState.Done("u", q)))
        assertEquals("지금 결과와 읽은 것까지 사라지고 처음 화면으로 돌아가요",
            recapRemakeWarning(MyRecapState.Loading("u", posts = true, reached = null, found = 0, quick = q)))
        // 남은 글이 없는 결과·실패·처음부터 읽는 중·처음 화면은 묻지 않는다.
        assertNull(recapRemakeWarning(MyRecapState.Done("u", buildMyRecap(emptyList(), emptyList(), from, to))))
        assertNull(recapRemakeWarning(MyRecapState.Failed("u", "x", quick = q)))
        assertNull(recapRemakeWarning(MyRecapState.Loading("u", posts = true, reached = null, found = 0)))
        assertNull(recapRemakeWarning(MyRecapState.Idle))
    }

    @Test
    fun quickIsShownOnlyWhenTheCalendarHadSomething() {
        assertTrue(recapShowsQuick(quick(1, 0)))
        assertFalse(recapShowsQuick(quick(0, 0)))
        assertFalse(recapShowsQuick(null))
        assertEquals("자세한 리캡을 만들지 못했어요" to "x", recapResultNotice(MyRecapState.Failed("u", "x", quick = quick(1, 0))))
    }
}

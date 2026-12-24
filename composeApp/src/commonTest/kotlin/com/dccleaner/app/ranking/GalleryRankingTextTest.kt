package com.dccleaner.app.ranking

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GalleryRankingTextTest {
    private val gallery = RankingGallery("test", GalleryKind.MINOR, "테스트 마이너 갤러리")
    private val day = LocalDate(2026, 10, 17)
    private val week = LocalDate(2026, 10, 5)..LocalDate(2026, 10, 11)
    private fun post(no: Long, nick: String, uid: String, time: LocalDateTime) =
        RankingPost(no, nick, uid, "", NickType.HALF, time, 0)
    private fun comment(nick: String, uid: String, time: LocalDateTime) =
        RankingComment(nick, uid, "", NickType.HALF, time, "ㅋㅋ")

    /** 영희: 7일 동안 하루 글 1개·댓글 10개, 매일 10분. 철수: 4일 동안 글 1개씩, 하루 1분. */
    private val weekResult = run {
        val dates = (0 until 7).map { week.start.plusDays(it.toLong()) }
        val posts = dates.mapIndexed { i, d -> post(100L + i, "영희", "younghee", d.atTime(10, 0)) } +
            dates.take(4).mapIndexed { i, d -> post(200L + i, "철수", "chulsoo", d.atTime(9, 0)) }
        val comments = dates.flatMap { d -> (0 until 10).map { comment("영희", "younghee", d.atTime(10, it)) } }
        GalleryRankingAggregator.aggregate(gallery, RankingPeriod.WEEK, week, posts, comments,
            topN = 10, genericNicks = emptySet())
    }

    @Test
    fun yearTitleAlwaysNamesTheYear() {
        val thisYear = kstToday().year
        fun title(year: Int) = weekResult.copy(period = RankingPeriod.YEAR,
            dates = LocalDate(year, 1, 1)..LocalDate(year, 12, 31)).title()
        assertEquals("${thisYear}년 연간 갤창 리스트", title(thisYear))
        assertEquals("${thisYear - 1}년 연간 갤창 리스트", title(thisYear - 1))
    }

    @Test
    fun countingRulesShowOnlyWhatAppliesToThisResult() {
        fun titles(result: GalleryRankingResult) = result.countingRules().flatMap { (_, rules) -> rules.map { it.first } }
        val full = titles(weekResult)
        assertTrue("기본 닉 유동" in full && "내 글에 내가 단 댓글" in full && "개념글·실베 글" in full)
        assertTrue("글이 3개 미만인 사람" in full && "남의 댓글이 10개 미만인 사람" in full)
        assertFalse("댓글이 필요한 기준" in full)
        // 활동시간 계산법은 활동시간 순위가 있을 때만(댓글을 건너뛰면 없다).
        assertTrue("활동시간" in full && "고닉·반고닉" in full)
        // 댓글을 건너뛰면 답한 비율 조건은 빠지고, 받은 댓글은 목록 숫자라고 알린다.
        val skipped = weekResult.copy(commentsSkipped = true, rankings = weekResult.rankings.filterKeys { !it.needsComments })
        val rules = titles(skipped)
        assertTrue("받은 댓글" in rules && "댓글이 필요한 기준" in rules && "고닉·반고닉" in rules)
        assertFalse("내 글에 내가 단 댓글" in rules || "남의 댓글이 10개 미만인 사람" in rules || "활동시간" in rules)
        // 글 3개 조건은 고를 수 있는 평균 기준만 적는다(글댓비는 댓글이 필요해 빠진다).
        val average = skipped.countingRules().flatMap { it.second }.single { it.first == "글이 3개 미만인 사람" }.second
        assertEquals("글 1개당 받은 댓글·평균 조회수는 개념글이 아닌 글이 3개 이상인 사람만 순위에 넣어요. 글이 적으면 값이 들쭉날쭉해서예요.", average)
        assertEquals("글 1개당 받은 댓글·평균 조회수는 개념글이 아닌 글이, 글댓비는 글이 3개 이상인 사람만 순위에 넣어요.",
            minPostsNote(RankingSort.entries))
        assertEquals("글댓비는 글이 3개 이상인 사람만 순위에 넣어요.", minPostsNote(listOf(RankingSort.RATIO)))
        // 갤 요약은 순위처럼 기본 닉 유동을 빼고 센다(시트가 틀린 말을 하지 않게).
        val gallery = weekResult.countingRules().last().second.toMap()
        assertTrue(gallery.getValue("맨 위 글·댓글 수").endsWith("순위와 갤 요약은 기본 닉 유동을 빼고 세요."))
        // 삭제된 글은 무엇 중 몇 %인지 시트에서 알린다(이미지에는 숫자만 있다).
        assertTrue("그 사이에 쓰였던 글 전체 중" in gallery.getValue("갤 요약의 삭제된 글"))
        // 인기글은 추천을 보지 않는다고 알린다(디시의 '인기'는 보통 추천 순이라).
        assertTrue(gallery.getValue("인기글·키워드").startsWith("인기글은 조회수 순위와 댓글 순위를 합쳐 골라요(추천 수는 보지 않아요)."))
    }

    private fun section(text: String, sort: RankingSort): String =
        text.substringAfter("[${sort.title}]").substringBefore("\n\n[")

    @Test
    fun metricOnlySectionsShowOnlyTheirOwnMetric() {
        val text = weekResult.toText(metricOnly = true)
        assertEquals("1. 영희(younghee) — 1시간 10분\n2. 철수(chulsoo) — 4분", section(text, RankingSort.TIME).trim())
        assertEquals("1. 영희(younghee) — 글 7개\n2. 철수(chulsoo) — 글 4개", section(text, RankingSort.POST).trim())
        assertEquals("1. 영희(younghee) — 댓글 70개", section(text, RankingSort.COMMENT).trim())
        assertEquals("1. 영희(younghee) — 글댓비 1 : 10", section(text, RankingSort.RATIO).trim())   // 철수는 댓글 0이라 없다
        assertEquals(emptyLabel(RankingSort.ANSWER_RATIO), section(text, RankingSort.ANSWER_RATIO).trim())   // 답글이 없다
        assertFalse("지분" in text.substringAfter("[활동시간 순위]"))
        assertEquals("1. 영희(younghee) — 글자 댓글 70개", section(text, RankingSort.REAL).trim())
        // 조회수가 모두 0이면 평균 조회수 순위는 비어 있다.
        assertEquals(emptyLabel(RankingSort.AVG_VIEWS), section(text, RankingSort.AVG_VIEWS).trim())
    }

    @Test
    fun skippedCommentsLeaveNoCommentCountsInText() {
        val skipped = weekResult.copy(commentsSkipped = true)
        val text = skipped.toText(extras = RankingExtra.entries)
        assertTrue(text.lines()[1].endsWith("글 11개 · 댓글 제외"))   // 이미지 머리·화면과 같은 말
        assertTrue("[글 순위]\n1. 영희(younghee) — 글 7개\n" in text)   // 시간순·댓글순 값은 붙지 않는다
        for (sort in RankingSort.entries.filter { it.needsComments }) assertFalse("[${sort.title}]" in text)
        assertFalse("시간" in text.substringAfter("[글 순위]"))
        assertFalse("댓글 단 사람" in text || "디시콘" in text)
        // 글 목록만으로 세는 기준은 남는다.
        assertTrue("[총 받은 댓글 순위]" in text && "[무플 글 순위]" in text)
    }

    @Test
    fun extrasWrapTheRankingsInOrder() {
        val text = weekResult.toText(sorts = listOf(RankingSort.POST), extras = RankingExtra.entries)
        val heads = text.lines().filter { it.startsWith("[") }
        // 이미지와 같은 순서: 요약 → 순위 → 부문별 1위(→ 인기글 → 키워드).
        assertEquals(listOf("[갤 요약]", "[글 순위]", "[부문별 1위]"), heads.take(3))
        assertTrue("참여 2명 · 글 쓴 사람 2명 · 댓글 단 사람 1명 · 상위 10명 지분 100% · 개념글 0개 · 삭제된 글 93개 · 89%" in text)
        assertTrue("무플왕 — 영희(younghee) · 무플 글 7개" in text)
        // 이 결과는 조회수·제목이 없어 인기글·키워드 거리가 없다. 없는 묶음은 넣지 않는다.
        assertFalse("[키워드" in text || "인기글" in text || "조회수 상위" in text)
        assertEquals(listOf(RankingExtra.SUMMARY, RankingExtra.AWARDS), weekResult.availableExtras)
    }

    @Test
    fun etaTextUsesMinutesAndHours() {
        assertEquals("곧 끝나요", formatEta(10))
        assertEquals("약 2분 남았어요", formatEta(61))
        assertEquals("약 1시간 남았어요", formatEta(3600))
        assertEquals("약 1시간 5분 남았어요", formatEta(3900))
        assertEquals("다 끝나기까지 약 1시간 5분", formatTotalEta(3900))
        assertEquals("곧 다 끝나요", formatTotalEta(10))
        assertEquals(null, formatTotalEta(null))
    }

    private fun posts(fraction: Float, pages: Int, done: Int, total: Int) = CrawlProgress(CrawlProgress.Stage.POSTS,
        listFraction = fraction, commentRequestsDone = done, commentRequestsTotal = total, reachedDate = day, listPages = pages)

    @Test
    fun totalEtaTakesTheLaterOfListAndComments() {
        var now = 0L
        val clock = TotalEtaClock { now }
        // 시작 직후 빈 진행·시작 페이지 찾기는 기준이 되지 않는다.
        assertEquals(null, clock.estimate(CrawlProgress(CrawlProgress.Stage.POSTS)))
        assertEquals(null, clock.estimate(CrawlProgress(CrawlProgress.Stage.POSTS, seeking = true)))
        now = 3_000_000_000L
        // 첫 장(오늘이 낀 기간이라 50%에서 시작). 여기서부터 잰다.
        assertEquals(null, clock.estimate(posts(0.5f, 1, 0, 100)))
        now = 7_000_000_000L
        assertEquals(null, clock.estimate(posts(0.6f, 4, 50, 400))) // 5초 전이면 계산 중
        now = 13_000_000_000L
        assertEquals(null, clock.estimate(posts(0.6f, 3, 50, 400))) // 2쪽밖에 안 읽었으면 계산 중
        // 10초에 10%·3쪽 → 목록은 40초 남고 12쪽 남음. 쪽당 댓글 100쪽 → 앞으로 1,200 + 안 받은 200 = 1,400쪽, 초당 20쪽 → 70초.
        assertEquals(70L, clock.estimate(posts(0.6f, 4, 200, 400)))
        // 댓글이 목록을 따라잡고 있으면(안 받은 게 없고 쪽당 댓글이 적으면) 목록이 늦게 끝난다: 쪽당 25쪽 × 12 = 300쪽, 초당 10쪽 → 30초 < 40초.
        assertEquals(40L, clock.estimate(posts(0.6f, 4, 100, 100)))
        // 댓글이 하나도 없는 갤러리도 목록 시간으로 나온다.
        assertEquals(40L, clock.estimate(posts(0.6f, 4, 0, 0)))
    }

    @Test
    fun totalEtaCarriesIntoRemainingCommentsStage() {
        var now = 0L
        val clock = TotalEtaClock { now }
        clock.estimate(posts(0.1f, 1, 0, 100))
        now = 20_000_000_000L
        // 목록이 끝나도 기준을 이어서 바로 나온다(계산 중으로 돌아가지 않는다): 20초에 400쪽 → 초당 20쪽, 남은 600쪽 → 30초.
        assertEquals(30L, clock.estimate(CrawlProgress(CrawlProgress.Stage.COMMENTS, commentRequestsDone = 400, commentRequestsTotal = 1000)))
        now = 25_000_000_000L
        assertEquals(25L, clock.estimate(CrawlProgress(CrawlProgress.Stage.COMMENTS, commentRequestsDone = 500, commentRequestsTotal = 1000)))
        // 10초가 지나면 3단계에서 잰 속도(일꾼이 늘어 빠름)로: 10초에 300쪽 → 초당 30쪽, 남은 300쪽 → 10초.
        now = 30_000_000_000L
        assertEquals(10L, clock.estimate(CrawlProgress(CrawlProgress.Stage.COMMENTS, commentRequestsDone = 700, commentRequestsTotal = 1000)))
        assertEquals(0L, clock.estimate(CrawlProgress(CrawlProgress.Stage.COMMENTS, commentRequestsDone = 1000, commentRequestsTotal = 1000)))
    }

    @Test
    fun totalEtaForgetsTheSpeedBeforeABlock() {
        var now = 0L
        val clock = TotalEtaClock { now }
        fun at(seconds: Long, done: Int): Long? {
            now = seconds * 1_000_000_000
            return clock.estimate(CrawlProgress(CrawlProgress.Stage.COMMENTS, commentRequestsDone = done, commentRequestsTotal = 10_000))
        }
        at(0, 0)
        assertEquals(175L, at(25, 1_250)) // 초당 50쪽
        assertEquals(null, at(70, 1_251)) // 막혀 쉬었다 이어짐: 새로 잰다
        assertEquals(340L, at(80, 1_501)) // 초당 25쪽, 남은 8,499쪽
    }

    @Test
    fun periodShowsTotalsByDefault() {
        val text = weekResult.toText()
        assertFalse("하루 평균" in text)
        assertTrue("1. 영희(younghee) — 1시간 10분 · 글 7개 · 댓글 70개" in text)
        assertTrue("2. 철수(chulsoo) — 글 4개 · 4분 · 댓글 0개" in text)
    }

    @Test
    fun periodPerDayShowsAveragesWithDecimalRule() {
        val text = weekResult.toText(perDay = true)
        assertTrue(text.lines()[1].endsWith("개 · 순위는 하루 평균"))
        assertTrue("1. 영희(younghee) — 10분 · 글 1개 · 댓글 10개" in text)   // 7/7 → .0 뗌, 70/7 = 10 → 정수
        assertTrue("2. 철수(chulsoo) — 1분 미만 · 글 0.6개 · 댓글 0개" in text) // 4/7 ≈ 0.57
        val chulsoo = weekResult.byTime.single { it.nick == "철수" }
        assertEquals("0.6개", weekResult.metricValue(chulsoo, RankingSort.POST, perDay = true))
        assertEquals("4개", weekResult.metricValue(chulsoo, RankingSort.POST, perDay = false))
        assertEquals("0개", weekResult.metricValue(chulsoo, RankingSort.COMMENT, perDay = true))
        // 1년 글 4개(하루 약 0.01개)는 0개로 반올림하지 않는다. 진짜 0은 그대로 0개.
        val year = weekResult.copy(period = RankingPeriod.YEAR, dates = LocalDate(2025, 1, 1)..LocalDate(2025, 12, 31), averageDays = 365.0)
        assertEquals("0.1개 미만", year.metricValue(chulsoo, RankingSort.POST, perDay = true))
        assertEquals("0개", year.metricValue(chulsoo, RankingSort.COMMENT, perDay = true))
    }

    @Test
    fun sameShownValueGetsSameRank() {
        // 보이는 값이 같으면 같은 번호(1, 1, 3). 줄 세운 순서는 그대로.
        assertEquals(listOf(1, 1, 3, 4, 4, 4, 7), displayRanks(listOf("3.8", "3.8", "3.5", "2", "2", "2", "1")))
        assertEquals(emptyList(), displayRanks(emptyList()))
        fun user(nick: String, posts: Int) = RankedUser(nick, nick, 0, posts, 0, 0, 0)
        val tied = GalleryRankingResult(gallery, RankingPeriod.DAY, day..day,
            mapOf(RankingSort.POST to listOf(user("a", 5), user("b", 5), user("c", 4))), 14, 0)
        assertTrue("1. a(a) — 글 5개\n1. b(b) — 글 5개\n3. c(c) — 글 4개" in tied.toText(metricOnly = true, sorts = listOf(RankingSort.POST)))
    }

    @Test
    fun thisWeekAverageCountsTodayOnlyUpToNow() {
        // 이번 주(월~수, 수요일 정오): 지난 이틀 + 오늘 반나절 = 2.5일로 나눈다. 지난주처럼 끝난 기간은 7일 그대로.
        val thisWeek = LocalDate(2026, 10, 5)..LocalDate(2026, 10, 7)
        assertEquals(2.5, averageDays(thisWeek, LocalDateTime(2026, 10, 7, 12, 0)))
        assertEquals(7.0, averageDays(week, LocalDateTime(2026, 10, 7, 12, 0)))
        assertEquals(1.0, averageDays(day..day, LocalDateTime(2026, 10, 17, 6, 0)))
        // 수집이 끝난 때가 아니라 시작한 때로 센다(자정을 넘겨 끝나도 2.5일).
        assertEquals(2.5, GalleryRankingAggregator.Accumulator(thisWeek, emptySet(), startedAt = LocalDateTime(2026, 10, 7, 12, 0))
            .result(gallery, RankingPeriod.WEEK, 10).averageDays)
        val users = listOf(RankedUser("a", "a", 300, 10, 0, 1, 0))
        val result = GalleryRankingResult(gallery, RankingPeriod.WEEK, thisWeek, mapOf(RankingSort.TIME to users, RankingSort.POST to users), 10, 0,
            averageDays = 2.5)
        assertEquals("4개", result.metricValue(users[0], RankingSort.POST, perDay = true))
        assertEquals("2시간 0분", result.activityValue(users[0]))
    }

    @Test
    fun cardRanksFollowShownValues() {
        // 하루 평균으로 보면 119/7·118/7은 둘 다 "17개"라 같은 1위, 112/7 = 16개는 3위. 기간 합계면 1·2·3위.
        val users = listOf(119, 118, 112).mapIndexed { i, posts -> RankedUser("u$i", "u$i", 0, posts, 0, i + 1, 0) }
        val result = GalleryRankingResult(gallery, RankingPeriod.WEEK, week, mapOf(RankingSort.TIME to users, RankingSort.POST to users), 349, 0)
        assertEquals(listOf(1, 1, 3), result.withShownRanks(perDay = true).users(RankingSort.TIME).map { it.postRank })
        assertEquals(listOf(1, 2, 3), result.withShownRanks(perDay = false).users(RankingSort.TIME).map { it.postRank })
        // 순위 수로 자른 뒤에도 같은 번호가 남는다(자르기 전에 매기므로).
        assertEquals(listOf(1, 1), result.withShownRanks(perDay = true).top(2).users(RankingSort.TIME).map { it.postRank })
    }

    @Test
    fun tiedAwardShowsAllWinners() {
        fun user(nick: String, concepts: Int) = RankedUser(nick, nick, 0, 1, 0, 0, 0, concepts = concepts)
        fun awardLine(vararg concepts: Int): String {
            val users = concepts.mapIndexed { i, c -> user("n$i", c) }
            val result = GalleryRankingResult(gallery, RankingPeriod.DAY, day..day, mapOf(RankingSort.CONCEPT to users), users.size, 0)
            return result.toText(sorts = listOf(RankingSort.CONCEPT), extras = listOf(RankingExtra.AWARDS)).lines().first { it.startsWith("념글왕") }
        }
        assertEquals("념글왕 — n0(n0) · 개념글 5개", awardLine(5, 4))
        assertEquals("념글왕 — n0(n0)·n1(n1) · 개념글 5개", awardLine(5, 5, 4))
        assertEquals("념글왕 — n0(n0) 외 2명 · 개념글 5개", awardLine(5, 5, 5, 4))
        // 보이는 사람이 모두 공동 1위면 잘린 뒤에 더 있을 수 있다.
        assertEquals("념글왕 — n0(n0) 외 2명 이상 · 개념글 5개", awardLine(5, 5, 5))
    }

    @Test
    fun singleDayIgnoresPerDay() {
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day,
            listOf(post(1, "철수", "chulsoo", day.atTime(10, 0))), listOf(comment("영희", "younghee", day.atTime(11, 0))),
            topN = 10, genericNicks = emptySet())
        assertEquals(result.toText(), result.toText(perDay = true))
        assertEquals(result.toText(metricOnly = true), result.toText(perDay = true, metricOnly = true))
        assertTrue("1. 철수(chulsoo) — 글 1개 · 1분 · 댓글 0개" in result.toText())
    }

    /** 월요일의 이번 주, 1일의 이번 달·올해는 하루치라도 제목에 날짜가 없어 날짜 줄을 적는다. 평균은 하루짜리라 그대로 안 붙는다. */
    @Test
    fun oneDayPeriodsStillShowTheDate() {
        fun head(period: RankingPeriod, date: LocalDate) = weekResult.copy(period = period, dates = date..date).toText(perDay = true).lines()[1]
        assertEquals("12월 28일 · 글 11개 · 댓글 70개", head(RankingPeriod.WEEK, LocalDate(kstToday().year, 12, 28)))
        assertEquals("1월 1일 · 글 11개 · 댓글 70개", head(RankingPeriod.MONTH, LocalDate(kstToday().year, 1, 1)))
        assertEquals("1월 1일 · 글 11개 · 댓글 70개", head(RankingPeriod.YEAR, LocalDate(kstToday().year, 1, 1)))
        assertEquals("글 11개 · 댓글 70개", head(RankingPeriod.DAY, LocalDate(kstToday().year, 1, 1)))
    }
}

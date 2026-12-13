package com.dccleaner.app.ranking

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch

class GalleryRankingTest {
    init { com.dccleaner.app.network.FakeDc.noCommentListPace() }

    private val gallery = RankingGallery("test", GalleryKind.MINOR, "테스트 마이너 갤러리")
    private val day = LocalDate.of(2026, 10, 17)
    private fun at(h: Int, m: Int, date: LocalDate = day) = date.atTime(h, m)
    private fun post(no: Long, nick: String, uid: String, time: LocalDateTime, comments: Int = 0, ip: String = "") =
        RankingPost(no, nick, uid, ip, if (uid.isBlank()) NickType.ANON else NickType.HALF, time, comments)
    private fun comment(nick: String, uid: String, time: LocalDateTime, content: String = "ㅋㅋ", ip: String = "") =
        RankingComment(nick, uid, ip, if (uid.isBlank()) NickType.ANON else NickType.HALF, time, content)

    @Test
    fun mergesActivityWithinFiveMinutesLikeAutoM() {
        assertEquals(listOf(600 until 607), GalleryRankingAggregator.mergeBlocks(listOf(600, 603, 606)))
        // 606 → 끝 607, 613은 607+5 넘어서 새 구간
        assertEquals(listOf(600 until 607, 613 until 614), GalleryRankingAggregator.mergeBlocks(listOf(600, 606, 613)))
    }

    @Test
    fun guestbookIdsKeepEveryMemberOnceAndSkipAnonymousIps() {
        val posts = listOf(
            post(1, "철수", "chulsoo", at(10, 0)),
            post(2, "철수2", "chulsoo", at(11, 0)),         // 닉만 바꾼 같은 아이디 → 한 번만
            post(3, "지나가던", "", at(12, 0), ip = "5.6"), // 유동 IP는 받을 수 없다
            post(4, "영희", "younghee", at(13, 0))
        )
        val all = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, emptyList(),
            topN = Int.MAX_VALUE, genericNicks = emptySet())
        assertEquals(setOf("chulsoo", "younghee"), all.guestbookIds().toSet())
        assertEquals(2, all.guestbookIds().size)
    }

    @Test
    fun sameIdWithTwoNicksIsOneRowNamedByTheMostUsedNick() {
        val posts = listOf(
            post(1, "철수", "chulsoo", at(10, 0), comments = 2),
            post(2, "새철수", "chulsoo", at(12, 0)),
            post(3, "새철수", "chulsoo", at(13, 0), comments = 1),
            post(4, "지나가던", "", at(14, 0), ip = "5.6"),
            post(5, "다른닉", "", at(15, 0), ip = "5.6")       // 유동은 닉+IP 그대로 두 줄
        )
        val comments = listOf(
            comment("새철수", "chulsoo", at(13, 1)).copy(postNo = 1, reply = true),  // 닉을 바꿔도 본인 글의 본인 답글
            comment("영희", "younghee", at(13, 2)).copy(postNo = 1),
            comment("영희", "younghee", at(13, 3)).copy(postNo = 3)
        )
        val r = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, comments,
            topN = Int.MAX_VALUE, genericNicks = emptySet())
        val chulsoo = r.byTime.single { it.idLabel == "chulsoo" }
        assertEquals("새철수", chulsoo.nick)  // 글 2 + 댓글 1로 '새철수'가 더 많다
        assertEquals(3, chulsoo.posts)
        assertEquals(1, chulsoo.comments)
        assertEquals(1, chulsoo.answered)
        assertEquals(2, chulsoo.commentsFromOthers)
        assertEquals(2, chulsoo.received)     // 본인 답글은 받은 댓글에서 빠진다
        assertEquals(1, r.byPost.count { it.idLabel == "chulsoo" })
        assertEquals(1, r.byPost.first().postRank)
        assertEquals(2, r.byTime.count { it.idLabel == "5.6" })
        assertEquals(4, r.summary.participants)

        // 같은 수면 나중에 쓴 닉
        val tie = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day,
            listOf(post(1, "앞닉", "a", at(9, 0)), post(2, "뒷닉", "a", at(10, 0))), emptyList(),
            topN = Int.MAX_VALUE, genericNicks = emptySet())
        assertEquals("뒷닉", tie.byTime.single().nick)
        // 수·시각도 같으면 가나다순 앞(댓글 도착 순서와 상관없이 같게)
        val same = listOf(comment("나닉", "a", at(9, 0)), comment("가닉", "a", at(9, 0)))
        for (order in listOf(same, same.reversed())) {
            val r2 = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, emptyList(), order,
                topN = Int.MAX_VALUE, genericNicks = emptySet())
            assertEquals("가닉", r2.byTime.single().nick)
        }
        // 유동 글쓴이는 닉+IP로 본인 답글을 가린다(같은 IP라도 다른 닉이면 남의 댓글).
        val anon = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day,
            listOf(post(1, "지나가던", "", at(9, 0), comments = 2, ip = "5.6")),
            listOf(comment("지나가던", "", at(9, 1), ip = "5.6").copy(postNo = 1, reply = true),
                comment("다른닉", "", at(9, 2), ip = "5.6").copy(postNo = 1)),
            topN = Int.MAX_VALUE, genericNicks = emptySet())
        val author = anon.byTime.single { it.nick == "지나가던" }
        assertEquals(1, author.answered)
        assertEquals(1, author.commentsFromOthers)
    }

    @Test
    fun ranksByTimePostsAndCommentsAndSkipsGenericAnonymousNicks() {
        val posts = listOf(
            post(10, "철수", "chulsoo", at(10, 0), comments = 4),
            post(11, "철수", "chulsoo", at(10, 3), comments = 2),
            post(12, "영희", "younghee", at(20, 0)),
            post(13, "ㅇㅇ", "", at(21, 0), ip = "1.2"),           // 기본 닉 유동 → 제외
            post(14, "ㅇㅇ12", "", at(21, 5), ip = "1.3"),         // 기본 닉+숫자 → 제외
            post(15, "갤기본닉", "", at(21, 6), ip = "1.4"),       // 갤러리 기본 닉 → 제외
            post(16, "지나가던", "", at(22, 0), ip = "5.6"),       // 직접 정한 유동 닉은 센다
            post(17, "철수", "chulsoo", at(1, 0, day.plusDays(1))) // 기간 밖 → 제외
        )
        val comments = listOf(
            comment("영희", "younghee", at(20, 1)),
            comment("영희", "younghee", at(20, 2)),
            comment("영희", "younghee", at(20, 30)),
            comment("영희", "younghee", at(20, 33)),            // 20:00~20:03 + 20:30~20:34 = 7분
            comment("ㅇㅇ", "", at(20, 31), ip = "1.2")
        )
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, comments,
            topN = 10, genericNicks = setOf("갤기본닉"))

        assertEquals(listOf("영희(younghee)", "철수(chulsoo)", "지나가던(5.6)"), result.byTime.map { it.displayName })
        assertEquals(3, result.byPost.size) // 철수 2, 영희 1, 지나가던 1
        assertEquals("철수(chulsoo)", result.byPost.first().displayName)
        assertEquals(7, result.byTime.first().activityMinutes)
        assertEquals(listOf("영희(younghee)"), result.byComment.map { it.displayName })
        val chulsoo = result.byTime.single { it.nick == "철수" }
        assertEquals(4, chulsoo.activityMinutes) // 10:00~10:04
        assertEquals(3, chulsoo.avgCommentsPerPost) // (4+2)/2
        assertEquals(1, chulsoo.postRank)
        assertEquals(7, result.postCount)  // 맨 위 숫자는 기본 닉 유동 글까지 갤 전체
        assertEquals(5, result.commentCount)
        // 순위·요약에서는 기본 닉 유동을 뺀다(철수·영희·지나가던).
        assertEquals(3, result.summary.participants)
    }

    @Test
    fun periodRankingKeepsTotalsAndNoTimeline() {
        val today = LocalDate.of(2026, 10, 18)
        val week = RankingPeriod.WEEK.range(RankingPeriod.WEEK.defaultAnchor(today), today)
        assertEquals(LocalDate.of(2026, 10, 5)..LocalDate.of(2026, 10, 11), week)
        val posts = (0 until 7).map { post(100L + it, "철수", "chulsoo", week.start.plusDays(it.toLong()).atTime(9, 0)) }
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.WEEK, week, posts, emptyList(),
            topN = 10, genericNicks = emptySet())
        val user = result.byTime.single()
        assertEquals(7, user.posts)
        assertEquals(7, user.activityMinutes) // 하루 1분씩 7일
        assertTrue(user.dayBlocks.isEmpty())
        assertNull(user.avgCommentsPerPost)
    }

    @Test
    fun activityAcrossMidnightCountsPerDay() {
        val week = day..day.plusDays(6)
        val posts = listOf(post(1, "철수", "chulsoo", at(23, 58)), post(2, "철수", "chulsoo", at(0, 1, day.plusDays(1))))
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.WEEK, week, posts, emptyList(),
            topN = 10, genericNicks = emptySet())
        // 이어 붙이면 23:58~00:02로 4분이 되지만, 날짜마다 따로 묶어 1분씩 2분이다.
        assertEquals(2, result.byTime.single().activityMinutes)
    }

    @Test
    fun activityMatchesPerDayMergeForEveryPeriod() {
        val random = kotlin.random.Random(7)
        for (days in listOf(1, 7, 31)) {
            val range = day..day.plusDays(days - 1L)
            val comments = List(5_000) {
                val u = random.nextInt(40)
                comment("닉$u", "id$u", range.start.atStartOfDay().plusMinutes(random.nextLong(days * 1440L)))
            }
            val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.MONTH, range, emptyList(), comments,
                topN = Int.MAX_VALUE, genericNicks = emptySet())
            // 바꾸기 전 계산(사람·날짜별로 분을 모아 따로 묶기)과 같아야 한다.
            val expected = comments.groupBy { it.nick }.mapValues { (_, cs) ->
                cs.groupBy { it.time.toLocalDate() }.values.sumOf { dayComments ->
                    GalleryRankingAggregator.mergeBlocks(dayComments.map { it.time.hour * 60 + it.time.minute })
                        .sumOf { it.last - it.first + 1 }
                }
            }
            assertEquals(expected, result.byTime.associate { it.nick to it.activityMinutes }, "${days}일")
            if (days == 1) {
                val blocks = result.byTime.associate { it.nick to it.dayBlocks }
                comments.groupBy { it.nick }.forEach { (nick, cs) ->
                    assertEquals(GalleryRankingAggregator.mergeBlocks(cs.map { it.time.hour * 60 + it.time.minute }), blocks[nick])
                }
            }
        }
    }

    @Test
    fun periodsSnapToDayWeekAndMonthAndStopAtToday() {
        val today = LocalDate.of(2026, 10, 18) // 일요일
        val wed = LocalDate.of(2026, 10, 14)
        assertEquals(wed..wed, RankingPeriod.DAY.range(wed, today))
        assertEquals(LocalDate.of(2026, 10, 12)..today, RankingPeriod.WEEK.range(wed, today))
        assertEquals(LocalDate.of(2026, 9, 1)..LocalDate.of(2026, 9, 30), RankingPeriod.MONTH.range(LocalDate.of(2026, 9, 20), today))
        assertEquals(LocalDate.of(2026, 10, 1)..today, RankingPeriod.MONTH.range(today, today))
        assertEquals(LocalDate.of(2026, 10, 17), RankingPeriod.DAY.defaultAnchor(today))
        assertEquals(LocalDate.of(2026, 9, 18), RankingPeriod.MONTH.defaultAnchor(today))
        assertEquals(LocalDate.of(2026, 10, 7), RankingPeriod.WEEK.shift(wed, -1))
        assertEquals(7, RankingPeriod.WEEK.range(LocalDate.of(2026, 10, 7), today).days)
    }

    @Test
    fun yearCoversJanuaryToDecemberAndStopsAtToday() {
        val today = LocalDate.of(2026, 12, 10)
        // 올해는 오늘까지, 지난해는 1월 1일~12월 31일 전체.
        assertEquals(LocalDate.of(2026, 1, 1)..today, RankingPeriod.YEAR.range(LocalDate.of(2026, 3, 15), today))
        assertEquals(LocalDate.of(2025, 1, 1)..LocalDate.of(2025, 12, 31), RankingPeriod.YEAR.range(LocalDate.of(2025, 7, 1), today))
        // 윤년은 366일.
        assertEquals(366, RankingPeriod.YEAR.range(LocalDate.of(2024, 2, 29), today).days)
        assertEquals(365, RankingPeriod.YEAR.range(LocalDate.of(2025, 1, 1), today).days)
        // ◀ ▶는 한 해씩. 2월 29일에서 옮겨도 그해 범위가 나온다.
        assertEquals(LocalDate.of(2025, 2, 28), RankingPeriod.YEAR.shift(LocalDate.of(2024, 2, 29), 1))
        assertEquals(LocalDate.of(2025, 1, 1)..LocalDate.of(2025, 12, 31),
            RankingPeriod.YEAR.range(RankingPeriod.YEAR.shift(LocalDate.of(2024, 2, 29), 1), today))
        // 기본: 12월이면 올해(오늘까지), 그 밖엔 지난해 전체.
        assertEquals(LocalDate.of(2026, 1, 1)..today, RankingPeriod.YEAR.range(RankingPeriod.YEAR.defaultAnchor(today), today))
        val january = LocalDate.of(2027, 1, 5)
        assertEquals(LocalDate.of(2026, 1, 1)..LocalDate.of(2026, 12, 31),
            RankingPeriod.YEAR.range(RankingPeriod.YEAR.defaultAnchor(january), january))
        val november = LocalDate.of(2026, 11, 30)
        assertEquals(2025, RankingPeriod.YEAR.defaultAnchor(november).year)
    }

    @Test
    fun allowsTopNBeyondFifty() {
        val posts = (1..120).map { post(it.toLong(), "닉$it", "u$it", at(it / 60, it % 60)) }
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, emptyList(),
            topN = 100, genericNicks = emptySet())
        assertEquals(100, result.byTime.size)
    }

    @Test
    fun limitsEachListToTopN() {
        val posts = (1..30).map { post(it.toLong(), "닉$it", "u$it", at(10, it)) }
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, emptyList(),
            topN = 5, genericNicks = emptySet())
        assertEquals(5, result.byTime.size)
        assertEquals(5, result.byPost.size)
        assertTrue(result.byComment.isEmpty())
    }

    @Test
    fun readsGalleryCoverFromListPage() {
        val cover = GalleryRankingCrawler::coverUrl
        // 마이너·미니: 소개 그림의 배경
        assertEquals("https://dcimg2.dcinside.co.kr/viewimage.php?id=3d&no=24b",
            cover("""<a class="mintro_imgbox in_img"><span class="cover" style="background-image:url(https://dcimg2.dcinside.co.kr/viewimage.php?id=3d&no=24b)"><em>소개 이미지</em></span></a>"""))
        // 소개 칸 밖(옆 칸 추천 갤 등)의 같은 이름 칸은 대문이 아니다.
        assertNull(cover("""<div class="rightbanner"><span class="cover" style="background-image:url(https://example.com/ad.jpg)"></span></div>"""))
        // 정식: 갤러리 정보 창의 그림(늦게 불러오는 data-src)
        assertEquals("https://zzbang.dcinside.com/baseball_new13_temp.jpg",
            cover("""<div class="pop_content gall_info"><div class="imgbox"><span class="cover" id="imgId"></span><img data-src="https://zzbang.dcinside.com/baseball_new13_temp.jpg" style="display: none;"></div></div>"""))
        // 대문을 안 정한 갤
        assertNull(cover("""<a class="mintro_imgbox"><span class="cover"><em>소개 이미지</em></span></a>"""))
    }

    @Test
    fun offersCoverOnlyWhenTheGalleryHasOne() {
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, listOf(post(1, "닉", "u1", at(10, 1))), emptyList(),
            topN = 5, genericNicks = emptySet())
        assertFalse(RankingExtra.COVER in result.availableExtras)
        assertTrue(RankingExtra.COVER in result.copy(cover = byteArrayOf(1)).availableExtras)
        // 대문은 이미지 머리에만 들어가고 텍스트에는 없다.
        assertEquals(result.toText(extras = emptyList()), result.copy(cover = byteArrayOf(1)).toText(extras = listOf(RankingExtra.COVER)))
    }

    @Test
    fun parsesGalleryInputs() {
        val parse = GalleryRankingCrawler::parseGalleryInput
        assertEquals("github" to GalleryKind.MINOR, parse("https://gall.dcinside.com/mgallery/board/lists/?id=github"))
        assertEquals("programming" to null, parse("https://gall.dcinside.com/board/lists/?id=programming&page=2"))
        assertEquals("tt" to GalleryKind.MINI, parse("gall.dcinside.com/mini/board/lists/?id=tt"))
        assertEquals("github" to null, parse("https://m.dcinside.com/board/github"))
        assertEquals("tt" to GalleryKind.MINI, parse("https://m.dcinside.com/mini/tt"))
        assertEquals("baseball_new13" to null, parse(" baseball_new13 "))
        assertNull(parse("https://example.com/board/lists/?id=github"))
        assertNull(parse("갤러리"))
    }

    @Test
    fun parsesListRowsAndSkipsNotices() {
        val html = """
            <table class="gall_list"><tbody class="listwrap2">
            <tr class="ub-content us-post" data-no="70096" data-type="icon_notice"><td class="gall_num">70096</td>
              <td class="gall_writer ub-writer" data-nick="운영" data-uid="op" data-ip=""></td>
              <td class="gall_date" title="2024-09-14 15:12:10">24.09.14</td></tr>
            <tr class="ub-content us-post" data-no="88451" data-type="icon_txt"><td class="gall_num">88451</td>
              <td class="gall_tit"><a class="reply_numbox"><span class="reply_num">[12/3]</span></a></td>
              <td class="gall_writer ub-writer" data-nick="노트탭" data-uid="" data-ip="1.237"><em>노트탭</em></td>
              <td class="gall_date" title="2026-10-18 13:00:39">13:00</td></tr>
            <tr class="ub-content us-post" data-no="88450" data-type="icon_recomimg"><td class="gall_num">88450</td>
              <td class="gall_tit"><a href="/view?no=88450"><em class="icon_img icon_recomimg"></em>갤창 순위 나옴</a>
                <a class="reply_numbox"><span class="reply_num">[3]</span></a></td>
              <td class="gall_writer ub-writer" data-nick="고닉" data-uid="fixed1">
                <a class="writer_nikcon"><img src="https://nstatic.dcinside.com/dc/w/images/fix_nik.gif"></a></td>
              <td class="gall_date" title="2026-10-18 06:17:28">06:17</td><td class="gall_count">1,234</td><td class="gall_recommend">1,015</td></tr>
            </tbody></table>
        """.trimIndent()
        val posts = GalleryRankingCrawler.parseListPage(html)
        assertEquals(listOf(88451L, 88450L), posts.map { it.no })
        assertEquals(12, posts[0].commentCount)
        assertEquals("1.237", posts[0].ip)
        assertEquals(NickType.ANON, posts[0].nickType)
        assertEquals(NickType.FIXED, posts[1].nickType)
        assertEquals(LocalDateTime.of(2026, 10, 18, 6, 17, 28), posts[1].time)
        assertEquals("https://nstatic.dcinside.com/dc/w/images/fix_nik.gif", posts[1].iconUrl)
        assertEquals("", posts[0].iconUrl)
        assertEquals("", GalleryRankingCrawler.iconUrl("<img src='https://evil.example/x.gif'>")) // 디시 밖 주소는 안 받는다
        // 제목(댓글 수 칸 말고 글 링크)·조회수(쉼표)·개념글(글 종류에 recom) 표시
        assertEquals("갤창 순위 나옴", posts[1].title)
        assertEquals(1234, posts[1].views)
        assertTrue(posts[1].concept)
        assertTrue(posts[1].recommendConcept)
        assertEquals(1015, posts[1].recommends)
        assertEquals(0, posts[0].recommends)
        assertFalse(posts[0].recommendConcept)
        assertEquals("", posts[0].title)
        assertEquals(0, posts[0].views)
        assertFalse(posts[0].concept)
    }

    @Test
    fun countsNewPerUserMetrics() {
        val posts = listOf(
            post(1, "철수", "chulsoo", at(10, 0), comments = 5).copy(views = 100, concept = true),
            post(2, "철수", "chulsoo", at(10, 1), comments = 0).copy(views = 50),
            post(3, "철수", "chulsoo", at(10, 2), comments = 1).copy(views = 30),
            post(4, "영희", "younghee", at(11, 0), comments = 0).copy(views = 9_000)   // 글 1개뿐 → 평균 순위에는 없다
        )
        val comments = List(10) { i ->
            comment("영희", "younghee", at(12, i), content = if (i < 4) "<img class='written_dccon' src='x'>" else "ㅋㅋ").copy(reply = i >= 7)
        } + comment("철수", "chulsoo", at(13, 0))
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, comments,
            topN = 10, genericNicks = emptySet())
        val chulsoo = result.byTime.single { it.nick == "철수" }
        val younghee = result.byTime.single { it.nick == "영희" }
        // 받은 댓글·조회수는 개념글(1번 글)을 빼고 센다. 이 댓글들은 글 번호가 없어 철수 글에 단 댓글로 세지 않는다.
        // 개념글이 아닌 글이 2개뿐이라 글 1개당 받은 댓글·평균 조회수 순위에는 없다.
        assertEquals(0, chulsoo.received)
        assertEquals(2, chulsoo.plainPosts)
        assertEquals(null, chulsoo.avgReplies)
        assertEquals(1, chulsoo.concepts)
        assertEquals(1, chulsoo.noReply)
        assertEquals(80L, chulsoo.views)
        assertEquals(null, chulsoo.avgViews)
        assertEquals(4, younghee.dccons)
        assertEquals(6, younghee.realComments)
        assertEquals(null, younghee.avgViews)
        assertTrue(result.users(RankingSort.AVG_VIEWS).isEmpty())
        assertEquals(listOf("영희", "철수"), result.users(RankingSort.NO_REPLY).map { it.nick })   // 1개씩 같으면 활동시간이 긴 영희가 앞
        assertEquals(listOf("영희"), result.users(RankingSort.DCCON).map { it.nick })
        assertEquals(listOf("영희", "철수"), result.users(RankingSort.REAL).map { it.nick })
        assertTrue(result.users(RankingSort.CONCEPT).single().nick == "철수")
        // 비슷한 기준끼리 묶은 기준 순서(글 → 받은 댓글 → 쓴 댓글)대로
        assertEquals(listOf("념글왕" to "철수", "무플왕" to "영희",
            "댓글전문가" to "철수", "글자댓글왕" to "영희", "디시콘왕" to "영희"), result.awards().map { (sort, user) -> sort.award to user.nick })
        // 글댓비는 글 3개 이상인 사람만, 받은 댓글에 답한 비율은 남이 단 댓글 10개 이상인 사람만 순위에 든다.
        assertEquals(listOf("철수"), result.users(RankingSort.RATIO).map { it.nick })
        assertTrue(result.users(RankingSort.ANSWER_RATIO).isEmpty())
        // 갤 요약: 4글 + 11댓글 중 상위 10명(둘 다) = 100%
        assertEquals(GallerySummary(participants = 2, posters = 2, commenters = 2, top10Share = 100.0, concepts = 1), result.summary)
    }

    @Test
    fun countsDeletedPostsFromGapsInPostNumbers() {
        // 기간 안 글 10·12·15번(기본 닉 유동 글도 센다) → 10~15번 6개 중 3개가 빔. 기간 밖 글(5·30번)은 끝을 넓히지 않는다.
        val posts = listOf(
            post(5, "철수", "chulsoo", day.minusDays(1).atTime(23, 0)),
            post(10, "철수", "chulsoo", at(10, 0)),
            post(12, "ㅇㅇ", "", at(10, 1), ip = "1.2"),
            post(15, "영희", "younghee", at(10, 2)),
            post(30, "영희", "younghee", day.plusDays(1).atTime(0, 1))
        )
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, emptyList(),
            topN = 10, genericNicks = emptySet())
        assertEquals(3, result.summary.deletedPosts)
        assertEquals(50.0, result.summary.deletedShare)
        // 글이 하나뿐이면 셀 구간이 없다.
        val one = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts.take(2), emptyList(),
            topN = 10, genericNicks = emptySet())
        assertEquals(0, one.summary.deletedPosts)
        assertEquals(0.0, one.summary.deletedShare)
    }

    @Test
    fun onlyDefaultNicksStillGivePopularPostsAndKeywords() {
        val posts = listOf(post(1, "ㅇㅇ", "", at(10, 0), comments = 2, ip = "1.2").copy(title = "레이드 공략", views = 40))
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, emptyList(),
            topN = 10, genericNicks = emptySet())
        assertTrue(result.byTime.isEmpty())
        assertEquals(listOf(RankingExtra.POPULAR, RankingExtra.KEYWORDS), result.availableExtras)
        assertEquals(listOf("레이드" to 1, "공략" to 1).sortedBy { it.first }, result.keywords.sortedBy { it.first })
    }

    @Test
    fun answerRatioCountsMyRepliesOnMyPostsAgainstOthersComments() {
        val posts = listOf(post(1, "철수", "chulsoo", at(10, 0), comments = 16), post(2, "영희", "younghee", at(10, 5), comments = 1))
        fun on(no: Long, c: RankingComment) = c.copy(postNo = no)
        val comments =
            List(10) { on(1, comment("손님$it", "guest$it", at(11, it))) } +            // 남의 댓글 10개
            on(1, comment("ㅇㅇ", "", at(11, 30), ip = "1.2")) +                      // 기본 닉 유동도 남의 댓글로 센다
            List(3) { on(1, comment("철수", "chulsoo", at(12, it)).copy(reply = true)) } + // 내 글에 내가 단 답글 3개
            on(1, comment("철수", "chulsoo", at(12, 30))) +                          // 답글이 아닌 내 댓글은 세지 않는다
            on(1, comment("손님0", "guest0", at(1, 0, day.plusDays(1)))) +             // 다음 날 단 남의 댓글도 센다
            on(1, comment("철수", "chulsoo", at(9, 0, day.plusDays(1))).copy(reply = true)) + // 다음 날 단 내 답글도 센다
            on(2, comment("철수", "chulsoo", at(13, 0)).copy(reply = true))           // 남의 글에 단 답글은 내 비율과 무관
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, comments,
            topN = 10, genericNicks = emptySet())
        val chulsoo = result.byTime.single { it.nick == "철수" }
        assertEquals(4, chulsoo.answered)
        assertEquals(12, chulsoo.commentsFromOthers)
        assertEquals(33, chulsoo.answerPercent)
        assertEquals(listOf("철수"), result.users(RankingSort.ANSWER_RATIO).map { it.nick })
        val younghee = result.byTime.single { it.nick == "영희" }
        assertEquals(1, younghee.commentsFromOthers)
        assertEquals(null, younghee.answerPercent)   // 남의 댓글이 10개 미만
    }

    @Test
    fun skippedCommentsKeepListOnlySorts() {
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, listOf(post(1, "철수", "chulsoo", at(10, 0))),
            emptyList(), topN = 10, genericNicks = emptySet()).copy(commentsSkipped = true)
        assertEquals(listOf(RankingSort.POST, RankingSort.CONCEPT, RankingSort.NO_REPLY, RankingSort.AVG_VIEWS,
            RankingSort.RECEIVED, RankingSort.AVG_REPLIES), result.availableSorts)
        assertTrue(result.awards().none { it.first.needsComments })
    }

    @Test
    fun popularPostsKeepWithAndWithoutConceptAndIncludeDefaultNicks() {
        val posts = listOf(
            post(1, "철수", "chulsoo", at(10, 0), comments = 1).copy(title = "a", views = 10),
            post(2, "ㅇㅇ", "", at(10, 1), comments = 9, ip = "1.2").copy(title = "b", views = 500),  // 기본 닉도 갤 인기글에는 넣는다
            post(3, "영희", "younghee", at(10, 2), comments = 3).copy(title = "c", views = 300, concept = true),
            post(4, "영희", "younghee", at(10, 3), comments = 3).copy(title = "d", views = 300),         // 같은 순위면 먼저 온 글이 앞
            post(5, "철수", "chulsoo", at(10, 4)).copy(title = "e", views = 0),                          // 조회·댓글 0은 넣지 않는다
            post(6, "철수", "chulsoo", at(10, 5, day.plusDays(1))).copy(title = "f", views = 9_999)       // 기간 밖
        )
        val popular = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, emptyList(),
            topN = 10, genericNicks = emptySet()).popular
        assertEquals(listOf("b", "c", "d", "a"), popular.all.map { it.title })
        assertEquals(listOf("b", "d", "a"), popular.noConcept.map { it.title })
        assertEquals("ㅇㅇ(1.2)", popular.all.first().writer)
    }

    @Test
    fun popularPostsRankByAverageOfViewAndCommentRanks() {
        // 조회수 순위 x1 z2 y3 w4, 댓글 순위 y1 z2 w3 x4 → 합 z4 y4 x5 w7. 같으면 조회수가 많은 글이 앞.
        val posts = listOf(
            post(1, "철수", "chulsoo", at(10, 0), comments = 0).copy(title = "x", views = 1_000),
            post(2, "철수", "chulsoo", at(10, 1), comments = 50).copy(title = "y", views = 200),
            post(3, "철수", "chulsoo", at(10, 2), comments = 40).copy(title = "z", views = 600),
            post(4, "철수", "chulsoo", at(10, 3), comments = 1).copy(title = "w", views = 100)
        )
        val popular = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, emptyList(),
            topN = 10, genericNicks = emptySet()).popular
        assertEquals(listOf("z", "y", "x", "w"), popular.all.map { it.title })
    }

    @Test
    fun receivedCommentsSkipOwnCommentsAndConceptPostsOnceCommentsAreCollected() {
        val posts = List(3) { post(it + 1L, "철수", "chulsoo", at(10, it), comments = 2) } +
            post(4, "철수", "chulsoo", at(10, 5), comments = 5).copy(concept = true)
        val comments = listOf(
            comment("영희", "younghee", at(11, 0)).copy(postNo = 1),
            comment("철수", "chulsoo", at(11, 1)).copy(postNo = 1, reply = true),   // 내 글에 내가 단 답글은 받은 댓글이 아니다
            comment("ㅇㅇ", "", at(11, 2), ip = "1.2").copy(postNo = 2),               // 기본 닉 유동도 남이다
            comment("영희", "younghee", at(11, 3)).copy(postNo = 4)                     // 개념글에 단 댓글은 뺀다
        )
        fun received(comments: List<RankingComment>) = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day,
            posts, comments, topN = 10, genericNicks = setOf("ㅇㅇ")).byTime.single { it.nick == "철수" }.received
        assertEquals(2, received(comments))
        // 댓글을 모으지 않았으면 목록의 댓글 수(개념글만 빼고)를 쓴다.
        assertEquals(6, received(emptyList()))
    }

    @Test
    fun ownCommentsAfterThePeriodStillDoNotCountAsReceived() {
        val posts = listOf(post(1, "철수", "chulsoo", at(23, 50), comments = 2))
        val comments = listOf(
            comment("영희", "younghee", at(23, 55)).copy(postNo = 1),
            comment("철수", "chulsoo", at(0, 10, day.plusDays(1))).copy(postNo = 1)   // 다음 날 단 본인 댓글
        )
        val chulsoo = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, comments,
            topN = 10, genericNicks = emptySet()).byTime.single { it.nick == "철수" }
        assertEquals(1, chulsoo.received)
    }

    @Test
    fun liveBestPostsCountAsConceptPosts() {
        assertTrue(isConceptType("icon_recomtxt") && isConceptType("icon_recomimg"))
        assertTrue(isConceptType("icon_btimebest") && isConceptType("icon_lbtimebest"))   // 실베·실베라이트
        assertFalse(isConceptType("icon_txt") || isConceptType("icon_pic") || isConceptType("icon_notice"))
    }

    @Test
    fun noConceptPopularPostsKeepTheirRankAmongAllPosts() {
        // 개념글을 빼고도 순위는 모든 글 중에서 매긴다. 조회수·댓글이 엇갈린 두 글의 순서가 개념글 때문에 바뀌지 않는다.
        val posts = listOf(
            post(1, "철수", "chulsoo", at(10, 0), comments = 90).copy(title = "c", views = 900, concept = true),
            post(2, "철수", "chulsoo", at(10, 1), comments = 10).copy(title = "a", views = 800),
            post(3, "철수", "chulsoo", at(10, 2), comments = 80).copy(title = "b", views = 100)
        )
        val popular = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, emptyList(),
            topN = 10, genericNicks = emptySet()).popular
        assertEquals(listOf("c", "a", "b"), popular.all.map { it.title })
        assertEquals(listOf("a", "b"), popular.noConcept.map { it.title })
    }

    @Test
    fun releasedConceptPostsLeaveTheWithoutConceptValues() {
        // 개념글 추천 10·12, 실베 추천 1(기준에 안 씀) → 기준 10. 추천 10인 일반 글(해제된 개념글)은 개념글처럼 뺀다.
        val posts = listOf(
            post(1, "영희", "younghee", at(9, 0)).copy(concept = true, recommendConcept = true, recommends = 10),
            post(2, "영희", "younghee", at(9, 1)).copy(concept = true, recommendConcept = true, recommends = 12),
            post(3, "영희", "younghee", at(9, 2)).copy(concept = true, recommends = 1),                 // 실베
            post(4, "철수", "chulsoo", at(10, 0), comments = 50).copy(title = "해제", views = 5_000, recommends = 10),
            post(5, "철수", "chulsoo", at(10, 1), comments = 2).copy(title = "a", views = 100, recommends = 9),
            post(6, "철수", "chulsoo", at(10, 2), comments = 2).copy(title = "b", views = 80),
            post(7, "철수", "chulsoo", at(10, 3), comments = 2).copy(title = "c", views = 60)
        )
        val comments = listOf(
            comment("영희", "younghee", at(11, 0)).copy(postNo = 4),
            comment("영희", "younghee", at(11, 1)).copy(postNo = 5)
        )
        fun aggregate(posts: List<RankingPost>, comments: List<RankingComment>) = GalleryRankingAggregator.aggregate(
            gallery, RankingPeriod.DAY, day..day, posts, comments, topN = 10, genericNicks = emptySet())
        val result = aggregate(posts, comments)
        val chulsoo = result.byTime.single { it.nick == "철수" }
        assertEquals(3, chulsoo.plainPosts)
        assertEquals(240L, chulsoo.views)
        assertEquals(1, chulsoo.received)                       // 해제 글에 단 댓글은 빼고 5번 글 댓글만
        assertEquals(0, chulsoo.concepts)                       // 개념글 수에는 넣지 않는다
        assertEquals(listOf("a", "b", "c"), result.popular.noConcept.map { it.title })
        assertTrue("해제" in result.popular.all.map { it.title })
        // 댓글을 건너뛰면 목록 댓글 수에서 뺀다.
        assertEquals(6, aggregate(posts, emptyList()).byTime.single { it.nick == "철수" }.received)
        // 추천 개념글이 없으면(실베만) 가리지 않는다.
        val noConcept = aggregate(posts.filter { it.no >= 3 }, comments)
        assertEquals(4, noConcept.byTime.single { it.nick == "철수" }.plainPosts)
        assertEquals("해제", noConcept.popular.noConcept.first().title)
    }

    @Test
    fun releasedFloorIgnoresAFewLowConceptPosts() {
        // 추천 개념글 10개 중 매니저가 올린 추천 1짜리 하나 → 아래 1개를 버리고 두 번째(추천 21). 추천 15인 일반 글은 해제로 보지 않는다.
        val concepts = List(10) { post(it + 1L, "영희", "younghee", at(9, it)).copy(concept = true, recommendConcept = true,
            recommends = if (it == 0) 1 else 20 + it) }
        val posts = concepts + List(3) { post(it + 20L, "철수", "chulsoo", at(10, it), comments = 1).copy(views = 10, recommends = 15) }
        val chulsoo = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, emptyList(),
            topN = 10, genericNicks = emptySet()).byTime.single { it.nick == "철수" }
        assertEquals(3, chulsoo.plainPosts)
        // 개념글이 적어도(추천 0·15·20) 가운데 값의 절반(7)이 기준이라, 추천 1~6인 일반 글은 그대로 둔다.
        val few = listOf(0, 15, 20).mapIndexed { i, r -> post(i + 1L, "영희", "younghee", at(9, i)).copy(concept = true, recommendConcept = true, recommends = r) } +
            List(3) { post(it + 20L, "철수", "chulsoo", at(10, it), comments = 1).copy(views = 10, recommends = 6) } +
            post(30, "철수", "chulsoo", at(11, 0), comments = 1).copy(views = 10, recommends = 7)
        assertEquals(3, GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, few, emptyList(),
            topN = 10, genericNicks = emptySet()).byTime.single { it.nick == "철수" }.plainPosts)
    }

    @Test
    fun sameShownValueRanksMoreUnderlyingCountFirst() {
        // 글 1개당 받은 댓글이 둘 다 2개(보이는 값 같음)면 받은 댓글이 많은(글이 많은) 영희가 앞선다. 활동시간은 철수가 길다.
        val posts = List(3) { post(it + 1L, "철수", "chulsoo", at(9, it * 10), comments = 2) } +
            List(6) { post(it + 10L, "영희", "younghee", at(10, it), comments = 2) } +
            List(5) { post(it + 20L, "철수", "chulsoo", at(11, it * 10)).copy(concept = true) }
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, emptyList(),
            topN = 10, genericNicks = emptySet())
        assertEquals(listOf("영희", "철수"), result.users(RankingSort.AVG_REPLIES).map { it.nick })
    }

    @Test
    fun keywordsStripParticlesAndCountOncePerTitle() {
        assertEquals(setOf("갤창", "순위"), RankingKeywords.words("갤창은 갤창 순위는?? ㅋㅋㅋ"))
        assertEquals(setOf("고양이", "사진"), RankingKeywords.words("고양이 사진 ㅠㅠ"))  // '이'는 떼지 않는다
        assertEquals(emptySet(), RankingKeywords.words("ㅇㅇ 진짜 123 a"))
        assertEquals("갤러리", RankingKeywords.normalize("갤러리에서"))
        assertEquals(null, RankingKeywords.normalize("근데"))
        // 명사 끝 글자와 같은 한 글자 조사는 떼지 않는다.
        for (noun in listOf("민주주의", "전문가", "가속도", "마이크로", "결과")) assertEquals(noun, RankingKeywords.normalize(noun))
        val posts = listOf(
            post(1, "a", "a", at(10, 0)).copy(title = "롤 롤 패치"),
            post(2, "b", "b", at(10, 1)).copy(title = "패치 언제"),
            post(3, "c", "c", at(10, 2)).copy(title = "언제 패치")
        )
        val keywords = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day, posts, emptyList(),
            topN = 10, genericNicks = emptySet()).keywords
        assertEquals(listOf("패치" to 3, "언제" to 2), keywords)   // '롤'은 한 글자라 뺀다
    }

    @Test
    fun removesBumpedPostsFromTop() {
        fun p(no: Long) = post(no, "n", "u", at(10, 0))
        // 맨 위 50은 끌올된 옛 글
        assertEquals(listOf(105L, 104L, 103L), GalleryRankingCrawler.removeBumpedPosts(listOf(p(50), p(105), p(104), p(103))).map { it.no })
    }

    @Test
    fun parsesCommentsAndInfersYear() {
        val now = LocalDateTime.of(2026, 1, 2, 9, 0)
        val json = """{"comments":[
            {"name":"ㅇㅇ","user_id":"","ip":"118.235","reg_date":"01.02 08:52:32","memo":"하이","del_yn":"N","nicktype":"00","gallog_icon":""},
            {"name":"작년","user_id":"old","ip":"","reg_date":"12.31 23:59:00","memo":"끝","del_yn":"N","nicktype":"00","gallog_icon":"<img src='nik.gif'>","depth":1},
            {"name":"지움","user_id":"x","ip":"","reg_date":"01.02 08:00:00","memo":"","del_yn":"Y","nicktype":"00"},
            {"name":"댓글돌이","user_id":"","ip":"","reg_date":"01.02 08:00:00","memo":"","del_yn":"N","nicktype":"COMMENT_BOY"}
        ]}"""
        val comments = GalleryRankingCrawler.parseComments(json, now, postNo = 77)
        assertEquals(listOf("ㅇㅇ", "작년"), comments.map { it.nick })
        assertEquals(LocalDateTime.of(2025, 12, 31, 23, 59), comments[1].time)
        assertEquals(NickType.HALF, comments[1].nickType)
        assertEquals("118.235", comments[0].ip)
        assertEquals("https://gall.dcinside.com/nik.gif", comments[1].iconUrl)
        assertEquals(listOf(77L, 77L), comments.map { it.postNo })
        assertEquals(listOf(false, true), comments.map { it.reply })   // depth가 없으면 댓글, 1이면 답글
    }

    @Test
    fun commentsCarryTheirRequestOrderEvenWhenRepliesArriveOutOfOrder() {
        // 앞 요청일수록 늦게 답하는 가짜 서버. 댓글은 도착하는 대로 넘어오지만, 같이 넘어온 순서가 원래 요청 순서여야 한다.
        val client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val form = chain.request().body as okhttp3.FormBody
            val field = { name: String -> (0 until form.size).first { form.name(it) == name }.let(form::value) }
            val no = field("no").toLong()
            val page = field("comment_page").toInt()
            Thread.sleep((no % 4) + if (page == 1) 3 else 0)
            val body = """{"comments":[""" + listOf("a", "b").joinToString(",") {
                """{"name":"n","user_id":"u","ip":"","reg_date":"2026.10.17 10:00:00","memo":"$no-$page-$it","del_yn":"N","nicktype":"00","gallog_icon":""}"""
            } + "]}"
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                .body(okhttp3.ResponseBody.Companion.run { body.toResponseBody() }).build()
        }.build()
        val targets = CommentTargets().apply { for (no in 1L..120L) add(no, 1_000); close(120) } // 글당 10페이지, 1200장
        val seen = java.util.Collections.synchronizedList(ArrayList<Pair<Long, String>>())
        kotlinx.coroutines.runBlocking {
            GalleryRankingCrawler(client).collectComments(gallery, targets, { comment, order -> seen += order to comment.content }, {})
        }
        val expected = (1L..120L).flatMap { no -> (1..10).flatMap { page -> listOf("$no-$page-a", "$no-$page-b") } }
        assertTrue(seen.map { it.second } != expected, "가짜 서버가 순서를 섞지 못했다")
        assertEquals(expected.size, seen.map { it.first }.toSet().size, "순서가 겹친다")
        assertEquals(expected, seen.sortedBy { it.first }.map { it.second })
    }

    @Test
    fun cancellingCutsCommentRequestsInFlightAndReturnsTheirSlots() {
        // 댓글 답이 1분 동안 오지 않는 가짜 서버. 취소하면 받던 요청을 끊고 바로 끝나며, 동시 요청 칸을 모두 돌려줘야 한다.
        val stall = java.util.concurrent.CountDownLatch(1)
        val inFlight = java.util.concurrent.atomic.AtomicInteger()
        val started = java.util.concurrent.CountDownLatch(GalleryRankingCrawler.REQUEST_LIMIT)
        val client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            inFlight.incrementAndGet()
            started.countDown()
            try { stall.await(60, java.util.concurrent.TimeUnit.SECONDS) } finally { inFlight.decrementAndGet() }
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                .body(okhttp3.ResponseBody.Companion.run { """{"comments":[]}""".toResponseBody() }).build()
        }.build()
        val targets = CommentTargets().apply { for (no in 1L..200L) add(no, 1); close(200) }
        val limit = kotlinx.coroutines.sync.Semaphore(GalleryRankingCrawler.REQUEST_LIMIT)
        try {
            kotlinx.coroutines.runBlocking {
                val job = launch(kotlinx.coroutines.Dispatchers.Default) {
                    GalleryRankingCrawler(client).collectComments(gallery, targets, { _, _ -> }, {}, limit)
                }
                assertTrue(started.await(10, java.util.concurrent.TimeUnit.SECONDS), "일꾼이 요청을 다 보내지 않음")
                val begun = System.nanoTime()
                job.cancelAndJoin()
                val waited = (System.nanoTime() - begun) / 1_000_000
                assertTrue(waited < 2_000, "취소 뒤 ${waited}ms 기다림")
                assertEquals(0, inFlight.get(), "끊기지 않은 요청")
                assertEquals(GalleryRankingCrawler.REQUEST_LIMIT, limit.availablePermits, "돌려주지 않은 칸")
            }
        } finally { stall.countDown() }
    }

    @Test
    fun commentCrawlStopsSoonAfterCancelOrFailure() {
        // 정상 페이지만 계속 오는 가짜 서버. 취소·실패 뒤에는 받던 요청과 막 보내려던 요청(일꾼마다 하나씩)만 나가고 멈춰야 한다.
        // 고치기 전에는 남은 수천 장을 끝까지 받았다.
        // 200번째 뒤 요청은 취소·실패가 일어날 때까지 붙잡아, 서버 속도와 상관없이 그때 나가 있던 요청이 일꾼 수(50)를 넘지 않게 한다.
        val requests = java.util.concurrent.atomic.AtomicInteger()
        var gate = java.util.concurrent.CountDownLatch(1)
        val client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            if (requests.incrementAndGet() > 200) gate.await(10, java.util.concurrent.TimeUnit.SECONDS)
            Thread.sleep(2)
            val body = """{"comments":[{"name":"n","user_id":"u","ip":"","reg_date":"2026.10.17 10:00:00","memo":"m","del_yn":"N","nicktype":"00","gallog_icon":""}]}"""
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                .body(okhttp3.ResponseBody.Companion.run { body.toResponseBody() }).build()
        }.build()
        fun targets() = CommentTargets().apply { for (no in 1L..500L) add(no, 1_000); close(500) } // 5000장
        val crawler = GalleryRankingCrawler(client)
        kotlinx.coroutines.runBlocking {
            val job = launch(kotlinx.coroutines.Dispatchers.Default) { crawler.collectComments(gallery, targets(), { _, _ -> }, {}) }
            while (requests.get() < 200) kotlinx.coroutines.delay(1)
            job.cancel()
            gate.countDown()
            job.join()
            assertTrue(requests.get() <= 300, "취소 뒤 ${requests.get() - 200}건 더 요청")
        }
        requests.set(0)
        gate = java.util.concurrent.CountDownLatch(1)
        val failure = runCatching {
            kotlinx.coroutines.runBlocking {
                crawler.collectComments(gallery, targets(), { _, _ ->
                    if (requests.get() >= 200) { gate.countDown(); error("집계 실패") }
                }, {})
            }
        }.exceptionOrNull()
        assertEquals("집계 실패", failure?.message)
        assertTrue(requests.get() <= 300, "실패 뒤에도 ${requests.get()}건 요청")
    }

    @Test
    fun streamedCommentsInAnyArrivalOrderGiveTheInOrderResult() {
        // 동점 순위·첫 아이콘·말버릇 동점이 모두 생기게 만든다: 글 없는 사람들이 댓글 수가 같고, 댓글마다 아이콘이 다르며,
        // 하루짜리에서 'ㅋㅋ'와 'ㅇㅇ'를 6번씩 쓴 사람이 있다.
        val random = kotlin.random.Random(11)
        for (range in listOf(day..day, day..day.plusDays(6))) {
            val posts = (1..30L).map { no -> post(no, "글쓴이${no % 7}", "w${no % 7}", range.start.atTime(9, 0).plusMinutes(no * 37), comments = 3) }
            val comments = buildList {
                for (u in 0 until 12) repeat(4) {
                    add(RankingComment("댓글러$u", "c$u", "", NickType.HALF, range.start.atTime(10, 0).plusMinutes(random.nextLong(600)),
                        "말${random.nextInt(3)}", iconUrl = if (random.nextBoolean()) "" else "https://icon/$u/${random.nextInt(3)}"))
                }
                repeat(6) { add(comment("말버릇", "habit", range.start.atTime(12, it), "ㅋㅋ")) }
                repeat(6) { add(comment("말버릇", "habit", range.start.atTime(13, it), "ㅇㅇ")) }
                repeat(5) { add(comment("글쓴이1", "w1", range.start.atTime(14, it))) }
            }.shuffled(random)
            val inOrder = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.WEEK, range, posts, comments, Int.MAX_VALUE, emptySet())
            repeat(5) { round ->
                val streamed = GalleryRankingAggregator.Accumulator(range, emptySet()).apply {
                    posts.forEach(::addPost)
                    comments.withIndex().shuffled(kotlin.random.Random(round)).forEach { (i, c) -> addComment(c, i.toLong()) }
                }.result(gallery, RankingPeriod.WEEK, Int.MAX_VALUE)
                assertEquals(inOrder, streamed, "${range.start}~${range.endInclusive} round $round")
            }
            // 말버릇이 6:6 동점이면 원래 순서에서 먼저 나온 말을 고른다.
            if (range.start == range.endInclusive) assertEquals(comments.first { it.nick == "말버릇" }.content,
                inOrder.byTime.single { it.nick == "말버릇" }.topComment?.first)
        }
    }

    @Test
    fun textListsAllThreeSorts() {
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day,
            listOf(post(1, "철수", "chulsoo", at(10, 0))), listOf(comment("영희", "younghee", at(11, 0))),
            topN = 10, genericNicks = emptySet())
        val text = result.toText()
        // 해가 바뀌면 날짜 앞에 연도가 붙으므로(올해가 아닌 날짜) 앞·뒤만 본다.
        val title = text.lines()[0]
        assertTrue(title.startsWith("테스트 마이너 갤러리 ") && title.endsWith("10월 17일 갤창 리스트"), title)
        assertEquals("글 1개 · 댓글 1개", text.lines()[1])   // 하루는 날짜가 제목에 있어 둘째 줄에 다시 적지 않는다
        assertTrue("[활동시간 순위]" in text && "[글 순위]" in text && "[댓글 순위]" in text)
        assertTrue("1. 철수(chulsoo) — 글 1개" in text)
    }

    @Test
    fun headCountsTheWholeGalleryButRankingsSkipDefaultNicks() {
        // 맨 위 글·댓글 수는 갤 체급이라 기본 닉 유동까지, 순위·갤 요약은 기본 닉 유동을 투명인간으로 본다.
        val result = GalleryRankingAggregator.aggregate(gallery, RankingPeriod.DAY, day..day,
            listOf(post(1, "철수", "chulsoo", at(10, 0)), post(2, "ㅇㅇ", "", at(10, 1), ip = "1.2")),
            listOf(comment("영희", "younghee", at(11, 0)), comment("ㅇㅇ", "", at(11, 1), ip = "1.2"),
                comment("ㅇㅇ", "", day.plusDays(1).atTime(0, 1), ip = "1.2")),   // 기간 밖 댓글은 안 센다
            topN = 10, genericNicks = emptySet())
        assertEquals(2, result.postCount)
        assertEquals(2, result.commentCount)
        assertEquals(2, result.summary.participants)
        assertEquals(listOf("철수"), result.byPost.map { it.nick })
        assertEquals(100.0, result.summary.top10Share)   // 지분도 기본 닉 유동을 뺀 활동 중에서
    }
}

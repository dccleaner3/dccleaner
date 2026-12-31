package com.dccleaner.app.ranking

import com.dccleaner.app.runtime.KeepAwake
import com.dccleaner.app.runtime.ResultFiles
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.nio.file.Files
import kotlinx.datetime.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 디시 서버만 가짜로 두고 갤창랭킹을 처음부터 끝까지 만든다. 글 2개(각 댓글 3개), 댓글은 [commentGate]가 열릴 때까지 답하지 않는다. */
class GalleryRankingRunnerTest {
    init { com.dccleaner.app.network.FakeDc.noCommentListPace() }

    private val day = LocalDate(2026, 10, 17)
    private val request = GalleryRankingRequest("https://gall.dcinside.com/mgallery/board/lists/?id=test", RankingPeriod.DAY, day..day)
    private var commentGate = CountDownLatch(0)
    /** 켜면 디시가 모든 요청에 503으로 답한다. */
    @Volatile private var down = false
    /** 이 번호 글의 댓글만 디시가 늘 알 수 없는 응답(JSON 아님)으로 답한다. */
    @Volatile private var brokenComments: String? = null

    /** 2번 글은 개념글(조회 500), 1번 글은 일반 글(조회 100). 둘 다 댓글 3개. */
    private fun row(no: Long, nick: String, uid: String, time: String) = """
        <tr class="ub-content us-post" data-type="${if (no == 2L) "icon_recomtxt" else "icon_txt"}"><td class="gall_num">$no</td>
          <td class="gall_tit"><a href="/view?no=$no">갤창 순위 $no</a><a class="reply_numbox"><span class="reply_num">[3]</span></a></td>
          <td class="gall_writer ub-writer" data-nick="$nick" data-uid="$uid" data-ip=""></td>
          <td class="gall_date" title="2026-10-17 $time">$time</td><td class="gall_count">${if (no == 2L) 500 else 100}</td></tr>"""

    private val client = OkHttpClient.Builder().addInterceptor { chain ->
        if (down) return@addInterceptor Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(503)
            .message("Service Unavailable").body("".toResponseBody()).build()
        val url = chain.request().url
        val body = when {
            url.encodedPath == "/board/comment/" -> {
                commentGate.await(10, TimeUnit.SECONDS)
                val no = (chain.request().body as FormBody).let { form -> (0 until form.size).first { form.name(it) == "no" }.let(form::value) }
                if (no == brokenComments) "<html>안내</html>" else """{"comments":[""" + (0 until 3).joinToString(",") {
                    // 글마다 첫 댓글은 디시콘, 마지막 댓글은 답글.
                    val memo = if (it == 0) "<img class='written_dccon' src='https://dcimg5.dcinside.com/dccon.php?no=1'>" else "$no-$it"
                    """{"name":"댓글러","user_id":"commenter","ip":"","reg_date":"2026.10.17 11:0$it:00","memo":"$memo","del_yn":"N","nicktype":"00","gallog_icon":"","depth":${if (it == 2) 1 else 0}}"""
                } + "]}"
            }
            "/write/" in url.encodedPath -> "<html></html>"
            url.queryParameter("page") == "1" -> "<html><head><title>테스트 갤러리 - 마이너 갤러리</title></head><body>" +
                """<table class="gall_list"><tbody class="listwrap2">""" +
                row(2, "글쓴이", "writer", "10:30:00") + row(1, "글쓴이", "writer", "10:00:00") + "</tbody></table></body></html>"
            else -> """<html><title>테스트 갤러리 - 마이너 갤러리</title><table class="gall_list"><tbody class="listwrap2"></tbody></table></html>""" // 글 없는 목록
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
    }.build()

    private val original = GalleryRankingRunner.crawler
    /** PC 잠자기 막기를 잡은 수·놓은 수. */
    private val awake = AtomicInteger()
    private val asleep = AtomicInteger()

    init {
        GalleryRankingRunner.cancel()
        GalleryRankingRunner.crawler = GalleryRankingCrawler(client)
        KeepAwake.platform = { awake.incrementAndGet(); AutoCloseable { asleep.incrementAndGet() } }
    }

    @AfterTest fun restore() {
        commentGate.countDown()
        GalleryRankingRunner.cancel()
        GalleryRankingRunner.crawler = original
        KeepAwake.platform = null
    }

    /** 만들기가 끝나면(완성·건너뛰기·취소·실패) 잠자기 막기를 놓는다. 닫기는 결과를 알린 뒤라 잠깐 기다린다. */
    private fun assertReleasedAwake() {
        val until = System.currentTimeMillis() + 5_000
        while (asleep.get() < awake.get() && System.currentTimeMillis() < until) Thread.sleep(10)
        assertTrue(awake.get() >= 1, "잠자기 막기를 잡지 않음")
        assertEquals(awake.get(), asleep.get(), "잠자기 막기를 놓지 않음")
    }

    private fun awaitState(predicate: (GalleryRankingState) -> Boolean) = runBlocking {
        withTimeout(15_000) { GalleryRankingRunner.state.first(predicate) }
    }

    private fun awaitCommentStage() = awaitState {
        it is GalleryRankingState.Running && it.progress.stage == CrawlProgress.Stage.COMMENTS
    }

    /** 속도를 알려 주는 서버가 답하지 않거나 오류여도 랭킹은 그대로 끝난다. */
    @Test fun slowOrBrokenPaceServerDoesNotHoldTheRanking() {
        for (fetch in listOf<suspend () -> Int?>({ kotlinx.coroutines.awaitCancellation() }, { error("서버 오류") })) {
            GalleryRankingRunner.crawler = GalleryRankingCrawler(OkHttpRankingHttp(client), fetchPace = fetch)
            assertTrue(GalleryRankingRunner.start(request))
            assertIs<GalleryRankingState.Done>(awaitState { it !is GalleryRankingState.Running })
            GalleryRankingRunner.reset()
        }
    }

    /** 다 만들면 파일에 두고, 비어 있을 때 되살리고, 새로 만들기·취소(로그아웃)·실패면 지운다. 만드는 중엔 지난 결과를 남긴다. 깨진 파일은 되살리지 않고 지운다. */
    @Test fun keepsFinishedResultInAFile() {
        val savedDir = ResultFiles.dir
        val dir = Files.createTempDirectory("ranking").toFile()
        ResultFiles.dir = dir
        try {
            val file = File(dir, GalleryRankingStore.FILE)
            assertTrue(GalleryRankingRunner.start(request))
            val done = assertIs<GalleryRankingState.Done>(awaitState { it !is GalleryRankingState.Running })
            assertTrue(file.isFile)
            assertEquals(done.result.toText(extras = RankingExtra.entries),
                GalleryRankingStore.decode(file.readText())!!.result.toText(extras = RankingExtra.entries))

            // 앱이 새로 켜진 것처럼: 상태만 비우고 파일은 그대로 둔 뒤 되살린다.
            val text = file.readText()
            GalleryRankingRunner.reset()
            assertFalse(file.exists(), "새로 만들기는 파일도 지운다")
            file.writeText(text)
            assertTrue(GalleryRankingRunner.hasSaved())
            GalleryRankingRunner.restoreSaved()
            val back = assertIs<GalleryRankingState.Done>(GalleryRankingRunner.state.value)
            assertEquals(done.request, back.request)
            assertEquals(done.result.copy(icons = emptyMap(), cover = null), back.result.copy(icons = emptyMap(), cover = null))

            GalleryRankingRunner.cancel()
            assertFalse(file.exists(), "로그아웃(취소)은 파일도 지운다")

            file.writeText("지난 결과")
            commentGate = CountDownLatch(1)
            assertTrue(GalleryRankingRunner.start(request))
            awaitCommentStage()
            assertEquals("지난 결과", file.readText(), "만드는 중엔 지난 결과를 남긴다(도중에 프로세스가 죽어도 남게)")
            commentGate.countDown()
            assertIs<GalleryRankingState.Done>(awaitState { it !is GalleryRankingState.Running })
            assertTrue(GalleryRankingStore.decode(file.readText()) != null, "새 결과가 나오면 바꾼다")
            GalleryRankingRunner.reset()

            file.writeText(text)
            down = true
            assertTrue(GalleryRankingRunner.start(request))
            assertIs<GalleryRankingState.Failed>(awaitState { it !is GalleryRankingState.Running })
            assertFalse(file.exists(), "실패하면 지난 결과를 지운다")
            down = false
            GalleryRankingRunner.reset()

            file.writeText(text.substring(0, text.length / 2))
            GalleryRankingRunner.restoreSaved()
            assertEquals(GalleryRankingState.Idle, GalleryRankingRunner.state.value)
            assertFalse(file.exists(), "깨진 파일은 지운다")
        } finally {
            GalleryRankingRunner.cancel()
            ResultFiles.dir = savedDir
        }
    }

    @Test fun collectsPostsAndComments() {
        assertTrue(GalleryRankingRunner.start(request))
        val done = assertIs<GalleryRankingState.Done>(awaitState { it !is GalleryRankingState.Running }).result
        assertFalse(done.commentsSkipped)
        assertFalse(done.commentsMissing)
        assertEquals(2, done.postCount)
        assertEquals(6, done.commentCount)
        assertEquals(listOf("댓글러(commenter)"), done.byComment.map { it.displayName })
        // 목록과 댓글 응답에서 읽은 새 지표가 끝까지 이어진다.
        val writer = done.byPost.single()
        assertEquals(3, writer.received)   // 개념글(2번, 댓글 3)은 빼고 센다
        assertEquals(1, writer.concepts)
        assertEquals(100L, writer.views)   // 개념글(2번, 조회 500)은 빼고 센다
        val commenter = done.byComment.single()
        assertEquals(2, commenter.dccons)
        assertEquals(4, commenter.realComments)
        // 글쓴이 글에 남(댓글러)이 단 댓글 6개, 글쓴이가 단 답글은 없다.
        assertEquals(6, writer.commentsFromOthers)
        assertEquals(0, writer.answered)
        assertEquals(GallerySummary(participants = 2, posters = 1, commenters = 1, top10Share = 100.0, concepts = 1), done.summary)
        assertEquals(listOf("갤창 순위 2", "갤창 순위 1"), done.popular.all.map { it.title })
        assertEquals(listOf("갤창 순위 1"), done.popular.noConcept.map { it.title })
        assertEquals(listOf("갤창" to 2, "순위" to 2), done.keywords)
        assertTrue("[부문별 1위]" in done.toText(extras = RankingExtra.entries))
        assertReleasedAwake()
    }

    @Test fun aCommentPageThatNeverComesIsFlaggedOnTheResult() {
        brokenComments = "1"
        assertTrue(GalleryRankingRunner.start(request))
        val done = assertIs<GalleryRankingState.Done>(awaitState { it !is GalleryRankingState.Running }).result
        assertTrue(done.commentsMissing)
        assertEquals(3, done.commentCount) // 2번 글 댓글만 셌다
        assertTrue(done.countingRules().first().second.any { it.first == "받지 못한 댓글" })
        assertReleasedAwake()
    }

    @Test fun skippingCommentsBuildsAPostOnlyResult() {
        commentGate = CountDownLatch(1)
        assertTrue(GalleryRankingRunner.start(request))
        awaitCommentStage()
        GalleryRankingRunner.skipComments()
        // 결과가 나오기 전에도 건너뛰는 중으로 보여야 한다(화면을 다시 열어도).
        assertTrue((GalleryRankingRunner.state.value as GalleryRankingState.Running).progress.skipping)
        commentGate.countDown() // 멈춘 뒤 도착한 댓글은 버려져야 한다
        val done = assertIs<GalleryRankingState.Done>(awaitState { it !is GalleryRankingState.Running }).result
        assertTrue(done.commentsSkipped)
        assertFalse(done.commentsMissing, "건너뛴 결과는 받지 못한 댓글로 알리지 않는다")
        assertEquals(2, done.postCount)
        assertEquals(0, done.commentCount)
        assertTrue(done.byComment.isEmpty())
        assertEquals(listOf("글쓴이(writer)"), done.byPost.map { it.displayName }) // 댓글만 쓴 사람은 순위에 없다
        assertEquals(RankingSort.entries.filterNot { it.needsComments }, done.availableSorts)
        // 인기글·키워드는 글만으로 세서 남는다(원래 집계에서 빌려 온다). 가짜 서버 목록엔 대문이 없다.
        assertEquals(RankingExtra.entries - RankingExtra.COVER, done.availableExtras)
        assertEquals(listOf("갤창" to 2, "순위" to 2), done.keywords)
        assertEquals(2, done.popular.all.size)
        // 글 목록에서 센 받은 댓글은 남고, 모으다 만 댓글로 센 디시콘·실댓은 없다.
        assertEquals(3, done.byPost.single().received)
        // 삭제된 글은 글 번호로만 세서 건너뛰어도 남는다.
        assertTrue("삭제된 글" in done.toText(extras = RankingExtra.entries))
        val text = done.toText(extras = RankingExtra.entries)
        assertFalse("[댓글 순위]" in text || "디시콘" in text || "실댓" in text || "댓글 단 사람" in text)
        assertReleasedAwake()
    }

    @Test fun cancellingDuringCommentsLeavesNoResult() {
        commentGate = CountDownLatch(1)
        assertTrue(GalleryRankingRunner.start(request))
        awaitCommentStage()
        GalleryRankingRunner.cancel()
        commentGate.countDown()
        Thread.sleep(300) // 늦게 끝난 일꾼이 결과로 덮어쓰지 않는지 본다
        assertEquals(GalleryRankingState.Idle, GalleryRankingRunner.state.value)
        assertReleasedAwake()
    }

    @Test fun unreachableGalleryFailsWithMessageAndCanRetry() {
        down = true
        assertTrue(GalleryRankingRunner.start(request))
        val failed = assertIs<GalleryRankingState.Failed>(awaitState { it !is GalleryRankingState.Running })
        assertEquals("디시인사이드가 응답하지 않아요. 인터넷 연결을 확인하고 잠시 후 다시 시도해 주세요", failed.message)
        assertFalse(failed.badInput, "맞는 주소를 틀렸다고 하지 않는다")
        assertReleasedAwake()
        down = false // 디시가 돌아오면 같은 조건으로 다시 만들 수 있다
        assertTrue(GalleryRankingRunner.start(request))
        assertIs<GalleryRankingState.Done>(awaitState { it !is GalleryRankingState.Running })
    }

    /**
     * 글 400개(목록 4쪽, 글마다 댓글 1~2쪽)를 느린 가짜 디시로 만든다. 목록을 읽는 동안 댓글도 받기 시작하고,
     * 디시에 동시에 나간 요청은 목록·댓글 합쳐 50개, 목록은 3개를 넘지 않는다. 댓글 쪽은 모두 한 번씩만 받는다.
     */
    @Test fun commentsStartWhileTheListIsReadAndStayWithinTheRequestLimit() {
        val total = AtomicInteger(); val lists = AtomicInteger()
        val maxTotal = AtomicInteger(); val maxLists = AtomicInteger()
        val commentsDuringList = AtomicInteger()
        val pagesAsked = java.util.concurrent.ConcurrentHashMap<String, Int>()
        val posts = (0 until 400).map { i -> 1000L - i }
        fun commentCount(no: Long) = if (no % 9 == 0L) 150 else 1 + (no % 5).toInt()
        // 23:59부터 1분씩 앞으로(목록처럼 최근 글부터).
        fun time(no: Long) = day.atTime(23, 59).minusMinutes(1000 - no).toLocalTime()
        fun listRow(no: Long) = "<tr class=\"ub-content us-post\" data-type=\"icon_txt\"><td class=\"gall_num\">$no</td>" +
            "<td class=\"gall_tit\"><a href=\"/view?no=$no\">글 $no</a><a class=\"reply_numbox\"><span class=\"reply_num\">[${commentCount(no)}]</span></a></td>" +
            "<td class=\"gall_writer ub-writer\" data-nick=\"닉${no % 13}\" data-uid=\"u${no % 13}\" data-ip=\"\"></td>" +
            "<td class=\"gall_date\" title=\"2026-10-17 ${time(no)}:00\">x</td><td class=\"gall_count\">1</td></tr>"
        val slow = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            val isComment = url.encodedPath == "/board/comment/"
            val isList = "/lists/" in url.encodedPath
            maxTotal.accumulateAndGet(total.incrementAndGet(), ::maxOf)
            if (isList) maxLists.accumulateAndGet(lists.incrementAndGet(), ::maxOf)
            if (isComment && lists.get() > 0) commentsDuringList.incrementAndGet()
            try {
                Thread.sleep(if (isList) 60 else 15)
                val page = url.queryParameter("page")?.toInt() ?: 1
                val body = when {
                    isComment -> {
                        val form = chain.request().body as FormBody
                        fun field(name: String) = (0 until form.size).first { form.name(it) == name }.let(form::value)
                        val key = field("no") + "/" + field("comment_page")
                        pagesAsked.merge(key, 1, Int::plus)
                        "{\"comments\":[{\"name\":\"댓글러\",\"user_id\":\"c$key\",\"ip\":\"\",\"reg_date\":\"2026.10.17 23:59:00\"," +
                            "\"memo\":\"$key\",\"del_yn\":\"N\",\"nicktype\":\"00\",\"gallog_icon\":\"\"}]}"
                    }
                    "/write/" in url.encodedPath -> "<html></html>"
                    else -> "<html><head><title>테스트 갤러리 - 마이너 갤러리</title></head><body><table class=\"gall_list\"><tbody class=\"listwrap2\">" +
                        posts.drop((page - 1) * 100).take(100).joinToString("") { listRow(it) } + "</tbody></table></body></html>"
                }
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body.toResponseBody()).build()
            } finally {
                total.decrementAndGet()
                if (isList) lists.decrementAndGet()
            }
        }.build()
        GalleryRankingRunner.crawler = GalleryRankingCrawler(slow)
        assertTrue(GalleryRankingRunner.start(request))
        val done = assertIs<GalleryRankingState.Done>(awaitState { it !is GalleryRankingState.Running }).result
        val expectedPages = posts.sumOf { (commentCount(it) + 99) / 100 }
        assertEquals(400, done.postCount)
        assertEquals(expectedPages, pagesAsked.size, "받지 못한 댓글 쪽이 있음")
        assertTrue(pagesAsked.values.all { it == 1 }, "같은 댓글 쪽을 두 번 받음")
        assertEquals(expectedPages, done.commentCount)
        assertTrue(maxTotal.get() <= GalleryRankingCrawler.REQUEST_LIMIT, "동시 요청 ${maxTotal.get()}개")
        assertEquals(3, maxLists.get(), "목록 동시 요청")
        assertTrue(commentsDuringList.get() > 0, "목록을 다 읽은 뒤에야 댓글을 받기 시작함")
        assertReleasedAwake()
    }

    /**
     * 목록 1~3쪽(글 2개씩)은 받고 4쪽이 계속 503이라 목록이 실패하는데(다시 받기 포함 약 9초), 그때 댓글 요청은 1분 동안 답이 없다.
     * 받던 댓글 요청을 끊고 실패를 바로 알려야 한다(고치기 전에는 댓글 요청이 끝날 때까지 실패 표시가 늦었다).
     */
    @Test fun listFailureShowsAtOnceEvenWithCommentRequestsInFlight() {
        val stall = CountDownLatch(1)
        val commentsInFlight = AtomicInteger()
        val maxComments = AtomicInteger()
        val failing = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            fun reply(code: Int, body: String) = Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code)
                .message("x").body(body.toResponseBody()).build()
            when {
                url.encodedPath == "/board/comment/" -> {
                    maxComments.accumulateAndGet(commentsInFlight.incrementAndGet(), ::maxOf)
                    try { stall.await(60, TimeUnit.SECONDS) } finally { commentsInFlight.decrementAndGet() }
                    reply(200, """{"comments":[]}""")
                }
                "/write/" in url.encodedPath -> reply(200, "<html></html>")
                url.queryParameter("page") == "4" -> reply(503, "")
                else -> {
                    val page = url.queryParameter("page")!!.toLong()
                    reply(200, "<html><head><title>테스트 갤러리 - 마이너 갤러리</title></head><body>" +
                        """<table class="gall_list"><tbody class="listwrap2">""" +
                        row(8 - 2 * page, "글쓴이", "writer", "${13 - page}:30:00") + row(7 - 2 * page, "글쓴이", "writer", "${13 - page}:00:00") +
                        "</tbody></table></body></html>")
                }
            }
        }.build()
        // 실제로는 몇 분 기다린다. 시험은 5초만에 그만두게 한다.
        GalleryRankingRunner.crawler = GalleryRankingCrawler(failing, listGiveUpMillis = 5_000)
        try {
            val begun = System.currentTimeMillis()
            assertTrue(GalleryRankingRunner.start(request))
            // 목록 실패까지 약 9초. 댓글 요청을 기다렸다면 1분 넘게 걸린다(awaitState는 15초에 멈춘다).
            val failed = assertIs<GalleryRankingState.Failed>(awaitState { it !is GalleryRankingState.Running })
            val took = System.currentTimeMillis() - begun
            assertEquals("디시인사이드가 응답하지 않아요. 인터넷 연결을 확인하고 잠시 후 다시 시도해 주세요", failed.message)
            assertTrue(maxComments.get() > 0, "목록이 실패할 때 받던 댓글 요청이 없었음")
            assertTrue(took < 12_000, "실패를 ${took}ms 뒤에 알림")
            val until = System.currentTimeMillis() + 2_000
            while (commentsInFlight.get() > 0 && System.currentTimeMillis() < until) Thread.sleep(10)
            assertEquals(0, commentsInFlight.get(), "끊기지 않은 댓글 요청")
            assertReleasedAwake()
        } finally { stall.countDown() }
    }

    @Test fun skipOutsideCommentStageDoesNothing() {
        GalleryRankingRunner.skipComments()
        assertEquals(GalleryRankingState.Idle, GalleryRankingRunner.state.value)
    }

    /** 메모리가 모자라면(큰 연간 집계) 앱이 꺼지거나 "만드는 중"에 멈추지 않고 실패로 끝나 다시 시도할 수 있다. */
    @Test fun outOfMemoryEndsAsAFailure() {
        GalleryRankingRunner.crawler = GalleryRankingCrawler(object : RankingHttp {
            override suspend fun get(url: String): RankingHttp.Reply? = throw OutOfMemoryError("test")
            override suspend fun post(url: String, form: List<Pair<String, String>>, headers: Map<String, String>): RankingHttp.Reply? = null
            override suspend fun bytes(url: String): ByteArray? = null
        })
        assertTrue(GalleryRankingRunner.start(request))
        val failed = assertIs<GalleryRankingState.Failed>(awaitState { it !is GalleryRankingState.Running })
        assertEquals("잠시 후 다시 시도해 주세요", failed.message)
        assertReleasedAwake()
        assertTrue(GalleryRankingRunner.start(request), "실패 뒤 다시 시작하지 못함")
    }
}

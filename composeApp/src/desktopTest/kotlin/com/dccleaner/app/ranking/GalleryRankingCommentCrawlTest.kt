package com.dccleaner.app.ranking

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 앱(OkHttp) 댓글 수집: 순서·취소·실패 뒤 멈춤. 집계·풀기 시험은 공용 GalleryRankingTest(앱·사파리 모두 돈다). */
class GalleryRankingCommentCrawlTest {
    init { com.dccleaner.app.network.FakeDc.noCommentListPace() }

    private val gallery = RankingGallery("test", GalleryKind.MINOR, "테스트 마이너 갤러리")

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
    fun aCommentPageThatNeverComesIsCountedAsMissed() {
        // 2번 글 댓글만 계속 이상한 응답(JSON 아님)을 주는 가짜 서버. 그 쪽만 빼고 끝내되, 뺀 쪽 수를 남겨 결과에 알릴 수 있어야 한다.
        val client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val form = chain.request().body as okhttp3.FormBody
            val no = (0 until form.size).first { form.name(it) == "no" }.let(form::value).toLong()
            val body = if (no == 2L) "<html>안내</html>" else """{"comments":[]}"""
            okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                .body(okhttp3.ResponseBody.Companion.run { body.toResponseBody() }).build()
        }.build()
        val targets = CommentTargets().apply { for (no in 1L..3L) add(no, 1); close(3) }
        kotlinx.coroutines.runBlocking {
            GalleryRankingCrawler(client).collectComments(gallery, targets, { _, _ -> }, {})
        }
        assertEquals(3, targets.finishedPages)
        assertEquals(1, targets.missedPages)
    }
}

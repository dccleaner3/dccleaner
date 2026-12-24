package com.dccleaner.app.ranking

import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.ranking.CrawlProgress
import com.dccleaner.app.ranking.GalleryRankingCrawler
import com.dccleaner.app.ranking.GalleryRankingRequest
import com.dccleaner.app.ranking.GalleryRankingRunner
import com.dccleaner.app.ranking.GalleryRankingState
import com.dccleaner.app.ranking.GalleryRankingStore
import com.dccleaner.app.ranking.RankingPeriod
import com.dccleaner.app.ranking.RankingExtra
import com.dccleaner.app.ranking.toText
import com.dccleaner.app.runtime.KeepAwake
import com.dccleaner.app.runtime.ResultFiles
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** QA(흐름): 갤창랭킹을 갤 A로 만들다 취소·건너뛰기 → 바로 갤 B로. B 결과·파일에 A가 섞이지 않는지. */
class RankingFlowTest {
    init { FakeDc.noCommentListPace() }

    private val day = LocalDate(2026, 10, 17)
    private fun request(id: String) = GalleryRankingRequest("https://gall.dcinside.com/mgallery/board/lists/?id=$id", RankingPeriod.DAY, day..day)
    @Volatile private var slowCommentsFor: String? = null

    private fun row(no: Long, nick: String, uid: String, time: String) = """
        <tr class="ub-content us-post" data-type="icon_txt"><td class="gall_num">$no</td>
          <td class="gall_tit"><a href="/view?no=$no">제목 $no</a><a class="reply_numbox"><span class="reply_num">[2]</span></a></td>
          <td class="gall_writer ub-writer" data-nick="$nick" data-uid="$uid" data-ip=""></td>
          <td class="gall_date" title="2026-10-17 $time">$time</td><td class="gall_count">10</td></tr>"""

    private val dc = FakeDc { request ->
        val url = request.url
        if (url.encodedPath == "/board/comment/") {
            val id = FakeDc.form(request, "id").orEmpty()
            if (id == slowCommentsFor) Thread.sleep(400)
            val who = if (id == "ga") "에이댓글러" to "acmt" else "비댓글러" to "bcmt"
            return@FakeDc FakeDc.ok("""{"comments":[""" + (0 until 2).joinToString(",") {
                """{"name":"${who.first}","user_id":"${who.second}","ip":"","reg_date":"2026.10.17 11:0$it:00","memo":"m$it","del_yn":"N","nicktype":"00","gallog_icon":"","depth":0}"""
            } + "]}")
        }
        if ("/write/" in url.encodedPath) return@FakeDc FakeDc.ok("<html></html>")
        val id = url.queryParameter("id").orEmpty()
        val (nick, uid) = if (id == "ga") "에이글쓴이" to "awriter" else "비글쓴이" to "bwriter"
        val rows = if (url.queryParameter("page") == "1") (0 until 6).joinToString("") { row(100L - it, nick, uid, "10:0$it:00") } else ""
        FakeDc.ok("""<html><head><title>$id 갤러리 - 마이너 갤러리</title></head><body><table class="gall_list"><tbody class="listwrap2">$rows</tbody></table></body></html>""")
    }

    private val original = GalleryRankingRunner.crawler
    private val savedDir = ResultFiles.dir
    private val dir: File = Files.createTempDirectory("qa-ranking").toFile()

    init {
        GalleryRankingRunner.cancel()
        GalleryRankingRunner.crawler = GalleryRankingCrawler(dc.client)
        KeepAwake.platform = { AutoCloseable {} }
        ResultFiles.dir = dir
    }

    @AfterTest fun restore() {
        GalleryRankingRunner.cancel()
        GalleryRankingRunner.crawler = original
        KeepAwake.platform = null
        ResultFiles.dir = savedDir
        FakeDc.close(dc)
    }

    private fun await(predicate: (GalleryRankingState) -> Boolean) = runBlocking { withTimeout(30_000) { GalleryRankingRunner.state.first(predicate) } }

    private fun assertOnlyB(done: GalleryRankingState.Done) {
        val text = done.result.toText(extras = RankingExtra.entries)
        assertFalse("에이" in text, "B 결과에 A 사람이 섞임: $text")
        assertTrue("비글쓴이" in text, text)
        assertFalse(done.result.commentsSkipped, "A에서 누른 건너뛰기가 B로 넘어옴")
        assertEquals(6, done.result.postCount)
        assertEquals(12, done.result.commentCount)
        val saved = GalleryRankingStore.decode(File(dir, GalleryRankingStore.FILE).readText())!!
        assertEquals("gb", saved.result.gallery.id)
    }

    @Test fun cancelDuringCommentsThenAnotherGalleryRightAway() {
        slowCommentsFor = "ga"
        assertTrue(GalleryRankingRunner.start(request("ga")))
        await { it is GalleryRankingState.Running && it.progress.stage == CrawlProgress.Stage.COMMENTS }
        GalleryRankingRunner.cancel()
        assertTrue(GalleryRankingRunner.start(request("gb")))
        assertFalse(GalleryRankingRunner.start(request("gb")), "만드는 중에 두 번 시작됨")
        val done = assertIs<GalleryRankingState.Done>(await { it !is GalleryRankingState.Running })
        Thread.sleep(1_000) // A의 늦은 댓글 응답
        assertIs<GalleryRankingState.Done>(GalleryRankingRunner.state.value)
        assertOnlyB(done)
    }

    @Test fun skipThenCancelThenAnotherGalleryCollectsComments() {
        slowCommentsFor = "ga"
        assertTrue(GalleryRankingRunner.start(request("ga")))
        await { it is GalleryRankingState.Running && it.progress.stage == CrawlProgress.Stage.COMMENTS }
        GalleryRankingRunner.skipComments()
        GalleryRankingRunner.cancel()
        assertTrue(GalleryRankingRunner.start(request("gb")))
        val done = assertIs<GalleryRankingState.Done>(await { it !is GalleryRankingState.Running })
        assertOnlyB(done)
    }
}

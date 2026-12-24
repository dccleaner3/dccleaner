package com.dccleaner.app.userposts

import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.ranking.GalleryRankingCrawler
import com.dccleaner.app.runtime.KeepAwake
import com.dccleaner.app.runtime.ResultFiles
import com.dccleaner.app.userposts.UserPostSearchRequest
import com.dccleaner.app.userposts.UserPostSearchRunner
import com.dccleaner.app.userposts.UserPostSearchState
import com.dccleaner.app.userposts.UserPostSearchStore
import com.dccleaner.app.userposts.UserPostTargetKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * QA(흐름): 반고닉 글 찾기 실행기(UserPostSearchRunner)를 가짜 디시로 돌린다 — 실패 뒤 다시, 멈춘 뒤 다시, 다른 갤러리로 새로, 앱 재시작 뒤 이어서.
 * 갤러리마다 범위 3개("" → -20000 → -10000 → 끝), 범위마다 1쪽 20줄. 유동 1.2 글은 범위마다 2개.
 */
class UserPostSearchRunnerFlowTest {
    @Volatile private var delayMillis = 0L
    @Volatile private var startDelayMillis = 0L
    /** 켜면 검색 요청이 500. */
    @Volatile private var searchDown = false
    private val searchCalls = AtomicInteger()

    private fun row(no: Long, ip: String) =
        """<tr class="ub-content us-post" data-no="$no" data-type="icon_txt"><td class="gall_num">$no</td>""" +
            """<td class="gall_tit ub-word"><a href="/board/view/?id=g&no=$no">제목 $no</a></td>""" +
            """<td class="gall_writer ub-writer" data-nick="ㅇㅇ" data-uid="" data-ip="$ip" data-loc="list"><span class="nickname"><em>ㅇㅇ</em></span></td>""" +
            """<td class="gall_date" title="2026-10-21 23:28:52">23:28</td><td class="gall_count">6</td><td class="gall_recommend">1</td></tr>"""

    private fun base(id: String) = if (id == "ga") 100_000L else 500_000L

    /** 범위 [w] 1쪽. 줄 번호는 갤러리·범위마다 다르다. 0·10번째 줄이 1.2 유동. */
    private fun searchPage(id: String, w: String): String {
        val index = listOf("", "-20000", "-10000").indexOf(w).coerceAtLeast(0)
        val start = base(id) - index * 100
        val rows = (0 until 20).joinToString("") { i -> row(start - i, if (i % 10 == 0) "1.2" else "3.4") }
        val next = when (w) { "" -> "-20000"; "-20000" -> "-10000"; else -> null }
        val pager = "<em>1</em>" + (next?.let { """<a href="/mgallery/board/lists/?id=$id&page=1&search_pos=$it&s_type=search_name&s_keyword=x" class="search_next">다음 검색</a>""" } ?: "")
        return """<html><body><table class="gall_list"><tbody>$rows</tbody></table><div class="bottom_paging_wrap re"><div class="bottom_paging_box iconpaging">$pager</div></div></body></html>"""
    }

    /** 갤러리 [id]가 그 갤러리일 때 맞는 글 번호(최신순). */
    private fun expected(id: String) = (0 until 3).flatMap { w -> listOf(0, 10).map { base(id) - w * 100 - it } }

    private val dc = FakeDc { request ->
        val url = request.url
        val id = url.queryParameter("id").orEmpty()
        if (url.host != "gall.dcinside.com" || id !in setOf("ga", "gb")) return@FakeDc FakeDc.Reply(404, "")
        if (url.queryParameter("s_type") == "search_name") {
            searchCalls.incrementAndGet()
            if (delayMillis > 0) Thread.sleep(delayMillis)
            if (searchDown) return@FakeDc FakeDc.Reply(500, "")
            return@FakeDc FakeDc.ok(searchPage(id, url.queryParameter("search_pos").orEmpty()))
        }
        // 갤러리 확인·작성자 숨김 확인: 일반 목록 1쪽.
        if (startDelayMillis > 0) Thread.sleep(startDelayMillis)
        FakeDc.ok("""<html><head><title>$id 갤러리 - 마이너 갤러리</title></head><body><table class="gall_list"><tbody>${row(base(id) + 1, "9.9")}</tbody></table></body></html>""")
    }

    private val savedDir = ResultFiles.dir
    private val dir: File = Files.createTempDirectory("qa-userposts").toFile()

    private fun request(id: String) = UserPostSearchRequest("https://gall.dcinside.com/mgallery/board/lists/?id=$id", UserPostTargetKind.IP, "1.2", "ㅇㅇ")

    @BeforeTest fun setUp() {
        ResultFiles.dir = dir
        KeepAwake.platform = { AutoCloseable {} }
        val crawler = UserPostSearchRunner::class.java.getDeclaredField("crawler").apply { isAccessible = true }.get(null)
        crawler.javaClass.getDeclaredField("client").apply { isAccessible = true }.set(crawler, dc.client)
        crawler.javaClass.getDeclaredField("galleryResolver").apply { isAccessible = true }.set(crawler, GalleryRankingCrawler(dc.client))
        UserPostSearchRunner.clear()
    }

    @AfterTest fun tearDown() {
        UserPostSearchRunner.clear()
        ResultFiles.dir = savedDir
        KeepAwake.platform = null
        FakeDc.close(dc)
    }

    private fun await(predicate: (UserPostSearchState) -> Boolean): UserPostSearchState = runBlocking {
        withTimeout(30_000) { UserPostSearchRunner.state.first(predicate) }
    }

    private fun idle(s: UserPostSearchState) = s is UserPostSearchState.Active && !s.loading

    /** 실패 뒤 "더 찾기"로 같은 자리부터: 오류가 지워지고, 끝까지 찾으면 맞는 글이 한 번씩만. */
    @Test fun failedRoundThenRetryFindsEveryPostOnce() {
        searchDown = true
        UserPostSearchRunner.start(request("ga"))
        val failed = assertIs<UserPostSearchState.Active>(await { idle(it) })
        assertTrue(failed.error != null, "검색 실패가 오류로 보이지 않음: $failed")
        assertTrue(failed.posts.isEmpty())
        searchDown = false
        UserPostSearchRunner.loadMore(untilEnd = true)
        val done = assertIs<UserPostSearchState.Active>(await { idle(it) && (it as UserPostSearchState.Active).exhausted })
        assertNull(done.error)
        assertEquals(expected("ga"), done.posts.map { it.no })
    }

    /** '처음 글까지' 도중 다른 갤러리로 새로 찾기: 앞 갤러리 글이 섞이지 않고, 파일도 새 갤러리 것. */
    @Test fun newSearchWhileTheOldOneRunsShowsOnlyTheNewGallery() {
        delayMillis = 300
        UserPostSearchRunner.start(request("ga"))
        await { idle(it) }
        UserPostSearchRunner.loadMore(untilEnd = true)
        Thread.sleep(150) // 앞 갤러리 요청이 날아가는 중
        UserPostSearchRunner.start(request("gb"))
        val done = assertIs<UserPostSearchState.Active>(await {
            idle(it) && (it as UserPostSearchState.Active).target.gallery.id == "gb"
        })
        UserPostSearchRunner.loadMore(untilEnd = true)
        val end = assertIs<UserPostSearchState.Active>(await { idle(it) && (it as UserPostSearchState.Active).exhausted })
        Thread.sleep(1_000) // 늦게 끝난 앞 요청이 있으면 그사이 덮어쓴다
        val last = assertIs<UserPostSearchState.Active>(UserPostSearchRunner.state.value)
        assertEquals("gb", last.target.gallery.id)
        assertEquals(expected("gb"), last.posts.map { it.no }, "first=${done.posts.map { it.no }} end=${end.posts.map { it.no }}")
        val saved = UserPostSearchStore.decode(File(dir, UserPostSearchStore.FILE).readText())!!.first
        assertEquals("gb", saved.target.gallery.id)
        assertEquals(expected("gb"), saved.posts.map { it.no })
    }

    /** 멈춘 직후 바로 '처음 글까지' 다시: 같은 글이 두 번 들어가지 않고 끝까지 간다. */
    @Test fun stopThenResumeRightAwayKeepsEachPostOnce() {
        delayMillis = 200
        UserPostSearchRunner.start(request("ga"))
        await { idle(it) }
        repeat(3) {
            UserPostSearchRunner.loadMore(untilEnd = true)
            Thread.sleep(250)
            UserPostSearchRunner.stop()
        }
        UserPostSearchRunner.loadMore(untilEnd = true)
        val end = assertIs<UserPostSearchState.Active>(await { idle(it) && (it as UserPostSearchState.Active).exhausted })
        assertEquals(expected("ga"), end.posts.map { it.no })
    }

    /** 멈춘 결과를 앱을 다시 켠 것처럼 파일에서 되살려 이어 찾기: 이미 찾은 글을 다시 넣지 않고 끝까지. */
    @Test fun restoredStoppedSearchContinuesWithoutDuplicates() {
        UserPostSearchRunner.start(request("ga"))
        val first = assertIs<UserPostSearchState.Active>(await { idle(it) })
        UserPostSearchRunner.stop()
        Thread.sleep(500) // 멈춘 자리 저장
        val file = File(dir, UserPostSearchStore.FILE)
        val text = file.readText()
        // 앱을 다시 켠 것처럼: 상태를 비우고 파일만 남긴 뒤 되살린다.
        UserPostSearchRunner.clear()
        file.writeText(text)
        UserPostSearchRunner::class.java.getDeclaredField("restored").apply { isAccessible = true }.setBoolean(null, false)
        UserPostSearchRunner.restoreSaved()
        val restored = assertIs<UserPostSearchState.Active>(UserPostSearchRunner.state.value)
        assertEquals(first.posts.map { it.no }, restored.posts.map { it.no })
        assertTrue(!restored.loading, "되살린 결과가 찾는 중으로 남음")
        UserPostSearchRunner.loadMore(untilEnd = true)
        val end = assertIs<UserPostSearchState.Active>(await { idle(it) && (it as UserPostSearchState.Active).exhausted })
        assertEquals(expected("ga"), end.posts.map { it.no })
    }

    /** 찾는 중(Starting)에 멈추면 처음으로, 바로 다시 찾으면 정상. */
    @Test fun stopWhileStartingThenStartAgain() {
        startDelayMillis = 400
        UserPostSearchRunner.start(request("ga"))
        Thread.sleep(100)
        UserPostSearchRunner.stop()
        assertEquals(UserPostSearchState.Idle, UserPostSearchRunner.state.value)
        Thread.sleep(800) // 앞 실행의 늦은 응답
        assertEquals(UserPostSearchState.Idle, UserPostSearchRunner.state.value, "멈춘 검색이 늦게 되살아남")
        startDelayMillis = 0
        UserPostSearchRunner.start(request("gb"))
        val active = assertIs<UserPostSearchState.Active>(await { idle(it) })
        assertEquals("gb", active.target.gallery.id)
    }
}

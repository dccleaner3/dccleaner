package com.dccleaner.app.runtime

import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.network.FakeGallog
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import kotlinx.datetime.toKotlinLocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * 댓글 자동 정리(진짜 Cleaner + 진짜 감시 루프, 디시만 가짜). 켤 때 첫 글 목록이 "게시물이 없습니다."(로그인이 잠깐 풀린 비공개 갤로그,
 * 실제 모양 확인)나 리다이렉트 스크립트로 오면 기준이 0이 되어, 다음 확인에 예전에 쓴 글을 모두 "방금 쓴 글"로 보고 지켜본다.
 */
class OddDcResponseMonitorTest {
    @Test fun oldPostsAreNotWatchedAfterAGlitchyEmptyFirstList() = runBlocking {
        val listCalls = AtomicInteger()
        val commentFetches = AtomicInteger()
        val gallog = FakeGallog("tester").apply {
            add("posting", "22", "프로그래밍", "programming", 3, date = LocalDate.now().minusDays(30).toKotlinLocalDate())
            loggedIn = false
            beforeList = { _, _, page ->
                if (page == 1 && listCalls.incrementAndGet() >= 2) loggedIn = true
                null
            }
        }
        val dc = FakeDc { request ->
            if (request.url.host == "gall.dcinside.com" && request.url.encodedPath == "/board/comment/") {
                commentFetches.incrementAndGet()
                FakeDc.ok("""{"total_cnt":"1","comments":[{"no":"9","memo":"광고 링크","user_id":"spam1","name":"광고맨","ip":"","del_yn":"N","nicktype":"00"}]}""")
            } else gallog.route(request) ?: FakeDc.Reply(404, "")
        }
        val cleaner = Cleaner().also { FakeDc.attach(it, dc, "tester") }
        val job = launch {
            runCommentMonitor({ CommentMonitorConfig(cleaner, listOf("광고"), 0, 10, myUserId = "tester") }, System::currentTimeMillis)
        }
        try {
            // 세 번째 확인이 시작될 때까지(두 번째 확인의 댓글 조회가 끝날 때까지) 기다린다.
            withTimeoutOrNull(20_000) { while (listCalls.get() < 3) delay(50) }
            assertTrue(listCalls.get() >= 2, "두 번째 확인까지 가지 못함")
        } finally { job.cancelAndJoin(); FakeDc.close(dc) }
        assertEquals(0, commentFetches.get(), "켜기 전부터 있던 글 ${commentFetches.get()}개의 댓글을 '방금 쓴 글'처럼 확인함")
    }
}

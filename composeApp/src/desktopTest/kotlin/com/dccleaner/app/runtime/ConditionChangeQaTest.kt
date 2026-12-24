package com.dccleaner.app.runtime

import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.runtime.KeptPosts
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** QA: 조건을 바꿔 다시 시작(기기에 남는 "조건으로 남긴 글" 기억 포함), 함께 지우기 두 번째 단계에서 앱 종료. */
class ConditionChangeQaTest {
    private val root: File = Files.createTempDirectory("qa-flow-a").toFile()

    @AfterTest fun cleanUp() { KeptPosts.storeFile = null; root.deleteRecursively() }

    /** 글 번호(갤로그 no)별 추천·조회 수. 글 주소 no는 1_000_000 + 갤로그 no. */
    private fun QaRun.detailPages(recommend: (Int) -> Int, view: (Int) -> Int) {
        before = { req ->
            if (req.url.host == "gall.dcinside.com" && req.url.encodedPath.contains("/board/view")) {
                val no = (req.url.queryParameter("no")!!.toLong() - 1_000_000L).toInt()
                FakeDc.ok("""<html><body><div class="fr"><span class="gall_count">조회 ${view(no)}</span>
                    <span class="gall_reply_num">추천 ${recommend(no)}</span><span class="gall_comment"><a>댓글 0</a></span></div></body></html>""")
            } else null
        }
    }

    /** 1. 추천 5 이상 남김으로 돌린 뒤 기준을 10으로 올리거나 조회 기준으로 바꿔 다시: 지난 기억 때문에 지울 글을 남기지도, 남길 글을 지우지도 않는다. */
    @Test fun keptMemoryFollowsTheNewThresholds() = runBlocking {
        KeptPosts.storeFile = File(root, "kept.txt")
        QaRun { add("posting", "22", "프로그래밍", "programming", 6) }.use { run ->
            // 1: 추천 7·조회 50, 3: 추천 12·조회 500, 나머지 0
            run.detailPages(recommend = { mapOf(1 to 7, 3 to 12)[it] ?: 0 }, view = { mapOf(1 to 50, 3 to 500)[it] ?: 0 })
            assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "갤"), recordGuestbookLog = false,
                recommendFilterEnabled = true, minRecommendToKeep = 5))
            run.awaitStopped("first")
            assertEquals(setOf("1", "3"), run.gallog.live("posting").map { it.no.toString() }.toSet())
            // 조회 100 이상만 남김(추천 기준 끔): 1(조회 50)은 지우고 3(조회 500)은 남긴다.
            assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "갤"), recordGuestbookLog = false,
                viewFilterEnabled = true, minViewToKeep = 100))
            run.awaitStopped("second")
            assertTrue(run.controller.isCompleted.value, run.log)
            assertEquals(listOf("3"), run.gallog.live("posting").map { it.no.toString() })
            // 추천 20 이상만: 3(추천 12)도 지운다.
            assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "갤"), recordGuestbookLog = false,
                recommendFilterEnabled = true, minRecommendToKeep = 20))
            run.awaitStopped("third")
            assertEquals(emptyList(), run.gallog.live("posting").map { it.no.toString() })
        }
    }

    /** 2. 댓글 → 글 함께 지우기, 글 단계 도중 앱 종료 → 새 엔진으로 같은 설정 다시: 고르지 않은 글 갤러리·남길 댓글은 끝까지 안 지운다. */
    @Test fun appRestartInSecondPhaseKeepsPerTypeGalleriesAndConditions() = runBlocking {
        QaRun {
            for (i in 1..15) add("comment", "22", "프로그래밍", "programming", 1, text = if (i % 3 == 0) "남길 댓글$i" else "지울 댓글$i")
            add("posting", "22", "프로그래밍", "programming", 20)
            add("posting", "13", "고전게임", "oldgame", 20)
        }.use { run ->
            val held = CountDownLatch(1)
            val release = CountDownLatch(1)
            val postDeletes = AtomicInteger()
            run.before = { req ->
                if (QaRun.isDelete(req) && req.url.encodedPath.contains("/ajax/") && run.gallog.items.any { it.no.toString() == QaRun.no(req) && it.type == "posting" }
                    && postDeletes.incrementAndGet() == 4) { held.countDown(); release.await(20, TimeUnit.SECONDS) }
                null
            }
            fun start() = run.controller.startDeletion(listOf("22"), "comment", mapOf("22" to "프로그래밍"), recordGuestbookLog = false,
                commentContentFilterEnabled = true, commentRegexFilter = "지울",
                followUp = DeletePhase("posting", listOf("13"), mapOf("13" to "고전게임"), false, true, -1))
            assertTrue(start())
            assertTrue(held.await(20, TimeUnit.SECONDS), run.log)
            run.controller.interruptDeletion(notify = false)
            release.countDown()
            run.controller.close()
            run.controller = run.newController()
            assertTrue(start())
            run.awaitStopped("restart")
            assertTrue(run.controller.isCompleted.value, run.log)
            assertEquals(20, run.gallog.live("posting", "22").size, "고르지 않은 글 갤러리를 지움")
            assertEquals(0, run.gallog.live("posting", "13").size)
            assertTrue(run.gallog.live("comment").all { it.text.startsWith("남길") } && run.gallog.live("comment").size == 5)
        }
    }
}

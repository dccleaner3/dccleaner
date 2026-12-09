package com.dccleaner.app.runtime

import com.dccleaner.app.desktop.DesktopDeleteTaskStore
import com.dccleaner.app.model.retryTask
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.FakeDc
import com.dccleaner.app.network.FakeGallog
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * 진짜 Cleaner + 진짜 삭제 엔진, 디시만 가짜(FakeGallog: 2026-12-05 실제 공개 갤로그 모양). 진짜 디시에는 요청하지 않는다.
 * 기대: 끝나야 할 때 끝나고, 잘못된 오류로 멈추지 않고, 고르지 않은 갤러리를 지우지 않고, 개수가 맞는다.
 */
class OddDcResponseFlowTest {
    private class Run(maxRequests: Int = 800, setup: FakeGallog.() -> Unit) : AutoCloseable {
        val gallog = FakeGallog("tester").apply(setup)
        val dc = FakeDc(maxRequests) { gallog.route(it) ?: FakeDc.Reply(404, "") }
        val cleaner = Cleaner().also { FakeDc.attach(it, dc, "tester") }
        private val root = Files.createTempDirectory("odd-dc-flow").toFile()
        val storeRoot get() = root
        val store = DesktopDeleteTaskStore(root)
        val controller = DccleanerTaskController(store, timing = DccleanerExecutionTiming.Immediate).also { it.setCleaner(cleaner) }

        fun start(galleries: List<String>, type: String, newest: Boolean, regex: String = "") = controller.startDeletion(
            galleries, type, galleries.associateWith { "갤러리$it" }, recordGuestbookLog = false, deleteNewestFirst = newest,
            postContentFilterEnabled = regex.isNotEmpty() && type == "posting", postContentRegex = regex,
            commentContentFilterEnabled = regex.isNotEmpty() && type == "comment", commentRegexFilter = regex
        ).also { assertTrue(it, "시작 못 함") }

        /** 멈출 때까지 기다린다. [timeoutMillis] 안에 안 멈추면 실패. */
        suspend fun awaitStopped(label: String, timeoutMillis: Long = 20_000) {
            val stopped = withTimeoutOrNull(timeoutMillis) {
                delay(30)
                while (controller.isDeleting.value) delay(5)
                true
            }
            if (stopped == null) fail("$label: ${timeoutMillis}ms 안에 끝나지 않음 (요청 ${dc.requests.size}번, 삭제 요청 ${gallog.deleteCalls.size}번, 상한 도달 ${dc.capHit})")
        }

        val log get() = controller.deleteLog.value.joinToString(" | ")
        val deletedCount get() = controller.runResult.value?.counts?.deleted

        override fun close() { controller.close(); FakeDc.close(dc); root.deleteRecursively() }
    }

    /** 평범한 경우(기준선): 두 순서 × 전체/한 갤러리 × 글/댓글. 고른 갤러리만, 하나씩 한 번만 지우고 개수가 맞는다. */
    @Test fun normalRunsDeleteOnlyTheChosenGalleryOnceEach() = runBlocking {
        for (type in listOf("posting", "comment")) for (newest in listOf(false, true)) for (all in listOf(false, true)) {
            val label = "$type newest=$newest all=$all"
            Run {
                add(type, "22", "프로그래밍", "programming", 45)
                add(type, "13", "고전게임", "oldgame", 7)
            }.use { run ->
                val expected = run.gallog.live(type, if (all) null else "22").map { it.no.toString() }
                run.start(listOf(if (all) "" else "22"), type, newest)
                run.awaitStopped(label)
                assertTrue(run.controller.isCompleted.value, "$label 완료 안 됨: ${run.log}")
                assertEquals(expected.sorted(), run.gallog.deleteCalls.sorted(), "$label 지운 것")
                assertEquals(if (all) 0 else 7, run.gallog.live(type).size, "$label 남은 것")
                assertEquals(expected.size, run.deletedCount, "$label 지운 개수")
                assertFalse(run.dc.capHit, label)
            }
        }
    }

    /**
     * 최근 글부터 + 갤러리 하나: 마지막에 조건으로 남기는 글만 처음 보이는 쪽이 있으면, 지운 것이 없어 다음 쪽을 읽는다.
     * 실제 디시는 끝을 넘은 쪽에 리다이렉트 스크립트를 주는데, 앱이 이것을 "다른 갤러리 응답"으로 보고 오류로 멈춘다.
     */
    @Test fun newestFirstInOneGalleryFinishesWhenTheLastPageIsAllKept() = runBlocking {
        val problems = mutableListOf<String>()
        for (all in listOf(true, false)) {
            val label = if (all) "전체" else "갤러리 하나"
            Run {
                add("posting", "22", "프로그래밍", "programming", 5, text = "남길 글")
                add("posting", "22", "프로그래밍", "programming", 20, text = "지울 글")
            }.use { run ->
                run.start(listOf(if (all) "" else "22"), "posting", newest = true, regex = "지울")
                run.awaitStopped(label)
                if (!run.controller.isCompleted.value) problems += "$label: 20개 지운 뒤 완료가 아니라 멈춤(${run.controller.errorMessage.value}, 지운 글 ${run.gallog.deleteCalls.size}개)"
            }
        }
        assertTrue(problems.isEmpty(), problems.joinToString(" / "))
    }

    /** 같은 원인, 더 단순한 경우: 고른 갤러리 글이 모두 남길 글(한 쪽). */
    @Test fun newestFirstInOneGalleryFinishesWhenNothingIsToBeDeleted() = runBlocking {
        Run { add("comment", "22", "프로그래밍", "programming", 3, text = "남길 댓글") }.use { run ->
            run.start(listOf("22"), "comment", newest = true, regex = "지울")
            run.awaitStopped("모두 남김")
            assertTrue(run.controller.isCompleted.value, "지울 것이 없는 갤러리가 오류로 멈춤: ${run.controller.errorMessage.value}")
            assertEquals(0, run.gallog.deleteCalls.size)
        }
    }

    /** 로그인이 풀린 채 비공개 갤로그를 읽으면 "게시물이 없습니다." — 0개 지우고 "완료"라고 하면 안 된다(실제 비공개 갤로그로 모양 확인). */
    @Test fun loggedOutPrivateGallogIsNotReportedAsDone() = runBlocking {
        val problems = mutableListOf<String>()
        for (newest in listOf(false, true)) for (all in listOf(true, false)) {
            val label = "newest=$newest all=$all"
            Run {
                add("posting", "22", "프로그래밍", "programming", 30)
                loggedIn = false
            }.use { run ->
                run.start(listOf(if (all) "" else "22"), "posting", newest)
                run.awaitStopped(label)
                if (run.controller.isCompleted.value) problems += "$label: 로그인이 풀렸는데 '삭제 완료'(지운 수 ${run.deletedCount})"
            }
        }
        assertTrue(problems.isEmpty(), problems.joinToString(" / "))
    }

    /** 삭제 성공이라고 답했는데 목록에 계속 보이는 글(디시 지연 가정, 실제 확인 안 함): 최근 글부터 지우기가 끝나야 한다. */
    @Test fun newestFirstEndsWhenADeletedItemStaysListed() = runBlocking {
        Run(maxRequests = 300) {
            add("posting", "22", "프로그래밍", "programming", 1, sticky = true)
            add("posting", "22", "프로그래밍", "programming", 2)
        }.use { run ->
            run.start(listOf(""), "posting", newest = true)
            run.awaitStopped("목록에 남는 글")
            assertFalse(run.dc.capHit, "요청 상한(300)에 닿음 — 같은 글을 끝없이 지움 (삭제 요청 ${run.gallog.deleteCalls.size}번)")
            assertTrue(run.controller.isCompleted.value, run.log)
            assertEquals(3, run.gallog.deleteCalls.size, "${run.gallog.deleteCalls.groupingBy { it }.eachCount()}")
        }
    }

    /**
     * 기본 순서(끝 쪽부터 읽기) 중에 다른 곳에서 최근 글 20개가 지워져 뒤 글이 앞 쪽으로 당겨진다.
     * 이미 읽은 끝 쪽 글이 다음에 읽는 쪽에 또 나와 두 번 지우고 두 번 센다(1쪽부터 읽는 "최근 N일만"은 거른다).
     */
    @Test fun defaultOrderDoesNotDeleteOrCountTwiceWhenTheListShrinksWhileReading() = runBlocking {
        Run {
            add("posting", "22", "프로그래밍", "programming", 50)
            var shrunk = false
            beforeList = { _, _, page ->
                if (page == 2 && !shrunk) { shrunk = true; repeat(20) { items.removeAt(0) } }
                null
            }
        }.use { run ->
            run.start(listOf("22"), "posting", newest = false)
            run.awaitStopped("읽는 중 줄어듦")
            assertTrue(run.controller.isCompleted.value, run.log)
            val repeated = run.gallog.deleteCalls.groupingBy { it }.eachCount().filterValues { it > 1 }
            assertTrue(repeated.isEmpty(), "같은 글에 삭제 요청을 두 번 보냄: ${repeated.keys.sorted()}")
            assertEquals(30, run.deletedCount, "실제로 지운 것은 30개")
        }
    }

    /**
     * 기본 순서로 갤러리 하나를 읽다 끊긴 뒤(2쪽에서 503), 이어하기 전에 다른 곳에서 글이 많이 지워져 1쪽만 남았다.
     * 이어하기는 저장한 쪽 수대로 2쪽을 다시 읽는데, 실제 디시는 끝을 넘은 쪽에 리다이렉트 스크립트를 줘서
     * "다른 갤러리 응답"으로 오류가 나고, 다시 이어해도 같은 자리에서 또 멈춘다.
     */
    @Test fun resumeAfterTheGalleryShrankBelowTheSavedPageFinishes() = runBlocking {
        Run {
            add("posting", "22", "프로그래밍", "programming", 50)
            var failed = false
            beforeList = { _, _, page -> if (page == 2 && !failed) { failed = true; FakeDc.Reply(503, "") } else null }
        }.use { run ->
            run.start(listOf("22"), "posting", newest = false)
            run.awaitStopped("첫 실행")
            assertFalse(run.controller.isCompleted.value)
            val saved = run.store.getAll().single()
            synchronized(run.gallog) { repeat(35) { run.gallog.items.removeAt(0) } } // 다른 곳에서 지움: 15개(1쪽) 남음
            repeat(2) { attempt ->
                val task = run.store.getAll().singleOrNull() ?: saved
                run.controller.resumeDeletion(task)
                run.awaitStopped("이어하기 ${attempt + 1}")
                if (run.controller.isCompleted.value) return@runBlocking
            }
            fail("이어해도 두 번 다 멈춤: ${run.controller.errorMessage.value} | 남은 글 ${run.gallog.live("posting").size}개")
        }
    }

    /** 목록 한 쪽이 200 + 알림 스크립트로 오면(모양은 실제 확인 안 함) 그 쪽 글을 건너뛰고 "완료"라고 하면 안 된다. */
    @Test fun alertPageInTheMiddleIsNotSkippedSilently() = runBlocking {
        val problems = mutableListOf<String>()
        for (newest in listOf(false, true)) {
            val label = "newest=$newest"
            Run {
                add("posting", "22", "프로그래밍", "programming", 45)
                var served = false
                beforeList = { _, _, page ->
                    val target = if (newest) 1 else 2
                    if (page == target && !served) { served = true; FakeDc.ok(ALERT_PAGE) } else null
                }
            }.use { run ->
                run.start(listOf(""), "posting", newest)
                run.awaitStopped(label)
                val left = run.gallog.live("posting").size
                if (run.controller.isCompleted.value && left > 0) problems += "$label: 글 ${left}개가 남았는데 '완료'(지운 수 ${run.deletedCount})"
            }
        }
        assertTrue(problems.isEmpty(), problems.joinToString(" / "))
    }

    /** 기본 순서(끝 쪽부터 다 모은 뒤 지움): 모으는 사이 새 글 5개가 생겨 목록이 밀려도 옛 글을 하나도 건너뛰지 않는다. */
    @Test fun newPostsDuringDefaultOrderCollectionDoNotHideOldOnes() = runBlocking {
        Run { add("posting", "22", "프로그래밍", "programming", 85) }.use { run ->
            val old = run.gallog.live("posting").map { it.no }
            var inserted = false
            // 5·4쪽을 읽은 뒤 3쪽을 읽기 전에 새 글 5개 → 3쪽 끝 글 5개가 이미 읽은 4쪽으로 밀린다.
            run.gallog.beforeList = { _, _, page ->
                if (page == 3 && !inserted) { inserted = true; run.gallog.add("posting", "22", "프로그래밍", "programming", 5) }
                null
            }
            run.start(listOf("22"), "posting", newest = false)
            run.awaitStopped("기본 순서")
            assertTrue(run.controller.isCompleted.value, run.log)
            val left = run.gallog.live("posting").map { it.no }
            assertEquals(emptyList(), old.filter { it in left }, "남은 옛 글")
            assertEquals(run.gallog.deleteCalls.size, run.gallog.deleteCalls.toSet().size, "같은 글을 두 번 지움")
            assertFalse(run.dc.capHit)
        }
    }

    /** 최근 글부터: 1쪽을 다 남기고 2쪽으로 넘어간 뒤 1쪽 글이 다른 곳에서 빠져도 당겨진 글을 놓치지 않고, 남긴 글은 또 세지 않는다. */
    @Test fun earlierPageShrinkingDuringNewestFirstDoesNotHidePulledPosts() = runBlocking {
        val today = java.time.LocalDate.now()
        Run {
            add("posting", "22", "프로그래밍", "programming", 40, date = today.minusDays(10))
            add("posting", "22", "프로그래밍", "programming", 20, date = today) // 1쪽: 모두 남김(3일 안 지남)
        }.use { run ->
            val old = run.gallog.live("posting").filter { it.date != today }.map { it.no }
            var removed = false
            run.gallog.beforeList = { _, _, page ->
                if (page == 2 && !removed) { removed = true; run.gallog.items.removeAll(run.gallog.items.filter { it.date == today }.take(5)) }
                null
            }
            assertTrue(run.controller.startDeletion(listOf("22"), "posting", mapOf("22" to "갤러리22"), recordGuestbookLog = false,
                deleteNewestFirst = true, dateFilterEnabled = true, minPostAgeDaysToDelete = 3))
            run.awaitStopped("최근 글부터")
            assertTrue(run.controller.isCompleted.value, run.log)
            assertEquals(emptyList(), run.gallog.live("posting").filter { it.no in old }.map { it.no }, "남은 옛 글")
            assertEquals(old.sorted(), run.gallog.deleteCalls.map(String::toInt).sorted())
            // 1쪽에서 본 20개만 남김으로 센다(되돌아가 다시 읽은 1쪽의 15개를 또 세지 않는다).
            assertEquals(20, run.controller.runResult.value?.counts?.kept, run.log)
        }
    }

    /**
     * "내 글에 단 댓글만": 원글을 못 읽으면(5xx) 글 조건처럼 실패로 세어 3번 연속이면 멈춘다(예전엔 모두 남기고 "완료").
     * 멈추기 전 두 개는 남김으로 넘어가고, 이어서 하면 멈춘 댓글부터 다시 확인해 지운다.
     */
    @Test fun unreadableOriginalPostStopsInsteadOfKeepingEverything() = runBlocking {
        for (newest in listOf(false, true)) Run { add("comment", "22", "프로그래밍", "programming", 5) }.use { run ->
            var postPage = FakeDc.Reply(500, "")
            run.dc.route = { run.gallog.route(it) ?: if (it.url.host == "gall.dcinside.com") postPage else FakeDc.Reply(404, "") }
            assertTrue(run.controller.startDeletion(listOf("22"), "comment", mapOf("22" to "갤러리22"), recordGuestbookLog = false,
                deleteNewestFirst = newest, myPostFilterEnabled = true))
            run.awaitStopped("newest=$newest 원글 못 읽음")
            assertFalse(run.controller.isCompleted.value, "newest=$newest 원글을 못 읽었는데 완료: ${run.log}")
            val saved = run.store.getAll().single()
            assertEquals(com.dccleaner.app.model.DeleteTaskState.NETWORK_ERROR, saved.state)
            assertEquals(FAILURE_STREAK_PAUSE_MESSAGE, saved.statusMessage)
            assertTrue(run.gallog.deleteCalls.isEmpty())
            // 원글을 읽을 수 있게 되면(내 글) 이어서 모두 지운다.
            postPage = FakeDc.ok("""<div class="gall_writer ub-writer" data-uid="tester"></div>""")
            run.controller.resumeDeletion(saved)
            run.awaitStopped("newest=$newest 이어하기")
            assertTrue(run.controller.isCompleted.value, run.log)
            assertEquals(3, run.gallog.deleteCalls.size, "newest=$newest")
            assertEquals(2, run.gallog.live("comment").size, "newest=$newest")
        }
    }

    /**
     * "내 글에 단 댓글만"에서 띄엄띄엄 원글을 못 읽은 댓글은 "못 지움"으로 세고 원글 확인 필요 표시를 남긴다(예전엔 "남김").
     * 못 지운 것 다시 시도는 그 댓글만 원글을 다시 읽는다: 또 못 읽으면 못 지움(3번 연속이면 멈추고 이어하면 표시가 남아 있다),
     * 남의 글이면 남기고, 내 글이거나 원글이 지워졌으면(404) 지운다. 번호만 보고 남의 글에 단 댓글을 지우지 않는다.
     */
    @Test fun unreadableOriginalPostIsFailedAndRetryChecksItAgain() = runBlocking {
        for (newest in listOf(false, true)) Run { add("comment", "22", "프로그래밍", "programming", 5) }.use { run ->
            val label = "newest=$newest"
            // 댓글 번호 → 원글 글쓴이(null이면 500으로 못 읽음, "404"면 지워진 글).
            val writers = mutableMapOf<Int, String?>(1 to null, 2 to "tester", 3 to null, 4 to "tester", 5 to null)
            run.dc.route = { req ->
                run.gallog.route(req) ?: if (req.url.host == "gall.dcinside.com") {
                    val comment = (req.url.queryParameter("no")!!.toLong() - 1_000_000L).toInt()
                    when (val w = writers[comment]) {
                        null -> FakeDc.Reply(500, "")
                        "404" -> FakeDc.Reply(404, "")
                        else -> FakeDc.ok("""<div class="gall_writer ub-writer" data-uid="$w"></div>""")
                    }
                } else FakeDc.Reply(404, "")
            }
            assertTrue(run.controller.startDeletion(listOf("22"), "comment", mapOf("22" to "갤러리22"), recordGuestbookLog = false,
                deleteNewestFirst = newest, myPostFilterEnabled = true))
            run.awaitStopped("$label 처음")
            assertTrue(run.controller.isCompleted.value, "$label ${run.log}")
            assertEquals(listOf("2", "4"), run.gallog.deleteCalls.sorted(), label)
            val first = run.controller.runResult.value!!
            assertEquals(3, first.counts.failed, "$label 원글 못 읽은 댓글은 못 지움: ${first.counts}")
            assertEquals(0, first.counts.kept, label)
            assertEquals(listOf("1", "3", "5"), first.failures.commentNumbers.sorted(), label)
            assertEquals(setOf("1", "3", "5"), first.failures.postChecks.keys, label)

            // 다시 시도 1: 원글을 또 못 읽는다 → 지우지 않고 3번째에서 멈춘다. 멈춘 기록에도 표시가 남는다.
            run.controller.resumeDeletion(first.retryTask("")!!)
            run.awaitStopped("$label 다시 시도 1")
            assertFalse(run.controller.isCompleted.value, "$label ${run.log}")
            assertEquals(listOf("2", "4"), run.gallog.deleteCalls.sorted(), "$label 못 읽었는데 지움")
            val paused = run.store.getAll().single()
            assertEquals(com.dccleaner.app.model.DeleteTaskState.NETWORK_ERROR, paused.state)
            assertEquals(1, paused.retryPostNumbers.size, label)
            assertTrue(paused.retryPostNumbers.single() in paused.failures.postChecks, "$label 남은 댓글의 표시")
            assertEquals(2, paused.failures.commentNumbers.size, label)
            assertTrue(paused.failures.commentNumbers.all { it in paused.failures.postChecks }, "$label 또 못 읽은 댓글의 표시")

            // 앱을 다시 켠 것처럼 저장소에서 새로 읽어 이어 간다: 남은 댓글의 원글은 남의 글 → 남긴다.
            val left = paused.retryPostNumbers.single().toInt()
            writers[left] = "someone"
            run.controller.resumeDeletion(com.dccleaner.app.desktop.DesktopDeleteTaskStore(run.storeRoot).get(paused.id)!!)
            run.awaitStopped("$label 이어하기")
            assertTrue(run.controller.isCompleted.value, "$label ${run.log}")
            assertEquals(listOf("2", "4"), run.gallog.deleteCalls.sorted(), "$label 남의 글에 단 댓글을 지움")
            val second = run.controller.runResult.value!!
            assertEquals(2, second.counts.failed, "$label ${second.counts}")
            assertEquals(1, second.counts.kept, "$label ${second.counts}")
            assertFalse(left.toString() in second.failures.postChecks, label)

            // 다시 시도 2: 하나는 내 글, 하나는 지워진 원글(404) → 둘 다 지운다.
            val (mine, gone) = second.failures.commentNumbers.sorted().map(String::toInt)
            writers[mine] = "tester"
            writers[gone] = "404"
            run.controller.resumeDeletion(second.retryTask("")!!)
            run.awaitStopped("$label 다시 시도 2")
            assertTrue(run.controller.isCompleted.value, "$label ${run.log}")
            assertEquals(listOf("2", "4", "$mine", "$gone").sorted(), run.gallog.deleteCalls.sorted(), label)
            assertEquals(listOf(left), run.gallog.live("comment").map { it.no }, label)
            val third = run.controller.runResult.value!!
            assertEquals(0, third.counts.failed, label)
            assertEquals(emptyMap(), third.failures.postChecks, label)
        }
    }

    /** 글쓴이 코드가 빈 원글(유동 글)은 남의 글이라 남기고 멈추지 않는다. */
    @Test fun anonymousOriginalPostKeepsTheComment() = runBlocking {
        Run { add("comment", "22", "프로그래밍", "programming", 5) }.use { run ->
            run.dc.route = { run.gallog.route(it) ?: if (it.url.host == "gall.dcinside.com")
                FakeDc.ok("""<div class="gall_writer ub-writer" data-uid=""></div>""") else FakeDc.Reply(404, "") }
            assertTrue(run.controller.startDeletion(listOf("22"), "comment", mapOf("22" to "갤러리22"), recordGuestbookLog = false,
                myPostFilterEnabled = true))
            run.awaitStopped("유동 원글")
            assertTrue(run.controller.isCompleted.value, run.log)
            assertTrue(run.gallog.deleteCalls.isEmpty())
            assertEquals(5, run.controller.runResult.value?.counts?.kept)
        }
    }

    /** 삭제 제한 말머리 질문은 갤러리 ID(programming) 대신 갤로그 목록의 이름(프로그래밍)으로 묻는다. */
    @Test fun restrictedQuestionShowsTheGalleryName() = runBlocking {
        for (newest in listOf(false, true)) Run { add("posting", "22", "프로그래밍", "programming", 3) }.use { run ->
            val restricted = run.gallog.live("posting").first().no.toString()
            run.gallog.deleteReply = { no -> if (no == restricted) FakeDc.ok("""{"result":"confirm","msg":"삭제 제한 말머리 글입니다."}""") else null }
            assertTrue(run.controller.startDeletion(listOf(""), "posting", mapOf("" to "전체"), recordGuestbookLog = false, deleteNewestFirst = newest))
            run.awaitStopped("newest=$newest 말머리")
            assertEquals(listOf("프로그래밍"), run.controller.restrictedPending.value.map { it.name }, "newest=$newest")
        }
    }

    companion object {
        const val ALERT_PAGE = """<script type="text/javascript">alert("잠시 후 다시 이용해 주세요.");history.back();</script>"""
    }
}

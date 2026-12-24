package com.dccleaner.app.runtime

import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.network.FakeDc
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 삭제를 시작한 뒤에 쓴 글·댓글은 지우지 않는다. 진짜 Cleaner·엔진에 디시만 가짜(FakeGallog). */
class KeepNewItemsTest {
    private fun DccleanerTaskController.start(type: String, newest: Boolean, galleries: List<String>, followUp: DeletePhase? = null) =
        startDeletion(galleries, type, galleries.associateWith { it }, recordGuestbookLog = false, deleteNewestFirst = newest, followUp = followUp)

    /** 지우는 도중 다른 갤러리·같은 갤러리에 한 쪽(20개)보다 많이 새로 써도 전부 남고, 있던 것은 전부 지운다. */
    @Test fun keepsEverythingWrittenAfterTheStart() = runBlocking {
        for (type in listOf("posting", "comment")) for (newest in listOf(false, true)) for (galleries in listOf(listOf(""), listOf("1", "2"))) {
            val label = "$type 최근부터=$newest $galleries"
            QaRun { add(type, "1", "갤1", "g1", 30); add(type, "2", "갤2", "g2", 30) }.use { qa ->
                val old = qa.gallog.live(type).map { it.no }.toSet()
                var deletes = 0
                qa.before = { req ->
                    if (QaRun.isDelete(req) && ++deletes in setOf(1, 15, 45)) {
                        qa.gallog.add(type, "1", "갤1", "g1", 13); qa.gallog.add(type, "2", "갤2", "g2", 12)
                    }
                    null
                }
                qa.controller.start(type, newest, galleries)
                qa.awaitStopped(label)
                assertTrue(qa.controller.isCompleted.value, "$label ${qa.log}")
                val deleted = qa.deleteCalls().map(String::toInt).toSet()
                assertTrue(deleted.all { it in old }, "$label 새로 쓴 것을 지움: ${deleted - old}")
                // 전체 보기는 글 수를 안 줘서, 오래된 것부터 지우는 중 한꺼번에 많이 쓰면 뒤 쪽으로 밀린 옛 글이 남을 수 있다(전부터 그랬다).
                if (newest || galleries != listOf("")) assertEquals(old, deleted, label)
            }
        }
    }

    /** 글 다음 댓글로 넘어가도 기준은 처음 시작한 때다. 다시 시작하면 새로 잡는다. */
    @Test fun nextPhaseUsesTheFirstStartAndARestartTakesANewOne() = runBlocking {
        QaRun { add("posting", "1", "갤1", "g1", 3); add("comment", "1", "갤1", "g1", 3) }.use { qa ->
            var added = false
            qa.before = { req ->
                if (QaRun.isDelete(req) && !added) { added = true; qa.gallog.add("comment", "1", "갤1", "g1", 2) }
                null
            }
            qa.controller.start("posting", false, listOf(""), DeletePhase("comment", listOf(""), mapOf("" to "전체"),
                dateFilterEnabled = false, deleteNewestFirst = false, minPostAgeDaysToDelete = -1, dateRecentOnly = false))
            qa.awaitStopped("글→댓글")
            assertEquals(0, qa.gallog.live("posting").size)
            assertEquals(2, qa.gallog.live("comment").size, qa.log)
            qa.controller.start("comment", false, listOf(""))
            qa.awaitStopped("다시 시작")
            assertEquals(0, qa.gallog.live("comment").size, qa.log)
        }
    }

    /** 기준을 못 읽으면 하나도 지우지 않고 멈춘다. */
    @Test fun deletesNothingWhenTheStartCannotBeRead() = runBlocking {
        QaRun { add("posting", "1", "갤1", "g1", 5) }.use { qa ->
            qa.gallog.beforeList = { _, cno, _ -> if (cno == null) FakeDc.Reply(403, "") else null }
            qa.controller.start("posting", false, listOf("1"))
            qa.awaitStopped("기준 못 읽음")
            assertFalse(qa.controller.isCompleted.value)
            assertEquals(emptyList(), qa.deleteCalls())
        }
    }

    /** 줄도 쪽 번호 칸도 없는 빈 목록(실제 "게시물이 없습니다" 모양). [count]면 고른 갤러리의 글 수는 남는다. */
    private fun blank(body: String, count: Boolean) = body
        .replace(Regex("(?s)<ul class=\"cont_listbox\">.*(?=\\n</div>\\n</body>)"), "<div class=\"gallog_empty \">게시물이 없습니다.</div>")
        .let { if (count) it else it.replace(Regex("<span class=\"num\">.*?</span>"), "") }

    /** 목록이 처음 몇 번 비어 와도 "0개 지움, 완료"로 끝나지 않는다: 다 지우거나, 하나도 안 지우고 멈춘다.
     * 지우는 동안에도 끝까지 비어 있어 글을 한 번도 못 봤으면 엔진이 알 길이 없다(전부터 그랬다). */
    @Test fun blankListsNeverEndAsCompletedWithNothingDeleted() = runBlocking {
        for (newest in listOf(false, true)) for (count in listOf(false, true)) for (galleries in listOf(listOf("1"), listOf("1", "2")))
            for (blanks in listOf(1, 3, 4, 5, 9)) QaRun { add("posting", "1", "갤1", "g1", 25); add("posting", "2", "갤2", "g2", 5) }.use { qa ->
                val label = "빈 응답 $blanks 글수=$count $galleries 최근부터=$newest"
                var left = blanks
                var shown = 0
                qa.before = { req ->
                    if (req.method == "GET" && req.url.encodedPath.endsWith("/posting/index") && left-- > 0) FakeDc.ok(blank(qa.gallog.route(req)!!.body, count))
                    else { if (req.method == "GET" && req.url.encodedPath.endsWith("/posting/index")) shown++; null }
                }
                qa.controller.start("posting", newest, galleries)
                qa.awaitStopped(label)
                val all = if (galleries.size == 1) 25 else 30
                if (qa.controller.isCompleted.value && shown > 0) assertEquals(all, qa.deleteCalls().size, "$label ${qa.log}")
                else assertEquals(0, qa.deleteCalls().size, "$label ${qa.log}")
                if (blanks == 1) assertTrue(qa.controller.isCompleted.value, "$label ${qa.log}")
            }
    }

    /** 한 종류가 정말 0개거나 글 수만 늦게 줄어도 다른 종류는 지운다. */
    @Test fun oneEmptyKindDoesNotStopTheOther() = runBlocking {
        for (lateCount in listOf(false, true)) QaRun { add("posting", "1", "갤1", "g1", 5); if (lateCount) add("comment", "1", "갤1", "g1", 3) }.use { qa ->
            qa.before = { req ->
                if (req.method == "GET" && req.url.encodedPath.endsWith("/comment/index")) FakeDc.ok(blank(qa.gallog.route(req)!!.body, count = true)) else null
            }
            qa.controller.start("posting", false, listOf("1"), DeletePhase("comment", listOf("1"), mapOf("1" to "갤1"),
                dateFilterEnabled = false, deleteNewestFirst = false, minPostAgeDaysToDelete = -1, dateRecentOnly = false))
            qa.awaitStopped("댓글 0개")
            assertEquals(0, qa.gallog.live("posting").size, qa.log)
            if (!lateCount) assertTrue(qa.controller.isCompleted.value, qa.log)
        }
    }

    /** 댓글이 하나도 없던 계정에서 글을 지우는 동안 쓴 댓글은 남기고, 멈추지 않고 끝내며 건너뛴 것을 알린다. */
    @Test fun commentsWrittenWhileDeletingPostsStayWhenThereWereNone() = runBlocking {
        for (newest in listOf(false, true)) for (recent in listOf(false, true)) QaRun { add("posting", "1", "갤1", "g1", 5) }.use { qa ->
            var wrote = false
            qa.before = { req ->
                if (!wrote && req.method == "POST" && qa.deleteCalls().isNotEmpty()) { wrote = true; qa.gallog.add("comment", "1", "갤1", "g1", 2) }
                null
            }
            qa.controller.start("posting", false, listOf("1"), DeletePhase("comment", listOf("1"), mapOf("1" to "갤1"),
                dateFilterEnabled = recent, deleteNewestFirst = newest, minPostAgeDaysToDelete = if (recent) 5 else -1, dateRecentOnly = recent))
            qa.awaitStopped("도중에 쓴 댓글")
            assertTrue(wrote)
            assertTrue(qa.controller.isCompleted.value, qa.log)
            assertEquals(0, qa.gallog.live("posting").size, qa.log)
            assertEquals(2, qa.gallog.live("comment").size, qa.log)
            assertEquals(1, qa.controller.runResult.value?.unreadGalleries, qa.log)
        }
    }
}

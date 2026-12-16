package com.dccleaner.app.recap

import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.runtime.ResultFiles
import com.dccleaner.app.ui.recap.recapRemakeWarning
import java.io.File
import java.nio.file.Files
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** 여러 계정 합치기: 이 기기에 남겨 두기, 로그아웃해도 남음, 다른 계정에서 합쳐 보기, 지우기, 기간 끝, 고쳐진 파일 거르기. */
class MyRecapKeptTest {
    private val from = LocalDate(2026, 1, 1)
    private val today = LocalDate(2026, 12, 16)
    private val savedDir = ResultFiles.dir
    private lateinit var dir: File

    @BeforeTest fun folder() { dir = Files.createTempDirectory("recapkeep").toFile(); ResultFiles.dir = dir; recapTodayForTest = today }

    @AfterTest fun restore() {
        MyRecapRunner.cancel()
        recapTodayForTest = null
        ResultFiles.dir = savedDir
        dir.deleteRecursively()
    }

    private fun recap(seed: Int, owner: String? = null, commentCount: Int = 5): MyRecap {
        fun e(day: Int, text: String, no: Long = day.toLong(), replies: Int = 0) =
            RecapEntry(from.plus(day + seed, DateTimeUnit.DAY), "싱글벙글", text, false, GalleryKind.MINOR, "singlebungle", no, null, replies)
        val posts = listOf(e(3, "첫 글 ㅋㅋ? \"따옴표\"", replies = 7), e(200, "마지막 글!"))
        val comments = List(commentCount) { e(10 + it, "ㅇㅇ 맞음ㅠ", no = 3) }
        return buildMyRecap(posts, comments, from, today).copy(owner = owner, guestbook = 4)
    }

    /** [userId]로 로그인해 [r] 리캡을 다 만든 상태(파일에서 되살림). */
    private fun open(userId: String, r: MyRecap): MyRecapState.Done {
        MyRecapRunner.cancel()
        MyRecapStore.save(userId, r, emptyMap())
        MyRecapRunner.restore(userId, today)
        return assertIs<MyRecapState.Done>(MyRecapRunner.state.value)
    }

    private fun done() = assertIs<MyRecapState.Done>(MyRecapRunner.state.value)

    @Test fun keptRecapSurvivesLogoutAndMergesInAnotherAccount() {
        val a = recap(0)
        val b = recap(5)
        open("alpha", a)
        assertTrue(MyRecapRunner.keepThis("알파"))
        assertTrue(done().kept)
        // 로그아웃: 계정 리캡은 지워지고 남겨 둔 것만 남는다.
        MyRecapRunner.clear()
        assertFalse(ResultFiles.exists(ResultFiles.forAccount("recap", "alpha")))
        assertEquals(listOf("alpha"), KeptRecaps.all(today).map { it.userId })

        val shown = open("beta", b)
        assertEquals(listOf("알파"), shown.others.map { it.nickname })
        assertFalse(shown.kept)
        assertEquals(b, shown.recap)
        MyRecapRunner.showMerged(true)
        assertEquals(mergeRecaps(b.trimmed(), listOf(a.trimmed())), done().recap)
        assertEquals(2, done().recap.accounts)
        // 다시 켜도 합쳐 보던 대로.
        MyRecapRunner.cancel()
        MyRecapRunner.restore("beta", today)
        assertEquals(2, done().recap.accounts)
        MyRecapRunner.showMerged(false)
        assertEquals(b, done().recap)
    }

    @Test fun removingTheLastOtherAccountGoesBackToThisAccountOnly() {
        open("alpha", recap(0)); MyRecapRunner.keepThis("알파")
        val b = recap(5)
        open("beta", b); MyRecapRunner.showMerged(true)
        MyRecapRunner.unkeep("alpha")
        assertEquals(b, done().recap)
        assertTrue(done().others.isEmpty())
        MyRecapRunner.cancel(); MyRecapRunner.restore("beta", today)
        assertEquals(1, done().recap.accounts)
    }

    @Test fun guestQuickAndFullDevicesCannotKeep() {
        assertFalse(KeptRecaps.keep("guest", "", recap(0, owner = "남")))
        assertFalse(KeptRecaps.keep("quick", "", recap(0).copy(detailed = false)))
        repeat(RECAP_KEEP_MAX) { assertTrue(KeptRecaps.keep("u$it", "", recap(it))) }
        assertFalse(KeptRecaps.keep("one-more", "", recap(9)))
        // 이미 남긴 계정은 새것으로 바꿀 수 있다.
        assertTrue(KeptRecaps.keep("u0", "새 이름", recap(1)))
        assertEquals("새 이름", KeptRecaps.all(today).first { it.userId == "u0" }.nickname)
    }

    @Test fun keptRecapsAreDeletedWhenTheRecapSeasonEnds() {
        KeptRecaps.keep("alpha", "알파", recap(0))
        assertEquals(1, KeptRecaps.all(LocalDate(2027, 1, 10)).size)
        KeptRecaps.dropIfClosed(LocalDate(2027, 1, 11))
        assertTrue(ResultFiles.list("recapkeep_").isEmpty())
        // 다음 해 리캡 기간이면 지난해 것은 지운다.
        KeptRecaps.keep("alpha", "알파", recap(0))
        assertTrue(KeptRecaps.all(LocalDate(2027, 12, 1)).isEmpty())
        assertTrue(ResultFiles.list("recapkeep_").isEmpty())
    }

    private fun forge(userId: String, r: MyRecap, fileUser: String = userId) =
        ResultFiles.write(ResultFiles.forAccount("recapkeep", fileUser), JsonObject(recapJson(userId, r, emptyMap(), false) + ("nick" to JsonPrimitive("x"))).toString())

    @Test fun alteredKeptFilesAreDropped() {
        val r = recap(0)
        val g = r.topGalleries.first()
        val bad = listOf(
            r.copy(dcconPercent = 500),
            r.copy(topGalleries = List(3) { g }),
            r.copy(topGalleries = listOf(g.copy(count = 10_000_000))),
            r.copy(mostCommentsOnOnePost = r.comments + 1),
            r.copy(to = LocalDate(2027, 2, 1)),
            r.copy(posts = Int.MAX_VALUE, comments = 1, monthly = listOf(Int.MAX_VALUE, 1) + List(10) { 0 },
                weekdays = listOf(Int.MAX_VALUE, 1) + List(5) { 0 }, daily = mapOf(from to Int.MAX_VALUE, from.plus(1, DateTimeUnit.DAY) to 1))
        )
        bad.forEachIndexed { i, b -> forge("u$i", b) }
        forge("someone", r, fileUser = "other")
        ResultFiles.write(ResultFiles.forAccount("recapkeep", "broken"), "{")
        assertTrue(KeptRecaps.all(today).isEmpty())
        assertTrue(ResultFiles.list("recapkeep_").isEmpty())
    }

    @Test fun remadeRecapIsNotOverwrittenUntilTheUserKeepsItAgain() {
        val old = recap(0)
        open("alpha", old); assertTrue(MyRecapRunner.keepThis("알파"))
        MyRecapRunner.clear()
        // 같은 계정으로 다시 만들었더니(예: 글을 지운 뒤) 숫자가 다르다: 남긴 것은 그대로, 다르다고 알린다.
        val newer = recap(3, commentCount = 2)
        val shown = open("alpha", newer)
        assertTrue(shown.kept); assertTrue(shown.keptStale)
        assertEquals(old.trimmed(), KeptRecaps.all(today).single().recap)
        // "리캡 새로 만들기"도 남긴 것을 건드리지 않는다.
        assertEquals("지금 결과는 사라지고 처음 화면으로 돌아가요", recapRemakeWarning(shown))
        MyRecapRunner.discard("alpha")
        assertEquals(1, KeptRecaps.all(today).size)
        // 직접 바꿔 남기면 새 숫자, 이름은 그대로 넘긴 것.
        open("alpha", newer); assertTrue(MyRecapRunner.keepThis("알파"))
        assertEquals(newer.trimmed(), KeptRecaps.all(today).single().recap)
        assertFalse(done().keptStale)
    }

    @Test fun keepingAFreshlyBuiltRecapIsNotStale() {
        // 파일에서 되살리지 않은, 막 만든 리캡(메모리)에서 남겨도 바로 "달라요"가 되지 않는다.
        val fresh = recap(0).copy(commentsPerPost = 7.0 / 3, topGalleryShare = 1.0 / 3)
        MyRecapRunner.cancel()
        MyRecapRunner.setStateForTest(MyRecapState.Done("alpha", fresh, openSummary = true))
        assertTrue(MyRecapRunner.keepThis("알파"))
        assertTrue(done().kept); assertFalse(done().keptStale)
    }

    @Test fun remakingOnAnotherDayWithTheSameCountsIsNotStale() {
        open("alpha", recap(0)); assertTrue(MyRecapRunner.keepThis("알파"))
        MyRecapRunner.clear()
        // 하루 뒤 같은 글·댓글로 다시 만들면 끝날만 다르다.
        val later = recap(0).let { it.copy(to = it.to.plus(1, DateTimeUnit.DAY)) }
        assertFalse(open("alpha", later).keptStale)
    }

    @Test fun aRecapThatWouldBeDroppedIsNotWrittenOverTheOldCopy() {
        val old = recap(0)
        open("alpha", old); assertTrue(MyRecapRunner.keepThis("알파"))
        MyRecapRunner.cancel()
        MyRecapRunner.setStateForTest(MyRecapState.Done("alpha", old.copy(dcconPercent = 500), openSummary = true))
        assertFalse(MyRecapRunner.keepThis("알파"))
        assertEquals(old.trimmed(), KeptRecaps.all(today).single().recap)
    }

    @Test fun keptFileWithoutAnIdIsDropped() {
        forge("", recap(0), fileUser = "")
        forge(" ", recap(0), fileUser = " ")
        assertTrue(KeptRecaps.all(today).isEmpty())
        assertTrue(ResultFiles.list("recapkeep_").isEmpty())
    }

    @Test fun loggingInAnotherAccountAndCaseDifferencesKeepTheKeptRecap() {
        open("Alpha", recap(0)); assertTrue(MyRecapRunner.keepThis("알파"))
        MyRecapRunner.keepOnlyFor("beta")
        assertEquals(1, KeptRecaps.all(today).size)
        // 같은 계정을 대소문자만 다르게 열면 "다른 계정"이 아니라 이 계정이 남겨진 것으로 본다.
        val shown = open("alpha", recap(0))
        assertTrue(shown.kept)
        assertTrue(shown.others.isEmpty())
        assertFalse(shown.keptStale)
    }

    @Test fun oversizedKeptFileIsDropped() {
        ResultFiles.write(ResultFiles.forAccount("recapkeep", "big"), "x".repeat(200_000))
        assertTrue(KeptRecaps.all(today).isEmpty())
        assertTrue(ResultFiles.list("recapkeep_").isEmpty())
    }

    @Test fun longTextIsTrimmed() {
        val r = recap(0)
        KeptRecaps.keep("alpha", "알".repeat(500), r.copy(firstPost = r.firstPost!!.copy(text = "가".repeat(5000))))
        val kept = KeptRecaps.all(today).single()
        assertEquals(200, kept.recap.firstPost!!.text.length)
        assertEquals(200, kept.nickname.length)
    }
}

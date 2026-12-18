package com.dccleaner.app.recap

import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.runtime.ResultFiles
import java.io.File
import java.nio.file.Files
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 리캡 결과 파일: 저장→읽기 왕복, 계정별, 로그아웃·새로 만들기 때 지우기, 깨진 파일. */
class MyRecapStoreTest {
    private val from = LocalDate(2026, 1, 1)
    private val today = LocalDate(2026, 12, 11)
    private val savedDir = ResultFiles.dir
    private lateinit var dir: File

    @BeforeTest fun folder() { dir = Files.createTempDirectory("recap").toFile(); ResultFiles.dir = dir }

    @AfterTest fun restore() {
        MyRecapRunner.cancel()
        ResultFiles.dir = savedDir
        dir.deleteRecursively()
    }

    private val dccon = "https://dcimg5.dcinside.com/dccon.php?no=abc"

    /** 갤러리·첫 글·올해의 글·디시콘·같은 말 반복·쉰 기간이 모두 찬 자세한 리캡. */
    private val detailed: MyRecap = run {
        fun e(day: Int, text: String, kind: GalleryKind = GalleryKind.MINOR, no: Long = day.toLong(), dc: String? = null, replies: Int = 0) =
            RecapEntry(from.plus(day.toLong(), DateTimeUnit.DAY), "싱글벙글", text, dc != null, kind, "singlebungle", no, dc, replies)
        val posts = listOf(e(3, "첫 글 ㅋㅋ?", replies = 7), e(200, "올해 마지막 글!", no = 900_000, replies = 2), e(40, "주식 글", GalleryKind.MAJOR, 5))
        val comments = List(5) { e(10 + it, "ㅇㅇ 맞음ㅠ", no = 3) } + List(3) { e(60, "", dc = dccon) }
        buildMyRecap(posts, comments, from, today)
    }

    @Test fun detailedRecapRoundTripsWithDcconImages() {
        val r = detailed
        assertTrue(r.detailed && r.topGalleries.isNotEmpty() && r.firstPost != null && r.topPost != null && r.repeatedComment != null)
        assertTrue(r.topDccons.isNotEmpty() && r.longestBreak != null && r.busiestDayGallery != null && r.kindShares.size == 2)
        val image = byteArrayOf(0, 1, 2, -1, 127)
        val back = assertNotNull(decodeRecap(encodeRecap("Tester", r, mapOf(dccon to image))))
        assertEquals(r, back.recap)
        assertEquals("Tester", back.userId)
        assertContentEquals(image, back.dcconImages.getValue(dccon))
        // 첫 댓글이 디시콘이면 그 그림 주소도 저장된다.
        val con = r.copy(firstComment = r.firstComment!!.copy(text = "", dcconUrl = dccon))
        assertEquals(con, assertNotNull(decodeRecap(encodeRecap("Tester", con, emptyMap()))).recap)
    }

    @Test fun quickRecapRoundTrips() {
        val q = buildCalendarRecap(mapOf(from.plus(5, DateTimeUnit.DAY) to RecapDay(2, 9, 3), from.plus(6, DateTimeUnit.DAY) to RecapDay(0, 1)), from, today)
        assertFalse(q.detailed)
        val back = assertNotNull(decodeRecap(encodeRecap("tester", q, emptyMap())))
        assertEquals(q, back.recap)
        assertTrue(back.dcconImages.isEmpty())
    }

    @Test fun brokenOrOtherVersionFilesAreNotRead() {
        val text = encodeRecap("tester", detailed, emptyMap())
        assertNull(decodeRecap("{"))
        assertNull(decodeRecap(text.replace("\"v\":1", "\"v\":2")))
        assertNull(decodeRecap(text.replace("\"type\":\"", "\"type\":\"X")))
        assertNull(decodeRecap(text.substring(0, text.length / 2)))
    }

    @Test fun restoresOnlyTheSignedInAccountsRecap() {
        val q = buildCalendarRecap(mapOf(from.plus(5, DateTimeUnit.DAY) to RecapDay(2, 9)), from, today)
        MyRecapStore.save("alice", detailed, mapOf(dccon to byteArrayOf(9)))
        MyRecapStore.save("bob", q, emptyMap())
        MyRecapRunner.restore("ALICE", today)
        val a = assertIs<MyRecapState.Done>(MyRecapRunner.state.value)
        assertEquals("alice", a.userId)
        assertEquals(detailed, a.recap)
        assertContentEquals(byteArrayOf(9), a.dcconImages.getValue(dccon))
        assertFalse(a.openSummary)
        // 이미 결과가 있으면 덮지 않는다.
        MyRecapRunner.restore("bob", today)
        assertEquals(a, MyRecapRunner.state.value)
        MyRecapRunner.cancel()
        // 빠른 리캡만 있으면 빠른 리캡 화면(요약부터, "이어서 채우기" 시간 포함).
        MyRecapRunner.restore("bob", today)
        val b = assertIs<MyRecapState.Done>(MyRecapRunner.state.value)
        assertEquals(q, b.recap)
        assertTrue(b.openSummary && b.detailSeconds != null)
        MyRecapRunner.cancel()
        MyRecapRunner.restore("carol", today)
        assertIs<MyRecapState.Idle>(MyRecapRunner.state.value)
    }

    @Test fun brokenOrLastYearsFileIsDeletedAndIgnored() {
        val name = ResultFiles.forAccount("recap", "alice")
        ResultFiles.write(name, "not json")
        MyRecapRunner.restore("alice", today)
        assertIs<MyRecapState.Idle>(MyRecapRunner.state.value)
        assertFalse(File(dir, name).exists())
        // 해가 바뀌면(올해 12월에 지난해 리캡) 보이지 않고 지운다.
        MyRecapStore.save("alice", detailed, emptyMap())
        MyRecapRunner.restore("alice", today.plus(1, DateTimeUnit.YEAR))
        assertIs<MyRecapState.Idle>(MyRecapRunner.state.value)
        assertFalse(File(dir, name).exists())
    }

    @Test fun midDecemberRecapIsKeptInEarlyJanuary() {
        // 12월 11일까지 만든 리캡: 12월 안에도, 1월 5일(기간이 지난해 1년 전체)에도 지우지 않고 되살린다(지울지는 사용자 확인 전).
        val name = ResultFiles.forAccount("recap", "alice")
        MyRecapStore.save("alice", detailed, emptyMap())
        MyRecapRunner.restore("alice", LocalDate(2026, 12, 20))
        assertIs<MyRecapState.Done>(MyRecapRunner.state.value)
        MyRecapRunner.cancel()
        MyRecapRunner.restore("alice", LocalDate(2027, 1, 5))
        assertIs<MyRecapState.Done>(MyRecapRunner.state.value)
        assertTrue(File(dir, name).exists())
    }

    @Test fun remakeDeletesThisAccountAndLogoutDeletesAll() {
        MyRecapStore.save("alice", detailed, emptyMap())
        MyRecapStore.save("bob", detailed, emptyMap())
        ResultFiles.write("ranking.json", "{}")
        MyRecapRunner.restore("alice", today)
        MyRecapRunner.discard("alice")
        // 새로 만들기: 처음 화면으로, 이 계정 파일만 지운다(다시 켜도 되살아나지 않는다).
        assertIs<MyRecapState.Idle>(MyRecapRunner.state.value)
        assertNull(MyRecapStore.load("alice"))
        assertNotNull(MyRecapStore.load("bob"))
        MyRecapRunner.restore("alice", today)
        assertIs<MyRecapState.Idle>(MyRecapRunner.state.value)
        // 로그아웃: 모든 계정의 리캡 파일, 다른 결과 파일은 그대로.
        MyRecapRunner.restore("bob", today)
        MyRecapRunner.clear()
        assertIs<MyRecapState.Idle>(MyRecapRunner.state.value)
        assertNull(MyRecapStore.load("bob"))
        assertEquals("{}", ResultFiles.read("ranking.json"))
    }

    @Test fun savingIntoAnUnusableFolderNeverThrowsAndKeepsNothing() {
        // 폴더 자리에 파일이 있어 쓸 수 없는 경우(디스크 가득·권한 없음과 같은 실패): 리캡 화면은 그대로 두고 저장만 건너뛴다.
        val blocker = File(dir, "not-a-folder").apply { writeText("x") }
        ResultFiles.dir = blocker
        MyRecapStore.save("alice", detailed, mapOf(dccon to ByteArray(1024)))
        assertNull(MyRecapStore.load("alice"))
        ResultFiles.dir = dir
    }

    @Test fun overwritingKeepsOnlyTheNewestAndLeavesNoTempFile() {
        MyRecapStore.save("alice", detailed, emptyMap())
        val quick = detailed.copy(detailed = false)
        MyRecapStore.save("alice", quick, emptyMap())
        assertFalse(assertNotNull(MyRecapStore.load("alice")).recap.detailed)
        assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
    }
}

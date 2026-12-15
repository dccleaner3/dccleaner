package com.dccleaner.app.userposts

import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.ranking.RankingGallery
import com.dccleaner.app.runtime.ResultFiles
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import kotlinx.datetime.toKotlinLocalDateTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UserPostSearchStoreTest {
    private val savedDir = ResultFiles.dir
    private lateinit var dir: File

    private val gallery = RankingGallery("g", GalleryKind.MINOR, "테스트 \"갤\"", "https://img/x.png")
    private val target = UserPostTarget(gallery, UserPostTargetKind.IP, "118.235", "ㅇㅇ")
    private val posts = listOf(
        FoundPost(12, "제목 \\ \"따옴표\"", "말머리", PostKind.IMAGE, true, 3, "ㅇㅇ", "", "118.235",
            LocalDateTime.of(2026, 12, 11, 9, 5, 7).toKotlinLocalDateTime(), 1234, 5),
        FoundPost(7, "두 번째", "", PostKind.TEXT, false, 0, "ㅇㅇ", "", "118.235", LocalDateTime.of(2025, 1, 2, 0, 0).toKotlinLocalDateTime(), 0, 0)
    )
    private val state = UserPostSearchState.Active(
        UserPostSearchRequest("https://gall.dcinside.com/mgallery/board/lists/?id=g", UserPostTargetKind.IP, "118.235", "ㅇㅇ"),
        target, posts, loading = false, exhausted = false, progress = 0.25f, lastRoundEmpty = true, error = "잠시 후 다시",
        checkedPosts = 30_000)
    private val cursor = SearchCursor("-40000", 3, 7, 50_000, 120, 118, false)

    @BeforeTest fun setUp() {
        dir = Files.createTempDirectory("userposts").toFile()
        ResultFiles.dir = dir
        UserPostSearchRunner.clear()
    }

    @AfterTest fun tearDown() {
        UserPostSearchRunner.clear()
        ResultFiles.dir = savedDir
        dir.deleteRecursively()
    }

    @Test
    fun roundTripKeepsEverythingTheResultScreenNeeds() {
        val (back, backCursor) = requireNotNull(UserPostSearchStore.decode(UserPostSearchStore.encode(state, cursor)))
        assertEquals(state, back)
        assertEquals(cursor, backCursor)
        // 찾는 중에 저장했어도 되살리면 멈춘 상태다.
        val running = state.copy(loading = true, untilEnd = true, error = null)
        val (stopped, _) = requireNotNull(UserPostSearchStore.decode(UserPostSearchStore.encode(running, cursor.copy(totalPositions = null))))
        assertFalse(stopped.loading)
        assertFalse(stopped.untilEnd)
        assertNull(stopped.error)
    }

    @Test
    fun brokenFilesAreRejected() {
        val good = UserPostSearchStore.encode(state, cursor)
        listOf("", "{", "[]", "null", good.substring(0, good.length / 2), good.replace("\"v\":1", "\"v\":2"),
            good.replace("\"IMAGE\"", "\"GIF\""), good.replace("\"page\":3", "\"page\":\"x\""),
            good.replace("2026-12-11T09:05:07", "어제")).forEach { assertNull(UserPostSearchStore.decode(it), it) }
    }

    @Test
    fun sessionResumesFromTheSavedCursor() {
        val session = UserPostSearchSession(UserPostSearchCrawler(), target)
        session.resume(cursor, posts.map { it.no })
        assertEquals(cursor, session.cursor())
        assertEquals(10_000, session.checkedPosts) // 50,000 − 40,000
    }

    @Test
    fun restoresOnceAfterLaunchAndClearDeletesTheFile() {
        ResultFiles.write(UserPostSearchStore.FILE, UserPostSearchStore.encode(state, cursor))
        UserPostSearchRunner.restored = false
        UserPostSearchRunner.restoreSaved()
        assertEquals(state, UserPostSearchRunner.state.value)
        UserPostSearchRunner.clear()
        assertTrue(UserPostSearchRunner.state.value is UserPostSearchState.Idle)
        assertFalse(File(dir, UserPostSearchStore.FILE).exists())
    }

    @Test
    fun brokenFileIsDeletedOnRestore() {
        ResultFiles.write(UserPostSearchStore.FILE, "{\"v\":1,\"posts\":")
        UserPostSearchRunner.restored = false
        UserPostSearchRunner.restoreSaved()
        assertTrue(UserPostSearchRunner.state.value is UserPostSearchState.Idle)
        assertFalse(File(dir, UserPostSearchStore.FILE).exists())
    }

    @Test
    fun noticesFollowTheState() {
        assertNull(userPostProgressNotice(state))
        assertEquals("처음 글까지 찾는 중" to "테스트 \"갤\" · 찾은 글 2개 · 최근 글 약 3만 개 확인",
            userPostProgressNotice(state.copy(loading = true, untilEnd = true)))
        assertEquals("반고닉 글 찾기가 멈췄어요", userPostResultNotice(state)?.first)
        assertEquals("반고닉 글 찾기가 끝났어요" to "찾은 글 2개 · 처음 글까지 다 확인했어요",
            userPostResultNotice(state.copy(error = null, exhausted = true)))
        assertEquals("반고닉 글을 찾았어요", userPostResultNotice(state.copy(error = null, lastRoundEmpty = false))?.first)
        assertNull(userPostResultNotice(state.copy(loading = true)))
        assertNull(userPostResultNotice(UserPostSearchState.Idle))
    }
}

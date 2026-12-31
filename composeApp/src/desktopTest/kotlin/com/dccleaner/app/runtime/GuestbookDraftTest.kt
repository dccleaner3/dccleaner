package com.dccleaner.app.runtime

import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuestbookDraftTest {
    private val saved = ResultFiles.dir
    private val dir = Files.createTempDirectory("guestbook-draft").toFile().also { ResultFiles.dir = it }

    @AfterTest fun restore() {
        ResultFiles.dir = saved
        dir.deleteRecursively()
    }

    private fun progress(done: Int, total: Int, autoStop: String? = null) =
        GuestbookExecutionProgress(done, total, successCount = done, failCount = 0, autoStopReason = autoStop)

    @Test fun savesPerAccountAndBlankDeletes() {
        val draft = GuestbookDraft("a\nb", "안녕하세요 \"따옴표\"\n줄바꿈")
        GuestbookDrafts.save("Tester", draft)
        assertEquals(draft, GuestbookDrafts.load("tester"))
        assertNull(GuestbookDrafts.load("other"))
        GuestbookDrafts.save("tester", GuestbookDraft())
        assertNull(GuestbookDrafts.load("tester"))
    }

    @Test fun secretSwitchIsRememberedAndOldFilesReadAsOff() {
        val draft = GuestbookDraft("a", "인사", secret = true)
        GuestbookDrafts.save("tester", draft)
        assertEquals(draft, GuestbookDrafts.load("tester"))
        GuestbookDrafts.afterSend("tester", progress(1, 1))
        assertEquals(GuestbookDraft("", "인사", secret = true), GuestbookDrafts.load("tester"))
        ResultFiles.write(ResultFiles.forAccount("guestbook", "tester"), """{"users":"a","message":"인사"}""")
        assertEquals(GuestbookDraft("a", "인사", secret = false), GuestbookDrafts.load("tester"))
    }

    @Test fun brokenFileIsNoDraft() {
        ResultFiles.write(ResultFiles.forAccount("guestbook", "tester"), "{not json")
        assertNull(GuestbookDrafts.load("tester"))
    }

    @Test fun logoutClearsEveryAccount() {
        GuestbookDrafts.save("a", GuestbookDraft("x", "y"))
        GuestbookDrafts.save("b", GuestbookDraft("x", "y"))
        ResultFiles.write("recap_a.json", "{}")
        GuestbookDrafts.clearAll()
        assertNull(GuestbookDrafts.load("a"))
        assertNull(GuestbookDrafts.load("b"))
        assertEquals("{}", ResultFiles.read("recap_a.json"))
    }

    @Test fun finishingClearsOnlyTheUserList() {
        assertEquals("", usersAfterSend(progress(3, 3)))
        assertEquals("b\nc", usersAfterSend(progress(3, 3).copy(failedIds = listOf("b", "c"))))
        assertNull(usersAfterSend(progress(1, 3)))           // 그만 보내기·앱이 꺼짐
        assertNull(usersAfterSend(progress(2, 3, "실패")))    // 스스로 멈춤
        assertNull(usersAfterSend(progress(0, 0)))

        GuestbookDrafts.save("tester", GuestbookDraft("a\nb", "인사"))
        GuestbookDrafts.afterSend("tester", progress(1, 2))
        assertEquals(GuestbookDraft("a\nb", "인사"), GuestbookDrafts.load("tester"))
        GuestbookDrafts.afterSend("tester", progress(2, 2))
        assertEquals(GuestbookDraft("", "인사"), GuestbookDrafts.load("tester"))
        GuestbookDrafts.afterSend("nobody", progress(2, 2))
        assertNull(GuestbookDrafts.load("nobody"))
    }

    @Test fun loginRestoresSavedUnlessTheScreenAlreadyHasThisAccountsDraft() {
        val saved = GuestbookDraft("s", "m")
        val typed = GuestbookDraft("t", "")
        // 앱을 새로 켬: 빈 칸이면 저장된 것.
        assertEquals(saved, guestbookDraftOnLogin(GuestbookDraft(), null, "tester", saved))
        assertEquals(GuestbookDraft(), guestbookDraftOnLogin(GuestbookDraft(), null, "tester", null))
        // 화면만 다시 그려짐(안드로이드 세션은 남음): 써 둔 것 그대로.
        assertEquals(typed, guestbookDraftOnLogin(typed, null, "tester", saved))
        // 같은 계정으로 다시 로그인(세션 만료 뒤): 그대로.
        assertEquals(typed, guestbookDraftOnLogin(typed, "Tester", "tester", saved))
        // 다른 계정으로 바뀜: 그 계정 것(없으면 빈 칸).
        assertEquals(saved, guestbookDraftOnLogin(typed, "old", "tester", saved))
        assertEquals(GuestbookDraft(), guestbookDraftOnLogin(typed, "old", "tester", null))
    }

    @Test fun cutOffGuestbookNotifiesOnceLikeDelete() {
        val store = StopTraceStore(java.io.File(dir, "guestbook_stop_trace"))
        store.save(StopTrace("tester", 1L))
        assertTrue(notifiesStopOnRestart(store.load(), deleting = false, appInFront = false))
        store.markStopped()
        // 같은 멈춤은 다시 알리지 않지만 클리너 탭 한 줄은 표시가 남아 보인다.
        assertFalse(notifiesStopOnRestart(store.load(), deleting = false, appInFront = false))
        assertEquals("tester", store.load()?.loginId)
    }
}

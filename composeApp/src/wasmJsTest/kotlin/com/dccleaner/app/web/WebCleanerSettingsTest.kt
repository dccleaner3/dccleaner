package com.dccleaner.app.web

import com.dccleaner.app.model.DeleteConditions
import com.dccleaner.app.model.GallListResult
import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.model.RestrictedSnapshot
import com.dccleaner.app.model.conditionLines
import com.dccleaner.app.runtime.DccleanerTaskController
import com.dccleaner.app.runtime.StopTrace
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WebCleanerSettingsTest {
    private val store = mutableMapOf<String, String>()
    private val settings = WebCleanerSettings(
        read = { store[it] }, write = { k, v -> store[k] = v; true }, remove = { store.remove(it); true }
    )

    @Test
    fun firstOpenStartsLikeTheApp() = runTest {
        // 저장한 적 없으면 지울 대상 없음·댓글 먼저·기본 조건(앱 PC·안드로이드와 같음).
        assertEquals(emptySet(), settings.deleteTargets())
        assertTrue(settings.commentFirst())
        assertEquals(DeleteConditions(), settings.conditions())
        assertNull(settings.gallerySelection("tester", "posting"))
    }

    @Test
    fun targetsOrderAndConditionsSurviveReopen() = runTest {
        settings.saveDeleteTargets(setOf("comment", "posting"))
        settings.saveCommentFirst(false)
        val conditions = DeleteConditions(recommendFilterEnabled = true, minRecommendToKeep = "5", postContentFilterEnabled = true,
            postContentRegex = "광고|홍보", dateFilterEnabled = true, minPostAgeDaysToDelete = "30", editedType = "comment",
            otherDateFilterEnabled = true, otherMinPostAgeDaysToDelete = "7")
        settings.saveConditions(conditions)

        assertEquals(setOf("comment", "posting"), settings.deleteTargets())
        assertFalse(settings.commentFirst())
        assertEquals(conditions, settings.conditions())
        // 다시 열면 그때 설정 중인 종류 기준으로 날짜 조건을 맞바꾼다(앱 savedConditions.editing).
        val reopened = settings.conditions().editing(editedTypeOf(settings.deleteTargets()))
        assertEquals("posting", reopened.editedType)
        assertEquals("7", reopened.minPostAgeDaysToDelete)
        assertEquals("30", reopened.otherMinPostAgeDaysToDelete)
    }

    @Test
    fun editedTypeIsCommentOnlyWhenOnlyCommentsArePicked() {
        assertEquals("comment", editedTypeOf(setOf("comment")))
        assertEquals("posting", editedTypeOf(setOf("posting", "comment")))
        assertEquals("posting", editedTypeOf(emptySet()))
    }

    @Test
    fun gallerySelectionIsPerAccountAndType() = runTest {
        settings.saveGallerySelection("Tester", "posting", listOf("a", "b"))
        settings.saveGallerySelection("tester", "comment", listOf("c"))
        assertEquals(listOf("a", "b"), settings.gallerySelection("tester", "posting"))
        assertEquals(listOf("c"), settings.gallerySelection("TESTER", "comment"))
        assertNull(settings.gallerySelection("other", "posting"))
        // 전체를 고르면(null) 지운다: 다음에도 전체라 새로 생긴 갤러리도 들어간다.
        settings.saveGallerySelection("tester", "posting", null)
        assertNull(settings.gallerySelection("tester", "posting"))
        // 하나도 안 고른 것은 "전체"와 다르게 남는다.
        settings.saveGallerySelection("tester", "posting", emptyList())
        assertEquals(emptyList(), settings.gallerySelection("tester", "posting"))
    }

    @Test
    fun otherTypeRestoresOnlyOnFirstListAndDropsMissingGalleries() {
        val list = mapOf("a" to "A", "b" to "B")
        assertEquals(listOf("a"), restoredOtherSelection(listOf("a", "gone"), listWasEmpty = true, gallList = list))
        // 저장한 갤러리가 모두 없어졌으면 빈 선택(전체로 넓히지 않는다, 앱 initialSelection).
        assertEquals(emptyList(), restoredOtherSelection(listOf("gone"), listWasEmpty = true, gallList = list))
        // 저장분이 없으면 전체 그대로, 이미 받은 목록을 다시 받을 때·목록을 못 받았을 때는 건드리지 않는다.
        assertNull(restoredOtherSelection(null, listWasEmpty = true, gallList = list))
        assertNull(restoredOtherSelection(listOf("a"), listWasEmpty = false, gallList = list))
        assertNull(restoredOtherSelection(listOf("a"), listWasEmpty = true, gallList = emptyMap()))
    }

    @Test
    fun stopTraceIsWrittenInCallOrderAndSurvivesReopen() = runTest {
        val traces = WebStopTraceStore("t", read = { store[it] }, write = { k, v -> store[k] = v; true }, remove = { store.remove(it); true })
        assertNull(traces.load())
        traces.save(StopTrace("tester", 123L))
        traces.markStopped()
        assertEquals(StopTrace("tester", 123L, running = false), WebStopTraceStore("t", read = { store[it] }).load())
        // 이미 멈춘 표시는 그대로.
        traces.markStopped()
        assertEquals(StopTrace("tester", 123L, running = false), decodeStopTrace(store["t"]))
        traces.save(null)
        assertFalse("t" in store)
        traces.save(StopTrace("tester", 5L))
        traces.clear()
        assertNull(traces.load())
    }

    @Test
    fun onlyOneTabDeletesAnAccount() = runTest {
        var now = 1_000L
        val tabA = WebStopTraceStore("t", read = { store[it] }, write = { k, v -> store[k] = v; true }, remove = { store.remove(it); true }, now = { now })
        val tabB = WebStopTraceStore("t", read = { store[it] }, write = { k, v -> store[k] = v; true }, remove = { store.remove(it); true }, now = { now })
        tabA.save(StopTrace("tester", 1_000L))
        // 다른 탭(B)에서 보면 A가 지우는 중이라 시작하지 않는다. A 자신에게는 아니다.
        assertTrue(deletingInOtherTab(tabB.read(), tabB.last, now, "tester"))
        assertFalse(deletingInOtherTab(tabA.read(), tabA.last, now, "tester"))
        // A가 살아 있다고 계속 적으면 오래 지나도 지우는 중이다.
        now += 25_000; tabA.beat(); now += 25_000
        assertTrue(deletingInOtherTab(tabB.read(), tabB.last, now, "tester"))
        // A가 페이지를 떠나면 바로 멈춘 것으로 본다(돌던 표시는 남는다).
        tabA.leave()
        assertFalse(deletingInOtherTab(tabB.read(), tabB.last, now, "tester"))
        assertTrue(tabB.read()!!.trace.running)
        tabA.beat()
        // A가 뒤로 가 멈춰 있으면(살아 있음이 오래됨) 지난 멈춤으로 보고 B가 시작할 수 있다.
        now += 31_000
        assertFalse(deletingInOtherTab(tabB.read(), tabB.last, now, "tester"))
        tabB.save(StopTrace("tester", now))
        // A가 다시 깨어나면 B가 이어받은 것을 알고 물러난다. 물러난 뒤 엔진이 표시를 지워도 B의 표시는 남는다.
        assertTrue(takenOverByOtherTab(tabA.read()?.trace, tabA.last))
        assertFalse(takenOverByOtherTab(tabB.read()?.trace, tabB.last))
        tabA.yieldToOtherTab()
        tabA.save(null)
        tabA.markStopped()
        assertEquals(StopTrace("tester", now), tabB.read()?.trace)
        // 엔진이 스스로 멈춘 표시(돌던 중 아님)는 다른 탭을 막지 않는다.
        tabB.markStopped()
        assertFalse(deletingInOtherTab(tabA.read(), tabA.last, now, "tester"))
        // 표시가 지워졌으면 이어받았는지 모른다(그대로 둔다).
        assertFalse(takenOverByOtherTab(null, StopTrace("tester", 1L)))
    }

    @Test
    fun guestbookStopLineWaitsWhileAnotherTabIsStillSending() {
        val sending = StoredStopTrace(StopTrace("tester", 1_000L), aliveAt = 10_000L)
        // 다른 탭이 10초 전에 살아 있다고 적었으면 줄을 띄우지 않고, 30초 넘게 끊겼거나 멈춘 표시면 띄운다.
        assertNull(shownGuestbookStopTrace(sending, now = 20_000L))
        assertEquals(sending.trace, shownGuestbookStopTrace(sending, now = 10_000L + TRACE_ALIVE_MS))
        assertEquals(StopTrace("tester", 1_000L, running = false),
            shownGuestbookStopTrace(StoredStopTrace(StopTrace("tester", 1_000L, running = false), 10_000L), now = 20_000L))
        assertNull(shownGuestbookStopTrace(null, now = 20_000L))
    }

    @Test
    fun anotherAccountsTraceDoesNotBlockOrStopThisAccount() = runTest {
        val now = 1_000L
        val other = WebStopTraceStore("t", read = { store[it] }, write = { k, v -> store[k] = v; true }, remove = { store.remove(it); true }, now = { now })
        other.save(StopTrace("someone", 1_000L))
        // 지난번 다른 계정이 지우던 표시: 지금 계정은 막지 않는다. 대소문자만 다른 같은 계정은 막는다.
        assertFalse(deletingInOtherTab(other.read(), null, now, "tester"))
        assertTrue(deletingInOtherTab(other.read(), null, now, "SOMEONE"))
        assertFalse(deletingInOtherTab(other.read(), null, now, null))
        // 이 탭이 지우는 중에 다른 계정 표시로 바뀌어도 물러나지 않는다.
        assertFalse(takenOverByOtherTab(other.read()?.trace, StopTrace("tester", 2_000L)))
        assertTrue(takenOverByOtherTab(other.read()?.trace, StopTrace("Someone", 2_000L)))
    }

    @Test
    fun storageThatNeverAnswersFallsBackToDefaultsAndDoesNotSave() = runTest {
        var writes = 0
        val stuck = WebCleanerSettings(read = { kotlinx.coroutines.awaitCancellation() }, write = { _, _ -> writes++; true }, remove = { writes++; true })
        assertEquals(DeleteConditions(), stuck.conditions())
        assertTrue(stuck.readFailed)
        assertNull(stuck.gallerySelection("tester", "posting"))
        stuck.saveConditions(DeleteConditions(recommendFilterEnabled = true))
        stuck.saveGallerySelection("tester", "posting", null)
        stuck.saveDeleteTargets(setOf("posting"))
        assertEquals(0, writes)
        assertNull(WebStopTraceStore("t", read = { kotlinx.coroutines.awaitCancellation() }).read())
        // 시작 전 확인은 "없음"과 "못 읽음"을 나눈다(못 읽으면 다른 탭이 지우는 중일 수 있어 막는다).
        assertTrue(WebStopTraceStore("t", read = { kotlinx.coroutines.awaitCancellation() }).readChecked().isFailure)
        assertTrue(WebStopTraceStore("t", read = { error("거절") }).readChecked().isFailure)
        assertEquals(Result.success(null), WebStopTraceStore("t", read = { null }).readChecked())
    }

    @Test
    fun failedReadIsNotTakenAsNothingSaved() = runTest {
        // Userscripts가 읽기를 거절하면 "저장한 적 없음"이 아니다: 기본값으로 쓰되 저장분을 덮지 않는다.
        var writes = 0
        val failing = WebCleanerSettings(read = { error("거절") }, write = { _, _ -> writes++; true }, remove = { writes++; true })
        assertEquals(DeleteConditions(), failing.conditions())
        assertTrue(failing.readFailed)
        failing.saveConditions(DeleteConditions(recommendFilterEnabled = true))
        failing.saveGallerySelection("tester", "posting", null)
        assertEquals(0, writes)
    }

    @Test
    fun aLaterFailedReadKeepsTheLastValueAndOnlyNeverReadKeysMarkSettingsUnread() = runTest {
        // 처음엔 읽혔고 1분 새로고침 때 실패했다: 지난번에 읽은 값을 쓰고 실행 내내 저장을 막지 않는다.
        store["dcc-gallery-selection.posting.tester"] = "g1,g3"
        var fail = false
        val flaky = WebCleanerSettings(read = { if (fail) error("거절") else store[it] }, write = { k, v -> store[k] = v; true },
            remove = { store.remove(it); true })
        assertEquals(listOf("g1", "g3"), flaky.gallerySelection("tester", "posting"))
        fail = true
        assertEquals(listOf("g1", "g3"), flaky.gallerySelection("tester", "posting"))
        assertFalse(flaky.readFailed)
        // 이 탭이 바꿔 적은 값도 기억한다(실패한 읽기가 옛 값을 되살리지 않게).
        flaky.saveGallerySelection("tester", "posting", listOf("g2"))
        assertEquals(listOf("g2"), flaky.gallerySelection("tester", "posting"))
        flaky.saveGallerySelection("tester", "posting", null)
        assertNull(flaky.gallerySelection("tester", "posting"))
        // 한 번도 못 읽은 키가 실패하면 켜진다.
        assertNull(flaky.gallerySelection("tester", "comment"))
        assertTrue(flaky.readFailed)
    }

    @Test
    fun selectionSurvivesWhenTheFirstListIsBlockedAndALaterReadFails() = runTest {
        // 첫 새로고침: 선택은 읽혔지만 목록이 막혀 비었다. 다음 새로고침: 목록은 왔는데 선택 읽기가 실패했다.
        store["dcc-gallery-selection.posting.tester"] = "g1"
        var fail = false
        val settings = WebCleanerSettings(read = { if (fail) error("거절") else store[it] }, write = { k, v -> store[k] = v; true },
            remove = { store.remove(it); true })
        settings.gallerySelection("tester", "posting")
        fail = true
        val lists = mapOf("g1" to "갤1", "g2" to "갤2")
        val selection = com.dccleaner.app.model.DeleteTaskStartValidator.refreshSelection(
            emptyList(), null, listWasEmpty = true, lists, settings.gallerySelection("tester", "posting")).selection
        assertEquals(listOf("g1"), selection)
        // 그대로 저장해도 지난번 선택이 남는다(전체로 넓혀 지우지 않는다).
        settings.saveGallerySelection("tester", "posting", com.dccleaner.app.model.DeleteTaskStartValidator.selectionToSave(selection, lists))
        assertEquals("g1", store["dcc-gallery-selection.posting.tester"])
    }

    @Test
    fun cancellingAReadIsNotTakenAsAFailure() = runTest {
        // 화면이 닫혀 읽기가 취소되면 "못 읽음" 경고에 갇히지 않고 취소가 그대로 올라간다.
        val settings = WebCleanerSettings(read = { throw kotlinx.coroutines.CancellationException("닫힘") }, write = { _, _ -> true }, remove = { true })
        assertTrue(runCatching { settings.conditions() }.exceptionOrNull() is kotlinx.coroutines.CancellationException)
        assertFalse(settings.readFailed)
    }

    @Test
    fun unreadSettingsHideTheRestartLine() {
        assertEquals("tester", shownStopTraceLoginId("tester", settingsLoaded = true, listsLoading = false, hasLists = true, settingsUnread = false))
        // 저장한 조건을 못 읽었으면 기본값(조건 없음·전체)이라 "다시 시작"을 띄우지 않는다.
        assertNull(shownStopTraceLoginId("tester", settingsLoaded = true, listsLoading = false, hasLists = true, settingsUnread = true))
        assertNull(shownStopTraceLoginId("tester", settingsLoaded = true, listsLoading = true, hasLists = true, settingsUnread = false))
        assertNull(shownStopTraceLoginId("tester", settingsLoaded = false, listsLoading = false, hasLists = true, settingsUnread = false))
    }

    @Test
    fun otherTabLineIsRecheckedWhenItsHeartbeatGoesStale() {
        val stored = StoredStopTrace(StopTrace("tester", 1L), aliveAt = 10_000L)
        // 살아 있음 + 30초가 지난 뒤(조금 여유) 다시 읽는다. 이미 지났으면 바로.
        assertEquals(30_500L, otherTabRecheckInMs(stored, now = 10_000L))
        assertEquals(500L, otherTabRecheckInMs(stored, now = 90_000L))
        assertFalse(deletingInOtherTab(stored, null, now = 10_000L + otherTabRecheckInMs(stored, 10_000L), loginId = stored.trace.loginId))
    }

    /** 고르고 → 탭을 닫았다 다시 열고 → 목록을 받으면 시작 창에 같은 갤러리·조건(앱 DesktopApp과 같은 함수들). */
    @Test
    fun reopenedTabStartsWithTheSameGalleriesAndConditions() = runTest {
        val lists = mapOf("posting" to mapOf("g1" to "갤1", "g2" to "갤2", "g3" to "갤3"), "comment" to mapOf("g1" to "갤1", "g4" to "갤4"))
        val conditions = DeleteConditions(deleteNewestFirst = true, recommendFilterEnabled = true, minRecommendToKeep = "3",
            commentContentFilterEnabled = true, commentContentRegex = "광고", editedType = "posting", otherDateFilterEnabled = true, otherMinPostAgeDaysToDelete = "10")
        settings.saveDeleteTargets(setOf("posting", "comment"))
        settings.saveConditions(conditions)
        for ((type, picked) in mapOf("posting" to listOf("g1", "g3"), "comment" to listOf("g4")))
            settings.saveGallerySelection("tester", type, com.dccleaner.app.model.DeleteTaskStartValidator.selectionToSave(picked, lists.getValue(type)))

        val reopened = WebCleanerSettings(read = { store[it] }, write = { k, v -> store[k] = v; true }, remove = { store.remove(it); true })
        val edited = editedTypeOf(reopened.deleteTargets())
        val restored = reopened.conditions().editing(edited)
        assertEquals(conditions, restored)
        val other = if (edited == "posting") "comment" else "posting"
        val editedSelection = com.dccleaner.app.model.DeleteTaskStartValidator.refreshSelection(
            emptyList(), null, listWasEmpty = true, lists.getValue(edited), reopened.gallerySelection("tester", edited)).selection
        val otherSelection = restoredOtherSelection(reopened.gallerySelection("tester", other), listWasEmpty = true, lists.getValue(other))
        assertEquals(listOf("g1", "g3"), editedSelection)
        assertEquals(listOf("g4"), otherSelection)
        for (type in listOf("posting", "comment"))
            assertEquals(conditions.conditionLines(type, false), restored.conditionLines(type, false))
    }

    @Test
    fun stopTraceCodecMatchesTheAppFileAndIgnoresBrokenValues() {
        assertEquals("tester\n9\n1\n9", encodeStopTrace(StopTrace("tester", 9L)))
        assertEquals(StoredStopTrace(StopTrace("tester", 9L), 40L), decodeStoredStopTrace("tester\n9\n1\n40"))
        // 앱 파일 모양(살아 있음 시각 없음)도 읽는다.
        assertEquals(StoredStopTrace(StopTrace("tester", 9L), 9L), decodeStoredStopTrace("tester\n9\n1"))
        assertNull(decodeStopTrace(null))
        assertNull(decodeStopTrace(""))
        assertNull(decodeStopTrace("tester"))
        assertNull(decodeStopTrace("tester\nx\n1"))
    }

    // ----- 갤러리 목록을 받는 사이의 선택 -----
    private val posts = mapOf("a" to "가", "b" to "나", "c" to "다")
    private val comments = mapOf("a" to "가", "d" to "라")
    private val lists = mapOf("posting" to posts, "comment" to comments)
    private val noLists = mapOf("posting" to emptyMap<String, String>(), "comment" to emptyMap())

    /** 글을 설정하다 받는 사이 댓글로 바꿨다: 글 선택은 글 목록·글 저장분으로만 맞춘다(댓글 갤러리로 잘리거나 넓어지지 않는다). */
    @Test
    fun switchingTypeWhileListsLoadKeepsEachTypesOwnSelection() {
        // 다시 받는 중: 글은 b·c만, 댓글은 전체를 골라 두었다.
        val again = refreshedSelections("comment", selected = listOf("a", "d"), other = listOf("b", "c"), emptyMap(), lists, lists,
            mapOf("posting" to listOf("b", "c"), "comment" to null))
        assertEquals(listOf("b", "c"), again.other)
        assertEquals(listOf("a", "d"), again.selected)
        // 처음 받는 중에 바꾸면 두 선택이 모두 비어 있다: 각자의 저장분을 되살린다.
        val first = refreshedSelections("comment", selected = emptyList(), other = emptyList(), emptyMap(), noLists, lists,
            mapOf("posting" to listOf("b"), "comment" to null))
        assertEquals(listOf("b"), first.other)
        assertEquals(listOf("a", "d"), first.selected)
    }

    @Test
    fun untouchedOtherTypeStaysWholeUnlessASelectionWasSaved() {
        val saved = mapOf("posting" to null, "comment" to listOf("d"))
        assertEquals(listOf("d"), refreshedSelections("posting", emptyList(), null, emptyMap(), noLists, lists, saved).other)
        assertNull(refreshedSelections("posting", emptyList(), null, emptyMap(), noLists, lists, saved + ("comment" to null)).other)
        // 목록을 이미 받은 적 있으면 저장분으로 바꾸지 않는다.
        assertNull(refreshedSelections("posting", listOf("a"), null, emptyMap(), lists, lists, saved).other)
        // 오류로 빈 목록이 오면 선택을 기억해 둔다.
        val lost = refreshedSelections("posting", listOf("a"), listOf("d"), emptyMap(), lists, noLists, saved)
        assertEquals(mapOf("posting" to listOf("a"), "comment" to listOf("d")), lost.remembered)
        val back = refreshedSelections("posting", lost.selected, lost.other, lost.remembered, noLists, lists, saved)
        assertEquals(listOf("a"), back.selected)
        assertEquals(listOf("d"), back.other)
    }

    /** 처음 받다가 글 목록만 온 뒤 끊기고 다시 받는다(사파리를 1분 넘게 떠났다 옴): 저장한 선택이 비거나 "전체"가 되지 않는다. */
    @Test
    fun interruptedFirstLoadStillRestoresTheSavedSelection() = runTest {
        val saved = mapOf("posting" to listOf("b"), "comment" to listOf("d"))
        var shown: Map<String, Map<String, String>> = noLists
        var commentHangs = true
        suspend fun load() {
            readGalleryLists(shown) { type ->
                if (type == "comment" && commentHangs) awaitCancellation()
                GallListResult.Success(lists.getValue(type))
            }?.let { shown = it }
        }
        val first = launch { load() }
        runCurrent()
        first.cancelAndJoin()
        commentHangs = false
        val before = shown
        load()
        // 글을 켜 두었을 때(빈 선택이던 경우)와 댓글만 켜 두었을 때("전체"이던 경우).
        assertEquals(listOf("b"), refreshedSelections("posting", emptyList(), null, emptyMap(), before, shown, saved).selected)
        assertEquals(listOf("b"), refreshedSelections("comment", emptyList(), null, emptyMap(), before, shown, saved).other)
    }

    @Test
    fun galleryListsKeepTheOldListWhenBlockedAndStopWhenLoggedOut() = runTest {
        var reads = 0
        assertEquals(mapOf("posting" to posts, "comment" to comments),
            readGalleryLists(lists + ("posting" to posts)) { reads++; GallListResult.Blocked })
        assertEquals(2, reads)
        assertEquals(lists, readGalleryLists(noLists) { if (reads++ == 2) GallListResult.Blocked else GallListResult.Success(lists.getValue(it)) })
        assertNull(readGalleryLists(lists) { GallListResult.SessionExpired })
    }

    /** 말머리 질문 g1·g2에 [press]로 답하고, 다른 탭 확인(100ms)이 끝난 뒤 시작한 갤러리들. */
    private fun TestScope.startedAfter(press: ((gallery: String, delete: Boolean) -> Unit) -> Unit): List<List<String>> {
        val started = mutableListOf<List<String>>()
        val controller = DccleanerTaskController(scope = backgroundScope)
        controller.restoreRestricted(RestrictedSnapshot("task", listOf(RestrictedGallery("g1", "갤1", listOf("1")), RestrictedGallery("g2", "갤2", listOf("2"))), loginId = "me"))
        val answer = RestrictedAnswer(controller)
        press { gallery, delete -> answer.press(this@startedAfter, gallery, delete, { delay(100); false }) { started += it.map { g -> g.key } }; runCurrent() }
        advanceUntilIdle()
        return started
    }

    @Test
    fun deletePressedTwiceStartsOnce() = runTest {
        assertEquals(listOf(listOf("g1")), startedAfter { it("g1", true); it("g1", true) })
    }

    /** "삭제" 뒤 기다리는 동안 누른 "건너뛰기"가 이긴다. 모두 삭제였으면 건너뛴 갤러리만 빠진다. */
    @Test
    fun skipPressedWhileDeleteWaitsIsKept() = runTest {
        val all = RESTRICTED_ALL_GALLERIES
        assertEquals(emptyList(), startedAfter { it("g1", true); it("g1", false) })
        assertEquals(emptyList(), startedAfter { it(all, true); it(all, false) })
        assertEquals(listOf(listOf("g2")), startedAfter { it(all, true); it("g1", false) })
    }
}

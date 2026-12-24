package com.dccleaner.app.ui.screen

import com.dccleaner.app.model.DeletePhase
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.model.dccleanerUiColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 종류별 (갤러리 목록, 고른 것)으로 만든 화면 값. [editing]이 설정 중인 종류다. */
internal fun startState(
    posting: Pair<Map<String, String>, List<String>>,
    comment: Pair<Map<String, String>, List<String>>,
    info: UserInfo?,
    both: Boolean = true,
    editing: String = "posting"
): DccleanerScreenState {
    val (mine, other) = if (editing == "posting") posting to comment else comment to posting
    val otherType = if (editing == "posting") "comment" else "posting"
    return DccleanerScreenState(
        uiColors = dccleanerUiColors(false), isDarkTheme = false, id = "", pw = "", loginInfo = info,
        saveLogin = false, savedAccounts = emptyList(), isLoggingIn = false, sessionExpired = false,
        deleteUiActive = false, runningLoginId = "", displayedGallery = "", displayedProgress = 0f, displayedDeletedCount = 0,
        displayedTotalCount = 0, displayedDeleteLog = emptyList(), selectedTab = 0, developerMode = false,
        commentCleanerRunning = false, postingGallList = posting.first, commentGallList = comment.first, deleteType = editing,
        selectedGallList = mine.second, twocaptchaKey = "", isTwocaptchaValid = null, isCheckingTwocaptcha = false,
        minRecommendToKeep = "10", minCommentToKeep = "5", minViewToKeep = "1000", recommendFilterEnabled = true,
        commentFilterEnabled = false, viewFilterEnabled = false, postContentFilterEnabled = false, postContentRegex = "",
        postContentRegexNegate = false, myPostFilterEnabled = true, dcconOnlyFilterEnabled = false, commentContentFilterEnabled = false,
        commentContentRegex = "", commentContentRegexNegate = false, dateFilterEnabled = false, deleteNewestFirst = false,
        deleteQuestionPosts = false, minPostAgeDaysToDelete = "30", dateRecentOnly = false, recordGuestbookLog = false,
        latestVersion = null, currentVersion = "1", isCheckingVersion = false, showErrorDialog = false, errorMessage = "",
        isCheckingDeletionSession = false, showDeleteConfirmDialog = false, activeFilters = emptyList(),
        showDeleteProgressDialog = false, progressDeleteType = editing, deleteBoth = both, otherSelectedGallList = other.second,
        otherPhase = DeletePhase(otherType, other.second, other.first, dateFilterEnabled = true, deleteNewestFirst = false,
            minPostAgeDaysToDelete = 7),
        isCompleted = false, isDeleting = false, estimatedTimeLeft = 0, currentDeletionSpeedPerHour = 0, nextCaptchaEstimatedTimeLeft = 0,
        isTwoCaptchaConfigured = false, showStopDeleteDialog = false, showCaptchaDialog = false, accountToDelete = null,
        showDeleteAccountDialog = false, guestbookUserListText = "", guestbookMessageText = "", guestbookShowConfirmDialog = false,
        showGuestbookProgressDialog = false, guestbookIsSending = false, guestbookProgressDone = 0, guestbookProgressTotal = 0,
        guestbookSuccessCount = 0, guestbookFailCount = 0, guestbookCacheEnabled = true, guestbookCachedUserCount = 0
    )
}

/** 글+댓글을 골랐는데 한쪽에 쓴 게 없을 때 초고속이 실제로 지울 종류. 서버는 빈 갤러리 목록을 '전체 갤러리'로 본다. */
class ProxyStartTypesTest {
    private val galls = mapOf("a" to "A갤", "b" to "B갤", "c" to "C갤")

    private val none = emptyMap<String, String>() to emptyList<String>()
    private val some = galls to listOf("a", "b")

    @Test
    fun theKindWithNothingWrittenIsLeftOutOfTheServerJob() {
        for (editing in listOf("posting", "comment")) {
            val noComments = startState(some, none, UserInfo("닉", "12", "0"), editing = editing)
            assertNull(noComments.unselectedType(), editing)
            assertEquals("posting", noComments.proxyFirstDeleteType())
            val posts = noComments.toProxyJobConfig()
            assertEquals(listOf("a", "b"), posts.galleries)
            assertNull(posts.followUp)
            // 남은 종류의 조건은 그대로, 뺀 종류의 조건은 보내지 않는다.
            assertTrue(posts.recommendFilterEnabled && !posts.myPostFilterEnabled)
            assertEquals(if (editing == "posting") 30 else 7, posts.minPostAgeDays)
            assertEquals(listOf("게시글"), noComments.deletePhasesForDialog(together = true).map { it.label })

            val noPosts = startState(none, some, UserInfo("닉", "0", "3"), editing = editing)
            assertNull(noPosts.unselectedType(), editing)
            assertEquals("comment", noPosts.proxyFirstDeleteType())
            assertEquals(listOf("a", "b"), noPosts.toProxyJobConfig().galleries)
            assertNull(noPosts.toProxyJobConfig().followUp)
        }
    }

    @Test
    fun bothKindsAreStillSentWhenBothHaveSomething() {
        val state = startState(some, galls to listOf("c"), UserInfo("닉", "12", "3"))
        assertNull(state.unselectedType())
        assertEquals("comment", state.proxyFirstDeleteType())
        val config = state.toProxyJobConfig()
        assertEquals(listOf("c"), config.galleries)
        assertEquals("posting", config.followUp?.deleteType)
        assertEquals(listOf("a", "b"), config.followUp?.galleries)
        assertTrue(config.recommendFilterEnabled && config.myPostFilterEnabled)
        assertEquals(2, state.deletePhasesForDialog(together = true).size)
    }

    @Test
    fun anEmptyListThatMayBeAFailedReadStillStopsTheStart() {
        for (info in listOf(UserInfo("닉", "12", "3"), UserInfo("", "", ""), UserInfo("닉", "12", ""), null)) {
            assertEquals("comment", startState(some, none, info).unselectedType(), "$info")
        }
        // 갤러리는 있는데 다 뺐거나, 둘 다 비었거나, 한 종류만 고른 경우도 그대로 막는다.
        assertEquals("comment", startState(some, galls to emptyList(), UserInfo("닉", "12", "0")).unselectedType())
        assertNotNull(startState(none, none, UserInfo("닉", "0", "0")).unselectedType())
        assertEquals("comment", startState(some, none, UserInfo("닉", "12", "0"), both = false, editing = "comment").unselectedType())
    }

    /** 검사를 통과한 설정에 빈 목록(서버에선 전체)이 있으면, 그 종류의 갤러리를 사용자가 정말 모두 고른 것뿐이다. */
    @Test
    fun anEmptyGalleryListReachesTheServerOnlyWhenEveryGalleryWasPicked() {
        val kinds = listOf(none, galls to emptyList(), some, galls to galls.keys.toList(), emptyMap<String, String>() to listOf("a"))
        val counts = listOf("0", "3", "")
        var started = 0
        for (posting in kinds) for (comment in kinds) for (posts in counts) for (comments in counts) for (nick in listOf("닉", ""))
            for (both in listOf(true, false)) for (editing in listOf("posting", "comment")) {
                val state = startState(posting, comment, UserInfo(nick, posts, comments), both, editing)
                if (state.unselectedType() != null) continue
                started++
                val config = state.toProxyJobConfig()
                val sent = listOf(state.proxyFirstDeleteType() to config.galleries) +
                    listOfNotNull(config.followUp?.let { it.deleteType to it.galleries })
                for ((type, galleries) in sent) if (galleries.isEmpty()) {
                    val (list, picked) = if (type == "posting") posting else comment
                    assertTrue(list.isNotEmpty() && picked.toSet() == list.keys, "$type $posting $comment $posts/$comments $both $editing")
                }
            }
        assertTrue(started > 0)
    }

    /** 빠진 종류의 "최근부터"·조건이 예상 속도와 "최대"에 남지 않는다. 지우는 종류의 것은 그대로 센다. */
    @Test
    fun theKindLeftOutDoesNotChangeTheEstimate() {
        val info = UserInfo("닉", "12", "0")
        val all = galls to galls.keys.toList()
        val leftOutIsOther = startState(all, none, info).let {
            it.copy(otherPhase = it.otherPhase!!.copy(deleteNewestFirst = true), otherActiveFilters = listOf("내 글에 단 댓글만"))
        }
        val leftOutIsEditing = startState(all, none, info, editing = "comment").copy(deleteNewestFirst = true, activeFilters = listOf("내 글에 단 댓글만"))
        for (state in listOf(leftOutIsOther, leftOutIsEditing)) {
            assertFalse(state.newestFirstAny)
            assertEquals(12 to false, state.deleteTargetEstimate())
        }
        val both = leftOutIsOther.copy(commentGallList = galls, loginInfo = UserInfo("닉", "12", "3"))
        assertTrue(both.newestFirstAny)
        assertEquals(15 to true, both.deleteTargetEstimate())
    }
}

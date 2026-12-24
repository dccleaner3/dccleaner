package com.dccleaner.app.ui.screen

import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.dccleaner.app.ui.cleaner.DcCleanerTabContent
import com.dccleaner.app.ui.cleaner.DeleteMethod
import com.dccleaner.app.ui.theme.DccleanerTheme
import com.dccleaner.app.model.dccleanerUiColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 삭제 중 클리너 탭: 설정 대신 요약만 보여 대상·조건·방식을 바꾸거나 새로 시작할 길이 없다. */
@OptIn(ExperimentalComposeUiApi::class)
class LockedWhileDeletingTest {
    private fun clickables(locked: DeleteMethod?): Int =
        ImageComposeScene(width = 400, height = 1200, density = Density(1f)) {
            DccleanerTheme(darkTheme = false) {
                DcCleanerTabContent(
                    uiColors = dccleanerUiColors(false),
                    postingGallList = linkedMapOf("g1" to "갤러리"),
                    commentGallList = linkedMapOf("g1" to "갤러리"),
                    deleteType = "posting",
                    onDeleteTypeChange = {},
                    onShowDeleteDialog = {},
                    selectedGallList = listOf("g1"),
                    onSelectedGallListChange = {},
                    minRecommendToKeep = "",
                    onMinRecommendToKeepChange = {},
                    minCommentToKeep = "",
                    onMinCommentToKeepChange = {},
                    minViewToKeep = "",
                    onMinViewToKeepChange = {},
                    recommendFilterEnabled = false,
                    onRecommendFilterEnabledChange = {},
                    commentFilterEnabled = false,
                    onCommentFilterEnabledChange = {},
                    viewFilterEnabled = false,
                    onViewFilterEnabledChange = {},
                    postContentFilterEnabled = false,
                    onPostContentFilterEnabledChange = {},
                    postContentRegex = "",
                    onPostContentRegexChange = {},
                    postContentRegexNegate = false,
                    onPostContentRegexNegateChange = {},
                    myPostFilterEnabled = false,
                    onMyPostFilterEnabledChange = {},
                    dcconOnlyFilterEnabled = false,
                    onDcconOnlyFilterEnabledChange = {},
                    commentContentFilterEnabled = false,
                    onCommentContentFilterEnabledChange = {},
                    commentContentRegex = "",
                    onCommentContentRegexChange = {},
                    commentContentRegexNegate = false,
                    onCommentContentRegexNegateChange = {},
                    dateFilterEnabled = false,
                    onDateFilterEnabledChange = {},
                    deleteNewestFirst = false,
                    onDeleteNewestFirstChange = {},
                    deleteQuestionPosts = false,
                    onDeleteQuestionPostsChange = {},
                    minPostAgeDaysToDelete = "",
                    onMinPostAgeDaysToDeleteChange = {},
                    dateRecentOnly = false,
                    onDateRecentOnlyChange = {},
                    recordGuestbookLog = false,
                    lockedMethod = locked,
                    methodPicker = { Button(onClick = {}) { Text("방식") } }
                )
            }
        }.use { scene ->
            scene.render()
            fun count(node: SemanticsNode): Int =
                (if (node.config.contains(SemanticsActions.OnClick)) 1 else 0) + node.children.sumOf(::count)
            scene.semanticsOwners.sumOf { count(it.rootSemanticsNode) }
        }

    @Test
    fun nothingCanBePressedWhileDeleting() {
        assertTrue(clickables(locked = null) > 0)
        DeleteMethod.entries.forEach { assertEquals(0, clickables(it), "$it") }
    }
}

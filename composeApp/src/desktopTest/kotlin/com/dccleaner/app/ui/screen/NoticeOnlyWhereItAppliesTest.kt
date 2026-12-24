package com.dccleaner.app.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.model.ProxyCleanerPricingTier
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.ui.cleaner.CommentDeleteConditionCard
import com.dccleaner.app.ui.cleaner.PostDeleteConditionCard
import com.dccleaner.app.ui.dialog.CaptchaDialogContent
import com.dccleaner.app.ui.proxy.FastChargeSheetContent
import com.dccleaner.app.ui.proxy.ProxyHandOffDialog
import com.dccleaner.app.ui.theme.DccleanerTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 일부에게만 맞는 안내는 그 사람에게만 보인다(사용자 2026-12-23: 초고속을 안 쓰는데 "초고속이 느려져요"가 늘 보임). */
@OptIn(ExperimentalComposeUiApi::class)
class NoticeOnlyWhereItAppliesTest {
    private val colors = dccleanerUiColors(false)

    private fun textOf(content: @Composable () -> Unit): String =
        ImageComposeScene(width = 720, height = 1600, density = Density(2f)) {
            DccleanerTheme(darkTheme = false) { Surface(color = colors.background) { Box(Modifier.padding(16.dp)) { content() } } }
        }.use { scene ->
            scene.render()
            fun texts(node: SemanticsNode): List<String> =
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + node.children.flatMap(::texts)
            scene.semanticsOwners.flatMap { texts(it.rootSemanticsNode) }.joinToString("\n")
                .replace("\u2060", "").replace('\u00A0', ' ')
        }

    @Test
    fun newestFirstSlowHintOnlyForFast() {
        for (fast in listOf(false, true)) {
            val post = textOf {
                PostDeleteConditionCard(
                    uiColors = colors,
                    minRecommendToKeep = "", onMinRecommendToKeepChange = {}, minCommentToKeep = "", onMinCommentToKeepChange = {},
                    minViewToKeep = "", onMinViewToKeepChange = {}, recommendFilterEnabled = false, onRecommendFilterEnabledChange = {},
                    commentFilterEnabled = false, onCommentFilterEnabledChange = {}, viewFilterEnabled = false, onViewFilterEnabledChange = {},
                    postContentFilterEnabled = false, onPostContentFilterEnabledChange = {}, postContentRegex = "", onPostContentRegexChange = {},
                    postContentRegexNegate = false, onPostContentRegexNegateChange = {}, dateFilterEnabled = false, onDateFilterEnabledChange = {},
                    deleteNewestFirst = true, onDeleteNewestFirstChange = {}, deleteQuestionPosts = false, onDeleteQuestionPostsChange = {},
                    minPostAgeDaysToDelete = "", onMinPostAgeDaysToDeleteChange = {}, dateRecentOnly = false, onDateRecentOnlyChange = {},
                    fast = fast
                )
            }
            val comment = textOf {
                CommentDeleteConditionCard(
                    uiColors = colors,
                    myPostFilterEnabled = false, onMyPostFilterEnabledChange = {}, dcconOnlyFilterEnabled = false, onDcconOnlyFilterEnabledChange = {},
                    commentContentFilterEnabled = false, onCommentContentFilterEnabledChange = {}, commentContentRegex = "",
                    onCommentContentRegexChange = {}, commentContentRegexNegate = false, onCommentContentRegexNegateChange = {},
                    dateFilterEnabled = false, onDateFilterEnabledChange = {}, deleteNewestFirst = true, onDeleteNewestFirstChange = {},
                    minPostAgeDaysToDelete = "", onMinPostAgeDaysToDeleteChange = {}, dateRecentOnly = false, onDateRecentOnlyChange = {},
                    fast = fast
                )
            }
            assertTrue("최근 글부터 삭제" in post && "최근 댓글부터 삭제" in comment)
            assertEquals(fast, "초고속" in post, post)
            assertEquals(fast, "초고속" in comment, comment)
        }
    }

    @Test
    fun mobileGallogWarningNotOnPc() {
        val text = textOf { CaptchaDialogContent(colors, {}, {}, {}, {}) }
        assertTrue("PC 버전 갤로그에서" in text, text)
        assertFalse("모바일 갤로그" in text, text)
    }

    @Test
    fun chargeSheetComparesWithTheWayTheyDelete() {
        fun sheet(twoCaptcha: Boolean) = textOf {
            FastChargeSheetContent(colors, ProxyCleanerPricing(0.3, 3_000, 3.0, listOf(ProxyCleanerPricingTier(1, null, 1.0)), ""), 20_000 to 20_000, 0L, false, { _, _ -> }, {}, twoCaptcha = twoCaptcha)
        }
        assertTrue("5분마다 캡챠" in sheet(false))
        val two = sheet(true)
        assertTrue("2Captcha로는 약" in two && "분마다 캡챠" !in two && "일반 삭제로는" !in two, two)
    }

    @Test
    fun handOffNamesTheRunningMethod() {
        fun dialog(twoCaptcha: Boolean) = textOf {
            ProxyHandOffDialog(colors, 500, 100, {}, {}, twoCaptcha = twoCaptcha)
        }
        assertTrue("일반 삭제 계속하기" in dialog(false))
        val two = dialog(true)
        assertTrue("2Captcha로 계속하기" in two && "일반 삭제" !in two, two)
    }
}

package com.dccleaner.app.recap

import androidx.compose.foundation.layout.size
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import com.dccleaner.app.ui.recap.BestPostBody
import com.dccleaner.app.ui.recap.STORY_COLORS
import com.dccleaner.app.ui.recap.StoryFrame
import com.dccleaner.app.ui.recap.StoryHead
import com.dccleaner.app.ui.theme.DccleanerTheme
import kotlinx.datetime.LocalDate
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test

/** 올해의 글 카드: 띄어쓰기 없는 긴 제목·큰 글씨·낮은 카드에서도 그려진다(예외 없이). RECAP_CAP_DIR가 있으면 그림도 남긴다. */
@OptIn(ExperimentalComposeUiApi::class)
class BestPostCardTest {
    private val titles = mapOf(
        "long" to "오늘 퇴근길에 지하철에서 있었던 일 썰 푼다 진짜 어이없어서 웃음밖에 안 나옴",
        "nospace" to "ㅋ".repeat(60)
    )

    @Test
    fun drawsEveryTitleAtEveryCardSizeAndFontScale() {
        val dir = System.getenv("RECAP_CAP_DIR")?.let(::File)
        for ((name, title) in titles) for ((size, height) in listOf("" to 380, "compact_" to 280, "compact_220" to 220)) for (big in listOf(false, true)) {
            val best = RecapTopPost(LocalDate(2026, 3, 14), "싱글벙글 지구촌 마이너갤", title, 1234)
            val compact = height < 320
            ImageComposeScene(width = 720, height = height * 2 + 64, density = Density(2f, if (big) 1.3f else 1f)) {
                DccleanerTheme(darkTheme = false) {
                    StoryFrame(Modifier.size(328.dp, height.dp), STORY_COLORS[1], if (compact) 20.dp else 24.dp) {
                        StoryHead("올해의 글")
                        BestPostBody(best, compact)
                    }
                }
            }.use { scene ->
                val image = scene.render()
                dir?.let { File(it, "best_${name}_$size${if (big) "big_" else ""}360.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes) }
            }
        }
    }
}

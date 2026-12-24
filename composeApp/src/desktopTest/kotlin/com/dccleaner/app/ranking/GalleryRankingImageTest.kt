package com.dccleaner.app.ranking

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.datetime.LocalDate
import java.util.zip.CRC32
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GalleryRankingImageTest {
    // Compose 1.13부터 창·장면 없이 글자·그림을 그리려면 데스크톱 구현을 먼저 등록한다(앱은 application이 등록).
    init { @OptIn(InternalComposeUiApi::class) registerSkikoComposeImplementation() }

    private val day = LocalDate(2026, 10, 1)

    private fun user(i: Int) = RankedUser(
        nick = "닉네임$i", idLabel = "user$i", activityMinutes = 500 - i, posts = 300 - i, comments = 900 - i,
        postRank = i + 1, commentRank = i + 1, dayBlocks = listOf(i * 3..i * 3 + 40, 700..760), avgCommentsPerPost = 3,
        received = 1_000 - i, concepts = 9 - i % 9, noReply = 40 - i % 40, views = 90_000L - i, dccons = 100 - i % 100, answered = 5, commentsFromOthers = 100
    )

    /** 기존 세 기준(시간·글·댓글)만 있는 결과. */
    private fun result(users: Int) = List(users, ::user).let {
        GalleryRankingResult(RankingGallery("test", GalleryKind.MINOR, "테스트"), RankingPeriod.DAY, day..day,
            mapOf(RankingSort.TIME to it, RankingSort.POST to it.reversed(), RankingSort.COMMENT to it), 100_000, 200_000)
    }

    /** 모든 기준과 갤 전체 묶음(요약·1위·인기글·키워드)까지 있는 결과. */
    private fun fullResult(users: Int) = List(users, ::user).let { list ->
        val post = { n: Int -> PopularPost(n.toLong(), "제목이 꽤 길게 이어지는 인기글 $n 번째 이야기", "글쓴이$n(id$n)", 9_000 - n, 300 - n, n % 2 == 0) }
        result(users).copy(
            rankings = RankingSort.entries.associateWith { list },
            summary = GallerySummary(participants = 1_204, posters = 400, commenters = 1_100, top10Share = 31.4, concepts = 212, deletedPosts = 3_412, deletedShare = 21.7),
            popular = PopularPosts(List(6, post), List(5) { post(it + 6) }),
            keywords = List(40) { "키워드${it + 1}" to 400 - it * 9 }
        )
    }

    private fun image(result: GalleryRankingResult, sorts: List<RankingSort> = RankingSort.MAIN,
                      extras: List<RankingExtra> = emptyList(), cover: ImageBitmap? = null) = RankingImage(
        result, TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr),
        FontFamily(Font("DCCleanerRanking-Medium", rankingFontBytes(), FontWeight.Medium)), emptyMap(), sorts = sorts, extras = extras,
        cover = cover
    )

    private fun RankingImage.png() = ByteArrayOutputStream().also { writePng(it) }.toByteArray()

    @Test fun pngWriterRoundTripsPixels() {
        val rows = List(5) { y -> IntArray(4) { x -> 0xFF000000.toInt() or (x * 40 shl 16) or (y * 50 shl 8) or (x + y) } }
        val bytes = ByteArrayOutputStream().also { out -> PngWriter(out, 4, 5).use { png -> rows.forEach(png::writeRow); png.finish() } }.toByteArray()
        val decoded = ImageIO.read(ByteArrayInputStream(bytes))
        rows.forEachIndexed { y, row -> row.forEachIndexed { x, pixel -> assertEquals(pixel, decoded.getRGB(x, y)) } }
    }

    @Test fun pngChunksHaveValidCrc() {
        val bytes = ByteArrayOutputStream().also { out ->
            PngWriter(out, 1, 1).use { it.writeRow(intArrayOf(0xFF102030.toInt())); it.finish() }
        }.toByteArray()
        var at = 8
        val types = mutableListOf<String>()
        while (at < bytes.size) {
            val buffer = java.nio.ByteBuffer.wrap(bytes, at, bytes.size - at)
            val length = buffer.int
            val crc = CRC32().apply { update(bytes, at + 4, length + 4) }.value.toInt()
            assertEquals(crc, java.nio.ByteBuffer.wrap(bytes, at + 8 + length, 4).int)
            types += String(bytes, at + 4, 4, Charsets.US_ASCII)
            at += 12 + length
        }
        assertEquals("IHDR", types.first())
        assertEquals("IEND", types.last())
        assertTrue("IDAT" in types)
    }

    @Test fun rankNumbersFitTheirSlot() {
        // 세 자리 순위가 "3…"처럼 잘린 적이 있다. 가장 넓은 숫자로 네 자리까지 본다.
        val measurer = TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)
        val style = androidx.compose.ui.text.TextStyle(fontSize = androidx.compose.ui.unit.TextUnit(MIN_TEXT, androidx.compose.ui.unit.TextUnitType.Sp),
            fontFamily = FontFamily(Font("DCCleanerRanking-Medium", rankingFontBytes(), FontWeight.Medium)), fontWeight = FontWeight.Bold)
        val widest = ('0'..'9').maxOf { measurer.measure("$it".repeat(4), style, density = Density(1f)).size.width }
        assertTrue(widest <= RANK_WIDTH, "$widest")
    }

    @Test fun longImageIsContinuousAcrossStrips() {
        assertContinuous(image(result(30)))
    }

    private fun assertContinuous(long: RankingImage) {
        val decoded = ImageIO.read(ByteArrayInputStream(long.png()))
        assertTrue(decoded.width <= 849, "디시 자동 축소에 걸리는 폭: ${decoded.width}")
        assertTrue(decoded.height > RankingImage.STRIP_ROWS * 5, "height=${decoded.height}")
        // 띠 높이를 달리해 그려도 픽셀이 같아야 경계에서 잘리거나 겹치지 않은 것이다.
        val other = ImageIO.read(ByteArrayInputStream(long.png(stripRows = 994)))
        assertEquals(decoded.height, other.height)
        // 가장자리 안티앨리어싱은 그리는 자리에 따라 몇 점만 살짝 달라진다(재 보니 24를 넘는 점 8개). 옅은 구분선도 한 줄 잘리면 수백 점이다.
        val different = (0 until decoded.height).sumOf { y -> (0 until decoded.width).count { x ->
            val (p, q) = decoded.getRGB(x, y) to other.getRGB(x, y)
            listOf(0, 8, 16).any { abs((p shr it and 0xFF) - (q shr it and 0xFF)) > 24 }
        } }
        assertTrue(different <= 100, "다른 점 $different")
    }

    private fun RankingImage.png(stripRows: Int) =
        ByteArrayOutputStream().also { writePng(it, stripRows = stripRows) }.toByteArray()

    @Test fun onlyChosenSortsAddHeight() {
        val all = ImageIO.read(ByteArrayInputStream(image(result(5)).png()))
        val one = ImageIO.read(ByteArrayInputStream(image(result(5), listOf(RankingSort.POST)).png()))
        assertTrue(all.height > one.height * 2, "all=${all.height} one=${one.height}")
    }

    @Test fun splitsImagesTooLongForDcUpload() {
        val split = image(result(600))
        assertTrue(split.pageCount > 1)
        for (page in 0 until split.pageCount) assertTrue(split.pageRows(page) <= 49_000, "page $page")
        // 나뉜 장의 PNG 머리에 적힌 세로가 그 장의 줄 수와 같아야 한다.
        val second = ByteArrayOutputStream().also { split.writePng(it, page = 1) }.toByteArray()
        assertEquals(split.pageRows(1), java.nio.ByteBuffer.wrap(second, 20, 4).int)
        assertEquals(1, image(result(100), listOf(RankingSort.POST)).pageCount)
    }

    @Test fun previewShowsOnlyTheTopOfLongImages() {
        val long = image(result(100), listOf(RankingSort.POST))
        assertTrue(long.previewCut)
        assertEquals(1500, long.preview().height)
        assertFalse(image(result(3), listOf(RankingSort.POST)).previewCut)
    }

    @Test fun failedWriteLeavesExistingFileAlone() {
        val dir = kotlin.io.path.createTempDirectory().toFile()
        val target = File(dir, "a.png").apply { writeText("old") }
        val stale = File(dir, "dead.part").apply { writeText("x"); setLastModified(0) }
        assertFailsWith<IllegalStateException> { writeFileSafely(target) { it.write(1); error("boom") } }
        assertEquals("old", target.readText())
        assertFalse(stale.exists())
        assertEquals(listOf("a.png"), dir.list()!!.toList())
        writeFileSafely(target) { it.write("new".toByteArray()) }
        assertEquals("new", target.readText())
        assertEquals(listOf("a.png"), dir.list()!!.toList())
        dir.deleteRecursively()
    }

    @Test fun extrasAndNewSortsAreContinuousAcrossStrips() {
        // 구름·인기글·요약 카드가 띠 경계에 걸려도 이어져야 한다.
        assertContinuous(image(fullResult(20), RankingSort.entries, RankingExtra.entries))
    }

    @Test fun sameInputDrawsTheSameCloud() {
        fun png() = image(fullResult(3), listOf(RankingSort.POST), listOf(RankingExtra.KEYWORDS)).png()
        assertTrue(png().contentEquals(png()))
    }

    @Test fun skippedResultHidesCommentDetails() {
        // 카드 회색 줄은 시간·글·댓글 중 보고 있는 기준을 뺀 나머지만. 평균·비율은 각자 순위 기준이라 다시 적지 않는다.
        val full = fullResult(3)
        assertEquals(listOf(RankingSort.TIME, RankingSort.COMMENT), full.cardDetailSorts(RankingSort.POST))
        assertEquals(RankingSort.MAIN, full.cardDetailSorts(RankingSort.RATIO))
        val skipped = full.copy(commentsSkipped = true, rankings = full.rankings.filterKeys { !it.needsComments })
        assertEquals(emptyList(), skipped.cardDetailSorts(RankingSort.POST))
        assertEquals(listOf(RankingSort.POST), skipped.cardDetailSorts(RankingSort.RECEIVED))
    }

    @Test fun eachExtraAddsHeight() {
        fun height(extras: List<RankingExtra>) = image(fullResult(3), listOf(RankingSort.POST), extras).pageRows(0)
        val none = height(emptyList())
        // 대문은 머리의 트로피 자리에 들어가 높이를 바꾸지 않는다(아래 coverReplacesTrophyWithoutAddingHeight).
        for (extra in RankingExtra.entries - RankingExtra.COVER) assertTrue(height(listOf(extra)) > none + 100, "$extra")
        // 결과에 거리가 없는 묶음은 골라도 그리지 않는다.
        val bare = result(3)
        assertEquals(image(bare, listOf(RankingSort.POST)).pageRows(0),
            image(bare, listOf(RankingSort.POST), listOf(RankingExtra.POPULAR, RankingExtra.KEYWORDS)).pageRows(0))
    }

    @Test fun coverReplacesTrophyWithoutAddingHeight() {
        // 흰 바탕 로고처럼 가장자리가 밝은 대문. 결과에 대문이 있어야 함께 넣기로 고를 수 있다.
        val cover = ImageBitmap(550, 350).also { CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(it), Size(550f, 350f)) {
            drawRect(Color.White); drawCircle(Color.Red, 120f)
        } }
        val withCover = result(3).copy(cover = byteArrayOf(1))
        fun png(extras: List<RankingExtra>, bitmap: ImageBitmap?) = ImageIO.read(ByteArrayInputStream(image(withCover, extras = extras, cover = bitmap).png()))
        val trophy = png(emptyList(), cover)
        val drawn = png(listOf(RankingExtra.COVER), cover)
        assertEquals(trophy.height, drawn.height)
        // 대문 가운데(오른쪽 위)에 빨간 원이 보이고, 대문을 끄면 없다.
        fun red(img: java.awt.image.BufferedImage) = img.getRGB(649, 192).let { (it shr 16 and 0xFF) > 180 && (it shr 8 and 0xFF) < 80 }
        assertTrue(red(drawn))
        assertFalse(red(trophy))
        // 대문 그림을 못 받았으면 골라도 트로피 그대로다.
        assertEquals(trophy.getRGB(649, 192), png(listOf(RankingExtra.COVER), null).getRGB(649, 192))
    }

    @Test fun nameNeverRunsPastItsWidth() {
        // 글자 하나 = 크기만큼(닉), 꼬리 글자 하나 = 15.
        fun fit(nick: String, tail: String, icon: Float, max: Float) =
            fitName(nick, tail, icon, max, 32f, 28f, nickWidth = { t, size -> t.length * size }, tailWidth = { t -> t.length * 15f })
        fun width(f: NameFit) = f.nick.length * f.nickSize + (if (f.tail.isEmpty()) 0f else f.tail.length * 15f + 4f) + if (f.icon) 36f else 0f
        // 자리가 넉넉하면 그대로
        assertEquals(NameFit("ㅇㅇ", 32f, "(link0352)", true), fit("ㅇㅇ", "(link0352)", 36f, 500f))
        // 공동 1위 둘이 나눠 쓰는 좁은 자리(사용자 제보: 이름이 값 글자 위로 겹침)부터 아주 좁은 자리까지 한 번도 넘지 않는다.
        for (max in listOf(260f, 200f, 150f, 120f, 90f, 70f)) {
            val f = fit("오른쪽값과겹치던긴닉네임", "(camel4819)", 36f, max)
            assertTrue(width(f) <= max, "max=$max fit=$f")
            assertTrue(f.nick.isNotEmpty())
        }
        // 줄이는 순서: 아이콘 먼저, 다음 꼬리 말줄임, 마지막에 꼬리를 뺀다.
        assertFalse(fit("ㅇㅇ", "(camel4819)", 36f, 230f).icon)
        assertEquals("(cam…)", fit("ㅇㅇ", "(camel4819)", 36f, 160f).tail)
        assertEquals("", fit("ㅇㅇ", "(camel4819)", 36f, 70f).tail)
    }

    @Test fun skippedCommentsDrawNoTimeline() {
        val skipped = result(3).let { it.copy(rankings = it.rankings - RankingSort.COMMENT, commentsSkipped = true) }
        fun height(result: GalleryRankingResult, timeline: Boolean) = RankingImage(
            result, TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr),
            FontFamily(Font("DCCleanerRanking-Medium", rankingFontBytes(), FontWeight.Medium)), emptyMap(),
            timeline = timeline).pageRows(0)
        assertEquals(height(skipped, timeline = false), height(skipped, timeline = true))
        assertTrue(height(result(3), timeline = true) > height(result(3), timeline = false))
    }

    /** 하루치뿐인 주·월·연 이미지에는 날짜 줄이 있어 그만큼 머리가 높고, 그 아래는 하루 이미지와 똑같다(머리 높이와 배치가 같이 맞음). */
    @Test fun oneDayPeriodsHaveADateLineAndMatchingHeaderHeight() {
        fun draw(period: RankingPeriod) = image(result(3).copy(period = period), listOf(RankingSort.POST)).png()
            .let { ImageIO.read(ByteArrayInputStream(it)) }
        val daily = draw(RankingPeriod.DAY)
        for (period in listOf(RankingPeriod.WEEK, RankingPeriod.MONTH, RankingPeriod.YEAR)) {
            val drawn = draw(period)
            val extra = drawn.height - daily.height
            assertTrue(extra > 20, "$period 에 날짜 줄 자리가 없음($extra)")
            // 저장 배율 때문에 옮긴 거리가 정수 픽셀이 아니라 가장자리만 조금 다르다. 배치가 어긋나면 평균이 크게 벌어진다.
            fun difference(shift: Int): Double {
                val diffs = (daily.height / 2 until daily.height - 40).flatMap { y -> (0 until daily.width step 5).map { x ->
                    abs((daily.getRGB(x, y) and 0xFF) - (drawn.getRGB(x, y + shift) and 0xFF)) } }
                return diffs.average()
            }
            assertTrue(difference(extra) * 4 < difference(extra - 8), "$period 날짜 줄 아래가 ${extra}px만큼 밀리지 않음: ${difference(extra)} / ${difference(extra - 8)}")
        }
    }
}

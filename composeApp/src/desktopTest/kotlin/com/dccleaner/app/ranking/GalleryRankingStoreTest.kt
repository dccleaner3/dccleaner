package com.dccleaner.app.ranking

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.io.ByteArrayOutputStream
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 다 만든 갤창랭킹을 파일 글자로 바꿨다 되읽으면 결과·이미지·텍스트가 그대로인지. */
class GalleryRankingStoreTest {
    // Compose 1.13부터 창·장면 없이 글자·그림을 그리려면 데스크톱 구현을 먼저 등록한다(앱은 application이 등록).
    init { @OptIn(InternalComposeUiApi::class) registerSkikoComposeImplementation() }

    private val gallery = RankingGallery("test", GalleryKind.MINOR, "테스트 \"마이너\"\n갤러리", "https://dcimg.dcinside.com/cover.png")

    private fun done(period: RankingPeriod, dates: ClosedRange<LocalDate>, seed: Int, skipped: Boolean = false): GalleryRankingState.Done {
        val g = RandomGallery.make(seed, dates)
        val acc = GalleryRankingAggregator.Accumulator(dates, RandomGallery.GENERIC)
        g.posts.forEach(acc::addPost)
        var order = 0L
        g.comments.flatten().forEach { acc.addComment(it, order++) }
        val result = acc.result(gallery, period, Int.MAX_VALUE, skipComments = skipped)
        val icons = result.byTime.map { it.iconUrl }.filter(String::isNotEmpty).distinct().associateWith { it.toByteArray() + byteArrayOf(0, -1, 7) }
        return GalleryRankingState.Done(GalleryRankingRequest(" gall.dcinside.com/mgallery/board/lists/?id=test", period, dates),
            result.copy(icons = icons, cover = ByteArray(300) { it.toByte() }))
    }

    private fun cases() = RandomGallery.PERIODS.flatMap { (dates, period) ->
        listOf(done(period, dates, 1), done(period, dates, 2, skipped = true))
    } + done(RankingPeriod.WEEK, RandomGallery.WEEK, 3).let {
        // 오늘이 낀 이번 주처럼 하루 평균 나눗수가 날 수와 다른 결과도 그대로 돌아온다.
        it.copy(result = it.result.copy(averageDays = 6.25))
    } + done(RankingPeriod.DAY, RandomGallery.DAY, 2).let {
        // 일부 댓글을 받지 못한 결과도 그 표시가 남는다.
        it.copy(result = it.result.copy(commentsMissing = true))
    }

    @Test fun roundTripKeepsEverything() {
        for (original in cases()) {
            val back = assertNotNull(GalleryRankingStore.decode(GalleryRankingStore.encode(original)))
            val name = "${original.result.period} ${original.result.commentsSkipped}"
            assertEquals(original.request, back.request, name)
            // 바이트 칸은 data class 비교가 주소로 하니 따로 본다.
            assertEquals(original.result.copy(icons = emptyMap(), cover = null), back.result.copy(icons = emptyMap(), cover = null), name)
            assertEquals(original.result.icons.keys, back.result.icons.keys, name)
            original.result.icons.forEach { (url, bytes) -> assertContentEquals(bytes, back.result.icons[url], name) }
            assertContentEquals(original.result.cover, back.result.cover, name)
            for (perDay in listOf(false, true)) for (metricOnly in listOf(false, true)) {
                assertEquals(original.result.toText(perDay, metricOnly, extras = RankingExtra.entries),
                    back.result.toText(perDay, metricOnly, extras = RankingExtra.entries), name)
            }
            assertTrue(original.result.byTime.isNotEmpty())
        }
        // 하루짜리는 활동 구간·말버릇까지 들어 있다(이것도 오가는지 위 비교가 본다).
        assertTrue(cases().first().result.byTime.any { it.topComment != null && it.dayBlocks.isNotEmpty() })
    }

    @Test fun imageIsTheSameAfterRoundTrip() {
        val original = done(RankingPeriod.DAY, RandomGallery.DAY, 3).result
        val back = GalleryRankingStore.decode(GalleryRankingStore.encode(done(RankingPeriod.DAY, RandomGallery.DAY, 3)))!!.result
        fun png(r: GalleryRankingResult) = ByteArrayOutputStream().also {
            RankingImage(r, TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr),
                FontFamily(Font("DCCleanerRanking-Medium", rankingFontBytes(), FontWeight.Medium)), emptyMap(),
                sorts = r.availableSorts, extras = RankingExtra.entries - RankingExtra.COVER).writePng(it)
        }.toByteArray()
        assertContentEquals(png(original), png(back))
    }

    @Test fun brokenOrOtherVersionIsIgnored() {
        val text = GalleryRankingStore.encode(done(RankingPeriod.WEEK, RandomGallery.WEEK, 1))
        assertNull(GalleryRankingStore.decode(""))
        assertNull(GalleryRankingStore.decode("{not json"))
        assertNull(GalleryRankingStore.decode(text.substring(0, text.length / 2)))
        assertNull(GalleryRankingStore.decode(text.substringBeforeLast('\n')), "사람 줄이 모자람")
        assertNull(GalleryRankingStore.decode(text + "\n[]"), "사람 줄이 남음")
        assertNull(GalleryRankingStore.decode(text.replaceFirst("{\"v\":1,", "{\"v\":0,")), "옛 꼴")
        assertNull(GalleryRankingStore.decode(text.replaceFirst("\"TIME\"", "\"NEW_SORT\"")), "모르는 순위 기준")
    }

    /** 크기 어림(보고용): 연간 큰 갤처럼 사람이 많은 결과. */
    @Test fun bigResultStaysReadable() {
        val users = List(30_000) { i ->
            RankedUser("닉네임$i", if (i % 3 == 0) "123.45" else "user$i", 500 + i, i % 300, i % 900, i + 1, i + 1,
                iconUrl = if (i % 4 == 0) "https://nstatic.dcinside.com/dc/w/images/fix_nik.gif" else "",
                hasUid = i % 3 != 0, received = i % 1000, plainPosts = i % 290, concepts = i % 9, noReply = i % 40, views = 9_000L * (i % 50),
                dccons = i % 100, answered = i % 5, commentsFromOthers = i % 100)
        }
        val base = done(RankingPeriod.YEAR, RandomGallery.YEAR, 1)
        val big = base.copy(result = base.result.copy(rankings = RankingSort.entries.associateWith { sort ->
            users.filter { (it.score(sort) ?: 0.0) > 0 }
        }))
        val text = GalleryRankingStore.encode(big)
        println("갤창랭킹 저장 크기: 사람 ${users.size}명 → ${text.toByteArray().size / 1024}KB")
        val back = assertNotNull(GalleryRankingStore.decode(text))
        assertEquals(big.result.copy(icons = emptyMap(), cover = null), back.result.copy(icons = emptyMap(), cover = null))
    }
}

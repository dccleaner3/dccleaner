package com.dccleaner.app.recap

import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.text.fixed
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 유형 분포 점검(사용자 2026-12-10 "최적 밸런스"). 한 유형이 [MAX_SHARE]를 넘지 않는지 두 가지로 본다.
 * 1) 디시에 실제로 올라온 리캡 공유 이미지 24장의 숫자(닉·갤 이름 없이, 1월 1일~12월 10일). 리캡을 자랑하는 사람이라 많이 쓰는 쪽에 쏠려 있다.
 * 2) 활동량·갤 수·디시콘·몰아 쓰기를 넓게 잡은 무작위 가짜 계정(가벼운 이용자 쪽). 분포는 표준 출력에 남긴다.
 */
class MyRecapTypeSpreadTest {
    private val from = LocalDate(2026, 1, 1)
    private val to = LocalDate(2026, 12, 10)

    /** 공유 이미지에서 읽은 것: 글·댓글·쓴 날·최장 연속·디시콘 %·많이 간 갤 5곳 개수(가려 못 읽은 칸은 0). */
    private data class Real(val posts: Int, val comments: Int, val days: Int, val streak: Int, val dccon: Int, val top: List<Int>)

    private val real = listOf(
        Real(3065, 41652, 344, 344, 41, listOf(38323, 2173, 1376, 1343, 960)),
        Real(572, 4829, 330, 136, 28, listOf(5381, 15, 3, 1, 1)),
        Real(2310, 17959, 341, 302, 42, listOf(19626, 557, 62, 10, 7)),
        Real(2646, 25520, 344, 344, 27, listOf(24655, 1171, 873, 621, 403)),
        Real(1552, 10313, 311, 235, 56, listOf(11684, 64, 49, 43, 9)),
        Real(346, 2455, 319, 48, 10, listOf(1072, 571, 442, 343, 187)),
        Real(2014, 8636, 344, 344, 5, listOf(7335, 1501, 1077, 351, 166)),
        Real(3463, 8506, 343, 304, 17, listOf(11969, 0, 0, 0, 0)),
        Real(155, 350, 70, 12, 50, listOf(282, 75, 43, 30, 25)),
        Real(276, 10134, 52, 52, 65, listOf(9963, 230, 160, 34, 10)),
        Real(2036, 13478, 242, 115, 17, listOf(13325, 1659, 228, 79, 73)),
        Real(2009, 38870, 344, 344, 26, listOf(38750, 874, 515, 448, 168)),
        Real(676, 18540, 177, 118, 84, listOf(17154, 2054, 4, 4, 0)),
        Real(6021, 20302, 344, 344, 15, listOf(22282, 1408, 1072, 812, 412)),
        Real(905, 15057, 275, 118, 34, listOf(14790, 707, 276, 64, 32)),
        Real(165, 2380, 153, 22, 21, listOf(2477, 47, 5, 5, 5)),
        Real(4307, 34991, 168, 165, 66, listOf(32444, 5603, 960, 184, 90)),
        Real(2391, 7526, 340, 110, 18, listOf(4992, 2204, 1440, 385, 247)),
        Real(1022, 4548, 335, 135, 10, listOf(4580, 851, 52, 22, 18)),
        Real(2719, 25326, 344, 344, 48, listOf(27175, 0, 73, 0, 5)),
        Real(3767, 52168, 341, 142, 7, listOf(39275, 16196, 404, 34, 9)),
        Real(609, 1893, 289, 55, 45, listOf(1384, 307, 265, 213, 166)),
        Real(728, 1629, 288, 36, 15, listOf(1659, 670, 16, 9, 1)),
        Real(2499, 36835, 344, 344, 43, listOf(38665, 473, 52, 33, 33)),
    )

    /** 이미지 숫자로 만든 리캡. 3개 이상 남긴 갤 수는 보이는 5곳으로만 센다(그보다 많을 수 있다). [quick]이면 달력만 아는 빠른 리캡. */
    private fun recapOf(x: Real, quick: Boolean): MyRecap {
        val tops = x.top.filter { it > 0 }.mapIndexed { i, c -> GalleryCount("g$i", c, "g$i") }
        val base = buildCalendarRecap(emptyMap(), from, to).copy(posts = x.posts, comments = x.comments, activeDays = x.days, longestStreak = x.streak)
        val r = if (quick) base else base.copy(detailed = true, dcconPercent = x.dccon, topGalleries = tops, galleryCount = tops.size,
            activeGalleryCount = tops.count { it.count >= ACTIVE_GALLERY_MIN })
        return r.copy(type = recapType(r))
    }

    private fun share(types: List<RecapType>): Map<RecapType, Int> = types.groupingBy { it }.eachCount()
    private fun show(title: String, m: Map<RecapType, Int>, n: Int) = title + "\n" + RecapType.entries.filter { (m[it] ?: 0) > 0 }
        .joinToString("\n") { "  ${it.title} ${m[it]} (${fixed((m[it] ?: 0) * 100.0 / n, 1)}%)" }

    @Test
    fun realSharedRecapsSpreadOut() {
        val detailed = share(real.map { recapOf(it, quick = false).type })
        val quick = share(real.map { recapOf(it, quick = true).type })
        println(show("실제 리캡 이미지 ${real.size}장(자세한 리캡)", detailed, real.size))
        println(show("실제 리캡 이미지 ${real.size}장(빠른 리캡)", quick, real.size))
        for (m in listOf(detailed, quick)) m.forEach { (t, c) -> assertTrue(c <= real.size * MAX_SHARE, "$t ${c}/${real.size}") }
        // 많이 쓰는 사람들이라 눈팅 고수는 없어도, 나머지는 모두 누군가에게 나온다.
        val shown = detailed.keys
        RecapType.entries.filter { it != RecapType.QUIET }.forEach { assertTrue(it in shown, "$it 가 실제 표에서 안 나옴") }
        // 한 해를 하루도 안 빠지고 쓴 사람은 개근러(한 갤에 몰려 있어도).
        real.filter { it.streak >= 343 }.forEach { assertTrue(recapOf(it, false).type == RecapType.REGULAR) }
    }

    private val words = listOf("롤토체스", "공략", "질문", "형님", "이거", "진짜", "주식", "떡상", "만화", "애니", "국밥", "출근", "퇴근",
        "야구", "축구", "게임", "패치", "너프", "버프", "티어", "랭크", "점심", "저녁", "날씨", "고양이", "강아지", "아이폰", "갤럭시")
    private val phrases = listOf("ㄹㅇㅋㅋ", "개추요", "이건 좀", "ㅇㅈ합니다", "뭐임 이거", "형님 감사", "ㅇㅇ", "ㄹㅇ", "굿굿")

    /** 계정 하나. 숫자 범위는 디시 리캡 글·운영 감으로 넓게 잡았다. */
    private fun account(rnd: Random): Pair<List<RecapEntry>, List<RecapEntry>> {
        fun u(a: Double, b: Double) = a + rnd.nextDouble() * (b - a)
        val total = exp(u(ln(3.0), ln(8_000.0))).toInt().coerceAtLeast(1)
        val postShare = u(0.02, 0.7).let { if (rnd.nextDouble() < 0.15) u(0.6, 0.95) else it }
        val galleries = 1 + (rnd.nextDouble().pow(2) * 30).toInt()
        val zipf = u(0.4, 2.5)
        val gWeights = List(galleries) { 1.0 / (it + 1).toDouble().pow(zipf) }
        // 한 해 안에서 주 갤이 바뀌는 사람(달마다 갤 순서를 섞는다).
        val drift = rnd.nextDouble() < 0.3
        val monthOrder = (1..12).associateWith { m -> if (drift && rnd.nextDouble() < 0.25 * (m % 4 == 0).compareTo(false) + 0.1) gWeights.shuffled(rnd) else gWeights }
        // 활동한 날: 몇 날에 몰리는 정도, 주말 쏠림, 긴 휴식.
        val dayCount = exp(u(ln(1.0), ln(340.0))).toInt().coerceIn(1, 344)
        val weekendBias = exp(u(ln(0.2), ln(4.0)))
        val breakStart = if (rnd.nextDouble() < 0.3) from.plus(rnd.nextLong(30, 250), DateTimeUnit.DAY) else null
        val breakLen = rnd.nextLong(20, 160)
        val streaky = rnd.nextDouble() < 0.25
        val days = buildList {
            if (streaky) { val s = from.plus(rnd.nextLong(0, 300), DateTimeUnit.DAY); repeat(minOf(dayCount, 200)) { add(s.plus(it.toLong(), DateTimeUnit.DAY)) } }
            else repeat(dayCount) { add(from.plus(rnd.nextLong(0, 344), DateTimeUnit.DAY)) }
        }.filter { it <= to && (breakStart == null || it < breakStart || it > breakStart.plus(breakLen, DateTimeUnit.DAY)) }.distinct().ifEmpty { listOf(from) }
        val dayWeights = days.map { d -> (if (d.dayOfWeek.isoDayNumber >= 6) weekendBias else 1.0) * (1.0 / (rnd.nextDouble() + 0.02)).pow(u(0.3, 1.2)) }
        fun pick(weights: List<Double>): Int {
            var x = rnd.nextDouble() * weights.sum()
            weights.forEachIndexed { i, w -> x -= w; if (x <= 0) return i }
            return weights.lastIndex
        }
        val dccon = u(0.0, 1.0).pow(2.5)
        val laughRate = u(0.0, 1.0).pow(2) * 8
        val qRate = u(0.0, 1.0).pow(3) * 3
        val cryRate = u(0.0, 1.0).pow(4) * 4
        val phraseRate = u(0.0, 1.0).pow(3) * 0.4
        val repliesMean = u(0.0, 1.0).pow(2) * 20
        val myPhrase = phrases[rnd.nextInt(phrases.size)]
        val posts = mutableListOf<RecapEntry>()
        val comments = mutableListOf<RecapEntry>()
        repeat(total) { i ->
            val date = days[pick(dayWeights)]
            val g = pick(monthOrder.getValue(date.month.number))
            val isPost = rnd.nextDouble() < postShare
            val text = buildString {
                if (!isPost && rnd.nextDouble() < phraseRate) append(myPhrase) else repeat(1 + rnd.nextInt(3)) { append(words[(rnd.nextDouble().pow(2) * words.size).toInt()]).append(' ') }
                repeat((laughRate * rnd.nextDouble() * 2).toInt()) { append('ㅋ') }
                repeat((qRate * rnd.nextDouble() * 2).toInt()) { append('?') }
                repeat((cryRate * rnd.nextDouble() * 2).toInt()) { append('ㅠ') }
            }
            val e = RecapEntry(date, "갤$g", if (!isPost && rnd.nextDouble() < dccon) "" else text, dccon = !isPost && rnd.nextDouble() < dccon,
                kind = GalleryKind.MAJOR, galleryId = "g$g", postNo = i.toLong(),
                replies = if (isPost) (-repliesMean * ln(1 - rnd.nextDouble())).toInt() else 0)
            if (isPost) posts += e else comments += e
        }
        return posts to comments
    }

    @Test
    fun randomAccountsSpreadOut() {
        val n = 600
        val detailed = mutableListOf<RecapType>()
        val quick = mutableListOf<RecapType>()
        repeat(n) { i ->
            val (p, c) = account(Random(20261210 + i))
            detailed += buildMyRecap(p, c, from, to).type
            val perDay = (p + c).groupingBy { it.date }.eachCount().mapValues { (day, _) -> RecapDay(p.count { it.date == day }, c.count { it.date == day }) }
            quick += buildCalendarRecap(perDay, from, to).type
        }
        println(show("가짜 계정 ${n}개(자세한 리캡)", share(detailed), n))
        println(show("가짜 계정 ${n}개(빠른 리캡)", share(quick), n))
        // 빠른 리캡은 갤러리·디시콘을 몰라 가벼운 가짜 계정이 "만능 디시인"에 몰린다(실제 표 빠른 리캡은 위에서 30%로 지킨다).
        share(detailed).forEach { (t, c) -> assertTrue(c <= n * MAX_SHARE, "$t ${c}/$n") }
    }

    private companion object { const val MAX_SHARE = 0.30 }
}

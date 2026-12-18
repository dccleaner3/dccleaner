package com.dccleaner.app.ranking

import kotlinx.datetime.LocalDate
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 무작위 갤러리 한 벌. [comments]는 [posts] 중 댓글 수가 있는 글(대상) 순서대로, 대상마다 100개씩 쪽으로 나뉜다. */
internal class RandomGallery(val dates: ClosedRange<LocalDate>, val posts: List<RankingPost>, val comments: List<List<RankingComment>>) {
    companion object {
        val GENERIC = setOf("기본닉")

        fun make(seed: Int, dates: ClosedRange<LocalDate>): RandomGallery {
            val r = Random(seed)
            val start = dates.start.atStartOfDay()
            val spanSeconds = (dates.endInclusive.toEpochDay() - dates.start.toEpochDay() + 1) * 86_400
            class Person(val nick: String, val uid: String, val ip: String, val type: NickType)
            val people = (0 until 40).map { k ->
                when (k % 4) {
                    0 -> Person("유동$k", "", "10.${k % 6}", NickType.ANON)
                    else -> Person("닉$k", "u$k", "", if (k % 4 == 1) NickType.FIXED else NickType.HALF)
                }
            } + listOf(
                Person("ㅇㅇ", "", "1.2", NickType.ANON), Person("ㅇㅇ12", "", "1.3", NickType.ANON),
                Person("기본닉", "", "1.4", NickType.ANON), Person("빈칸", "", "", NickType.ANON)
            )
            // 많이 쓰는 사람이 몰리게(앞사람일수록 자주).
            fun pick() = people[(people.size * r.nextDouble().let { it * it }).toInt()]
            fun nickOf(p: Person) = if (p.uid.isNotEmpty() && r.nextInt(4) == 0) p.nick + "_b" else p.nick
            fun icon() = if (r.nextInt(3) == 0) "" else "https://dcimg.dcinside.com/ico${r.nextInt(3)}"
            // 초를 0으로 두는 글·댓글을 섞어 '마지막으로 쓴 시각' 동점도 생기게 한다.
            fun timeAt(sec: Long) = start.plusSeconds(sec).let { if (r.nextInt(3) == 0) it.withSecond(0) else it }
            val words = listOf("갤창", "순위", "질문", "후기", "정보", "ㅋㅋ", "근데", "오늘")
            var no = 100_000L
            val count = 220
            val posts = (0 until count).map { i ->
                no -= 1 + r.nextInt(4)
                val p = pick()
                val concept = r.nextInt(25) == 0
                val commentCount = when {
                    r.nextInt(40) == 0 -> 101 + r.nextInt(120)
                    r.nextInt(3) == 0 -> 0
                    else -> 1 + r.nextInt(6)
                }
                RankingPost(no = no, nick = nickOf(p), uid = p.uid, ip = p.ip, nickType = p.type,
                    // 목록처럼 최근 글부터. 끝에 기간 밖 글 하나.
                    time = timeAt(spanSeconds - 1 - (i * spanSeconds / count) - r.nextLong(spanSeconds / count)).let {
                        if (i == count - 1) start.minusMinutes(3) else it
                    },
                    commentCount = commentCount, iconUrl = icon(),
                    title = (0 until 3).joinToString(" ") { words[r.nextInt(words.size)] + r.nextInt(3) },
                    views = r.nextInt(500), concept = concept, recommendConcept = concept && r.nextInt(5) != 0,
                    recommends = if (concept || r.nextInt(3) == 0) r.nextInt(40) else 0)
            }
            val contents = listOf("ㅋㅋ", "ㅇㅇ", "<img class='written_dccon' src='https://dcimg5.dcinside.com/dccon.php?no=1'>", "말")
            val comments = posts.filter { it.commentCount > 0 }.map { post ->
                (0 until post.commentCount - r.nextInt(2)).map {
                    val mine = r.nextInt(6) == 0
                    val p = pick()
                    val base = post.time.toLocalTime().toSecondOfDay() + (post.time.toLocalDate().toEpochDay() - dates.start.toEpochDay()) * 86_400
                    RankingComment(
                        nick = if (mine) post.nick else nickOf(p), uid = if (mine) post.uid else p.uid,
                        ip = if (mine) post.ip else p.ip, nickType = if (mine) post.nickType else p.type,
                        // 기간 끝을 넘겨 달린 댓글도 섞인다.
                        time = timeAt(base + r.nextLong(40_000)),
                        content = contents[r.nextInt(contents.size)].let { if (it == "말") "말${r.nextInt(3)}" else it },
                        iconUrl = icon(), reply = mine && r.nextBoolean() || r.nextInt(8) == 0, postNo = post.no)
                }
            }
            return RandomGallery(dates, posts, comments)
        }

        fun fingerprint(result: GalleryRankingResult): String {
            // 지난 기간이라 하루 평균 나눗수는 날 수 그대로다. 그 칸이 생기기 전에 만든 기준값과 비교하려고 글자에서 뺀다.
            assertEquals(result.dates.days.toDouble(), result.averageDays)
            // 받지 못한 댓글 표시(12-17)도 기준값보다 늦게 생긴 칸이다. 집계에서는 늘 false라 글자에서 뺀다.
            assertEquals(false, result.commentsMissing)
            return sha256Hex(result.toString().replace(", averageDays=${result.averageDays})", ")")
                .replace(", commentsMissing=false", "").encodeToByteArray()).take(16)
        }

        val DAY = LocalDate(2026, 10, 17).let { it..it }
        val WEEK = LocalDate(2026, 10, 12)..LocalDate(2026, 10, 18)
        val MONTH = LocalDate(2026, 10, 1)..LocalDate(2026, 10, 31)
        val YEAR = LocalDate(2025, 1, 1)..LocalDate(2025, 12, 31)
        val PERIODS = listOf(DAY to RankingPeriod.DAY, WEEK to RankingPeriod.WEEK, MONTH to RankingPeriod.MONTH, YEAR to RankingPeriod.YEAR)
        val SEEDS = 1..6
    }
}

/**
 * 앱(JVM)과 아이폰 사파리(Wasm)에서 모두 돈다: 같은 무작위 갤러리면 두 플랫폼의 집계 지문이 같다.
 * 집계를 한 벌로 합치고(댓글 건너뛰기용 글 집계를 따로 두지 않음) 글·댓글을 섞여 받게 바꾼 뒤에도 결과가 고치기 전과 똑같은지 본다.
 * [GOLDEN]은 고치기 전 코드(main e69c1ce0)로 같은 무작위 갤러리를 만든 결과의 지문이다:
 * 전체 = 글 전부 → 댓글 원래 순서로 더한 집계, 건너뛰기 = 글만 더한 집계(Accumulator(galleryWide = false)) + 원래 집계의 인기글·키워드.
 * 2026-12-10 e69c1ce0을 따로 꺼낸 워크트리에서 이 파일의 [RandomGallery]로 다시 계산해 24벌 모두 같음을 확인했다.
 */
class RankingSameResultTest {
    private val gallery = RankingGallery("test", GalleryKind.MINOR, "테스트 마이너 갤러리")

    private val GOLDEN = mapOf(
        "DAY 1" to ("335aaea066405aa0" to "5aabe04f490b247c"), "DAY 2" to ("e70837c329ff8043" to "28ec744d86ca1fb2"),
        "DAY 3" to ("93929b4af90dcba5" to "5c5f8b6f7e9cf55d"), "DAY 4" to ("ea2e09e452798fd5" to "24fece1bb5bf6339"),
        "DAY 5" to ("d87da1baf862bcf9" to "437f991ca454db31"), "DAY 6" to ("e93fe7516a54bb22" to "74ac26162d060b5f"),
        "WEEK 1" to ("7d473802c16c0246" to "70721a758a764f33"), "WEEK 2" to ("943c041bc1b1feda" to "84a4ea97e35a569d"),
        "WEEK 3" to ("a33df6a731a003e5" to "22d56d088a4e1bb7"), "WEEK 4" to ("2303fec4665b8ad1" to "4b45fc068908f3d3"),
        "WEEK 5" to ("8c82e314cdbb7acb" to "2fa94882966bb533"), "WEEK 6" to ("5985f46213a681f5" to "70ae0d0d40a36931"),
        "MONTH 1" to ("80a6b663d7605719" to "255a60e8b832f8fb"), "MONTH 2" to ("5854064ed7a4054a" to "38d44b30c233dc5e"),
        "MONTH 3" to ("7b6cdda5dc05d1f1" to "aff75ca322c9e118"), "MONTH 4" to ("82595bcc57b26669" to "4f21aa4a6e8c3da3"),
        "MONTH 5" to ("9db026f33fd6e5af" to "79a659475df22bec"), "MONTH 6" to ("360cbf2d6cd83f46" to "38a9847929039f4f"),
        "YEAR 1" to ("5eb33d283cc2f97f" to "3a993d2f4dcd009e"), "YEAR 2" to ("4773ad765eb6523d" to "af73be441e918242"),
        "YEAR 3" to ("1660807a4cb5b9e8" to "e0e54ef817291251"), "YEAR 4" to ("c411fc212cf5023d" to "ee402da8376d7cf6"),
        "YEAR 5" to ("5f064d789fa24ef2" to "7626a7c772197b49"), "YEAR 6" to ("858579c5a5f4fd44" to "154d9d639e64a027"),
    )

    private fun cases() = RandomGallery.PERIODS.flatMap { (dates, period) ->
        RandomGallery.SEEDS.map { seed -> Triple("${period.name} $seed", period, RandomGallery.make(seed, dates)) }
    }

    /**
     * 수집처럼 넣는다: 글은 목록 순서대로, 댓글은 그 글을 넣은 뒤 아무 때나 뒤섞여 온다(순서 키는 글 순번·쪽·쪽 안 위치).
     * [keep]이 false인 댓글은 넣지 않는다(건너뛰기 전에 일부만 받은 경우).
     */
    private fun stream(g: RandomGallery, random: Random, keep: (Int) -> Boolean = { true }): GalleryRankingAggregator.Accumulator {
        val acc = GalleryRankingAggregator.Accumulator(g.dates, RandomGallery.GENERIC)
        val waiting = ArrayList<Pair<RankingComment, Long>>()
        var target = 0
        var n = 0
        fun drainSome(all: Boolean) {
            while (waiting.isNotEmpty() && (all || random.nextInt(3) != 0)) {
                val (c, order) = waiting.removeAt(random.nextInt(waiting.size))
                acc.addComment(c, order)
            }
        }
        for (post in g.posts) {
            acc.addPost(post)
            if (post.commentCount > 0) {
                g.comments[target].forEachIndexed { i, c ->
                    if (keep(n++)) waiting += c to GalleryRankingCrawler.commentOrder(target, i / 100 + 1, i % 100)
                }
                target++
            }
            drainSome(all = false)
        }
        drainSome(all = true)
        return acc
    }

    @Test fun fullResultIsTheSameAsBeforeInAnyArrivalOrder() {
        for ((name, period, g) in cases()) {
            val (golden, _) = GOLDEN.getValue(name)
            val inOrder = GalleryRankingAggregator.aggregate(gallery, period, g.dates, g.posts, g.comments.flatten(), Int.MAX_VALUE, RandomGallery.GENERIC)
            assertEquals(golden, RandomGallery.fingerprint(inOrder), "$name 순서대로")
            repeat(3) { round ->
                val streamed = stream(g, Random(round)).result(gallery, period, Int.MAX_VALUE)
                assertEquals(inOrder, streamed, "$name 섞어 받기 $round")
            }
        }
    }

    @Test fun skippedResultIsTheSameAsBeforeWhateverCommentsArrivedFirst() {
        for ((name, period, g) in cases()) {
            val (_, golden) = GOLDEN.getValue(name)
            // 댓글을 하나도 못 받았을 때, 일부만, 다 받은 뒤 건너뛰었을 때(다 받으면 화면엔 버튼이 없지만 집계는 같아야 한다).
            for ((label, share) in listOf("없음" to 0, "일부" to 40, "전부" to 100)) {
                val random = Random(name.hashCode() + share)
                val acc = stream(g, random) { random.nextInt(100) < share }
                assertEquals(golden, RandomGallery.fingerprint(acc.result(gallery, period, Int.MAX_VALUE, skipComments = true)), "$name 건너뛰기($label)")
            }
        }
    }

    /**
     * 무작위 갤러리가 비교할 거리를 고루 만드는지(닉 바꾼 사람·여러 쪽 댓글·기간 밖 댓글·건너뛰면 빠지는 사람,
     * 기간마다 해제된 개념글로 볼 글, 받은 댓글에 답한 비율이 나오는 사람(남이 단 댓글 10개 이상)).
     */
    @Test fun randomGalleriesCoverTheTrickyCases() {
        val all = cases().map { it.third }
        for ((name, period, g) in cases()) {
            // 해제된 개념글 기준: 추천 개념글 추천 수의 아래 1/10을 버린 값과 가운데 값의 절반 중 큰 것(최소 1). 집계와 같은 식.
            val conceptRecommends = g.posts.filter { it.recommendConcept && it.time.toLocalDate() in g.dates }.map { it.recommends }.sorted()
            val floor = maxOf(conceptRecommends[conceptRecommends.size / 10], conceptRecommends[conceptRecommends.size / 2] / 2, 1)
            assertTrue(g.posts.any { !it.concept && it.uid.isNotEmpty() && it.recommends >= floor }, "$name 해제된 개념글 없음")
            val full = GalleryRankingAggregator.aggregate(gallery, period, g.dates, g.posts, g.comments.flatten(), Int.MAX_VALUE, RandomGallery.GENERIC)
            assertTrue(full.byTime.any { it.commentsFromOthers >= MIN_COMMENTS_FOR_ANSWER_RATIO && it.answerPercent != null }, "$name 답한 비율 없음")
        }
        assertTrue(all.any { g -> g.posts.any { it.nick.endsWith("_b") } })
        assertTrue(all.any { g -> g.comments.any { it.size > 100 } })
        assertTrue(all.any { g -> g.comments.flatten().any { !it.time.toLocalDate().isBefore(g.dates.endInclusive.plusDays(1)) } })
        val (_, period, g) = cases().first()
        val full = GalleryRankingAggregator.aggregate(gallery, period, g.dates, g.posts, g.comments.flatten(), Int.MAX_VALUE, RandomGallery.GENERIC)
        val skipped = stream(g, Random(0)).result(gallery, period, Int.MAX_VALUE, skipComments = true)
        assertTrue(skipped.byTime.size < full.byTime.size)
        assertTrue(full.byTime.any { it.topComment != null })
    }
}

/** SHA-256(지문용, 자바 MessageDigest와 같은 값). 공용 시험이라 직접 센다. */
internal fun sha256Hex(data: ByteArray): String {
    val k = intArrayOf(
        0x428a2f98, 0x71374491, -0x4a3f0431, -0x164a245b, 0x3956c25b, 0x59f111f1, -0x6dc07d5c, -0x54e3a12b,
        -0x27f85568, 0x12835b01, 0x243185be, 0x550c7dc3, 0x72be5d74, -0x7f214e02, -0x6423f959, -0x3e640e8c,
        -0x1b64963f, -0x1041b87a, 0x0fc19dc6, 0x240ca1cc, 0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da,
        -0x67c1aeae, -0x57ce3993, -0x4ffcd838, -0x40a68039, -0x391ff40d, -0x2a586eb9, 0x06ca6351, 0x14292967,
        0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, -0x7e3d36d2, -0x6d8dd37b,
        -0x5d40175f, -0x57e599b5, -0x3db47490, -0x3893ae5d, -0x2e6d17e7, -0x2966f9dc, -0xbf1ca7b, 0x106aa070,
        0x19a4c116, 0x1e376c08, 0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3,
        0x748f82ee, 0x78a5636f, -0x7b3787ec, -0x7338fdf8, -0x6f410006, -0x5baf9315, -0x41065c09, -0x398e870e)
    val h = intArrayOf(0x6a09e667, -0x4498517b, 0x3c6ef372, -0x5ab00ac6, 0x510e527f, -0x64fa9774, 0x1f83d9ab, 0x5be0cd19)
    val bitLen = data.size.toLong() * 8
    val padded = ByteArray(((data.size + 9 + 63) / 64) * 64)
    data.copyInto(padded)
    padded[data.size] = 0x80.toByte()
    for (i in 0 until 8) padded[padded.size - 1 - i] = (bitLen ushr (8 * i)).toByte()
    val w = IntArray(64)
    for (chunk in padded.indices step 64) {
        for (i in 0 until 16) w[i] = (padded[chunk + i * 4].toInt() and 0xff shl 24) or (padded[chunk + i * 4 + 1].toInt() and 0xff shl 16) or
            (padded[chunk + i * 4 + 2].toInt() and 0xff shl 8) or (padded[chunk + i * 4 + 3].toInt() and 0xff)
        for (i in 16 until 64) {
            val s0 = w[i - 15].rotateRight(7) xor w[i - 15].rotateRight(18) xor (w[i - 15] ushr 3)
            val s1 = w[i - 2].rotateRight(17) xor w[i - 2].rotateRight(19) xor (w[i - 2] ushr 10)
            w[i] = w[i - 16] + s0 + w[i - 7] + s1
        }
        var (a, b, c, d) = h.copyOfRange(0, 4)
        var (e, f, g, hh) = h.copyOfRange(4, 8)
        for (i in 0 until 64) {
            val t1 = hh + (e.rotateRight(6) xor e.rotateRight(11) xor e.rotateRight(25)) + ((e and f) xor (e.inv() and g)) + k[i] + w[i]
            val t2 = (a.rotateRight(2) xor a.rotateRight(13) xor a.rotateRight(22)) + ((a and b) xor (a and c) xor (b and c))
            hh = g; g = f; f = e; e = d + t1; d = c; c = b; b = a; a = t1 + t2
        }
        h[0] += a; h[1] += b; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh
    }
    return h.joinToString("") { it.toUInt().toString(16).padStart(8, '0') }
}

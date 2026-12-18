package com.dccleaner.app.ranking

import androidx.collection.MutableIntList
import androidx.collection.MutableLongObjectMap
import androidx.collection.MutableLongSet
import com.dccleaner.app.recap.JvmSync
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.math.roundToLong

/**
 * 하루는 아무 날, 주는 월~일, 달은 1일~말일, 해는 1월 1일~12월 31일. [anchor]가 속한 단위로 범위를 만들고 오늘 뒤는 자른다.
 * 오늘이 낀 이번 주·이번 달·올해는 지금까지만 센다.
 * [label]은 기간 고르기 칩·진행 줄·파일 이름에 쓰고(디시에서 부르는 말), [unit]은 '이전 ○'·'다음 ○' 화살표 이름에 쓴다.
 */
enum class RankingPeriod(val label: String, val unit: String) {
    DAY("일간", "날"), WEEK("주간", "주"), MONTH("월간", "달"), YEAR("연간", "해");

    fun range(anchor: LocalDate, today: LocalDate = kstToday()): ClosedRange<LocalDate> {
        val (start, end) = when (this) {
            DAY -> anchor to anchor
            WEEK -> anchor.mondayOfWeek().let { it to it.plusDays(6) }
            MONTH -> anchor.withDayOfMonth(1).let { it to it.plusMonths(1).minusDays(1) }
            YEAR -> anchor.withDayOfYear1().let { it to it.plusYears(1).minusDays(1) }
        }
        return start..end.coerceAtMost(today)
    }

    /** 기본값: 어제·지난주·지난달. 해는 12월이면 올해, 그 밖엔 지난해(연간 갤창은 12월~1월 초에 올린다). */
    fun defaultAnchor(today: LocalDate = kstToday()): LocalDate = when (this) {
        DAY -> today.minusDays(1)
        WEEK -> today.minusWeeks(1)
        MONTH -> today.minusMonths(1)
        YEAR -> if (today.monthValue == 12) today else today.minusYears(1)
    }

    /** ◀ ▶로 한 단위씩 옮긴다. */
    fun shift(anchor: LocalDate, by: Long): LocalDate = when (this) {
        DAY -> anchor.plusDays(by)
        WEEK -> anchor.plusWeeks(by)
        MONTH -> anchor.plusMonths(by)
        YEAR -> anchor.plusYears(by)
    }
}

/** 범위에 든 날 수(양끝 포함). */
val ClosedRange<LocalDate>.days: Int get() = (endInclusive.toEpochDay() - start.toEpochDay() + 1).toInt()

/**
 * 하루 평균을 낼 때 나눌 날 수. 오늘이 낀 기간(이번 주·달·해)은 오늘을 [now]까지 지난 시간만큼만 센다(사용자 2026-12-15).
 * 하루짜리는 평균을 내지 않아 그대로 1.
 */
internal fun averageDays(dates: ClosedRange<LocalDate>, now: LocalDateTime): Double {
    val days = dates.days.toDouble()
    if (dates.isSingleDay || dates.endInclusive != now.date) return days
    // 자정 직후에도 0으로 나누지 않게 1분은 센다.
    val todayMinutes = (now.hour * 60 + now.minute).coerceAtLeast(1)
    return days - 1 + todayMinutes / (24 * 60.0)
}

/** 하루짜리만 그날의 타임라인·평균 댓글·말버릇을 보여 준다(autoM과 같다). */
val ClosedRange<LocalDate>.isSingleDay: Boolean get() = start == endInclusive

/** 글 1개당 받은 댓글·평균 조회수·글댓비는 글이 이만큼은 있어야 순위에 넣는다(글 1개로 1위가 되지 않게). */
internal const val MIN_POSTS_FOR_AVERAGE = 3
/** 받은 댓글에 답한 비율은 내 글에 남이 단 댓글이 이만큼은 있어야 순위에 넣는다. */
internal const val MIN_COMMENTS_FOR_ANSWER_RATIO = 10

/**
 * 순위 기준. 이름은 줄임말 없이, "~순" 없이 값 이름 그대로 쓰고(이미지·텍스트·화면 모두 같은 이름), 비슷한 것끼리 [group]으로 묶어 나란히 둔다.
 * 고른 기준은 이 순서대로 이미지·텍스트에 이어 붙는다.
 * [needsComments]면 댓글을 모아야 셀 수 있어, 댓글을 건너뛴 결과에는 없다(시간순은 댓글 없이는 활동이 반쪽이라 뺀다).
 * [award]는 '부문별 1위' 카드의 이름이다. 시간·글·댓글은 본 순위라 카드에 넣지 않는다.
 */
enum class RankingSort(val label: String, val group: String, val needsComments: Boolean, val award: String? = null) {
    TIME("활동시간", "많이 쓰는 기준", true), POST("글", "많이 쓰는 기준", false), COMMENT("댓글", "많이 쓰는 기준", true),
    // 디시에서 널리 쓰는 말(무플·글댓비)은 그대로 쓰고, 묶음 안에서 짝이 보이게 한다: '총/글 1개당 받은 댓글', '글자/디시콘 댓글'.
    // 아래 세 묶음은 이름이 짧은 것부터 둔다(목록이 들쭉날쭉하지 않게). 첫 묶음은 활동시간이 본 순위라 그대로.
    CONCEPT("개념글", "글 반응", false, "념글왕"), NO_REPLY("무플 글", "글 반응", false, "무플왕"),
    AVG_VIEWS("평균 조회수", "글 반응", false, "조회수왕"),
    RECEIVED("총 받은 댓글", "받은 댓글", false, "댓글자석"), AVG_REPLIES("글 1개당 받은 댓글", "받은 댓글", false, "효율왕"),
    ANSWER_RATIO("받은 댓글에 답한 비율", "받은 댓글", true, "소통왕"),
    RATIO("글댓비", "쓴 댓글", true, "댓글전문가"), REAL("글자 댓글", "쓴 댓글", true, "글자댓글왕"),
    DCCON("디시콘 댓글", "쓴 댓글", true, "디시콘왕");

    /** 이미지·텍스트의 순위 구역 제목. 고르는 화면에서는 [label]만 쓴다. */
    val title: String get() = "$label 순위"

    companion object {
        /** 순위마다 함께 적는 기본 값. */
        val MAIN = listOf(TIME, POST, COMMENT)
    }
}

/** 순위 말고 결과에 함께 넣는 갤 전체 묶음. */
/** [COVER]는 이미지 머리에만 들어간다(텍스트에는 없음). */
enum class RankingExtra(val label: String) { COVER("갤 대문"), SUMMARY("갤 요약"), AWARDS("부문별 1위"), POPULAR("인기글"), KEYWORDS("키워드") }

enum class NickType { ANON, HALF, FIXED }

data class RankingPost(
    val no: Long,
    val nick: String,
    val uid: String,
    val ip: String,
    val nickType: NickType,
    val time: LocalDateTime,
    val commentCount: Int,
    /** 닉 옆 디시 아이콘(고닉·반고닉·베스트콘) 주소. */
    val iconUrl: String = "",
    val title: String = "",
    val views: Int = 0,
    /** 목록의 글 종류(data-type)에 recom이 있으면 개념글. */
    val concept: Boolean = false,
    /** 추천으로 간 개념글(실베는 아님). 해제된 개념글을 가릴 추천 수 기준에만 쓴다. */
    val recommendConcept: Boolean = false,
    /** 목록의 추천 수. */
    val recommends: Int = 0
)

data class RankingComment(
    val nick: String,
    val uid: String,
    val ip: String,
    val nickType: NickType,
    val time: LocalDateTime,
    val content: String,
    val iconUrl: String = "",
    /** 다른 댓글에 단 답글(댓글 JSON의 depth가 1 이상). */
    val reply: Boolean = false,
    /** 이 댓글이 달린 글 번호. 내 글 댓글에 답했는지 셀 때 쓴다. */
    val postNo: Long = 0
)

/** 갤 전체 인기글 한 줄. 글쓴이는 순위와 같은 '닉(아이디)' 꼴이다. */
data class PopularPost(val no: Long, val title: String, val writer: String, val views: Int, val comments: Int, val concept: Boolean, val recommends: Int = 0)

/** 인기글: 조회수 순위와 댓글 순위의 평균이 앞선 글. 개념글을 넣은 판과 뺀 판을 따로 둔다. */
data class PopularPosts(
    val all: List<PopularPost> = emptyList(),
    val noConcept: List<PopularPost> = emptyList()
) {
    val isEmpty get() = all.isEmpty()
}

/** 갤 요약 카드의 숫자. 글·댓글 총수는 결과 머리에 이미 있다. */
data class GallerySummary(
    val participants: Int = 0,
    val posters: Int = 0,
    val commenters: Int = 0,
    /** 글+댓글을 가장 많이 한 10명이 전체 글+댓글에서 차지한 비율(0~100, 소수 한 자리). */
    val top10Share: Double = 0.0,
    val concepts: Int = 0,
    /**
     * 기간 첫 글과 마지막 글 번호 사이에서 빈 번호 수(사용자 2026-11-14). 글쓴이·관리자·디시 도배 필터가 지운 글이 다 섞여 있고,
     * 첫 글 앞·마지막 글 뒤에서 지워진 글은 못 센다.
     */
    val deletedPosts: Int = 0,
    /** [deletedPosts] ÷ 그 사이에 쓰였던 글 전체(0~100). */
    val deletedShare: Double = 0.0
)

data class RankedUser(
    val nick: String,
    /** 고닉·반고닉은 아이디, 유동은 IP 앞자리. */
    val idLabel: String,
    /** 기간 전체 활동시간(분). 기간이면 화면에서 하루 평균으로 나눈다. */
    val activityMinutes: Int,
    val posts: Int,
    val comments: Int,
    val postRank: Int,
    val commentRank: Int,
    /** 하루짜리만: 0~1440분 위의 활동 구간 [시작, 끝). */
    val dayBlocks: List<IntRange> = emptyList(),
    /** 하루짜리만: 내 글에 달린 평균 댓글 수. */
    val avgCommentsPerPost: Int? = null,
    /** 하루짜리만: 같은 말을 절반 이상 반복했으면 그 말과 비율(%). */
    val topComment: Pair<String, Int>? = null,
    /** 하루짜리만: 디시콘 댓글 비율이 절반 이상이면 그 비율(%). */
    val dcconPercent: Int? = null,
    val iconUrl: String = "",
    /** [idLabel]이 아이디(고닉·반고닉)면 true. 유동 IP에는 방명록을 보낼 수 없다. */
    val hasUid: Boolean = false,
    /**
     * 개념글(해제된 것으로 보이는 글 포함)을 뺀 내 글에 남이 단 댓글 합. 개념글은 개념글 탭에 걸려 댓글이 몰리므로 뺀다.
     * 댓글을 모았으면 글쓴이 본인 댓글을 빼고 세고, 건너뛰었으면 목록의 댓글 수(본인 댓글 포함)다.
     */
    val received: Int = 0,
    /** 개념글이 아닌 글 수(해제된 것으로 보이는 글도 뺌). 글 1개당 받은 댓글을 나누는 수. */
    val plainPosts: Int = 0,
    /** 개념글 간 글 수. */
    val concepts: Int = 0,
    /** 댓글이 하나도 없는 글 수. */
    val noReply: Int = 0,
    /** 개념글(해제된 것으로 보이는 글 포함)을 뺀 내 글 조회수 합. 개념글은 개념글 탭에 걸려 조회수가 몰리므로 뺀다. */
    val views: Long = 0,
    /** 디시콘 댓글 수. */
    val dccons: Int = 0,
    /** 내 글에서 내가 단 답글 수. */
    val answered: Int = 0,
    /** 내 글에 남이 단 댓글 수(답글 포함, 기본 닉 유동 포함). */
    val commentsFromOthers: Int = 0
) {
    val displayName: String get() = if (idLabel.isBlank()) nick else "$nick($idLabel)"

    /** 디시콘을 뺀 댓글. */
    val realComments: Int get() = comments - dccons

    /** 개념글이 아닌 글 하나에 달린 평균 댓글. 그런 글이 [MIN_POSTS_FOR_AVERAGE]개 미만이면 없다. */
    val avgReplies: Double? get() = if (plainPosts >= MIN_POSTS_FOR_AVERAGE) received.toDouble() / plainPosts else null

    /** 개념글이 아닌 글 하나의 평균 조회수. 그런 글이 [MIN_POSTS_FOR_AVERAGE]개 미만이면 없다. */
    val avgViews: Double? get() = if (plainPosts >= MIN_POSTS_FOR_AVERAGE) views.toDouble() / plainPosts else null

    /** 글 하나에 쓴 댓글 수(글댓비 1 : N의 N). 글이 [MIN_POSTS_FOR_AVERAGE]개 미만이면 없다. */
    val commentsPerPost: Double? get() = if (posts >= MIN_POSTS_FOR_AVERAGE) comments.toDouble() / posts else null

    /**
     * 받은 댓글에 답한 비율(%): 내 글에서 내가 단 답글 ÷ 내 글에 남이 단 댓글. 어느 댓글에 단 답글인지는 몰라
     * 한 댓글에 두 번 답하면 두 번 센다(100%에서 자른다). 남이 단 댓글이 [MIN_COMMENTS_FOR_ANSWER_RATIO]개 미만이면 없다.
     */
    val answerPercent: Int? get() =
        if (commentsFromOthers >= MIN_COMMENTS_FOR_ANSWER_RATIO) (answered * 100 / commentsFromOthers).coerceAtMost(100) else null

    /** [sort]로 줄 세울 값. 0 이하이거나 null이면 그 순위에 넣지 않는다. */
    fun score(sort: RankingSort): Double? = when (sort) {
        RankingSort.TIME -> activityMinutes.toDouble()
        RankingSort.POST -> posts.toDouble()
        RankingSort.COMMENT -> comments.toDouble()
        RankingSort.RECEIVED -> received.toDouble()
        RankingSort.CONCEPT -> concepts.toDouble()
        RankingSort.DCCON -> dccons.toDouble()
        RankingSort.NO_REPLY -> noReply.toDouble()
        RankingSort.REAL -> realComments.toDouble()
        RankingSort.AVG_REPLIES -> avgReplies
        RankingSort.AVG_VIEWS -> avgViews
        RankingSort.RATIO -> commentsPerPost
        RankingSort.ANSWER_RATIO -> answerPercent?.toDouble()
    }

    /** 화면에 보이는 대로 반올림한 [score]. 보이는 값이 같으면 같은 순위다. */
    fun shownScore(sort: RankingSort): Double? = score(sort)?.let { v ->
        when (sort) {
            RankingSort.AVG_VIEWS -> v.roundToLong().toDouble()
            // 10 미만은 소수 한 자리, 10 이상은 반올림([decimal]과 같게).
            RankingSort.AVG_REPLIES, RankingSort.RATIO -> if (v >= 10) v.roundToLong().toDouble() else (v * 10).roundToLong() / 10.0
            else -> v
        }
    }

    /** 보이는 값이 같을 때 앞세우는 개수: 평균·비율은 그 바탕이 된 개수가 많은 사람이 앞선다. */
    fun tieCount(sort: RankingSort): Double = when (sort) {
        RankingSort.AVG_REPLIES -> received.toDouble()
        RankingSort.AVG_VIEWS -> views.toDouble()
        RankingSort.RATIO -> comments.toDouble()
        RankingSort.ANSWER_RATIO -> answered.toDouble()
        else -> 0.0
    }
}

data class GalleryRankingResult(
    val gallery: RankingGallery,
    val period: RankingPeriod,
    val dates: ClosedRange<LocalDate>,
    /** 기준마다 줄 세운 사람들. 시간순은 활동한 모든 사람이 들어 있다. */
    val rankings: Map<RankingSort, List<RankedUser>>,
    /** 머리에 보이는 글·댓글 수. 갤 체급을 보여 주려 기본 닉 유동까지 갤 전체로 센다(순위·갤 요약은 빼고 센다, 사용자 2026-11-14). */
    val postCount: Int,
    val commentCount: Int,
    /** 아이콘 주소 → 내려받은 이미지 바이트. 이미지로 그릴 때만 쓴다. */
    val icons: Map<String, ByteArray> = emptyMap(),
    /** 갤 대문 이미지 바이트. 못 받았거나 없으면 null. 이미지로 그릴 때만 쓴다. */
    val cover: ByteArray? = null,
    /** 댓글 모으기를 건너뛰어 글로만 만든 결과. 댓글이 있어야 세는 기준·타임라인은 결과에 보이지 않는다. */
    val commentsSkipped: Boolean = false,
    /** 댓글을 모았지만 끝내 받지 못하고 뺀 쪽이 있다(디시가 오래 막음 등). 댓글 수가 실제보다 적을 수 있다. */
    val commentsMissing: Boolean = false,
    val summary: GallerySummary = GallerySummary(),
    val popular: PopularPosts = PopularPosts(),
    /** 글 제목에 많이 나온 말(말, 그 말이 나온 글 수). 많은 순. */
    val keywords: List<Pair<String, Int>> = emptyList(),
    /** 하루 평균의 나눗수([averageDays]). 만든 때 정해 두어 나중에 다시 열어도 같은 값이다. */
    val averageDays: Double = dates.days.toDouble()
) {
    val byTime: List<RankedUser> get() = users(RankingSort.TIME)
    val byPost: List<RankedUser> get() = users(RankingSort.POST)
    val byComment: List<RankedUser> get() = users(RankingSort.COMMENT)

    /** 이 결과로 보여 줄 수 있는 순서 기준. 댓글을 건너뛰었으면 글 목록만으로 세는 기준만 있다. */
    val availableSorts: List<RankingSort>
        get() = if (commentsSkipped) RankingSort.entries.filterNot { it.needsComments } else RankingSort.entries

    /** 이 결과에 넣을 거리가 있는 갤 전체 묶음. */
    val availableExtras: List<RankingExtra>
        get() = RankingExtra.entries.filter {
            when (it) {
                RankingExtra.COVER -> cover != null
                // 머리 글·댓글 수는 기본 닉 유동까지 세니, 순위에 든 사람이 있을 때만 요약을 낸다.
                RankingExtra.SUMMARY -> summary.participants > 0
                RankingExtra.AWARDS -> awards().isNotEmpty()
                RankingExtra.POPULAR -> !popular.isEmpty
                RankingExtra.KEYWORDS -> keywords.isNotEmpty()
            }
        }

    /** 각 정렬을 [n]위까지만 남긴다. */
    fun top(n: Int): GalleryRankingResult = copy(rankings = rankings.mapValues { it.value.take(n) })

    /** 집계된 모든 고닉·반고닉 아이디. 아이디마다 한 줄이라 한 번씩 들어간다. */
    fun guestbookIds(): List<String> = byTime.asSequence().filter { it.hasUid }.map { it.idLabel }.distinct().toList()

    fun users(sort: RankingSort): List<RankedUser> = rankings[sort].orEmpty()

    /** 부문별 1위. 이 결과에 있는 기준 중 1위가 있는 것만. */
    fun awards(): List<Pair<RankingSort, RankedUser>> =
        availableSorts.filter { it.award != null }.mapNotNull { sort -> users(sort).firstOrNull()?.let { sort to it } }
}

internal object GalleryRankingAggregator {
    /** 이 시간(분) 안에 이어서 쓰면 한 번 앉아서 활동한 것으로 묶는다. */
    private const val GAP_MINUTES = 5
    private const val MINUTES_PER_DAY = 24 * 60
    private const val MIN_MINUTES = 1
    private const val REPEAT_THRESHOLD = 50
    private const val MIN_COMMENTS_FOR_HABITS = 10

    fun aggregate(
        gallery: RankingGallery,
        period: RankingPeriod,
        dates: ClosedRange<LocalDate>,
        posts: List<RankingPost>,
        comments: List<RankingComment>,
        topN: Int,
        genericNicks: Set<String>
    ): GalleryRankingResult = Accumulator(dates, genericNicks).apply {
        posts.forEach(::addPost)
        comments.forEachIndexed { i, comment -> addComment(comment, i.toLong()) }
    }.result(gallery, period, topN)

    /**
     * 글·댓글을 받는 대로 사람별 집계에 더하고 원본은 버린다. 한 달짜리 대형 갤러리(글 수십만·댓글 수백만)도
     * 사람마다 활동 시각(분)만 숫자로 남아 메모리에 담긴다. 댓글을 여러 스레드가 동시에 더하므로 잠근다.
     * 댓글은 도착 순서가 실행마다 다르고 글 사이사이에도 섞여 온다. 그래서 원래 순서를 함께 받아, 순서에 따라 달라지는 것
     * (동점 순위·첫 아이콘·말버릇)을 모두 '글 전부 → 댓글 원래 순서'로 더한 것과 똑같이 정한다. 글은 받은 순서대로 더하고,
     * 댓글은 그 글을 더한 뒤에 온다. 글만으로 센 값도 사람마다 따로 들고 있어, 댓글을 건너뛰면 그것으로 결과를 만든다([result]).
     */
    class Accumulator(
        private val dates: ClosedRange<LocalDate>,
        genericNicks: Set<String>,
        /** 수집을 시작한 때. 하루 평균의 오늘 몫은 이 시각까지로 센다(수집이 자정을 넘겨도 요청한 기간 그대로). */
        private val startedAt: LocalDateTime = kstNow()
    ) {
        private val start = dates.start.atStartOfDay()
        private val end = dates.endInclusive.plusDays(1).atStartOfDay()
        private val generic = genericNicks + "ㅇㅇ"
        // 댓글 내용은 하루짜리 말버릇에만 쓴다. 주·달·해는 남기지 않는다.
        private val keepContent = dates.isSingleDay
        private val stats = HashMap<String, Stat>()
        private var postCount = 0
        private var commentCount = 0
        private var conceptCount = 0
        // 삭제된 글: 기간 안 글 번호의 처음·끝과 받은 글 수(기본 닉 유동 글까지 모두).
        private var firstNo = Long.MAX_VALUE
        private var lastNo = Long.MIN_VALUE
        private var periodPosts = 0
        private var periodComments = 0
        // 글의 순서는 음수에서 시작해 어떤 댓글 순서(0 이상)보다도 앞선다. 그래서 순서가 음수면 글에서 온 것이다.
        private var nextPostOrder = Long.MIN_VALUE
        // 인기글과 키워드는 갤 전체를 본다. 기본 닉(ㅇㅇ) 유동 글도 넣는다.
        private val popular = PopularPool()
        private val keywordCounts = HashMap<String, Int>()
        /** 댓글이 달린 글 번호 → 글쓴이 집계. */
        private val postAuthors = MutableLongObjectMap<Stat>()
        /** 댓글이 달린 개념글 번호. 받은 댓글에서 뺀다. */
        private val conceptPosts = MutableLongSet()
        /** 기간 안 추천 개념글(실베 빼고, 기본 닉 유동 글까지)의 추천 수. 해제된 개념글을 가릴 기준([releasedFloor])을 만든다. */
        private val conceptRecommends = MutableIntList()
        /**
         * 추천이 1개 이상인, 개념글 아닌 셈하는 글. 다 모은 뒤 [releasedFloor] 이상이면 해제된 개념글로 보고 '개념글 빼고' 세는 값에서 뺀다.
         * ponytail: 추천 있는 글은 다 들고 있어 큰 갤 한 달이면 수만 개(글마다 숫자 몇 개). 무거우면 기준 아래로 확실한 글을 버린다.
         */
        private val recommendedPlain = MutableLongObjectMap<PlainPost>()
        /** 댓글을 하나라도 더했으면 받은 댓글을 목록 숫자 대신 남이 단 댓글로 센다. */
        private var sawComments = false
        /** 키워드 표가 너무 커지면 이 수 이하로 나온 말을 지운다. 지워도 크면 올린다(Top 40만 쓰니 드문 말은 정확할 필요가 없다). */
        private var keywordFloor = 1

        /** 해제됐을 수 있는 글 하나. [fromOthers]는 이 글에 남이 단 댓글 수(댓글을 모았을 때). */
        private class PlainPost(val stat: Stat, val recommends: Int, val comments: Int, val views: Int) { var fromOthers = 0 }

        /** 해제된 개념글로 보고 뺀 몫. */
        private class Released { var posts = 0; var received = 0; var views = 0L; var fromOthers = 0 }

        /**
         * 해제된 개념글 기준 추천 수: 기간 안 추천 개념글을 추천 수로 줄 세워 아래 N/10개를 버린 다음 값과 가운데 값의 절반 중 큰 것(최소 1).
         * 개념글이 없으면 null(가리지 않음). 디시는 해제를 목록에 표시하지 않아, 개념글만큼 추천을 받았는데 개념글이 아닌 글을 해제된 것으로 본다.
         * 둘 다 매니저가 추천이 적은 글을 개념글로 올린 몇 개 때문에 기준이 내려가 일반 글이 통째로 빠지지 않게 하려는 것이다
         * (개념글이 적을 때는 가운데 값의 절반이 막는다). 대신 기준 근처 추천으로 해제된 글은 일부 놓친다.
         */
        private fun releasedFloor(): Int? {
            if (conceptRecommends.isEmpty()) return null
            val sorted = IntArray(conceptRecommends.size, conceptRecommends::get).apply { sort() }
            return maxOf(sorted[sorted.size / 10], sorted[sorted.size / 2] / 2, 1)
        }

        /** 한 사람이 쓴 닉 하나의 글·댓글 수와 마지막으로 쓴 시각(초), 그중 글만 센 것. */
        private open class NickUse {
            var count = 0
            var last = Long.MIN_VALUE
            var postCount = 0
            var postLast = Long.MIN_VALUE

            fun add(second: Long, post: Boolean) {
                count++
                if (second > last) last = second
                if (post) {
                    postCount++
                    if (second > postLast) postLast = second
                }
            }
        }

        /**
         * 한 사람. 고닉·반고닉은 아이디가 열쇠라 닉을 바꿔도 한 줄이고, 유동은 닉+IP가 열쇠라 닉이 [firstNick] 하나다.
         * 처음 받은 닉([firstNick])의 사용은 이 객체에 바로 두고, 다른 닉을 쓴 사람만 [otherNicks] 표를 만든다(대부분 닉 하나라 표가 없다).
         */
        private class Stat(val firstNick: String, val idLabel: String, val hasUid: Boolean) : NickUse() {
            var otherNicks: HashMap<String, NickUse>? = null

            fun used(nick: String, time: LocalDateTime, post: Boolean) {
                val use = if (nick == firstNick) this else (otherNicks ?: HashMap<String, NickUse>(2).also { otherNicks = it }).getOrPut(nick, ::NickUse)
                use.add(time.utcSeconds(), post)
            }

            /**
             * 가장 많이 쓴 닉. 같으면 나중에 쓴 닉, 그것도 같으면 가나다순 앞(실행마다 같게). [postsOnly]면 글에 쓴 닉만 글 수로 본다.
             * 처음 받은 닉은 도착 순서로 정해지지만, 고르는 건 수·시각·이름뿐이라 결과는 도착 순서와 상관없다.
             */
            fun shownNick(postsOnly: Boolean): String {
                var best: String? = null
                var bestCount = 0
                var bestLast = Long.MIN_VALUE
                fun offer(nick: String, use: NickUse) {
                    val count = if (postsOnly) use.postCount else use.count
                    val last = if (postsOnly) use.postLast else use.last
                    if (count == 0) return
                    if (best == null || count > bestCount || count == bestCount && (last > bestLast || last == bestLast && nick < best!!)) {
                        best = nick; bestCount = count; bestLast = last
                    }
                }
                offer(firstNick, this)
                otherNicks?.forEach { (nick, use) -> offer(nick, use) }
                return best ?: firstNick
            }

            var posts = 0
            var comments = 0
            var commentsOnPosts = 0
            var plainPosts = 0
            var plainReceived = 0
            var plainViews = 0L
            /** 개념글이 아닌 내 글에 남이 단 댓글(기간과 상관없이, 목록 댓글 수처럼). */
            var plainFromOthers = 0
            var concepts = 0
            var noReply = 0
            var dccons = 0
            var answered = 0
            var commentsFromOthers = 0
            var iconUrl = ""
            /** 이 사람이 처음 나온 순서. 같은 수끼리의 순위는 먼저 나온 사람이 앞선다. */
            var firstOrder = Long.MAX_VALUE
            /** [iconUrl]을 준 글·댓글의 순서. 가장 먼저 나온, 비어 있지 않은 아이콘을 쓴다. */
            var iconOrder = Long.MAX_VALUE
            /**
             * 기간 첫날 0시부터 센 분 × 2 + (댓글이면 1). 날짜마다 목록을 따로 두면 그릇이 숫자보다 커서 한 줄에 모으고,
             * 댓글을 건너뛰면 글에서 온 분(짝수)만 쓴다. 대부분 몇 개뿐이라 작게 시작한다.
             */
            val minutes = MutableIntList(4)
            /** 하루짜리만: (순서, 댓글 내용). 말버릇이 동점이면 먼저 나온 말을 고르므로 순서를 함께 둔다. 하루짜리가 아니면 만들지 않는다. */
            var contents: ArrayList<Pair<Long, String>>? = null

            /** 활동한 분(기간 첫날 0시부터). [postsOnly]면 글만. */
            fun minuteList(postsOnly: Boolean): IntArray {
                val out = MutableIntList(minutes.size)
                minutes.forEach { if (!postsOnly || it and 1 == 0) out.add(it shr 1) }
                return IntArray(out.size, out::get).apply { sort() }
            }

            fun seen(order: Long, icon: String) {
                if (order < firstOrder) firstOrder = order
                if (icon.isNotEmpty() && order < iconOrder) {
                    iconOrder = order
                    iconUrl = icon
                }
            }
        }

        /** 이 댓글을 이 사람이 썼는지. 고닉·반고닉은 아이디로(닉을 바꿔도 같은 사람), 유동은 닉과 IP로 본다. */
        private fun Stat.wrote(comment: RankingComment) =
            if (hasUid) comment.uid == idLabel else comment.uid.isBlank() && comment.nick == firstNick && comment.ip == idLabel

        private val startDay = dates.start.toEpochDay()

        private fun Stat.mark(time: LocalDateTime, comment: Boolean) = minutes.add(
            ((time.toLocalDate().toEpochDay() - startDay).toInt() * MINUTES_PER_DAY + time.hour * 60 + time.minute) * 2 + if (comment) 1 else 0)

        private fun counts(time: LocalDateTime, nick: String, nickType: NickType, uid: String, ip: String) =
            !time.isBefore(start) && time.isBefore(end) && !(nickType == NickType.ANON && (uid.isBlank() && ip.isBlank() || generic.any { g ->
                nick == g || (nick.startsWith(g) && nick.length > g.length && nick.substring(g.length).all(Char::isDigit))
            }))

        /** 고닉·반고닉은 아이디 하나가 한 사람(닉을 바꿔도 한 줄), 유동은 닉+IP. 아이디에는 괄호가 없어 둘이 겹치지 않는다. */
        private fun stat(nick: String, uid: String, ip: String) =
            if (uid.isNotBlank()) stats.getOrPut(uid) { Stat(nick, uid, true) }
            else stats.getOrPut("$nick($ip)") { Stat(nick, ip, false) }

        /** 글은 목록 순서대로 하나씩 더한다(댓글보다 먼저). */
        @JvmSync fun addPost(post: RankingPost) {
            val order = nextPostOrder++
            if (post.time.isBefore(start) || !post.time.isBefore(end)) return
            firstNo = minOf(firstNo, post.no)
            lastNo = maxOf(lastNo, post.no)
            periodPosts++
            if (post.recommendConcept) conceptRecommends.add(post.recommends)
            addGalleryWide(post)
            if (!counts(post.time, post.nick, post.nickType, post.uid, post.ip)) return
            postCount++
            if (post.concept) conceptCount++
            stat(post.nick, post.uid, post.ip).apply {
                // 댓글이 있는 글만 글쓴이를 기억한다(댓글이 없으면 답할 것도 없다).
                if (post.commentCount > 0) {
                    postAuthors[post.no] = this
                    if (post.concept) conceptPosts.add(post.no)
                }
                if (!post.concept && post.recommends > 0) recommendedPlain[post.no] = PlainPost(this, post.recommends, post.commentCount, post.views)
                posts++; commentsOnPosts += post.commentCount; mark(post.time, comment = false); seen(order, post.iconUrl)
                used(post.nick, post.time, post = true)
                if (post.concept) concepts++ else { plainPosts++; plainReceived += post.commentCount; plainViews += post.views }
                if (post.commentCount == 0) noReply++
            }
        }

        /** [order]는 댓글끼리의 원래 순서(0 이상)다. 어떤 순서로 불러도 결과는 순서대로 더한 것과 같다. 댓글이 달린 글은 먼저 더해 둬야 한다. */
        @JvmSync fun addComment(comment: RankingComment, order: Long) {
            if (!comment.time.isBefore(start) && comment.time.isBefore(end)) periodComments++
            val countable = counts(comment.time, comment.nick, comment.nickType, comment.uid, comment.ip)
            val commenter = if (countable) stat(comment.nick, comment.uid, comment.ip) else null
            // 받은 댓글·받은 댓글에 답한 비율: 기간 안에 쓴 글이면 날짜가 지나서 달린 댓글도 센다(밤늦게 쓴 글이 손해 보지 않게,
            // 디시 목록의 댓글 수와 같은 기준). 글쓴이 본인의 답글과 남(기본 닉 유동 포함)의 댓글을 나눠 센다.
            val author = postAuthors[comment.postNo]
            sawComments = true
            // 글쓴이 본인 댓글인지는 시각과 상관없이 가린다(기간 뒤에 단 본인 댓글이 '남의 댓글'로 세지지 않게).
            val byAuthor = author != null && author.wrote(comment)
            if (author != null && !byAuthor && comment.postNo !in conceptPosts) {
                author.plainFromOthers++
                recommendedPlain[comment.postNo]?.let { it.fromOthers++ }
            }
            if (author != null) {
                if (byAuthor) { if (comment.reply) author.answered++ } else author.commentsFromOthers++
            }
            if (commenter == null) return
            commentCount++
            val dccon = "dccon" in comment.content
            commenter.apply {
                comments++; if (keepContent) (contents ?: ArrayList<Pair<Long, String>>().also { contents = it }) += order to comment.content
                mark(comment.time, comment = true); seen(order, comment.iconUrl)
                used(comment.nick, comment.time, post = false)
                if (dccon) dccons++
            }
        }

        private fun addGalleryWide(post: RankingPost) {
            val popular = PopularPost(post.no, post.title, label(post.nick, post.uid, post.ip), post.views, post.commentCount, post.concept, post.recommends)
            this.popular.offer(popular)
            RankingKeywords.words(post.title).forEach { keywordCounts[it] = (keywordCounts[it] ?: 0) + 1 }
            if (keywordCounts.size > KEYWORD_CAP) {
                keywordCounts.entries.removeAll { it.value <= keywordFloor }
                if (keywordCounts.size > KEYWORD_CAP / 2) keywordFloor++
            }
        }

        @JvmSync fun popularPosts(): PopularPosts = popular.top(releasedFloor())

        private fun deletedPosts() = if (periodPosts < 2) 0 else (lastNo - firstNo + 1 - periodPosts).coerceAtLeast(0).toInt()

        /** 같은 수면 가나다순으로 정해 실행마다 같게 한다. */
        @JvmSync fun topKeywords(): List<Pair<String, Int>> =
            keywordCounts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                .take(KEYWORD_LIMIT).map { it.key to it.value }

        private fun label(nick: String, uid: String, ip: String) = uid.ifBlank { ip }.let { if (it.isBlank()) nick else "$nick($it)" }

        /**
         * [skipComments]면 지금까지 더한 댓글은 없는 것으로 보고 글만으로 만든다(글을 쓴 사람만, 댓글로 세는 값은 0).
         * 글의 순서가 모든 댓글보다 앞서 글쓴이의 처음 나온 순서는 댓글과 상관없다.
         */
        @JvmSync fun result(gallery: RankingGallery, period: RankingPeriod, topN: Int, skipComments: Boolean = false): GalleryRankingResult {
            val sawComments = sawComments && !skipComments
            fun Stat.comments() = if (skipComments) 0 else comments
            // 처음 나온 순서로 세운 뒤 순위를 매겨, 같은 수일 때 먼저 나온 사람이 앞서게 한다.
            val ordered = (if (skipComments) stats.values.filter { it.posts > 0 } else stats.values).sortedBy { it.firstOrder }
            // 해제된 개념글로 본 글은 개념글처럼 '개념글 빼고' 세는 값(받은 댓글·평균 조회수)에서 뺀다. 개념글 수에는 넣지 않는다.
            val released = HashMap<Stat, Released>()
            releasedFloor()?.let { floor ->
                recommendedPlain.forEachValue { p ->
                    if (p.recommends < floor) return@forEachValue
                    released.getOrPut(p.stat, ::Released).apply {
                        posts++; received += p.comments; views += p.views; fromOthers += p.fromOthers
                    }
                }
            }
            val none = Released()
            val postRanks = rankOf(ordered.filter { it.posts > 0 }.sortedByDescending { it.posts })
            val commentRanks = rankOf(ordered.filter { it.comments() > 0 }.sortedByDescending { it.comments() })
            val daily = dates.isSingleDay
            val users = ordered.map { s ->
                val r = released[s] ?: none
                val contents = if (daily && !skipComments) s.contents.orEmpty().sortedBy { it.first }.map { it.second } else emptyList()
                // 활동 구간은 날짜마다 따로 묶는다. 자정을 넘겨 이어진 활동도 날짜별로 나뉜다.
                val minutes = s.minuteList(skipComments)
                val blocksByDay = minutes.asList().groupBy { it / MINUTES_PER_DAY }.values
                    .map { day -> mergeBlocks(day.map { it % MINUTES_PER_DAY }) }
                RankedUser(
                    nick = s.shownNick(skipComments),
                    idLabel = s.idLabel,
                    activityMinutes = blocksByDay.sumOf { blocks -> blocks.sumOf { it.last - it.first + 1 } },
                    posts = s.posts,
                    comments = s.comments(),
                    postRank = postRanks[s] ?: 0,
                    commentRank = commentRanks[s] ?: 0,
                    dayBlocks = if (daily) blocksByDay.flatten() else emptyList(),
                    avgCommentsPerPost = if (daily && s.posts > 0) (s.commentsOnPosts.toDouble() / s.posts).roundToLong().toInt() else null,
                    topComment = if (daily) repeatedComment(contents) else null,
                    dcconPercent = if (daily) dcconPercent(contents) else null,
                    // 순서가 0 이상이면 댓글에서 온 아이콘이다.
                    iconUrl = if (skipComments && s.iconOrder >= 0) "" else s.iconUrl,
                    hasUid = s.hasUid,
                    received = if (sawComments) s.plainFromOthers - r.fromOthers else s.plainReceived - r.received,
                    plainPosts = s.plainPosts - r.posts,
                    concepts = s.concepts,
                    noReply = s.noReply,
                    views = s.plainViews - r.views,
                    dccons = if (skipComments) 0 else s.dccons,
                    answered = if (skipComments) 0 else s.answered,
                    commentsFromOthers = if (skipComments) 0 else s.commentsFromOthers
                )
            }
            val byTime = compareByDescending<RankedUser> { it.activityMinutes }
                .thenByDescending { it.posts }.thenByDescending { it.comments }.thenBy { it.displayName }
            val n = topN.coerceAtLeast(1)
            val rankings = RankingSort.entries.associateWith { sort ->
                // 시간순은 활동한 모든 사람(방명록·최대 순위 수에도 쓴다). 나머지는 그 값이 있는 사람만.
                // 보이는 값이 같으면(같은 순위) 그 바탕 개수가 많은 사람, 그다음 시간순으로.
                if (sort == RankingSort.TIME) users.sortedWith(byTime).take(n)
                else users.filter { (it.score(sort) ?: 0.0) > 0 }
                    .sortedWith(compareByDescending<RankedUser> { it.shownScore(sort) }.thenByDescending { it.tieCount(sort) }
                        .then(byTime)).take(n)
            }
            val activity = postCount + if (skipComments) 0 else commentCount
            val summary = GallerySummary(
                participants = users.size,
                posters = users.count { it.posts > 0 },
                commenters = users.count { it.comments > 0 },
                top10Share = if (activity == 0) 0.0
                    else users.map { it.posts + it.comments }.sortedDescending().take(10).sum() * 100.0 / activity,
                concepts = conceptCount,
                deletedPosts = deletedPosts(),
                deletedShare = if (periodPosts < 2) 0.0 else deletedPosts() * 100.0 / (lastNo - firstNo + 1)
            )
            return GalleryRankingResult(
                gallery = gallery,
                period = period,
                dates = dates,
                rankings = rankings,
                postCount = periodPosts,
                commentCount = if (skipComments) 0 else periodComments,
                commentsSkipped = skipComments,
                summary = summary,
                popular = popularPosts(),
                keywords = topKeywords(),
                averageDays = averageDays(dates, startedAt)
            )
        }
    }

    /** 키워드는 이만큼까지 남긴다(구름 그림에 쓰는 수). */
    private const val KEYWORD_LIMIT = 40
    /** 키워드 표에 들고 있는 말의 최대 수. 한 달짜리 큰 갤에서도 메모리가 수십 MB를 넘지 않게. */
    private const val KEYWORD_CAP = 200_000
    /** 인기글은 개념글 포함·제외판마다 이만큼. */
    private const val POPULAR_LIMIT = 6
    /** 인기글 후보: 조회수·댓글 각각 이만큼. */
    private const val POPULAR_CANDIDATES = 200

    /**
     * 인기글: 모든 글 중 조회수 순위와 댓글 순위(같은 수면 같은 순위)의 평균이 앞선 [POPULAR_LIMIT]개. 평균도 같으면 조회수가 많은 글.
     * 개념글 제외판도 순위는 모든 글 중에서 매기고 개념글만 뺀다. 그래서 숫자는 한 벌만 든다.
     * 순위를 매기려고 모든 글의 조회수·댓글 수(숫자만)는 들고, 글 자체는 후보만 든다.
     * ponytail: 후보는 조회수·댓글 각각 상위 [POPULAR_CANDIDATES]개라, 둘 다 그 밖인데 평균은 앞서는 글은 놓친다
     * (조회수와 댓글은 같이 가서 드물다). 놓치는 일이 보이면 후보를 늘린다.
     */
    private class PopularPool {
        private val views = MutableIntList()
        private val comments = MutableIntList()
        private val byViews = TopPosts(POPULAR_CANDIDATES) { it.views }
        private val byComments = TopPosts(POPULAR_CANDIDATES) { it.comments }
        // 개념글이 위를 다 차지해도 제외판 후보가 모자라지 않게 따로 든다.
        private val plainByViews = TopPosts(POPULAR_CANDIDATES) { it.views }
        private val plainByComments = TopPosts(POPULAR_CANDIDATES) { it.comments }

        fun offer(post: PopularPost) {
            views.add(post.views)
            comments.add(post.comments)
            byViews.offer(post)
            byComments.offer(post)
            if (!post.concept) { plainByViews.offer(post); plainByComments.offer(post) }
        }

        /** [releasedFloor] 이상 추천을 받은 글은 해제된 개념글로 보고 제외판에서 뺀다. */
        fun top(releasedFloor: Int?): PopularPosts {
            val sortedViews = IntArray(views.size, views::get).apply { sort() }
            val sortedComments = IntArray(comments.size, comments::get).apply { sort() }
            fun best(candidates: List<PopularPost>) = candidates.distinctBy { it.no }
                .sortedWith(compareBy<PopularPost> { rank(sortedViews, it.views) + rank(sortedComments, it.comments) }
                    .thenByDescending { it.views })
                .take(POPULAR_LIMIT)
            val plain = (plainByViews.list() + plainByComments.list()).filter { releasedFloor == null || it.recommends < releasedFloor }
            return PopularPosts(best(byViews.list() + byComments.list()), best(plain))
        }

        /** [ascending]에서 [value]보다 큰 수의 개수 + 1. */
        private fun rank(ascending: IntArray, value: Int): Int {
            var lo = 0
            var hi = ascending.size
            while (lo < hi) { val mid = (lo + hi) ushr 1; if (ascending[mid] <= value) lo = mid + 1 else hi = mid }
            return ascending.size - lo + 1
        }
    }

    /** [value]가 큰 글 [limit]개만 들고 있는다. 같으면 먼저 들어온(목록 위쪽, 최근) 글이 앞선다. */
    private class TopPosts(private val limit: Int, private val value: (PopularPost) -> Int) {
        private val posts = ArrayList<PopularPost>(limit + 1)

        fun offer(post: PopularPost) {
            if (value(post) <= 0) return
            // 대부분의 글은 꽉 찬 목록의 끝보다 작아 여기서 끝난다.
            if (posts.size >= limit && value(post) <= value(posts.last())) return
            val at = posts.indexOfFirst { value(it) < value(post) }.let { if (it < 0) posts.size else it }
            if (at >= limit) return
            posts.add(at, post)
            if (posts.size > limit) posts.removeAt(posts.lastIndex)
        }

        fun list(): List<PopularPost> = posts.toList()
    }

    private fun <T> rankOf(sorted: List<T>): Map<T, Int> = sorted.withIndex().associate { (i, v) -> v to i + 1 }

    /** 분 단위 시각을 1분 이상, 5분 안에 이어지면 하나로 묶은 구간으로 만든다(끝 포함 IntRange). */
    internal fun mergeBlocks(minutes: List<Int>): List<IntRange> {
        if (minutes.isEmpty()) return emptyList()
        val sorted = minutes.sorted()
        val blocks = ArrayList<IntRange>()
        var start = sorted[0]
        var end = sorted[0] + MIN_MINUTES
        for (t in sorted.drop(1)) {
            if (t <= end + GAP_MINUTES) end = t + MIN_MINUTES
            else {
                blocks += start until end
                start = t
                end = t + MIN_MINUTES
            }
        }
        blocks += start until end
        return blocks
    }

    private fun repeatedComment(contents: List<String>): Pair<String, Int>? {
        if (contents.size <= MIN_COMMENTS_FOR_HABITS) return null
        val (text, count) = contents.asSequence().filterNot { "dccon" in it }
            .map { it.replace(Regex("<[^>]+>"), "").trim() }.filter(String::isNotEmpty)
            .groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return null
        val percent = count * 100 / contents.size
        return if (percent >= REPEAT_THRESHOLD) text.replace(Regex("\\s+"), " ") to percent else null
    }

    private fun dcconPercent(contents: List<String>): Int? {
        if (contents.size <= MIN_COMMENTS_FOR_HABITS) return null
        val percent = contents.count { "dccon" in it } * 100 / contents.size
        return percent.takeIf { it >= REPEAT_THRESHOLD }
    }
}

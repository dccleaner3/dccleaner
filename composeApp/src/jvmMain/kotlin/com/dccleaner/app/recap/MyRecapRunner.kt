package com.dccleaner.app.recap

import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.ranking.EtaClock
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.ui.screen.CommentDccons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

internal class RecapLoadException(message: String) : Exception(message)

/** 목록 한 쪽을 못 받았을 때 같은 쪽을 다시 받는 횟수와 간격. 그래도 안 되면 멈춘다. */
private const val PAGE_RETRIES = 2
private const val PAGE_RETRY_DELAY_MILLIS = 3_000L

/**
 * 내 갤로그 목록(전체 갤러리, 최신순)을 1쪽부터 읽어 [from] 이후 줄만 모은다. 쪽 사이는 삭제 수집과 같은 간격([pageDelayMillis])이고
 * 한 번에 한 쪽만 받는다. 한 쪽의 줄이 모두 날짜를 알고 모두 [from] 전이면 그 뒤 쪽은 더 오래돼 멈춘다(삭제의 "최근 N일만"과 같은 규칙).
 * 삭제·방명록(초고속 포함)이 도는 동안은 쪽을 받기 전에 기다린다([awaitIdle]). 못 받으면 [PAGE_RETRIES]번 다시 해 보고 [RecapLoadException].
 */
internal suspend fun readRecapEntries(
    from: LocalDate,
    // 1월 1~10일의 지난해 리캡은 올해 1월 글이 앞에 와서, 기간 뒤 글을 "찾은 수"에서 뺀다.
    to: LocalDate? = null,
    fetch: suspend (page: Int) -> PostListResult,
    awaitIdle: suspend () -> Unit = {},
    pageDelayMillis: Long = Cleaner.PAGE_REQUEST_DELAY,
    retryDelayMillis: Long = PAGE_RETRY_DELAY_MILLIS,
    onPage: (page: Int, oldest: LocalDate?, found: Int) -> Unit = { _, _, _ -> }
): List<RecapEntry> {
    val entries = mutableListOf<RecapEntry>()
    var page = 1
    var oldest: LocalDate? = null
    while (true) {
        var attempt = 0
        var result: PostListResult
        while (true) {
            // 쉰 뒤에 삭제·방명록이 도는지 본다(쉬는 사이 시작된 삭제와 요청이 겹치지 않게). 첫 쪽 앞에도 쉰다(글 목록 끝 → 댓글 1쪽 사이).
            delay(if (attempt > 0) retryDelayMillis else pageDelayMillis)
            awaitIdle()
            result = fetch(page)
            // 막혔으면(403) 다시 두드리지 않는다.
            if (result !is PostListResult.Failed || attempt >= PAGE_RETRIES) break
            attempt++
        }
        val items = (result as? PostListResult.Success)?.collectedPosts ?: throw RecapLoadException("page $page")
        if (items.isEmpty()) break
        val dated = items.map { it to it.date?.let(LocalDate::parse) }
        // 목록 한 쪽은 오래된 것부터 오므로 뒤집어, 모은 줄이 갤로그처럼 최신 먼저가 되게 한다(같은 날 "첫" 줄 고르기에 쓴다).
        dated.asReversed().forEach { (item, date) ->
            if (date != null && !date.isBefore(from) && (to == null || !date.isAfter(to))) {
                val address = parseRecapPostUrl(item.postUrl)
                entries += RecapEntry(date, item.galleryName ?: "이름 모를 갤러리", item.text, item.isDccon,
                    kind = address?.first, galleryId = address?.second, postNo = address?.third)
            }
        }
        dated.mapNotNull { it.second }.minOrNull()?.let { min -> oldest = oldest?.let { minOf(it, min) } ?: min }
        onPage(page, oldest, entries.size)
        if (dated.all { (_, date) -> date != null && date.isBefore(from) }) break
        page++
    }
    return entries
}

sealed interface MyRecapState {
    data object Idle : MyRecapState
    data class Loading(
        val userId: String,
        /** 지금 읽는 목록: 글이면 true, 댓글이면 false. */
        val posts: Boolean,
        /** 지금 목록에서 내려온 가장 오래된 날짜. */
        val reached: LocalDate?,
        /** 모은 글·댓글 수(올해 것만). */
        val found: Int,
        /** 삭제·방명록이 끝나길 기다리는 중. */
        val waiting: Boolean = false,
        /** 진행 막대에서 글 목록이 차지하는 몫(계정 글·댓글 수로 어림, 나머지는 댓글). */
        val postWeight: Float = 0.5f,
        /** 남은 시간(초). 처음 몇 초·기다리는 동안은 null(계산 중). */
        val etaSeconds: Long? = null
    ) : MyRecapState
    /** [run]은 만들 때마다 바뀌어, 같은 숫자의 리캡을 다시 만들어도 화면이 처음 카드부터 다시 보인다. */
    data class Done(val userId: String, val recap: MyRecap, val run: Int = 0) : MyRecapState
    /** [loginExpired]면 다시 시도 대신 로그아웃을 권한다. */
    data class Failed(val userId: String, val message: String, val loginExpired: Boolean = false) : MyRecapState
}

/** 더보기에 리캡이 보이는 날: 해마다 12월 1일~1월 10일(사용자 2026-12-08, 기기 날짜, 원격으로 바꾸지 않음). */
fun recapOpen(today: LocalDate): Boolean = today.monthValue == 12 || (today.monthValue == 1 && today.dayOfMonth <= 10)

/** 리캡이 다루는 기간. 1월 1~10일엔 지난해 1월 1일~12월 31일, 그 밖엔 올해 1월 1일~오늘. */
fun recapRange(today: LocalDate): Pair<LocalDate, LocalDate> =
    if (today.monthValue == 1 && today.dayOfMonth <= 10) LocalDate.of(today.year - 1, 1, 1) to LocalDate.of(today.year - 1, 12, 31)
    else today.withDayOfYear(1) to today

/** 목록 한 쪽(20줄)을 받는 데 드는 시간(쉬는 0.9초 + 응답 어림). 소개 화면의 예상 시간에 쓴다. */
private const val SECONDS_PER_PAGE = 1.3

/**
 * 시작 전 예상 시간(초). 계정 전체 글·댓글 수(가입 뒤 누적)로 쪽 수를 세므로 올해 것만 읽는 실제보다 길거나 같다.
 * 둘 다 모르면(0) null.
 */
fun recapEstimateSeconds(posts: Int, comments: Int): Long? {
    if (posts + comments <= 0) return null
    val pages = (posts + 19) / 20 + (comments + 19) / 20 + 2
    return Math.round(pages * SECONDS_PER_PAGE)
}

/** 진행 막대에서 글 목록의 몫: 글·댓글 쪽 수 비율. 모르면 반반. */
internal fun recapPostWeight(posts: Int, comments: Int): Float {
    if (posts + comments <= 0) return 0.5f
    val p = posts / 20 + 1f
    val c = comments / 20 + 1f
    return (p / (p + c)).coerceIn(0.05f, 0.95f)
}

/** 리캡 기준 시간대(디시와 같은 한국 시간). */
internal val RECAP_ZONE: ZoneId = ZoneId.of("Asia/Seoul")

/**
 * 내 디시 리캡 만들기. 화면과 상관없이 앱 프로세스 안에서 돌아, 다른 화면에 다녀와도 결과가 남는다. 로그아웃하면 [clear].
 * 기기 안에서만 모으고 셀 뿐 서버로 보내는 것은 없다.
 */
object MyRecapRunner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var job: Job? = null
    private val _state = MutableStateFlow<MyRecapState>(MyRecapState.Idle)
    val state: StateFlow<MyRecapState> = _state.asStateFlow()

    private val fastBusy = MutableStateFlow(false)

    /** 화면이 알려 주는 "이 계정의 초고속 작업이 돌거나 정산 중". 그동안 리캡은 삭제·방명록 때처럼 기다린다. */
    fun setFastBusy(busy: Boolean) { fastBusy.value = busy }

    /** 지금 실행 번호. 취소·새로 시작하면 바뀌어, 늦게 끝난 지난 실행이 상태를 덮어쓰지 못한다. */
    @Volatile private var run = 0

    @Synchronized private fun set(runId: Int, next: MyRecapState) {
        if (runId == run) _state.value = next
    }

    /**
     * [recapRange] 기간(1월 1~10일엔 지난해)을 읽는다. 같은 계정으로 이미 만드는 중이면 무시한다(다른 계정이면 지난 것을 멈추고 새로).
     * [accountCounts]는 계정 전체 (글, 댓글) 수로, 진행 막대의 글·댓글 몫에만 쓴다.
     */
    @Synchronized
    fun start(cleaner: Cleaner? = CommentDccons.cleaner, today: LocalDate = LocalDate.now(RECAP_ZONE), accountCounts: Pair<Int, Int> = 0 to 0) {
        val userId = cleaner?.getUserId().orEmpty()
        (_state.value as? MyRecapState.Loading)?.let { if (it.userId.equals(userId, ignoreCase = true)) return }
        cancel()
        val runId = run
        if (cleaner == null || userId.isBlank()) {
            set(runId, MyRecapState.Failed(userId, "로그인한 뒤 다시 시도해 주세요"))
            return
        }
        val (from, to) = recapRange(today)
        val weight = recapPostWeight(accountCounts.first, accountCounts.second)
        val clock = EtaClock()
        set(runId, MyRecapState.Loading(userId, posts = true, reached = null, found = 0, postWeight = weight))
        job = scope.launch {
            try {
                val posts = read(runId, cleaner, userId, "posting", from, to, foundBefore = 0, weight, clock)
                val comments = read(runId, cleaner, userId, "comment", from, to, foundBefore = posts.size, weight, clock)
                set(runId, MyRecapState.Done(userId, buildMyRecap(posts, comments, from, to), runId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 목록을 못 받았으면 로그인이 풀렸는지 한 번 확인해 알맞은 말과 버튼을 고른다.
                val expired = cleaner.checkLoginSession() == false
                val message = if (expired) "로그인이 풀렸어요. 로그아웃한 뒤 다시 로그인하면 만들 수 있어요"
                    else "갤로그 목록을 불러오지 못했어요. 잠시 뒤 다시 시도해 주세요"
                set(runId, MyRecapState.Failed(userId, message, loginExpired = expired))
            }
        }
    }

    private suspend fun read(
        runId: Int, cleaner: Cleaner, userId: String, type: String, from: LocalDate, to: LocalDate, foundBefore: Int,
        weight: Float, clock: EtaClock
    ): List<RecapEntry> {
        val posts = type == "posting"
        var last = MyRecapState.Loading(userId, posts, reached = null, found = foundBefore, postWeight = weight)
        set(runId, last)
        // 기다린 시간이 속도에 섞이지 않게 기다린 뒤엔 처음부터 잰다.
        var waits = 0
        return readRecapEntries(
            from,
            to,
            fetch = { page ->
                // 로그인이 풀려 세션이 비었거나 다른 계정으로 바뀌었으면 더 읽지 않는다(빈 아이디 주소·남의 갤로그를 읽지 않게).
                if (!cleaner.getUserId().equals(userId, ignoreCase = true)) throw RecapLoadException("account changed")
                cleaner.getPostList("", type, page, cachePostData = false)
            },
            awaitIdle = {
                // 이 기기의 삭제·방명록, 또는 이 계정의 초고속 작업(서버가 지우는 중인 글이 숫자에 섞이지 않게).
                val busy = combine(GallogWork.busy, fastBusy) { device, fast -> device || fast }
                if (busy.first()) {
                    set(runId, last.copy(waiting = true, etaSeconds = null))
                    busy.first { !it }
                    waits++
                    set(runId, last)
                }
            },
            onPage = { _, oldest, found ->
                val next = MyRecapState.Loading(userId, posts, oldest, foundBefore + found, postWeight = weight)
                last = next.copy(etaSeconds = oldest?.let { clock.estimate(waits, recapProgress(next, from, to)) })
                set(runId, last)
            }
        )
    }

    /** 만들던 것을 멈추고 처음으로. */
    @Synchronized
    fun cancel() {
        run++
        job?.cancel()
        job = null
        _state.value = MyRecapState.Idle
    }

    /** 로그아웃할 때 결과까지 지운다. */
    fun clear() = cancel()

    /**
     * 다시 로그인했을 때: 다른 계정의 리캡이면 지운다. 같은 계정이어도 "로그인이 풀렸어요" 실패는 이제 맞지 않아 지운다
     * (다시 만들 수 있게 처음 화면으로). 아이디를 모르면 그대로 둔다.
     */
    @Synchronized
    fun keepOnlyFor(userId: String) {
        if (userId.isBlank()) return
        val s = _state.value
        val owner = when (s) {
            is MyRecapState.Loading -> s.userId
            is MyRecapState.Done -> s.userId
            is MyRecapState.Failed -> s.userId
            MyRecapState.Idle -> return
        }
        if (!owner.equals(userId, ignoreCase = true) || (s as? MyRecapState.Failed)?.loginExpired == true) cancel()
    }

    /** 테스트용: 상태를 바로 넣는다. */
    internal fun setStateForTest(state: MyRecapState) { run++; _state.value = state }
}

/**
 * 진행 막대(0~1): 글 목록이 앞 [MyRecapState.Loading.postWeight]만큼, 댓글 목록이 나머지.
 * 각 목록 안에서는 [to]부터 [from]까지 내려온 만큼([to] 뒤 줄은 아직 0).
 */
internal fun recapProgress(state: MyRecapState.Loading, from: LocalDate, to: LocalDate): Float {
    val span = ChronoUnit.DAYS.between(from, to).coerceAtLeast(1)
    val within = state.reached?.let { ChronoUnit.DAYS.between(it, to).toFloat() / span }?.coerceIn(0f, 1f) ?: 0f
    val w = state.postWeight
    return if (state.posts) within * w else w + within * (1 - w)
}

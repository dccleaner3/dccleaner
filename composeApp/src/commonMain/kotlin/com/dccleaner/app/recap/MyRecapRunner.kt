package com.dccleaner.app.recap

import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.network.GallogListRead
import com.dccleaner.app.network.dcconPath
import com.dccleaner.app.ranking.EtaClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.number
import kotlinx.coroutines.flow.update
import kotlin.concurrent.Volatile
import kotlin.math.roundToLong

/**
 * 내 갤로그 목록(전체 갤러리, 최신순)을 [cursor]가 가리키는 쪽부터 읽어 [from] 이후 줄을 [RecapCursor.entries]에 모은다.
 * 쪽 사이 간격은 갤로그 문([GallogWork])이 지키고([pageDelayMillis]는 그 위에 더 쉬는 시간) 한 번에 한 쪽만 받는다. 한 쪽을 읽고 [recapPageIsPast]면 멈춘다.
 * 삭제·방명록(초고속 포함)이 도는 동안은 쪽을 받기 전에 기다린다([awaitIdle]).
 * 못 받으면(서버 오류·빈 응답·이상한 페이지·연결 끊김) [retryDelays] 간격으로 다시 받고, 그래도 안 되면 [RecapStop].
 * 막혔으면(403)·로그인이 풀린 화면이면 다시 두드리지 않고 바로 멈춘다. 멈춰도 모은 줄과 멈춘 쪽은 [cursor]에 남는다.
 * 디시가 갤로그를 막아 쉬는 중이면(200 + 빈 본문, [GallogListRead.gallogBlocked]) 다시 받기로 세지 않고 [awaitGallogOpen]으로 풀릴 때까지 기다렸다가 같은 쪽부터 이어 읽는다.
 * 이어 읽을 때는 한 쪽 앞부터 받고 이미 넣은 줄은 버린다. [listMark]가 마지막으로 읽은 뒤 바뀌었으면(이 기기에서 삭제가 돌았으면)
 * 목록이 크게 당겨졌을 수 있어 그 목록을 처음부터 다시 읽는다(지운 줄도 빠진다).
 */
internal suspend fun readRecapEntries(
    from: LocalDate,
    // 1월 1~10일의 지난해 리캡은 올해 1월 글이 앞에 와서, 기간 뒤 글을 "찾은 수"에서 뺀다.
    to: LocalDate? = null,
    cursor: RecapCursor = RecapCursor(),
    fetch: suspend (page: Int) -> GallogListRead,
    awaitIdle: suspend () -> Unit = {},
    pageDelayMillis: Long = 0L,
    retryDelays: List<Long> = RECAP_RETRY_DELAYS,
    /** 갤로그가 막혔을 때 풀릴 때까지 기다린다(그동안 요청 0). */
    awaitGallogOpen: suspend () -> Unit = { RecapHost.awaitGallogOpen() },
    /** 다시 받으려고 쉬기 시작할 때(몇 번째, 까닭), 다시 받기가 끝났을 때(null). */
    onRetry: suspend (attempt: Int?, reason: String) -> Unit = { _, _ -> },
    onPage: (page: Int, oldest: LocalDate?, found: Int) -> Unit = { _, _, _ -> },
    /** 이 기기에서 삭제(초고속 포함)가 시작될 때마다 바뀌는 값. */
    listMark: () -> Long = { 0L },
    /** 달력으로 안 이 목록의 기간 안 개수. 모르면 null(첫 쪽이 비면 그냥 0개). */
    expectedRows: Int? = null,
    /** 달력을 읽은 뒤 이 기기에서 삭제가 돌지 않았다(첫 쪽이 비면 [expectedRows]와 어긋나 실패로 본다). */
    calendarFresh: Boolean = true
): List<RecapEntry> {
    val startMark = listMark()
    // 이 기기에서 삭제가 돌아 처음부터 다시 읽으면 달력 수(예전 값)와 비교하지 않는다(다 지웠으면 정말 0개다).
    var deletedSince = false
    if (cursor.mark != null && cursor.mark != listMark()) { cursor.reset(); deletedSince = true }
    // 그사이 다른 곳에서 몇 개 지워져 목록이 당겨졌어도 건너뛰지 않게 한 쪽 앞부터(겹친 줄은 [RecapCursor.seen]으로 버린다).
    else if (cursor.mark != null && !cursor.done && cursor.page > 1) cursor.page--
    while (!cursor.done) {
        var attempt = 0
        var read: GallogListRead
        var mark: Long
        while (true) {
            // 쉰 뒤에 삭제·방명록이 도는지 본다(쉬는 사이 시작된 삭제와 요청이 겹치지 않게). 첫 쪽 앞에도 쉰다(글 목록 끝 → 댓글 1쪽 사이).
            delay(if (attempt > 0) retryDelays[attempt - 1] else pageDelayMillis)
            awaitIdle()
            mark = listMark()
            // 기다리는 사이 이 기기에서 삭제가 돌았으면 이 목록을 처음부터 다시.
            if (cursor.mark != null && mark != cursor.mark) { cursor.reset(); deletedSince = true }
            read = fetch(cursor.page)
            if (read.gallogBlocked) {
                awaitGallogOpen()
                continue
            }
            if (read.result !is PostListResult.Failed || read.loggedOut || attempt >= retryDelays.size) break
            attempt++
            onRetry(attempt, read.failure ?: "읽을 수 없음")
        }
        if (attempt > 0) onRetry(null, "")
        val result = read.result
        val items = (result as? PostListResult.Success)?.collectedPosts ?: throw RecapStop(read.failure ?: "읽을 수 없음",
            blocked = result is PostListResult.Blocked, privateGallog = read.privateGallog, loggedOut = read.loggedOut)
        if (items.isEmpty()) {
            // 달력엔 있는데 첫 쪽이 비공개 표시와 함께 비면 "글 없음"으로 끝내지 않는다(주인에게는 비공개여도 목록이 보이니,
            // 달력을 모르면 정말 없는 것으로 본다).
            if (cursor.page == 1 && read.privateGallog && (expectedRows ?: 0) > 0) throw RecapStop("비공개 갤로그", privateGallog = true)
            // 달력으로 남은 글·댓글이 있다는 걸 아는데 첫 쪽이 비면 "남아 있는 글·댓글이 없어요"로 끝내지 않고 실패(다시 시도)로.
            if (cursor.page == 1 && calendarFresh && !deletedSince && mark == startMark && (expectedRows ?: 0) > 0) throw RecapStop("달력엔 ${expectedRows}개인데 첫 쪽이 빔")
            cursor.done = true
            cursor.mark = mark
            break
        }
        val dated = items.map { it to it.date?.let(LocalDate::parse) }
        // 목록 한 쪽은 오래된 것부터 오므로 뒤집어, 모은 줄이 갤로그처럼 최신 먼저가 되게 한다(같은 날 "첫" 줄 고르기에 쓴다).
        dated.asReversed().forEach { (item, date) ->
            if (date != null && date >= from && (to == null || date <= to) && cursor.seen.add(item.postNo)) {
                val address = parseRecapPostUrl(item.postUrl)
                val dccon = item.isDccon || item.dcconUrl != null
                cursor.entries += RecapEntry(date, item.galleryName ?: "이름 모를 갤러리", recapRowText(item.text, dccon), dccon,
                    kind = address?.first, galleryId = address?.second, postNo = address?.third, dcconUrl = item.dcconUrl,
                    replies = item.commentCount ?: 0)
            }
        }
        dated.mapNotNull { it.second }.minOrNull()?.let { min -> cursor.oldest = cursor.oldest?.let { minOf(it, min) } ?: min }
        cursor.mark = mark
        onPage(cursor.page, cursor.oldest, cursor.entries.size)
        if (recapPageIsPast(dated.map { it.second }, from)) cursor.done = true else cursor.page++
    }
    return cursor.entries
}

sealed interface MyRecapState {
    data object Idle : MyRecapState
    data class Loading(
        val userId: String,
        /** 지금 읽는 목록: 글이면 true, 댓글이면 false. */
        val posts: Boolean,
        /** 지금 목록에서 내려온 가장 오래된 날짜. */
        val reached: LocalDate?,
        /** 모은 글·댓글 수(기간 안 것만). */
        val found: Int,
        /** 삭제·방명록이 끝나길 기다리는 중. */
        val waiting: Boolean = false,
        /** 진행 막대에서 글 목록이 차지하는 몫(계정 글·댓글 수로 어림, 나머지는 댓글). 달력을 못 받았을 때만 쓴다. */
        val postWeight: Float = 0.5f,
        /** 남은 시간(초). 처음 몇 초·기다리는 동안은 null(계산 중). */
        val etaSeconds: Long? = null,
        /** 달력으로 안 기간 안 글·댓글 수. 있으면 진행 막대는 "읽은 줄 ÷ 이 수". */
        val expected: Int? = null,
        /** 디시가 응답하지 않아 잠시 뒤 같은 쪽을 다시 받으려고 기다리는 중. */
        val retrying: Boolean = false,
        /** 디시가 갤로그를 막아 쉬는 중이면 남은 분(풀리면 저절로 이어 읽는다). */
        val gallogBlockedMinutes: Int? = null,
        /** 빠른 리캡용 달력을 읽는 중이면 (읽은 달 수, 모든 달 수). */
        val calendar: Pair<Int, Int>? = null,
        /**
         * 빠른 리캡 뒤 이어서 목록을 읽는 중이면 그 빠른 리캡. 화면은 이것을 보여 주며 진행을 아래에 단다(사용자 2026-12-10).
         * [view]는 빠른 리캡 화면의 열쇠([Done.run]과 같은 뜻): 읽는 중 → 그만 읽기 → 이어서 채우기 사이에 화면이 처음으로 돌아가지 않게 같다.
         */
        val quick: MyRecap? = null,
        val view: Int = 0,
        /** 로그인 없이 넣은 갤로그로 만드는 중([MyRecapRunner.startGuest]). */
        val guest: Boolean = false
    ) : MyRecapState {
        /** 빠른 리캡 뒤 목록을 읽는 중(갤러리·자주 쓴 말·디시콘 채우기). */
        val detail: Boolean get() = quick != null
    }
    /**
     * [run]은 만들 때마다 바뀌어, 같은 숫자의 리캡을 다시 만들어도 화면이 처음 카드부터 다시 보인다.
     * [detailSeconds]는 빠른 리캡에서 "이어서 채우기"에 걸릴 어림 시간. [dcconImages]는 많이 쓴 디시콘 그림(주소 → 파일).
     * [openSummary]면 카드 대신 요약부터 보인다(자세히 보기를 멈추고 돌아왔을 때).
     * [afterQuick]은 빠른 리캡 뒤 이어서 목록을 읽어 만든 자세한 리캡(카드는 빠른 리캡에서 못 본 장부터).
     */
    data class Done(
        val userId: String, val recap: MyRecap, val run: Int = 0, val detailSeconds: Long? = null,
        val dcconImages: Map<String, ByteArray> = emptyMap(), val openSummary: Boolean = false, val afterQuick: Boolean = false,
        /** 지금 합쳐 보는 다른 계정 리캡([others] 전부 또는 없음). 있으면 [recap]은 합친 것이고 이 계정 것만은 [own]. */
        val merged: List<KeptRecap> = emptyList(), val own: MyRecap = recap,
        /** 이 기기에 남겨 둔 다른 계정 리캡과, 이 계정을 남겨 두었는지·남긴 숫자가 지금 리캡과 다른지(다시 만들었을 때). */
        val others: List<KeptRecap> = emptyList(), val kept: Boolean = false, val keptStale: Boolean = false,
        /** 남겨 둔 이 계정 숫자(남기지 않았으면 null). */
        val keptCopy: MyRecap? = null
    ) : MyRecapState {
        /** 로그인 없이 넣은 갤로그로 만든 것([MyRecap.owner]가 있다). */
        val guest: Boolean get() = recap.owner != null
    }
    /**
     * [loginExpired]면 다시 시도 대신 로그아웃을 권한다. [canResume]면 읽은 데까지 남아 있어 "이어서 다시 시도"로 멈춘 쪽부터 읽는다.
     * [quick]은 자세히 보기가 멈췄을 때 돌아갈 빠른 리캡. [atInput]이면(로그인 없이 넣은 갤로그가 없거나 비공개) 입력 칸 아래에 [message]를 보인다.
     * [privateGallog]면 로그인 없이 읽다 비공개 칸에 막혔다(입력 화면에 "로그인하고 만들기"를 보인다).
     */
    data class Failed(
        val userId: String, val message: String, val loginExpired: Boolean = false,
        val canResume: Boolean = false, val quick: MyRecap? = null, val guest: Boolean = false, val atInput: Boolean = false,
        val privateGallog: Boolean = false
    ) : MyRecapState
}

/** [MyRecapRunner.stopFill]이 멈출 상태: 빠른 리캡 뒤 목록을 읽는 중일 때만. */
internal fun recapCanStopFill(state: MyRecapState) = (state as? MyRecapState.Loading)?.detail == true

/** 로그인 없이 넣은 갤로그의 리캡(만드는 중·결과·실패)인지. */
val MyRecapState.guest: Boolean get() = when (this) {
    is MyRecapState.Loading -> guest
    is MyRecapState.Done -> guest
    is MyRecapState.Failed -> guest
    MyRecapState.Idle -> false
}


/**
 * 목록 한 쪽(20줄)이나 달력 한 달을 받는 데 드는 시간. 예상 시간에 쓴다. 갤로그 문이 1.3초마다 하나라 1.35초,
 * 막힌 적 있는 기기는 2초([RecapHost.slowed]).
 */
private val SECONDS_PER_PAGE get() = if (RecapHost.slowed) 2.0 else 1.35

/**
 * 목록을 다 읽는 데 걸릴 어림 시간(초). 빠른 리캡 뒤에는 달력의 기간 안 글·댓글 수를 넣는다(계정 전체 누적 수를 넣으면 길게 나온다).
 * 둘 다 모르면(0) null.
 */
fun recapEstimateSeconds(posts: Int, comments: Int): Long? {
    if (posts + comments <= 0) return null
    val pages = (posts + 19) / 20 + (comments + 19) / 20 + 2
    return (pages * SECONDS_PER_PAGE).roundToLong()
}



/** 테스트용 오늘(없으면 기기 날짜). */
internal var recapTodayForTest: LocalDate? = null

/** 오늘(한국 시간). */
internal fun recapToday(): LocalDate = recapTodayForTest ?: RecapHost.today()

private const val LOG_TAG = "MyRecap"

/**
 * 내 디시 리캡 만들기. 화면과 상관없이 앱 프로세스 안에서 돌아, 다른 화면에 다녀와도 결과가 남는다. 로그아웃하면 [clear].
 * 기기 안에서만 모으고 셀 뿐 서버로 보내는 것은 없다.
 * 먼저 갤로그 달력(한 달에 한 번, 1년이면 12번)으로 빠른 리캡을 내고, 그대로 이어서 목록 전부를 읽어 나머지를 채운다
 * (사용자 2026-12-10: 버튼 없이 자동으로). "그만 읽기"면 빠른 리캡에 머물고, "이어서 채우기"로 읽은 데부터 다시 읽는다.
 */
object MyRecapRunner {
    private val scope = CoroutineScope(SupervisorJob() + RecapHost.dispatcher)
    @Volatile private var job: Job? = null
    private val _state = MutableStateFlow<MyRecapState>(MyRecapState.Idle)
    val state: StateFlow<MyRecapState> = _state.asStateFlow()

    private val fastBusy = MutableStateFlow(false)

    /** 디시콘 그림 사이 간격과 다시 받기 간격. 테스트에서만 줄인다. 갤로그 목록·달력 사이 간격은 갤로그 문([GallogWork])이 지킨다. */
    @Volatile internal var pageDelayMillis = RecapHost.pageDelayMillis
    /** 손님 리캡 안내에서 로그인을 말할지(화면의 loginPath와 같게, 사파리에서 이미 로그인한 채면 꺼짐). */
    @Volatile var guestLoginPath = RECAP_LOGIN_PATH
    @Volatile internal var retryDelays = RECAP_RETRY_DELAYS
    @Volatile internal var calendarRetryDelays = CALENDAR_RETRY_DELAYS
    /** 로그인 없이 읽을 요청. 테스트만 가짜 디시를 끼운 것으로 바꾼다. */
    @Volatile internal var guestCleaner: (uid: String) -> RecapGallog = RecapHost::guestGallog

    /** 화면이 알려 주는 "이 계정의 초고속 작업이 돌거나 정산 중". 그동안 리캡은 삭제·방명록 때처럼 기다린다. */
    fun setFastBusy(busy: Boolean) { fastBusy.value = busy }

    /** 이 기기의 삭제·방명록이나 초고속 작업이 시작될 때마다 1씩 는다. 읽던 목록이 그사이 바뀌었는지 보는 데 쓴다([RecapCursor.mark]). */
    private val listMark = MutableStateFlow(0L)

    init {
        scope.launch { combine(RecapHost.busy, fastBusy) { device, fast -> device || fast }.collect { if (it) listMark.update { m -> m + 1 } } }
    }

    /** 지금 실행 번호. 취소·새로 시작하면 바뀌어, 늦게 끝난 지난 실행이 상태를 덮어쓰지 못한다. */
    @Volatile private var run = 0

    /** 지금 계정의 읽기 진행(빠른 리캡·목록 커서). 앱이 켜져 있는 동안만 메모리에 두고 파일에 쓰지 않는다. */
    private class Session(
        val cleaner: RecapGallog, val userId: String, val from: LocalDate, var to: LocalDate, val postWeight: Float,
        /** 로그인 없이 넣은 갤로그. [nickname]은 그 갤로그 첫 화면에서 읽은 닉네임(읽기 전엔 null). */
        val guest: Boolean = false, var nickname: String? = null
    ) {
        var calendarTried = false
        /** 달력을 읽기 시작할 때의 [listMark]. 그 뒤 이 기기에서 삭제가 돌면 달력 수는 예전 값이다. */
        var calendarMark: Long? = null
        /** 지금 읽는 곳(로그용): 달력·글 목록·댓글 목록. */
        @Volatile var stage = "달력"
        /** 지금 실행의 PC 잠자기 막기. 다른 작업을 기다리는 동안은 놓는다. */
        @Volatile var awake: AwakeHold? = null
        var quick: MyRecap? = null

        /**
         * 진행 막대 분모: 빠른 리캡이 센 글·댓글 수. 며칠 뒤 이어 채우면 기간 끝([to])이 늘어 그사이 쓴 줄까지 읽으므로
         * 빠른 리캡과 끝날이 같을 때만 쓴다(아니면 읽은 날짜로 어림한다).
         */
        fun expected(): Int? = quick?.takeIf { it.to == to }?.total
        /** 빠른 리캡 화면의 열쇠([MyRecapState.Loading.view]). */
        var view = 0
        val posts = RecapCursor()
        val comments = RecapCursor()
    }

    @Volatile private var session: Session? = null

    @JvmSync private fun set(runId: Int, next: MyRecapState) {
        if (runId == run) _state.value = next
    }

    /**
     * [recapRange] 기간(1월 1~10일엔 지난해)을 새로 만든다. 같은 계정으로 이미 만드는 중이면 무시한다(다른 계정이면 지난 것을 멈추고 새로).
     * [accountCounts]는 계정 전체 (글, 댓글) 수로, 달력을 못 받았을 때 진행 막대의 글·댓글 몫에만 쓴다.
     * [restart]면 읽는 중이어도 버리고 처음부터(테스트용, "리캡 새로 만들기"는 이제 [discard]로 처음 화면에 간다). 처음 상태를 거치지 않아 안드로이드 진행 알림이 끊기지 않는다.
     */
    @JvmSync
    fun start(
        cleaner: RecapGallog? = RecapHost.currentGallog(), today: LocalDate = recapToday(), accountCounts: Pair<Int, Int> = 0 to 0,
        restart: Boolean = false
    ) {
        val userId = cleaner?.getUserId().orEmpty()
        if (!restart) (_state.value as? MyRecapState.Loading)?.let { if (!it.guest && it.userId.equals(userId, ignoreCase = true)) return }
        drop()
        if (cleaner == null || userId.isBlank()) {
            set(run, MyRecapState.Failed(userId, "로그인한 뒤 다시 시도해 주세요"))
            return
        }
        val (from, to) = recapRange(today)
        val next = Session(cleaner, userId, from, to, recapPostWeight(accountCounts.first, accountCounts.second))
        session = next
        launch(next)
    }

    /**
     * 로그인 없이 [uid](식별코드)의 공개 갤로그로 만든다(사용자 2026-12-13). 앞서 로그인 없이 만든 리캡은 지운다(기기에 하나만).
     * 요청은 로그인 리캡과 같고 갤로그 첫 화면 한 번이 앞에 붙는다(닉네임·비공개 칸 확인). 같은 갤로그로 만드는 중이면 무시한다.
     */
    @JvmSync
    fun startGuest(uid: String, today: LocalDate = recapToday()) {
        (_state.value as? MyRecapState.Loading)?.let { if (it.guest && it.userId.equals(uid, ignoreCase = true)) return }
        drop()
        MyRecapStore.deleteGuest()
        val (from, to) = recapRange(today)
        val next = Session(guestCleaner(uid), uid, from, to, 0.5f, guest = true)
        session = next
        launch(next)
    }

    /** 빠른 리캡에서 "이어서 채우기"(그만 읽기·실패 뒤): 목록을 읽어 갤러리·자주 쓴 말·디시콘까지 채운다. 전에 멈춘 데가 있으면 거기부터. */
    @JvmSync
    fun detail(today: LocalDate = recapToday()) {
        val s = session ?: restoredSession(today) ?: return
        if (_state.value is MyRecapState.Loading || s.quick == null) return
        if (refreshRange(s, today)) launch(s) else if (s.guest) startGuest(s.userId, today) else start(s.cleaner, today)
    }

    /**
     * 파일에서 되살린 빠른 리캡에는 읽던 진행이 없어, "이어서 채우기"는 달력을 건너뛰고 목록을 처음부터 읽는다.
     * 지금 로그인한 계정의 것일 때만(아니면 null).
     */
    private fun restoredSession(today: LocalDate): Session? {
        val done = _state.value as? MyRecapState.Done ?: return null
        // 로그인 없이 만든 것은 파일에 남긴 닉네임으로 이어 읽는다(첫 화면은 다시 받지 않는다, 비공개로 바뀌었으면 목록이 알린다).
        if (done.guest) return if (done.recap.detailed) null else Session(guestCleaner(done.userId), done.userId, done.recap.from, done.recap.to, 0.5f,
            guest = true, nickname = done.recap.owner).apply {
            calendarTried = true
            quick = done.recap
            view = done.run
            session = this
        }
        val cleaner = RecapHost.currentGallog() ?: return null
        if (done.recap.detailed || !cleaner.getUserId().equals(done.userId, ignoreCase = true)) return null
        // 기간은 저장된 리캡 것으로 둔다: 그사이 해가 바뀌었으면 [refreshRange]가 새로 만들게 한다.
        return Session(cleaner, done.userId, done.recap.from, done.recap.to, 0.5f).apply {
            calendarTried = true
            quick = done.recap
            view = done.run
            session = this
        }
    }

    /** 실패 화면의 "이어서 다시 시도": 멈춘 쪽(글/댓글 목록, 몇 쪽)부터 이어 읽는다. 이어 읽을 것이 없으면 처음부터. */
    @JvmSync
    fun resume(accountCounts: Pair<Int, Int> = 0 to 0, today: LocalDate = recapToday()) {
        val s = session
        val failed = _state.value as? MyRecapState.Failed
        if (s == null || failed == null || !failed.canResume || !failed.userId.equals(s.userId, ignoreCase = true) || !refreshRange(s, today)) {
            if (failed?.guest == true) startGuest(failed.userId, today)
            else if (s?.guest == true) startGuest(s.userId, today)
            else start(s?.cleaner ?: RecapHost.currentGallog(), today, accountCounts)
        } else launch(s)
    }

    /**
     * 누른 날로 기간 끝을 다시 잡는다(빠른 리캡 며칠 뒤 "자세히 만들기"를 눌러도 그날까지). 끝이 바뀌면 읽던 목록은 처음부터
     * (이미 읽은 쪽에서 새 기간의 줄을 뺐으므로). 기간 자체가 바뀌었으면(1월 11일에 지난해 → 올해) false: 새로 만든다.
     */
    private fun refreshRange(s: Session, today: LocalDate): Boolean {
        val (from, to) = recapRange(today)
        if (from != s.from) return false
        if (to != s.to) {
            s.to = to
            s.posts.reset()
            s.comments.reset()
        }
        return true
    }

    /** "만들기 중단". 자세히 보기 중이면 읽은 데까지 남겨 두고 빠른 리캡으로 돌아간다(다시 누르면 이어서 읽는다). 그 밖엔 처음으로. */
    @JvmSync
    fun stop() {
        val s = session
        val quick = s?.quick
        if (s == null || quick == null || (_state.value as? MyRecapState.Loading)?.detail != true) return cancel()
        run++
        job?.cancel()
        _state.value = quickDone(s, quick, s.view, openSummary = true)
    }

    /**
     * 요약의 "그만 읽기": 빠른 리캡 뒤 목록을 읽는 중일 때만 [stop]. 확인 창이 떠 있는 사이 다 읽었으면 아무것도 하지 않는다
     * ([stop]은 그 밖의 상태에서 처음으로 돌아가 다 읽은 리캡까지 지운다).
     */
    @JvmSync
    fun stopFill() {
        if (recapCanStopFill(_state.value)) stop()
    }

    /** 실패 화면에서 빠른 리캡으로 돌아간다(자세히 보기가 멈췄을 때). */
    @JvmSync
    fun backToQuick() {
        val s = session ?: return
        val quick = s.quick ?: return
        run++
        _state.value = quickDone(s, quick, s.view, openSummary = true)
    }

    /** 빠른 리캡 결과. [view]는 화면 열쇠라 읽는 중 화면과 같게 준다(그만 읽어도 보던 요약·스위치가 그대로). */
    private fun quickDone(s: Session, quick: MyRecap, view: Int, openSummary: Boolean = false): MyRecapState.Done {
        // 남은 줄만 센다(멈췄다 다시 누르면 이미 읽은 만큼 짧다).
        val posts = if (s.posts.done) 0 else (quick.posts - s.posts.entries.size).coerceAtLeast(0)
        val comments = if (s.comments.done) 0 else (quick.comments - s.comments.entries.size).coerceAtLeast(0)
        return MyRecapState.Done(s.userId, quick, view, detailSeconds = recapEstimateSeconds(posts, comments) ?: 1, openSummary = openSummary)
    }

    private fun launch(s: Session) {
        val previous = job
        val runId = ++run
        set(runId, MyRecapState.Loading(s.userId, posts = !s.posts.done, reached = null, found = s.posts.entries.size + s.comments.entries.size,
            postWeight = s.postWeight, calendar = if (s.calendarTried) null else 0 to (s.to.month.number - s.from.month.number + 1),
            quick = s.quick, view = s.view, expected = s.expected(), guest = s.guest))
        job = scope.launch {
            // 앞 실행이 커서를 다 놓은 뒤에 읽는다(멈춘 직후 다시 눌러도 두 실행이 같은 커서를 만지지 않게).
            previous?.cancelAndJoin()
            val awake = AwakeHold().also { s.awake = it }
            try {
                // 읽는 동안 갤러리 종류 채우기·창으로 돌아올 때 새로고침은 쉰다(리캡 요청 사이에 끼어 느려지지 않게).
                RecapHost.reading { flow(runId, s) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // 취소를 뺀 모든 오류(메모리 부족 같은 Error 포함)는 실패 화면으로. 읽은 데까지는 커서에 남는다.
                fail(runId, s, e)
            } finally {
                awake.close()
            }
        }
    }

    private suspend fun flow(runId: Int, s: Session) {
        val cleaner = s.cleaner
        if (s.guest && s.nickname == null) {
            cleaner.appLog(LOG_TAG, "로그인 없이 리캡 시작 · ${s.from.year}년")
            s.stage = "첫 화면"
            s.nickname = readGuestHome(runId, s)
        }
        if (!s.calendarTried) {
            if (!s.guest) cleaner.appLog(LOG_TAG, "리캡 시작 · ${s.from.year}년")
            s.stage = "달력"
            // 달력이 막혀(403) 멈춰도 "이어서 다시 시도"는 달력을 건너뛰고 목록으로 간다.
            s.calendarMark = listMark.value
            val days = try { readCalendar(runId, s) } finally { s.calendarTried = true }
            val quick = days?.let { buildCalendarRecap(it, s.from, s.to).copy(owner = s.nickname) }
            if (recapShowsQuick(quick)) {
                // 빠른 리캡을 보여 주며 그대로 목록을 읽어 나머지를 채운다(Done을 거치지 않아 진행 알림·서비스가 이어진다).
                s.quick = quick
                s.view = runId
                save(runId, s.userId, quick!!, emptyMap())
                cleaner.appLog(LOG_TAG, "빠른 리캡 완료 · 글 ${quick!!.posts} · 댓글 ${quick.comments} · 이어서 채우기")
            } else {
                // 달력을 못 받았거나 모두 0(비공개 갤로그 등)이면 목록을 바로 읽는다(글이 정말 없으면 첫 쪽에서 끝나 금방이다).
                cleaner.appLog(LOG_TAG, if (days == null) "달력을 못 받아 목록을 읽어요" else "달력이 비어 목록을 읽어요")
            }
        } else cleaner.appLog(LOG_TAG, if (s.posts.page > 1 || s.comments.page > 1) "리캡 이어 읽기" else "리캡 자세히 보기 시작")
        val clock = EtaClock()
        val posts = readList(runId, s, s.posts, "posting", foundBefore = 0, clock)
        val comments = readList(runId, s, s.comments, "comment", foundBefore = posts.size, clock)
        // 받은 방명록은 달력에만 있어 빠른 리캡 것을 그대로 쓴다(달력을 못 받았으면 모름).
        val built = buildMyRecap(posts, comments, s.from, s.to).copy(guestbook = s.quick?.guestbook, owner = s.nickname)
        val (top, images) = dcconImages(runId, s, topDccons(comments.filter { it.date >= s.from && it.date <= s.to }, DCCON_CANDIDATES), built.firstComment?.dcconUrl)
        val recap = built.copy(topDccons = top)
        cleaner.appLog(LOG_TAG, "리캡 완료 · 글 ${recap.posts} · 댓글 ${recap.comments}")
        finish(runId, s, MyRecapState.Done(s.userId, recap, runId, dcconImages = images, afterQuick = s.quick != null))
    }

    /** 자세한 리캡이 끝나면 읽은 줄 전부를 들고 있을 까닭이 없어 읽기 진행을 버린다(새로 만들면 처음부터). */
    @JvmSync private fun finish(runId: Int, s: Session, done: MyRecapState.Done) {
        if (runId != run) return
        MyRecapStore.save(s.userId, done.recap, done.dcconImages)
        // 빠른 리캡 화면([Session.view])은 같은 실행 번호라, 새 번호로 바꿔 화면이 새 카드부터 다시 그려지게 한다(실행은 여기서 끝난다).
        _state.value = withKept(done.copy(run = ++run), merge = false)
        if (session === s) session = null
    }

    /** 빠른 리캡을 나오는 즉시 파일로(자세한 리캡이 나오면 [finish]가 덮어쓴다). 멈췄거나 새로 시작한 실행이면 쓰지 않는다. */
    @JvmSync private fun save(runId: Int, userId: String, recap: MyRecap, images: Map<String, ByteArray>) {
        if (runId == run) MyRecapStore.save(userId, recap, images)
    }

    private suspend fun fail(runId: Int, s: Session, e: Throwable) {
        val stop = e as? RecapStop
        val where = when (s.stage) {
            "글 목록" -> "글 목록 ${s.posts.page}쪽"
            "댓글 목록" -> "댓글 목록 ${s.comments.page}쪽"
            else -> s.stage
        }
        // 아이디·주소가 든 예외 글은 남기지 않고 종류만.
        runCatching { s.cleaner.appLog(LOG_TAG, "리캡 멈춤 · $where · ${stop?.reason ?: e::class.simpleName}") }
        // 목록을 못 받았으면 로그인이 풀렸는지 한 번 확인해 알맞은 말과 버튼을 고른다(막혔으면 더 두드리지 않는다).
        // 갤로그가 로그인 안 된 화면으로 왔는데 비공개가 아니면 그것만으로 로그인이 풀린 것이다.
        // 로그인 없이 읽는 중이면 로그인이 풀릴 일이 없다(로그인 확인 요청도 보내지 않는다).
        val sessionGone = !s.guest && stop != null && !stop.blocked && runCatching { s.cleaner.checkLoginSession() }.getOrNull() == false
        val expired = !s.guest && (sessionGone || (stop?.loggedOut == true && !stop.privateGallog))
        val message = stop?.notice ?: when {
            s.guest && stop?.privateGallog == true -> "갤로그가 비공개로 바뀌어 더 읽을 수 없어요. " +
                if (guestLoginPath) "내 갤로그면 로그인하거나 공개로 바꿔 주세요" else "공개로 바꾼 뒤 다시 시도해 주세요"
            expired -> "로그인이 풀려 갤로그를 읽을 수 없어요. 다시 로그인하면 바로 만들 수 있어요"
            stop?.privateGallog == true -> "갤로그가 비공개라 읽을 수 없어요. 갤로그 설정에서 공개로 바꾼 뒤 다시 시도해 주세요"
            stop?.blocked == true -> "디시가 잠시 요청을 막았어요. 한참 뒤에 이어서 다시 시도해 주세요"
            stop != null -> "디시가 응답하지 않아 멈췄어요. 읽은 데까지는 남겨 뒀어요"
            else -> "리캡을 만들다 문제가 생겼어요. 읽은 데까지는 남겨 뒀어요"
        }
        val atInput = stop?.notice != null
        // 손님 목록이 비공개로 바뀌었으면 이어 읽어도 같아 "다시 시도"(첫 화면부터: 어느 칸인지 다시 알린다)로.
        val dead = atInput || (s.guest && stop?.privateGallog == true)
        set(runId, MyRecapState.Failed(s.userId, message, loginExpired = expired, canResume = !expired && !dead, quick = s.quick,
            guest = s.guest, atInput = atInput, privateGallog = s.guest && stop?.privateGallog == true))
    }

    /**
     * 이 기기의 삭제·방명록, 또는 이 계정의 초고속 작업이 끝날 때까지(서버가 지우는 중인 글이 숫자에 섞이지 않게). 기다렸으면 true.
     * 기다리는 동안은 PC 잠자기 막기를 놓는다(캡챠를 기다리는 삭제 등은 그 작업이 알아서 잡는다).
     */
    private suspend fun awaitIdle(s: Session, onWait: () -> Unit): Boolean {
        val busy = combine(RecapHost.busy, fastBusy) { device, fast -> device || fast }
        if (!busy.first()) return false
        onWait()
        s.awake?.pause()
        try {
            // 기다리는 동안은 읽지 않으니 갤러리 종류 채우기·새로고침을 막지 않는다(초고속은 몇 시간일 수 있다).
            RecapHost.notReading { busy.first { !it } }
        } finally {
            s.awake?.resume()
        }
        return true
    }

    /**
     * 디시가 갤로그를 막았다: 다시 받기로 세지 않고 풀릴 때까지 쉬며 남은 분을 보인다(그동안 갤로그 요청 0). 읽은 데까지는 커서에 남는다.
     * 쉬고 나면 [last]로 되돌린다(부르는 쪽은 같은 쪽부터 다시 받는다).
     */
    private suspend fun rest(runId: Int, s: Session, last: () -> MyRecapState.Loading) {
        s.cleaner.appLog(LOG_TAG, "갤로그 막힘 · ${s.stage} · 풀리면 이어 읽어요")
        RecapHost.awaitGallogOpen { minutes -> set(runId, last().copy(gallogBlockedMinutes = minutes, etaSeconds = null)) }
        set(runId, last())
    }

    /**
     * 로그인 없이: 갤로그 첫 화면을 받아 닉네임을 돌려준다. 없는 식별코드(404)·비공개 칸이 있으면 입력 칸 아래 알릴 말과 함께 [RecapStop].
     * 못 받으면 달력처럼 짧게 다시 받고, 그래도 안 되면 [RecapStop](다시 시도). 막혔으면(403) 다시 두드리지 않는다.
     */
    private suspend fun readGuestHome(runId: Int, s: Session): String {
        val last = MyRecapState.Loading(s.userId, posts = true, reached = null, found = 0,
            calendar = 0 to (s.to.month.number - s.from.month.number + 1), guest = true)
        var attempt = 0
        while (true) {
            if (attempt > 0) delay(calendarRetryDelays[attempt - 1])
            val reply = s.cleaner.gallogHome()
            if (reply.notFound) throw RecapStop("없는 갤로그", notice = RECAP_GUEST_NOT_FOUND)
            if (reply.gallogBlocked) {
                rest(runId, s) { last }
                continue
            }
            if (reply.blocked) throw RecapStop(reply.failure ?: "403", blocked = true)
            val home = reply.html?.let(::parseRecapGuestHome)
            if (home != null) {
                recapGuestPrivateMessage(home, guestLoginPath)?.let { throw RecapStop("비공개 칸", privateGallog = true, notice = it) }
                return home.nickname
            }
            val reason = reply.failure ?: "읽을 수 없는 첫 화면"
            s.cleaner.appLog(LOG_TAG, "갤로그 첫 화면 못 받음 · $reason")
            if (attempt >= calendarRetryDelays.size) throw RecapStop(reason)
            attempt++
        }
    }

    /** 달력을 한 달씩(기간의 첫 달~끝 달) 읽는다. 못 받으면 null(목록 읽기로 넘어간다), 막혔으면(403) [RecapStop]. */
    private suspend fun readCalendar(runId: Int, s: Session): Map<LocalDate, RecapDay>? {
        val months = s.from.month.number..s.to.month.number
        val total = months.count()
        val days = HashMap<LocalDate, RecapDay>()
        for ((index, month) in months.withIndex()) {
            val last = MyRecapState.Loading(s.userId, posts = true, reached = null, found = days.values.sumOf { it.total },
                calendar = index to total, etaSeconds = ((total - index) * SECONDS_PER_PAGE).roundToLong(), guest = s.guest)
            set(runId, last)
            var attempt = 0
            while (true) {
                if (attempt > 0) delay(calendarRetryDelays[attempt - 1])
                if (awaitIdle(s) { set(runId, last.copy(waiting = true, etaSeconds = null)) }) set(runId, last)
                if (!s.cleaner.getUserId().equals(s.userId, ignoreCase = true)) throw RecapStop("계정 바뀜")
                val reply = s.cleaner.gallogCalendar(s.from.year, month)
                val parsed = reply.html?.let { parseRecapCalendar(it, s.from.year, month) }
                if (parsed != null) {
                    days += parsed
                    break
                }
                if (reply.gallogBlocked) {
                    rest(runId, s) { last }
                    continue
                }
                val reason = reply.failure ?: "읽을 수 없음"
                s.cleaner.appLog(LOG_TAG, "달력 ${month}월 못 받음 · $reason")
                if (reply.blocked) throw RecapStop(reason, blocked = true)
                if (attempt >= calendarRetryDelays.size) return null
                attempt++
            }
        }
        return days
    }

    private suspend fun readList(runId: Int, s: Session, cursor: RecapCursor, type: String, foundBefore: Int, clock: EtaClock): List<RecapEntry> {
        val posts = type == "posting"
        s.stage = if (posts) "글 목록" else "댓글 목록"
        var last = MyRecapState.Loading(s.userId, posts, reached = cursor.oldest, found = foundBefore + cursor.entries.size,
            postWeight = s.postWeight, expected = s.expected(), quick = s.quick, view = s.view, guest = s.guest)
        set(runId, last)
        // 기다린 시간이 속도에 섞이지 않게 기다린 뒤엔 처음부터 잰다.
        var waits = 0
        return readRecapEntries(
            s.from, s.to, cursor,
            fetch = { page ->
                // 로그인이 풀려 세션이 비었거나 다른 계정으로 바뀌었으면 더 읽지 않는다(빈 아이디 주소·남의 갤로그를 읽지 않게).
                if (!s.cleaner.getUserId().equals(s.userId, ignoreCase = true)) throw RecapStop("계정 바뀜")
                s.cleaner.readRecapList(type, page)
            },
            awaitIdle = {
                if (awaitIdle(s) { set(runId, last.copy(waiting = true, etaSeconds = null)) }) {
                    waits++
                    set(runId, last)
                }
            },
            retryDelays = retryDelays,
            awaitGallogOpen = {
                rest(runId, s) { last }
                waits++
            },
            onRetry = { attempt, reason ->
                if (attempt != null) {
                    s.cleaner.appLog(LOG_TAG, "${if (posts) "글" else "댓글"} 목록 ${cursor.page}쪽 못 받음 · $reason · ${attempt}번째 다시 받기 전")
                    set(runId, last.copy(retrying = true, etaSeconds = null))
                } else {
                    waits++
                    set(runId, last)
                }
            },
            onPage = { _, oldest, found ->
                val next = last.copy(reached = oldest, found = foundBefore + found)
                last = next.copy(etaSeconds = oldest?.let { clock.estimate(waits, recapProgress(next, s.from, s.to)) })
                set(runId, last)
            },
            listMark = { listMark.value },
            expectedRows = s.quick?.let { if (posts) it.posts else it.comments },
            calendarFresh = s.calendarMark == listMark.value
        )
    }

    /**
     * 많이 쓴 디시콘 후보([candidates], [DCCON_CANDIDATES]개까지) 그림을 받아 같은 그림끼리 합친 3위까지와 그 그림([mergeSameDccons]).
     * 못 받은 것은 그림 없이 순위에 남고, 1위를 못 받으면 화면이 그 카드를 뺀다. [firstComment]는 첫 댓글 디시콘(후보에 없으면 하나 더 받는다).
     */
    private suspend fun dcconImages(
        runId: Int, s: Session, candidates: List<Pair<String, Int>>, firstComment: String?
    ): Pair<List<Pair<String, Int>>, Map<String, ByteArray>> {
        val images = HashMap<String, ByteArray>()
        val loading = _state.value as? MyRecapState.Loading
        for (url in candidates.map { it.first } + listOfNotNull(firstComment?.takeIf { f -> candidates.none { it.first == f } })) {
            val path = dcconPath(url) ?: continue
            delay(pageDelayMillis)
            if (loading != null && awaitIdle(s) { set(runId, loading.copy(waiting = true, etaSeconds = null)) }) set(runId, loading)
            s.cleaner.dcconImage(path)?.let { images[url] = it }
        }
        val top = mergeSameDccons(candidates, images)
        return top to (top.map { it.first } + listOfNotNull(firstComment)).mapNotNull { url -> images[url]?.let { url to it } }.toMap()
    }

    /** 만들던 것을 멈추고 처음으로(읽은 것도 버린다). */
    @JvmSync
    fun cancel() {
        drop()
        _state.value = MyRecapState.Idle
    }

    /**
     * 도는 실행과 읽기 진행을 버린다(상태는 부르는 쪽이 정한다). [job]은 비우지 않는다: 다음 실행이 그것을 끝까지 기다린 뒤
     * 첫 요청을 보내, 이미 나간 갤로그 요청과 새 달력 요청이 겹치지 않는다(디시 요청은 한 번에 하나, 0.9초 간격).
     */
    private fun drop() {
        run++
        job?.cancel()
        session = null
    }

    /** 로그아웃할 때 결과까지 지운다(이 기기에 저장한 모든 계정의 리캡 파일도). */
    @JvmSync
    fun clear() {
        cancel()
        MyRecapStore.deleteAll()
    }

    /**
     * "리캡 새로 만들기"를 확인했을 때: 읽는 중이면 멈추고, 결과와 이 계정의 파일을 지워 처음 화면으로 돌아간다
     * (바로 다시 읽지 않는다, 사용자 2026-12-11).
     */
    @JvmSync
    fun discard(userId: String) {
        val guest = _state.value.guest
        cancel()
        // 이 기기에 남겨 둔 것은 그대로(직접 남긴 것이라 지우기는 목록에서만, 다시 만든 숫자로 바꾸는 것도 직접).
        if (guest) MyRecapStore.deleteGuest() else MyRecapStore.delete(userId)
    }

    /**
     * 로그인 전 리캡 화면을 열 때: 아무것도 없으면 로그인 없이 만든 리캡을 되살린다(다른 기간의 것이면 지운다).
     * [onlyFor]가 있으면 그 갤로그의 것만(사파리는 지금 보는 갤로그가 입구라 다른 갤로그의 리캡을 띄우지 않는다, 지우지는 않음).
     */
    @JvmSync
    fun restoreGuest(today: LocalDate = recapToday(), onlyFor: String? = null) {
        if (_state.value != MyRecapState.Idle) return
        val saved = MyRecapStore.loadGuest() ?: return
        if (onlyFor != null && !saved.userId.equals(onlyFor, ignoreCase = true)) return
        if (saved.recap.from != recapRange(today).first) return MyRecapStore.deleteGuest()
        _state.value = restoredDone(saved)
    }

    /**
     * 앱이 새로 켜져 아무것도 없을 때 [userId]의 저장된 리캡을 되살린다(빠른 리캡만 있으면 빠른 리캡 화면, 요약부터).
     * 다른 기간(해가 바뀜)의 것이거나 깨진 파일이면 지운다.
     */
    @JvmSync
    fun restore(userId: String, today: LocalDate = recapToday()) {
        if (_state.value != MyRecapState.Idle) return
        val saved = MyRecapStore.load(userId) ?: return
        // 1월 초에 12월 중순까지 만든 리캡도 지우지 않고 되살린다(기간 줄·"N일 중"이 저장된 끝날로 나온다, 사용자 확인 전).
        if (saved.recap.from != recapRange(today).first) return MyRecapStore.delete(userId)
        _state.value = restoredDone(saved)
    }

    /**
     * 다시 로그인했을 때: 다른 계정의 리캡이면 지운다. 같은 계정이어도 "로그인이 풀렸어요" 실패는 이제 맞지 않아 지운다
     * (다시 만들 수 있게 처음 화면으로). 아이디를 모르면 그대로 둔다.
     */
    @JvmSync
    fun keepOnlyFor(userId: String) {
        if (userId.isBlank()) return
        // 로그인하면 로그인 없이 만든 리캡은 만드는 중이든 결과든 지운다(사용자 2026-12-13).
        MyRecapStore.deleteGuest()
        if (_state.value.guest) return cancel()
        val s = _state.value
        val owner = when (s) {
            is MyRecapState.Loading -> s.userId
            is MyRecapState.Done -> s.userId
            is MyRecapState.Failed -> s.userId
            MyRecapState.Idle -> return
        }
        if (!owner.equals(userId, ignoreCase = true) || (s as? MyRecapState.Failed)?.loginExpired == true) cancel()
    }

    /** 저장된 리캡의 결과 화면(남긴 다른 계정과 합쳐 보고 있었으면 합친 것으로, 빠른 리캡만 있으면 요약부터). */
    private fun restoredDone(saved: SavedRecap): MyRecapState.Done {
        val r = saved.recap
        return withKept(MyRecapState.Done(saved.userId, r, ++run, dcconImages = saved.dcconImages, openSummary = !r.detailed,
            detailSeconds = if (r.detailed) null else recapEstimateSeconds(r.posts, r.comments) ?: 1), merge = saved.merged)
    }

    /**
     * [done]에 이 기기의 남긴 리캡을 채운다: 다른 계정 목록, 이 계정을 남겼는지, [merge]면 다른 계정 전부와 합친 숫자.
     * 로그인 없이 만든 것·빠른 리캡은 합치지 않는다.
     */
    private fun withKept(done: MyRecapState.Done, merge: Boolean, today: LocalDate = recapToday()): MyRecapState.Done {
        if (done.guest || !done.own.detailed) return done.copy(recap = done.own, merged = emptyList(), others = emptyList(), kept = false, keptStale = false, keptCopy = null)
        val all = KeptRecaps.all(today)
        val others = all.filterNot { it.userId.equals(done.userId, ignoreCase = true) }
        val mine = all.firstOrNull { it.userId.equals(done.userId, ignoreCase = true) }?.recap
        val merged = if (merge) others else emptyList()
        return done.copy(recap = if (merged.isEmpty()) done.own else mergeRecaps(done.own.trimmed(), merged.map { it.recap }),
            merged = merged, others = others, kept = all.size != others.size,
            // 글·댓글 수가 달라졌을 때만(다른 날 다시 만들면 끝날·쉰 기간만 달라 늘 "달라요"가 되지 않게).
            keptStale = mine != null && (mine.posts != done.own.posts || mine.comments != done.own.comments), keptCopy = mine)
    }

    /** 지금 계정 리캡을 이 기기에 남겨 둔다([nickname]은 다른 계정 화면의 목록 이름). 남기지 못했으면(가득 참·쓰기 실패) false. */
    @JvmSync
    fun keepThis(nickname: String): Boolean {
        val done = _state.value as? MyRecapState.Done ?: return false
        if (!KeptRecaps.keep(done.userId, nickname, done.own)) return false
        val next = withKept(done, merge = done.merged.isNotEmpty()).copy(openSummary = true)
        _state.value = next
        // 써졌어도 다시 읽을 때 걸러졌으면(기간이 막 끝남 등) 남지 않은 것.
        return next.kept && !next.keptStale
    }

    /** 남겨 둔 리캡 하나를 지운다(지금 계정이든 다른 계정이든). 합쳐 보던 계정이면 합친 숫자에서도 빠진다. */
    @JvmSync
    fun unkeep(userId: String) {
        KeptRecaps.unkeep(userId)
        val done = _state.value as? MyRecapState.Done ?: return
        val next = withKept(done, merge = done.merged.isNotEmpty()).copy(openSummary = true)
        // 합칠 계정이 하나도 안 남으면 다시 켤 때도 이 계정만 보이게.
        if (done.merged.isNotEmpty() && next.merged.isEmpty()) MyRecapStore.save(done.userId, done.own, done.dcconImages, merged = false)
        _state.value = next
    }

    /** 남겨 둔 다른 계정 리캡과 합쳐 보기 / 이 계정만 보기. 다시 켜도 그대로 보이게 파일에 적는다. */
    @JvmSync
    fun showMerged(on: Boolean) {
        val done = _state.value as? MyRecapState.Done ?: return
        if (done.guest || !done.own.detailed) return
        MyRecapStore.save(done.userId, done.own, done.dcconImages, merged = on)
        _state.value = withKept(done, merge = on).copy(openSummary = true)
    }

    /** 테스트용: 상태를 바로 넣는다. */
    internal fun setStateForTest(state: MyRecapState) { run++; _state.value = state }
}

/** 한 번의 리캡 실행이 잡는 PC 잠자기 막기. 다른 작업을 기다리는 동안은 [pause]로 놓고 [resume]으로 다시 잡는다. */
internal class AwakeHold {
    private var hold: AutoCloseable? = RecapHost.keepAwake()

    @JvmSync fun pause() {
        hold?.close()
        hold = null
    }

    @JvmSync fun resume() {
        if (hold == null) hold = RecapHost.keepAwake()
    }

    @JvmSync fun close() = pause()
}

/**
 * 진행 막대(0~1). 달력을 읽는 중이면 읽은 달 ÷ 모든 달. 달력으로 기간 안 글·댓글 수([MyRecapState.Loading.expected])를 알면
 * 읽은 줄 ÷ 그 수(활동이 몰린 사람도 고르게 간다, 다 읽기 전엔 99%까지).
 * 모르면 날짜로: 글 목록이 앞 [MyRecapState.Loading.postWeight]만큼, 댓글 목록이 나머지, 각 목록 안에서는 [to]부터 [from]까지 내려온 만큼.
 */
internal fun recapProgress(state: MyRecapState.Loading, from: LocalDate, to: LocalDate): Float {
    state.calendar?.let { (done, total) -> return if (total <= 0) 0f else done.toFloat() / total }
    state.expected?.takeIf { it > 0 }?.let { return (state.found.toFloat() / it).coerceIn(0f, 0.99f) }
    val span = from.daysUntil(to).coerceAtLeast(1)
    val within = state.reached?.let { it.daysUntil(to).toFloat() / span }?.coerceIn(0f, 1f) ?: 0f
    val w = state.postWeight
    return if (state.posts) within * w else w + within * (1 - w)
}

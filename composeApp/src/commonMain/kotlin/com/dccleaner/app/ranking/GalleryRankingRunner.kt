package com.dccleaner.app.ranking

import com.dccleaner.app.network.CommentListPace
import com.dccleaner.app.remote.fetchCommentListPace
import com.dccleaner.app.util.JvmSync
import com.dccleaner.app.util.isOutOfMemory
import com.dccleaner.app.runtime.ResultFiles
import com.dccleaner.app.runtime.deleteEngineDispatcher
import com.dccleaner.app.runtime.lockOn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.datetime.LocalDate
import kotlin.concurrent.Volatile
import kotlin.math.roundToLong

/** 몇 시간 도는 수집 중 잠들지 않게 잡는다(앱은 PC 잠자기 막기, 아이폰 사파리는 화면 켜 두기). 닫으면 푼다. */
internal expect fun holdRankingAwake(): AutoCloseable

/** 몇 위까지 보일지는 결과 화면에서 정하니, 요청에는 없고 모든 사람을 집계해 둔다. */
data class GalleryRankingRequest(val input: String, val period: RankingPeriod, val dates: ClosedRange<LocalDate>)

sealed interface GalleryRankingState {
    data object Idle : GalleryRankingState
    data class Running(val request: GalleryRankingRequest, val galleryName: String?, val progress: CrawlProgress) : GalleryRankingState
    data class Done(val request: GalleryRankingRequest, val result: GalleryRankingResult) : GalleryRankingState
    /** [badInput]이면 주소·ID 문제라 화면은 다시 시도 대신 주소 칸에 알린다. */
    data class Failed(val request: GalleryRankingRequest, val message: String, val badInput: Boolean = false) : GalleryRankingState
}

/**
 * 화면과 상관없이 앱 프로세스 안에서 돈다. 다른 탭으로 가거나 화면을 내려도 계속 만들고,
 * 안드로이드는 [GalleryRankingState.Running] 동안 포그라운드 서비스가 프로세스를 붙잡는다.
 */
object GalleryRankingRunner {
    private val scope = CoroutineScope(SupervisorJob() + deleteEngineDispatcher)
    /** 테스트는 가짜 디시 서버를 붙인 크롤러로 바꿔 끼운다. */
    internal var crawler = GalleryRankingCrawler(defaultRankingHttp(), fetchPace = ::fetchCommentListPace)
    private var job: Job? = null
    @Volatile private var commentsJob: Job? = null
    @Volatile private var skipping = false
    private val _state = MutableStateFlow<GalleryRankingState>(GalleryRankingState.Idle)
    val state: StateFlow<GalleryRankingState> = _state.asStateFlow()
    /** 상태 확인과 결과 파일 쓰기·지우기를 한 번에 한다(닫은 결과가 늦게 쓰여 되살아나지 않게). */
    private val fileLock = Any()

    fun start(request: GalleryRankingRequest): Boolean {
        if (_state.value is GalleryRankingState.Running) return false
        commentsJob = null
        skipping = false
        // 지난 결과 파일은 새 결과가 나올 때 바꾼다. 도중에 프로세스가 죽어도 다시 켜면 지난 결과가 남아 있게.
        _state.value = GalleryRankingState.Running(request, null, CrawlProgress(CrawlProgress.Stage.RESOLVING))
        // 연간처럼 몇 시간 걸리는 수집 중에 PC가 잠들지 않게 한다. 취소·실패에도 use가 닫는다.
        job = scope.launch {
            holdRankingAwake().use {
                val outcome = try {
                    GalleryRankingState.Done(request, build(request))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: GalleryRankingException) {
                    GalleryRankingState.Failed(request, e.message.orEmpty(), e.badInput)
                } catch (e: Throwable) {
                    // 메모리 부족 같은 Error도 실패로 끝낸다(놓치면 안드로이드는 같이 돌던 삭제·방명록까지 앱째 꺼진다).
                    GalleryRankingState.Failed(request, "잠시 후 다시 시도해 주세요")
                }
                // 안드로이드는 끝나면 서비스가 내려가 프로세스가 곧 정리될 수 있어, 완성 상태로 바꾸기 전에 파일에 먼저 둔다.
                // 글자로 바꾸다 실패해도(아주 큰 연간 결과의 메모리 부족 등) 결과 화면은 보여 준다(파일만 건너뜀).
                val saved = (outcome as? GalleryRankingState.Done)?.let { runCatching { GalleryRankingStore.encode(it) }.getOrNull() }
                lockOn(fileLock) {
                    val current = _state.value.let { it is GalleryRankingState.Running && it.request === request }
                    // 실패했거나 글자로 못 바꿨으면 지난 결과를 지운다(다시 켰을 때 실패 대신 지난 결과가 뜨지 않게).
                    if (current) if (saved != null) ResultFiles.write(GalleryRankingStore.FILE, saved) else ResultFiles.delete(GalleryRankingStore.FILE)
                    // 취소 뒤 새로 시작했다면 이전 작업의 결과로 덮어쓰지 않는다.
                    replaceIfCurrent(request) { outcome }
                }
            }
        }
        return true
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.value = GalleryRankingState.Idle
        forgetSaved()
    }

    /** 댓글 모으기를 멈추고 글로만 결과를 만든다. 댓글을 모으는 중이 아니면 아무 일도 없다. */
    fun skipComments() {
        val running = _state.value as? GalleryRankingState.Running ?: return
        val comments = commentsJob
        // 댓글을 이미 다 받아 일꾼이 끝났으면 건너뛸 게 없다. 화면은 다 받은 뒤 버튼을 숨긴다.
        if (running.progress.stage != CrawlProgress.Stage.COMMENTS || comments == null || !comments.isActive) return
        // 표시를 먼저 켠다. 멈추기 직전에 끝난 일꾼이 진행을 알려도 publish가 이 값을 이어 받는다.
        skipping = true
        comments.cancel()
        _state.update {
            if (it is GalleryRankingState.Running && it.progress.stage == CrawlProgress.Stage.COMMENTS)
                it.copy(progress = it.progress.copy(skipping = true, etaSeconds = null)) else it
        }
    }

    /** 결과를 닫고 새로 만들 수 있게 한다. 닫은 결과는 파일에서도 지운다. */
    fun reset() {
        if (_state.value is GalleryRankingState.Running) return
        _state.value = GalleryRankingState.Idle
        forgetSaved()
    }

    /** 앱이 새로 켜져 비어 있을 때 되살릴 결과 파일이 있는지. */
    fun hasSaved(): Boolean = ResultFiles.exists(GalleryRankingStore.FILE)

    /**
     * 비어 있으면(앱이 새로 켜짐) 저장해 둔 마지막 결과를 완성 상태로 되살린다. 깨졌거나 지금 판이 못 읽는 꼴이면 지운다.
     * 파일을 읽고 푸느라 느릴 수 있어 화면 스레드 밖에서 부른다.
     */
    fun restoreSaved() {
        if (_state.value != GalleryRankingState.Idle) return
        val text = ResultFiles.read(GalleryRankingStore.FILE) ?: return
        // 메모리가 모자라 못 읽은 건 깨진 파일이 아니라 지우지 않는다.
        val done = try { GalleryRankingStore.decode(text) } catch (e: Throwable) { if (e.isOutOfMemory()) return else throw e }
        lockOn(fileLock) {
            // 읽는 사이 로그아웃·새로 만들기로 지워졌거나 새로 시작했으면 되살리지 않는다.
            if (_state.value != GalleryRankingState.Idle || !hasSaved()) return
            if (done == null) ResultFiles.delete(GalleryRankingStore.FILE) else _state.compareAndSet(GalleryRankingState.Idle, done)
        }
    }

    private fun forgetSaved() = lockOn(fileLock) { ResultFiles.delete(GalleryRankingStore.FILE) }

    /**
     * 지금 [request]를 만드는 중일 때만 상태를 바꾼다. 같은 내용으로 다시 시작해도 구분되도록 요청 객체 자체로 비교하고,
     * 댓글을 여러 스레드가 동시에 모아 확인과 쓰기를 한 번에(update) 한다.
     */
    private fun replaceIfCurrent(request: GalleryRankingRequest, next: () -> GalleryRankingState) =
        _state.update { if (it is GalleryRankingState.Running && it.request === request) next() else it }

    private suspend fun build(request: GalleryRankingRequest): GalleryRankingResult {
        val gallery = crawler.resolve(request.input)
        val eta = TotalEtaClock()
        fun publish(progress: CrawlProgress) {
            val etaSeconds = eta.estimate(progress)
            // 건너뛰기 여부는 쓰는 순간에 다시 본다. 그새 건너뛰기가 상태를 바꿨으면 update가 다시 돌며 새 값을 읽는다.
            replaceIfCurrent(request) {
                GalleryRankingState.Running(request, gallery.name,
                    if (skipping) progress.copy(skipping = true) else progress.copy(etaSeconds = etaSeconds))
            }
        }
        publish(CrawlProgress(CrawlProgress.Stage.POSTS))
        val dates = request.dates
        val defaultNick = crawler.defaultNick(gallery)
        // 글·댓글 원본은 받는 대로 집계에 넘기고 버린다. 한 달치(수십만 개)를 쌓아 두면 휴대폰 메모리가 모자라 앱이 죽는다.
        // 댓글을 건너뛰면 같은 집계에서 글만으로 센 값으로 만든다(사람마다 글 몫을 따로 들고 있다).
        val acc = GalleryRankingAggregator.Accumulator(dates, setOfNotNull(defaultNick))
        val targets = CommentTargets()
        // 글 목록을 읽는 동안 이미 읽은 글의 댓글을 함께 받는다. 동시 요청은 목록·댓글 합쳐 한 한도 안에서.
        val limit = Semaphore(GalleryRankingCrawler.REQUEST_LIMIT)
        // 건너뛰기는 댓글 일꾼들만 멈춘다(목록을 다 읽은 뒤에만 보인다). 전체 취소(cancel)는 이 범위에서 그대로 던져진다.
        // 건너뛰기를 누른 뒤 일꾼이 마침 다 끝났어도, 화면이 '건너뛰었어요'라 했으니 글로만 만든다.
        // 받는 동안 기다리지 않는다: 그사이는 지금 속도로 받다가, 오면 바꾼다. 밖의 scope라 서버가 느려도 랭킹 끝이 늦어지지 않는다.
        scope.launch { runCatching { crawler.updatePace() } }
        coroutineScope {
            val comments = launch { crawler.collectComments(gallery, targets, acc::addComment, ::publish, limit) }
            commentsJob = comments
            crawler.collectPosts(gallery, dates, targets, acc::addPost, ::publish, limit)
            publish(targets.progress())
            comments.join()
        }
        val skipped = skipping
        commentsJob = null
        val result = acc.result(gallery, request.period, Int.MAX_VALUE, skipComments = skipped)
        // 시간순에 활동한 모든 사람이 있다.
        // 대문은 함께 넣기에서 켜야 그리지만, 받기는 아이콘과 함께 한 번만 해 둔다. 못 받으면 대문 없이 그린다.
        val cover = gallery.coverUrl.takeIf(String::isNotEmpty)?.let { crawler.fetchIcons(listOf(it))[it] }
        return result.copy(icons = crawler.fetchIcons(result.byTime.map { it.iconUrl }), cover = cover,
            commentsMissing = !skipped && targets.missedPages > 0)
    }
}

/** 남은 시간 어림에 쓰는 진행 한 순간. [seconds]는 아무 기준에서 잰 초. */
internal class EtaSample(val seconds: Double, val listFraction: Float, val listPages: Int, val commentsDone: Int, val commentsTotal: Int)

/** 어림을 시작하기 전 최소 시간(초)·읽은 목록 쪽 수·목록 진행률. 이보다 이르면 숫자가 크게 흔들린다. */
private const val ETA_MIN_SECONDS = 5.0
private const val ETA_MIN_LIST_PAGES = 3
private const val ETA_MIN_LIST_FRACTION = 0.01f

/**
 * 글·댓글을 다 모을 때까지 남은 시간(초). 목록을 읽는 동안 댓글도 함께 받으니 둘 중 늦게 끝나는 쪽이 다 끝나는 시간이다.
 * - 목록: [start]부터 지금까지의 목록 진행 속도로 남은 진행률을 나눈다.
 * - 댓글: 지금까지 읽은 목록 쪽당 생긴 댓글 쪽 × 남은 목록 쪽(같은 속도로 어림) + 생겼지만 아직 안 받은 댓글 쪽을 댓글 받는 속도로 나눈다.
 * 댓글 속도는 [start]부터 잰다. 목록을 다 읽은 뒤([listDone])엔 받을 쪽이 쌓여 있어 빨라질 수 있으니(상한은 앱 전체 속도 CommentListPace), 그 뒤로 10초가 지나면 [commentsFrom]부터 잰다.
 * 너무 이르거나 속도를 아직 모르면 null.
 */
internal fun totalEtaSeconds(start: EtaSample, now: EtaSample, listDone: Boolean, commentsFrom: EtaSample? = null): Long? {
    val elapsed = now.seconds - start.seconds
    if (elapsed < ETA_MIN_SECONDS) return null
    var listLeft = 0.0
    var futureComments = 0.0
    if (!listDone) {
        val moved = now.listFraction - start.listFraction
        val pagesMoved = now.listPages - start.listPages
        if (moved < ETA_MIN_LIST_FRACTION || pagesMoved < ETA_MIN_LIST_PAGES) return null
        val left = (1 - now.listFraction).coerceAtLeast(0f)
        listLeft = elapsed * left / moved
        futureComments = now.commentsTotal.toDouble() / now.listPages * (pagesMoved * left / moved)
    }
    val commentsLeft = (now.commentsTotal - now.commentsDone).coerceAtLeast(0) + futureComments
    if (commentsLeft <= 0) return listLeft.roundToLong()
    val from = commentsFrom?.takeIf { listDone && now.seconds - it.seconds >= ETA_MIN_SECONDS * 2 } ?: start
    val rate = (now.commentsDone - from.commentsDone) / (now.seconds - from.seconds)
    if (rate <= 0) return null
    return maxOf(listLeft, commentsLeft / rate).roundToLong()
}

/**
 * 갤창랭킹 진행마다 [totalEtaSeconds]로 다 끝나기까지 남은 시간을 어림한다. 글 목록을 한 장이라도 받은 뒤부터 잰다
 * (시작 직후 빈 진행(0)이나 시작 페이지 찾기를 기준으로 잡으면 오늘이 낀 기간이 다시 짧게 나온다).
 * 3단계(남은 댓글)로 넘어가도 기준을 그대로 이어 숫자가 끊기지 않는다. 댓글은 여러 일꾼이 동시에 부르므로 잠근다.
 */
internal class TotalEtaClock(private val now: () -> Long = ::crawlNanos) {
    private var start: EtaSample? = null
    private var commentsFrom: EtaSample? = null
    private var last: EtaSample? = null

    @JvmSync fun estimate(progress: CrawlProgress): Long? {
        val sample = EtaSample(now() / 1_000_000_000.0, progress.listFraction, progress.listPages,
            progress.commentRequestsDone, progress.commentRequestsTotal)
        // 디시가 막아 한참(막히면 1분은 쉰다) 멈췄다 이어지면 그 뒤로는 느리게 받으니, 앞의 빠른 속도를 섞지 않고 새로 잰다.
        if (last.let { it != null && sample.seconds - it.seconds >= CommentListPace.BLOCK_PAUSE_MILLIS / 2_000 }) { start = null; commentsFrom = null }
        last = sample
        val listDone = when (progress.stage) {
            CrawlProgress.Stage.POSTS -> if (progress.seeking || progress.reachedDate == null) return null else false
            CrawlProgress.Stage.COMMENTS -> true.also { if (commentsFrom == null) commentsFrom = sample }
            CrawlProgress.Stage.RESOLVING -> return null
        }
        return totalEtaSeconds(start ?: sample.also { start = it }, sample, listDone, commentsFrom)
    }
}

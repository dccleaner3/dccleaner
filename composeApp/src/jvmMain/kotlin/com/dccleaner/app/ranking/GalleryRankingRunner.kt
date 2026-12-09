package com.dccleaner.app.ranking

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate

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
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** 테스트는 가짜 디시 서버를 붙인 크롤러로 바꿔 끼운다. */
    internal var crawler = GalleryRankingCrawler()
    private var job: Job? = null
    @Volatile private var commentsJob: Job? = null
    @Volatile private var skipping = false
    private val _state = MutableStateFlow<GalleryRankingState>(GalleryRankingState.Idle)
    val state: StateFlow<GalleryRankingState> = _state.asStateFlow()

    fun start(request: GalleryRankingRequest): Boolean {
        if (_state.value is GalleryRankingState.Running) return false
        commentsJob = null
        skipping = false
        _state.value = GalleryRankingState.Running(request, null, CrawlProgress(CrawlProgress.Stage.RESOLVING))
        job = scope.launch {
            val outcome = try {
                GalleryRankingState.Done(request, build(request))
            } catch (e: CancellationException) {
                throw e
            } catch (e: GalleryRankingException) {
                GalleryRankingState.Failed(request, e.message.orEmpty(), e.badInput)
            } catch (e: Exception) {
                GalleryRankingState.Failed(request, "잠시 후 다시 시도해 주세요")
            }
            // 취소 뒤 새로 시작했다면 이전 작업의 결과로 덮어쓰지 않는다.
            replaceIfCurrent(request) { outcome }
        }
        return true
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.value = GalleryRankingState.Idle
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

    /** 결과를 닫고 새로 만들 수 있게 한다. */
    fun reset() {
        if (_state.value !is GalleryRankingState.Running) _state.value = GalleryRankingState.Idle
    }

    /**
     * 지금 [request]를 만드는 중일 때만 상태를 바꾼다. 같은 내용으로 다시 시작해도 구분되도록 요청 객체 자체로 비교하고,
     * 댓글을 여러 스레드가 동시에 모아 확인과 쓰기를 한 번에(update) 한다.
     */
    private fun replaceIfCurrent(request: GalleryRankingRequest, next: () -> GalleryRankingState) =
        _state.update { if (it is GalleryRankingState.Running && it.request === request) next() else it }

    private suspend fun build(request: GalleryRankingRequest): GalleryRankingResult {
        val gallery = crawler.resolve(request.input)
        val eta = EtaClock()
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
        val acc = GalleryRankingAggregator.Accumulator(dates, setOfNotNull(defaultNick))
        // 댓글을 건너뛰면 글만 더한 집계로 만든다. 사람마다 활동 시각 숫자만 남아 한 벌 더 둬도 가볍다.
        val postsOnly = GalleryRankingAggregator.Accumulator(dates, setOfNotNull(defaultNick), galleryWide = false)
        var postCount = 0
        val targets = crawler.collectPosts(gallery, dates, { postCount++; acc.addPost(it); postsOnly.addPost(it) }, ::publish)
        // 건너뛰기는 댓글 일꾼들만 멈춘다. 전체 취소(cancel)는 이 join에서 그대로 던져진다.
        // 일꾼이 첫 진행을 알리기 전에 commentsJob이 잡혀 있게 늦게 시작한다(join이 시작시킨다).
        // 건너뛰기를 누른 뒤 일꾼이 마침 다 끝났어도, 화면이 '건너뛰었어요'라 했으니 글로만 만든다.
        coroutineScope {
            val comments = launch(start = CoroutineStart.LAZY) {
                crawler.collectComments(gallery, targets, postCount, acc::addComment, ::publish)
            }
            commentsJob = comments
            comments.join()
        }
        val skipped = skipping
        commentsJob = null
        // 인기글·키워드는 글만으로 세서 원래 집계에서 빌린다(같은 표를 두 벌 들지 않게).
        val result = if (skipped) postsOnly.result(gallery, request.period, Int.MAX_VALUE)
            .copy(commentsSkipped = true, popular = acc.popularPosts(), keywords = acc.topKeywords())
            else acc.result(gallery, request.period, Int.MAX_VALUE)
        // 시간순에 활동한 모든 사람이 있다.
        // 대문은 함께 넣기에서 켜야 그리지만, 받기는 아이콘과 함께 한 번만 해 둔다. 못 받으면 대문 없이 그린다.
        val cover = gallery.coverUrl.takeIf(String::isNotEmpty)?.let { crawler.fetchIcons(listOf(it))[it] }
        return result.copy(icons = crawler.fetchIcons(result.byTime.map { it.iconUrl }), cover = cover)
    }
}

/**
 * 단계마다 처음 받은 진행률부터 지금까지의 속도로 남은 시간을 어림한다. 단계(또는 시작 페이지 찾기)가 바뀌면 처음부터 잰다.
 * 처음 진행률을 기준으로 삼는 건, 오늘이 낀 기간은 글 목록 첫 장부터 아직 오지 않은 시간만큼 진행률이 앞서 있어서다.
 * 너무 이르면(5초 전, 1% 전) 숫자가 크게 흔들려 null로 둔다. 댓글은 여러 일꾼이 동시에 부르므로 잠근다.
 */
internal class EtaClock(private val now: () -> Long = System::nanoTime) {
    private var key: Any? = null
    private var startedAt = 0L
    private var startFraction: Float? = null

    @Synchronized fun estimate(progress: CrawlProgress): Long? {
        val fraction = when {
            // 글 목록을 한 장이라도 받은 뒤부터 잰다. 시작 직후 알리는 빈 진행(0)을 기준으로 잡으면 오늘이 낀 기간이 다시 짧게 나온다.
            progress.stage == CrawlProgress.Stage.POSTS && !progress.seeking && progress.reachedDate != null -> progress.listFraction
            progress.stage == CrawlProgress.Stage.COMMENTS && progress.commentRequestsTotal > 0 ->
                progress.commentRequestsDone.toFloat() / progress.commentRequestsTotal
            else -> return null
        }
        return estimate(progress.stage to progress.seeking, fraction)
    }

    /** [stageKey]가 바뀌면 처음부터 잰다. 내 디시 리캡도 이것으로 남은 시간을 어림한다. */
    @Synchronized fun estimate(stageKey: Any, rawFraction: Float): Long? {
        if (stageKey != key) {
            key = stageKey
            startFraction = null
        }
        val fraction = rawFraction.coerceIn(0f, 1f)
        val from = startFraction ?: fraction.also { startFraction = it; startedAt = now() }
        val elapsed = (now() - startedAt) / 1_000_000_000.0
        val done = fraction - from
        if (elapsed < 5 || done < 0.01f) return null
        return Math.round(elapsed * (1 - fraction) / done)
    }
}

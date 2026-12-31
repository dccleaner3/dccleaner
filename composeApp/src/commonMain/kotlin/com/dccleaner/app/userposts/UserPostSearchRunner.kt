package com.dccleaner.app.userposts

import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.util.isOutOfMemory
import com.dccleaner.app.runtime.LIST_READ_RETRIES
import com.dccleaner.app.runtime.ResultFiles
import com.dccleaner.app.runtime.deleteEngineDispatcher
import com.dccleaner.app.runtime.lockOn
import com.dccleaner.app.runtime.outageDelayMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

sealed interface UserPostSearchState {
    data object Idle : UserPostSearchState

    /** 갤러리와 닉네임을 확인하는 중. */
    data class Starting(val request: UserPostSearchRequest) : UserPostSearchState

    /** 시작하지 못했다(갤러리·식별코드 확인 실패 등). 찾은 글은 없다. */
    data class Failed(val request: UserPostSearchRequest, val message: String) : UserPostSearchState

    data class Active(
        val request: UserPostSearchRequest,
        val target: UserPostTarget,
        /** 찾은 글, 최신순. */
        val posts: List<FoundPost>,
        /** 지금 더 찾는 중인지. */
        val loading: Boolean,
        /** 처음 글까지 다 찾았는지. */
        val exhausted: Boolean,
        /** 처음 글까지 확인한 대략의 비율(0~1). */
        val progress: Float,
        /** 지난번 더 불러오기에서 한 번에 찾는 한도까지 찾았는데 새 글이 없었는지(계속 찾기를 권한다). */
        val lastRoundEmpty: Boolean,
        /** 마지막 시도가 실패했으면 그 이유. 찾은 글은 그대로 두고, 더 불러오기로 같은 자리부터 다시 한다. */
        val error: String?,
        /** 최근 글부터 확인한 범위(대략의 글 수). 진행률 대신 보여 준다. */
        val checkedPosts: Long = 0,
        /** 끝까지 자동으로 찾는 중인지. 멈추거나 실패하거나 끝나면 false. */
        val untilEnd: Boolean = false
    ) : UserPostSearchState
}

/**
 * 화면과 상관없이 앱 프로세스 안에서 돈다. 다른 탭에 다녀와도 결과가 남고, 로그아웃하면 [clear]로 지운다.
 * 한 번에 한 사람만 찾는다. 찾은 결과는 한 번 찾을 때마다·멈출 때 [UserPostSearchStore] 파일에 두고, 앱을 다시 켜면 [restoreSaved]로 되살린다.
 * 찾는 동안 PC는 잠들지 않게(KeepAwake), 안드로이드는 화면이 서비스(UserPostSearchService)를 띄워 붙잡는다([holdAwakeWhileSearching]).
 * 아이폰 사파리는 같은 코드로 돌고, 화면을 켜 둔다.
 */
object UserPostSearchRunner {
    /** 더 불러오기 한 번에 보내는 요청 수의 한도. 큰 갤러리에서 오래 붙잡고 있지 않게 끊고, 계속 찾을지 사용자가 정한다. */
    internal const val MAX_REQUESTS_PER_ROUND = 100
    /** '처음 글까지' 모드는 지켜보지 않아도 오래 돌므로 동시 요청을 줄이고 라운드 사이에 쉰다(디시가 IP를 막지 않게). */
    private const val UNTIL_END_CONCURRENCY = 2
    private const val UNTIL_END_ROUND_PAUSE_MILLIS = 1_000L

    private val scope = CoroutineScope(SupervisorJob() + deleteEngineDispatcher)
    private val crawler = userPostSearchSource()
    // 화면(메인 스레드)과 검색(IO 스레드)이 함께 보므로 바로 보이게 한다.
    @Volatile private var job: Job? = null
    @Volatile private var session: UserPostSearchSession? = null
    /** 결과 파일 쓰기·지우기와 [session] 바꾸기를 묶는다(멈추거나 닫은 뒤 늦게 끝난 쓰기가 파일을 되살리지 않게). */
    private val fileLock = Any()
    @Volatile internal var restored = false
    @Volatile private var lastSavedAt = 0L
    /** '처음 글까지'가 잇달아 못 받아 다시 한 횟수. */
    @Volatile private var outageTries = 0
    private const val SAVE_GAP_MILLIS = 30_000L
    private val _state = MutableStateFlow<UserPostSearchState>(UserPostSearchState.Idle)
    val state: StateFlow<UserPostSearchState> = _state.asStateFlow()

    /** 입력이 맞지 않으면 그 이유를, 맞으면 null. 화면에서 찾기 전에 확인한다. */
    fun validate(request: UserPostSearchRequest): String? = when {
        !isGalleryInput(request.galleryInput) ->
            if (request.galleryInput.isBlank()) "갤러리 주소나 ID를 넣어 주세요" else if (isPersonGalleryAddress(request.galleryInput)) PERSON_GALLERY_MESSAGE else "갤러리 주소나 ID를 확인해 주세요"
        request.kind == UserPostTargetKind.UID && UserPostInput.normalizeUid(request.value) == null ->
            if (request.value.isBlank()) "식별코드를 넣어 주세요" else "식별코드는 영문·숫자로 돼 있어요. 닉네임이 아니라 식별코드를 넣어 주세요"
        request.kind == UserPostTargetKind.IP && UserPostInput.normalizeIp(request.value) == null ->
            if (request.value.isBlank()) "IP를 넣어 주세요" else "IP는 118.235처럼 앞 두 자리를 넣어 주세요"
        request.kind == UserPostTargetKind.IP && request.nickname.isBlank() -> "글쓴이 닉네임을 넣어 주세요"
        else -> null
    }

    fun start(request: UserPostSearchRequest): Boolean {
        if (validate(request) != null) return false
        cancelJob()
        restored = true
        // 새로 찾으면 앞 결과 파일은 지우고, 첫 번 찾기가 끝나면 새 결과로 쓴다.
        lockOn(fileLock) {
            session = null
            ResultFiles.delete(UserPostSearchStore.FILE)
        }
        _state.value = UserPostSearchState.Starting(request)
        // 찾는 동안 PC가 잠들지 않게 한다(끝·중지·실패 모두 놓는다).
        val awake = holdAwakeWhileSearching()
        job = scope.launch {
            try {
                val gallery = crawler.resolveGallery(request.galleryInput)
                // 작성자를 숨긴 갤러리는 검색 결과가 0개라 끝까지 찾아도 모른다. 시작할 때 일반 목록으로 먼저 확인한다.
                if (crawler.hidesWriters(gallery)) throw UserPostSearchException(HIDDEN_WRITERS_MESSAGE)
                val target = when (request.kind) {
                    UserPostTargetKind.UID -> {
                        val uid = requireNotNull(UserPostInput.normalizeUid(request.value))
                        UserPostTarget(gallery, request.kind, uid, crawler.gallogNickname(uid))
                    }
                    UserPostTargetKind.IP -> UserPostTarget(gallery, request.kind,
                        requireNotNull(UserPostInput.normalizeIp(request.value)), request.nickname.trim())
                }
                val newSession = UserPostSearchSession(crawler, target)
                // 닉네임 확인은 취소돼도 끝까지 돌 수 있다. 그사이 멈췄다면 찾는 중 상태로 되살리지 않는다.
                ensureActive()
                session = newSession
                _state.value = UserPostSearchState.Active(request, target, emptyList(), loading = true, exhausted = false,
                    progress = 0f, lastRoundEmpty = false, error = null)
                runRound(newSession, keepGoing = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 갤러리 확인은 취소돼도 끝까지 돌 수 있다. 그사이 멈추거나 새로 시작했다면 이 실패로 덮어쓰지 않는다.
                ensureActive()
                if (session == null) _state.value = UserPostSearchState.Failed(request, e.userMessage())
            }
        }.also { it.invokeOnCompletion { awake.close() } }
        return true
    }

    /**
     * 다음 글을 더 찾는다. 실패했던 자리부터 다시 하는 것도 이것으로 한다.
     * [untilEnd]면 글을 찾아도 멈추지 않고, 중지하거나 실패하거나 처음 글까지 볼 때까지 이어서 찾는다.
     */
    fun loadMore(untilEnd: Boolean = false) {
        val current = _state.value as? UserPostSearchState.Active ?: return
        val activeSession = session ?: return
        if (current.loading || current.exhausted) return
        outageTries = 0
        _state.value = current.copy(loading = true, error = null, lastRoundEmpty = false, untilEnd = untilEnd)
        val awake = holdAwakeWhileSearching()
        job = scope.launch {
            while (runRound(activeSession, keepGoing = untilEnd)) delay(UNTIL_END_ROUND_PAUSE_MILLIS)
        }.also { it.invokeOnCompletion { awake.close() } }
    }

    /** 실패한 채 멈춰 있으면 같은 자리부터 한 번 다시 시도한다(예: 백그라운드에서 앱이 멈췄다가 돌아왔을 때). */
    fun retryAfterInterruption() {
        val current = _state.value as? UserPostSearchState.Active ?: return
        if (current.error != null && !current.exhausted && !current.loading) loadMore(current.untilEnd)
    }

    /** 찾던 것을 멈춘다. 찾은 글은 남는다. 시작 확인 중이었다면 처음으로 돌아간다. */
    fun stop() {
        val stopped = job
        cancelJob()
        _state.update { state ->
            when (state) {
                is UserPostSearchState.Active -> state.copy(loading = false, untilEnd = false)
                is UserPostSearchState.Starting -> UserPostSearchState.Idle
                else -> state
            }
        }
        // 멈춘 자리까지 남긴다. 받던 요청이 마저 끝난 뒤에 써야 찾은 글과 다음 자리가 어긋나지 않는다.
        val activeSession = session ?: return
        if (_state.value is UserPostSearchState.Active) scope.launch {
            stopped?.join()
            save(activeSession)
        }
    }

    /** 결과를 닫고 새로 찾을 수 있게 한다. 로그아웃할 때도 부른다. */
    fun clear() {
        cancelJob()
        restored = true
        lockOn(fileLock) {
            session = null
            ResultFiles.delete(UserPostSearchStore.FILE)
        }
        _state.value = UserPostSearchState.Idle
    }

    /**
     * 앱을 새로 켜 아직 아무것도 없으면 저장해 둔 결과를 멈춘 상태로 되살린다(이어서 찾기는 같은 자리부터). 처음 한 번만 본다.
     * 결과 폴더가 정해지기 전이면 다음 부름을 기다린다. 깨진 파일은 지운다.
     */
    /** 아직 되살리지 않은 저장 결과가 있는지(파일을 읽지 않고 본다 — 로그아웃·업데이트 확인처럼 화면 스레드에서 부르는 곳용). */
    fun hasUnrestoredSaved(): Boolean =
        !restored && _state.value == UserPostSearchState.Idle && ResultFiles.exists(UserPostSearchStore.FILE)

    fun restoreSaved() {
        if (restored || !resultFilesReady()) return
        lockOn(fileLock) {
            if (restored) return
            restored = true
            if (_state.value != UserPostSearchState.Idle) return
            try {
                // 파일은 있는데 못 읽었으면(메모리 부족 등) 다음에 다시 읽는다(지우지 않는다).
                val text = ResultFiles.read(UserPostSearchStore.FILE)
                    ?: return run { if (ResultFiles.exists(UserPostSearchStore.FILE)) restored = false }
                val (state, cursor) = UserPostSearchStore.decode(text) ?: return ResultFiles.delete(UserPostSearchStore.FILE)
                session = UserPostSearchSession(crawler, state.target).apply { resume(cursor, state.posts.map(FoundPost::no)) }
                _state.value = state
            } catch (e: Throwable) {
                // 메모리가 모자라 못 푼 건 깨진 파일이 아니다: 지우지 않고, 다음에 다시 읽는다.
                if (!e.isOutOfMemory()) throw e
                restored = false
            }
        }
    }

    /** 지금 결과를 파일에 쓴다. 그사이 새로 찾거나 닫았다면 쓰지 않는다. */
    private fun save(activeSession: UserPostSearchSession) {
        lockOn(fileLock) {
            val state = _state.value as? UserPostSearchState.Active ?: return
            if (session !== activeSession) return
            // 글자로 바꾸다 실패해도(메모리 부족 등) 찾기는 계속한다(파일만 건너뜀).
            runCatching { ResultFiles.write(UserPostSearchStore.FILE, UserPostSearchStore.encode(state, activeSession.cursor())) }
            lastSavedAt = currentTimeMillis()
        }
    }

    /**
     * 한 번(요청 한도까지) 찾는다. [keepGoing]이고 아직 끝이 아니면 찾는 중 상태를 유지한 채 true를 돌려줘 이어서 찾게 한다.
     */
    private suspend fun runRound(activeSession: UserPostSearchSession, keepGoing: Boolean): Boolean {
        var found = 0
        return try {
            activeSession.loadMore(MAX_REQUESTS_PER_ROUND, if (keepGoing) UNTIL_END_CONCURRENCY else UserPostSearchSession.CONCURRENCY) { posts ->
                found += posts.size
                // 디시 검색은 글 번호 순서가 아닐 때가 있어 합칠 때 최신순으로 맞춘다. 새 글이 없고 확인 범위도 그대로면 화면을 건드리지 않는다.
                val checked = activeSession.checkedPosts
                updateIfCurrent(activeSession) {
                    if (posts.isEmpty() && checked == it.checkedPosts) it
                    else it.copy(posts = (it.posts + posts).sortedByDescending { post -> post.no }, checkedPosts = checked,
                        progress = activeSession.progress)
                }
            }
            outageTries = 0
            val more = keepGoing && !activeSession.exhausted
            // 멈춘 뒤 끝난 요청이 찾는 중 표시를 다시 켜지 않게 한다.
            currentCoroutineContext().ensureActive()
            updateIfCurrent(activeSession) {
                it.copy(loading = more, untilEnd = more, exhausted = activeSession.exhausted, progress = activeSession.progress,
                    checkedPosts = activeSession.checkedPosts, lastRoundEmpty = !more && found == 0 && !activeSession.exhausted)
            }
            // '처음 글까지'는 글을 찾을 때마다 한 번이 끝나므로, 이어서 찾는 동안은 30초에 한 번만 쓴다.
            // 찾은 글이 많을수록 한 번 쓰는 데 드는 메모리가 커서(5만 개면 수백 MB 할당) 5천 개마다 간격을 30초씩 늘린다.
            val gap = SAVE_GAP_MILLIS * (1 + ((_state.value as? UserPostSearchState.Active)?.posts?.size ?: 0) / 5_000)
            if (!more || currentTimeMillis() - lastSavedAt >= gap) save(activeSession)
            more
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 오래 도는 '처음 글까지'는 잠깐 끊긴 인터넷에 멈추지 않는다: 찾는 중인 채로 쉬었다 같은 곳부터 다시 찾는다.
            if (keepGoing && e is UserPostSearchException && !e.blocked && !activeSession.exhausted && outageTries < LIST_READ_RETRIES) {
                delay(outageDelayMillis(outageTries++))
                return true
            }
            // '처음 글까지' 모드는 남겨 둬서, 돌아와 다시 시도할 때 이어서 끝까지 찾는다. 화면은 찾는 중일 때만 이 값을 본다.
            updateIfCurrent(activeSession) {
                it.copy(loading = false, exhausted = activeSession.exhausted, progress = activeSession.progress,
                    checkedPosts = activeSession.checkedPosts, error = e.userMessage())
            }
            save(activeSession)
            false
        }
    }

    /** 멈추거나 새로 시작했다면 이전 검색의 결과로 덮어쓰지 않는다. */
    private fun updateIfCurrent(activeSession: UserPostSearchSession, next: (UserPostSearchState.Active) -> UserPostSearchState.Active) {
        _state.update { state -> if (state is UserPostSearchState.Active && session === activeSession) next(state) else state }
    }

    private fun cancelJob() {
        job?.cancel()
        job = null
    }

    private fun Exception.userMessage(): String = when (this) {
        is UserPostSearchException -> message.orEmpty()
        else -> "글을 찾지 못했어요. 잠시 후 다시 시도해 주세요"
    }
}

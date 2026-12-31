package com.dccleaner.app.dm

import com.dccleaner.app.network.GuestbookSendResult
import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.runtime.deleteEngineDispatcher
import com.dccleaner.app.runtime.lockOn
import com.dccleaner.app.ui.shared.AnimatedPicture
import kotlin.concurrent.Volatile
import kotlin.time.TimeSource
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** 디엠이 쓰는 로그인한 계정의 디시 요청(앱 Cleaner·아이폰 WebCleaner). 갤로그가 막혔으면 [com.dccleaner.app.runtime.GallogBlocked]를 던진다. */
interface DmAccount {
    fun getUserId(): String
    /** 다시 로그인한 횟수. 앱이 다시 로그인하지 않는 아이폰은 늘 0. */
    val loginGeneration: Int get() = 0
    suspend fun readDmPage(owner: String, page: Int): DmPage?
    suspend fun writeDmMemo(owner: String, memo: String): GuestbookSendResult
    suspend fun deleteDmPost(owner: String, headnum: String): Boolean?
    suspend fun myDccons(): List<DmDcconPack>?
    suspend fun recentDccons(): List<String>?
}

/** 디엠이 맞춰야 하는 앱의 지금 상태. */
interface DmHost {
    /** 앱이 삭제·방명록을 돌리는 중이다. */
    val deleting: Boolean
    /** 하루 안에 갤로그가 막힌 적 있다. */
    val gallogSlowed: Boolean
    /** 앱 화면이 앞에 있다. */
    val foreground: Boolean
    /** 다른 탭이 바꾼 기록을 다시 읽었다(아이폰). */
    fun reloaded(before: DmState, after: DmState) {}
    /** 페이지의 제목. 오래 걸리거나 못 읽으면 null. 아이폰은 브라우저가 다른 사이트를 못 읽게 해 늘 null. */
    suspend fun linkTitle(url: String): String? = null
    suspend fun youtubeImage(id: String): AnimatedPicture? = null
    val showsYoutube: Boolean get() = false
    val photos: DmPhotoHost? get() = null
}

/** 앱 전체에 하나. 로그인한 계정의 [DmEngine]을 돌리고 언제 확인할지 정한다. */
@OptIn(ExperimentalCoroutinesApi::class)
object DmCenter : DmPort {
    private lateinit var store: DmStorage
    private lateinit var host: DmHost
    private lateinit var curve: DmCurve
    /** 앱이 뒤에 있을 때 확인하는 간격(PC). 안드로이드는 예약이나 빠른 알림이 따로 확인해서 null. */
    private var idleMillis: Long? = null
    /** 화면을 안 보고 있을 때 새 글이 왔다. 알림 제목과, 한 사람에게서만 왔으면 누를 때 열 대화를 준다. */
    @Volatile var onNews: (title: String, chat: DmChatRef?) -> Unit = { _, _ -> }
    /** 켜진 계정(뒤에서 확인할 세션)이 바뀌었다. 껐거나 로그아웃했으면 null. */
    @Volatile var onActive: (DmAccount?) -> Unit = {}
    override var alerts: DmAlerts? = null
    @Volatile private var onScreen = false
    /** 화면에 열어 둔 대화. */
    @Volatile private var openPeer: String? = null
    private lateinit var picture: suspend (path: String) -> AnimatedPicture?

    // 저장은 한 줄로. 통신을 기다리는 동안에는 자리를 내주어 보내기·읽음이 막히지 않는다.
    private val scope = CoroutineScope(SupervisorJob() + deleteEngineDispatcher.limitedParallelism(1) +
        CoroutineExceptionHandler { _, _ -> _problem.value = DmProblem.STORAGE })
    private val engines = HashMap<String, DmEngine>()
    @Volatile private var account: String? = null
    @Volatile internal var cleaner: DmAccount? = null
        private set
    private val engine = MutableStateFlow<DmEngine?>(null)
    private val _problem = MutableStateFlow(DmProblem.NONE)
    private val _syncing = MutableStateFlow(false)
    private val _paused = MutableStateFlow(false)
    override val paused = _paused.asStateFlow()
    override val problem = _problem.asStateFlow()
    override val syncing = _syncing.asStateFlow()
    override val state: StateFlow<DmState> = engine.flatMapLatest { it?.state ?: flowOf(DmState()) }.stateIn(scope, SharingStarted.Eagerly, DmState())
    private var loop: Job? = null
    /** 뒤 확인용으로 저장해 둔 쿠키가 몇 번째 로그인 것인지. */
    private var savedLogin: Int? = null

    /** 플랫폼이 시작할 때 한 번. 두 번째부터는 아무것도 하지 않는다. */
    internal fun configure(store: DmStorage, curve: DmCurve, host: DmHost, idleMillis: Long?, picture: suspend (path: String) -> AnimatedPicture?): Unit = lockOn(this) {
        if (loop != null) return
        this.store = store; this.curve = curve; this.host = host; this.idleMillis = idleMillis; this.picture = picture
        // 글이 지워지면(직접·상대가·자동 삭제·모두 지우기) 기기에 둔 사진도 지운다.
        host.photos?.let { photos -> scope.launch { engine.collectLatest { e ->
            e?.state?.map { s -> s.chats.flatMap { it.messages }.mapNotNullTo(HashSet()) { it.photo?.file } }?.distinctUntilChanged()?.collect { files -> runCatching { photos.keep(e.id, files) } }
        } } }
        loop = scope.launch {
            val timer = Timer()
            while (true) {
                delay(1_000)
                try { tick(timer) } catch (e: CancellationException) { throw e } catch (_: Exception) { _problem.value = DmProblem.STORAGE }
            }
        }
    }

    /** 사용자가 누르지 않은 일이라는 표시. 하던 중이라도 앱이 삭제를 시작하면 다음 요청부터 그만둔다. */
    private class Quiet : AbstractCoroutineContextElement(Quiet) { companion object Key : CoroutineContext.Key<Quiet> }

    private class Timer { var checked: Long? = null; var readChecked = 0L; var cleanAfter = 0L; var sent = 0L }
    private val looking get() = onScreen && host.foreground

    /** 1초마다 할 일 하나: 새 글 확인이 먼저고, 사이사이에 읽었는지 보기와 읽은 글 지우기를 한다. 갤로그 요청은 모두 앱 전체 한 줄(1.3초)로 나간다. */
    private suspend fun tick(timer: Timer) {
        // 아이폰: 탭이 가려졌으면 쉬고, 다른 탭이 가져갔으면 그 말을 띄우고 기다린다.
        if (!store.usable) return
        if (engine.value == null && _problem.value == DmProblem.OTHER_TAB) cleaner?.let { open(it) }
        try { engine.value?.let { ready(it) } } catch (_: DmElsewhere) { _problem.value = DmProblem.OTHER_TAB; return }
        if (_problem.value == DmProblem.OTHER_TAB && engine.value != null) { _problem.value = DmProblem.NONE; timer.checked = null }
        engine.value?.expire()
        // 클리너가 먼저다: 앱이 삭제하는 동안에는 저절로 하는 요청을 하나도 보내지 않고, 끝나면 바로 확인한다(사용자 2026-12-24).
        _paused.value = host.deleting
        val running = engine.value?.takeIf { it.state.value.enabled }
        val now = clock.elapsedNow().inWholeMilliseconds
        fun outgoing() = running?.state?.value?.chats.orEmpty().any { it.hasOutgoing(currentTimeMillis()) }
        if (_paused.value) {
            timer.checked = null
            if (running != null && now - timer.sent >= WATCH_MILLIS && outgoing()) {
                timer.sent = now
                running.sendWaiting().let { if (it != DmProblem.NONE) _problem.value = it }
            }
            return
        }
        if (running == null) return
        if (looking) openPeer?.let(running::markRead)
        // 간격을 두느라 아직 못 보낸 글은 화면을 떠나도 이어서 보낸다.
        val sending = _problem.value == DmProblem.NONE && outgoing()
        val every = if (looking || sending) WATCH_MILLIS else if (host.foreground) FRONT_MILLIS else idleMillis?.let { backgroundGap(it, SLOWED_MILLIS, host.gallogSlowed || _problem.value == DmProblem.LOGIN) }
        val peer = openPeer?.takeIf { p -> looking && running.state.value.chats.any { it.peer == p && it.awaitsRead } }
        withContext(Quiet()) { when {
            every != null && timer.checked.let { it == null || now - it >= every } -> { check(); timer.checked = now }
            peer != null && now - timer.readChecked >= (if (running.almostRead) READ_AGAIN_MILLIS else WATCH_MILLIS) -> { running.checkRead(peer); timer.readChecked = now }
            running.state.value.trash.isNotEmpty() && (_problem.value == DmProblem.NONE || _problem.value == DmProblem.FLOODED) && now >= timer.cleanAfter ->
                if (!running.cleanOne()) timer.cleanAfter = now + CLEAN_RETRY_MILLIS
        } }
    }

    /** 사용자가 누르지 않은 확인. */
    private suspend fun quietCheck(): DmProblem = if (host.deleting) DmProblem.NONE else withContext(Quiet()) { check() }

    /** 로그인한 계정에 붙인다. 같은 계정이면 세션만 바꾼다. */
    fun attach(cleaner: DmAccount) {
        scope.launch {
            open(cleaner)
            val enabled = engine.value?.state?.value?.enabled == true
            // 꺼 둔 계정이면 앞 계정의 뒤 확인을 멈춘다.
            // 저장소를 못 열었으면 켜졌는지 모르니 예약을 그대로 둔다.
            if (engine.value != null) active(cleaner.takeIf { enabled })
            if (enabled) quietCheck()
        }
    }

    /** 보안 저장소가 고장 난 기기에서도 로그인·로그아웃은 되어야 한다. */
    private fun active(cleaner: DmAccount?) { savedLogin = cleaner?.loginGeneration; runCatching { onActive(cleaner) }.onFailure { if (cleaner != null) _problem.value = DmProblem.STORAGE } }

    private suspend fun open(cleaner: DmAccount) {
        val id = cleaner.getUserId().lowercase()
        if (id.isEmpty()) return
        this.cleaner = cleaner
        account = id
        val opened = try {
            val changed = store.open(id)
            val old = engines[id]
            if (old != null && changed) reload(old)
            _problem.value = DmProblem.NONE
            old ?: DmEngine(id, Gallog(id), store, curve).also { engines[id] = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _problem.value = if (e is DmElsewhere) DmProblem.OTHER_TAB else DmProblem.STORAGE
            null
        }
        // 저장소를 기다리는 사이 로그아웃했거나 계정이 바뀌었으면 그쪽을 따른다.
        if (account == id) engine.value = opened
    }

    /** 상태를 고치기 전에: 이 탭이 쓸 차례인지 보고, 다른 탭이 바꾼 것이 있으면 다시 읽는다. 앱에서는 아무 일도 하지 않는다. */
    private suspend fun ready(running: DmEngine) { if (store.open(running.id)) reload(running) }
    private suspend fun reload(running: DmEngine) { val before = running.state.value; running.reload(); val now = running.state.value; reread = now; host.reloaded(before, now) }
    /** 다른 탭이 바꾼 기록을 마지막으로 다시 읽은 그대로의 상태(아이폰). */
    @Volatile private var reread: DmState? = null

    /** 디시에 요청하는 일이 없을 때 [work]를 한다(아이폰: 탭이 가려질 때 저장을 끝내고 자리를 내준다). */
    internal fun whenQuiet(work: suspend () -> Unit) { scope.launch { engine.value?.whenQuiet(work) ?: work() } }

    /** 앱 화면 없이 저장해 둔 세션으로 한 번 확인한다(안드로이드 15분 예약). */
    suspend fun checkInBackground(session: () -> DmAccount?): DmProblem = withContext(scope.coroutineContext.minusKey(Job)) {
        // 지난번에 저장소를 못 열었으면 다시 연다.
        if (engine.value == null || cleaner?.getUserId().isNullOrEmpty())
            open(cleaner?.takeIf { it.getUserId().isNotEmpty() } ?: session() ?: return@withContext DmProblem.LOGIN)
        // 디시가 바꿔 준 쿠키를 다음 확인 때 쓰게 다시 저장한다.
        quietCheck().also {
            if (it == DmProblem.NONE && engine.value?.state?.value?.enabled == true) active(cleaner)
            // 부른 쪽이 확인을 멈춘다. 앱에서 다시 되면 새로 걸리게 한다.
            if (it == DmProblem.LOGIN) savedLogin = null
        }
    }

    /** 로그아웃: 대화와 키는 기기에 두고 확인만 멈춘다. */
    fun logout() {
        cleaner = null; account = null; engine.value = null; _problem.value = DmProblem.NONE
        scope.launch { active(null) }
    }

    private val checking = Mutex()
    /** 한 번에 하나씩: 겹치면 같은 새 글을 두 번 알린다. */
    private suspend fun check(): DmProblem = checking.withLock {
        val running = engine.value ?: return _problem.value
        try { ready(running) } catch (_: DmElsewhere) { return DmProblem.OTHER_TAB.also { _problem.value = it } }
        val before = running.state.value.chats
        _syncing.value = true
        val result = try { running.sync() } finally {
            _syncing.value = false
            // 새 글을 저장한 뒤 끊겨도(삭제 시작·예약 취소) 알린다. 다음 확인에서는 이미 받은 글이다.
            val after = running.state.value
            newsFrom(before, after.chats, openPeer.takeIf { looking }).takeIf { it.isNotEmpty() }?.let { onNews(newsTitle(it, after.showNick), it.singleOrNull()?.let { c -> DmChatRef(running.id, c.peer) }) }
        }
        if (engine.value === running) _problem.value = result
        // 그사이 앱이 다시 로그인했으면 새 쿠키를 저장한다. 안 그러면 앱을 끈 뒤 옛 쿠키로 확인하다 멈춘다.
        cleaner?.let { if (result == DmProblem.NONE && engine.value === running && running.state.value.enabled && it.loginGeneration != savedLogin) active(it) }
        result
    }

    /** [block]은 누른 뒤 다른 탭의 기록을 다시 읽었으면 누를 때의 상태를 받는다. */
    private fun act(thenSync: Boolean = false, onLost: () -> Unit = {}, block: suspend DmEngine.(DmState?) -> Unit) {
        val pressed = engine.value?.state?.value; val read = reread
        scope.launch {
            val running = engine.value ?: return@launch onLost()
            try { ready(running); running.block(pressed.takeIf { reread !== read }) } catch (e: CancellationException) { throw e } catch (e: Exception) {
                _problem.value = if (e is DmElsewhere) DmProblem.OTHER_TAB else DmProblem.STORAGE
                return@launch onLost()
            }
            if (thenSync) check()
        }
    }

    override fun setWatching(watching: Boolean) { onScreen = watching; if (watching) refresh(::quietCheck) }
    override fun watchChat(peer: String, open: Boolean) {
        if (open) { openPeer = peer; act { if (looking) markRead(peer) } } else if (openPeer == peer) {
            openPeer = null
            // 보던 대화에 막 온 반응은 이미 봤다.
            act { sawReaction(peer) }
        }
    }
    override fun setEnabled(enabled: Boolean) = act(enabled) { if (enabled) enable() else disable(); active(cleaner.takeIf { enabled }) }
    override fun refresh() = refresh(::check)
    private fun refresh(check: suspend () -> DmProblem) { scope.launch {
        if (engine.value == null) cleaner?.let { open(it); if (engine.value?.state?.value?.enabled == true) active(it) }
        check()
    } }
    override fun send(peer: String, text: String, replyTo: String?, onLost: () -> Unit) = act(true, onLost) { old ->
        // 쓰던 글을 다른 탭이 이미 보냈으면 두 번 보내지 않는다.
        if (peer != account && !(old?.draft(peer) == text && reread?.sentSince(old, peer).orEmpty().any { it == text.trim() })) queue(peer, text, replyTo).let { id -> withLinkTitle(peer, id) { if (mayReadTitle(it)) host.linkTitle(it) else null } }
    }
    override fun sendDccon(peer: String, path: String, replyTo: String?) = act(true) { if (peer != account) queueDccon(peer, path, replyTo) }
    override fun sendPhoto(peer: String, jpeg: ByteArray, replyTo: String?, onDone: (String?) -> Unit): Job = scope.launch {
        // 아이폰판의 자바스크립트 오류는 Exception이 아니다.
        onDone(try { uploadPhoto(peer, jpeg, replyTo) } catch (e: CancellationException) { throw e } catch (_: Throwable) { PHOTO_FAILED })
    }
    private var lastSettings: String? = null
    /** 못 보냈으면 그 까닭. */
    private suspend fun uploadPhoto(peer: String, jpeg: ByteArray, replyTo: String?): String? {
        val running = engine.value ?: return PHOTO_FAILED
        val photos = host.photos ?: return PHOTO_FAILED
        // 올린 파일은 지울 수 없다. 다른 탭이 디엠을 쓰고 있어 보내지 못할 때는 올리지 않는다.
        withContext(NonCancellable) { ready(running) }
        if (!running.takesPhotos(peer)) return PHOTO_NOT_LINKED
        // 문제가 생기면 새 판을 내지 않고 끌 수 있어야 한다.
        photos.settings()?.let { lastSettings = it }
        val gallery = photoGallery(lastSettings ?: return PHOTO_FAILED) ?: return "지금은 사진 보내기를 쉬고 있어요."
        val (width, height) = jpegSize(jpeg) ?: return PHOTO_FAILED
        val (key, sealed) = withContext(Dispatchers.Default) { sealPhoto(jpeg) }
        val png = withContext(Dispatchers.Default) { photoPng(sealed) }
        val no = photos.upload(gallery, png)?.let(::photoNo) ?: return PHOTO_FAILED
        val photo = DmPhoto(key, no, width, height)
        // 디시가 그림을 다시 만들면 상대가 열 수 없다. 보내기 전에 받아서 맞춰 본다.
        if (photos.download(photo.url)?.let(::photoFromPng)?.contentEquals(sealed) != true) return PHOTO_FAILED
        // 올리는 사이 차단했거나 계정을 바꿨으면 보내지 않는다.
        if (engine.value !== running || !running.takesPhotos(peer)) return PHOTO_NOT_LINKED
        currentCoroutineContext().ensureActive()
        running.queuePhoto(peer, photo, replyTo)
        runCatching { photos.save(running.id, photo.file, sealed) }
        scope.launch { check() }
        return null
    }
    override suspend fun photo(photo: DmPhoto, download: Boolean): ByteArray? = withContext(scope.coroutineContext.minusKey(Job)) {
        val running = engine.value ?: return@withContext null
        val photos = host.photos ?: return@withContext null
        val kept = runCatching { photos.load(running.id, photo.file) }.getOrNull()
        val sealed = kept ?: (if (download) photos.download(photo.url)?.let(::photoFromPng) else null) ?: return@withContext null
        val jpeg = withContext(Dispatchers.Default) { openPhoto(photo, sealed) } ?: return@withContext null
        // 받는 사이 지운 사진은 남기지 않는다.
        if (kept == null && running.state.value.chats.any { c -> c.messages.any { it.photo == photo } }) runCatching { photos.save(running.id, photo.file, sealed) }
        jpeg
    }
    override fun edit(peer: String, messageId: String, text: String, onLost: () -> Unit) = act(true, onLost) { edit(peer, messageId, text) }
    override fun react(peer: String, messageId: String, emoji: String?) = act { react(peer, messageId, emoji) }
    override suspend fun myDccons() = cleaner?.myDccons()
    override suspend fun siteRecentDccons() = cleaner?.recentDccons()
    override suspend fun dcconImage(path: String) = picture(path)
    override suspend fun youtubeImage(id: String) = host.youtubeImage(id)
    override val showsYoutube get() = host.showsYoutube
    override fun retry(peer: String, messageId: String) = act(true) { retry(peer, messageId) }
    override fun deleteMessage(peer: String, messageId: String) = act(true) { deleteMessage(peer, messageId) }
    override fun accept(peer: String) = act { accept(peer) }
    override fun setBlocked(peer: String, blocked: Boolean) = act { setBlocked(peer, blocked) }
    override fun setVerified(peer: String, verified: Boolean) = act { setVerified(peer, verified) }
    override fun acceptNewKey(peer: String) = act(true) { acceptNewKey(peer) }
    override fun takeOver(peer: String) = act(true) { takeOver(peer) }
    override fun clearChat(peer: String) = act { clearChat(peer) }
    override fun setPinned(peer: String, pinned: Boolean) = act { setPinned(peer, pinned) }
    override fun setMuted(peer: String, muted: Boolean) = act { setMuted(peer, muted) }
    override fun setShowsPhotos(peer: String, on: Boolean) = act { setShowsPhotos(peer, on) }
    override fun openedPhoto(peer: String) = act { openedPhoto(peer) }
    override fun setTimer(peer: String, seconds: Long) = act(true) { setTimer(peer, seconds) }
    override fun saveDraft(peer: String, text: String?, replyTo: String?) = act { old ->
        // 다른 탭이 그사이 바꾼 것을 덮지 않게, 이 탭에서 바뀐 것만 적는다.
        val changed = text.takeIf { old == null || old.draft(peer) != text }
        if (old == null || changed != null || old.draftReply(peer) != replyTo) saveDraft(peer, changed, replyTo)
    }
    override fun setOnlyMine(on: Boolean) = act { setOnlyMine(on) }
    override fun setShowNick(on: Boolean) = act { setShowNick(on) }
    override fun deleteEverything() {
        scope.launch {
            val id = account ?: return@launch
            active(null)
            // 파일이 깨져 엔진을 못 연 때도 지우고 새로 시작할 수 있게 한다.
            runCatching {
                // 못 읽는 기록이라 여는 데 실패한 것은 지우면 된다. 다른 탭이 쓰는 중이면 지우지 않는다.
                try { store.open(id) } catch (e: DmElsewhere) { throw e } catch (e: CancellationException) { throw e } catch (_: Exception) { }
                engine.value?.deleteEverything() ?: store.delete(id)
                store.settle()
            }.onFailure { _problem.value = if (it is DmElsewhere) DmProblem.OTHER_TAB else DmProblem.STORAGE; return@launch }
            // 멈춘 확인이 끝나며 예약을 다시 걸었을 수 있다.
            active(null)
            cleaner?.let { open(it) }
        }
    }

    override val myId: String? get() = account

    /** 지금 로그인한 세션으로 읽고 쓴다. 그사이 다른 계정으로 바뀌었으면 하지 않는다. */
    private class Gallog(private val id: String) : DmGuestbook {
        private suspend fun session(): DmAccount? {
            if (currentCoroutineContext()[Quiet] != null && host.deleting) throw CancellationException("deleting")
            return cleaner?.takeIf { it.getUserId().equals(id, ignoreCase = true) }
        }
        override suspend fun read(owner: String, page: Int): DmPage? = session()?.readDmPage(owner, page)
        override suspend fun write(owner: String, memo: String): GuestbookSendResult =
            session()?.let { store.settle(); it.writeDmMemo(owner, memo) } ?: GuestbookSendResult.Unknown()
        override suspend fun delete(owner: String, post: String): Boolean? = session()?.let { store.settle(); it.deleteDmPost(owner, post) }
    }

    internal const val PHOTO_FAILED = "잠시 뒤 다시 해 주세요."
    private const val PHOTO_NOT_LINKED = "지금은 이 대화에 사진을 보낼 수 없어요."
    private val clock = TimeSource.Monotonic.markNow()
    private const val WATCH_MILLIS = 5_000L
    /** 앱의 다른 화면을 보는 동안. */
    private const val FRONT_MILLIS = 60_000L
    /** 내 글이 한 번 안 보였으면 곧 다시 보고 읽음인지 정한다. */
    private const val READ_AGAIN_MILLIS = 2_000L
    private const val CLEAN_RETRY_MILLIS = 30_000L
    private const val SLOWED_MILLIS = 5 * 60_000L
}

/** 앱을 안 보고 있을 때의 확인 간격. 디시가 갤로그를 막은 적 있으면 하루 동안 [slowedMillis]로 늦춘다(막히면 삭제도 멈춘다). */
fun backgroundGap(millis: Long, slowedMillis: Long, slowed: Boolean): Long = if (slowed) slowedMillis else millis

/** 알릴 새 글이 온 대화. 지금 보고 있는 대화([openPeer])에 온 글은 화면에 바로 나와 알리지 않는다. */
internal fun newsFrom(before: List<DmChat>, after: List<DmChat>, openPeer: String?): List<DmChat> {
    val old = before.associateBy { it.peer }
    return after.filter { chat ->
        val was = old[chat.peer]
        // 수만 보면 지우고 다시 보낸 글을 놓친다. 다른 기기에서 하던 대화는 글 없이 수만 는다.
        chat.peer != openPeer && !chat.muted && chat.unread > 0 && (chat.unread > (was?.unread ?: 0) ||
            chat.messages.any { new -> !new.mine && !new.notice && was?.messages.orEmpty().none { it.id == new.id } })
    }
}

/** 알림이 가리키는 대화: 어느 계정의 누구. */
data class DmChatRef(val account: String, val peer: String) {
    fun text() = "$account/$peer"
    companion object { fun of(text: String?) = text?.split('/')?.takeIf { it.size == 2 }?.let { DmChatRef(it[0], it[1]) } }
}

const val DM_NEWS_PLAIN = "새 디엠이 왔어요"

/** 닉네임은 상대가 정하는 글이라 한 줄로 짧게 자른다. 아직 받지 않은 요청이면 누구인지 밝히지 않는다. */
internal fun newsTitle(news: List<DmChat>, showNick: Boolean): String {
    val named = news.lastOrNull { it.accepted }?.takeIf { showNick } ?: return DM_NEWS_PLAIN
    val name = named.title.replace(Regex("\\s+"), " ").trim().take(20)
    return if (news.size == 1) "${name}님이 디엠을 보냈어요" else "${name}님 외 ${news.size - 1}명이 디엠을 보냈어요"
}

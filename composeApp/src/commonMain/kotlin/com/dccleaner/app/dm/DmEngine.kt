package com.dccleaner.app.dm

import com.dccleaner.app.network.GuestbookSendResult
import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.runtime.GallogBlocked
import com.dccleaner.app.runtime.lockOn
import kotlin.concurrent.Volatile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 한 계정의 디엠. 메시지는 상대 방명록에 비밀글로 쓰고 내 방명록에서 읽는다.
 *
 * 받은 글은 읽으면 내 방명록에서 지운다. 보낸 쪽은 그것으로 읽은 줄 안다. 상대의 키 글도 대화가 이어지면 지운다.
 *
 * 처음 보내면 내 공개 키만 상대 방명록에 올리고 메시지는 기다린다 → 상대 앱이 그 키를 읽고 자기 공개 키를 내 방명록에 답한다 → 기다리던 메시지를 보낸다.
 */
class DmEngine(
    private val me: String,
    private val guestbook: DmGuestbook,
    private val store: DmStorage,
    private val curve: DmCurve,
    private val now: () -> Long = ::currentTimeMillis
) {
    // 못 읽으면 던진다. 부르는 쪽이 화면에 알리고, 파일은 그대로 둔다.
    private val _state = MutableStateFlow(store.load(me))
    val state: StateFlow<DmState> = _state.asStateFlow()
    val id: String get() = me
    private val network = Mutex()
    @Volatile private var running: Job? = null
    /** 줄 서 있던 확인들이 끄기·지우기보다 먼저 돌지 않게 한다. */
    @Volatile private var stopping = false

    /** 바뀐 상태를 먼저 저장하고 화면에 보인다. 저장하지 못하면 던지고 상태도 그대로다. */
    private fun update(change: (DmState) -> DmState): DmState = lockOn(this) {
        val next = change(_state.value).withReadPostsInTrash().withTimersStarted()
        if (next != _state.value) { store.save(me, next); _state.value = next }
        next
    }

    /** 다른 탭이 바꾼 것을 다시 읽는다. 하던 확인이 끝난 뒤에 한다. */
    suspend fun reload() = network.withLock { lockOn(this) { _state.value = store.load(me) } }
    /** 디시에 요청하는 일이 없을 때 [work]를 한다. */
    suspend fun whenQuiet(work: suspend () -> Unit) = network.withLock { work() }

    /** 읽은 글(과 지운 글, 다 쓴 키 글)이 내 방명록에 남아 있으면 지울 것으로 옮긴다. 받아들이지 않았거나 차단한 사람에게는 읽은 티를 내지 않는다. */
    private fun DmState.withReadPostsInTrash(): DmState {
        val gone = mutableListOf<String>()
        val left = chats.map { c ->
            // 키 글부터 지우고 나서 읽은 글을 지운다. 키 글만 남으면 이 계정의 다른 기기가 새 신청으로 안다.
            if (c.linked && c.keyPosts.isNotEmpty()) { gone += c.keyPosts; return@map c }
            val read = c.accepted && !c.blocked && c.unread == 0
            val done = c.inbox.filterKeys { it !in c.partial && (read || it in c.deleted) }
            if (done.isEmpty()) return@map c
            val inbox = c.inbox - done.keys
            // 글 하나에 메시지가 여럿 묶여 온다. 아직 안 읽은 것이 같이 들어 있으면 남겨 둔다.
            gone += done.values.flatten() - inbox.values.flatten().toSet()
            c.copy(inbox = inbox)
        }
        val fresh = gone.distinct() - trash.map { it.post }.toSet()
        return if (fresh.isEmpty() && left == chats) this else copy(chats = left, trash = trash + fresh.map { DmTrash(it) })
    }

    /** 보낸 글과 읽은 글의 자동 삭제 시간을 세기 시작한다. */
    private fun DmState.withTimersStarted(): DmState {
        if (chats.none { c -> c.messages.any { it.ttl > 0 && it.goneAt == null } }) return this
        return copy(chats = chats.map { c ->
            // 요청·차단·다른 기기에서 하던 대화의 글은 아직 읽은 것이 아니다.
            val readable = c.accepted && !c.blocked && !c.otherDevice
            val unseen = c.messages.filter { !it.mine && !it.notice }.takeLast(c.unread).map { it.id }.toSet()
            c.copy(messages = c.messages.map { m ->
                val started = if (m.mine) m.state == DmSendState.SENT || m.state == DmSendState.READ else readable && m.id !in unseen
                if (m.ttl > 0 && m.goneAt == null && started) m.copy(goneAt = now() + m.ttl * 1000) else m
            })
        })
    }

    /** 시간이 다 된 글을 이 기기에서 지운다. 상대 기기에서는 상대 앱이 지운다. */
    fun expire() {
        val at = now()
        fun DmMessage.over() = goneAt != null && goneAt <= at
        if (_state.value.chats.none { c -> c.messages.any { it.over() } }) return
        update { s -> s.copy(chats = s.chats.map { c ->
            val gone = c.messages.filter { it.over() }
            if (gone.isEmpty()) c else c.copy(messages = c.messages.filterNot { it.over() }.ifEmpty { if (c.accepted) listOf(notice("expired:$at", "자동 삭제로 글이 모두 지워졌어요", gone.last().at)) else emptyList() }, deleted = c.deletedWith(gone),
                ops = c.ops.filterNot { o -> o.kind == DmOpKind.REACT && o.untouched && gone.any { it.id == o.target } })
        }) }
    }
    // 저장 공간이 없어 못 지워도 대화는 열려야 한다. 곧 다시 한다.
    init { runCatching { expire() } }

    private fun updateChat(peer: String, change: (DmChat) -> DmChat) = update { s ->
        if (s.chats.any { it.peer == peer }) s.copy(chats = s.chats.map { if (it.peer == peer) change(it) else it })
        else s.copy(chats = s.chats + change(DmChat(peer)))
    }

    private fun chat(peer: String) = _state.value.chats.firstOrNull { it.peer == peer }

    fun enable() { update { it.copy(enabled = true) } }
    suspend fun disable() = stopped { update { it.copy(enabled = false) } }
    /** 하던 확인을 멈추고 나서 한다. 안 그러면 늦게 온 응답이 지운 대화를 되살린다. */
    private suspend fun stopped(change: () -> Unit) {
        stopping = true
        try { running?.cancel(); network.withLock { change() } } finally { stopping = false }
    }
    fun sawReaction(peer: String) { if (chat(peer)?.reactedId != null) updateChat(peer) { it.copy(reactedId = null) } }
    fun markRead(peer: String) { if (chat(peer)?.let { it.unread > 0 || it.reactedId != null } == true) updateChat(peer) { it.copy(unread = 0, reactedId = null) } }
    fun accept(peer: String) { updateChat(peer) { it.copy(accepted = true, blocked = false) } }
    /** 안 읽은 글은 그대로 센다. 0으로 만들면 차단을 풀 때 읽은 것이 된다. */
    fun setBlocked(peer: String, blocked: Boolean) { updateChat(peer) { it.copy(blocked = blocked, showsPhotos = it.showsPhotos.takeIf { on -> !blocked || on == false }) } }
    fun setVerified(peer: String, verified: Boolean) { updateChat(peer) { it.copy(verified = verified && it.safetyNumber != null) } }
    fun acceptNewKey(peer: String) { updateChat(peer) { it.copy(holdForNewKey = false) } }
    /** 글만 지운다. 키와 아직 덜 온 글의 조각은 남겨 상대가 또 보내면 읽을 수 있다. */
    fun clearChat(peer: String) { updateChat(peer) { it.copy(messages = emptyList(), unread = 0, reactedId = null, pinned = false, draft = "", draftReply = null, ops = it.ops.filter { o -> o.kind == DmOpKind.TIMER }, deleted = it.deletedWith(it.messages),
        // 보내다 만 글은 앞쪽만(또는 갔는지 모르는 채) 상대 방명록에 남을 수 있으니 치운다.
        recalls = it.recalls + it.messages.filter { m -> m.mine && m.parts.isNotEmpty() && (m.sentParts > 0 || m.tries > 0) }.map { m -> DmRecall(m.id, after = m.after ?: 0L) } + it.ops.halfSent()) } }
    private fun List<DmOp>.halfSent() = filter { it.halfSent }.map { DmRecall(it.id) }
    fun setPinned(peer: String, pinned: Boolean) { updateChat(peer) { it.copy(pinned = pinned) } }
    fun setMuted(peer: String, muted: Boolean) { updateChat(peer) { it.copy(muted = muted) } }
    fun setShowsPhotos(peer: String, on: Boolean) { updateChat(peer) { it.copy(showsPhotos = on) } }
    /** 누르는 사이 다른 탭이 껐거나 차단했을 수 있어 여기서 다시 본다. */
    fun openedPhoto(peer: String) { if (chat(peer) != null) updateChat(peer) { if (it.firstPhotoShowsRest) it.copy(showsPhotos = true) else it } }
    fun setOnlyMine(on: Boolean) { update { it.copy(onlyMine = on) } }
    fun setShowNick(on: Boolean) { update { it.copy(showNick = on) } }
    /** 아직 아무 말도 안 한 상대면 대화를 만들지 않는다. */
    fun saveDraft(peer: String, text: String?, replyTo: String? = null) { if (chat(peer) != null) updateChat(peer) { it.copy(draft = text ?: it.draft, draftReply = replyTo) } }

    fun setTimer(peer: String, seconds: Long) {
        require(seconds in DM_TIMERS)
        if (chat(peer) != null) updateChat(peer) { c ->
            if (c.timer == seconds) return@updateChat c
            val order = maxOf(now(), c.timerOrder + 1)
            // 이리저리 바꿔 보는 동안에는 안내 줄도 마지막 것만 남긴다.
            val before = if (c.messages.lastOrNull()?.id?.startsWith(MY_TIMER) == true) c.messages.dropLast(1) else c.messages
            c.copy(timer = seconds, timerOrder = order, messages = before + notice("$MY_TIMER$order", timerNotice("", seconds), now()),
                ops = c.ops.filterNot { it.kind == DmOpKind.TIMER && it.untouched } + newOp(DmOpKind.TIMER, DM_NO_TARGET, "$seconds:$order"))
        }
    }
    private fun timerNotice(who: String, seconds: Long) = who + if (seconds == 0L) "자동 삭제를 껐어요" else "자동 삭제를 ${timerName(seconds)}로 맞췄어요"

    suspend fun deleteEverything() = stopped { lockOn(this) { 
        store.delete(me)
        _state.value = DmState()
    } }

    /** 지운 글의 번호. 같은 암호문이 방명록에 다시 올라와도 새 글로 보이지 않게 한다. */
    private fun DmChat.deletedWith(gone: List<DmMessage>) = (deleted + gone.filter { !it.mine && !it.notice }.map { it.id }).takeLast(MAX_MESSAGES)
    /** 사용자가 보내라고 했다: 간격을 풀고, 답이 오래 없었으면 키부터 다시 올린다(상대가 처음 신청을 놓쳤을 수 있다). */
    private fun DmChat.wakeKey() = copy(problem = null, keyTries = 0, keyNextAt = 0L,
        keyPosted = keyPosted && (keys?.peerPublic != null || now() - keyPostedAt < 10 * MINUTE))

    fun takeOver(peer: String) {
        updateChat(peer) { it.withNewKeys().copy(otherDevice = false, accepted = true, needsReply = true) }
    }

    fun queue(peer: String, text: String, replyTo: String? = null) = queue(peer, checked(text), null, replyTo)

    fun queueDccon(peer: String, path: String, replyTo: String? = null) {
        require(DCCON_PATH.matches(path))
        queue(peer, DCCON_TEXT, path, replyTo)
    }

    fun takesPhotos(peer: String) = chat(peer)?.takesPhotos == true
    fun queuePhoto(peer: String, photo: DmPhoto, replyTo: String? = null) = queue(peer, PHOTO_TEXT, null, replyTo, photo)

    private fun checked(text: String) = text.trim().also { require(it.isNotEmpty() && it.length <= DM_MAX_CHARS) }

    /** 내 글을 고친다. 아직 안 나간 글이면 그 자리에서 바꾸고, 나갔거나 나갔을 수 있으면 그 글 뒤에 고친 글을 보낸다. */
    fun edit(peer: String, messageId: String, text: String) {
        val body = checked(text)
        updateChat(peer) { c ->
            val old = c.messages.firstOrNull { it.id == messageId && c.canEdit(it) }?.takeIf { it.text != body } ?: return@updateChat c
            val gone = old.after != null || old.state == DmSendState.SENT || old.state == DmSendState.READ
            c.copy(messages = c.messages.map { if (it === old) it.withText(body).copy(edited = it.edited || gone) else it },
                ops = if (!gone) c.ops else c.ops.filterNot { it.kind == DmOpKind.EDIT && it.target == messageId && it.untouched } + newOp(DmOpKind.EDIT, messageId, body))
        }
    }

    /** 고친 글의 첫 링크가 달라졌으면 옛 제목은 맞지 않는다. */
    private fun DmMessage.withText(new: String) = copy(text = new, linkTitle = linkTitle?.takeIf { firstLink(new) == firstLink(text) })

    fun react(peer: String, messageId: String, emoji: String?) {
        updateChat(peer) { c ->
            val old = c.messages.firstOrNull { it.id == messageId && !it.notice }?.takeIf { it.myReaction != emoji } ?: return@updateChat c
            // 바로 바꾸거나 뺀 것은 마지막 것만 보낸다. 방명록에 1분에 몇 번밖에 못 쓴다.
            val unsent = c.ops.firstOrNull { it.kind == DmOpKind.REACT && it.target == messageId && it.untouched }
            val before = if (unsent != null) unsent.before else old.myReaction
            c.copy(messages = c.messages.map { if (it === old) it.copy(myReaction = emoji) else it },
                ops = c.ops.filter { it !== unsent } + if (before == emoji) emptyList() else listOf(newOp(DmOpKind.REACT, messageId, emoji.orEmpty()).copy(before = before, nextAt = now() + REACT_WAIT)))
        }
    }

    private fun newOp(kind: DmOpKind, target: String, text: String) = DmOp(randomBytes(MESSAGE_ID_BYTES).b64(), kind, target, text)

    /** 링크의 제목을 읽는 동안 잠깐 붙잡아 둔 글. 그 뒤에 쓴 글도 차례를 지켜 기다린다. 앱이 꺼지면 풀린다. */
    private val held = MutableStateFlow(emptySet<String>())
    /** [read]가 읽은 제목을 [id]에 붙인다. 그사이 고쳤거나 지웠으면 붙이지 않는다. */
    suspend fun withLinkTitle(peer: String, id: String, read: suspend (link: String) -> String?) {
        val link = chat(peer)?.messages?.firstOrNull { it.id == id }?.let { firstLink(it.text) } ?: return
        held.update { it + id }
        try {
            val title = read(link)?.let(::cleanTitle) ?: return
            // 그사이 모두 지웠으면 빈 대화를 되살리지 않는다.
            if (chat(peer)?.messages?.any { it.id == id } != true) return
            // 글은 이미 저장됐다. 제목을 못 적었다고 보내지 못한 것으로 알리지 않는다.
            runCatching { updateMessage(peer, id) { if (it.parts.isEmpty() && it.state == DmSendState.WAITING && firstLink(it.text) == link) it.copy(linkTitle = title) else it } }
        } finally { held.update { it - id } }
    }

    private fun queue(peer: String, body: String, dccon: String?, replyTo: String?, photo: DmPhoto? = null): String {
        require(peer != me)
        val id = randomBytes(MESSAGE_ID_BYTES).b64()
        updateChat(peer) {
            it.wakeKey().copy(accepted = true, blocked = false, reactedId = null, draft = if (dccon == null && photo == null) "" else it.draft, draftReply = null,
                messages = (it.messages + DmMessage(id, true, body, now(), DmSendState.WAITING, dccon = dccon, replyTo = replyTo, ttl = it.timer, photo = photo)).takeLast(MAX_MESSAGES))
        }
        return id
    }

    fun retry(peer: String, messageId: String) {
        topSeenAt.update { it - peer } // 전에 보낸 같은 글이 남아 있을 수 있어, 그 뒤 것만 보게 맨 위를 새로 본다
        updateChat(peer) { c ->
            c.wakeKey().copy(messages = c.messages.map { if (it.id == messageId && it.state == DmSendState.FAILED) it.copy(state = DmSendState.WAITING, tries = it.tries.coerceAtMost(1), failReason = null, goneAt = null) else it })
        }
    }

    /** 내가 보낸 글을 둘 다에게서 지운다. 여기서는 바로 없애고, 나간 적이 있으면 다음 [sync]가 상대 쪽을 지운다. */
    fun deleteMessage(peer: String, messageId: String) {
        updateChat(peer) { c ->
            val gone = c.messages.firstOrNull { it.mine && it.id == messageId } ?: return@updateChat c
            val left = gone.after != null || gone.state == DmSendState.SENT || gone.state == DmSendState.READ
            c.copy(messages = c.messages.filter { it !== gone }, ops = c.ops.filter { it.target != messageId }, deleted = (c.deleted + messageId).takeLast(MAX_MESSAGES),
                recalls = c.recalls + (if (left) listOf(DmRecall(messageId, cleaned = gone.state == DmSendState.READ, after = gone.after ?: 0L)) else emptyList()) + c.ops.filter { it.target == messageId }.halfSent())
        }
    }

    /** 새 글을 읽고, 온 키에 답하고, 기다리던 메시지를 보낸다. [DmProblem.NONE]이면 끝까지 했다. */
    suspend fun sync(): DmProblem = guarded {
        expire()
        receive().also { if (it == DmProblem.NONE) for (peer in _state.value.chats.map { it.peer }) { cleanRecalled(peer); flush(peer) } }
    }

    /** 간격을 두느라 못 보낸 글만 보낸다. 앱이 삭제하는 동안에도 사용자가 누른 보내기는 끝까지 나가야 한다. */
    suspend fun sendWaiting(): DmProblem = guarded {
        for (c in _state.value.chats) if (c.hasOutgoing(now())) flush(c.peer)
        DmProblem.NONE
    }

    /** 상대 방명록의 맨 위 글 번호를 마지막으로 본 때. */
    private val topSeenAt = MutableStateFlow(emptyMap<String, Long>())
    /** 지난번에 상대 방명록에서 안 보인 내 글. */
    @Volatile private var missing = emptySet<String>()
    /** 한 번 더 보면 읽음인지 알 수 있다. */
    val almostRead get() = missing.isNotEmpty()

    /**
     * 상대 방명록에서 내 글이 없어졌는지 보고 읽음으로 바꾼다. 상대 방명록을 못 읽었거나 거기까지 다 못 봤으면 그대로 둔다.
     * 읽음을 기다리는 글이 없으면 요청하지 않는다.
     */
    suspend fun checkRead(peer: String): DmProblem = guarded {
        val open = chat(peer)?.takeIf { it.awaitsRead }?.messages.orEmpty().filter { it.mine && it.state == DmSendState.SENT }
        if (open.isEmpty()) return@guarded DmProblem.NONE
        val before = missing
        missing = emptySet()
        val present = mutableSetOf<String>()
        val places = HashMap<String, Long>()
        var top = 0L
        var lowest = Long.MAX_VALUE
        for (page in 1..READ_PAGES) {
            val read = guestbook.read(peer, page) ?: return@guarded DmProblem.NONE
            if (read.viewer != me) return@guarded DmProblem.NONE
            // 상대 키가 바뀌어 다시 보낸 글은 옛 키로 쓴 것이 남아 있어도 새로 보낸 것만 본다.
            for (entry in read.entries) if (entry.writer == me) messageIds(entry.memo).filter { id -> open.any { it.id == id && entry.no > (it.after ?: 0L) } }.forEach { id -> present += id; places[id] = minOf(places[id] ?: entry.no, entry.no) }
            top = maxOf(top, read.entries.maxOfOrNull { it.no } ?: 0L)
            lowest = if (!read.hasNext) -1L else minOf(lowest, read.entries.minOfOrNull { it.no } ?: lowest)
            if (open.all { it.id in present || lowest <= (it.after ?: 0L) }) break
        }
        // 디시가 목록을 한 번 비워 보내거나 넘겨 보는 사이 글이 당겨져 놓칠 수 있다. 두 번 이어서 없을 때만 읽은 것으로 본다.
        missing = open.filter { it.id !in present && lowest <= (it.after ?: 0L) }.map { it.id }.toSet()
        val read = missing intersect before
        missing = missing - read
        updateChat(peer) { c -> c.copy(peerTopNo = maxOf(c.peerTopNo, top), settled = c.settled || read.isNotEmpty(),
            // 자리를 본 글은 다음부터 거기까지만 넘겨 보면 된다(그 뒤로 글이 많이 쌓여도 읽음을 안다).
            messages = c.messages.map { if (!it.mine || it.state != DmSendState.SENT) it else if (it.id in read) it.copy(state = DmSendState.READ)
                else places[it.id]?.let { no -> it.copy(after = maxOf(it.after ?: 0L, no - 1)) } ?: it }) }
        topSeenAt.update { it + (peer to now()) }
        DmProblem.NONE
    }

    /** 디시가 끝내 안 지워 준 글. 키 글은 확인할 때마다 다시 보이므로 또 지우려 들지 않게 한다. */
    private val refused = mutableSetOf<String>()

    /** 읽은 글 하나를 내 방명록에서 지운다. 못 지웠으면 false: 잠깐 쉬었다 다시 한다(로그인이 풀렸으면 그사이 새 글 확인이 알아챈다). */
    suspend fun cleanOne(): Boolean {
        var cleaned = false
        guarded {
            val next = _state.value.trash.firstOrNull() ?: return@guarded DmProblem.NONE
            val answer = guestbook.delete(me, next.post)
            val done = answer == true
            // 안 되면 다른 글이 막히지 않게 뒤로 미룬다. 거절한 것은 몇 번만 더 해 본다(이미 손으로 지운 글일 수 있다). 답이 없는 것은 연결 탓이라 세지 않는다.
            val giveUp = answer == false && next.tries + 1 >= MAX_TRIES
            if (giveUp) refused += next.post
            update { s -> s.copy(chats = if (done || giveUp) s.chats.map { if (next.post in it.keyPosts) it.copy(keyPosts = it.keyPosts - next.post) else it } else s.chats,
                trash = s.trash.filter { it.post != next.post } +
                if (done || giveUp) emptyList() else listOf(if (answer == null) next else next.copy(tries = next.tries + 1))) }
            cleaned = done
            DmProblem.NONE
        }
        return cleaned
    }

    private suspend fun guarded(work: suspend () -> DmProblem): DmProblem = network.withLock {
        if (stopping || !_state.value.enabled) return DmProblem.NONE
        try {
            coroutineScope {
                running = coroutineContext.job
                work()
            }
        } catch (_: CancellationException) {
            // 앱이 끝나서면 그대로 멈추고, 끄기·모두 지우기가 멈춘 것이면 조용히 끝낸다.
            currentCoroutineContext().ensureActive()
            DmProblem.NONE
        } catch (_: Flooded) {
            DmProblem.FLOODED
        } catch (_: DmElsewhere) {
            DmProblem.OTHER_TAB
        } catch (e: Exception) {
            if (e is GallogBlocked) return DmProblem.GALLOG_BUSY
            // 연결 문제는 읽기·쓰기가 답으로 알린다. 여기까지 온 것은 저장소다(PC 보안 저장소는 여러 예외를 낸다).
            DmProblem.STORAGE
        }
    }

    private class Flooded : Exception()
    /** 도배로 막혔으면 던진다: 보낼 글은 "기다리는 중"으로 남아 풀린 뒤 이어서 나간다. */
    private suspend fun write(peer: String, memo: String): GuestbookSendResult {
        checkFlood()
        // 앱을 다시 켜도 한도를 넘지 않게 쓰기 전에 적어 둔다.
        updateChat(peer) { it.copy(writes = it.recentWrites() + now()) }
        val result = guestbook.write(peer, memo)
        val reason = (result as? GuestbookSendResult.Failed)?.reason ?: return result
        if ("도배" in reason) { update { it.copy(writeAfter = now() + FLOOD_WAIT) }; throw Flooded() }
        // "방금 작성한 글과 동일합니다.": 갔는지 몰라 다시 보낸 글이 실은 올라가 있다(암호문은 매번 달라 우연히 같을 수 없다).
        return if ("동일" in reason) GuestbookSendResult.Sent else result
    }
    private fun checkFlood() { if (_state.value.writeAfter - now() in 1..FLOOD_WAIT) throw Flooded() }

    /** 디시는 같은 방명록에 1분에 6개째 쓰면 약 10분 막는다(2026-12-24 두 번 잼). */
    private fun DmChat.recentWrites() = writes.filter { now() - it in 0 until WRITE_WINDOW }

    /** 지금 써도 되는지. 처음 둘은 바로, 이어 쓸수록 간격을 벌려 1분에 5개를 넘기지 않는다. 기다리는 동안 쌓인 메시지는 한 글에 묶인다. */
    private fun mayWrite(peer: String): Boolean {
        val recent = chat(peer)?.recentWrites().orEmpty()
        val gap = WRITE_GAPS.getOrNull(recent.size) ?: return false
        return recent.isEmpty() || now() - recent.last() >= gap
    }

    private suspend fun receive(): DmProblem {
        val last = _state.value.lastNo
        val fresh = mutableListOf<DmEntry>()
        val seen = mutableListOf<DmEntry>()
        var top = last
        // 처음 켤 때는 앞 3쪽에서만 찾는다. 그 뒤로는 지난번 글까지 읽는다.
        for (page in 1..if (last == 0L) FIRST_PAGES else MAX_PAGES) {
            val read = guestbook.read(me, page) ?: return DmProblem.OFFLINE
            // 로그인이 풀리면 비밀글이 빠진 목록이 온다. 그걸 "새 글 없음"으로 보고 넘어가면 메시지를 영영 놓친다.
            if (read.viewer != me) return DmProblem.LOGIN
            // 다음 쪽이 있다더니 비어 왔다. 끝으로 보면 그 뒤 글을 놓치니 다음에 다시 읽는다.
            if (page > 1 && read.numbers.isEmpty()) return DmProblem.OFFLINE
            seen += read.entries
            fresh += read.entries.filter { it.no > last }
            // 앞쪽을 읽은 뒤 누가 글을 지우면 이 쪽 첫 글이 앞쪽으로 당겨 가 빠진다. 앞쪽을 한 번 더 본다.
            if (page > 1) fresh += (guestbook.read(me, page - 1)?.takeIf { it.viewer == me } ?: return DmProblem.OFFLINE).entries.filter { it.no > last }
            top = maxOf(top, read.numbers.maxOrNull() ?: 0L)
            if (!read.hasNext || read.numbers.isEmpty() || read.numbers.any { it <= last }) break
        }
        val entries = fresh.distinctBy { it.no }.sortedBy { it.no }
        update { s ->
            entries.filter { it.writer != me }.fold(s) { state, entry -> parseDmMemo(entry.memo).fold(state) { now, wire -> take(now, entry, wire) } }
                .copy(lastNo = maxOf(top, entries.lastOrNull()?.no ?: 0L), lastCheckedAt = now())
                .withKeyPosts(seen)
        }
        return DmProblem.NONE
    }

    /** 받아 둔 키가 적힌 글을 적어 둔다. 이미 지난 글도 보아, 전에 남은 것도 지운다. */
    private fun DmState.withKeyPosts(seen: List<DmEntry>) = copy(chats = chats.map { c ->
        val known = (listOfNotNull(c.keys) + c.oldKeys).mapNotNull { it.peerPublic }
        val posts = seen.filter { e -> e.writer == c.peer && e.post.isNotEmpty() && e.post !in refused &&
            parseDmMemo(e.memo).let { wires -> wires.isNotEmpty() && wires.all { it is DmWire.Key && it.publicKey.b64() in known } } }.map { it.post }
        if (c.keyPosts.containsAll(posts)) c else c.copy(keyPosts = (c.keyPosts + posts).distinct())
    })

    private fun take(state: DmState, entry: DmEntry, wire: DmWire): DmState {
        val old = state.chats.firstOrNull { it.peer == entry.writer }
        // 키만 와서 아직 안 보이는 대화도 안내 줄 때문에 새 요청으로 뜨지 않게 버린다.
        if (state.onlyMine && (old == null || !old.accepted && !old.blocked && old.messages.isEmpty())) return state
        // 차단 중에도 바뀐 키는 받아 둔다. 버리면 풀어도 서로 못 읽는다(답은 flush가 막는다).
        // 요청을 안 받기로 했으면 이미 와 있는 요청의 새 글도 버린다. 지우거나 고친 것은 듣는다.
        if (old != null && (old.blocked || state.onlyMine && !old.accepted) && wire is DmWire.Message) return state.copy(chats = state.chats.map { if (it === old) it.whileBlocked(wire.sealed) else it })
        // 모르는 사람이 끝없이 대화를 만들지 못하게, 가득 차면 가장 오래된 요청을 뺀다.
        val crowd = if (old != null) null else state.chats.filter { !it.accepted && !it.blocked }.takeIf { it.size >= MAX_REQUESTS }?.first()
        val chat = (old ?: DmChat(entry.writer)).copy(nick = entry.nick)
        val next = when (wire) {
            is DmWire.Key -> chat.withPeerKey(wire, entry)
            is DmWire.Message -> chat.withMessage(wire.sealed, entry)
        }
        return state.copy(chats = if (old == null) state.chats.filter { it !== crowd } + next else state.chats.map { if (it.peer == next.peer) next else it })
    }

    private fun DmChat.withPeerKey(wire: DmWire.Key, entry: DmEntry): DmChat {
        val key = wire.publicKey.b64()
        val known = keys?.peerPublic
        fun knows(k: DmKeys) = wire.echo.contentEquals(keyEcho(k.myPublic.unb64()!!))
        val knowsMine = keys != null && knows(keys)
        // 상대가 이 기기 것이 아닌 내 키를 안다: 이 계정의 다른 기기가 대화를 이어 갔다. 여기서 또 답하면 두 기기가 키를 끝없이 뺏는다.
        // 이 기기가 먼저 말을 건 대화(accepted)면 옛 기기에 하던 답이니 여기서 새로 잇는다.
        val elsewhere = !knowsMine && (otherDevice || ((peerKnows || !accepted) && wire.echo.any { it != 0.toByte() } && oldKeys.none(::knows)))
        val mine = keys ?: newKeys()
        val next = mine.copy(peerPublic = key)
        // 쓸 수 없는 키면 버린다(깨진 글이나 장난).
        if (runCatching { DmSession(curve, me, peer, next) }.isFailure) return this
        val changed = known != null && known != key
        return copy(
            keys = next,
            oldKeys = if (changed) (listOf(mine) + oldKeys).take(MAX_OLD_KEYS) else oldKeys,
            needsReply = !knowsMine && !elsewhere,
            // 상대가 내 지금 키를 모르면 메시지보다 키가 먼저 가야 한다.
            keyPosted = knowsMine,
            peerKnows = knowsMine,
            settled = settled && knowsMine && !changed, peerWrote = peerWrote && knowsMine && !changed,
            // 다른 사람일 수도 있어 사진은 다시 눌러야 보인다.
            showsPhotos = showsPhotos.takeIf { !changed || it == false },
            keyTries = 0, keyNextAt = 0L,
            otherDevice = elsewhere,
            unread = if (elsewhere && !blocked) unread.coerceAtLeast(1) else unread,
            problem = null,
            verified = verified && !changed,
            holdForNewKey = holdForNewKey || (changed && verified),
            recalls = if (changed) recalls.map { it.copy(memo = null) } else recalls,
            ops = if (changed) ops.map { it.copy(parts = emptyList(), sentParts = 0) } else ops,
            safetyNumber = safetyNumber(me, next.myPublic.unb64()!!, peer, wire.publicKey),
            // 옛 키로 잠가 둔 조각은 상대가 못 읽으니, 아직 하나도 안 간 글은 새 키로 다시 잠근다.
            // 아직 안 읽힌 글은 상대가 옛 키와 함께 잃었을 수 있어, "보냄"으로 두지 않고 다시 보낼 수 있게 한다.
            messages = messages.map { m ->
                if (!changed || !m.mine || m.state == DmSendState.READ) m
                else if (m.state != DmSendState.SENT) m.copy(parts = emptyList(), sentParts = 0)
                else m.copy(state = DmSendState.FAILED, failReason = MAYBE_LOST)
            } +
                if (changed) listOf(notice("key:${entry.no}", "상대의 암호 키가 바뀌었어요", entry.at)) else emptyList()
        )
    }

    private fun DmChat.sessionOf(sealed: DmSealed) = (listOfNotNull(keys) + oldKeys).filter { it.peerPublic != null }
        .firstNotNullOfOrNull { k -> runCatching { DmSession(curve, me, peer, k) }.getOrNull()?.takeIf { it.id.contentEquals(sealed.session) } }

    /** 차단한 사람의 글은 버린다. 전에 보낸 글을 지우거나 고친 것만 듣는다. 반응은 버려도 못 읽은 글이 생기지 않는다. */
    private fun DmChat.whileBlocked(sealed: DmSealed): DmChat {
        // 이미 받은 글을 상대가 다시 보낸 것이다. 버린 글이 아니다.
        if (sealed.messageId in deleted || messages.any { !it.mine && it.id == sealed.messageId }) return this
        val piece = sessionOf(sealed)?.open(sealed) ?: return copy(dropped = true)
        val (chat, body) = joined(sealed, piece)
        return when (body?.kind) {
            DmBody.DELETE -> chat.recalledByPeer(body.content.b64(), sealed.messageId)
            DmBody.EDIT -> chat.changedByPeer(body, sealed.messageId)
            DmBody.REACT -> chat
            DmBody.TIMER -> chat.timerByPeer(body, sealed.messageId)
            else -> if (sealed.messageId in chat.partial) chat else chat.copy(dropped = true)
        }
    }

    private fun DmChat.withMessage(sealed: DmSealed, entry: DmEntry): DmChat {
        val session = sessionOf(sealed)
            // 이 계정의 다른 기기나 지운 앱이 하던 대화.
            // 상대가 이 기기 키를 이미 썼거나 볼 시간이 충분했는데 모르는 키로 왔으면 다른 기기로 옮겨 간 것이다.
            // 키를 올린 적이 없는데 글이 왔으면 다른 기기가 답한 것이다. 이 기기가 곧 키를 올릴 참이면 엇갈린 옛 글이라 넘긴다.
            ?: return if (!peerKnows && (if (keyPosted) entry.at < keyPostedAt + 30 * MINUTE else accepted && (needsReply || messages.any { it.state == DmSendState.WAITING }))) this
                else copy(otherDevice = true, unread = if (otherDevice) unread else unread.coerceAtLeast(1))
        val piece = session.open(sealed) ?: return this
        val current = keys?.takeIf { it.peerPublic != null }?.let { DmSession(curve, me, peer, it).id.contentEquals(sealed.session) } == true
        // 상대가 내 지금 키로 잠갔으면 이 기기와 이어져 있다.
        return (if (current) copy(peerKnows = true, settled = true, peerWrote = true, keyPosted = true, needsReply = false, otherDevice = false) else this).withPiece(sealed, piece, entry)
    }

    /** 조각을 모은다. 다 모였으면 내용도 준다. */
    private fun DmChat.joined(sealed: DmSealed, piece: ByteArray): Pair<DmChat, DmBody?> {
        val id = sealed.messageId
        val parts = partial[id].orEmpty() + (sealed.index to piece.b64())
        if (parts.size < sealed.total) return copy(partial = (partial + (id to parts)).entries.toList().takeLast(MAX_PARTIAL).associate { it.key to it.value }) to null
        return copy(partial = partial - id) to DmBody.of(parts.entries.sortedBy { it.key }.fold(ByteArray(0)) { all, p -> all + p.value.unb64()!! })
    }

    private fun DmChat.withPiece(sealed: DmSealed, piece: ByteArray, entry: DmEntry): DmChat {
        val id = sealed.messageId
        val chat = if (entry.post.isEmpty()) this else copy(inbox = inbox + (id to (inbox[id].orEmpty() + entry.post).distinct()))
        // 상대가 확인을 못 받아 다시 보낸 글은 버린다.
        if (id in deleted || messages.any { !it.mine && it.id == id }) return chat
        val (done, whole) = chat.joined(sealed, piece)
        val body = whole ?: return done
        val seen = done.ackedUpTo(body.ack)
        if (body.kind == DmBody.DELETE) return seen.recalledByPeer(body.content.b64(), id)
        if (body.kind == DmBody.EDIT || body.kind == DmBody.REACT) return seen.changedByPeer(body, id)
        if (body.kind == DmBody.TIMER) return seen.timerByPeer(body, id)
        var kind = body.kind
        var content = body.content
        /** 앞쪽 [size]바이트를 떼고 그다음 1바이트를 종류로 읽는다. */
        fun unwrap(size: Int) = content.copyOf(size).also { kind = content[size].toInt().toChar(); content = content.copyOfRange(size + 1, content.size) }
        val ttl = if (kind == DmBody.TIMED && content.size > 4) unwrap(4).int().toLong().takeIf { it in DM_TIMERS } ?: 0L else 0L
        val replyTo = if (kind == DmBody.REPLY && content.size > MESSAGE_ID_BYTES) unwrap(MESSAGE_ID_BYTES).b64() else null
        val titleEnd = if (kind == DmBody.LINK && content.isNotEmpty()) 1 + (content[0].toInt() and 0xff) else 0
        val linkTitle = if (titleEnd in 1..content.size) content.copyOfRange(1, titleEnd).decodeToString().let(::cleanTitle).also { kind = DmBody.TEXT; content = content.copyOfRange(titleEnd, content.size) } else null
        val text = content.decodeToString()
        val dccon = text.takeIf { kind == DmBody.DCCON && DCCON_PATH.matches(it) }
        val photo = if (kind == DmBody.PHOTO) DmPhoto.of(content) else null
        val shown = if (photo != null) PHOTO_TEXT else if (dccon != null) DCCON_TEXT else if (kind == DmBody.TEXT) text else NEWER_APP
        // 앱을 새로 깔아 자동 삭제를 정한 것을 모르면 상대가 쓰는 시간을 따른다.
        val known = if (ttl > 0 && seen.timerOrder == 0L) seen.copy(timer = ttl, timerOrder = 1L) else seen
        return known.copy(unread = unread + 1, reactedId = null, messages = (seen.messages + DmMessage(id, false, shown, entry.at, dccon = dccon, replyTo = replyTo, ttl = ttl, linkTitle = linkTitle?.takeIf { firstLink(text) != null }, photo = photo)).takeLast(MAX_MESSAGES))
    }

    /** 상대가 답장에 적은, 마지막으로 읽은 내 글까지 읽음으로. 상대 키가 바뀌기 전 글은 새 기기가 못 봤으니 두고 본다. */
    private fun DmChat.ackedUpTo(id: String?): DmChat {
        val last = messages.indexOfFirst { it.mine && it.id == id }
        val from = messages.indexOfLast { it.notice && it.id.startsWith("key:") }
        return if (last < 0) this else copy(messages = messages.mapIndexed { i, m -> if (i in from..last && m.mine && m.state == DmSendState.SENT) m.copy(state = DmSendState.READ) else m })
    }

    /** 상대가 자기 글을 고쳤거나([DmBody.EDIT], 상대 글만) 어느 글에 반응했다. [request]는 그 일이 담긴 글이라 치운다. */
    private fun DmChat.changedByPeer(body: DmBody, request: String): DmChat {
        if (body.content.size < MESSAGE_ID_BYTES) return this
        val target = body.content.copyOf(MESSAGE_ID_BYTES).b64()
        val text = body.content.copyOfRange(MESSAGE_ID_BYTES, body.content.size).decodeToString()
        val reaction = body.kind == DmBody.REACT && (text.isEmpty() || isReaction(text))
        return copy(deleted = (deleted + request).takeLast(MAX_MESSAGES),
            reactedId = if (reaction && text.isNotEmpty() && messages.any { it.mine && it.id == target }) target else reactedId,
            messages = messages.map { m ->
                if (m.id != target || m.notice) m
                else if (body.kind == DmBody.REACT) { if (reaction) m.copy(peerReaction = text.ifEmpty { null }) else m }
                else if (m.mine || !m.isText || text.isBlank()) m else m.withText(text).copy(edited = true)
            })
    }

    /** 상대가 자동 삭제 시간을 바꿨다. 내가 더 나중에 정했으면 내 것을 둔다(상대 앱도 그것을 따른다). */
    private fun DmChat.timerByPeer(body: DmBody, request: String): DmChat {
        val done = copy(deleted = (deleted + request).takeLast(MAX_MESSAGES))
        val (seconds, order) = body.content.drop(MESSAGE_ID_BYTES).toByteArray().decodeToString().split(':').mapNotNull { it.toLongOrNull() }.takeIf { it.size == 2 } ?: return done
        if (seconds !in DM_TIMERS || order !in 1..MAX_ORDER || order < timerOrder || (order == timerOrder && seconds <= timer)) return done
        return done.copy(timer = seconds, timerOrder = order, ops = ops.filterNot { it.kind == DmOpKind.TIMER && it.untouched },
            // 1은 글만 보고 따라 맞춘 것이라 아직 알리지 않았다.
            messages = if (seconds == timer && timerOrder != 1L) messages else messages + notice("timer:$request", timerNotice("상대가 ", seconds), now()))
    }

    /** 상대가 자기 글 [id]를 지웠다. [request]는 그 부탁이 담긴 글이라 같이 치운다. */
    private fun DmChat.recalledByPeer(id: String, request: String): DmChat {
        val unseen = messages.filter { !it.mine && !it.notice }.takeLast(unread).count { it.id == id }
        return copy(messages = messages.filterNot { !it.mine && it.id == id }, ops = ops.filter { it.target != id }, partial = partial - id, unread = (unread - unseen).coerceAtLeast(0),
            deleted = (deleted + id + request).takeLast(MAX_MESSAGES))
    }

    private fun recallFailed(peer: String, id: String) = updateChat(peer) { c ->
        val recall = c.recalls.firstOrNull { it.id == id } ?: return@updateChat c
        if (recall.tries + 1 < MAX_TRIES) c.copy(recalls = c.recalls.map { if (it.id == id) it.copy(tries = it.tries + 1, nextAt = now() + (it.tries + 1) * MINUTE) else it })
        else c.copy(recalls = c.recalls.filter { it.id != id }, messages = c.messages + notice("recall:$id", "상대에게서 지우지 못한 글이 있어요", now()))
    }

    private fun opFailed(peer: String, id: String) = updateChat(peer) { c ->
        val op = c.ops.firstOrNull { it.id == id } ?: return@updateChat c
        if (op.tries + 1 < MAX_TRIES) c.copy(ops = c.ops.map { if (it.id == id) it.copy(tries = it.tries + 1, nextAt = now() + (it.tries + 1) * MINUTE) else it })
        // 반응은 못 갔으면 화면에서도 뺀다. 고친 글은 서로 다르게 보이므로 알린다.
        else if (op.kind == DmOpKind.REACT) c.copy(ops = c.ops.filter { it.id != id }, messages = c.messages.map { if (it.id == op.target && it.myReaction == op.text.ifEmpty { null }) it.copy(myReaction = op.before) else it })
        else c.copy(ops = c.ops.filter { it.id != id }, recalls = c.recalls + listOf(op.copy(tries = op.tries + 1)).halfSent(), messages = c.messages + notice("edit:$id", if (op.kind == DmOpKind.TIMER) "자동 삭제를 바꾼 것을 상대에게 알리지 못했어요" else "상대에게는 고치기 전 글로 보일 수 있어요", now()))
    }

    /** 지운 내 글을 상대 방명록에서 없앤다. 이미 받아 갔을 상대 앱에는 [flush]가 지우라고 알린다. */
    private suspend fun cleanRecalled(peer: String) {
        for (recall in chat(peer)?.recalls.orEmpty()) {
            if (recall.cleaned || now() < recall.nextAt) continue
            // 상대 방명록이 계속 안 열려도 끝없이 묻지 않게, 답을 못 받은 것도 센다.
            if (cleanPeer(peer, recall) == true) updateChat(peer) { c -> c.copy(recalls = c.recalls.map { if (it.id == recall.id) it.copy(cleaned = true) else it }) } else recallFailed(peer, recall.id)
        }
    }

    /** 상대 방명록에서 내 글 [recall]의 조각을 모두 지운다. 디시가 거절하면 false, 연결이 안 되면 null. */
    private suspend fun cleanPeer(peer: String, recall: DmRecall): Boolean? {
        var page = 1
        repeat(MAX_CLEAN_READS) {
            val read = guestbook.read(peer, page) ?: return null
            // 방명록이 막혀 내 글도 안 보인다. 상대 앱에 알리는 쪽에 맡긴다.
            if (read.viewer != me) return true
            // 상대가 아직 안 읽었을 수 있는 다른 메시지와 한 글에 묶여 있으면 두고, 상대 앱이 받아서 지우게 한다.
            val done = chat(peer)?.let { c -> c.deleted + c.recalls.map { it.id } + c.messages.filter { it.mine && it.state == DmSendState.READ }.map { it.id } }.orEmpty().toSet()
            val mine = read.entries.filter { it.writer == me && messageIds(it.memo).let { ids -> recall.id in ids && done.containsAll(ids) } }
            for (entry in mine) if (!(guestbook.delete(peer, entry.post) ?: return null)) return false
            // 지우면 뒤쪽 글이 당겨 오니 같은 쪽을 다시 본다.
            if (mine.isEmpty()) { if (!read.hasNext || read.numbers.isEmpty() || read.numbers.any { it <= recall.after }) return true; page++ }
        }
        return true
    }

    private suspend fun flush(peer: String) {
        val chat = chat(peer) ?: return
        if (chat.otherDevice) return
        val waiting = chat.messages.any { it.state == DmSendState.WAITING }
        if (!chat.blocked && (chat.needsReply || (waiting && !chat.keyPosted)) && !postKey(chat, byUser = waiting && chat.accepted && !chat.holdForNewKey)) return
        if (chat(peer)?.hasOutgoing(now()) == true) checkFlood()
        while (mayWrite(peer) && sendSome(peer)) { }
    }

    /** 보낼 조각 하나: 메시지, 지우라는 부탁, 수정·반응. */
    private enum class PieceOf { MESSAGE, RECALL, OP }
    private class Piece(val id: String, val of: PieceOf, val part: String)

    /** 밀린 것을 글 하나에 들어가는 만큼 보낸다. 더 보낼 것이 있을 수 있으면 true. */
    private suspend fun sendSome(peer: String): Boolean {
        val ready = chat(peer)?.takeIf { it.connected && !it.holdForNewKey && !it.otherDevice } ?: return false
        val due = ready.recalls.filter { it.cleaned && now() >= it.nextAt }
        val waiting = if (ready.blocked) emptyList() else ready.messages.filter { it.state == DmSendState.WAITING }.takeWhile { it.id !in held.value }
        val ops = if (ready.blocked) emptyList() else ready.readyOps(now())
        if (due.isEmpty() && waiting.isEmpty() && ops.isEmpty()) return false
        // 반응 때문에 1분 한도를 다 써서 정작 메시지가 밀리지 않게 한다.
        if (due.isEmpty() && waiting.isEmpty() && ops.all { it.kind == DmOpKind.REACT } && ready.recentWrites().size >= REACT_WRITES) return false
        // 상대가 읽고 지웠는지 가리려면 새 글이 어디쯤 놓이는지 알아야 한다. 본 지 오래됐을 때만 본다.
        if (now() - (topSeenAt.value[peer] ?: 0L) !in 0..TOP_FRESH) guestbook.read(peer, 1)?.takeIf { it.viewer == me }?.let { page ->
            topSeenAt.update { it + (peer to now()) }
            updateChat(peer) { it.copy(peerTopNo = maxOf(it.peerTopNo, page.entries.maxOfOrNull { e -> e.no } ?: 0L)) }
        }
        val chat = seal(peer, waiting.map { it.id }.toSet(), due.map { it.id }.toSet(), ops.map { it.id }.toSet())
        // 갔는지 모르는 글부터 보낸다. 실제로는 이미 갔을 수 있어, 뒤로 미루면 "여기까지 읽음"이 그 앞에 끼어든 글까지 덮는다.
        val pieces = chat.messages.filter { m -> m.state == DmSendState.WAITING && waiting.any { it.id == m.id } }.sortedByDescending { it.tries > 0 }.flatMap { m -> m.parts.drop(m.sentParts).map { Piece(m.id, PieceOf.MESSAGE, it) } } +
            chat.recalls.filter { r -> due.any { it.id == r.id } }.map { Piece(it.id, PieceOf.RECALL, it.memo!!) } +
            chat.ops.filter { o -> ops.any { it.id == o.id } }.flatMap { o -> o.parts.drop(o.sentParts).map { Piece(o.id, PieceOf.OP, it) } }
        if (pieces.isEmpty()) return false
        val batch = pieces.take(fitInOneMemo(pieces.map { it.part }))
        val messages = batch.filter { it.of == PieceOf.MESSAGE }.groupingBy { it.id }.eachCount()
        val recalls = batch.filter { it.of == PieceOf.RECALL }.map { it.id }
        val changes = batch.filter { it.of == PieceOf.OP }.groupingBy { it.id }.eachCount()
        when (val result = write(peer, messageMemo(batch.map { it.part }))) {
            GuestbookSendResult.Sent -> {
                updateChat(peer) { c -> c.copy(recalls = c.recalls.filter { it.id !in recalls },
                    ops = c.ops.mapNotNull { o -> val sent = o.sentParts + (changes[o.id] ?: 0); if (sent > 0 && sent >= o.parts.size) null else o.copy(sentParts = sent) }) }
                messages.forEach { (id, count) -> partsSent(peer, id, count) }
                return true
            }
            is GuestbookSendResult.Failed -> messages.keys.forEach { id -> updateMessage(peer, id) { it.copy(state = DmSendState.FAILED, failReason = reasonOf(result)) } }
            is GuestbookSendResult.Unknown -> messages.keys.forEach { id -> updateMessage(peer, id) {
                if (it.tries + 1 >= MAX_TRIES) it.copy(state = DmSendState.FAILED, failReason = UNSTABLE) else it.copy(tries = it.tries + 1)
            } }
        }
        recalls.forEach { recallFailed(peer, it) }
        changes.keys.forEach { opFailed(peer, it) }
        return false
    }

    /** 아직 안 잠근 것을 잠근다. 조각을 먼저 저장해, 다시 보내도 똑같은 글이 가서 받는 쪽이 겹친 것을 버리게 한다. */
    private fun seal(peer: String, messages: Set<String>, recalls: Set<String>, ops: Set<String>): DmChat = updateChat(peer) { c ->
        val session = DmSession(curve, me, peer, c.keys!!)
        val ack = c.messages.lastOrNull { !it.mine && !it.notice }?.id?.takeIf { c.unread == 0 && !c.dropped }
        c.copy(messages = c.messages.map { m ->
            if (!m.mine || m.id !in messages || m.parts.isNotEmpty()) m
            else m.copy(sentParts = 0, after = c.peerTopNo.coerceAtLeast(0L), parts = session.seal(m.id.unb64()!!,
                (if (m.photo != null) DmBody.PHOTO else if (m.dccon != null) DmBody.DCCON else if (m.linkTitle != null) DmBody.LINK else DmBody.TEXT).let { kind ->
                    val content = (m.linkTitle?.encodeToByteArray()?.let { byteArrayOf(it.size.toByte()) + it } ?: ByteArray(0)) + (m.photo?.bytes() ?: (m.dccon ?: m.text).encodeToByteArray())
                    val body = m.replyTo?.unb64()?.let { DmBody(DmBody.REPLY, ack, it + kind.code.toByte() + content) } ?: DmBody(kind, ack, content)
                    if (m.ttl == 0L) body else DmBody(DmBody.TIMED, ack, m.ttl.toInt().bytes() + body.kind.code.toByte() + body.content)
                }))
        }, recalls = c.recalls.map { r ->
            if (r.id !in recalls || r.memo != null) r else r.copy(memo = session.seal(randomBytes(MESSAGE_ID_BYTES), DmBody(DmBody.DELETE, null, r.id.unb64()!!)).single())
        }, ops = c.ops.map { o ->
            if (o.id !in ops || o.parts.isNotEmpty()) o
            else o.copy(parts = session.seal(o.id.unb64()!!, DmBody(when (o.kind) { DmOpKind.EDIT -> DmBody.EDIT; DmOpKind.REACT -> DmBody.REACT; DmOpKind.TIMER -> DmBody.TIMER }, null, o.target.unb64()!! + o.text.encodeToByteArray())))
        })
    }.chats.first { it.peer == peer }

    private fun partsSent(peer: String, messageId: String, count: Int) = updateChat(peer) { c ->
        val message = c.messages.firstOrNull { it.mine && it.id == messageId } ?: return@updateChat c
        if (message.sentParts + count < message.parts.size) return@updateChat c.copy(messages = c.messages.map { if (it === message) it.copy(sentParts = it.sentParts + count) else it })
        val sent = message.copy(state = DmSendState.SENT, parts = emptyList(), sentParts = 0, tries = 0)
        // 기다리는 사이 온 글이 있으면 실제로 나간 차례로 옮긴다. 상대가 마지막 글 뒤에 무엇을 못 봤는지 이 차례로 안다.
        val rest = c.messages.filter { it !== message }
        val to = rest.indexOfLast { it.state != DmSendState.WAITING } + 1
        c.copy(messages = rest.take(to) + (if (to > c.messages.indexOf(message)) sent.copy(at = now()) else sent) + rest.drop(to))
    }

    /**
     * 내 공개 키를 상대 방명록에 올린다. [byUser]는 보낼 글이 기다리는 때, 아니면 앱이 알아서 하는 답.
     * 안 되면 간격을 두고 [MAX_TRIES]번까지만 다시 한다(남의 방명록에 끝없이 쓰지 않게).
     */
    private suspend fun postKey(start: DmChat, byUser: Boolean): Boolean {
        val peer = start.peer
        val at = now()
        if (at < start.keyNextAt) return false
        // 답한 횟수를 세기 전에 본다. 막힌 동안 헛되이 세면 하루 한도를 다 쓴다.
        checkFlood()
        if (!mayWrite(peer)) return false
        val today = at / DAY
        val answered = if (start.replyDay == today) start.repliesToday else 0
        if (!byUser && answered >= MAX_CHAT_REPLIES) return false
        val automatic = !start.accepted
        if (automatic && _state.value.let { it.replyDay == today && it.repliesToday >= MAX_AUTO_REPLIES }) return false
        // 내가 처음 거는 말은 바로 쓴다. 막혔거나 없는 사람인지는 쓰기 답이 알려 준다.
        if (automatic || start.keyTries > 0) {
            val page = guestbook.read(peer, 1) ?: return keyFailed(peer, null)
            if (page.viewer != null && page.viewer != me) return false
            if (!page.writable) return keyFailed(peer, PEER_CLOSED)
            val posted = page.entries.filter { it.writer == me }.flatMap { parseDmMemo(it.memo) }.filterIsInstance<DmWire.Key>()
            val known = (listOfNotNull(start.keys) + start.oldKeys).map { it.myPublic }
            // 같은 계정의 다른 기기가 이미 답한 대화면 끼어들지 않는다(키가 둘이 되면 양쪽 다 못 읽는다).
            if (automatic && posted.any { it.publicKey.b64() !in known }) {
                updateChat(peer) { it.copy(otherDevice = true, needsReply = false, unread = it.unread.coerceAtLeast(1)) }
                return false
            }
            // 지난번에 갔는지 몰랐던 글이 실제로는 올라가 있다.
            val echo = keyEcho(start.keys?.peerPublic?.unb64())
            if (start.keyTries > 0 && posted.any { it.publicKey.b64() == start.keys?.myPublic && it.echo.contentEquals(echo) }) {
                updateChat(peer) { it.keySent(at) }
                return true
            }
        }
        val keys = update { s ->
            val counted = if (automatic) s.copy(replyDay = today, repliesToday = if (s.replyDay == today) s.repliesToday + 1 else 1) else s
            counted.copy(chats = counted.chats.map { if (it.peer == peer) it.copy(keys = it.keys ?: newKeys(), replyDay = today, repliesToday = answered + 1) else it })
        }.chats.first { it.peer == peer }.keys!!
        return when (val result = write(peer, keyMemo(keys.myPublic.unb64()!!, keys.peerPublic?.unb64()))) {
            GuestbookSendResult.Sent -> { updateChat(peer) { if (it.keys?.myPublic == keys.myPublic) it.keySent(at) else it }; true }
            is GuestbookSendResult.Failed -> keyFailed(peer, reasonOf(result))
            is GuestbookSendResult.Unknown -> keyFailed(peer, null)
        }
    }

    private fun DmChat.keySent(at: Long) = copy(keyPosted = true, keyPostedAt = at, needsReply = false, problem = null, keyTries = 0, keyNextAt = 0L)

    /** [reason]이 null이면 갔는지 모른다. 답을 못 한 채 포기해도 keyPosted가 false라 내가 글을 보내면 키부터 다시 올린다. */
    private fun keyFailed(peer: String, reason: String?): Boolean {
        updateChat(peer) {
            val tries = it.keyTries + 1
            val next = it.copy(keyTries = tries, keyNextAt = now() + if (reason == null) tries * MINUTE else 30 * MINUTE,
                needsReply = it.needsReply && tries < MAX_TRIES, problem = reason ?: it.problem)
            if (reason != null) next.failWaiting(reason) else if (tries >= MAX_TRIES) next.failWaiting(UNSTABLE) else next
        }
        return false
    }

    private fun updateMessage(peer: String, id: String, change: (DmMessage) -> DmMessage) =
        updateChat(peer) { c -> c.copy(messages = c.messages.map { if (it.id == id) change(it) else it }) }

    private fun newKeys(): DmKeys = curve.newPrivate().let { DmKeys(it.b64(), curve.publicOf(it).b64()) }

    private fun DmChat.withNewKeys(): DmChat { val mine = newKeys().copy(peerPublic = keys?.peerPublic); return copy(
        keys = mine, oldKeys = (listOfNotNull(keys) + oldKeys).take(MAX_OLD_KEYS), keyPosted = false, peerKnows = false, settled = false, peerWrote = false, keyTries = 0, keyNextAt = 0L,
        verified = false, recalls = recalls.map { it.copy(memo = null) }, ops = ops.map { it.copy(parts = emptyList(), sentParts = 0) }, safetyNumber = mine.peerPublic?.let { safetyNumber(me, mine.myPublic.unb64()!!, peer, it.unb64()!!) },
        messages = messages.map { if (it.state != DmSendState.SENT) it.copy(parts = emptyList(), sentParts = 0) else it }) }

    private fun DmChat.failWaiting(reason: String) =
        copy(messages = messages.map { if (it.state == DmSendState.WAITING) it.copy(state = DmSendState.FAILED, failReason = reason) else it })

    private fun notice(id: String, text: String, at: Long) = DmMessage(id, false, text, at, notice = true)
    private fun reasonOf(result: GuestbookSendResult.Failed) = when (result.reason) {
        GuestbookSendResult.RECIPIENT_REFUSED_REASON -> PEER_CLOSED
        GuestbookSendResult.RECIPIENT_GONE_REASON -> "탈퇴했거나 없는 사람이에요"
        else -> result.reason
    }

    companion object {
        const val PEER_CLOSED = "상대가 방명록을 막아 뒀어요"
        private val DCCON_PATH = Regex("[0-9A-Za-z]{8,600}")
        private const val DCCON_TEXT = "디시콘"
        private const val PHOTO_TEXT = "사진"
        private const val NEWER_APP = "새 버전 앱에서 보낸 글이에요. 앱을 업데이트하면 다음부터 볼 수 있어요"
        /** 읽음을 볼 때 상대 방명록에서 넘겨 보는 쪽 수. */
        private const val READ_PAGES = 3
        private const val MAX_CLEAN_READS = 8
        private const val FIRST_PAGES = 3
        private const val MAX_PAGES = 30
        private const val MAX_MESSAGES = 1000
        /** 터무니없이 큰 차례(2096년)를 보내 다시는 못 바꾸게 하는 것을 막는다. */
        private const val MAX_ORDER = 4_000_000_000_000L
        private const val MY_TIMER = "timer:me:"
        private const val MAX_OLD_KEYS = 3
        private const val MAX_PARTIAL = 20
        private const val MAX_REQUESTS = 100
        /** 모르는 사람에게 앱이 알아서 키로 답하는 하루 최대 수. */
        internal const val MAX_AUTO_REPLIES = 30
        /** 한 사람에게 앱이 알아서 키로 답하는 하루 최대 수. */
        internal const val MAX_CHAT_REPLIES = 5
        internal const val MAX_TRIES = 5
        internal const val MAYBE_LOST = "상대가 앱을 다시 깔았거나 기기를 바꿔서 못 봤을 수 있어요"
        private const val UNSTABLE = "연결이 불안정해요"
        /** 1분 동안 이미 쓴 수마다 앞 글 뒤로 둘 간격. 5개를 썼으면 가장 오래된 것이 [WRITE_WINDOW]를 벗어날 때까지 안 쓴다. */
        private val WRITE_GAPS = listOf(0L, 0L, 8_000L, 15_000L, 20_000L)
        private const val WRITE_WINDOW = 65_000L
        /** 반응을 바꾸는 사이 여러 번 보내지 않게 잠깐 기다린다. */
        private const val REACT_WAIT = 3_000L
        /** 1분에 이만큼 썼으면 반응만 담은 글은 더 쓰지 않는다. */
        private const val REACT_WRITES = 3
        private const val TOP_FRESH = 10 * 60_000L
        internal const val FLOOD_WAIT = 3 * 60_000L
        private const val MINUTE = 60_000L
        private const val DAY = 86_400_000L
    }
}

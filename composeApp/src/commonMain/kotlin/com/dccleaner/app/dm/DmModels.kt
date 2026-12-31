package com.dccleaner.app.dm

import androidx.compose.runtime.staticCompositionLocalOf
import com.dccleaner.app.ui.shared.AnimatedPicture
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow

/** 보낸 글의 상태. 읽음은 상대 앱이 읽은 글을 자기 방명록에서 지운 것으로 안다. */
enum class DmSendState { WAITING, SENT, READ, FAILED }

data class DmMessage(
    val id: String,
    val mine: Boolean,
    val text: String,
    val at: Long,
    /** 내 글만 뜻이 있다. 받은 글은 늘 SENT. */
    val state: DmSendState = DmSendState.SENT,
    /** 말풍선이 아니라 가운데 안내 줄(키 바뀜 등). */
    val notice: Boolean = false,
    /** 보낼 암호문 조각과 이미 보낸 수. 다시 보낼 때 같은 조각을 보내 받는 쪽이 겹친 것을 버리게 한다. */
    val parts: List<String> = emptyList(),
    val sentParts: Int = 0,
    val tries: Int = 0,
    val failReason: String? = null,
    /** 디시콘이면 그림 번호. [text]는 목록에 보일 말. */
    val dccon: String? = null,
    /** 보내기 시작할 때 상대 방명록에서 본 가장 큰 글 번호. 이 글은 그 뒤에 있다. null이면 아직 하나도 안 나갔다. */
    val after: Long? = null,
    /** 답장이면 원래 글의 번호. */
    val replyTo: String? = null,
    val edited: Boolean = false,
    val myReaction: String? = null,
    val peerReaction: String? = null,
    /** 자동 삭제까지의 초. 0이면 남긴다. */
    val ttl: Long = 0L,
    /** 이 기기에서 지울 시각. 내 글은 보낸 때부터, 받은 글은 읽은 때부터 센다. */
    val goneAt: Long? = null,
    /** 글의 첫 링크가 가리키는 페이지의 제목. 보낸 앱이 읽어 메시지에 같이 넣는다. */
    val linkTitle: String? = null,
    /** 사진이면 그 자리와 열쇠. [text]는 목록에 보일 말. */
    val photo: DmPhoto? = null
) {
    /** 복사하고 고치고 찾을 수 있는 글. */
    val isText get() = !notice && dccon == null && photo == null
}

enum class DmOpKind { EDIT, REACT, /** 자동 삭제 시간을 바꿨다. 글이 아니라 대화에 한 일이라 대상은 [DM_NO_TARGET]. */ TIMER }
/** 글 번호 자리를 채우는 0 8바이트(Base64). */
const val DM_NO_TARGET = "AAAAAAAAAAA"

/** 이미 있는 글 [target]에 한 일(수정·반응) 가운데 상대에게 아직 안 간 것. [before]는 하기 전 반응. */
data class DmOp(val id: String, val kind: DmOpKind, val target: String, val text: String, val before: String? = null,
    val parts: List<String> = emptyList(), val sentParts: Int = 0, val tries: Int = 0, val nextAt: Long = 0L) {
    /** 아직 한 번도 내보내지 않았다. */
    val untouched get() = parts.isEmpty() && tries == 0
    /** 앞 조각만 갔을 수 있다. 그만두면 상대 앱이 끝내 못 맞춰 방명록에 남으니 지워야 한다. */
    val halfSent get() = parts.size > 1 && (sentParts > 0 || tries > 0)
}

/** 고를 수 있는 자동 삭제 시간(초). */
val DM_TIMERS = listOf(0L, 86_400L, 7 * 86_400L, 30 * 86_400L)
fun timerName(seconds: Long) = when (seconds) { 0L -> "끔"; 86_400L -> "1일"; 7 * 86_400L -> "1주"; 30 * 86_400L -> "1달"; else -> "${(seconds / 86_400L).coerceAtLeast(1)}일" }

/** 고를 수 있는 반응. 두 번 누르면 첫 번째 것을 단다. */
val DM_REACTIONS = listOf("❤️", "👍", "👎", "😂", "😮", "😢", "😡")

/** 상대에게서도 지울 내 글. [cleaned]면 상대 방명록에서는 이미 없앴고 상대 앱에 알리는 일만 남았다. */
data class DmRecall(val id: String, val cleaned: Boolean = false, val after: Long = 0L, val memo: String? = null, val tries: Int = 0, val nextAt: Long = 0L)

/** 내 방명록에서 지울 디엠 글. */
data class DmTrash(val post: String, val tries: Int = 0)

internal fun DmState.draft(peer: String) = chats.firstOrNull { it.peer == peer }?.draft.orEmpty()
internal fun DmState.draftReply(peer: String) = chats.firstOrNull { it.peer == peer }?.draftReply
/** [before] 뒤에 다른 탭에서 [peer]에게 보낸 글들. */
internal fun DmState.sentSince(before: DmState, peer: String): List<String> {
    val known = before.chats.firstOrNull { it.peer == peer }?.messages.orEmpty().mapTo(HashSet()) { it.id }
    return chats.firstOrNull { it.peer == peer }?.messages.orEmpty().filter { it.mine && it.isText && it.id !in known }.map { it.text }
}

/** 내가 가진 디시콘 한 묶음. */
data class DmDcconPack(val title: String, val paths: List<String>)

/** 한 대화에서 쓰는 키 한 벌(Base64). 비밀 키가 로그에 찍히지 않게 글자로 바꾸면 가린다. */
data class DmKeys(val myPrivate: String, val myPublic: String, val peerPublic: String? = null) {
    override fun toString() = "DmKeys(***)"
}

data class DmChat(
    val peer: String,
    val nick: String = "",
    val keys: DmKeys? = null,
    /** 키를 바꾸기 전 것. 바뀌기 직전에 온 글을 읽는 데만 쓴다. */
    val oldKeys: List<DmKeys> = emptyList(),
    /** 내 공개 키를 상대 방명록에 올렸다. */
    val keyPosted: Boolean = false,
    val keyPostedAt: Long = 0L,
    /** 키 올리기를 못 한 횟수와 다시 해 볼 시각. */
    val keyTries: Int = 0,
    val keyNextAt: Long = 0L,
    /** 상대가 이 기기의 지금 키를 쓴 적이 있다. */
    val peerKnows: Boolean = false,
    /** 지금 키로 온 글을 받았거나 상대가 내 글을 읽었다. */
    val settled: Boolean = false,
    /** 상대가 지금 키로 글을 쓴 적이 있다: 대화를 받아들였다. [settled]는 상대 방명록에서 내 글이 없어지기만 해도 참이 된다. */
    val peerWrote: Boolean = false,
    val replyDay: Long = 0L,
    val repliesToday: Int = 0,
    /** 상대가 내 지금 키를 모른다: 다음에 확인할 때 키로 답한다. */
    val needsReply: Boolean = false,
    /** 내가 먼저 말을 걸었거나 받기를 눌렀다. false면 "요청". */
    val accepted: Boolean = false,
    val blocked: Boolean = false,
    /** 이 계정의 다른 기기(또는 지운 앱)가 하던 대화라 이 기기에는 키가 없다. */
    val otherDevice: Boolean = false,
    val verified: Boolean = false,
    /** 확인했던 상대의 키가 바뀌었다. 사용자가 확인할 때까지 보내지 않는다. */
    val holdForNewKey: Boolean = false,
    val safetyNumber: String? = null,
    val messages: List<DmMessage> = emptyList(),
    val deleted: List<String> = emptyList(),
    val unread: Int = 0,
    /** 여러 글로 나뉘어 온 메시지의 조각: 메시지 번호 → (순서 → Base64). */
    val partial: Map<String, Map<Int, String>> = emptyMap(),
    /** 내 방명록에 남아 있는 받은 글: 메시지 번호 → 방명록 글 번호들(한 글에 여러 메시지가 묶이기도 한다). 읽으면 [DmState.trash]로 옮긴다. */
    val inbox: Map<String, List<String>> = emptyMap(),
    /** 내 방명록에 남아 있는 상대의 키 글. [linked]가 되면 지운다. */
    val keyPosts: List<String> = emptyList(),
    val recalls: List<DmRecall> = emptyList(),
    val ops: List<DmOp> = emptyList(),
    /** 차단한 동안 온 글을 버렸다. 답장에 "여기까지 읽음"을 실으면 그 글까지 읽은 것이 되므로 싣지 않는다. */
    val dropped: Boolean = false,
    /** 상대 방명록에 최근에 쓴 시각. */
    val writes: List<Long> = emptyList(),
    /** 상대 방명록에서 본 가장 큰 글 번호. 아직 안 봤으면 -1. */
    val peerTopNo: Long = -1L,
    /** 상대가 방명록을 막아 키를 못 보내는 등 대화를 시작하지 못한 까닭. */
    val problem: String? = null,
    val pinned: Boolean = false,
    /** 새 글이 와도 알리지 않는다. */
    val muted: Boolean = false,
    /** 이 사람의 사진은 누르지 않아도 받아서 보인다. null이면 아직 한 장도 안 눌렀고, false면 메뉴에서 껐다. */
    val showsPhotos: Boolean? = null,
    /** 쓰다 만 글. */
    val draft: String = "",
    /** 쓰다 만 글이 답하던 글. */
    val draftReply: String? = null,
    /** 지금부터 보내는 글의 자동 삭제 시간(초)과 그것을 정한 차례. 둘이 엇갈려 바꾸면 차례가 큰 쪽을 따른다. */
    val timer: Long = 0L,
    val timerOrder: Long = 0L,
    /** 상대가 반응을 달았고 아직 대화를 열어 보지 않은 내 글. */
    val reactedId: String? = null
) {
    /** 목록에 보일 그 반응. 상대가 뺐거나 글이 사라졌으면 null. */
    val newReaction: String? get() = reactedId?.let { id -> messages.firstOrNull { it.id == id }?.peerReaction }
    val connected get() = keys?.peerPublic != null && keyPosted
    /** 서로의 키로 글까지 오갔다. 그 전에 키 글을 지우면 이 계정의 다른 기기가 아직 답이 없는 줄 알고 새 키로 끼어든다. */
    val linked get() = connected && peerKnows && settled && accepted && !blocked && !otherDevice
    /** 상대가 아직 안 읽은 내 글이 있다. */
    val awaitsRead get() = connected && accepted && !blocked && !otherDevice && messages.any { it.mine && it.state == DmSendState.SENT }
    /** 지금 보낼 수 있는데 아직 안 나간 것이 있다. */
    fun hasOutgoing(now: Long) = connected && !holdForNewKey && !otherDevice && (recalls.any { now >= it.nextAt } || !blocked && (messages.any { it.state == DmSendState.WAITING } || readyOps(now).isNotEmpty()))
    /** 지금 보낼 수정·반응. 글이 먼저 가야 하고, 같은 글에 한 일은 한 차례로 간다(늦게 간 옛 수정이 새 수정을 덮지 않게). */
    fun readyOps(now: Long) = ops.filterIndexed { i, op -> now >= op.nextAt && ops.take(i).none { it.target == op.target && it.kind == op.kind } &&
        messages.none { it.mine && it.id == op.target && (it.state == DmSendState.WAITING || it.state == DmSendState.FAILED) } }
    fun canEdit(m: DmMessage) = m.mine && m.isText
    /** 서로 대화를 받아들여 글이 오간 뒤에만 사진을 보낸다. */
    val takesPhotos get() = linked && peerWrote && !holdForNewKey
    /** 사진 하나를 누르면 나머지도 바로 보기가 된다. 메뉴에서 껐으면 누른 것만 보인다. */
    val firstPhotoShowsRest get() = showsPhotos == null && takesPhotos
    val lastAt get() = messages.lastOrNull()?.at ?: 0L
    val title get() = nick.ifBlank { peer }
}

data class DmState(
    val enabled: Boolean = false,
    val chats: List<DmChat> = emptyList(),
    /** 여기까지 읽은 내 방명록 글 번호. */
    val lastNo: Long = 0L,
    val replyDay: Long = 0L,
    val repliesToday: Int = 0,
    val lastCheckedAt: Long = 0L,
    val trash: List<DmTrash> = emptyList(),
    /** 디시가 도배로 막아 이때까지 아무 방명록에도 쓰지 않는다. */
    val writeAfter: Long = 0L,
    /** 내가 먼저 말을 건 사람에게서만 받는다. */
    val onlyMine: Boolean = false,
    /** 새 글 알림에 보낸 사람의 닉네임을 보인다. */
    val showNick: Boolean = true
) {
    val unread get() = chats.filter { !it.blocked && it.accepted && !it.muted }.sumOf { it.unread }
    val requests get() = chats.filter { !it.accepted && !it.blocked && (it.messages.isNotEmpty() || it.otherDevice) }
}

/** 디엠에서 보낸 디시콘을 최근 것부터, 그 뒤에 디시에서 쓴 것([site], 쓴 시각을 알 수 없다). 대화 기록에서 뽑아 따로 저장하지 않으므로 글이나 대화를 지우면 여기서도 빠진다. 지금 가진 콘([packs])만. */
fun recentDccons(chats: List<DmChat>, packs: List<DmDcconPack>, site: List<String> = emptyList()): List<String> {
    val owned = packs.flatMapTo(HashSet()) { it.paths }
    return chats.flatMap { it.messages }.filter { it.mine && it.dccon in owned }.sortedByDescending { it.at }.mapNotNull { it.dccon }.plus(site.filter { it in owned }).distinct().take(MAX_RECENT_DCCONS)
}
private const val MAX_RECENT_DCCONS = 40

enum class DmProblem { NONE, OFFLINE, LOGIN, /** 아이폰: 다른 탭이 디엠을 쓰고 있다. 이 탭을 누르면 가져온다. */ OTHER_TAB, GALLOG_BUSY, /** 디시가 도배로 보고 방명록 쓰기를 잠시 막았다. 읽기는 된다. */ FLOODED, STORAGE }

/** 알림이 안 오거나 늦는 까닭. */
enum class DmAlertIssue { NONE, /** 폰 설정에서 디엠 알림이 꺼져 있다. */ MUTED, /** 빠른 알림을 켰는데 폰 설정에서 앱 배터리를 "제한됨"으로 두었다. */ BATTERY }

/** 앱을 꺼도 오는 알림의 설정(안드로이드). */
interface DmAlerts {
    /** 앱을 꺼도 폰이 깨어 있으면 1분마다, 잠들면 약 10분마다 확인한다. 고정 알림이 떠 있다. 처음부터 켜져 있다. */
    val fast: StateFlow<Boolean>
    val issue: StateFlow<DmAlertIssue>
    fun setFast(on: Boolean)
    /** [issue]를 풀 수 있는 폰 화면을 연다. */
    fun fixIssue()
}

/** 화면이 쓰는 디엠. 앱(안드로이드·PC)만 있고 아이폰판은 null. */
interface DmPort {
    val state: StateFlow<DmState>
    val problem: StateFlow<DmProblem>
    val syncing: StateFlow<Boolean>
    /** 앱이 삭제하는 중이라 저절로 하는 확인을 쉰다. */
    val paused: StateFlow<Boolean>
    val myId: String?
    /** 앱을 끄면 확인도 끝나는 PC는 null. */
    val alerts: DmAlerts? get() = null
    /** 디엠 화면을 보는 동안 true. 그동안 더 자주 확인한다. */
    fun setWatching(watching: Boolean)
    /** 대화를 열거나 닫았다. 열어 둔 대화에 온 글은 읽은 것이 되고, 내 글을 읽었는지 확인한다. */
    fun watchChat(peer: String, open: Boolean)
    fun setEnabled(enabled: Boolean)
    fun refresh()
    /** 저장하지 못해 못 받아들였으면 [onLost]를 부른다. */
    fun send(peer: String, text: String, replyTo: String? = null, onLost: () -> Unit = {})
    fun sendDccon(peer: String, path: String, replyTo: String? = null)
    /** 내가 보낸 글을 상대에게서도 고친다. */
    fun edit(peer: String, messageId: String, text: String, onLost: () -> Unit = {})
    /** null이면 내 반응을 뺀다. */
    fun react(peer: String, messageId: String, emoji: String?)
    /** 내가 가진 디시콘. 못 받으면 null. */
    suspend fun myDccons(): List<DmDcconPack>?
    /** 디시에서 최근에 쓴 디시콘. 못 받으면 null. */
    suspend fun siteRecentDccons(): List<String>?
    suspend fun dcconImage(path: String): AnimatedPicture?
    /** 유튜브 영상 [id]의 그림. 못 받으면 null. */
    suspend fun youtubeImage(id: String): AnimatedPicture? = null
    /** 유튜브 그림을 받을 수 있는 기기인지. */
    val showsYoutube: Boolean get() = false
    /** 사진을 잠가 디시에 올리고 보낸다. 끝나면 [onDone]에 못 보낸 까닭을, 보냈으면 null을 준다. 그만두려면 취소한다. */
    fun sendPhoto(peer: String, jpeg: ByteArray, replyTo: String? = null, onDone: (String?) -> Unit): Job? = null
    /** 푼 사진(JPEG). 기기에 없으면 [download]일 때만 받는다. */
    suspend fun photo(photo: DmPhoto, download: Boolean): ByteArray? = null
    fun retry(peer: String, messageId: String)
    /** 내가 보낸 글을 둘 다에게서 지운다. */
    fun deleteMessage(peer: String, messageId: String)
    fun accept(peer: String)
    fun setBlocked(peer: String, blocked: Boolean)
    fun setVerified(peer: String, verified: Boolean)
    /** 바뀐 키를 확인하고 밀린 글을 보낸다. */
    fun acceptNewKey(peer: String)
    /** 다른 기기에서 하던 대화를 이 기기에서 새 키로 잇는다. */
    fun takeOver(peer: String)
    fun clearChat(peer: String)
    fun setPinned(peer: String, pinned: Boolean)
    fun setMuted(peer: String, muted: Boolean)
    fun setShowsPhotos(peer: String, on: Boolean)
    /** 받은 사진을 눌렀다: 처음이면 이 사람의 사진은 바로 보기가 된다. */
    fun openedPhoto(peer: String)
    /** 자동 삭제 시간(초, [DM_TIMERS]). 상대 앱에도 알린다. */
    fun setTimer(peer: String, seconds: Long)
    /** [text]가 null이면 글은 그대로 두고 답하던 글만 적는다. */
    fun saveDraft(peer: String, text: String?, replyTo: String? = null)
    fun setOnlyMine(on: Boolean)
    fun setShowNick(on: Boolean)
    fun deleteEverything()
}

val LocalDm = staticCompositionLocalOf<DmPort?> { null }

/** 한 메시지 최대 글자 수(방명록 글 3개까지로 나뉜다). */
const val DM_MAX_CHARS = 1000

private const val INVITE_PAGE = "https://dccleaner3.github.io/dccleaner/dm.html#"
private const val INVITE_APP = "dccleaner://dm/"
/** 누르면 나와의 대화가 열리는 주소. 식별코드는 # 뒤에 두어 사이트 서버로 보내지 않는다. */
fun dmInviteLink(id: String) = INVITE_PAGE + id
/** 앱을 연 주소가 초대 링크면 그 사람의 식별코드. */
fun dmInviteId(link: String): String? = if (link.startsWith(INVITE_APP)) dmPeerId(link) else null

/** 받는 사람 칸에 넣은 것에서 식별코드만. 갤로그 주소나 초대 링크를 붙여 넣어도 된다. 아니면 null. */
fun dmPeerId(input: String): String? {
    val id = input.trim().substringAfter(INVITE_PAGE).substringAfter(INVITE_APP).substringAfter("dcinside.com/").trim('/', '@').substringBefore('/').substringBefore('?').lowercase()
    return id.takeIf { it.matches(Regex("[a-z0-9_-]{2,40}")) }
}

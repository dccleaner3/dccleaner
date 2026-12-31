package com.dccleaner.app.ui.dm

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.*
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import com.dccleaner.app.ui.shared.AnimatedPicture
import com.dccleaner.app.ui.shared.AnimatedPictureImage
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import com.dccleaner.app.util.trySetText
import kotlinx.coroutines.delay
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dccleaner.app.dm.*
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.screen.DM_TAB
import com.dccleaner.app.ui.screen.LocalScreenFeatures
import com.dccleaner.app.ui.theme.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number

/** 열어 둔 대화. 뒤로 가기(화살표·안드로이드 뒤로·Esc)가 플랫폼 쪽에서 불려 화면 밖에 둔다. */
object DmNav {
    var openPeer by mutableStateOf<String?>(null)
    /** 목록과 대화를 나란히 보이는 넓은 화면. */
    var wide by mutableStateOf(false)
    /** 쓰는 중인 글(상대별). 여기 없으면 저장해 둔 [DmChat.draft]를 쓴다. */
    val drafts = mutableStateMapOf<String, String>()
    /** 답하던 글(상대별). null이면 답장이 아니다. 여기 없으면 저장해 둔 [DmChat.draftReply]를 쓴다. */
    internal val replies = mutableStateMapOf<String, String?>()
    var showRequests by mutableStateOf(false)
    var dcconOpen by mutableStateOf(false)
    /** 한 번 받은 내 디시콘. 다시 열면 이것부터 보이고 뒤에서 새로 받는다. */
    var dccons by mutableStateOf<List<DmDcconPack>?>(null)
    /** 디시에서 최근에 쓴 콘. */
    var siteDccons by mutableStateOf(emptyList<String>())
    /** 답하거나 고치는 중인 글. 한 번에 하나만. 대화가 바뀌는 동안 두 화면이 같이 떠 있어 상대를 함께 적는다. */
    class Compose(val peer: String, val id: String, val edit: Boolean, var before: String, /** 다시 연 대화에서 되살린 답장. 자판을 띄우지 않는다. */ val resumed: Boolean = false)
    /** 고른 사진. 보낼지 묻거나 올리는 중이다. [jpeg]가 null이면 열 수 없는 사진. 화면을 돌려도 이어지게 여기 둔다. */
    internal class Photo(val peer: String, val jpeg: ByteArray?, val replyTo: String?) {
        var job: Job? = null
        var busy by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)
    }
    internal var photo by mutableStateOf<Photo?>(null)
    /** 보냈다. 이 사진으로 답한 글이면 답장도 끝낸다. */
    internal fun photoSent(sent: Photo) {
        if (photo === sent) photo = null
        if (sent.replyTo == null || replies[sent.peer] != sent.replyTo) return
        if (composing?.let { it.peer == sent.peer && !it.edit } == true) stopCompose() else replies[sent.peer] = null
    }
    var composing by mutableStateOf<Compose?>(null)
        private set
    /** 길게 눌러 메뉴를 띄운 글의 번호와 화면에서의 자리. */
    var menu by mutableStateOf<Pair<String, Rect>?>(null)
    /** 위로 올려 읽던 자리(상대별): 화면 맨 아래에 있던 글 번호와 밀린 거리. */
    val places = HashMap<String, Pair<String, Int>>()
    /** 대화에서 찾는 말. null이면 찾기를 닫은 것. */
    var search by mutableStateOf<String?>(null)
    /** 초대 링크로 들어온 상대. 로그인하고 디엠을 켜면 그 대화를 연다. */
    var invited by mutableStateOf<Invite?>(null)
    /** 같은 링크를 다시 눌러도 새로 알아채게 값으로 견주지 않는다. */
    class Invite(val peer: String)
    /** 누른 알림이 가리키는 대화. 그 계정으로 로그인하면 연다. */
    var noticed by mutableStateOf<DmChatRef?>(null)
    /** 찾을 글이 있는 대화가 떠 있다. */
    internal var canSearch = false
    /** Ctrl/⌘+F면 찾기를 연다. */
    fun onKey(event: KeyEvent): Boolean {
        if (!canSearch || event.key != Key.F || !(event.isCtrlPressed || event.isMetaPressed) || event.type != KeyEventType.KeyDown) return false
        search = search.orEmpty(); return true
    }
    /** 찾은 글 가운데 지금 보는 것. */
    var hit by mutableStateOf<String?>(null)
    /** 찾기 칸에서 Enter: 더 옛 글로. */
    internal var searchOlder: () -> Unit = {}
    /** 앱을 연 주소가 초대 링크면 받아 둔다. */
    fun invite(link: String): Boolean { invited = Invite(dmInviteId(link) ?: return false); return true }
    /** 저장할 글. 고치는 중이면 그 전에 쓰던 글. */
    fun draftOf(peer: String): String? = composing?.takeIf { it.peer == peer && it.edit }?.before ?: drafts[peer]
    /** 다른 탭에서 보낸 글은 이 탭의 칸에서 치우고, 이어 쓴 글은 따른다. 그 밖에는 잃지 않게 이 탭의 글을 두고, 다른 글을 보내느라 저장된 것이 비었으면 [keep]으로 다시 적는다. */
    internal fun followDrafts(before: DmState, after: DmState, keep: (peer: String, text: String) -> Unit) = after.chats.forEach { chat ->
        val peer = chat.peer; val mine = draftOf(peer).orEmpty()
        // 답하던 글도 이 탭에서 바꾸지 않았으면 다른 탭을 따른다.
        if (peer in replies && replies[peer] == before.draftReply(peer) && chat.draftReply != replies[peer]) {
            if (openPeer != peer) replies.remove(peer)
            else if (composing?.let { it.peer == peer && it.edit } == true) replies[peer] = chat.draftReply
            else { replies.remove(peer); composing = null; resumeReply(chat, chat.accepted && !chat.blocked && !chat.otherDevice) }
        }
        // 열지 않은 대화는 열 때 저장된 글을 읽는다.
        if (chat.draft == mine || mine != before.draft(peer) || (openPeer != peer && peer !in drafts)) return@forEach
        val sent = after.sentSince(before, peer)
        val now = if (mine.isNotBlank() && sent.any { it.startsWith(mine.trim()) }) chat.draft else if (chat.draft.startsWith(mine)) chat.draft
            else { if (chat.draft.isEmpty() && sent.isNotEmpty()) keep(peer, mine); return@forEach }
        composing?.takeIf { it.peer == peer && it.edit }?.let { it.before = now } ?: run { drafts[peer] = now }
    }
    private var account: String? = null

    fun startReply(peer: String, id: String) { stopCompose(); search = null; composing = Compose(peer, id, false, ""); replies[peer] = id }
    fun startEdit(peer: String, message: DmMessage) { leaveCompose(); search = null; composing = Compose(peer, message.id, true, drafts[peer].orEmpty()); drafts[peer] = message.text }
    /** 답장이나 수정을 그만둔다. 고치기 전에 쓰던 글과 답장은 그 대화에 되살린다. */
    fun stopCompose() { composing?.let { c -> composing = null; if (c.edit) { drafts[c.peer] = c.before; replies[c.peer]?.let { composing = Compose(c.peer, it, false, "", resumed = true) } } else replies[c.peer] = null } }
    /** 대화를 나간다. 수정은 그만두고, 답하던 글은 다시 열 때 이어 쓰게 둔다. */
    fun leaveCompose() { if (composing?.edit == true) stopCompose(); composing = null }
    /** 못 받아들인 글을 답하던 글과 함께 되돌린다. 그사이 새로 쓴 글이 있으면 그것을 둔다. */
    internal fun giveBack(peer: String, text: String, replyTo: String?) {
        if (!draftOf(peer).isNullOrEmpty()) return
        val now = composing?.takeIf { it.peer == peer }
        if (now?.edit == true) { now.before = text; replies[peer] = replyTo; return }
        drafts[peer] = text
        if (replyTo == null) { if (now != null) stopCompose(); replies[peer] = null } else if (openPeer == peer) startReply(peer, replyTo) else replies[peer] = replyTo
    }
    /** 입력 칸이 보인다. 안 보이면 뒤로 가기가 답장·수정을 그만두느라 헛돌지 않는다. */
    internal var canType = false
    /** 연 대화에 답하던 글이 있으면 되살린다. */
    internal fun resumeReply(chat: DmChat, canReply: Boolean) {
        composing?.let { if (it.peer == chat.peer) { if (!canReply && !it.edit) composing = null; return } }
        leaveCompose()
        val id = (if (chat.peer in replies) replies[chat.peer] else chat.draftReply)?.takeIf { id -> chat.messages.any { it.id == id && !it.notice && it.state != DmSendState.FAILED } }
        replies[chat.peer] = id
        if (id != null && canReply) composing = Compose(chat.peer, id, false, "", resumed = true)
    }

    /** 다른 계정으로 바뀌면 앞 사람이 열어 둔 대화와 쓰던 글을 비운다. */
    fun useAccount(id: String?) { if (id != null && id != account) { account = id; photo?.job?.cancel(); photo = null; keepPhotos(emptySet()); openPeer = null; showRequests = false; dcconOpen = false; dccons = null; siteDccons = emptyList(); menu = null; search = null; composing = null; places.clear(); drafts.clear(); replies.clear() } }
    val chatCoversList get() = openPeer != null && !wide

    /** 좁은 화면의 대화나 요청 목록을 보고 있었으면 디엠 목록 쪽으로 한 칸 돌아가고 true. */
    fun closeChat(tab: Int): Boolean = when {
        tab != DM_TAB -> false
        openPeer != null && menu != null -> { menu = null; true }
        openPeer != null && search != null -> { search = null; true }
        // 쓰던 답장은 두고 나간다. 다시 열면 이어 쓴다.
        openPeer != null && canType && composing?.let { it.edit || wide || drafts[it.peer].isNullOrBlank() } == true -> { stopCompose(); true }
        openPeer != null && dcconOpen -> { dcconOpen = false; true }
        chatCoversList -> { leaveCompose(); openPeer = null; true }
        showRequests -> { showRequests = false; true }
        else -> false
    }
}

@Composable
fun DmScreen(uiColors: UiColors, onLeave: () -> Unit, onRelogin: () -> Unit = {}) {
    val dm = LocalDm.current ?: return
    val state by dm.state.collectAsState()
    val problem by dm.problem.collectAsState()
    val paused by dm.paused.collectAsState()
    remember(dm.myId) { DmNav.useAccount(dm.myId) }
    DisposableEffect(dm) {
        dm.setWatching(true)
        onDispose { dm.setWatching(false); keepPhotos(emptySet()) }
    }
    // 지운 사진은 메모리에도 남기지 않는다.
    LaunchedEffect(state.chats) { keepPhotos(state.chats.flatMap { it.messages }.mapNotNullTo(HashSet()) { it.photo }) }
    // 다른 계정의 알림은 나중에 갑자기 열리지 않게 버린다.
    LaunchedEffect(DmNav.noticed, dm.myId) { if (dm.myId != null && DmNav.noticed?.account != dm.myId) DmNav.noticed = null }
    if (!state.enabled) {
        DisposableEffect(Unit) { DmNav.openPeer = null; onDispose {} }
        return DmIntro(uiColors, problem, dm.myId, onLeave, onStart = { if (problem == DmProblem.OTHER_TAB) dm.refresh() else { DmNav.noticed = null; dm.setEnabled(true) } }, onReset = { dm.deleteEverything() })
    }
    val invited = DmNav.invited
    LaunchedEffect(invited, dm.myId) { if (invited != null && dm.myId != null) { DmNav.invited = null; if (invited.peer != dm.myId) DmNav.openPeer = invited.peer } }
    val noticed = DmNav.noticed
    LaunchedEffect(noticed, dm.myId) { if (noticed != null && dm.myId != null) { DmNav.noticed = null; if (noticed.account == dm.myId && state.chats.any { it.peer == noticed.peer }) DmNav.openPeer = noticed.peer } }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 640.dp
        SideEffect { DmNav.wide = wide }
        val open = DmNav.openPeer
        // 못 보내는 까닭을 띠가 알리는 동안에는 대화에서 상대를 기다린다고 하지 않는다.
        val stuck = !paused && problem != DmProblem.NONE
        val chatList = rememberLazyListState()
        if (wide) Row {
            Box(Modifier.width(300.dp)) { DmList(dm, state, problem, paused, uiColors, chatList, onLeave, onRelogin) }
            VerticalDivider(color = uiColors.outline)
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                if (open == null) Text("대화를 골라 주세요", color = uiColors.textSecondary)
                else key(open) { DmChatView(dm, state, open, uiColors, notice = null, stuck = stuck, onBack = null) }
            }
        } else AnimatedContent(open, transitionSpec = {
            // 대화는 오른쪽에서 밀려 들어와 목록을 덮고, 나갈 때는 반대로 간다.
            val slide = tween<IntOffset>(260, easing = FastOutSlowInEasing)
            if (targetState != null) (slideInHorizontally(slide) { it } togetherWith slideOutHorizontally(slide) { -it / 4 }).apply { targetContentZIndex = 1f }
            else (slideInHorizontally(slide) { -it / 4 } togetherWith slideOutHorizontally(slide) { it }).apply { targetContentZIndex = -1f }
        }, label = "chat") { peer ->
            Box(Modifier.fillMaxSize().then(if (peer != null) Modifier.shadow(12.dp) else Modifier).background(uiColors.background)) {
                if (peer == null) DmList(dm, state, problem, paused, uiColors, chatList, onLeave, onRelogin)
                else DmChatView(dm, state, peer, uiColors, notice = if (paused) PAUSED else problemText(problem), stuck = stuck, onBack = { DmNav.leaveCompose(); DmNav.openPeer = null })
            }
        }
    }
}

@Composable
private fun DmIntro(uiColors: UiColors, problem: DmProblem, myId: String?, onLeave: () -> Unit, onStart: () -> Unit, onReset: () -> Unit) {
    var confirmReset by remember { mutableStateOf(false) }
    val reload = LocalScreenFeatures.current.reloadPage
    Column(Modifier.fillMaxSize()) {
        DmHeader("디엠", onLeave, "더보기로 돌아가기")
        Column(Modifier.weight(1f).fillMaxWidth().verticalScrollable().padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            if (problem == DmProblem.STORAGE) IconChip(Icons.Filled.Warning, uiColors.warningText, size = 64.dp) else IconChip(Icons.Filled.Lock, uiColors.primary, size = 64.dp)
            Spacer(Modifier.height(20.dp))
            if (problem == DmProblem.STORAGE) {
                Text("대화를 열지 못했어요".keepWords(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text((if (reload != null) "계속 안 되면 지우고 새로 시작할 수 있어요." else "앱을 다시 켜 보세요. 계속 안 되면 지우고 새로 시작할 수 있어요.").keepWords(), color = uiColors.textSecondary, textAlign = TextAlign.Center)
            } else if (problem == DmProblem.OTHER_TAB) {
                Text("다른 탭에서 디엠을 쓰고 있어요".keepWords(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            } else {
                Text((DmNav.invited?.takeIf { it.peer != myId }?.let { "${it.peer}님이 디엠에 초대했어요" } ?: "1:1 디엠").keepWords(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                Column(Modifier.widthIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    IntroLine(Icons.Outlined.VpnKey, if (DmNav.invited?.takeIf { it.peer != myId } != null) "둘 다 켜면 이어져요" else "상대도 디시클리너에서 디엠을 켜야 해요", "누가 말을 걸면 방명록으로 자동 답해요", uiColors)
                    if (LocalScreenFeatures.current.inBrowser) {
                        IntroLine(Icons.Outlined.NotificationsOff, "디시클리너를 열어 둬야 새 글을 받아요", "iPhone에는 알림이 오지 않아요", uiColors)
                    }
                    IntroLine(Icons.Outlined.Lock, "방명록에 비밀글로 오가요", "읽은 글은 지워도, 누구와 언제 주고받았는지는 디시에 남아요", uiColors)
                    IntroLine(Icons.Outlined.PhoneAndroid, "한 기기에서만 켜 주세요", "대화는 이 기기에만 저장돼요", uiColors)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(20.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            if (problem == DmProblem.STORAGE && reload != null) PrimaryButton("새로고침", reload, Modifier.widthIn(max = 480.dp).fillMaxWidth())
            if (problem == DmProblem.STORAGE) SoftButton("지우고 새로 시작", { confirmReset = true }, Modifier.widthIn(max = 480.dp).fillMaxWidth())
            else PrimaryButton(if (problem == DmProblem.OTHER_TAB) "여기서 이어서 쓰기" else "디엠 켜기", onStart, Modifier.widthIn(max = 480.dp).fillMaxWidth())
        }
    }
    if (confirmReset) DmConfirm("대화를 모두 지울까요?", "이 기기의 대화와 암호 키가 지워져요. 되돌릴 수 없어요.", "모두 지우기", uiColors, { confirmReset = false }) { onReset() }
}

@Composable
private fun IntroLine(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, detail: String, uiColors: UiColors) =
    Row {
        Icon(icon, null, tint = uiColors.primary, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title.keepWords(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(detail.keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
        }
    }

@Composable
private fun DmHeader(title: String, onBack: (() -> Unit)?, backLabel: String, onTitle: (() -> Unit)? = null, leading: (@Composable () -> Unit)? = null,
                     subtitle: String? = null, subtitleColor: Color = Color.Unspecified, actions: @Composable RowScope.() -> Unit = {}) =
    Row(Modifier.fillMaxWidth().heightIn(min = if (LocalScreenFeatures.current.inBrowser) 64.dp else 56.dp).padding(start = if (onBack != null) 4.dp else 12.dp, end = if (LocalScreenFeatures.current.inBrowser) 52.dp else 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, backLabel) }
        Row(Modifier.weight(1f).then(if (onTitle != null) Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onTitle) else Modifier).heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (leading != null) { leading(); Spacer(Modifier.width(12.dp)) }
            Column {
                Text(title, style = if (leading == null) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium,
                    fontWeight = if (leading == null) null else FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
    }

@Composable
private fun DmList(dm: DmPort, state: DmState, problem: DmProblem, paused: Boolean, uiColors: UiColors, list: LazyListState, onLeave: () -> Unit, onRelogin: () -> Unit) {
    val syncing by dm.syncing.collectAsState()
    var newChat by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var askSlow by remember { mutableStateOf(false) }
    val alerts = dm.alerts
    val fast = alerts?.fast?.collectAsState()?.value == true
    val alertIssue = alerts?.issue?.collectAsState()?.value ?: DmAlertIssue.NONE
    val requests = state.requests
    val inRequests = DmNav.showRequests && requests.isNotEmpty()
    // 요청을 다 처리했으면 뒤로 가기가 헛돌지 않게 한다.
    LaunchedEffect(requests.isEmpty()) { if (requests.isEmpty()) DmNav.showRequests = false }
    val chats = (if (inRequests) requests else state.chats.filter { it.blocked || it.accepted && (it.messages.isNotEmpty() || it.otherDevice || it.draft.isNotEmpty()) }).sortedWith(compareByDescending<DmChat> { it.pinned }.thenByDescending { it.lastAt })
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(copied) { if (copied != null) { delay(2_000); copied = null } }
    var clearing by remember { mutableStateOf<DmChat?>(null) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            DmHeader(if (inRequests) "요청" else "디엠", { if (inRequests) DmNav.showRequests = false else onLeave() }, if (inRequests) "디엠 목록으로 돌아가기" else "더보기로 돌아가기") {
                if (syncing) Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) }
                else IconButton(dm::refresh) { Icon(Icons.Outlined.Refresh, "새 디엠 확인") }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "디엠 설정") }
                    DropdownMenu(menu, { menu = false }) {
                        if (alerts != null) DropdownMenuItem({ Text("빠른 알림") }, { if (fast) { menu = false; askSlow = true } else alerts.setFast(true) },
                            Modifier.semantics { toggleableState = ToggleableState(fast) }, trailingIcon = { Switch(fast, null, colors = dccleanerSwitchColors(uiColors)) })
                        if (!LocalScreenFeatures.current.inBrowser && (alerts == null || fast)) DropdownMenuItem({ Text("알림에 닉네임 보이기") }, { dm.setShowNick(!state.showNick) }, Modifier.semantics { toggleableState = ToggleableState(state.showNick) },
                            trailingIcon = { Switch(state.showNick, null, colors = dccleanerSwitchColors(uiColors)) })
                        DropdownMenuItem({ Text("모르는 사람 요청 받기") }, { dm.setOnlyMine(!state.onlyMine) }, Modifier.semantics { toggleableState = ToggleableState(!state.onlyMine) },
                            trailingIcon = { Switch(!state.onlyMine, null, colors = dccleanerSwitchColors(uiColors)) })
                        DropdownMenuItem({ Text("디엠 끄기") }, { menu = false; dm.setEnabled(false) })
                        DropdownMenuItem({ Text("대화 모두 지우기", color = uiColors.danger) }, { menu = false; confirmDelete = true })
                    }
                }
            }
            if (paused && problem != DmProblem.LOGIN) DmBanner(PAUSED, uiColors, warning = false)
            else problemText(problem)?.let { DmBanner(it, uiColors, action = when (problem) { DmProblem.LOGIN -> "다시 로그인"; DmProblem.OTHER_TAB -> TAKE_BACK; else -> null },
                onAction = if (problem == DmProblem.OTHER_TAB) dm::refresh else onRelogin) }
            if (alerts != null && alertIssue != DmAlertIssue.NONE) DmBanner(if (alertIssue == DmAlertIssue.MUTED) "알림이 꺼져 있어 새 디엠을 알릴 수 없어요" else "배터리 제한 때문에 알림이 안 올 수 있어요",
                uiColors, action = if (alertIssue == DmAlertIssue.MUTED) "켜기" else "풀기", onAction = alerts::fixIssue)
            // 상대가 말을 걸려면 내 식별코드를 알아야 한다.
            if (!inRequests) dm.myId?.let { id ->
                fun copy(text: String) { copied = text.takeIf { clipboard.trySetText(it) } }
                Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).clickable(onClickLabel = "내 식별코드 복사", role = Role.Button) { copy(id) }.heightIn(min = 48.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (copied == id) "복사했어요" else "식별코드 $id", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(6.dp))
                        Icon(if (copied == id) Icons.Filled.Check else Icons.Outlined.ContentCopy, null, Modifier.size(16.dp), tint = uiColors.textSecondary)
                    }
                    val link = dmInviteLink(id)
                    TextButton({ copy(link) }) {
                        Text(if (copied == link) "복사했어요" else "초대 링크", Modifier.semantics { if (copied != link) contentDescription = "초대 링크 복사" }, color = uiColors.primary, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.width(6.dp))
                        Icon(if (copied == link) Icons.Filled.Check else Icons.Outlined.ContentCopy, null, Modifier.size(16.dp), tint = uiColors.primary)
                    }
                }
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), list, contentPadding = PaddingValues(bottom = 88.dp)) {
                if (!inRequests && requests.isNotEmpty()) item("requests") {
                    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { DmNav.showRequests = true }.heightIn(min = 72.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(52.dp).background(uiColors.primary.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.MarkEmailUnread, null, tint = uiColors.primary) }
                        Spacer(Modifier.width(12.dp))
                        Text("모르는 사람 요청", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        CountPill(requests.size, uiColors)
                    }
                }
                items(chats, key = { it.peer }) { Box(Modifier.animateItem()) { DmListRow(it, it.peer == DmNav.openPeer && DmNav.wide, uiColors, dm.takeIf { _ -> it.accepted && !it.blocked }, { clearing = it }) { DmNav.openPeer = it.peer } } }
            }
        }
        if (chats.isEmpty() && requests.isEmpty()) Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("아직 대화가 없어요", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text((if (problem == DmProblem.LOGIN) "다시 로그인하면 새 디엠을 확인해요" else "식별코드로 말을 걸어 보세요").keepWords(), color = uiColors.textSecondary, textAlign = TextAlign.Center)
        }
        if (!inRequests && problem != DmProblem.LOGIN) FloatingActionButton({ newChat = true }, Modifier.align(Alignment.BottomEnd).padding(20.dp), containerColor = uiColors.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary, shape = CircleShape) { Icon(Icons.Filled.Edit, "새 디엠") }
    }
    clearing?.let { ClearChatDialog(dm, it, uiColors) { clearing = null } }
    if (newChat) NewChatDialog(dm.myId, uiColors, { newChat = false }) { newChat = false; DmNav.openPeer = it }
    if (askSlow && alerts != null) DmConfirm("빠른 알림을 끌까요?", "고정 알림이 사라져요.\n앱을 닫으면 약 15분마다 확인하고, 닉네임 없이 알려요.",
        "끄기", uiColors, { askSlow = false }, uiColors.primary) { alerts.setFast(false) }
    if (confirmDelete) DmConfirm("대화를 모두 지울까요?", "이 기기의 대화와 암호 키가 지워지고 디엠이 꺼져요. 아직 안 읽은 글은 방명록에 남아요.", "모두 지우기", uiColors,
        { confirmDelete = false }) { DmNav.openPeer = null; DmNav.leaveCompose(); DmNav.drafts.clear(); DmNav.replies.clear(); dm.deleteEverything() }
}

/** 수정을 보낸 뒤 보내기를 받지 않는 시간. */
private val EDIT_PAUSE = 500.milliseconds
/** 삭제가 느려지지 않게 그동안 저절로 하는 확인을 쉰다. */
private const val PAUSED = "삭제가 끝나면 새 글을 확인해요"

private const val TAKE_BACK = "여기서 쓰기"
private fun problemText(problem: DmProblem) = when (problem) {
    DmProblem.NONE -> null
    DmProblem.OFFLINE -> "디시에 연결하지 못했어요"
    DmProblem.LOGIN -> "로그인이 풀렸어요"
    DmProblem.OTHER_TAB -> "다른 탭에서 쓰고 있어요"
    DmProblem.GALLOG_BUSY -> "디시가 잠시 막고 있어요. 조금 뒤 다시 확인해요"
    DmProblem.FLOODED -> "방명록 쓰기가 막혔어요. 10분쯤 뒤 보내요"
    DmProblem.STORAGE -> "대화를 저장하지 못했어요. 저장 공간을 확인해 주세요"
}

@Composable
private fun DmBanner(text: String, uiColors: UiColors, warning: Boolean = true, action: String? = null, onAction: () -> Unit = {}) = Column {
    Row(Modifier.fillMaxWidth().background(if (warning) uiColors.warning.copy(alpha = 0.14f) else uiColors.card).padding(start = 20.dp, end = if (action == null) 20.dp else 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.keepWords(), Modifier.weight(1f).padding(vertical = 10.dp), style = MaterialTheme.typography.bodyMedium)
        if (action != null) TextButton(onAction) { Text(action, color = uiColors.primary, fontWeight = FontWeight.SemiBold) }
    }
    if (!warning) HorizontalDivider(color = uiColors.outline)
}

@Composable
private fun DmListRow(chat: DmChat, selected: Boolean, uiColors: UiColors, dm: DmPort?, onClear: () -> Unit, onClick: () -> Unit) {
    val last = chat.messages.lastOrNull()
    val draft = if (selected || !chat.accepted || chat.blocked) "" else (DmNav.draftOf(chat.peer) ?: chat.draft).trim()
    var menu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val hold = if (dm == null) null else ({ haptic.performHapticFeedback(HapticFeedbackType.LongPress); menu = true })
    Box {
    Row(Modifier.fillMaxWidth().background(if (selected || menu) uiColors.primary.copy(alpha = 0.12f) else Color.Transparent)
        .then(if (dm == null) Modifier else Modifier.onSecondaryClick { menu = true })
        .combinedClickable(role = Role.Button, onLongClickLabel = "메뉴", onLongClick = hold, hapticFeedbackEnabled = false, onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(chat, 52)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(chat.title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (chat.verified) { Spacer(Modifier.width(4.dp)); Icon(Icons.Filled.VerifiedUser, "암호 확인됨", Modifier.size(16.dp), tint = uiColors.success) }
                if (chat.muted) { Spacer(Modifier.width(4.dp)); Icon(Icons.Outlined.NotificationsOff, "알림 꺼짐", Modifier.size(16.dp), tint = uiColors.textSecondary) }
                }
                if (last != null) {
                    if (last.mine) { SendMark(last.state, uiColors.textSecondary, uiColors); Spacer(Modifier.width(3.dp)) }
                    Text(listTime(last.at, currentTimeMillis()), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary, maxLines = 1)
                }
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(when {
                    chat.newReaction != null && chat.unread == 0 && DmNav.openPeer != chat.peer && !chat.blocked && !chat.otherDevice -> buildAnnotatedString { append(chat.newReaction); withStyle(SpanStyle(color = uiColors.primary, fontWeight = FontWeight.SemiBold)) { append(" 내 글에 반응했어요") } }
                    draft.isNotEmpty() -> buildAnnotatedString { withStyle(SpanStyle(color = uiColors.danger)) { append("쓰던 글 ") }; append(draft.replace('\n', ' ')) }
                    else -> AnnotatedString(when {
                    chat.blocked -> "차단한 사람"
                    chat.otherDevice -> "다른 기기에서 하던 대화예요"
                    last == null -> "대화 내용 없음"
                    else -> last.text.replace('\n', ' ')
                    })
                }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (chat.unread > 0) { Spacer(Modifier.width(8.dp)); CountPill(chat.unread, uiColors, quiet = chat.muted) }
                else if (chat.pinned) { Spacer(Modifier.width(8.dp)); Icon(Icons.Outlined.PushPin, "고정됨", Modifier.size(16.dp), tint = uiColors.textSecondary) }
            }
        }
    }
    if (dm != null) Box(Modifier.align(Alignment.BottomCenter)) { DropdownMenu(menu, { menu = false }) {
        fun act(action: () -> Unit) = { menu = false; action() }
        DropdownMenuItem({ Text(if (chat.pinned) "고정 풀기" else "위에 고정") }, act { dm.setPinned(chat.peer, !chat.pinned) }, leadingIcon = { Icon(Icons.Outlined.PushPin, null) })
        MuteItem(dm, chat) { menu = false }
        DropdownMenuItem({ Text("대화 지우기", color = uiColors.danger) }, act(onClear), leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = uiColors.danger) })
    } }
    }
}

@Composable
private fun MuteItem(dm: DmPort, chat: DmChat, onDone: () -> Unit) {
    // 아이폰에는 알림이 오지 않는다.
    if (!LocalScreenFeatures.current.inBrowser) DropdownMenuItem({ Text(if (chat.muted) "알림 켜기" else "알림 끄기") }, { onDone(); dm.setMuted(chat.peer, !chat.muted) },
        leadingIcon = { Icon(if (chat.muted) Icons.Outlined.Notifications else Icons.Outlined.NotificationsOff, null) })
}

@Composable
private fun CountPill(count: Int, uiColors: UiColors, quiet: Boolean = false) = Text(if (count > 99) "99+" else "$count", Modifier.background(if (quiet) uiColors.textSecondary else uiColors.primary, CircleShape)
    .defaultMinSize(minWidth = 22.dp).padding(horizontal = 7.dp, vertical = 2.dp), color = MaterialTheme.colorScheme.onPrimary,
    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)

private val AVATARS = listOf(0xFFE57373, 0xFFF0954E, 0xFF9575CD, 0xFF5DAE62, 0xFF39A9BC, 0xFF5B95E5, 0xFFDE6FA1).map { Color(it) }

@Composable
private fun Avatar(chat: DmChat, size: Int) = Box(Modifier.size(size.dp).background(AVATARS[(chat.peer.hashCode() and Int.MAX_VALUE) % AVATARS.size], CircleShape),
    contentAlignment = Alignment.Center) {
    Text(chat.title.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold, style = if (size > 44) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
}

/** 상태 이름은 그림 설명이 아니라 글자로 준다: 묶인 줄에서 설명이 있으면 아이폰 VoiceOver가 메시지 글을 빼고 설명만 읽는다. */
@Composable
private fun SendMark(state: DmSendState, tint: Color, uiColors: UiColors) {
    @Composable fun mark(icon: androidx.compose.ui.graphics.vector.ImageVector, name: String, size: Int, color: Color = tint) =
        Icon(icon, null, Modifier.size(size.dp).semantics { text = AnnotatedString(name) }, tint = color)
    when (state) {
        DmSendState.WAITING -> mark(Icons.Outlined.Schedule, "기다리는 중", 14)
        DmSendState.SENT -> mark(Icons.Filled.Check, "보냄", 15)
        DmSendState.READ -> mark(Icons.Filled.DoneAll, "읽음", 15)
        DmSendState.FAILED -> mark(Icons.Filled.Error, "보내지 못함", 16, uiColors.danger)
    }
}

@Composable
private fun DmChatView(dm: DmPort, state: DmState, peer: String, uiColors: UiColors, notice: String?, stuck: Boolean, onBack: (() -> Unit)?) {
    val chat = state.chats.firstOrNull { it.peer == peer } ?: DmChat(peer, accepted = true)
    var info by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var timer by remember { mutableStateOf(false) }
    remember { if (peer !in DmNav.drafts && chat.draft.isNotEmpty()) DmNav.drafts[peer] = chat.draft }
    var failed by remember { mutableStateOf<DmMessage?>(null) }
    var copying by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<DmMessage?>(null) }
    var viewing by remember { mutableStateOf<DmMessage?>(null) }
    val scope = rememberCoroutineScope()
    val newest = remember(chat.messages) { chat.messages.asReversed() }
    // 열 때 안 읽은 첫 글. 여는 순간 읽음이 되므로 먼저 적어 둔다.
    val firstNew = remember { chat.messages.filter { !it.mine && !it.notice }.takeLast(chat.unread).firstOrNull()?.id }
    // 보고 있는 동안 온 글도 읽은 것이 된다. 창이 뒤에 있는지는 앱이 가린다.
    val place = remember { DmNav.places[peer]?.takeIf { firstNew == null }?.let { (id, offset) -> newest.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { it to offset } } }
    val list = rememberLazyListState(place?.first ?: 0, place?.second ?: 0)
    val away by remember { derivedStateOf { list.firstVisibleItemIndex > 1 || list.firstVisibleItemScrollOffset > 400 } }
    // 맨 아래를 떠난 뒤 온 글을 센다.
    var seen by remember { mutableStateOf(if (firstNew == null) newest.firstOrNull()?.id else newest.getOrNull(newest.indexOfFirst { it.id == firstNew } + 1)?.id) }
    var opened by remember { mutableStateOf(firstNew == null) }
    val lost = seen != null && newest.none { it.id == seen } // 상대가 지웠다
    // 화면 아래에 가려 아직 안 보인 것만 센다. 내려가면 줄어든다.
    val below by remember { derivedStateOf { list.firstVisibleItemIndex } }
    val missed = if (away && !lost) newest.take(below).takeWhile { it.id != seen }.count { !it.mine && !it.notice } else 0
    val before = remember { arrayOf(newest) }
    LaunchedEffect(away, opened, newest) {
        if (opened && !away) seen = newest.firstOrNull()?.id
        else if (lost) seen = before[0].dropWhile { it.id != seen }.firstOrNull { old -> newest.any { it.id == old.id } }?.id
        before[0] = newest
    }
    val latest by rememberUpdatedState(newest)
    DisposableEffect(peer) { dm.watchChat(peer, true); onDispose {
        if (DmNav.openPeer == peer || DmNav.openPeer == null) DmNav.canSearch = false
        dm.watchChat(peer, false); DmNav.dcconOpen = false; DmNav.menu = null
        // 화면을 돌리거나 창 크기를 바꿔 다시 그리는 것이면 쓰던 것을 그대로 둔다.
        if (DmNav.openPeer != peer) { DmNav.search = null; if (DmNav.composing?.peer == peer) DmNav.leaveCompose() }
        if (peer in DmNav.drafts || peer in DmNav.replies) dm.saveDraft(peer, DmNav.draftOf(peer), DmNav.replies[peer])
    } }
    // 화면을 돌리면 새 화면이 먼저 읽으므로 나갈 때가 아니라 넘길 때마다 적는다.
    LaunchedEffect(list) { snapshotFlow { latest.getOrNull(list.firstVisibleItemIndex)?.id to list.firstVisibleItemScrollOffset }.collect { (id, offset) ->
        if (away && id != null) DmNav.places[peer] = id to offset else DmNav.places.remove(peer)
    } }
    val talk = chat.accepted && !chat.blocked
    val refused = chat.problem != null && chat.messages.any { it.state == DmSendState.FAILED }
    val search = DmNav.search
    val typing = talk && !chat.otherDevice && !refused // 입력 칸이 보인다
    // 나가던 대화를 도로 열거나 차단을 풀어 입력 칸이 다시 보일 때도 답하던 글을 되살린다.
    val current = DmNav.openPeer == peer
    DisposableEffect(typing, current) { if (current) { DmNav.canType = typing; DmNav.resumeReply(chat, typing) }; onDispose {} }
    var flash by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(flash) { if (flash != null) { delay(1_300); flash = null } }
    // 연결을 기다린다는 줄이 목록 맨 아래에 있으면 글 번호가 하나씩 밀린다.
    fun indexOf(id: String) = newest.indexOfFirst { it.id == id }.let { if (it < 0) -1 else it + list.layoutInfo.totalItemsCount - newest.size }
    suspend fun scrollToMessage(id: String) { indexOf(id).takeIf { it >= 0 }?.let { list.animateScrollToItem(it, -list.layoutInfo.viewportSize.height / 2); flash = id } }
    fun jumpTo(id: String) { scope.launch { scrollToMessage(id) } }
    // 인용을 눌러 옛 글로 갔으면 아래 버튼이 보던 답장으로 돌려보낸다. 그 답장이 다시 보이면 잊는다.
    var cameFrom by remember { mutableStateOf<String?>(null) }
    fun isBelow(id: String) = latest.indexOfFirst { it.id == id }.let { it >= 0 && it + list.layoutInfo.totalItemsCount - latest.size < list.firstVisibleItemIndex }
    fun openQuote(id: String, from: String) { scope.launch { try { scrollToMessage(id) } finally { if (isBelow(from)) cameFrom = from } } }
    LaunchedEffect(cameFrom) { cameFrom?.let { id -> snapshotFlow { isBelow(id) }.first { !it }; cameFrom = null } }
    LaunchedEffect(Unit) { if (firstNew != null) { snapshotFlow { list.layoutInfo.totalItemsCount }.first { it > 0 }; withFrameNanos { }; indexOf(firstNew).takeIf { it > 0 }?.let { list.scrollToItem(it, -list.layoutInfo.viewportSize.height * 3 / 4) }; opened = true } }
    // 맨 아래를 보고 있거나 내가 보냈으면 새 글로 내려간다. 위로 올려 읽는 중이면 그대로 둔다.
    val shown = remember { arrayOf(newest) }
    LaunchedEffect(newest.firstOrNull()?.id) {
        // 마지막 글이 지워져 앞 글이 맨 아래가 된 것은 새 글이 아니다.
        val arrived = shown[0].none { it.id == newest.firstOrNull()?.id }
        shown[0] = newest
        if (!arrived) return@LaunchedEffect
        if (list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0) else if (newest.firstOrNull()?.mine == true) list.scrollToItem(0)
    }
    var origin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val searchable = chat.messages.any { !it.notice } && !chat.otherDevice
    SideEffect { if (DmNav.openPeer == peer) DmNav.canSearch = searchable }
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInWindow().topLeft }.onPreviewKeyEvent(DmNav::onKey)) {
    Column(Modifier.fillMaxSize()) {
        val waiting = !chat.connected && chat.messages.any { it.state == DmSendState.WAITING }
        if (search != null) SearchField(search, uiColors)
        else DmHeader(chat.title, onBack, "디엠 목록으로 돌아가기", onTitle = { info = true }, leading = { Avatar(chat, 40) },
            subtitle = when {
                chat.blocked -> "차단함"
                // 닉네임은 누구나 따라 쓸 수 있어 식별코드를 보인다.
                !chat.accepted -> chat.peer.takeIf { it != chat.title }
                chat.holdForNewKey -> "암호 키가 바뀜"
                chat.connected && chat.timer > 0 -> "종단간 암호화 · ${timerName(chat.timer)} 뒤 삭제"
                chat.verified -> "암호 확인됨"
                chat.connected -> "종단간 암호화"
                waiting && !stuck -> "상대 앱을 기다리는 중"
                else -> chat.peer.takeIf { it != chat.title }
            }, subtitleColor = if (chat.holdForNewKey) uiColors.warningText else if (chat.verified && !chat.blocked) uiColors.success else uiColors.textSecondary) {
            Box {
                IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "대화 메뉴") }
                DropdownMenu(menu, { menu = false }) {
                    if (searchable) DropdownMenuItem({ Text("대화에서 찾기") }, { menu = false; DmNav.search = "" }, leadingIcon = { Icon(Icons.Outlined.Search, null) })
                    if (talk && (chat.messages.isNotEmpty() || chat.timer > 0)) {
                        MuteItem(dm, chat) { menu = false }
                        if (chat.takesPhotos || chat.showsPhotos == true) DropdownMenuItem({ Text("사진 바로 보기") }, { dm.setShowsPhotos(peer, chat.showsPhotos != true) }, leadingIcon = { Icon(Icons.Outlined.Image, null) },
                            trailingIcon = { Text(if (chat.showsPhotos == true) "켬" else "끔", style = MaterialTheme.typography.bodyMedium, color = if (chat.showsPhotos == true) uiColors.primary else uiColors.textSecondary) })
                        DropdownMenuItem({ Text("자동 삭제") }, { menu = false; timer = true }, leadingIcon = { Icon(Icons.Outlined.Timer, null) },
                            trailingIcon = { Text(timerName(chat.timer), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary) })
                    }
                    DropdownMenuItem({ Text("대화 정보") }, { menu = false; info = true }, leadingIcon = { Icon(Icons.Outlined.Info, null) })
                }
            }
        }
        HorizontalDivider(color = uiColors.outline)
        if (notice != null) DmBanner(notice, uiColors, warning = notice != PAUSED, action = TAKE_BACK.takeIf { notice == problemText(DmProblem.OTHER_TAB) }, onAction = dm::refresh)
        if (chat.holdForNewKey) Column(Modifier.fillMaxWidth().background(uiColors.warning.copy(alpha = 0.14f)).padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
            Text("상대가 앱을 다시 깔았거나 기기를 바꿨을 수 있어요. 계속하기 전에는 메시지를 보내지 않아요.".keepWords(), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.align(Alignment.End)) {
                TextButton({ info = true }) { Text("숫자 보기", color = uiColors.primary) }
                TextButton({ dm.acceptNewKey(peer) }) { Text("계속 대화", color = uiColors.primary, fontWeight = FontWeight.SemiBold) }
            }
        }
        if (chat.otherDevice && !chat.blocked) Column(Modifier.weight(1f).fillMaxWidth().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Text("다른 기기에서 하던 대화예요".keepWords(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text("이어가면 그 기기에서는 새 글을 못 읽어요".keepWords(), color = uiColors.textSecondary, textAlign = TextAlign.Center)
            Spacer(Modifier.height(20.dp))
            PrimaryButton("이 기기에서 이어가기", { dm.takeOver(peer) })
        } else Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize(), list, reverseLayout = true, contentPadding = PaddingValues(vertical = 10.dp)) {
            // 오래 답이 없으면 내 쪽 까닭도 알린다(내 방명록이 막혔는지는 앱이 알 수 없다).
            val longWait = waiting && chat.messages.first { it.state == DmSendState.WAITING }.at < currentTimeMillis() - 3_600_000L
            if (!chat.connected && chat.accepted && chat.problem == null && !stuck) item("waiting") {
                CenterNote(if (longWait) "하나 더 보내면 상대에게 다시 알려요\n내 방명록도 열려 있어야 답을 받아요" else "상대가 디엠을 켜 두면 전달돼요", uiColors)
            }
            itemsIndexed(newest, key = { _, m -> (if (m.mine) "m" else "p") + m.id }) { index, message ->
                val older = newest.getOrNull(index + 1)
                val newer = newest.getOrNull(index - 1)
                Column(Modifier.animateItem()) {
                    if (older == null || dayOf(older.at) != dayOf(message.at)) CenterNote(dayLine(message.at, currentTimeMillis()), uiColors)
                    if (message.id == firstNew && !message.mine) Text("여기부터 새 글", Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).background(uiColors.primary.copy(alpha = 0.12f), RoundedCornerShape(10.dp)).padding(vertical = 5.dp),
                        style = MaterialTheme.typography.labelMedium, color = uiColors.primary, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    if (message.notice) { if (!chat.holdForNewKey) CenterNote(message.text, uiColors) }
                    else {
                        Bubble(message, chat, lastOfGroup = !sameGroup(message, newer), firstOfGroup = !sameGroup(older, message), uiColors, dm, flash == message.id,
                            onQuote = { openQuote(it, message.id) }, onReply = if (typing && message.state != DmSendState.FAILED) ({ DmNav.startReply(peer, message.id) }) else null,
                            onReact = if (talk && message.state != DmSendState.FAILED) ({ dm.react(peer, message.id, it.takeIf { e -> e != message.myReaction }) }) else null, onView = { viewing = message }) { failed = message }
                    }
                }
            }
        }
            // 넘기는 동안 어느 날을 보고 있는지 위에 띄운다.
            val day by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.let { top -> latest.getOrNull(top.index - (list.layoutInfo.totalItemsCount - latest.size)) }?.let { dayLine(it.at, currentTimeMillis()) } } }
            androidx.compose.animation.AnimatedVisibility(list.isScrollInProgress && away && day != null, Modifier.align(Alignment.TopCenter), enter = fadeIn(), exit = fadeOut(tween(300, delayMillis = 700))) {
                Text(day.orEmpty(), Modifier.padding(top = 8.dp).background(uiColors.surfaceVariant.copy(alpha = 0.94f), RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
            }
            androidx.compose.animation.AnimatedVisibility(away && search == null, Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 8.dp), enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                Box {
                    Surface({ val back = cameFrom; if (back != null) jumpTo(back) else scope.launch { if (list.firstVisibleItemIndex > 30) list.scrollToItem(10); list.animateScrollToItem(0) } }, Modifier.padding(top = 12.dp).size(44.dp), shape = CircleShape, color = bubbleColor(false, uiColors), shadowElevation = 4.dp) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.KeyboardArrowDown, if (cameFrom != null) "보던 답장으로" else "맨 아래로", tint = uiColors.textSecondary) }
                    }
                    // 뒤의 파란 말풍선과 섞이지 않게 테를 두른다.
                    if (missed > 0) Box(Modifier.align(Alignment.TopCenter).offset(y = (-4).dp).background(uiColors.background, CircleShape).padding(2.dp)) { CountPill(missed, uiColors) }
                }
            }
        }
        when {
            search != null -> SearchBar(newest, search, uiColors) { id -> if (id == null) flash = null else jumpTo(id) }
            chat.blocked -> SoftButton("차단 풀기", { dm.setBlocked(peer, false) }, Modifier.fillMaxWidth().padding(12.dp))
            !chat.accepted -> Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SoftButton("차단", { dm.setBlocked(peer, true); DmNav.openPeer = null }, Modifier.weight(1f))
                PrimaryButton("대화하기", { dm.accept(peer) }, Modifier.weight(1f))
            }
            chat.otherDevice -> {}
            refused -> Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(chat.problem.orEmpty().keepWords(), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                SoftButton("다시 보내기", { chat.messages.filter { it.state == DmSendState.FAILED }.forEach { dm.retry(peer, it.id) } }, Modifier.fillMaxWidth())
            }
            else -> InputBar(chat, uiColors, dm) { id -> jumpTo(id) }
        }
    }
    // 닫히는 동안에도 그 글을 그린다.
    var held by remember { mutableStateOf<Pair<DmMessage, Rect>?>(null) }
    val pressed = DmNav.menu?.let { (id, at) -> chat.messages.firstOrNull { it.id == id }?.let { it to at } }
    SideEffect { if (pressed != null) held = pressed else if (DmNav.menu != null && DmNav.openPeer == peer) DmNav.menu = null }
    AnimatedVisibility(pressed != null, enter = fadeIn(tween(140)), exit = fadeOut(tween(120))) {
        val (message, at) = pressed ?: held ?: return@AnimatedVisibility
        MessageMenu(message, chat, at.translate(-origin), dm, uiColors,
            onReact = if (talk && message.state != DmSendState.FAILED) ({ dm.react(peer, message.id, it.takeIf { e -> e != message.myReaction }) }) else null,
            onReply = if (typing && message.state != DmSendState.FAILED) ({ DmNav.startReply(peer, message.id) }) else null,
            onEdit = if (typing && chat.canEdit(message)) ({ DmNav.startEdit(peer, message) }) else null,
            onCopyPart = { copying = message.text },
            onBlock = if (message.photo != null && !message.mine && talk) ({ dm.setBlocked(peer, true) }) else null,
            onDelete = { if (message.state == DmSendState.WAITING) dm.deleteMessage(peer, message.id) else deleting = message }) { DmNav.menu = null }
    }
    }
    if (info) ChatInfoDialog(dm, chat, uiColors) { info = false }
    copying?.let { CopyPartDialog(it, uiColors) { copying = null } }
    if (timer) TimerDialog(dm, chat, uiColors) { timer = false }
    deleting?.let { message -> DmConfirm(if (message.photo != null) "이 사진을 지울까요?" else if (message.dccon == null) "이 글을 지울까요?" else "이 디시콘을 지울까요?", "상대에게서도 지워요. 이미 봤을 수는 있어요." + if (message.photo != null) " 디시 서버에 올린 파일은 지울 수 없어요." else "", "지우기", uiColors, { deleting = null }) { dm.deleteMessage(peer, message.id) } }
    DmNav.photo?.takeIf { it.peer == peer }?.let { SendPhotoDialog(dm, it, uiColors) }
    // 보는 사이 상대가 지웠으면 닫는다.
    viewing?.let { old -> chat.messages.firstOrNull { it.id == old.id && it.mine == old.mine } }?.let { message -> message.photo?.let { PhotoViewer(message, it, dm, if (!message.mine && talk) ({ dm.setBlocked(peer, true) }) else null) { viewing = null } } }
    failed?.let { message ->
        AlertDialog({ failed = null }, title = { Text("보내지 못했어요") }, text = { message.failReason?.let { Text(it.keepWords()) } },
            confirmButton = { TextButton(ignoringEarlyPress { failed = null; dm.retry(peer, message.id) }) { Text("다시 보내기", color = uiColors.primary) } },
            dismissButton = { TextButton(ignoringEarlyPress { failed = null; dm.deleteMessage(peer, message.id) }) { Text("지우기", color = uiColors.danger) } })
    }
}

@Composable
private fun CenterNote(text: String, uiColors: UiColors) = Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
    Text(text.keepWords(), Modifier.background(uiColors.card, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelMedium, color = uiColors.textSecondary, textAlign = TextAlign.Center)
}

/** 답하는 글 한 줄. 누르면 그 글로 간다. [onDark]면 파란 말풍선 안. */
@Composable
private fun QuoteLine(quoted: DmMessage?, chat: DmChat, dm: DmPort, uiColors: UiColors, onDark: Boolean, modifier: Modifier = Modifier, title: String? = null, plain: Boolean = false, onClick: (() -> Unit)?) {
    val accent = if (onDark) Color.White else uiColors.primary
    Row(modifier.clip(RoundedCornerShape(8.dp)).background(if (plain) Color.Transparent else accent.copy(alpha = if (onDark) 0.18f else 0.10f)).clickable(remember { MutableInteractionSource() }, null, quoted != null && onClick != null, "원래 글 보기", Role.Button) { onClick?.invoke() }.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(accent))
        if (quoted?.dccon != null) DmDccon(dm, quoted.dccon, uiColors, Modifier.padding(start = 6.dp).size(34.dp).clearAndSetSemantics {})
        Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
            if (quoted != null) Text(title ?: if (quoted.mine) "나" else chat.title, style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(quoted?.text?.replace('\n', ' ') ?: "지워진 글", style = MaterialTheme.typography.bodySmall, color = if (onDark) accent else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 왼쪽으로 밀면 답장한다. 끝까지 밀리면 떨림으로 알리고, 놓으면 제자리로 튕겨 온다. */
@Composable
private fun SwipeToReply(onReply: (() -> Unit)?, uiColors: UiColors, modifier: Modifier, content: @Composable () -> Unit) {
    val shift = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val reply by rememberUpdatedState(onReply)
    val far = with(LocalDensity.current) { 56.dp.toPx() }
    Box(modifier.fillMaxWidth().then(if (onReply == null) Modifier else Modifier.pointerInput(far) {
        var dragged = 0f
        fun back() { scope.launch { shift.animateTo(0f, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMedium)) } }
        detectHorizontalDragGestures({ dragged = 0f }, { if (dragged <= -far) reply?.invoke(); back() }, { back() }) { change, by ->
            val before = dragged
            dragged = (dragged + by).coerceIn(-far * 1.5f, 0f)
            if (dragged != before) change.consume()
            if (before > -far && dragged <= -far) haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            scope.launch { shift.snapTo(dragged) }
        }
    })) {
        val pulled = (-shift.value / far).coerceIn(0f, 1f)
        if (pulled > 0f) Box(Modifier.align(Alignment.CenterEnd).padding(end = 20.dp).size(32.dp).alpha(pulled).background(uiColors.primary.copy(alpha = if (pulled == 1f) 1f else 0.5f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.Reply, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onPrimary)
        }
        Box(Modifier.offset { IntOffset(shift.value.toInt(), 0) }) { content() }
    }
}

/** 같은 사람이 이어 쓴 글은 붙여 보인다. 10분 넘게 쉬었으면 끊는다. */
private fun sameGroup(older: DmMessage?, newer: DmMessage?) = older != null && newer != null && !older.notice && !newer.notice && older.mine == newer.mine &&
    dayOf(older.at) == dayOf(newer.at) && newer.at - older.at < 10 * 60_000L

/** 어두운 화면에서는 밝은 파랑이 눈부시고 상대 말풍선이 바탕에 묻혀 따로 고른다. */
internal fun bubbleColor(mine: Boolean, uiColors: UiColors) = if (uiColors.card.luminance() > 0.5f) (if (mine) uiColors.primary else uiColors.card) else if (mine) Color(0xFF2F5FB3) else Color(0xFF262A32)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Bubble(message: DmMessage, chat: DmChat, lastOfGroup: Boolean, firstOfGroup: Boolean, uiColors: UiColors, dm: DmPort, flash: Boolean, onQuote: (String) -> Unit,
                   onReply: (() -> Unit)?, onReact: ((String) -> Unit)?, onView: () -> Unit, onFailed: () -> Unit) {
    val mine = message.mine
    val isFailed = message.state == DmSendState.FAILED
    val haptic = LocalHapticFeedback.current
    val lit by animateColorAsState(if (flash) uiColors.primary.copy(alpha = if (uiColors.card.luminance() > 0.5f) 0.16f else 0.32f) else Color.Transparent, tween(300))
    val bounds = remember { arrayOfNulls<Rect>(1) }
    fun open() { if (DmNav.menu == null) bounds[0]?.let { DmNav.menu = message.id to it } }
    fun hold() { if (DmNav.menu == null) { haptic.performHapticFeedback(HapticFeedbackType.LongPress); open() } }
    val place = Modifier.onGloballyPositioned { bounds[0] = Rect(it.positionInWindow(), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())) }
    // 말풍선 옆 빈 곳을 눌러도 그 글을 누른 것이다. 눌린 빛은 말풍선에만 보인다.
    val touch = remember { MutableInteractionSource() }
    val press = Modifier.onSecondaryClick(::open).onHold(::hold)
        .combinedClickable(touch, null, onLongClickLabel = "메뉴", onLongClick = ::hold, hapticFeedbackEnabled = false,
            onDoubleClick = onReact?.let { { it(DM_REACTIONS.first()) } }) { if (isFailed) onFailed() }
    val gap = if (firstOfGroup) 6.dp else 0.dp
    SwipeToReply(onReply, uiColors, Modifier.drawBehind { drawRect(lit, androidx.compose.ui.geometry.Offset(0f, gap.toPx()), size.copy(height = size.height - gap.toPx())) }) {
        // 화면 가장자리와 글 사이 틈까지 눌린다.
        Row(Modifier.fillMaxWidth().then(press).padding(start = 12.dp, top = gap + 2.dp, end = 12.dp, bottom = 2.dp), horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start, verticalAlignment = Alignment.CenterVertically) {
            if (mine && message.isText) Spacer(Modifier.width(48.dp))
            if (isFailed) IconButton(onFailed) { Icon(Icons.Filled.Error, "보내지 못함. 눌러서 다시 보내기", tint = uiColors.danger) }
            // 메뉴에 떠 있는 동안 제자리는 비워 둔다.
            Box(Modifier.weight(1f, fill = false).alpha(if (DmNav.menu?.first == message.id) 0f else 1f)) { BubbleBody(message, chat, lastOfGroup, uiColors, dm, place.indication(touch, LocalIndication.current), onQuote, onReact, if (isFailed) onFailed else onView) }
            if (!mine && message.isText) Spacer(Modifier.width(48.dp))
        }
    }
}

/** 링크나 인용 위를 길게 눌러도 메뉴가 열리게 안쪽보다 먼저 본다. 열렸으면 뗄 때 링크가 눌리지 않게 삼킨다. */
@Composable
private fun Modifier.onHold(action: () -> Unit): Modifier {
    val run by rememberUpdatedState(action)
    return pointerInput(Unit) { awaitEachGesture {
        // 미끄러지는 목록을 잡은 누름은 목록이 이미 가져갔다.
        val down = awaitFirstDown(pass = PointerEventPass.Initial)
        val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            // 넘기거나 미는 중이면 말풍선도 따라 움직여 거리로는 모른다. 다른 동작이 가져갔는지 끝에서 본다.
            do { val event = awaitPointerEvent(PointerEventPass.Final) } while (event.changes.all { it.pressed && (!it.previousPressed || !it.isConsumed) && (it.position - down.position).getDistance() <= viewConfiguration.touchSlop })
        }
        if (ended != null) return@awaitEachGesture
        run()
        do { val event = awaitPointerEvent(PointerEventPass.Initial); event.changes.forEach { it.consume() } } while (event.changes.any { it.pressed })
    } }
}

/** 이번에 켠 뒤 그림을 못 받은 유튜브 영상. */
private val lostVideos = mutableSetOf<String>()

/** 말풍선 하나. 목록과 메뉴에서 같은 모양으로 그린다. */
@Composable
private fun BubbleBody(message: DmMessage, chat: DmChat, lastOfGroup: Boolean, uiColors: UiColors, dm: DmPort, press: Modifier, onQuote: ((String) -> Unit)?, onReact: ((String) -> Unit)?, onView: (() -> Unit)?) {
    val mine = message.mine
    // 이모지만 1~3개 보낸 글은 말풍선 없이 크게 보인다.
    val emojis = if (message.isText && message.replyTo == null) remember(message.text) { emojiCount(message.text) } else 0
    val big = emojis in 1..3
    val onBlue = mine && !big
    val fill = if (big) Color.Transparent else bubbleColor(mine, uiColors)
    val ink = if (onBlue) Color.White else MaterialTheme.colorScheme.onSurface
    val quoted = message.replyTo?.let { id -> chat.messages.firstOrNull { it.id == id && !it.notice } }
    val jump = if (quoted != null && onQuote != null) ({ onQuote(quoted.id) }) else null
    @Composable fun Meta(color: Color) = Row(verticalAlignment = Alignment.CenterVertically) {
        Text((if (message.edited) "수정됨 " else "") + clock(message.at), style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1, softWrap = false)
        if (mine && message.state != DmSendState.FAILED) { Spacer(Modifier.width(3.dp)); Crossfade(if (chat.ops.any { it.kind == DmOpKind.EDIT && it.target == message.id }) DmSendState.WAITING else message.state) { SendMark(it, color, uiColors) } }
    }
    val reacted = message.myReaction != null || message.peerReaction != null
    if (message.dccon != null) {
        // 인용과 시각은 콘을 가리지 않게 옆에 둔다.
        val side: @Composable RowScope.() -> Unit = {
            Column(Modifier.weight(1f, fill = false).height(136.dp), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
                if (message.replyTo != null) Box(Modifier.background(bubbleColor(false, uiColors), RoundedCornerShape(8.dp))) { QuoteLine(quoted, chat, dm, uiColors, false, onClick = jump) }
                Spacer(Modifier.weight(1f))
                Meta(uiColors.textSecondary)
            }
        }
        Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            Row(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (mine) side()
                Box(Modifier.clip(RoundedCornerShape(16.dp)).then(press)) { DmDccon(dm, message.dccon, uiColors, Modifier.size(136.dp)) }
                if (!mine) side()
            }
            if (reacted) Reactions(message, uiColors.primary, onReact)
        }
        return
    }
    if (message.photo != null) return Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        if (message.replyTo != null) Box(Modifier.padding(bottom = 4.dp).background(bubbleColor(false, uiColors), RoundedCornerShape(8.dp))) { QuoteLine(quoted, chat, dm, uiColors, false, onClick = jump) }
        Box(Modifier.clip(RoundedCornerShape(18.dp)).then(press)) { PhotoBox(message, message.photo, chat, dm, uiColors, onView, onReact?.let { { it(DM_REACTIONS.first()) } }) { Meta(Color.White) } }
        if (reacted) Box(Modifier.padding(top = 4.dp)) { Reactions(message, uiColors.primary, onReact) }
    }
    val link = remember(message.text) { firstLink(message.text) }
    // 유튜브는 보낸 쪽이 제목을 못 읽었어도 주소만으로 그림을 보일 수 있다.
    val video = link?.let(::youtubeId)
    // 받지 않은 요청에서는 그림을 받으러 가지 않는다. null이면 아직 받는 중.
    val wanted = video?.takeIf { dm.showsYoutube && chat.accepted && !chat.blocked }
    // 한 번 못 받은 그림은 빈 상자부터 보이지 않고, 다시 받아지면 그때 보인다.
    fun start(): Result<AnimatedPicture?>? = if (wanted == null || wanted in lostVideos) Result.success(null) else null
    val picture by produceState(start(), wanted) {
        value = start()
        if (wanted != null) { val got = dm.youtubeImage(wanted); if (got == null) lostVideos += wanted else lostVideos -= wanted; value = Result.success(got) }
    }
    val showPicture = wanted != null && picture.let { it == null || it.getOrNull() != null }
    val preview = link?.takeIf { linkHost(it).isNotEmpty() && (message.linkTitle != null || showPicture) }
    // 무리의 마지막 말풍선만 말한 쪽 아래 모서리를 뾰족하게.
    val tail = if (lastOfGroup) 4.dp else 18.dp
    Column(Modifier.widthIn(max = if (preview != null) 344.dp else 460.dp).clip(RoundedCornerShape(18.dp, 18.dp, if (mine) tail else 18.dp, if (mine) 18.dp else tail)).background(fill).then(press)
        .padding(horizontal = 12.dp, vertical = if (big) 2.dp else 7.dp)
        // 미리보기가 있으면 주소 길이와 상관없이 늘 같은 폭.
        .then(if (preview != null) Modifier.fillMaxWidth() else if (message.replyTo != null || reacted && !big) Modifier.width(IntrinsicSize.Max) else Modifier), horizontalAlignment = if (big && mine) Alignment.End else Alignment.Start) {
        if (message.replyTo != null) QuoteLine(quoted, chat, dm, uiColors, mine, Modifier.fillMaxWidth().padding(bottom = 4.dp), onClick = jump)
        val quiet = if (onBlue) ink.copy(alpha = 0.92f) else uiColors.textSecondary
        val find = DmNav.search.orEmpty().trim()
        TextWithMeta(remember(message.text, ink, find, DmNav.hit == message.id) { dmText(message.text, ink, find, DmNav.hit == message.id) }, ink, if (message.replyTo != null || reacted && !big || preview != null) Modifier.fillMaxWidth() else Modifier, if (big) (if (emojis == 1) 3f else 2f) else 1f) { if (!reacted && preview == null) Meta(quiet) }
        if (preview != null) LinkCard(preview, message.linkTitle, showPicture, picture?.getOrNull(), uiColors, onBlue, onQuote != null)
        if (reacted || preview != null) Row((if (big) Modifier else Modifier.fillMaxWidth()).padding(top = if (big) 0.dp else 5.dp), verticalAlignment = Alignment.Bottom) {
            Reactions(message, if (onBlue) Color.White else uiColors.primary, onReact)
            Spacer(if (big) Modifier.width(6.dp) else Modifier.weight(1f).widthIn(min = 10.dp))
            Meta(quiet)
        }
    }
}

/** 링크 미리보기: 유튜브면 그림, 그 아래 제목과 실제로 열리는 곳. */
@Composable
private fun LinkCard(link: String, title: String?, showPicture: Boolean, picture: AnimatedPicture?, uiColors: UiColors, onDark: Boolean, enabled: Boolean) {
    val uri = LocalUriHandler.current
    val accent = if (onDark) Color.White else uiColors.primary
    Column(Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(accent.copy(alpha = if (onDark) 0.18f else 0.10f))
        .clickable(enabled, "링크 열기", Role.Button) { runCatching { uri.openUri(link) } }) {
        if (showPicture) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                picture?.let { AnimatedPictureImage(it, "영상 그림", Modifier.fillMaxSize().clearAndSetSemantics {}) }
                Box(Modifier.size(44.dp).background(Color.Black.copy(alpha = 0.6f), CircleShape), contentAlignment = Alignment.Center) { Icon(Icons.Filled.PlayArrow, null, Modifier.size(28.dp), tint = Color.White) }
            }
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            if (title != null) Text(title.keepWords(), style = MaterialTheme.typography.bodyMedium, color = if (onDark) Color.White else MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            // 줄이지 않고 줄을 바꾼다: 끝이 잘리면 어디로 가는지 숨는다.
            Text(shownHost(link), style = MaterialTheme.typography.labelMedium, color = if (onDark) Color.White.copy(alpha = 0.92f) else uiColors.textSecondary)
        }
    }
}

/** 글을 일부만 골라 복사한다. 처음에는 모두 골라져 있다. */
@Composable
private fun CopyPartDialog(text: String, uiColors: UiColors, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var value by remember { mutableStateOf(TextFieldValue(text, TextRange(0, text.length))) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { field.requestFocus() } }
    val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    AlertDialog(onDismiss, modifier = Modifier.widthIn(max = width - 32.dp), title = { Text("골라서 복사") }, text = {
        androidx.compose.foundation.text.BasicTextField(value, { value = it.copy(text = text) }, Modifier.fillMaxWidth().heightIn(max = 320.dp).focusRequester(field), readOnly = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface))
    }, confirmButton = { TextButton({ clipboard.trySetText(text.substring(value.selection.min, value.selection.max)); onDismiss() }, enabled = !value.selection.collapsed) { Text("복사") } },
        dismissButton = { TextButton(onDismiss) { Text("취소", color = uiColors.textSecondary) } })
}

/** 글 끝 줄에 자리가 있으면 그 줄 오른쪽 끝에, 없으면 다음 줄 오른쪽 끝에 시각을 둔다. */
@Composable
private fun TextWithMeta(text: AnnotatedString, color: Color, modifier: Modifier, scale: Float = 1f, meta: @Composable () -> Unit) {
    val layout = remember { arrayOfNulls<TextLayoutResult>(1) }
    Layout({
        Text(text, color = color, style = MaterialTheme.typography.bodyLarge.let { if (scale == 1f) it else it.copy(fontSize = it.fontSize * scale, lineHeight = it.fontSize * scale * 1.15f) }, onTextLayout = { layout[0] = it }, modifier = Modifier.drawBehind { layout[0]?.let { drawFound(it) } })
        Box { meta() }
    }, modifier, object : MeasurePolicy {
        override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
            val body = measurables[0].measure(constraints.copy(minWidth = 0, minHeight = 0))
            val time = measurables[1].measure(Constraints())
            val end = layout[0]?.let { kotlin.math.ceil(it.getLineRight(it.lineCount - 1)).toInt() } ?: body.width
            val need = if (time.width == 0) 0 else end + 10.dp.roundToPx() + time.width
            val inline = need <= constraints.maxWidth
            val width = maxOf(body.width, if (inline) need else time.width, constraints.minWidth)
            val height = if (inline) body.height else body.height + time.height
            return layout(width, height) { body.place(0, 0); time.place(width - time.width, height - time.height - if (inline) 2.dp.roundToPx() else 0) }
        }
        override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int): Int {
            val time = measurables[1].maxIntrinsicWidth(height)
            return measurables[0].maxIntrinsicWidth(height) + if (time == 0) 0 else time + 10.dp.roundToPx()
        }
    })
}

/** 찾은 말 뒤를 칠한다. 글자 바탕색은 한글과 빈칸의 높이가 달라 들쭉날쭉해 줄 높이로 그린다. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFound(layout: TextLayoutResult) = layout.layoutInput.text.let { text ->
    text.getStringAnnotations(FOUND, 0, text.length).forEach { found ->
        (found.start until found.end).groupBy(layout::getLineForOffset).forEach { (line, at) ->
            val boxes = at.map(layout::getBoundingBox).filter { it.width > 0f }
            if (boxes.isNotEmpty()) {
                val left = boxes.minOf { it.left } - 1.dp.toPx(); val top = layout.getLineTop(line) + 1.dp.toPx()
                drawRoundRect(if (found.item == "now") Color(0xFFFF9F43) else Color(0xFFFFE082), androidx.compose.ui.geometry.Offset(left, top),
                    androidx.compose.ui.geometry.Size(boxes.maxOf { it.right } + 1.dp.toPx() - left, layout.getLineBottom(line) - 1.dp.toPx() - top), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
            }
        }
    }
}
private const val FOUND = "found"

@Composable
private fun Reactions(message: DmMessage, accent: Color, onReact: ((String) -> Unit)?) = Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    listOfNotNull(message.peerReaction, message.myReaction).groupingBy { it }.eachCount().forEach { (emoji, count) -> key(emoji) {
        val own = emoji == message.myReaction
        // 새로 붙을 때 톡 튀어나온다.
        val pop = remember { Animatable(0.4f) }
        LaunchedEffect(Unit) { pop.animateTo(1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow)) }
        Row(Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }.clip(CircleShape).background(accent.copy(alpha = if (own) 0.30f else 0.14f))
            .clickable(onReact != null, if (own) "내 반응 빼기" else "같은 반응 하기", Role.Button) { onReact?.invoke(emoji) }.padding(horizontal = 9.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(emoji, style = MaterialTheme.typography.bodyMedium)
            if (count > 1) Text(" $count", style = MaterialTheme.typography.labelMedium, color = accent, fontWeight = FontWeight.Bold)
        }
    } }
}

/** 뒤를 어둡게 하고 누른 글만 띄운다: 위에 반응, 아래에 할 일. 자리가 모자라면 글을 밀어 옮긴다. */
@Composable
private fun MessageMenu(message: DmMessage, chat: DmChat, at: Rect, dm: DmPort, uiColors: UiColors, onReact: ((String) -> Unit)?, onReply: (() -> Unit)?, onEdit: (() -> Unit)?, onCopyPart: () -> Unit, onBlock: (() -> Unit)?, onDelete: () -> Unit, onClose: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val grow = remember { Animatable(0.85f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, spring(0.75f, Spring.StiffnessMediumLow)) }
    val panel = if (uiColors.card.luminance() > 0.5f) uiColors.card else Color(0xFF2B2F38)
    val pop = Modifier.graphicsLayer { scaleX = grow.value; scaleY = grow.value; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (message.mine) 1f else 0f, 0.5f) }
    fun close(action: () -> Unit) = { onClose(); action() }
    Layout({
        if (onReact != null) Surface(pop, CircleShape, panel, shadowElevation = 6.dp) {
            Row(Modifier.padding(4.dp)) { DM_REACTIONS.forEach { emoji ->
                // 좁은 화면에서는 고르게 줄어 한 줄에 다 들어간다.
                Box(Modifier.weight(1f, fill = false).size(48.dp).clip(CircleShape).background(if (emoji == message.myReaction) uiColors.primary.copy(alpha = 0.22f) else Color.Transparent)
                    .selectable(emoji == message.myReaction, role = Role.Button, onClick = close { onReact(emoji) }), contentAlignment = Alignment.Center) { Text(emoji, style = MaterialTheme.typography.headlineSmall) }
            } }
        } else Spacer(Modifier)
        Box(Modifier.clipToBounds().wrapContentHeight(Alignment.Top, unbounded = true).clearAndSetSemantics {}) { BubbleBody(message, chat, true, uiColors, dm, Modifier, null, null, null) }
        Surface(pop, RoundedCornerShape(18.dp), panel, contentColor = MaterialTheme.colorScheme.onSurface, shadowElevation = 6.dp) {
            Column(Modifier.width(200.dp).verticalScroll(rememberScrollState()).padding(vertical = 6.dp)) {
                if (onReply != null) MenuRow("답장", Icons.AutoMirrored.Outlined.Reply, uiColors, close(onReply))
                if (message.isText) MenuRow("복사", Icons.Outlined.ContentCopy, uiColors, close { clipboard.trySetText(message.text) })
                // 링크만 보낸 글은 "복사"와 같다.
                if (message.isText) firstLink(message.text)?.takeIf { it != message.text.trim() }?.let { link -> MenuRow("링크 복사", Icons.Outlined.Link, uiColors, close { clipboard.trySetText(link) }) }
                if (message.isText && message.text.length > 1) MenuRow("골라서 복사", Icons.Outlined.TextFields, uiColors, close(onCopyPart))
                if (onEdit != null) MenuRow("수정", Icons.Outlined.Edit, uiColors, close(onEdit))
                if (onBlock != null) MenuRow("차단", Icons.Outlined.Block, uiColors, close(onBlock), uiColors.danger)
                if (message.mine) MenuRow(if (message.state == DmSendState.WAITING) "보내기 취소" else "지우기", Icons.Outlined.Delete, uiColors, close(onDelete), uiColors.danger)
            }
        }
    }, Modifier.fillMaxSize().semantics { paneTitle = "메시지 메뉴" }.background(Color.Black.copy(alpha = if (uiColors.card.luminance() > 0.5f) 0.32f else 0.55f)).clickable(remember { MutableInteractionSource() }, null, onClickLabel = "메뉴 닫기", onClick = onClose)) { parts, c ->
        val gap = 8.dp.roundToPx()
        val loose = c.copy(minWidth = 0, minHeight = 0)
        val top = parts[0].measure(loose.copy(maxWidth = (c.maxWidth - 24.dp.roundToPx()).coerceAtLeast(0)))
        // 가로로 돌린 폰처럼 낮으면 메뉴 안에서 넘긴다.
        // 넓고 낮으면 누른 글이 보이게 메뉴를 글 옆에 둔다.
        val beside = c.maxWidth >= 480.dp.roundToPx() && c.maxHeight - top.height - parts[2].maxIntrinsicHeight(c.maxWidth) - gap * 4 < 48.dp.roundToPx()
        val menu = parts[2].measure(loose.copy(maxHeight = (c.maxHeight - if (beside) gap * 2 else top.height + gap * 4).coerceAtLeast(0)))
        val under = if (beside) 0 else menu.height
        val room = (c.maxHeight - top.height - under - gap * 4).coerceAtLeast(0)
        val across = if (beside) c.maxWidth - menu.width - gap * 4 else c.maxWidth
        // 콘은 옆의 시각까지 한 덩어리라 폭을 그대로 두고, 글은 눌린 말풍선과 같은 폭으로 그린다.
        val body = parts[1].measure(if (message.isText) Constraints(maxWidth = at.width.toInt().coerceIn(1, across), maxHeight = room) else Constraints(maxWidth = across - 24.dp.roundToPx(), maxHeight = room))
        val y = at.top.toInt().coerceIn(gap * 2 + top.height, (c.maxHeight - gap * 2 - under - body.height).coerceAtLeast(gap * 2 + top.height))
        fun x(width: Int) = (if (message.mine) at.right.toInt() - width else at.left.toInt()).coerceIn(gap, (c.maxWidth - width - gap).coerceAtLeast(gap))
        layout(c.maxWidth, c.maxHeight) {
            top.place(x(top.width), y - gap - top.height)
            val bodyX = if (message.mine) at.right.toInt() - body.width else at.left.toInt()
            body.place(bodyX, y)
            // 짧은 글이면 반응 줄이 더 넓다. 둘 다 가리지 않게 바깥 끝에 놓는다.
            if (beside) menu.place((if (message.mine) minOf(bodyX, x(top.width)) - gap - menu.width else maxOf(bodyX + body.width, x(top.width) + top.width) + gap).coerceIn(gap, c.maxWidth - menu.width - gap), (y + body.height - menu.height).coerceIn(gap, (c.maxHeight - menu.height - gap).coerceAtLeast(gap)))
            else menu.place(x(menu.width), y + body.height + gap)
        }
    }
}

@Composable
private fun MenuRow(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, uiColors: UiColors, onClick: () -> Unit, color: Color = MaterialTheme.colorScheme.onSurface) =
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (color == uiColors.danger) color else uiColors.textSecondary)
        Spacer(Modifier.width(16.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
    }

@Composable
private fun InputBar(chat: DmChat, uiColors: UiColors, dm: DmPort, onQuote: (String) -> Unit) {
    val peer = chat.peer
    val text = DmNav.drafts[peer].orEmpty()
    val composing = DmNav.composing?.takeIf { it.peer == peer }
    val editing = composing?.takeIf { it.edit }?.id
    val target = composing?.let { c -> chat.messages.firstOrNull { it.id == c.id } }
    // 답하거나 고치던 글이 지워졌다.
    LaunchedEffect(target == null, composing) { if (composing != null && target == null) DmNav.stopCompose() }
    // 글이 밖에서 바뀌면(수정 시작·보낸 뒤) 커서를 끝에 둔다.
    var typed by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val value = if (typed.text == text) typed else TextFieldValue(text, TextRange(text.length))
    val over = text.trim().length > DM_MAX_CHARS
    val ready = text.isNotBlank() && !over
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    val inBrowser = LocalScreenFeatures.current.inBrowser
    var typing by remember { mutableStateOf(false) }
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val floating = DmNav.wide && windowHeight >= 480.dp
    LaunchedEffect(composing) { if (composing != null && !composing.resumed) runCatching { field.requestFocus() } }
    // 폰이 앱을 끝내도 쓰던 글이 남게 멈칫할 때 저장한다.
    val unsaved = DmNav.draftOf(peer)
    val reply = DmNav.replies[peer]
    LaunchedEffect(unsaved, reply) { delay(500); if (DmNav.draftOf(peer) == unsaved && DmNav.replies[peer] == reply) dm.saveDraft(peer, unsaved, reply) }
    // 수정을 보내면 쓰던 글이 칸에 돌아온다. 이어진 두 번째 누름이 그 글을 보내지 않게 잠깐 받지 않는다(사용자 2026-12-25).
    var edited by remember { mutableStateOf<TimeMark?>(null) }
    // Enter를 누르고 있으면 되풀이해 들어온다. 뗐다 누르거나 새로 친 뒤에만 다시 보낸다.
    var enterHeld by remember { mutableStateOf(false) }
    fun submit() {
        if (edited?.let { it.elapsedNow() < EDIT_PAUSE } == true) return
        // 수정이 끝났는데 화면이 아직 그대로일 때 또 누른 것은 받지 않는다. 되살아난 쓰던 글이 나가 버린다.
        if (DmNav.composing?.takeIf { it.peer == peer } !== composing) return
        val text = DmNav.drafts[peer].orEmpty()
        if (text.isBlank() || text.trim().length > DM_MAX_CHARS || DmNav.menu != null) return
        val replyTo = composing?.id
        // 사파리 자판은 비운 칸의 마지막 글자를 기억해 "네"를 보내고 "ㅠ"를 치면 되살린다. 입력을 새로 시작해 잊게 한다.
        // 초점을 놓을 때 칸이 조합 중이던 글을 다시 적으므로 비우기 전에 놓는다.
        val again = inBrowser && typing
        if (again) focus.clearFocus()
        if (composing != null) DmNav.stopCompose()
        // 저장하지 못했으면 친 글을 입력 칸에 되돌린다.
        if (editing != null) edited = TimeSource.Monotonic.markNow()
        if (editing != null) dm.edit(peer, editing, text) { if (target != null && DmNav.openPeer == peer && DmNav.draftOf(peer).isNullOrEmpty() && DmNav.composing?.edit != true) { DmNav.startEdit(peer, target); DmNav.drafts[peer] = text } }
        else {
            DmNav.drafts.remove(peer)
            DmNav.replies[peer] = null
            dm.send(peer, text, replyTo) { DmNav.giveBack(peer, text, replyTo) }
        }
        if (again) field.requestFocus()
    }
    val photos = rememberDmPhotoTools { DmNav.photo = DmNav.Photo(peer, it, composing?.id) }
    fun sendDccon(path: String) { dm.sendDccon(peer, path, composing?.id); DmNav.stopCompose(); DmNav.replies[peer] = null }
    Column {
        // 닫히는 동안에도 마지막 내용을 그린다.
        var last by remember { mutableStateOf<Pair<DmMessage, Boolean>?>(null) }
        if (target != null) SideEffect { last = target to (editing != null) }
        if (text.length > DM_MAX_CHARS - 100) Text("${text.trim().length}/$DM_MAX_CHARS", Modifier.align(Alignment.End).padding(end = 20.dp),
            style = MaterialTheme.typography.labelSmall, color = if (over) uiColors.danger else uiColors.textSecondary)
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).background(uiColors.card)) {
            AnimatedVisibility(target != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                val (message, isEdit) = target?.let { it to (editing != null) } ?: last ?: return@AnimatedVisibility
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, top = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    QuoteLine(message, chat, dm, uiColors, false, Modifier.weight(1f), if (isEdit) "메시지 수정" else if (message.mine) "나에게 답장" else "${chat.title}에게 답장", plain = true) { onQuote(message.id) }
                    IconButton({ DmNav.stopCompose() }, Modifier.size(40.dp)) { Icon(Icons.Filled.Close, if (isEdit) "수정 취소" else "답장 취소", Modifier.size(20.dp), tint = uiColors.textSecondary) }
                }
            }
            TextField(value, { if (it.text != text) enterHeld = false; typed = it; DmNav.drafts[peer] = it.text }, Modifier.fillMaxWidth().focusRequester(field).onFocusChanged { typing = it.isFocused; enterHeld = false; if (it.isFocused) DmNav.dcconOpen = false }.onPreviewKeyEvent {
                // PC: Enter로 보내고 Shift+Enter로 줄을 바꾼다. 빈 칸에서 위 화살표를 누르면 마지막 내 글을 고친다.
                if ((it.key == Key.Enter || it.key == Key.NumPadEnter) && !it.isShiftPressed) { if (it.type == KeyEventType.KeyDown) { if (!enterHeld) { enterHeld = true; submit() } } else enterHeld = false; true }
                else if (it.key == Key.DirectionUp && it.type == KeyEventType.KeyDown && text.isEmpty() && composing == null) chat.messages.lastOrNull { m -> m.mine && !m.notice }?.takeIf(chat::canEdit)?.let { m -> DmNav.startEdit(peer, m); true } ?: false
                else false
            }, placeholder = { Text("메시지") }, trailingIcon = if (editing != null) null else ({
                Row {
                // 쓰기 시작하면 글 칸을 넓게 쓰게 치운다.
                if (text.isEmpty() && chat.takesPhotos) IconButton({ focus.clearFocus(); photos.pick() }) { Icon(Icons.Outlined.Image, "사진", tint = uiColors.textSecondary) }
                // 자판과 디시콘 판이 겹쳐 화면을 다 가리지 않게 하나만 띄운다.
                IconButton({ if (DmNav.dcconOpen) { DmNav.dcconOpen = false; field.requestFocus() } else { focus.clearFocus(); DmNav.dcconOpen = true } }) {
                    if (DmNav.dcconOpen) Icon(Icons.Outlined.Keyboard, "디시콘 닫고 글 쓰기", tint = uiColors.primary) else Icon(Icons.Outlined.EmojiEmotions, "디시콘", tint = uiColors.textSecondary)
                }
                // PC처럼 크면 대화를 밀어 올리지 않게 띄운다. 방금 보낸 콘(오른쪽)은 가리지 않게 왼쪽으로 비킨다.
                if (DmNav.dcconOpen && floating) Popup(Alignment.BottomEnd, with(LocalDensity.current) { IntOffset(-96.dp.roundToPx(), -60.dp.roundToPx()) }, onDismissRequest = {}) {
                    Surface(Modifier.size(380.dp, 320.dp), RoundedCornerShape(16.dp), uiColors.card, shadowElevation = 8.dp) { DcconPanel(dm, uiColors, ::sendDccon) }
                }
                }
            }), maxLines = 5, shape = RoundedCornerShape(24.dp),
                colors = TextFieldDefaults.colors(focusedContainerColor = uiColors.card, unfocusedContainerColor = uiColors.card,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
            }
            Spacer(Modifier.width(8.dp))
            // 글씨가 커도 한 줄짜리 입력 칸의 가운데에 온다.
            val line = with(LocalDensity.current) { MaterialTheme.typography.bodyLarge.lineHeight.toDp() } + 32.dp
            // 아이폰에서는 버튼이 초점을 가져가면 보낼 때마다 자판이 내려간다.
            FilledIconButton(::submit, Modifier.focusProperties { if (inBrowser) canFocus = false }.padding(bottom = ((line - 48.dp) / 2).coerceAtLeast(4.dp)).size(48.dp), enabled = ready) {
                Crossfade(editing != null) { if (it) Icon(Icons.Filled.Check, "수정하기", Modifier.size(22.dp)) else Icon(Icons.AutoMirrored.Filled.Send, "보내기", Modifier.size(22.dp)) }
            }
        }
        // 큰 글씨나 가로 화면에서도 대화가 보이게 화면의 40%를 넘지 않는다.
        if (DmNav.dcconOpen && !floating) Box(Modifier.fillMaxWidth().height(minOf(272.dp, windowHeight * 0.4f))) { DcconPanel(dm, uiColors, ::sendDccon) }
    }
}

/** 내가 가진 디시콘을 묶음별로 보여 주고, 누르면 바로 보낸다. */
@Composable
private fun DcconPanel(dm: DmPort, uiColors: UiColors, onPick: (String) -> Unit) {
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { failed = false
        // 최근 탭이 뒤늦게 바뀌지 않게 디시의 최근 목록부터 잠깐 기다린다. 못 받으면 디엠에서 보낸 것만 보인다.
        val site = async { dm.siteRecentDccons() }
        val packs = dm.myDccons()
        withTimeoutOrNull(2_000) { site.await() }?.let { DmNav.siteDccons = it }
        if (packs != null) DmNav.dccons = packs else failed = true
    }
    val packs = DmNav.dccons.orEmpty()
    Column(Modifier.fillMaxSize().background(uiColors.card)) {
        if (packs.isEmpty()) Column(Modifier.fillMaxSize().padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            if (DmNav.dccons != null) Text("가진 디시콘이 없어요", color = uiColors.textSecondary)
            else if (failed) {
                Text("디시콘을 불러오지 못했어요", color = uiColors.textSecondary)
                TextButton({ reload++ }) { Text("다시 불러오기", color = uiColors.primary) }
            } else CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
        } else DcconPacks(dm, packs, uiColors, onPick)
    }
}

@Composable
private fun DcconPacks(dm: DmPort, packs: List<DmDcconPack>, uiColors: UiColors, onPick: (String) -> Unit) {
    // 폰에서는 판이 디시콘 버튼 자리에 뜬다. 버튼을 두 번 누르면 고르지 않은 콘이 바로 나가므로 뜬 직후의 누름은 버린다.
    var picked by remember { mutableStateOf("") }
    val pick = ignoringEarlyPress { onPick(picked) }
    val state by dm.state.collectAsState()
    val names = remember(packs) { packs.flatMap { p -> p.paths.mapIndexed { i, path -> path to "${p.title} ${i + 1}" } }.toMap() }
    val latest = remember(state.chats, packs, DmNav.siteDccons) { recentDccons(state.chats, packs, DmNav.siteDccons) }
    // 보는 동안 순서가 바뀌면 다른 콘을 누르게 되므로 판을 열 때와 탭을 누를 때만 새로 맞춘다.
    var recent by remember { mutableStateOf(latest) }
    var chosen by remember { mutableIntStateOf(if (recent.isEmpty()) 0 else RECENT_TAB) }
    val pack = if (chosen == RECENT_TAB) DmDcconPack("최근 디시콘", recent) else packs[chosen.coerceIn(packs.indices)]
    // 묶음은 세로로 세운다: 가로 줄은 마우스 휠로 안 넘어간다.
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(56.dp).fillMaxHeight()) {
            // 묶음이 많아 아래로 내려도 최근 탭은 남는다.
            Box(Modifier.padding(4.dp)) {
                DcconTab("최근 디시콘", chosen == RECENT_TAB, uiColors, { recent = latest; chosen = RECENT_TAB }) {
                    Icon(Icons.Outlined.Schedule, null, Modifier.size(26.dp), if (chosen == RECENT_TAB) uiColors.primary else uiColors.textSecondary)
                }
            }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 4.dp, end = 4.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(packs) { index, item ->
                    DcconTab(item.title, item === pack, uiColors, { chosen = index }) { DmDccon(dm, item.paths.first(), uiColors, Modifier.size(36.dp).clearAndSetSemantics {}) }
                }
            }
        }
        VerticalDivider(color = uiColors.outline)
        if (pack.paths.isEmpty()) Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Text("최근에 쓴 디시콘이 여기에 모여요".keepWords(), color = uiColors.textSecondary, textAlign = TextAlign.Center)
        } else key(pack) {
            LazyVerticalGrid(GridCells.Adaptive(68.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                gridItems(pack.paths) { path ->
                    Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "보내기", role = Role.Button) { picked = path; pick() }
                        .semantics { contentDescription = names[path] ?: "디시콘" }.padding(4.dp)) { DmDccon(dm, path, uiColors, Modifier.fillMaxSize().clearAndSetSemantics {}) }
                }
            }
        }
    }
}

private const val RECENT_TAB = -1

@Composable
private fun DcconTab(title: String, selected: Boolean, uiColors: UiColors, onClick: () -> Unit, picture: @Composable () -> Unit) {
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(if (selected) uiColors.primary.copy(alpha = 0.16f) else Color.Transparent)
        .selectable(selected, role = Role.Tab, onClick = onClick).semantics { contentDescription = title }, contentAlignment = Alignment.Center) { picture() }
}

/** 마우스 오른쪽 클릭(PC). */
private fun Modifier.onSecondaryClick(action: () -> Unit) = pointerInput(action) {
    awaitPointerEventScope { while (true) awaitPointerEvent().let { if (it.type == PointerEventType.Press && it.buttons.isSecondaryPressed) action() } }
}

/** 디시콘 그림. 받는 중이거나 못 받았으면 빈 칸에 아이콘. */
@Composable
private fun DmDccon(dm: DmPort, path: String, uiColors: UiColors, modifier: Modifier) {
    LocalScreenFeatures.current.pageDcconImage?.let { return it(path, "디시콘", modifier.clip(RoundedCornerShape(10.dp))) }
    val picture by produceState<AnimatedPicture?>(null, path) { value = dm.dcconImage(path) }
    val shown = picture
    // 콘은 투명 바탕에 검은 글씨가 많아 어두운 화면에서도 보이게 흰 바탕을 깐다.
    if (shown != null) AnimatedPictureImage(shown, "디시콘", modifier.clip(RoundedCornerShape(10.dp)).background(Color.White))
    else Box(modifier.background(uiColors.surfaceVariant, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.EmojiEmotions, "디시콘", tint = uiColors.textSecondary) }
}

@Composable
private fun NewChatDialog(myId: String?, uiColors: UiColors, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    var input by rememberSaveable { mutableStateOf("") }
    val id = dmPeerId(input)
    val error = when {
        input.trim().length < 2 && input.all { it.code < 128 } -> null
        id == null -> "영문·숫자로 된 식별코드를 넣어 주세요"
        id == myId -> "나에게는 보낼 수 없어요"
        else -> null
    }
    val focus = remember { FocusRequester() }
    // 창이 뜨기 전에 부르면 안드로이드에서 무시된다.
    LaunchedEffect(Unit) { delay(150); runCatching { focus.requestFocus() } }
    AlertDialog(onDismiss, title = { Text("새 디엠") }, text = {
        OutlinedTextField(input, { input = it }, Modifier.fillMaxWidth().focusRequester(focus), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (id != null && error == null) onOpen(id) }), label = { Text("식별코드 또는 갤로그 주소") }, singleLine = true, isError = error != null,
            supportingText = error?.let { { Text(it.keepWords()) } })
    }, confirmButton = { TextButton({ onOpen(id!!) }, enabled = id != null && error == null) { Text("대화 열기") } },
        dismissButton = { TextButton(onDismiss) { Text("취소", color = uiColors.textSecondary) } })
}

@Composable
private fun ChatInfoDialog(dm: DmPort, chat: DmChat, uiColors: UiColors, onDismiss: () -> Unit) {
    var confirmClear by remember { mutableStateOf(false) }
    if (confirmClear) return ClearChatDialog(dm, chat, uiColors) { confirmClear = false; onDismiss() }
    AlertDialog(onDismiss, title = { Column { Text(chat.title, maxLines = 1, overflow = TextOverflow.Ellipsis); Text(chat.peer, style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary) } },
        text = {
            Column(Modifier.verticalScrollable()) {
                if (chat.safetyNumber != null) {
                    Text("둘의 화면에 같은 숫자가 보이면 안전해요. 카톡이나 전화로 맞춰 보세요.".keepWords(), style = MaterialTheme.typography.bodyMedium)
                    Text(chat.safetyNumber.split(' ').chunked(3).joinToString("\n") { it.joinToString("  ") },
                        Modifier.fillMaxWidth().padding(vertical = 12.dp).background(uiColors.surfaceVariant, RoundedCornerShape(12.dp)).padding(14.dp),
                        style = MaterialTheme.typography.titleLarge.tabularNums, textAlign = TextAlign.Center)
                    Row(Modifier.fillMaxWidth().toggleable(chat.verified, role = Role.Switch) { dm.setVerified(chat.peer, it) }.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("숫자가 같아요", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        Switch(chat.verified, null, colors = dccleanerSwitchColors(uiColors))
                    }
                } else Text("상대 앱과 연결되면 확인 숫자가 나와요.".keepWords(), color = uiColors.textSecondary)
                DialogRow("대화 지우기", MaterialTheme.colorScheme.onSurface) { confirmClear = true }
                DialogRow(if (chat.blocked) "차단 풀기" else "차단", uiColors.danger) { dm.setBlocked(chat.peer, !chat.blocked); onDismiss() }
            }
        }, confirmButton = { TextButton(onDismiss) { Text("닫기", color = uiColors.primary) } })
}

@Composable
private fun ClearChatDialog(dm: DmPort, chat: DmChat, uiColors: UiColors, onDismiss: () -> Unit) =
    DmConfirm("이 대화를 지울까요?", "이 기기에서만 지워져요. 되돌릴 수 없어요.", "지우기", uiColors, onDismiss) {
        if (DmNav.composing?.peer == chat.peer) DmNav.leaveCompose()
        DmNav.drafts.remove(chat.peer); DmNav.replies.remove(chat.peer); dm.clearChat(chat.peer); if (DmNav.openPeer == chat.peer) DmNav.openPeer = null
    }

@Composable
private fun TimerDialog(dm: DmPort, chat: DmChat, uiColors: UiColors, onDismiss: () -> Unit) = AlertDialog(onDismiss, modifier = Modifier.widthIn(max = 400.dp), title = { Text("자동 삭제") }, text = {
    Column(Modifier.verticalScrollable()) {
        Text("지금부터 주고받는 글을 양쪽에서 지워요. 받은 글은 읽은 뒤부터 시간을 재요.".keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
        Spacer(Modifier.height(8.dp))
        DM_TIMERS.forEach { seconds ->
            Row(Modifier.fillMaxWidth().selectable(chat.timer == seconds, role = Role.RadioButton) { dm.setTimer(chat.peer, seconds); onDismiss() }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(chat.timer == seconds, null, colors = RadioButtonDefaults.colors(selectedColor = uiColors.primary))
                Spacer(Modifier.width(12.dp))
                Text(if (seconds == 0L) timerName(0) else "${timerName(seconds)} 뒤", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}, confirmButton = { TextButton(onDismiss) { Text("닫기", color = uiColors.primary) } })

/** 대화 머리 자리에 뜨는 찾기 칸. */
@Composable
private fun SearchField(search: String, uiColors: UiColors) {
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton({ DmNav.search = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "찾기 닫기") }
        TextField(search, { DmNav.search = it }, Modifier.weight(1f).focusRequester(field), placeholder = { Text("대화에서 찾기") }, singleLine = true,
            trailingIcon = if (search.isEmpty()) null else ({ IconButton({ DmNav.search = "" }) { Icon(Icons.Filled.Close, "지우기", tint = uiColors.textSecondary) } }),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { DmNav.searchOlder() }),
            colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
    }
}

/** 찾은 글 사이를 오가는 줄. 가장 최근 것부터 보이고 위 화살표가 더 옛 글이다. */
@Composable
private fun SearchBar(newest: List<DmMessage>, search: String, uiColors: UiColors, onShow: (String?) -> Unit) {
    val find = search.trim()
    val hits = remember(newest, find) { dmSearch(newest, find) }
    val at = hits.indexOf(DmNav.hit)
    fun show(index: Int) { hits.getOrNull(index)?.let { DmNav.hit = it; onShow(it) } }
    LaunchedEffect(find) { delay(200); DmNav.hit = null; if (hits.isEmpty()) onShow(null) else show(0) }
    // 보던 글이 지워졌거나 찾는 글이 새로 왔다.
    LaunchedEffect(hits) { if (DmNav.hit != null && DmNav.hit !in hits) show(0) }
    val older by rememberUpdatedState { show(if (at + 1 < hits.size) at + 1 else 0) }
    DisposableEffect(Unit) { DmNav.searchOlder = { older() }; onDispose { DmNav.searchOlder = {}; DmNav.hit = null } }
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (find.isEmpty()) "" else if (hits.isEmpty()) "찾는 글이 없어요" else "${hits.size}개 중 ${at.coerceAtLeast(0) + 1}번째", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
        IconButton({ show(at + 1) }, enabled = at + 1 < hits.size) { Icon(Icons.Filled.KeyboardArrowUp, "더 옛 글") }
        IconButton({ show(at - 1) }, enabled = at > 0) { Icon(Icons.Filled.KeyboardArrowDown, "더 최근 글") }
    }
}

/** [find]가 든 글의 번호를 최근 것부터. */
internal fun dmSearch(newest: List<DmMessage>, find: String): List<String> =
    if (find.isBlank()) emptyList() else newest.filter { it.isText && it.text.contains(find, ignoreCase = true) }.map { it.id }

@Composable
private fun DialogRow(text: String, color: Color, onClick: () -> Unit) =
    Box(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = color)
    }

@Composable
private fun DmConfirm(title: String, text: String, confirm: String, uiColors: UiColors, onDismiss: () -> Unit, color: Color = uiColors.danger, onConfirm: () -> Unit) =
    AlertDialog(onDismiss, title = { Text(title.keepWords()) }, text = { Text(text.keepWords()) },
        confirmButton = { TextButton(ignoringEarlyPress { onDismiss(); onConfirm() }) { Text(confirm, color = color) } },
        dismissButton = { TextButton(onDismiss) { Text("취소", color = uiColors.textSecondary) } })

@Composable
private fun Modifier.verticalScrollable() = this.then(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()))

/** 화면에 보일 글: 한글 낱말이 줄 끝에서 쪼개지지 않게 붙이고, 주소는 누를 수 있게 한다. 찾는 말은 칠한다. 복사는 원문으로 한다. */
internal fun dmText(text: String, ink: Color, find: String = "", current: Boolean = false): AnnotatedString = buildAnnotatedString {
    fun plain(part: String) = part.forEachIndexed { i, c -> append(c); if ((c in '가'..'힣' || c in '0'..'9') && part.getOrNull(i + 1) in '가'..'힣') append('\u2060') }
    var at = 0
    for (match in DM_LINK.findAll(text)) {
        plain(text.substring(at, match.range.first))
        withLink(LinkAnnotation.Url(match.value, TextLinkStyles(SpanStyle(color = ink, textDecoration = TextDecoration.Underline)))) { append(match.value) }
        at = match.range.last + 1
    }
    plain(text.substring(at))
    if (find.isNotEmpty()) {
        // 붙임 글자를 빼고 찾은 뒤 원래 자리로 옮긴다.
        val whole = toAnnotatedString().text
        val places = whole.indices.filter { whole[it] != '\u2060' }
        val bare = whole.filter { it != '\u2060' }
        var from = bare.indexOf(find, ignoreCase = true)
        while (from >= 0) {
            val start = places[from]; val end = places[from + find.length - 1] + 1
            addStyle(SpanStyle(color = Color.Black), start, end)
            addStringAnnotation(FOUND, if (current) "now" else "", start, end)
            from = bare.indexOf(find, from + find.length, ignoreCase = true)
        }
    }
}

private operator fun ClosedRange<Char>.contains(c: Char?) = c != null && c >= start && c <= endInclusive

// 디시가 보이는 시각(한국 시간)으로 적는다.
private fun seoul(at: Long) = at + 9 * 3_600_000L
private fun dayOf(at: Long): Long = seoul(at).floorDiv(86_400_000L)
private fun date(at: Long) = LocalDate.fromEpochDays(dayOf(at).toInt())
internal fun clock(at: Long): String = (seoul(at).mod(86_400_000L) / 60_000).let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }
internal fun dayText(at: Long): String = date(at).let { "${it.year}년 ${it.month.number}월 ${it.day}일" }
/** 대화 속 날짜 줄. */
internal fun dayLine(at: Long, now: Long): String = when (dayOf(now) - dayOf(at)) { 0L -> "오늘"; 1L -> "어제"; else -> dayText(at) }
internal fun listTime(at: Long, now: Long): String = when (dayOf(now) - dayOf(at)) {
    0L -> clock(at)
    1L -> "어제"
    else -> date(at).let { if (it.year == date(now).year) "${it.month.number}월 ${it.day}일" else "${it.year}. ${it.month.number}. ${it.day}." }
}

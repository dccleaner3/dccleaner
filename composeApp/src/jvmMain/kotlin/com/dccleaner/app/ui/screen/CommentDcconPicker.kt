package com.dccleaner.app.ui.screen

import com.dccleaner.app.ui.shared.AnimatedPicture
import com.dccleaner.app.ui.shared.AnimatedPictureImage
import com.dccleaner.app.ui.shared.StillPicture
import com.dccleaner.app.ui.shared.decodeAnimatedPicture
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.network.DcconPackage
import com.dccleaner.app.network.MonitoredPostComment
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.ui.theme.BusyIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** 디시콘을 고를 때 불러오는 최근 내 글 수(사용자 2026-11-12). */
internal const val DCCON_PICKER_POSTS = 10

/** 최근 내 글에 달린 디시콘 하나(내가 단 것도 넣는다: 차단할 콘을 직접 달아 띄울 수 있게). [count]는 받은 횟수. */
data class ReceivedDccon(val path: String, val alt: String, val count: Int)

/** 댓글들의 디시콘을 콘마다 하나로 모아 많이 받은 순으로(같으면 먼저 본 순). */
internal fun receivedDccons(comments: List<MonitoredPostComment>): List<ReceivedDccon> =
    comments.flatMap { it.dccons }.groupBy { it.path }
        .map { (path, refs) -> ReceivedDccon(path, refs.firstOrNull { it.alt.isNotBlank() }?.alt.orEmpty(), refs.size) }
        .sortedByDescending { it.count }

/** 디시콘 고르기에 쓰는 로그인한 [Cleaner]. 앱이 시작할 때 정한다. */
object CommentDccons {
    @Volatile var cleaner: Cleaner? = null
}

/** 디시콘 고르기에 필요한 디시 요청. 그림은 한 번 받으면 기억하고 세 장까지만 같이 받는다. */
class DcconSource internal constructor(
    private val decode: (ByteArray) -> ImageBitmap?,
    private val fetchImage: suspend (String) -> ByteArray? = { CommentDccons.cleaner?.dcconImage(it) }
) {
    private val images = HashMap<String, AnimatedPicture?>()
    private val lock = Mutex()
    private val downloads = Semaphore(3)

    /** 최근 내 글 [posts]개의 댓글에서 디시콘을 모은다. 간격은 댓글 목록 요청이 앱 전체에서 같이 지키고(CommentListPace), 삭제·방명록이 도는 동안은 기다린다. 못 받으면 null. */
    suspend fun recent(posts: Int, onProgress: (done: Int, total: Int) -> Unit): List<ReceivedDccon>? {
        val cleaner = CommentDccons.cleaner ?: return null
        GallogWork.awaitIdle()
        var failed = false
        val mine = buildList {
            var page = 1
            while (size < posts && page <= 3) {
                val list = cleaner.getRecentWrittenPosts(page)
                if (list == null) {
                    // 첫 쪽부터 못 받으면 실패, 뒤 쪽만 못 받으면 받은 만큼만 쓴다.
                    failed = page == 1
                    break
                }
                if (list.isEmpty()) break
                addAll(list)
                page++
                if (size < posts) delay(Cleaner.PAGE_REQUEST_DELAY)
            }
        }.take(posts)
        if (failed) return null
        onProgress(0, mine.size)
        var read = 0
        val comments = mine.flatMapIndexed { i, post ->
            GallogWork.awaitIdle()
            cleaner.getMonitoredPostComments(post)?.also { read++ }.orEmpty().also { onProgress(i + 1, mine.size) }
        }
        // 글은 있는데 댓글을 하나도 못 받았으면 "콘 없음"이 아니라 실패다.
        return if (mine.isNotEmpty() && read == 0) null else receivedDccons(comments)
    }

    suspend fun pack(path: String): DcconPackage? = CommentDccons.cleaner?.dcconPackage(path)

    /** 콘 그림(움직이는 콘은 장면들). 못 풀면 한 장으로 다시 푼다. */
    suspend fun image(path: String): AnimatedPicture? {
        lock.withLock { if (path in images) return images[path] }
        val bitmap = downloads.withPermit {
            fetchImage(path)?.let { bytes ->
                withContext(Dispatchers.Default) {
                    decodeAnimatedPicture(bytes) ?: runCatching { decode(bytes) }.getOrNull()?.let(::StillPicture)
                }
            }
        }
        lock.withLock { images[path] = bitmap }
        return bitmap
    }
}

/** 콘 그림(움직이는 콘은 움직인다). 못 받았거나 받는 중이면 콘 이름 글자로 대신한다. */
@Composable
internal fun DcconThumb(source: DcconSource, path: String, alt: String, uiColors: UiColors, modifier: Modifier = Modifier) {
    val image by produceState<AnimatedPicture?>(null, path) { value = source.image(path) }
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(uiColors.surfaceVariant), contentAlignment = Alignment.Center) {
        val bitmap = image
        if (bitmap != null) AnimatedPictureImage(bitmap, alt.ifBlank { "디시콘" }, Modifier.fillMaxSize().padding(4.dp))
        else Text(alt.ifBlank { "콘" }, style = MaterialTheme.typography.labelSmall, color = uiColors.textSecondary,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(4.dp))
    }
}

internal sealed interface PickerLoad {
    data class Loading(val done: Int, val total: Int) : PickerLoad
    data object Failed : PickerLoad
    data class Done(val dccons: List<ReceivedDccon>) : PickerLoad
}

/** 최근 내 글에 달린 디시콘을 모아 보여 주고, 눌러서 콘 하나나 팩 전체를 차단한다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DcconPickerSheet(source: DcconSource, state: CommentMonitorState, uiColors: UiColors, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden })
    var reload by remember { mutableIntStateOf(0) }
    var load by remember { mutableStateOf<PickerLoad>(PickerLoad.Loading(0, 0)) }
    LaunchedEffect(reload) {
        load = PickerLoad.Loading(0, 0)
        load = source.recent(DCCON_PICKER_POSTS) { done, total -> load = PickerLoad.Loading(done, total) }
            ?.let { PickerLoad.Done(it) } ?: PickerLoad.Failed
    }
    var selected by remember { mutableStateOf<ReceivedDccon?>(null) }
    val blocked = remember(state.dccons, state.packs) { state.dccons.map { it.path }.toSet() + state.packs.flatMap { it.paths } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, sheetGesturesEnabled = false,
        dragHandle = SheetTopSpacer, containerColor = uiColors.card) {
        DcconPickerContent(load, blocked, source, uiColors, { reload++ }, onDismiss, { selected = it }, Modifier.sheetHeight())
    }
    selected?.let { dccon -> DcconBlockDialog(source, dccon, state, uiColors) { selected = null } }
}

/** 디시콘 고르기 시트 안쪽(화면 점검 캡처에도 쓴다). */
@Composable
internal fun DcconPickerContent(load: PickerLoad, blocked: Set<String>, source: DcconSource, uiColors: UiColors, onReload: () -> Unit,
                                onDismiss: () -> Unit, onPick: (ReceivedDccon) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("디시콘 고르기", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                // 다른 시트 머리(SheetHeader)처럼 부제는 작은 글씨.
                Text("최근 내 글 ${DCCON_PICKER_POSTS}개에 달린 디시콘이에요", style = MaterialTheme.typography.bodySmall,
                    color = uiColors.textSecondary)
            }
            IconButton(onClick = onReload, enabled = load !is PickerLoad.Loading) {
                Icon(Icons.Default.Refresh, contentDescription = "다시 불러오기")
            }
            IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, contentDescription = "닫기") }
        }
        Spacer(Modifier.height(16.dp))
        when (val current = load) {
            is PickerLoad.Loading -> Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                // 몇 개 볼지 알기 전엔 도는 원, 알고 나면 막대만.
                if (current.total == 0) BusyIndicator(color = uiColors.primary)
                Text(if (current.total == 0) "최근 내 글을 찾는 중" else "댓글 확인 중 ${current.done} / ${current.total}",
                    style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary,
                    modifier = Modifier.padding(top = if (current.total == 0) 12.dp else 0.dp))
                if (current.total > 0) LinearProgressIndicator(progress = { current.done.toFloat() / current.total }, color = uiColors.primary,
                    trackColor = uiColors.outline, modifier = Modifier.padding(top = 8.dp).fillMaxWidth(0.6f))
            }
            PickerLoad.Failed -> Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                PickerMessage("내 글을 불러오지 못했어요", "로그인이 풀렸거나 연결이 불안정할 수 있어요", uiColors, onReload)
            }
            is PickerLoad.Done -> if (current.dccons.isEmpty()) {
                Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    PickerMessage("최근 내 글에 달린 디시콘이 없어요", "차단할 콘을 내 글에 댓글로 단 뒤 다시 불러와 주세요", uiColors, onReload)
                }
            } else LazyVerticalGrid(GridCells.Adaptive(76.dp), Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(current.dccons, key = { it.path }) { dccon ->
                    val isBlocked = dccon.path in blocked
                    Column(horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable(enabled = !isBlocked) { onPick(dccon) }
                            .semantics { contentDescription = "${dccon.alt.ifBlank { "디시콘" }} ${dccon.count}번 쓰임" + if (isBlocked) " 차단됨" else "" }) {
                        Box {
                            DcconThumb(source, dccon.path, dccon.alt, uiColors, Modifier.fillMaxWidth().aspectRatio(1f))
                            if (isBlocked) Box(Modifier.matchParentSize().clip(RoundedCornerShape(10.dp))
                                .background(uiColors.card.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
                                Text("차단됨", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Text("${dccon.count}번 쓰임", style = MaterialTheme.typography.labelSmall, color = uiColors.textSecondary,
                            modifier = Modifier.padding(top = 2.dp))
                    }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("없는 콘은 내 글에 댓글로 단 뒤 다시 불러와 주세요", style = MaterialTheme.typography.bodySmall,
                        color = uiColors.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 12.dp))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

/** 빈 목록·실패 안내: 무엇이 없는지, 다음에 할 일, 다시 불러오기. */
@Composable
private fun PickerMessage(title: String, hint: String, uiColors: UiColors, onReload: () -> Unit) {
    Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    Text(hint, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary, textAlign = TextAlign.Center,
        modifier = Modifier.padding(top = 4.dp))
    OutlinedButton(onClick = onReload, modifier = Modifier.padding(top = 16.dp).heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)) {
        Text("다시 불러오기")
    }
}

/** 콘을 눌렀을 때: 이 콘만, 또는 이 콘이 든 팩 전체(팩 이름·콘 수를 받아 한 번 더 확인)를 차단한다. */
@Composable
private fun DcconBlockDialog(source: DcconSource, dccon: ReceivedDccon, state: CommentMonitorState, uiColors: UiColors, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var pack by remember { mutableStateOf<DcconPackage?>(null) }
    var loadingPack by remember { mutableStateOf(false) }
    var packFailed by remember { mutableStateOf(false) }
    DcconBlockAlert(source, dccon, pack, loadingPack, packFailed, uiColors,
        onBlockOne = { state.blockDccon(BlockedDccon(dccon.path, dccon.alt)); onDismiss() },
        onAskPack = {
            if (!loadingPack) {
                loadingPack = true
                packFailed = false
                scope.launch {
                    pack = source.pack(dccon.path)
                    packFailed = pack == null
                    loadingPack = false
                }
            }
        },
        onBlockPack = { found ->
            state.blockPack(BlockedPack(found.idx, found.title, System.currentTimeMillis(), found.paths))
            onDismiss()
        },
        onDismiss = onDismiss)
}

/** 콘 확인 창 모양(화면 점검 캡처에도 쓴다). 첫 단계는 제목 없이 콘과 버튼 둘, 팩을 받으면 팩 이름으로 묻는다. */
@Composable
internal fun DcconBlockAlert(source: DcconSource, dccon: ReceivedDccon, pack: DcconPackage?, loadingPack: Boolean, packFailed: Boolean,
                             uiColors: UiColors, onBlockOne: () -> Unit, onAskPack: () -> Unit, onBlockPack: (DcconPackage) -> Unit,
                             onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = pack?.let { { Text("이 팩을 차단할까요?") } },
        text = { DcconBlockChoice(source, dccon, pack, loadingPack, packFailed, uiColors, onBlockOne, onAskPack) },
        confirmButton = {
            if (pack != null) Button(onClick = { onBlockPack(pack) }, shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = uiColors.primary)) { Text("팩 차단") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소", color = uiColors.primary) } }
    )
}

/** 콘 확인 창 본문: 콘 그림, "이 디시콘만 차단"·"팩 전체 차단", 팩을 받았으면 팩 이름과 콘 수로 한 번 더 묻는다(화면 점검 캡처에도 쓴다). */
@Composable
internal fun DcconBlockChoice(source: DcconSource, dccon: ReceivedDccon, pack: DcconPackage?, loadingPack: Boolean, packFailed: Boolean,
                              uiColors: UiColors, onBlockOne: () -> Unit, onAskPack: () -> Unit) {
    // 가로 폰·큰 글자에서 버튼이 창 밖으로 밀리지 않게 스크롤한다.
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        DcconThumb(source, dccon.path, dccon.alt, uiColors, Modifier.size(96.dp))
        Spacer(Modifier.height(12.dp))
        val found = pack
        if (found == null) {
            Text(dccon.alt.ifBlank { "디시콘" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Button(onClick = onBlockOne,
                modifier = Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = uiColors.primary)) { Text("이 디시콘만 차단") }
            // 받는 동안에도 버튼 모양은 그대로 두고(다크에서 흐린 테두리가 사라져 보임) 두 번 눌림만 막는다.
            OutlinedButton(onClick = onAskPack, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp)) {
                if (loadingPack) {
                    BusyIndicator(color = uiColors.primary, modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("팩 정보 불러오는 중")
                } else Text("이 콘이 든 팩 전체 차단")
            }
            if (packFailed) Text("팩 정보를 못 불러왔어요. 다시 눌러 주세요", style = MaterialTheme.typography.bodySmall,
                color = uiColors.danger, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        } else {
            Text("‘${found.title}’ · 디시콘 ${found.paths.size}개", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            Text("이 팩의 콘이 든 댓글을 모두 지워요", style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary,
                textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

package com.dccleaner.app.ui.dm

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dccleaner.app.dm.*
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.platform.FullScreenDialogWindow
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.dm.DmCenter
import com.dccleaner.app.ui.ranking.RankingPlatform
import com.dccleaner.app.ui.theme.ignoringEarlyPress
import com.dccleaner.app.ui.ranking.rememberRankingScreenPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 최근에 푼 사진. 넘겼다 돌아올 때 빈 칸부터 보이지 않게 한다. 한 장이 8~17MB라 몇 장만 둔다. */
private val recentPhotos = LinkedHashMap<DmPhoto, ImageBitmap>()
private fun remembered(photo: DmPhoto, image: ImageBitmap) { recentPhotos.remove(photo); recentPhotos[photo] = image; while (recentPhotos.size > 6) recentPhotos.remove(recentPhotos.keys.first()) }
internal fun keepPhotos(photos: Set<DmPhoto>) { recentPhotos.keys.retainAll(photos) }
/** 풀어 보니 적힌 크기와 다르면 보이지 않는다. */
private suspend fun decode(images: RankingPlatform, jpeg: ByteArray): ImageBitmap? = withContext(Dispatchers.Default) { runCatching { images.decodeImage(jpeg) }.getOrNull()?.takeIf { jpegSize(jpeg) == it.width to it.height } }

/** 대화에서 차지할 자리. 사진을 받기 전에도 같은 크기라 목록이 밀리지 않는다. */
private fun photoSize(photo: DmPhoto): DpSize {
    val ratio = (photo.width.toFloat() / photo.height).coerceIn(0.5f, 2f)
    val width: Dp = minOf(240f, 300f * ratio).dp
    return DpSize(width, width / ratio)
}

/**
 * 대화 속 사진. 받은 것은 누르기 전에는 받지도 보이지도 않는다. 내 것과 한 번 연 것, 바로 보기로 한 사람의 것은 바로 보인다.
 * 처음 하나를 누르면 그 사람의 것은 바로 보기가 된다.
 * [onOpen]이 null이면(메뉴에 띄운 것) 눌러지지 않는다.
 */
@Composable
internal fun PhotoBox(message: DmMessage, photo: DmPhoto, chat: DmChat, dm: DmPort, uiColors: UiColors, onOpen: (() -> Unit)?, onHeart: (() -> Unit)?, meta: @Composable () -> Unit) {
    val images = rememberRankingScreenPlatform()
    // 받아들이지 않았거나 차단한 사람의 사진은 열 수 없다.
    val allowed = message.mine || chat.accepted && !chat.blocked
    var asked by remember(message.id, chat.showsPhotos) { mutableIntStateOf(if (message.mine || chat.showsPhotos == true) 1 else 0) }
    // null이면 아직 모른다(받는 중이거나 기기에 있는지 보는 중).
    var result by remember(message.id, allowed) { mutableStateOf(if (allowed) recentPhotos[photo]?.let { Result.success<ImageBitmap?>(it) } else Result.success(null)) }
    LaunchedEffect(message.id, allowed, asked) {
        if (!allowed || result?.getOrNull() != null) return@LaunchedEffect
        result = null
        val image = dm.photo(photo, download = asked > 0)?.let { decode(images, it) }
        if (image != null) remembered(photo, image)
        result = Result.success(image)
    }
    val image = result?.getOrNull()
    val label = when { image != null || result == null && asked == 0 -> null; !allowed -> if (chat.blocked) "차단한 사람의 사진" else "대화하기를 누르면\n볼 수 있어요"; result == null -> if (message.mine) "" else "받는 중"; asked == 0 -> "눌러서 사진 보기"; else -> "못 받았어요" }
    val touch = remember { MutableInteractionSource() }
    Box(Modifier.size(photoSize(photo)).background(bubbleColor(false, uiColors))
        .then(if (onOpen == null || !allowed) Modifier else Modifier.combinedClickable(touch, null, role = Role.Button, onClickLabel = if (image != null) "크게 보기" else "사진 보기", onDoubleClick = onHeart) { if (image != null || message.state == DmSendState.FAILED) onOpen() else if (result != null) { asked++; if (!message.mine) dm.openedPhoto(chat.peer) } })
        .semantics(mergeDescendants = true) { contentDescription = if (message.mine) "보낸 사진" else "받은 사진" }, contentAlignment = Alignment.Center) {
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (label != null) {
            val lost = allowed && asked > 0 && result != null
            val first = allowed && asked == 0 && result != null && chat.firstPhotoShowsRest
            // 큰 글씨면 그림과 글이 시각과 겹친다. 그림을 빼고 시각 위로 올리고, 글씨는 칸에 들어갈 만큼만 키운다.
            val density = LocalDensity.current
            val tight = !(allowed && result == null) && density.fontScale > 1.2f && photoSize(photo).height < (130 * density.fontScale).dp
            CompositionLocalProvider(LocalDensity provides if (tight) Density(density.density, minOf(density.fontScale, 1.5f)) else density) {
                Column(if (tight) Modifier.padding(horizontal = 12.dp).padding(bottom = (18 * density.fontScale + 10).dp) else Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (allowed && result == null) CircularProgressIndicator(Modifier.size(28.dp), color = uiColors.textSecondary, strokeWidth = 2.5.dp)
                    else if (!tight) Icon(if (!allowed && chat.blocked) Icons.Outlined.Block else if (lost) Icons.Filled.Refresh else Icons.Outlined.Image, null, Modifier.size(28.dp), tint = uiColors.textSecondary)
                    if (!tight) Spacer(Modifier.height(6.dp))
                    Text(label.keepWords(), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = if (allowed) MaterialTheme.colorScheme.onSurface else uiColors.textSecondary)
                    if (first) Text("다른 사진도 바로 보여요".keepWords(), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = uiColors.textSecondary)
                    if (lost) Text("다시 받기", style = MaterialTheme.typography.bodyMedium, color = uiColors.primary, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        // 밝은 사진 위에서도 읽히게 어둡게 깐다.
        Box(Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(10.dp)).padding(horizontal = 7.dp, vertical = 2.dp)) { meta() }
    }
}

/** 고른 사진을 보내기 전에 보이고, 올리는 동안 기다린다. */
@Composable
internal fun SendPhotoDialog(dm: DmPort, sending: DmNav.Photo, uiColors: UiColors) {
    val images = rememberRankingScreenPlatform()
    val image by produceState<ImageBitmap?>(null, sending) { value = sending.jpeg?.let { decode(images, it) } }
    val busy = sending.busy
    val again = sending.error.let { it == null || it == DmCenter.PHOTO_FAILED }
    fun close() { sending.job?.cancel(); if (DmNav.photo === sending) DmNav.photo = null }
    if (sending.jpeg == null) return AlertDialog(::close, title = { Text("이 사진은 열 수 없어요".keepWords()) }, text = { Text("JPG나 PNG 사진으로 다시 골라 주세요.".keepWords()) },
        confirmButton = { TextButton(::close) { Text("확인", color = uiColors.primary) } })
    // 올리는 동안 바깥을 잘못 눌러 그만두지 않게 한다.
    AlertDialog({ if (!busy) close() }, title = { Text((if (busy) "사진을 보내고 있어요" else if (sending.error != null) "사진을 보내지 못했어요" else "이 사진을 보낼까요?").keepWords()) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Box(Modifier.fillMaxWidth().height(260.dp), contentAlignment = Alignment.Center) {
                image?.let { Box(Modifier.clip(RoundedCornerShape(14.dp))) {
                    Image(it, "보낼 사진", Modifier.aspectRatio(it.width.toFloat() / it.height), contentScale = ContentScale.Fit)
                    if (busy) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.5f)))
                } }
                if (busy) CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp)
            }
            Spacer(Modifier.height(12.dp))
            Text((sending.error ?: "메시지를 지워도 파일은 디시 서버에 남아요.").keepWords(), style = MaterialTheme.typography.bodyMedium, color = if (sending.error != null) uiColors.danger else uiColors.textSecondary, minLines = 2)
        }
    }, confirmButton = {
        // 다시 해도 똑같이 막히는 까닭이면 다시 보내기를 두지 않는다.
        if (!busy && again) key(sending.error) { TextButton(ignoringEarlyPress {
            if (!sending.busy) { sending.error = null; sending.busy = true; sending.job = dm.sendPhoto(sending.peer, sending.jpeg, sending.replyTo) { failed ->
                sending.busy = false; sending.error = failed
                if (failed == null) DmNav.photoSent(sending)
            } }
        }) { Text(if (sending.error == null) "보내기" else "다시 보내기", color = uiColors.primary) } }
        // 버튼이 바뀐 자리를 바로 누르면 두 번 누른 것이다.
    }, dismissButton = { key(busy, sending.error) { TextButton(ignoringEarlyPress(::close)) { Text(if (busy || again) "취소" else "확인", color = if (busy || again) uiColors.textSecondary else uiColors.primary) } } })
}

/** 사진을 화면 가득. 두 손가락으로 벌리거나 두 번 누르면 커진다. */
@Composable
internal fun PhotoViewer(message: DmMessage, photo: DmPhoto, dm: DmPort, onBlock: (() -> Unit)?, onClose: () -> Unit) =
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        FullScreenDialogWindow()
        PhotoViewerContent(message, photo, dm, onBlock, onClose)
    }

@Composable
internal fun PhotoViewerContent(message: DmMessage, photo: DmPhoto, dm: DmPort, onBlock: (() -> Unit)?, onClose: () -> Unit) {
    val images = rememberRankingScreenPlatform()
    val tools = rememberDmPhotoTools {}
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(saved) { if (saved != null) { delay(4_000); saved = null } }
    val image by produceState(recentPhotos[photo], photo) { if (value == null) value = dm.photo(photo, true)?.let { decode(images, it) } }
    Column(Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClose) { Icon(Icons.Filled.Close, "닫기", tint = Color.White) }
            Spacer(Modifier.weight(1f))
            if (onBlock != null) TextButton({ onClose(); onBlock() }) { Icon(Icons.Outlined.Block, null, Modifier.size(20.dp), tint = BLOCK_ON_BLACK); Spacer(Modifier.width(6.dp)); Text("차단", color = BLOCK_ON_BLACK) }
            Spacer(Modifier.width(16.dp))
            TextButton({
                if (!saving) { saving = true; scope.launch {
                    saved = try { dm.photo(photo, true)?.let { tools.save("디시클리너_${clockName(message.at)}_${photo.file.take(6)}.jpg", it) } ?: SAVE_FAILED } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { SAVE_FAILED }
                    saving = false
                } }
            }, enabled = image != null) { Icon(Icons.Outlined.Download, null, Modifier.size(20.dp), tint = Color.White); Spacer(Modifier.width(6.dp)); Text("저장", color = Color.White) }
        }
        var zoom by remember { mutableFloatStateOf(1f) }
        var shift by remember { mutableStateOf(Offset.Zero) }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds().padding(bottom = 16.dp), contentAlignment = Alignment.Center) {
            val area = with(LocalDensity.current) { Offset(maxWidth.toPx(), maxHeight.toPx()) }
            fun move(to: Offset, at: Float) { zoom = at.coerceIn(1f, 5f); val x = area.x * (zoom - 1) / 2; val y = area.y * (zoom - 1) / 2; shift = Offset(to.x.coerceIn(-x, x), to.y.coerceIn(-y, y)) }
            image?.let { Image(it, if (message.mine) "보낸 사진" else "받은 사진", Modifier.fillMaxSize()
                .pointerInput(area) { detectTransformGestures { _, pan, by, _ -> move(shift + pan, zoom * by) } }
                .pointerInput(area) { detectTapGestures(onDoubleTap = { at -> if (zoom > 1f) move(Offset.Zero, 1f) else move((area / 2f - at) * 1.5f, 2.5f) }) }
                .graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = shift.x; translationY = shift.y }, contentScale = ContentScale.Fit) }
            saved?.let { Text(it.keepWords(), Modifier.align(Alignment.BottomCenter).padding(20.dp).background(Color(0xFF2B2F38), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 10.dp), color = Color.White, textAlign = TextAlign.Center) }
        }
    }
}
private val BLOCK_ON_BLACK = Color(0xFFFF7A7A)
private const val SAVE_FAILED = "사진을 저장하지 못했어요"
private fun clockName(at: Long) = dayText(at).filter { it.isDigit() || it == ' ' }.split(' ').joinToString("") { it.padStart(2, '0') }

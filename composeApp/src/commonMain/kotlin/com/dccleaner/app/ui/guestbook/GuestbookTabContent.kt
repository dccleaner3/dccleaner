package com.dccleaner.app.ui.guestbook

import com.dccleaner.app.ui.theme.ignoringEarlyPress
import com.dccleaner.app.text.grouped
import com.dccleaner.app.network.LIST_LINK_KEEP_MS
import com.dccleaner.app.network.loadListLinks
import com.dccleaner.app.platform.currentTimeMillis

import com.dccleaner.app.ui.theme.DialogButtons
import com.dccleaner.app.ui.dialog.GuestbookConfirmDialog
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.shared.DescriptionWithHelp
import com.dccleaner.app.ui.shared.PinnedBottomBar
import com.dccleaner.app.ui.screen.SheetSwitchRow

import com.dccleaner.app.model.*

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dccleaner.app.ui.theme.dccleanerOutlinedTextFieldColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.dccleaner.app.ui.theme.AppCard
import com.dccleaner.app.ui.theme.BusyIndicator
import com.dccleaner.app.ui.theme.SoftButton
import com.dccleaner.app.ui.theme.tabularNums
import com.dccleaner.app.ui.card.UndoRow
import com.dccleaner.app.util.trySetText

/** 이보다 많으면 받는 사람 칸 대신 개수만 보여 준다. 수만 줄을 입력칸에 그리면 글자를 칠 때마다 멈춘다. */
internal const val LARGE_USER_LIST_LINES = 1_000

data class GuestbookCacheFilterResult(
    val userIdsToSend: List<String>,
    val skippedCount: Int
)

/** 이미 보낸 사람([sent]) 빼기. 받는 사람은 소문자로 받지만 예전 기록엔 대문자가 남았을 수 있어 양쪽 다 소문자로 비교한다. */
fun filterUnsentUsers(userIds: List<String>, sent: Set<String>): GuestbookCacheFilterResult {
    val sentLower = sent.mapTo(HashSet()) { it.lowercase() }
    val toSend = userIds.filterNot { it.lowercase() in sentLower }
    return GuestbookCacheFilterResult(userIdsToSend = toSend, skippedCount = userIds.size - toSend.size)
}

@Composable
fun GuestbookTabContent(
    uiColors: UiColors,
    coroutine: CoroutineScope,
    userListText: String,
    onUserListTextChange: (String) -> Unit,
    messageText: String,
    onMessageTextChange: (String) -> Unit,
    secret: Boolean,
    onSecretChange: (Boolean) -> Unit,
    showConfirmDialog: Boolean,
    onShowConfirmDialogChange: (Boolean) -> Unit,
    isSending: Boolean,
    onIsSendingChange: (Boolean) -> Unit,
    progressDone: Int,
    onProgressDoneChange: (Int) -> Unit,
    progressTotal: Int,
    onProgressTotalChange: (Int) -> Unit,
    onSuccessCountChange: (Int) -> Unit,
    onFailCountChange: (Int) -> Unit,
    cacheEnabled: Boolean,
    cachedUserCount: Int,
    onFilterCachedUsers: suspend (List<String>) -> GuestbookCacheFilterResult,
    onClearCachedUsers: suspend () -> Boolean,
    onResolveUserList: suspend (String) -> String,
    onStartGuestbookSend: (List<String>, String, Boolean) -> Unit,
    onOpenRanking: () -> Unit,
    /** 보내는 중에 보내기 버튼을 누르면 닫아 둔 진행 창을 다시 연다(더보기 줄과 같게). */
    onOpenProgress: () -> Unit,
    /** 방금 보낸 명단. 같은 명단을 다시 보내려 하면 확인 창이 알린다. */
    justSentIds: List<String>? = null,
) {
    var isLoadingRawList by remember { mutableStateOf(false) }
    var rawListError by remember { mutableStateOf<String?>(null) }
    // 여러 링크 중 몇 개를 읽었는지와, 중간에 실패했을 때 다시 읽지 않을 글(모두 읽으면 비운다).
    var linkDone by remember { mutableStateOf(0) }
    var linkTotal by remember { mutableStateOf(0) }
    val loadedLinks = remember { mutableMapOf<String, String>() }
    var loadedLinksSince by remember { mutableStateOf(0L) }
    // 막혀서 쉬는 중(최대 1분). 멈춘 것처럼 보이지 않게 알린다.
    var linkResting by remember { mutableStateOf(false) }
    val latestMessageText by rememberUpdatedState(messageText)
    // 확인을 마친 보낼 명단. 칸의 글이 바뀌면(직접 고치든, 진행 창의 "다시 보낼 N명 받는 사람에 넣기"·"보내지 않은 N명만 남기기"든) 버린다.
    var resolvedUserIds by remember(userListText) { mutableStateOf<List<String>?>(null) }
    var cachedSkippedCount by remember(userListText) { mutableStateOf(0) }
    // 링크로 불러온 명단에서 식별코드 꼴이 아니라 건너뛴 줄 수.
    var linkSkippedLines by remember(userListText) { mutableStateOf(0) }
    // 보낸 기록 확인·명단 불러오기는 이 화면 안에서만 돈다. 탭을 떠나면 확인 결과(resolvedUserIds)도 사라지므로 같이 멈춰야
    // 돌아왔을 때 거르지 않은 명단으로 확인 창이 뜨지 않는다.
    val checkScope = rememberCoroutineScope()
    var showClearCacheDialog by remember { mutableStateOf(false) }
    // 비우기 직전 명단. 몇 초 동안 되돌릴 수 있다. 칸에 무엇이든 새로 들어오면 버린다(나중에 다시 비웠을 때 옛 명단이 되살아나지 않게).
    var clearedList by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(userListText) { if (userListText.isNotEmpty()) clearedList = null }
    var isClearingCache by remember { mutableStateOf(false) }
    var isApplyingCache by remember { mutableStateOf(false) }

    // 갤로그 주소는 식별코드로 바꿔 받는다. 그 밖의 http 주소는 명단이 적힌 목록 링크다.
    val userIds = remember(userListText) { guestbookRecipientIds(userListText) }
    val isRawLinkInput = remember(userListText) { isListLinkInput(userListText) }
    val isLargeList = !isRawLinkInput && userIds.size > LARGE_USER_LIST_LINES
    val rawLinkCount = remember(userListText) { if (isRawLinkInput) recipientLines(userListText).size else 0 }
    val skippedLines = remember(userListText) { if (isRawLinkInput) 0 else recipientLines(userListText).size - userIds.size }
    val latestOnUserListTextChange by rememberUpdatedState(onUserListTextChange)
    // 붙여넣기로 큰 명단이 되면 칸이 개수 카드로 바뀌는데, 사라지는 칸이 붙여넣기 전 글자를 한 번 더 보낸다(포커스를 놓을 때).
    // 그 값이 명단을 덮어 칸이 비지 않게, 큰 명단인 동안 칸에서 오는 값은 버린다(카드의 비우기·되돌리기는 칸을 거치지 않는다).
    val latestIsLargeList by rememberUpdatedState(isLargeList)
    val latestOnMessageTextChange by rememberUpdatedState(onMessageTextChange)
    val handleUserListTextChange: (String) -> Unit = remember {
        { value ->
            rawListError = null
            resolvedUserIds = null
            cachedSkippedCount = 0
            latestOnUserListTextChange(value)
        }
    }
    val handleMessageTextChange: (String) -> Unit = remember {
        { value -> latestOnMessageTextChange(value) }
    }

    val distinctIds = remember(userIds) { userIds.distinct() }
    val distinctIdCount = distinctIds.size
    val clipboard = LocalClipboardManager.current
    // 명단을 복사했는지(false면 너무 길어 실패). 명단이 바뀌면 지운다.
    var listCopied by remember(userListText) { mutableStateOf<Boolean?>(null) }
    val isBusy = isSending || isLoadingRawList || isApplyingCache
    val hasRecipients = isRawLinkInput || userIds.isNotEmpty()
    val canSend = !isBusy && hasRecipients && messageText.isNotBlank()
    var showLinkHelp by remember { mutableStateOf(false) }
    val allCachedMessage = "모두 이미 보낸 사람이에요. 다시 보내려면 보낸 기록을 지워 주세요."
    val placeholderColor = uiColors.textSecondary

    // 인원 표시의 앞 "N명"은 제목 오른쪽에 크게, 나머지(중복·건너뜀)는 칸 아래 작은 줄로 나눈다.
    val countParts = if (isLoadingRawList || isRawLinkInput) emptyList()
        else recipientCountLabel(userIds.size, distinctIdCount, skippedLines)?.split(" · ").orEmpty()
    val countNotes = if (distinctIdCount > 0) countParts.drop(1) else countParts

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (userListText.isBlank() && messageText.isBlank()) {
            DescriptionWithHelp("여러 사람의 방명록에 같은 글을 한 번에 남겨요", "guestbook", uiColors)
        }

        AppCard(uiColors) {
            CardHeader("받는 사람") {
                // 보낸 기록까지 확인했으면 실제로 보낼 수를 보인다.
                val sending = resolvedUserIds?.size
                if (sending != null) Text("${grouped(sending.toLong())}명", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    color = if (sending == 0) uiColors.textSecondary else Color.Unspecified)
                else if (distinctIdCount > 0 && countParts.isNotEmpty()) Text(countParts.first(),
                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
            if (isLargeList) {
                // 자리가 되면 한 줄, 좁거나 글씨가 크면 버튼이 다음 줄로 내려간다.
                FlowRow(
                    Modifier
                        .fillMaxWidth()
                        .background(uiColors.surfaceVariant, MaterialTheme.shapes.medium)
                        .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically
                ) {
                    // 인원은 제목 옆에 이미 크게 있어 누가 들었는지만 보인다.
                    Text(
                        "${userIds.take(3).joinToString(", ")}\u00A0외",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    // 버튼 글자가 꺾이지 않는 폭을 최소로 알려, 모자라면 글자를 접지 말고 줄을 바꾸게 한다.
                    Row(Modifier.weight(1f).width(IntrinsicSize.Max), horizontalArrangement = Arrangement.End) {
                        // 큰 명단은 칸이 없어 골라 복사할 수 없다. 겹친 줄은 뺀다.
                        TextButton(onClick = { listCopied = clipboard.trySetText(distinctIds.joinToString("\n")) }) {
                            Text("전체 복사", color = uiColors.primary)
                        }
                        TextButton(
                            onClick = {
                                clearedList = userListText
                                handleUserListTextChange("")
                            },
                            // 보낸 기록을 확인하는 중에 비우면 끝난 뒤 예전 명단으로 확인 창이 뜬다.
                            enabled = !isBusy
                        ) {
                            Text("비우기", color = if (isBusy) uiColors.textSecondary else uiColors.danger)
                        }
                    }
                }
                listCopied?.let { ok ->
                    Text(
                        (if (ok) "${grouped(distinctIdCount.toLong())}명 복사했어요" else "명단이 너무 길어 복사하지 못했어요").keepWords(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ok) uiColors.textSecondary else uiColors.warningText,
                        modifier = Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
            } else OutlinedTextField(
                value = userListText,
                onValueChange = { if (!latestIsLargeList) handleUserListTextChange(it) },
                placeholder = { Text("식별코드를 한 줄에 하나씩 써 주세요\n예) abc1234\n갤로그 주소도 돼요".keepWords(), color = placeholderColor) },
                // 메시지 칸까지 한 화면에 들게 안내 글 높이에서 시작해 다섯 줄 반까지만 늘고, 그 뒤로는 칸 안에서 넘겨 본다(반쯤 걸친 줄이 더 있음을 알린다).
                modifier = Modifier.fillMaxWidth().heightIn(min = 104.dp, max = 32.dp + with(LocalDensity.current) { MaterialTheme.typography.bodyLarge.lineHeight.toDp() * if (fontScale > 1.15f) 4.5f else 5.5f }),
                maxLines = Int.MAX_VALUE,
                shape = MaterialTheme.shapes.medium,
                colors = dccleanerOutlinedTextFieldColors(uiColors),
                // 보낸 기록 확인 중에도 잠근다. 그사이 고치면 확정 명단 없이 거르지 않은 명단이 나갈 수 있다(재검증 2026-11-22).
                enabled = !isBusy
            )
            clearedList?.takeIf { userListText.isEmpty() }?.let { previous ->
                UndoRow("명단을 비웠어요", uiColors, key = previous, onTimeout = { clearedList = null }) {
                    handleUserListTextChange(previous)
                    clearedList = null
                }
            }
            if (countNotes.isNotEmpty()) {
                // 건너뛴 줄만 주황(댓글 자동 정리와 같게). "·"는 다음 말에 붙여 줄 끝에 남지 않게 한다.
                Text(
                    buildAnnotatedString {
                        countNotes.forEachIndexed { i, part ->
                            if (i > 0) append(" ·\u00A0")
                            if (part.endsWith("줄 건너뜀")) withStyle(SpanStyle(color = uiColors.warningText)) { append(part.keepWords()) }
                            else append(part.keepWords())
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = uiColors.textSecondary,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            // 모두 틀린 줄이면 보내기 버튼만 꺼져 까닭을 모른다. 무엇을 넣어야 하는지 알린다.
            if (!isLoadingRawList && !isRawLinkInput && distinctIdCount == 0 && skippedLines > 0) {
                Text(
                    "식별코드를 찾지 못했어요 · 영문·숫자로 된 식별코드나 갤로그 주소를 넣어 주세요".keepWords(),
                    style = MaterialTheme.typography.bodySmall,
                    color = uiColors.warningText,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            rawListError?.let {
                Text(
                    it.keepWords(),
                    style = MaterialTheme.typography.bodySmall,
                    color = uiColors.danger,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
            val resolved = resolvedUserIds
            val statusText = when {
                linkResting -> "사이트가 요청을 막아 잠시 쉬었다 다시 읽어요"
                isLoadingRawList -> "명단 불러오는 중"
                // 바로 위 빨간 안내가 같은 말을 한다.
                resolved?.isEmpty() == true && rawListError == allCachedMessage && linkSkippedLines == 0 -> null
                resolved != null -> buildString {
                    append("${grouped((resolved.size).toLong())}명에게 보내요")
                    if (cachedSkippedCount > 0) append(" · 이미 보낸 ${grouped((cachedSkippedCount).toLong())}명은 빼요")
                    if (linkSkippedLines > 0) append(" · ${grouped(linkSkippedLines.toLong())}줄 건너뜀")
                }
                isRawLinkInput -> "링크 ${rawLinkCount}개 · 보낼 때 명단을 불러와요"
                else -> null
            }
            if (statusText != null) Text(
                statusText.keepWords(),
                style = MaterialTheme.typography.bodySmall,
                color = uiColors.textSecondary,
                modifier = Modifier.padding(top = 8.dp)
            )
            // 좁은 폭에서 두 버튼이 한 줄에 안 들어가면 글자를 쪼개지 않고 다음 줄로 넘긴다. 누르는 높이(48dp)가 카드 아래 여백을 겸한다.
            FlowRow(Modifier.offset(y = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                // 아이폰판은 보낸 기록과 링크 명단 받기가 같은 Userscripts 권한을 쓴다: 권한이 없으면(cacheEnabled false) 링크 안내도 숨긴다. 앱은 늘 보인다.
                if (cacheEnabled) TextButton(
                    onClick = { showLinkHelp = !showLinkHelp },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                ) {
                    Text(if (showLinkHelp) "링크 안내 닫기" else "링크로 넣는 법",
                        style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, color = uiColors.primary)
                }
                // 갤창랭킹 결과 화면의 '방명록 받는 사람에 넣기'가 받는 사람을 채우고 여기로 돌아온다.
                // 명단 확인 중에 탭을 떠나면 확인 결과는 버려지고 확인 창만 남으니 그동안은 막는다.
                if (com.dccleaner.app.ui.screen.LocalScreenFeatures.current.galleryRanking) TextButton(
                    onClick = onOpenRanking,
                    enabled = !isBusy,
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp)
                ) {
                    Text("갤창랭킹으로 식별코드 뽑기", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium,
                        color = if (isBusy) uiColors.textSecondary else uiColors.primary)
                }
            }
            if (showLinkHelp && cacheEnabled) {
                Text(
                    "식별코드만 줄마다 적힌 웹페이지 주소를 넣으면 명단을 불러와요. 식별코드와 주소는 함께 쓸 수 없어요.".keepWords(),
                    style = MaterialTheme.typography.bodySmall,
                    color = uiColors.textSecondary,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        }

        AppCard(uiColors) {
            CardHeader("메시지") {
                Text("${messageText.length}자", style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
            }
            OutlinedTextField(
                value = messageText,
                onValueChange = handleMessageTextChange,
                placeholder = { Text("남길 말을 써 주세요", color = placeholderColor) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 200.dp),
                maxLines = Int.MAX_VALUE,
                shape = MaterialTheme.shapes.medium,
                colors = dccleanerOutlinedTextFieldColors(uiColors),
                enabled = !isSending
            )
            // 줄 안쪽 여백만큼 내려 위아래 간격을 맞춘다.
            Box(Modifier.offset(y = 8.dp)) {
                SheetSwitchRow(uiColors, secret, "비밀글로 보내기", null, onSecretChange, enabled = !isSending)
            }
        }

        if (cacheEnabled) AppCard(uiColors) {
            Text(
                (if (cachedUserCount > 0) "${grouped((cachedUserCount).toLong())}명에게 보낸\u00A0적\u00A0있어요" else "아직 보낸 기록이 없어요").keepWords(),
                style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold
            )
            // 단추를 설명과 같은 줄에 두어 제목이 폭을 다 쓴다.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text((if (cachedUserCount > 0) "다음에 보낼 때 자동으로 빼요" else "보낸 사람은 다음부터 자동으로 빼요").keepWords(), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                if (cachedUserCount > 0) {
                    Spacer(Modifier.width(12.dp))
                    SoftButton("기록 지우기", { showClearCacheDialog = true }, enabled = !isBusy && !isClearingCache, compact = true, color = uiColors.danger)
                }
            }
        }

        // 작은 화면에서 밀리지 않게 탭 바 위에 고정한다(키보드가 올라오면 키보드 위).
        PinnedBottomBar {
            Button(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp),
                onClick = {
                    if (isSending) {
                        onOpenProgress()
                        return@Button
                    }
                    rawListError = null
                    if (resolvedUserIds != null) {
                        if (resolvedUserIds?.isEmpty() == true) {
                            rawListError = allCachedMessage
                        } else {
                            onShowConfirmDialogChange(true)
                        }
                        return@Button
                    }
                    if (!isRawLinkInput) {
                        checkScope.launch {
                            isApplyingCache = true
                            try {
                                val distinctUserIds = withContext(Dispatchers.Default) {
                                    userIds.distinct()
                                }
                                val cacheResult = onFilterCachedUsers(distinctUserIds)
                                resolvedUserIds = cacheResult.userIdsToSend
                                cachedSkippedCount = cacheResult.skippedCount
                                if (cacheResult.userIdsToSend.isEmpty()) {
                                    rawListError = allCachedMessage
                                    return@launch
                                }
                                onShowConfirmDialogChange(true)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                rawListError = e.message ?: "보낸 기록을 확인하지 못했어요"
                            } finally {
                                isApplyingCache = false
                            }
                        }
                        return@Button
                    }
                    checkScope.launch {
                        isLoadingRawList = true
                        try {
                            val rawLinks = withContext(Dispatchers.Default) {
                                parseRawLinks(userListText)
                            }
                            linkTotal = rawLinks.distinct().size
                            // 지금 칸에 없는 링크와 오래된 글은 버린다.
                            loadedLinks.keys.retainAll(rawLinks.toSet())
                            if (currentTimeMillis() - loadedLinksSince > LIST_LINK_KEEP_MS) loadedLinks.clear()
                            if (loadedLinks.isEmpty()) loadedLinksSince = currentTimeMillis()
                            val resolvedTexts = loadListLinks(rawLinks, loadedLinks, onProgress = { linkDone = it },
                                onResting = { linkResting = it }, load = onResolveUserList)
                            loadedLinks.clear()
                            val resolvedIds = withContext(Dispatchers.Default) {
                                mergeUserListTexts(resolvedTexts)
                            }
                            linkSkippedLines = resolvedTexts.sumOf { text -> recipientLines(text).count { recipientId(it) == null } }
                            if (resolvedIds.isEmpty()) {
                                rawListError = "보낼 식별코드가 없어요"
                                return@launch
                            }
                            val cacheResult = onFilterCachedUsers(resolvedIds)
                            resolvedUserIds = cacheResult.userIdsToSend
                            cachedSkippedCount = cacheResult.skippedCount
                            if (cacheResult.userIdsToSend.isEmpty()) {
                                rawListError = allCachedMessage
                                return@launch
                            }
                            // 읽는 동안 메시지를 지웠으면 빈 글로 묻지 않는다(메시지를 쓰면 보내기 버튼이 켜진다).
                            if (latestMessageText.isNotBlank()) onShowConfirmDialogChange(true)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            rawListError = e.message ?: "링크에서 명단을 불러오지 못했어요"
                        } finally {
                            isLoadingRawList = false
                            linkResting = false
                        }
                    }
                },
                enabled = canSend || isSending,
                shape = MaterialTheme.shapes.medium,
                elevation = null,
                // 보낼 사람이 0명이면 누르면 까닭만 다시 알린다. 보낼 수 있는 것처럼 파랗게 두지 않는다.
                colors = if (!isSending && resolvedUserIds?.isEmpty() == true) ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f), contentColor = uiColors.textSecondary)
                else ButtonDefaults.buttonColors()
            ) {
                if (isLoadingRawList || isApplyingCache) {
                    BusyIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current
                    )
                    Spacer(Modifier.width(8.dp))
                }
                val sendCount = resolvedUserIds?.size ?: distinctIdCount
                Text(
                    when {
                        // 누르면 닫아 둔 진행 창을 연다. 다시 보내는 버튼으로 오해하지 않게 하는 일을 적는다.
                        // 큰 글씨로 두 줄이 될 때는 가운뎃점이 줄 앞에 남지 않게 거기서 나눈다.
                        isSending -> "보내는 중 ${grouped((progressDone).toLong())}/${grouped((progressTotal).toLong())}" +
                            (if (LocalDensity.current.fontScale > 1.15f) "\n" else " · ") + "진행 보기"
                        isLoadingRawList -> "명단 불러오는 중" + if (linkTotal > 1) " $linkDone/$linkTotal" else ""
                        isApplyingCache -> "보낸 기록 확인 중"
                        isRawLinkInput && resolvedUserIds == null -> "명단 불러오기"
                        sendCount > 0 -> "${grouped((sendCount).toLong())}명에게 보내기"
                        else -> "보내기"
                    },
                    // 보내는 동안 바뀌는 숫자 폭을 고르게 해 가운데 맞춘 글자가 흔들리지 않게 한다.
                    style = MaterialTheme.typography.titleMedium.tabularNums,
                    fontWeight = FontWeight.SemiBold,
                    // 작은 폰·큰 글씨에서 "진행 보기"가 잘리지 않게 두 줄까지 쓴다.
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    // 보내기 확인 다이얼로그. 보낸 기록으로 거른 명단이 있을 때만 연다: 탭을 떠났다 오면 거른 결과가 사라지므로 창도 닫는다.
    val confirmIds = resolvedUserIds
    if (showConfirmDialog && confirmIds == null) {
        LaunchedEffect(Unit) { onShowConfirmDialogChange(false) }
    } else if (showConfirmDialog && confirmIds != null) {
        GuestbookConfirmDialog(
            uiColors = uiColors,
            userCount = confirmIds.size,
            messagePreview = messageText,
            justSent = justSentIds?.let { sameRecipients(it, confirmIds) } == true,
            noSentRecord = !cacheEnabled,
            secret = secret,
            recipients = confirmIds,
            onConfirm = {
                // 창이 사라지기 전에 한 번 더 눌린 것은 버린다(첫 누름이 명단을 비웠다). 같은 사람에게 두 번 가지 않게.
                if (resolvedUserIds == null) return@GuestbookConfirmDialog
                onShowConfirmDialogChange(false)
                val message = messageText
                val ids = confirmIds
                // 보낸 명단은 다시 쓰지 않는다. 같은 글로 또 누르면 보낸 기록으로 다시 걸러 이번에 보낸 사람을 뺀다.
                resolvedUserIds = null
                cachedSkippedCount = 0
                onIsSendingChange(true)
                onProgressDoneChange(0)
                onProgressTotalChange(ids.size)
                onSuccessCountChange(0)
                onFailCountChange(0)
                if (ids.isEmpty()) {
                    rawListError = "보낼 식별코드가 없어요"
                    onIsSendingChange(false)
                    return@GuestbookConfirmDialog
                }
                onStartGuestbookSend(ids, message, secret)
            },
            onDismiss = { onShowConfirmDialogChange(false) }
        )
    }

    if (cacheEnabled && showClearCacheDialog) {
        AlertDialog(
            onDismissRequest = { showClearCacheDialog = false },
            containerColor = uiColors.card,
            shape = MaterialTheme.shapes.large,
            title = { Text("보낸 기록을 지울까요?".keepWords(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
            text = {
                Text("이 계정에서 보낸 ${grouped((cachedUserCount).toLong())}명에게 다시 보낼 수 있게 돼요.".keepWords(), style = MaterialTheme.typography.bodyMedium)
            },
            confirmButton = {
                DialogButtons("지우기", {
                    showClearCacheDialog = false
                    coroutine.launch {
                        isClearingCache = true
                        try {
                            if (onClearCachedUsers()) {
                                resolvedUserIds = null
                                cachedSkippedCount = 0
                                rawListError = null
                            } else {
                                rawListError = "기록을 지우지 못했어요"
                            }
                        } finally {
                            isClearingCache = false
                        }
                    }
                }, "취소", { showClearCacheDialog = false }, danger = true)
            }
        )
    }

}

/**
 * 갤창랭킹에서 뽑은 [newCount]명을 받는 사람에 넣기 전에, 칸이 비어 있지 않으면 바꿀지 더할지 묻는다(보내지는 않는다).
 * 칸에 목록 링크가 있으면 식별코드와 섞을 수 없어 바꾸기만 고를 수 있다.
 */
@Composable
fun GuestbookRecipientsInsertDialog(
    uiColors: UiColors,
    existingText: String,
    newCount: Int,
    onReplace: () -> Unit,
    onAdd: () -> Unit,
    onDismiss: () -> Unit
) {
    val links = isListLinkInput(existingText)
    val existing = remember(existingText) { if (links) recipientLines(existingText).size else guestbookRecipientIds(existingText).distinct().size }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = uiColors.card,
        shape = MaterialTheme.shapes.large,
        title = {
            Text((if (links) "받는 사람 칸에 링크가 ${grouped((existing).toLong())}개 있어요" else "받는 사람이 이미 ${grouped((existing).toLong())}명 있어요").keepWords(),
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        },
        text = {
            Text(
                if (links) "뽑은 ${grouped((newCount).toLong())}명으로 바꿀까요?".keepWords() + "\n" + "링크와 식별코드는 함께 쓸 수 없어요.".keepWords()
                else "뽑은 ${grouped((newCount).toLong())}명을 지금 명단과 바꿀까요, 더할까요?".keepWords() + "\n" + "겹치는 사람은 한 번만 넣어요.".keepWords(),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        // 기존 명단을 잃지 않는 더하기를 주 버튼으로 둔다. 링크가 있으면 섞을 수 없어 바꾸기가 주 버튼이다.
        confirmButton = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (links) DialogButtons("명단 바꾸기", onReplace, "취소", onDismiss)
                else {
                    DialogButtons("더하기", onAdd, "명단 바꾸기", ignoringEarlyPress(onReplace))
                    TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("취소", color = uiColors.textSecondary) }
                }
            }
        }
    )
}

/** 카드 안 제목 줄. 오른쪽에 그 칸의 수를 둔다. 수가 생기고 사라져도 아래 칸이 들썩이지 않게 높이를 맞춰 둔다. */
@Composable
private fun CardHeader(title: String, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        trailing()
    }
    Spacer(Modifier.height(10.dp))
}

private val GALLOG_URL = Regex("""(?i)(?:https?://)?(?:gallog\.dcinside\.com|m\.dcinside\.com/gallog)/([A-Za-z0-9_]+)(?:[/?#].*)?""")

/** 갤로그 주소(https 없어도)면 식별코드. 디시 식별코드는 소문자라 갤로그 주소에서 꺼낸 것은 소문자로 맞춘다. 아니면 null. */
internal fun gallogId(line: String): String? = GALLOG_URL.matchEntire(line.trim())?.groupValues?.get(1)?.lowercase()

private fun isHttp(line: String) = line.startsWith("https://") || line.startsWith("http://")

private val RECIPIENT_ID = Regex("[a-z0-9_]{2,40}")

/** 빈 줄을 뺀 줄들(앞뒤 공백 없앰). */
internal fun recipientLines(input: String): List<String> = input.lines().map { it.trim() }.filter { it.isNotBlank() }

/** 줄 하나의 식별코드. 갤로그 주소는 식별코드로, 나머지는 소문자로 맞춘다(디시 식별코드는 소문자). 식별코드 꼴이 아니면 null. */
internal fun recipientId(line: String): String? = (gallogId(line) ?: line.trim().lowercase()).takeIf { RECIPIENT_ID.matches(it) }

/** 받는 사람 칸의 식별코드들. 빈 줄·식별코드 꼴이 아닌 줄은 빼고 갤로그 주소는 식별코드로 바꾼다(겹침은 보낼 때 뺀다). */
internal fun guestbookRecipientIds(input: String): List<String> = recipientLines(input).mapNotNull(::recipientId)

/** 첫 줄이 갤로그가 아닌 http 주소면 목록 링크로 명단을 불러온다. */
internal fun isListLinkInput(input: String): Boolean =
    input.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }?.let { isHttp(it) && gallogId(it) == null } == true

internal fun parseRawLinks(input: String): List<String> {
    val links = input.lines()
        .map { it.trim() }
        .filter { it.isNotBlank() }

    require(links.isNotEmpty()) { "링크를 넣어 주세요" }
    require(links.all(::isHttp)) {
        "링크는 줄마다 http로 시작해야 해요"
    }
    require(links.none { gallogId(it) != null }) { "갤로그 주소와 목록 링크는 함께 쓸 수 없어요" }
    return links
}

/** 받는 사람 칸에 [ids]를 더한다. 이미 있는 줄 뒤에 붙이고 겹치는 식별코드는 한 번만 둔다. */
internal fun addGuestbookRecipients(existingText: String, ids: List<String>): String =
    (guestbookRecipientIds(existingText) + ids).distinct().joinToString("\n")

/**
 * 받는 사람 칸 오른쪽 인원 표시: "8명", 겹친 줄이 있으면 "8명 · 중복 2줄 뺌"(겹친 줄은 한 번만 보낸다),
 * 식별코드 꼴이 아닌 줄이 있으면 "· 3줄 건너뜀". 아무것도 없으면 null.
 */
internal fun recipientCountLabel(lines: Int, distinct: Int, skipped: Int = 0): String? = listOfNotNull(
    if (distinct > 0) "${grouped((distinct).toLong())}명" else null,
    if (lines > distinct) "중복 ${grouped((lines - distinct).toLong())}줄 뺌" else null,
    if (skipped > 0) "${grouped(skipped.toLong())}줄 건너뜀" else null,
).takeIf { it.isNotEmpty() }?.joinToString(" · ")

/** 순서·겹침과 상관없이 같은 사람들인지. */
internal fun sameRecipients(a: List<String>, b: List<String>): Boolean = a.toSet() == b.toSet()

/** 링크로 불러온 명단들을 합친다. 식별코드 꼴이 아닌 줄은 빼고 소문자로 맞춘다. */
internal fun mergeUserListTexts(texts: List<String>): List<String> =
    texts.flatMap { recipientLines(it) }.mapNotNull(::recipientId).distinct()

package com.dccleaner.app.ui.userposts

import com.dccleaner.app.ui.ranking.blockedMinutes
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.network.CommentListPace
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dccleaner.app.ui.theme.DialogButtons
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.shared.PinnedBottomBar
import com.dccleaner.app.ui.theme.AppCard
import com.dccleaner.app.ui.theme.PrimaryButton
import com.dccleaner.app.ui.theme.SoftButton
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ranking.RankingGallery
import com.dccleaner.app.ui.theme.BusyIndicator
import com.dccleaner.app.ui.theme.dccleanerOutlinedTextFieldColors
import com.dccleaner.app.ui.theme.tabularNums
import com.dccleaner.app.userposts.FoundPost
import com.dccleaner.app.userposts.HIDDEN_WRITERS_MESSAGE
import com.dccleaner.app.userposts.PostKind
import com.dccleaner.app.userposts.UserPostSearchRequest
import com.dccleaner.app.userposts.UserPostSearchRunner
import com.dccleaner.app.userposts.UserPostSearchState
import com.dccleaner.app.userposts.UserPostTarget
import com.dccleaner.app.userposts.UserPostTargetKind
import com.dccleaner.app.platform.PlatformFamily
import com.dccleaner.app.platform.currentPlatform
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import com.dccleaner.app.text.grouped
import com.dccleaner.app.userposts.isGalleryInput

/** 글을 연다. 안드로이드는 디시 앱(없으면 인앱 브라우저), PC는 기본 브라우저. */
@Composable
internal expect fun rememberPostOpener(): (RankingGallery, Long) -> Unit

private const val DEFAULT_NICKNAME = "ㅇㅇ"
/** 찾은 글을 한 번에 그리는 개수. */
private const val POSTS_PER_SCREEN = 200

private enum class InputField { GALLERY, VALUE, NICKNAME }

/** 반고닉 글 찾기 화면(앱·아이폰 사파리 같이). 플랫폼 몫(되살리기·알림·앱 붙잡기)은 [UserPostSearchContent]가 한다. */
@Composable
internal fun UserPostSearchBody(uiColors: UiColors, modifier: Modifier) {
    val state by UserPostSearchRunner.state.collectAsState()
    val lastRequest = when (val s = state) {
        is UserPostSearchState.Starting -> s.request
        is UserPostSearchState.Failed -> s.request
        is UserPostSearchState.Active -> s.request
        UserPostSearchState.Idle -> null
    }
    // 결과를 보는 동안에도 입력은 남겨 둬서 새로 찾기를 누르면 그대로 고쳐 쓸 수 있다.
    var gallery by rememberSaveable { mutableStateOf(lastRequest?.galleryInput.orEmpty()) }
    var kind by rememberSaveable { mutableStateOf(lastRequest?.kind ?: UserPostTargetKind.UID) }
    // 식별코드와 IP는 따로 둬서 방식을 바꿔 봐도 넣어 둔 값이 지워지지 않는다.
    var uid by rememberSaveable { mutableStateOf(lastRequest?.takeIf { it.kind == UserPostTargetKind.UID }?.value.orEmpty()) }
    var ip by rememberSaveable { mutableStateOf(lastRequest?.takeIf { it.kind == UserPostTargetKind.IP }?.value.orEmpty()) }
    var nickname by rememberSaveable { mutableStateOf(lastRequest?.nickname?.ifBlank { null } ?: DEFAULT_NICKNAME) }
    // 앱을 다시 켜면 결과가 화면보다 늦게 되살아난다. 그 결과의 입력을 빈 칸에 채운다.
    var filled by rememberSaveable { mutableStateOf(lastRequest != null) }
    LaunchedEffect(lastRequest) {
        if (lastRequest == null || filled) return@LaunchedEffect
        filled = true
        if (gallery.isNotEmpty() || uid.isNotEmpty() || ip.isNotEmpty()) return@LaunchedEffect
        gallery = lastRequest.galleryInput
        kind = lastRequest.kind
        if (kind == UserPostTargetKind.UID) uid = lastRequest.value else ip = lastRequest.value
        nickname = lastRequest.nickname.ifBlank { DEFAULT_NICKNAME }
    }
    var inputError by remember { mutableStateOf<Pair<InputField, String>?>(null) }
    val openPost = rememberPostOpener()

    fun start() {
        val request = UserPostSearchRequest(gallery.trim(), kind,
            if (kind == UserPostTargetKind.UID) uid.trim() else ip.trim(),
            if (kind == UserPostTargetKind.IP) nickname.trim() else "")
        val error = UserPostSearchRunner.validate(request)
        // validate는 갤러리 → 식별코드·IP → 닉네임 순으로 보므로, 앞이 맞는지로 어느 칸의 문제인지 가린다.
        inputError = error?.let {
            when {
                !isGalleryInput(request.galleryInput) -> InputField.GALLERY
                UserPostSearchRunner.validate(request.copy(nickname = DEFAULT_NICKNAME)) == null -> InputField.NICKNAME
                else -> InputField.VALUE
            } to it
        }
        if (error == null) UserPostSearchRunner.start(request)
    }
    fun errorOf(field: InputField) = inputError?.takeIf { it.first == field }?.second

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (val s = state) {
            is UserPostSearchState.Active -> {
                ActiveContent(uiColors, s, openPost)
                // 하나도 못 찾고 끝났으면 결과 칸이 같은 안내를 이미 한다.
                if (!(s.exhausted && s.posts.isEmpty() && s.error == null)) SearchNotes(uiColors, s.target.kind, searching = s.loading)
                return@Column
            }
            is UserPostSearchState.Starting -> {
                StartingContent(uiColors, s.request)
                SearchNotes(uiColors, s.request.kind, searching = true)
                return@Column
            }
            is UserPostSearchState.Failed -> FailedCard(uiColors, s.message, onRetry = { UserPostSearchRunner.start(s.request) })
            UserPostSearchState.Idle -> Unit
        }

        // 어느 갤러리에서 누구를 찾을지 한 카드에서 위에서 아래로 채운다.
        AppCard(uiColors) {
            // 구역 제목이 칸 이름을 겸한다.
            Text("갤러리 주소 또는 ID", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = gallery,
                onValueChange = { gallery = it; inputError = null },
                // 주소 예시는 좁은 화면에서 두 줄이 돼 입력하면 칸이 줄어든다. 한 줄에 드는 ID를 예로 든다.
                placeholder = { Text("예: programming", maxLines = 1) },
                supportingText = errorOf(InputField.GALLERY)?.let { msg -> @Composable { Text(msg.keepWords()) } },
                isError = errorOf(InputField.GALLERY) != null,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Next),
                colors = dccleanerOutlinedTextFieldColors(uiColors),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "갤러리 주소 또는 ID" }
            )
            Spacer(Modifier.height(28.dp))
            Text("찾을 사람", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            ChoiceRow(UserPostTargetKind.entries, kind, { if (it == UserPostTargetKind.UID) "식별코드" else "유동 IP" }, uiColors) {
                kind = it
                inputError = null
            }
            when (kind) {
                UserPostTargetKind.UID -> SearchField(
                    value = uid, onValueChange = { uid = it; inputError = null }, label = "식별코드", showLabel = false, placeholder = "예: sample1234",
                    hint = "갤로그 주소를 그대로 붙여 넣어도 돼요", error = errorOf(InputField.VALUE), uiColors = uiColors,
                    keyboardType = KeyboardType.Ascii, onDone = ::start
                )
                UserPostTargetKind.IP -> {
                    SearchField(
                        value = ip, onValueChange = { ip = it; inputError = null }, label = "IP 앞 두 자리", placeholder = "118.235",
                        hint = "글쓴이 닉네임 옆 괄호 안의 숫자예요", error = errorOf(InputField.VALUE), uiColors = uiColors,
                        keyboardType = KeyboardType.Decimal, onDone = null
                    )
                    SearchField(
                        value = nickname, onValueChange = { nickname = it; inputError = null }, label = "글쓴이 닉네임", placeholder = DEFAULT_NICKNAME,
                        hint = "디시 검색에 필요해요", error = errorOf(InputField.NICKNAME), uiColors = uiColors,
                        keyboardType = KeyboardType.Text, onDone = ::start
                    )
                    Spacer(Modifier.height(20.dp))
                    IpWarning(uiColors, null)
                }
            }
        }

        // 작은 폰에서도 스크롤 없이 누를 수 있게 탭 바 위에 고정한다(찾는 중·결과에서는 같은 자리에 그때 할 일이 온다).
        PinnedBottomBar { PrimaryButton("글 찾기", ::start, Modifier.fillMaxWidth()) }
        // 찾기 전에는 안내를 두지 않는다(멈춤 안내는 찾는 동안, 닉네임 한계는 결과 아래와 "사용법"에 있다, 사용자 2026-12-03).
    }
}

@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    /** 바로 위 고르기 조각이 같은 이름이면 화면에는 다시 쓰지 않는다(화면 읽기 이름은 그대로). */
    showLabel: Boolean = true,
    placeholder: String,
    hint: String,
    error: String?,
    uiColors: UiColors,
    keyboardType: KeyboardType,
    onDone: (() -> Unit)?
) {
    if (showLabel) FieldLabel(label, uiColors) else Spacer(Modifier.height(10.dp))
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        placeholder = { Text(placeholder, maxLines = 1) },
        supportingText = { Text((error ?: hint).keepWords()) },
        isError = error != null,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, autoCorrectEnabled = false,
            imeAction = if (onDone != null) ImeAction.Search else ImeAction.Next),
        keyboardActions = KeyboardActions(onSearch = { onDone?.invoke() }),
        colors = dccleanerOutlinedTextFieldColors(uiColors),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label }
    )
}

/** 입력칸 위 이름. 칸 테두리에 걸치는 떠 있는 이름은 회색 칸 모서리를 카드 색으로 잘라서 쓰지 않는다. 화면 읽기에는 칸이 이름을 갖는다. */
@Composable
private fun FieldLabel(text: String, uiColors: UiColors) {
    // 위 칸의 도움말과 섞이지 않게 위는 넓게, 자기 칸과는 가깝게.
    Text(text, Modifier.padding(top = 20.dp, bottom = 6.dp).clearAndSetSemantics {},
        style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
}

/** 결과를 믿기 전에 알아야 할 한계와, 찾는 동안([searching])에는 찾기가 언제 멈추는지를 보인다. */
@Composable
private fun SearchNotes(uiColors: UiColors, kind: UserPostTargetKind, searching: Boolean) {
    // 찾기는 이 기기에서 돈다. 안드로이드는 12-11부터 진행 알림 서비스가 붙잡아 앱을 내려도 계속 찾고(갤창랭킹과 같은 말), PC는 앱을 끄면 멈춘다.
    // 2026-12-03 사용자가 찾기 전 화면에서는 빼고 찾는 동안만 보이게 바꿈.
    // 사파리판은 이 페이지가 찾는다: 탭을 닫거나 다른 앱으로 오래 가면 멈춘다.
    val stopWarning = com.dccleaner.app.ui.screen.LocalScreenFeatures.current.keepOpenWarning
    val stopsWhen = stopWarning ?: if (currentPlatform.family == PlatformFamily.Android) "다른 화면으로 가거나 앱을 내려도 계속 찾아요" else "앱을 끄면 멈춰요"
    for (note in listOfNotNull(stopsWhen.takeIf { searching }, if (kind == UserPostTargetKind.IP) "이 닉네임이 들어간 글만 찾아요" else "닉네임을 바꾸기 전에 쓴 글은 찾지 못해요")) {
        Text(note.keepWords(), Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            style = MaterialTheme.typography.bodySmall, color = if (note == stopWarning) uiColors.warningText else uiColors.textSecondary)
    }
}

/** 유동 IP는 앞 두 자리만 보여서 같은 대역의 다른 사람 글도 걸린다. 결과를 믿기 전에 꼭 보게 한다. */
@Composable
private fun IpWarning(uiColors: UiColors, ip: String?, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = uiColors.warningText, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            "같은 IP 대역${ip?.let { "($it)" }.orEmpty()}을 쓰는 다른 사람의 글이 섞일 수 있어요. 통신사 IP는 특히 많이 겹쳐요".keepWords(),
            style = MaterialTheme.typography.bodySmall, color = uiColors.warningText
        )
    }
}

@Composable
private fun StartingContent(uiColors: UiColors, request: UserPostSearchRequest) {
    // 결과 머리와 같은 자리·크기라, 확인이 끝나 결과로 바뀔 때 화면이 튀지 않는다.
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 12.dp)) {
        HeadTitle(uiColors, "찾는 중", busy = true)
        Text(request.galleryInput, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (request.kind == UserPostTargetKind.UID) "식별코드 ${request.value}" else "${request.nickname}(${request.value})",
            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
    AppCard(uiColors) {
        // 식별코드는 갤로그에서 지금 닉네임을 받아 와야 검색할 수 있다. IP는 넣은 닉네임을 그대로 쓴다.
        Text((if (request.kind == UserPostTargetKind.UID) "갤러리와 닉네임을 확인하고 있어요" else "갤러리를 확인하고 있어요").keepWords(),
            style = MaterialTheme.typography.bodyLarge)
    }
    PinnedBottomBar { StopButton(uiColors) }
}

/** 머리 제목. 찾는 동안에는 도는 표시가 제목 바로 옆에 붙는다. 확인하는 동안과 결과가 쌓이는 동안 같은 자리다. */
@Composable
private fun HeadTitle(uiColors: UiColors, text: String, busy: Boolean, modifier: Modifier = Modifier) {
    // 옆에 "새로 찾기"가 있든 없든 높이가 같게.
    Row(modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        // 찾는 동안 늘어나는 숫자 폭을 고르게(갤창랭킹 진행 줄과 같게). 큰 글씨에서는 한 줄에 맞춰 줄인다.
        Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.headlineSmall.tabularNums, fontWeight = FontWeight.Bold,
            maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.headlineSmall.fontSize))
        // 매 프레임 움직이는 표시를 따로 그려, 화면의 다른 부분이 매 프레임 다시 그려지지 않게 한다.
        if (busy) BusyIndicator(Modifier.padding(start = 8.dp).size(20.dp).graphicsLayer(), color = uiColors.primary, strokeWidth = 2.5.dp)
    }
}

/** 찾는 동안 탭 바 위에 고정한다. 목록 어디를 보고 있어도 찾는 중인지 알고 멈출 수 있다. */
@Composable
private fun StopButton(uiColors: UiColors) = SoftButton("찾기 중단", UserPostSearchRunner::stop, Modifier.fillMaxWidth(), color = uiColors.danger)

@Composable
private fun FailedCard(uiColors: UiColors, message: String, onRetry: () -> Unit) {
    AppCard(uiColors) {
        // 안내의 첫 문장이 곧 무엇이 안 됐는지라 제목으로 쓴다("찾지 못했어요"를 두 번 말하지 않게).
        val reason = message.substringBefore(". ")
        val help = message.substringAfter(". ", "")
        Text(reason.keepWords(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = uiColors.danger)
        if (help.isNotEmpty()) Text(help.keepWords(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        // 작성자 정보를 숨긴 갤러리는 다시 해도 같다. 고쳐서 찾는 아래 "글 찾기"가 주 버튼이라 글자로만 둔다.
        if (message != HIDDEN_WRITERS_MESSAGE) TextButton(onRetry, Modifier.padding(top = 4.dp), shape = RectangleShape, contentPadding = PaddingValues(0.dp)) {
            Text("같은 조건으로 다시 시도".keepWords(), color = uiColors.primary)
        }
    }
}

@Composable
internal fun ActiveContent(uiColors: UiColors, state: UserPostSearchState.Active, openPost: (RankingGallery, Long) -> Unit,
                           blockedMinutes: Int? = blockedMinutes { CommentListPace.boardPages.blockedMillis() }) {
    val target = state.target
    val ipMode = target.kind == UserPostTargetKind.IP
    // 오래 모은 결과를 실수로 지우지 않게, 찾은 글이 있거나 찾는 중이면 한 번 묻는다.
    // 문구는 누른 순간의 상태로 정한다(창이 열린 사이 찾기가 끝나도 맞지 않는 말이 남지 않게).
    var confirmText by remember { mutableStateOf<String?>(null) }
    val askNewSearch = {
        confirmText = when {
            state.posts.isEmpty() && !state.loading -> null.also { UserPostSearchRunner.clear() }
            state.posts.isEmpty() -> "지금 찾던 것을 멈춰요."
            state.loading -> "찾던 것을 멈추고, 찾은 글 ${grouped((state.posts.size).toLong())}개도 사라져요."
            else -> "찾은 글 ${grouped((state.posts.size).toLong())}개가 사라져요."
        }
    }
    // 하나도 없이 끝났으면 할 일이 새로 찾기뿐이라 아래 고정 단추로 옮긴다.
    val nothingFound = state.exhausted && !state.loading && state.posts.isEmpty()
    val searching = if (!state.loading) null else if (state.untilEnd) "처음 글까지 찾는 중…" else "찾는 중…"
    // 아직 하나도 못 찾은 동안은 "0개" 대신 찾는 중이라는 말이 제목이다.
    val findingFirst = state.loading && state.posts.isEmpty()
    // 결과 머리: 몇 개 찾았는지를 가장 크게, 그 아래 어디서 누구를 찾았는지.
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp, bottom = 6.dp)) {
        // 하나도 없이 끝났으면 아래 "찾은 글이 없어요"가 말한다.
        if (!nothingFound || state.error != null) {
            val title = if (findingFirst) searching.orEmpty().removeSuffix("…") else "찾은 글 ${grouped((state.posts.size).toLong())}개"
            // 큰 글씨에서 나란히 두면 제목이 단추 글보다 작아져서 단추를 아랫줄로 내린다. 긴 제목은 더 일찍 내린다.
            val stacked = LocalDensity.current.fontScale > if (title.length > 9) 1.15f else 1.4f
            Row(verticalAlignment = Alignment.CenterVertically) {
                HeadTitle(uiColors, title, state.loading, Modifier.weight(1f).padding(end = 8.dp))
                if (!nothingFound && !stacked) SoftButton("새로 찾기", askNewSearch, compact = true)
            }
            if (!nothingFound && stacked) SoftButton("새로 찾기", askNewSearch, Modifier.padding(bottom = 4.dp), compact = true)
        }
        Text(target.gallery.name.keepWords(), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // 누구의 글인지 확인하는 유일한 표시라 자르지 않는다.
        Text("${target.nickname}(${target.value})", style = MaterialTheme.typography.bodyMedium)
        // 진행률은 큰 갤러리에서 거의 늘지 않아 오해만 줘서 보여 주지 않는다. 찾는 중인지는 제목 옆 표시와 이 줄이 알린다.
        // 작성자를 숨긴 갤러리라 멈춘 것도 끝(exhausted)으로 오므로, 그때는 다 확인했다고 하지 않는다.
        // 비율 대신 최근 글을 얼마나(대략) 확인했는지 보여 준다. 첫 범위(글 약 1만 개)를 다 보기 전에는 붙이지 않는다.
        val checked = when {
            state.exhausted && state.error == null -> "처음 글까지 다 확인했어요"
            state.checkedPosts >= 10_000 -> "최근 글 약 ${grouped(((state.checkedPosts + 5_000) / 10_000).toLong())}만 개 확인"
            else -> null
        }
        val status = listOfNotNull(searching.takeIf { !findingFirst && blockedMinutes == null }, checked).joinToString(" · ")
        if (status.isNotEmpty()) Text(status.keepWords(), Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodySmall.tabularNums, color = uiColors.textSecondary)
        if (state.loading && blockedMinutes != null) Text("디시가 잠시 막았어요\n풀리면 이어 찾아요".keepWords(), Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodyMedium, color = uiColors.warningText)
        if (ipMode) IpWarning(uiColors, target.value, Modifier.padding(top = 12.dp))
    }
    confirmText?.let { text ->
        AlertDialog(
            onDismissRequest = { confirmText = null },
            containerColor = uiColors.card,
            shape = MaterialTheme.shapes.large,
            title = { Text("새로 찾을까요?".keepWords(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
            text = { Text(text.keepWords(), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                DialogButtons("새로 찾기", { confirmText = null; UserPostSearchRunner.clear() }, "취소", { confirmText = null }, danger = true)
            }
        )
    }

    // 찾는 중 표시는 머리에, 오류(다시 시도할 수 있을 때)는 아래 고정 영역에 있어, 목록 끝에는 그 밖의 안내만 둔다.
    val footerText = !state.loading && if (state.error != null) state.exhausted
        else state.exhausted || state.lastRoundEmpty || state.posts.isEmpty()
    // 아직 찾은 글도 알릴 말도 없으면(첫 찾기 중) 빈 카드를 그리지 않는다.
    if (state.posts.isNotEmpty() || footerText) AppCard(uiColors, padding = 0.dp) {
        // 매번 새 날짜 객체를 넘기면 글 줄이 모두 다시 그려져, 화면을 여는 동안 한 번만 정한다.
        val today = remember { com.dccleaner.app.userposts.todayInKorea() }
        // 바깥 화면이 통째로 스크롤돼 Lazy 목록을 못 쓴다. 수천 개를 한 번에 그리면 화면이 멈춰서 끊어서 그린다.
        // ponytail: 더 보기를 계속 누르면 결국 다 그린다. 그래도 느리면 화면을 Lazy 목록 구조로 바꿔야 한다.
        var shownCount by rememberSaveable(target) { mutableStateOf(POSTS_PER_SCREEN) }
        state.posts.take(shownCount).forEachIndexed { index, post ->
            if (index == 0) Spacer(Modifier.height(8.dp))
            // 두 줄 제목끼리 이어져 보이지 않게 제목 자리에서 시작하는 얇은 선으로 나눈다.
            else HorizontalDivider(Modifier.padding(start = 52.dp, end = 20.dp), color = uiColors.outline)
            PostRow(uiColors, post, target, today) { openPost(target.gallery, post.no) }
        }
        val hiddenCount = state.posts.size - shownCount
        if (hiddenCount > 0) {
            // 서버에서 더 찾는 '더 불러오기'와 헷갈리지 않게 이미 찾은 글이라는 걸 밝힌다.
            SoftButton("찾은 글 더 보기 · ${grouped((hiddenCount).toLong())}개 남음", { shownCount += POSTS_PER_SCREEN },
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), compact = true)
        }
        if (footerText) {
            ResultFooter(uiColors, state)
        }
        if (state.posts.isNotEmpty()) Spacer(Modifier.height(8.dp))
    }
    // 목록이 길어도 다음 할 일을 스크롤 없이 누를 수 있게 탭 바 위에 한 줄로 고정한다(찾은 글이 있고 끝까지 찾았으면 없음).
    if (state.loading || !state.exhausted || nothingFound) PinnedBottomBar {
        when {
            state.loading -> StopButton(uiColors)
            nothingFound -> PrimaryButton("새로 찾기", askNewSearch, Modifier.fillMaxWidth())
            // 왜 멈췄는지 버튼 바로 위에 보인다.
            state.error != null -> Column {
                Text(state.error.keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.danger,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp))
                PrimaryButton("다시 시도", { UserPostSearchRunner.loadMore(state.untilEnd) }, Modifier.fillMaxWidth())
            }
            // 상태가 달라도 모양은 같다: 왼쪽 '처음 글까지', 오른쪽 주 버튼.
            else -> Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // 계속 누르지 않아도 처음 글까지 이어서 찾는다. 찾는 동안 중지할 수 있다.
                PinnedHalfButton("처음 글까지 계속 찾기", MaterialTheme.typography.labelLarge, ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), contentColor = MaterialTheme.colorScheme.onSurface)) {
                    UserPostSearchRunner.loadMore(untilEnd = true)
                }
                // 최근 범위에서 못 찾았거나 아직 하나도 없으면 '계속 찾기', 아니면 '더 불러오기'.
                PinnedHalfButton(if (state.lastRoundEmpty || state.posts.isEmpty()) "계속 찾기" else "더 불러오기",
                    MaterialTheme.typography.titleMedium, ButtonDefaults.buttonColors()) { UserPostSearchRunner.loadMore() }
            }
        }
    }
}

/** 고정 영역의 반쪽 단추. 큰 글씨에서 글이 낱말 중간에 꺾이지 않게 공용 단추보다 옆 여백이 좁다. */
@Composable
private fun RowScope.PinnedHalfButton(label: String, style: TextStyle, colors: ButtonColors, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp), shape = MaterialTheme.shapes.medium,
        elevation = null, colors = colors, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Text(label.keepWords(), style = style, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }
}

/** 목록 아래: 왜 멈췄는지. 다시 시도할 수 있는 오류·버튼은 [ActiveContent]가 탭 바 위에 고정한다. */
@Composable
private fun ResultFooter(uiColors: UiColors, state: UserPostSearchState.Active) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = if (state.posts.isEmpty()) 20.dp else 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when {
            state.loading -> Unit
            // 작성자를 숨긴 갤러리처럼 끝까지 간 뒤의 실패는 다시 해도 같아서 '다시 시도' 없이 여기에만 알린다.
            state.error != null -> Text(state.error.keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.danger)
            state.exhausted -> if (state.posts.isEmpty()) {
                Text("찾은 글이 없어요".keepWords(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text((if (state.target.kind == UserPostTargetKind.IP) "이 닉네임이 들어간 글만 찾아요. 닉네임과 IP가 맞는지 확인해 주세요"
                    else "닉네임을 바꾸기 전에 쓴 글은 지금 닉네임으로 찾지 못해요. 식별코드가 맞는지도 확인해 주세요").keepWords(),
                    style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
            } else {
                Text("더 찾을 글이 없어요", style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
            }
            state.lastRoundEmpty -> {
                Text((if (state.posts.isEmpty()) "최근 범위에서는 글을 못 찾았어요. 더 예전 글까지 계속 찾을까요?"
                    else "최근 범위에서 더 못 찾았어요. 계속 찾을까요?").keepWords(), style = MaterialTheme.typography.bodyMedium)
            }
            // 중지했거나 한 번 더 찾을 수 있을 때. 아무것도 못 찾고 멈췄으면 그 사실부터 알린다.
            state.posts.isEmpty() -> {
                Text("아직 찾은 글이 없어요", style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
            }
            else -> Unit
        }
    }
}

/** 디시 글 목록 한 줄처럼: 종류 아이콘, [말머리] 제목 [댓글 수], 아래에 날짜·조회·추천(글쓴이는 유동 IP로 찾거나 닉네임이 다를 때). 줄 전체를 누르면 글을 연다. */
@Composable
private fun PostRow(uiColors: UiColors, post: FoundPost, target: UserPostTarget, today: LocalDate, onClick: () -> Unit) {
    val writer = if (target.kind == UserPostTargetKind.IP && post.ip.isNotEmpty()) "${post.nick}(${post.ip})" else post.nick
    val kindLabel = when (post.kind) { PostKind.TEXT -> "텍스트"; PostKind.IMAGE -> "이미지"; PostKind.MOVIE -> "동영상" }
    val description = listOfNotNull(
        if (post.recommended) "개념글" else null,
        "$kindLabel 글",
        post.subject.ifEmpty { null }?.let { "말머리 $it" },
        post.title,
        "댓글 ${post.commentCount}개",
        writer,
        spokenDate(post.time, today),
        "조회 ${post.views}",
        "추천 ${post.recommends}"
    ).joinToString(", ")
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "글 열기", onClick = onClick).heightIn(min = 56.dp)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Icon(
            kindIcon(post.kind, post.recommended), contentDescription = null,
            tint = if (post.recommended) uiColors.primary else uiColors.textSecondary,
            modifier = Modifier.padding(top = 2.dp).size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).clearAndSetSemantics { contentDescription = description }) {
            // 디시 목록처럼 댓글 수는 제목 바로 뒤에 붙인다. 제목이 두 줄을 넘어 줄여지면 댓글 수가 잘리지 않게
            // 떼어서 줄인 제목 끝(둘째 줄) 옆에 둔다.
            val title = (if (post.subject.isNotEmpty()) "[${post.subject}] " else "") + post.title
            val count = if (post.commentCount > 0) " [${post.commentCount}]" else ""
            var countApart by remember(post.no) { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    if (countApart) AnnotatedString(title) else buildAnnotatedString {
                        append(title)
                        withStyle(SpanStyle(color = uiColors.primary, fontWeight = FontWeight.SemiBold)) { append(count) }
                    },
                    style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    onTextLayout = { if (!countApart && count.isNotEmpty() && it.hasVisualOverflow) countApart = true },
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (countApart) Text(count, style = MaterialTheme.typography.bodyMedium,
                    color = uiColors.primary, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Spacer(Modifier.height(2.dp))
            // 좁은 화면에서는 항목 단위로 줄을 바꾼다(닉네임이나 숫자 중간에서 끊기지 않게).
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (post.recommended) MetaText("개념글", uiColors, accent = true)
                // 식별코드로 찾으면 모든 줄이 같은 사람이라 닉네임이 다를 때만 보인다. 유동 IP는 다른 사람이 섞일 수 있어 늘 보인다.
                if (target.kind == UserPostTargetKind.IP || post.nick != target.nickname) MetaText(writer, uiColors)
                listDate(post.time, today).takeIf(String::isNotEmpty)?.let { MetaText(it, uiColors) }
                MetaText("조회 ${grouped((post.views).toLong())}", uiColors)
                MetaText("추천 ${grouped((post.recommends).toLong())}", uiColors)
            }
        }
    }
}

@Composable
private fun MetaText(text: String, uiColors: UiColors, accent: Boolean = false) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = if (accent) uiColors.primary else uiColors.textSecondary,
        fontWeight = if (accent) FontWeight.SemiBold else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** 개념글은 같은 모양을 채운 아이콘으로 구분한다(색만으로 구분하지 않게). */
private fun kindIcon(kind: PostKind, recommended: Boolean): ImageVector = when (kind) {
    PostKind.TEXT -> if (recommended) Icons.AutoMirrored.Filled.Article else Icons.AutoMirrored.Outlined.Article
    PostKind.IMAGE -> if (recommended) Icons.Filled.Image else Icons.Outlined.Image
    PostKind.MOVIE -> if (recommended) Icons.Filled.PlayCircle else Icons.Outlined.PlayCircle
}

private fun Int.two() = toString().padStart(2, '0')

/** 디시 목록과 같게: 오늘은 시각, 올해는 월.일, 그 전은 연.월.일. */
private fun listDate(time: LocalDateTime?, today: LocalDate): String = when {
    time == null -> ""
    time.date == today -> "${time.hour.two()}:${time.minute.two()}"
    time.year == today.year -> "${time.month.ordinal.plus(1).two()}.${time.day.two()}"
    else -> "${(time.year % 100).two()}.${time.month.ordinal.plus(1).two()}.${time.day.two()}"
}

/** 화면 읽기 프로그램용 날짜. "10.21"은 숫자로 읽혀서 말로 쓴다. */
private fun spokenDate(time: LocalDateTime?, today: LocalDate): String? = when {
    time == null -> null
    time.date == today -> "오늘 ${time.hour}시 ${time.minute}분"
    time.year == today.year -> "${time.month.ordinal + 1}월 ${time.day}일"
    else -> "${time.year}년 ${time.month.ordinal + 1}월 ${time.day}일"
}

/** 나란한 조각에서 하나 고르기. 회색 홈 위에 고른 조각만 떠 보인다. */
@Composable
private fun <T> ChoiceRow(options: List<T>, selected: T, label: (T) -> String, uiColors: UiColors, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(uiColors.surfaceVariant).padding(4.dp).selectableGroup()) {
        options.forEach { option ->
            val picked = selected == option
            // 어두운 테마에서는 카드 색이 홈보다 어두워 꺼진 것처럼 보이므로 글자색을 섞어 밝힌다.
            val fill = if (picked) MaterialTheme.colorScheme.onSurface.copy(alpha = if (uiColors.card == Color.White) 0f else 0.16f).compositeOver(uiColors.card)
                else Color.Transparent
            Box(
                Modifier.weight(1f).clip(MaterialTheme.shapes.small).background(fill)
                    .selectable(selected = picked, role = Role.RadioButton, onClick = { onSelect(option) }).heightIn(min = 48.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label(option), style = MaterialTheme.typography.labelLarge, fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium,
                    color = if (picked) MaterialTheme.colorScheme.onSurface else uiColors.textSecondary)
            }
        }
    }
}

package com.dccleaner.app.ui.ranking

import com.dccleaner.app.ui.theme.ignoringEarlyPress
import com.dccleaner.app.userposts.isPersonGalleryAddress
import com.dccleaner.app.userposts.PERSON_GALLERY_MESSAGE
import androidx.compose.ui.unit.Density
import androidx.compose.runtime.CompositionLocalProvider
import com.dccleaner.app.network.CommentListPace
import com.dccleaner.app.ui.dialog.SubpageWork
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Add
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import com.dccleaner.app.ui.dialog.keepWords
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalClipboardManager
import com.dccleaner.app.util.trySetText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.CalendarLocale
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerFormatter
import com.dccleaner.app.ui.theme.DialogButtons
import com.dccleaner.app.ui.theme.IconChip
import kotlinx.datetime.number
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import com.dccleaner.app.ui.theme.AppCard
import com.dccleaner.app.ui.theme.AppRow
import com.dccleaner.app.ui.theme.PickMark
import com.dccleaner.app.ui.theme.PrimaryButton
import com.dccleaner.app.ui.theme.ProgressBar
import com.dccleaner.app.ui.theme.SoftButton
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ranking.rankingImageName
import com.dccleaner.app.ranking.RankingImageBackground
import com.dccleaner.app.ranking.CrawlProgress
import com.dccleaner.app.ranking.GalleryRankingCrawler
import com.dccleaner.app.ranking.GalleryRankingRequest
import com.dccleaner.app.ranking.GalleryRankingResult
import com.dccleaner.app.ranking.GalleryRankingRunner
import com.dccleaner.app.ranking.GalleryRankingState
import com.dccleaner.app.ranking.kstToday
import com.dccleaner.app.ranking.mondayOfWeek
import com.dccleaner.app.ranking.minusWeeks
import com.dccleaner.app.ranking.minusDays
import com.dccleaner.app.ranking.isAfter
import com.dccleaner.app.ranking.withDayOfMonth
import com.dccleaner.app.ranking.lengthOfMonth
import com.dccleaner.app.ranking.monthValue
import com.dccleaner.app.ranking.dayOfMonth
import com.dccleaner.app.ranking.koreanShort
import com.dccleaner.app.text.grouped
import com.dccleaner.app.runtime.deleteEngineDispatcher
import com.dccleaner.app.ranking.MIN_COMMENTS_FOR_ANSWER_RATIO
import com.dccleaner.app.ranking.RankingPeriod
import com.dccleaner.app.ranking.RankingExtra
import com.dccleaner.app.ranking.RankingSort
import com.dccleaner.app.ranking.RankingImage
import com.dccleaner.app.ranking.dateLabel
import com.dccleaner.app.ranking.countingRules
import com.dccleaner.app.ranking.formatDate
import com.dccleaner.app.ranking.minPostsNote
import com.dccleaner.app.ranking.formatTotalEta
import com.dccleaner.app.ranking.isSingleDay
import com.dccleaner.app.ranking.toText
import com.dccleaner.app.ranking.withShownRanks
import com.dccleaner.app.ui.theme.dccleanerOutlinedTextFieldColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import com.dccleaner.app.ui.theme.BusyIndicator
import com.dccleaner.app.ui.theme.BusyBar
import com.dccleaner.app.ui.theme.tabularNums
import androidx.compose.foundation.layout.PaddingValues
import com.dccleaner.app.ui.shared.PinnedBottomBar
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.graphics.Brush
import com.dccleaner.app.ui.screen.KeyValueStore
import com.dccleaner.app.ui.screen.SheetHeader
import com.dccleaner.app.ui.screen.SheetTopSpacer
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key

/** 플랫폼마다 다른 부분: 백그라운드 유지, 저장 위치, 결과 옵션 저장소. 앱은 [rememberRankingPlatform](jvmMain)을 그대로 쓴다. */
internal interface RankingPlatform {
    /** 만들기 시작 직후. 안드로이드는 앱을 내려도 끝까지 만들도록 포그라운드 서비스를 띄운다. */
    fun onStarted()
    val keepsRunningInBackground: String
    /** [image]의 [page]번째 장을 [name]으로 저장하고, 어디에 저장했는지 보여 줄 문구를 돌려준다. [onProgress]는 0~100. */
    suspend fun saveRankingImage(name: String, image: RankingImage, page: Int, onProgress: (Int) -> Unit): String
    /** 저장한 이미지가 있는 곳을 보여 준다("저장하고 갤로 가기"). PC는 폴더를 열고, 안드로이드는 첨부할 때 사진 앱에서 고르므로 아무것도 안 한다. */
    fun showSavedImages() {}
    /** 이미지에 쓰는 글꼴(Pretendard Medium을 줄인 DCCleaner Ranking). */
    val rankingFont: FontFamily
    /** 닉 아이콘(gif·png)을 풀고 [com.dccleaner.app.ranking.clearEdgeBackground]로 흰 배경을 지운다. 못 풀면 null. */
    fun decodeIcon(bytes: ByteArray): ImageBitmap?
    /** 갤 대문(jpg·png·gif)을 그대로 푼다. 못 풀면 null. */
    fun decodeImage(bytes: ByteArray): ImageBitmap?
    /** 결과 옵션을 다음에도 쓰게 남겨 두는 곳([RankingOptions]). */
    val options: KeyValueStore
}


/** 안드로이드가 큰 글 복사를 거절했을 때(순위 수만 명 등). */
private const val TEXT_TOO_LONG_TO_COPY = "텍스트가 너무 길어 복사하지 못했어요 · 순위 수를 줄여 주세요"

@Composable
internal expect fun rememberRankingScreenPlatform(): RankingPlatform

/** 갤 글쓰기를 여는 것("갤에 올리기"). */
@Composable
internal expect fun rememberRankingWriteOpener(): (com.dccleaner.app.ranking.RankingGallery) -> Unit

internal const val DEFAULT_TOP = 10

/** PC에서 갤창랭킹 이미지를 저장하는 폴더 이름(내려받기 폴더 안). */
internal const val RANKING_SAVE_FOLDER = "디시클리너 갤창랭킹"


/** 순위 칸을 벗어날 때 집계한 사람 수([max])보다 큰 값은 [max]로 고친다. 비었거나 0이면 그대로 둔다(화면이 기본값을 쓴다). */
internal fun rankTextOnBlur(text: String, max: Int): String =
    if (max > 0 && (text.toIntOrNull() ?: 0) > max) max.toString() else text

/** 순위 −/+ 버튼이 멈추는 자리. 많이 쓰는 TOP 수. 100 위로는 100씩. */
private val RANK_STEPS = listOf(5, 10, 20, 30, 50, 100)

/** [value]보다 큰 첫 단계. 직접 넣은 37이면 50. */
internal fun nextRankStep(value: Int): Int =
    RANK_STEPS.firstOrNull { it > value } ?: ((value / 100 + 1) * 100)

/** [value]보다 작은 마지막 단계. 5 이하면 더 내려갈 단계가 없다. */
internal fun previousRankStep(value: Int): Int? = when {
    value > 100 -> (value - 1) / 100 * 100
    else -> RANK_STEPS.lastOrNull { it < value }
}

/** 로그아웃하면 만들던 것과 결과를 모두 지운다. 화면을 떠났다 오는 것만으로는 결과를 지우지 않는다. */
fun clearGalleryRanking() = GalleryRankingRunner.cancel()

/** 로그아웃·앱 닫기 전에 알릴 상태(만드는 중·결과 있음). */
fun galleryRankingWork(): SubpageWork = when (GalleryRankingRunner.state.value) {
    is GalleryRankingState.Running -> SubpageWork.RUNNING
    is GalleryRankingState.Done -> SubpageWork.RESULT
    // 앱을 새로 켜 아직 되살리지 않은 결과도 로그아웃하면 지워진다.
    GalleryRankingState.Idle -> if (GalleryRankingRunner.hasSaved()) SubpageWork.RESULT else SubpageWork.NONE
    else -> SubpageWork.NONE
}

/** 더보기 줄과 아래 탭에 띄울 진행 상태. 만드는 중이 아니면 null. */
@Composable
fun galleryRankingBadge(): String? {
    val state by GalleryRankingRunner.state.collectAsState()
    return if (state is GalleryRankingState.Running) "만드는 중" else null
}

/**
 * 더보기의 갤창랭킹 화면.
 * [onSendGuestbook]은 결과에 잡힌 고닉·반고닉 식별코드를 방명록 받는 사람으로 넘긴다. null이면(로그인 전) 그 버튼을 숨긴다.
 * [guestbookSending]이면 보내는 중인 명단과 헷갈리지 않게 그 버튼을 끈다.
 */
@Composable
fun GalleryRankingContent(uiColors: UiColors, onSendGuestbook: ((List<String>) -> Unit)?, guestbookSending: Boolean,
                          modifier: Modifier = Modifier) {
    val platform = rememberRankingScreenPlatform()
    val state by GalleryRankingRunner.state.collectAsState()
    val lastRequest = when (val s = state) {
        is GalleryRankingState.Running -> s.request
        is GalleryRankingState.Done -> s.request
        is GalleryRankingState.Failed -> s.request
        GalleryRankingState.Idle -> null
    }
    val today = kstToday()
    var input by rememberSaveable { mutableStateOf(lastRequest?.input.orEmpty()) }
    var period by rememberSaveable { mutableStateOf(lastRequest?.period ?: RankingPeriod.DAY) }
    var anchor by rememberSaveable { mutableStateOf(lastRequest?.dates?.start ?: period.defaultAnchor(today)) }
    var showDatePicker by remember { mutableStateOf(false) }
    var inputError by remember { mutableStateOf<String?>(null) }
    val running = state is GalleryRankingState.Running
    val range = period.range(anchor, today)
    // 주소·ID가 틀려 실패했으면 다시 시도할 게 없어 오류 카드 대신 주소 칸 아래에 빨갛게 보인다. 고쳐 쓰면 지운다.
    val failedInput = (state as? GalleryRankingState.Failed)?.takeIf { it.badInput }?.message
    // 앱이 새로 켜졌으면(완성 알림을 누르고 들어온 때도) 저장해 둔 결과를 되살린다. 읽는 동안은 빈 입력 화면을 잠깐 띄우지 않는다.
    var restoring by remember { mutableStateOf(state == GalleryRankingState.Idle && GalleryRankingRunner.hasSaved()) }
    LaunchedEffect(Unit) {
        if (!restoring) return@LaunchedEffect
        withContext(deleteEngineDispatcher) { GalleryRankingRunner.restoreSaved() }
        // 새로 만들기를 누르면 이 결과의 기간·날짜로 시작하게(앱이 켜져 있던 때와 같게).
        (GalleryRankingRunner.state.value as? GalleryRankingState.Done)?.request?.let { period = it.period; anchor = it.dates.start }
        restoring = false
    }

    fun start() {
        if (GalleryRankingCrawler.parseGalleryInput(input) == null) {
            inputError = if (input.isBlank()) "갤러리 주소나 ID를 넣어 주세요" else if (isPersonGalleryAddress(input)) PERSON_GALLERY_MESSAGE else "갤러리 주소나 ID를 확인해 주세요"
            return
        }
        inputError = null
        val request = GalleryRankingRequest(input.trim(), period, period.range(anchor))
        if (GalleryRankingRunner.start(request)) platform.onStarted()
    }

    Column(modifier.fillMaxWidth()) {
        if (restoring && state == GalleryRankingState.Idle) return@Column
        when (val s = state) {
            is GalleryRankingState.Done -> {
                // 결과마다 화면 상태를 새로 둔다(앱이 꺼졌다 돌아온 뒤 옛 결과의 보기·옵션이 새 결과로 넘어가지 않게).
                // 다른 갤러리를 만들러 가는 것이라 주소만 비운다. 기간·날짜는 그대로 둔다.
                key(s.request) {
                    DoneCard(uiColors, s.result, platform, onNew = { input = ""; GalleryRankingRunner.reset() },
                        onSendGuestbook = onSendGuestbook, guestbookSending = guestbookSending)
                }
                return@Column
            }
            is GalleryRankingState.Running -> {
                ProgressCard(uiColors, s, platform.keepsRunningInBackground)
                return@Column
            }
            is GalleryRankingState.Failed -> if (!s.badInput) ErrorCard(uiColors, s.message, onRetry = ::start)
            GalleryRankingState.Idle -> Unit
        }

        // 칸 이름이 "갤러리 주소 또는 ID"라 구역 제목을 따로 두지 않는다. 기간까지 한 카드에 담아 낮은 폰에서도 스크롤 없이 만들기까지 보인다.
        AppCard(uiColors) {
            OutlinedTextField(
                value = input,
                onValueChange = {
                    input = it
                    inputError = null
                    if (failedInput != null) GalleryRankingRunner.reset()
                },
                label = { Text("갤러리 주소 또는 ID") },
                placeholder = { Text("gall.dcinside.com/board/lists/?id=…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingText = (inputError ?: failedInput)?.let { msg -> @Composable { Text(msg.keepWords()) } },
                isError = inputError != null || failedInput != null,
                singleLine = true,
                // 완료 키·Enter로 바로 만든다(만드는 중이면 runner가 무시한다).
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { start() }),
                colors = dccleanerOutlinedTextFieldColors(uiColors),
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(20.dp))
            // 보이는 구역 제목은 없어도 화면 읽기에는 무엇을 고르는 줄인지 알린다.
            Segments(RankingPeriod.entries, period, { it.label }, uiColors, Modifier.semantics { contentDescription = "기간" }) { option ->
                // 단위를 바꾸면 그 단위의 기본값(어제·지난주·지난달·12월이면 올해, 아니면 지난해)으로 맞춘다.
                period = option
                anchor = option.defaultAnchor(today)
            }
            Spacer(Modifier.height(16.dp))
            // 고른 날짜가 이 칸의 주인공. "· 어제" 같은 꼬리는 아랫줄로 내려 날짜를 크게 세운다.
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundArrow(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "이전 ${period.unit}") { anchor = period.shift(anchor, -1) }
                val title = rangeTitle(period, range, today)
                // 아랫줄이 있다 없다 해도 칸 높이가 들썩이지 않게 최소 높이를 둔다.
                Column(
                    Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                        .then(if (period == RankingPeriod.DAY) Modifier.clickable(onClickLabel = "달력 열기") { showDatePicker = true } else Modifier)
                        .heightIn(min = 64.dp).padding(horizontal = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
                ) {
                    Text(title.substringBefore(" · "), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 14.sp, maxFontSize = MaterialTheme.typography.headlineSmall.fontSize))
                    listOfNotNull(title.substringAfter(" · ", "").ifEmpty { null }, rangeDetail(period, range)).forEach {
                        // 큰 글씨에서 '(목)'만 다음 줄로 넘어가지 않게 날짜 하나는 한 줄에 두고 '~' 뒤에서만 바꾼다.
                        Text(it.split(" ~ ").joinToString(" ~ ") { date -> date.toList().joinToString("\u2060") },
                            style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary, textAlign = TextAlign.Center)
                    }
                }
                // 오늘이 낀 단위까지만 앞으로 갈 수 있다.
                val canGoNext = !period.range(period.shift(anchor, 1), today).start.isAfter(today)
                RoundArrow(Icons.AutoMirrored.Filled.KeyboardArrowRight, "다음 ${period.unit}", canGoNext) { anchor = period.shift(anchor, 1) }
            }
            // 두 자리가 같은 높이라 단위를 바꿔도 카드가 늘거나 줄지 않는다.
            Box(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                if (period == RankingPeriod.DAY) SoftButton("달력에서 날짜 고르기", { showDatePicker = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp), compact = true)
                else Text("기간이 길수록 오래 걸려요", style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
            }
        }

        if (showDatePicker) RankingDatePicker(
            uiColors,
            initial = anchor,
            latest = today,
            onPick = { anchor = it; showDatePicker = false },
            onDismiss = { showDatePicker = false }
        )

        // 작은 폰에서도 스크롤 없이 누를 수 있게 탭 바 위에 고정한다. 만드는 중에는 같은 자리에 '만들기 중단'이 온다.
        com.dccleaner.app.ui.shared.PinnedBottomBar {
            PrimaryButton("갤창랭킹 만들기", ::start, Modifier.fillMaxWidth(), enabled = !running)
        }
    }
}

/** 기간 단위별 큰 제목: "10월 17일 (토)", "10월 둘째 주", "2026년 9월", "2026년 · 올해". */
internal fun rangeTitle(period: RankingPeriod, range: ClosedRange<LocalDate>, today: LocalDate): String = when (period) {
    RankingPeriod.DAY -> {
        val weekday = range.start.dayOfWeek.koreanShort
        val relative = when (range.start) { today -> " · 오늘"; today.minusDays(1) -> " · 어제"; else -> "" }
        "${yearPrefix(range.start, today)}${formatDate(range.start)} ($weekday)$relative"
    }
    RankingPeriod.WEEK -> when (range.start) {
        today.mondayOfWeek() -> "이번 주"
        today.mondayOfWeek().minusWeeks(1) -> "지난주"
        else -> "${yearPrefix(range.start, today)}${formatDate(range.start)}부터 한 주"
    }
    RankingPeriod.MONTH -> "${range.start.year}년 ${range.start.monthValue}월" +
        if (range.start.withDayOfMonth(1) == today.withDayOfMonth(1)) " · 이번 달" else ""
    RankingPeriod.YEAR -> "${range.start.year}년" + if (range.start.year == today.year) " · 올해" else ""
}

/** 실제로 세는 날짜. 하루는 날짜가 제목에 있으니 없다. */
internal fun rangeDetail(period: RankingPeriod, range: ClosedRange<LocalDate>): String? =
    if (period == RankingPeriod.DAY) null
    else "${formatDate(range.start)} (${weekday(range.start)}) ~ ${formatDate(range.endInclusive)} (${weekday(range.endInclusive)})"

/** 진행 중에 보여 줄 기간: "2023년 11월 15일 (수)", "4월 7일 ~ 4월 13일 · 주간". */
private fun requestDates(request: GalleryRankingRequest): String {
    val today = kstToday()
    val (start, end) = request.dates.start to request.dates.endInclusive
    return if (start == end) "${yearPrefix(start, today)}${formatDate(start)} (${weekday(start)})"
    else "${yearPrefix(start, today)}${formatDate(start)} ~ ${formatDate(end)} · ${request.period.label}"
}

private fun weekday(date: LocalDate) = date.dayOfWeek.koreanShort

private fun yearPrefix(date: LocalDate, today: LocalDate) = if (date.year != today.year) "${date.year}년 " else ""

/** 나란한 조각에서 하나 고르기. 고른 칸만 떠 보인다. */
@Composable
private fun <T> Segments(options: List<T>, selected: T, label: (T) -> String, uiColors: UiColors, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    // 어두운 화면에서는 카드색이 바탕보다 어두워 밝은 칸으로 띄운다.
    val raised = if (uiColors.card.luminance() > 0.5f) uiColors.card else ink.copy(alpha = 0.16f)
    Row(modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(ink.copy(alpha = 0.07f)).selectableGroup()) {
        options.forEach { option ->
            val on = selected == option
            Box(Modifier.weight(1f).selectable(selected = on, role = Role.RadioButton) { onSelect(option) }.height(48.dp).padding(4.dp)
                .clip(MaterialTheme.shapes.small).background(if (on) raised else Color.Transparent).padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center) {
                // 좁은 폰·큰 글자에서 "일/간"처럼 꺾이지 않게 한 줄에 들 때까지 줄인다.
                Text(label(option), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                    color = if (on) ink else uiColors.textSecondary,
                    autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.labelLarge.fontSize))
            }
        }
    }
}

/** 옅은 동그라미 안 화살표(기간 앞뒤로). 보이는 크기는 40dp, 누르는 곳은 48dp. */
@Composable
private fun RoundArrow(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) =
    FilledIconButton(onClick = onClick, enabled = enabled, colors = IconButtonDefaults.filledIconButtonColors(
        containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), contentColor = MaterialTheme.colorScheme.onSurface,
        disabledContainerColor = Color.Transparent)) { Icon(icon, contentDescription = description) }

/** 디시가 목록을 막아 기다리는 중이면 몇 분째인지(1부터), 아니면 null. 5초마다 다시 본다. */
@Composable
internal fun blockedMinutes(millis: () -> Long?): Int? {
    var minutes by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            minutes = millis()?.let { (it / 60_000).toInt() + 1 }
            delay(5_000)
        }
    }
    return minutes
}

@Composable
internal fun ProgressCard(uiColors: UiColors, state: GalleryRankingState.Running, background: String,
                          blockedMinutes: Int? = blockedMinutes { CommentListPace.shared.blockedMillis() },
                          listBlockedMinutes: Int? = blockedMinutes { CommentListPace.boardPages.blockedMillis() }) {
    val progress = state.progress
    // 건너뛰기를 누른 뒤 결과가 나올 때까지(닉 아이콘 받기) 같은 '댓글 모으는 중'이 남아 눌린 건지 헷갈리지 않게 바로 바꿔 보여 준다.
    val skipping = progress.skipping && progress.stage == CrawlProgress.Stage.COMMENTS
    // 댓글을 다 받은 뒤(마무리 중)에는 건너뛸 게 없어 버튼을 숨긴다.
    val commentsDone = progress.stage == CrawlProgress.Stage.COMMENTS && progress.commentRequestsDone >= progress.commentRequestsTotal
    val canSkip = progress.stage == CrawlProgress.Stage.COMMENTS && !skipping && !commentsDone
    val (title, detail, fraction) = if (skipping) Triple("글로만 순위를 만들고 있어요", "결과를 정리하고 있어요", null) else when (progress.stage) {
        CrawlProgress.Stage.RESOLVING -> Triple("갤러리를 확인하고 있어요", "", null)
        // 글 목록을 읽는 동안 이미 읽은 글의 댓글도 함께 받는다. 막대·남은 시간은 목록 기준이고, 댓글은 다음 단계에서 이어서 센다.
        CrawlProgress.Stage.POSTS -> if (progress.seeking) Triple("시작 날짜가 있는 페이지를 찾고 있어요", "", null) else Triple(
            "글과 댓글을 모으고 있어요",
            // 글자 1.3배 폰 폭에서도 한 줄에 들도록 짧게, 3/3의 "글 N개의 댓글 N% 확인"과 같은 꼴로.
            progress.reachedDate?.let { "글 ${grouped(progress.posts.toLong())}개 · ${formatDate(it)}까지 확인" }.orEmpty(),
            progress.listFraction
        )
        CrawlProgress.Stage.COMMENTS -> {
            val fraction = if (progress.commentRequestsTotal == 0) 1f
                else progress.commentRequestsDone.toFloat() / progress.commentRequestsTotal
            // 댓글을 다 받은 뒤엔 닉 아이콘 받기 같은 마무리만 남았다. 꽉 찬 막대는 멈춘 것처럼 보여 움직이는 막대로 둔다.
            if (commentsDone) Triple("마무리하고 있어요", "글 ${grouped(progress.posts.toLong())}개의 댓글을 다 확인했어요", null)
            // 앞 단계에서 받아 둔 만큼 막대가 이미 차 있으니 '남은'으로 이어짐을 알린다.
            else Triple("남은 댓글을 모으고 있어요",
                "글 ${grouped(progress.posts.toLong())}개의 댓글 ${(fraction * 100).toInt()}% 확인", fraction)
        }
    }
    AppCard(uiColors) {
        // 이름을 알기 전엔 입력한 주소 대신 갤 ID를 보인다(긴 주소가 제목을 채우지 않게).
        Text((state.galleryName ?: GalleryRankingCrawler.parseGalleryInput(state.request.input)?.first ?: state.request.input).keepWords(),
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(requestDates(state.request).replace(" · ", "\u00A0· ").keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary, modifier = Modifier.weight(1f))
            Text("만드는 중", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = uiColors.primary)
        }
        Spacer(Modifier.height(28.dp))
        // 글·댓글을 모을 때만 남은 시간을 어림해 보여 준다. 처음 몇 초는 흔들려 계산 중으로 둔다.
        // 아직 어림 전이면 숫자처럼 눈에 띄지 않게 회색으로 둔다.
        // 글과 댓글을 함께 모으니 단계가 아니라 다 끝나기까지의 시간이다(2단계 시간만 보고 그때 끝난다고 여기지 않게). 3단계도 같은 기준.
        val measuring = !skipping && !commentsDone && (progress.stage == CrawlProgress.Stage.COMMENTS ||
            progress.stage == CrawlProgress.Stage.POSTS && !progress.seeking)
        val eta = formatTotalEta(progress.etaSeconds)
        // 디시가 댓글을 막아 쉬는 동안엔 막대·남은 시간이 멈춰 보이니 그 까닭을 남은 시간 자리에 알린다(막힘은 보통 10분 안팎, 20분 넘으면 남은 댓글을 빼고 끝낸다).
        // 글 목록 막힘은 시작 페이지를 찾는 중에도 알린다(그때는 남은 시간을 안 보여 다른 단서가 없다).
        val blocked = listOfNotNull(listBlockedMinutes?.takeIf { progress.stage != CrawlProgress.Stage.COMMENTS }, blockedMinutes?.takeIf { measuring }).maxOrNull()
        // 가장 궁금한 것(언제 끝나는지)을 크게. 잴 수 없는 단계에서는 지금 하는 일이 그 자리에 온다.
        // 막혔을 때는 큰 자리를 까닭이 차지하니 지금 하는 일을 이 줄에 남긴다.
        // 그 줄이 없으면 단계 숫자는 제목과 같은 줄에 붙는다.
        val captioned = measuring || blocked != null
        val stage: @Composable () -> Unit = {
            Text("단계 ${progress.stage.ordinal + 1}/${CrawlProgress.Stage.entries.size}", style = MaterialTheme.typography.titleSmall.tabularNums, color = uiColors.textSecondary)
        }
        if (captioned) Row(Modifier.padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title.keepWords(), style = MaterialTheme.typography.titleSmall, color = uiColors.textSecondary, modifier = Modifier.weight(1f))
            stage()
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (blocked != null) Text(
                // 막힘은 보통 10분 안에 풀린다. 그보다 길어지면 "보통 10분"이 어긋나 분만 알린다(글 목록·댓글 모두 20분 넘으면 그만둔다).
                (if (blocked < 10) "디시가 잠시 막았어요(${blocked}분째) · 보통 10분 안에 풀려요" else "디시가 막았어요(${blocked}분째)" + if (canSkip) " · 글로만 만들 수도 있어요" else "").keepWords(),
                style = MaterialTheme.typography.titleMedium.tabularNums, color = uiColors.warningText, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
            else Text((if (measuring) eta?.oneTime() ?: "남은 시간 계산 중…" else title).keepWords(), style = (if (captioned) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium).tabularNums, fontWeight = FontWeight.Bold,
                color = if (measuring && eta == null) uiColors.textSecondary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite })
            if (!captioned) stage()
        }
        Spacer(Modifier.height(16.dp))
        // 세 단계를 세 칸으로. 아직 얼마나 걸릴지 모르는 칸은 움직이는 막대로 '진행 중'만 알린다.
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CrawlProgress.Stage.entries.forEach { stage ->
                val cell = Modifier.weight(1f)
                if (stage != progress.stage) Box(cell.height(10.dp).background(uiColors.primary.copy(alpha = if (stage < progress.stage) 1f else 0.14f), CircleShape))
                else if (fraction == null || fraction <= 0f) BusyBar(cell, color = uiColors.primary, trackColor = uiColors.primary.copy(alpha = 0.14f), height = 10.dp)
                else ProgressBar(fraction, uiColors.primary, cell)
            }
        }
        // 세부 줄은 비어 있어도 한 줄 자리를 둔다. 늦게 나타나거나 숫자가 늘며 줄이 바뀌어도 아래 버튼이 밀리지 않는다.
        Text(detail, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall.tabularNums, color = uiColors.textSecondary, maxLines = 1, softWrap = false,
            autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = MaterialTheme.typography.bodySmall.fontSize))
        // 댓글은 글보다 훨씬 오래 걸려, 기다리기 싫으면 글로만 순위를 만들 수 있다. 모은 댓글은 버려지니 한 번 묻는다.
        var confirmSkip by remember { mutableStateOf(false) }
        // 기다리는 대신 고를 수 있는 길이라 중단(빨간 글자)과 구분되게 파란 글자로 둔다.
        if (canSkip) SoftButton("댓글 건너뛰고 글로만 만들기".keepWords(), { confirmSkip = true }, Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 48.dp),
            compact = true, color = uiColors.primary)
        // 얻는 것(덜 기다리는 시간)과 잃는 것(댓글로 세는 값)을 보여 준다. 남는 것은 버튼("글로만 만들기")이 이미 말한다.
        // 1분 안쪽이면 얻는 게 없으니 곧 끝난다고 알리고 "계속 모으기"를 주 버튼으로 둔다.
        // 창을 연 때 한 번만 정한다. 열어 둔 채 1분 밑으로 내려가면 두 버튼 자리가 바뀌어 "계속 모으기"를 누르려다 건너뛴다.
        val soon = remember(confirmSkip) { progress.etaSeconds?.let { it < 60 } == true }
        if (confirmSkip && canSkip) AlertDialog(
            onDismissRequest = { confirmSkip = false },
            title = { Text("댓글을 건너뛸까요?") },
            text = {
                val lead = formatTotalEta(progress.etaSeconds)?.let { eta ->
                    if (eta.startsWith(TOTAL_ETA_LEAD)) "${eta.removePrefix(TOTAL_ETA_LEAD)} 덜 기다려요.\n" else "$eta.\n"
                }.orEmpty()
                // 낱말 단위로 접되 '·' 뒤에서는 접을 수 있게 한다(큰 글자에서 '디시/콘'처럼 끊기지 않고, 긴 나열이 한 덩이로 밀리지 않게).
                Text((lead + "댓글 수와 댓글로 세는 순위(활동시간·댓글·디시콘 등)는 빠져요.")
                    .keepWords().replace("·\u2060", "·\u200B"))
            },
            confirmButton = {
                val skip = { confirmSkip = false; GalleryRankingRunner.skipComments() }
                val stay = { confirmSkip = false }
                if (soon) DialogButtons("계속 모으기", stay, "건너뛰기", ignoringEarlyPress(skip)) else DialogButtons("건너뛰기", skip, "계속 모으기", stay)
            }
        )
        // 오래 걸린 수집을 실수로 날리지 않게 한 번 더 묻는다. 그사이 끝나면 이 카드와 함께 창도 닫힌다.
        var confirmCancel by remember { mutableStateOf(false) }
        // '갤창랭킹 만들기'가 있던 자리(탭 바 위)에 고정한다.
        com.dccleaner.app.ui.shared.PinnedBottomBar {
            SoftButton("만들기 중단", { confirmCancel = true }, Modifier.fillMaxWidth(), color = uiColors.danger)
        }
        if (confirmCancel) AlertDialog(
            onDismissRequest = { confirmCancel = false },
            // 제목은 휴대폰 폭에서도 한 줄에 들어가게 짧게, 본문은 잃는 양을 숫자로 보여 줘 판단을 돕는다.
            title = { Text("만들기를 중단할까요?") },
            text = {
                Text(if (progress.posts > 0) "지금까지 모은 글 ${grouped(progress.posts.toLong())}개가 사라져요."
                    else "지금까지 확인한 내용이 사라져요.")
            },
            confirmButton = { DialogButtons("만들기 중단", GalleryRankingRunner::cancel, "계속 만들기", { confirmCancel = false }, danger = true) }
        )
    }
    // 사파리판은 페이지가 모으므로 삭제 진행 카드와 같은 주황 경고를, 앱은 그대로 회색 안내를.
    val stopWarning = com.dccleaner.app.ui.screen.LocalScreenFeatures.current.keepOpenWarning
    Text((stopWarning ?: background).keepWords(), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
        color = if (stopWarning != null) uiColors.warningText else uiColors.textSecondary, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
}

@Composable
private fun ErrorCard(uiColors: UiColors, message: String, onRetry: () -> Unit) {
    AppCard(uiColors) {
        Text("갤창랭킹을 만들지 못했어요".keepWords(), style = MaterialTheme.typography.titleMedium, color = uiColors.warningText)
        Text(message.keepWords(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
        SoftButton("같은 조건으로 다시 시도", onRetry, Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 48.dp), compact = true, color = uiColors.primary)
    }
    Spacer(Modifier.height(24.dp))
}

private enum class ResultView(val label: String) { IMAGE("이미지"), TEXT("텍스트") }

/** 결과 화면에서 아래에서 올라오는 옵션 시트. */
private enum class ResultSheet { SORTS, EXTRAS, RULES }

/** 옵션을 고친 뒤 이만큼 손을 멈추면 저장한다. */
private const val OPTIONS_SAVE_DELAY_MS = 600L

/** 비었거나 실패한 상태 한 장: 그림·제목·까닭을 [height]만큼의 카드 가운데에. */
@Composable
internal fun StateCard(uiColors: UiColors, icon: ImageVector, tint: Color, title: String, body: String?, height: Dp) = AppCard(uiColors) {
    Column(Modifier.fillMaxWidth().heightIn(min = if (height.isSpecified) (height - 40.dp).coerceIn(0.dp, 380.dp) else 0.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        // 가로로 든 폰처럼 낮으면 그림보다 말이 먼저 보이게 뺀다.
        val low = height.isSpecified && height > 0.dp && height < 180.dp
        if (!low) IconChip(icon, tint, size = 56.dp)
        Text(title.keepWords(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = if (low) 0.dp else 20.dp))
        if (body != null) Text(body.keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
    }
}

/** 미리보기 상자의 최대 높이. 폰 첫 화면에 미리보기·옵션 요약·저장 버튼이 같이 들어오게 한다. 더 긴 결과는 앞부분만 보이고 눌러서 크게 본다. */
private val PREVIEW_MAX_HEIGHT = 340.dp

/** 크게 보기에서 그리는 최대 줄 수(저장 픽셀). 첫 장 전체를 보여 주되 메모리(약 27MB)를 넘기지 않게 막는다. */
private const val LARGE_PREVIEW_ROWS = 8_000

/** 넓은 창(PC)에서 미리보기 그림 폭. 더 넓히면 크게 확대돼 앞부분(갤 요약)만 보인다. */
private val PREVIEW_MAX_WIDTH = 420.dp

/** 결과 화면 머리의 짧은 날짜: 하루는 그날, 한 달 전체는 "10월", 같은 달 안의 기간은 "10월 5일 - 11일". */
private fun headerDate(result: GalleryRankingResult): String {
    val (start, end) = result.dates.start to result.dates.endInclusive
    val year = yearPrefix(start, kstToday())
    return when {
        result.dates.isSingleDay -> result.dateLabel()
        // 해는 "2026년"만(날짜로 쓰면 큰 글씨 폰에서 '새로 만들기' 옆에 안 들어가 잘린다. 1월에 만든 올해 결과가 "1월"로 보이지도 않는다).
        result.period == RankingPeriod.YEAR -> "${start.year}년"
        start.dayOfMonth == 1 && end == start.withDayOfMonth(start.lengthOfMonth()) -> "$year${start.monthValue}월"
        start.month == end.month && start.year == end.year -> "$year${formatDate(start)} ~ ${end.dayOfMonth}일"
        else -> result.dateLabel()
    }
}

/**
 * 기준 시트 맨 아래 안내. 줄마다 붙이지 않고 한곳에 모은다: 고를 수 있는 평균·비율 기준의 조건, 댓글을 건너뛰었으면 흐린 기준의 까닭.
 * 지금 고를 수 없는 기준의 조건은 적지 않는다.
 */
private fun sortSheetNotes(available: List<RankingSort>, commentsSkipped: Boolean): List<String> = listOfNotNull(
    // 개념글은 개념글 탭에 걸려 댓글·조회수가 몰려 뺀다. 받은 댓글 기준 안내를 먼저 둔다.
    if (listOf(RankingSort.RECEIVED, RankingSort.AVG_REPLIES, RankingSort.AVG_VIEWS).any(available::contains))
        "총 받은 댓글·글 1개당 받은 댓글·평균 조회수는 개념글은 빼고 세요." +
            if (commentsSkipped) "" else " 받은 댓글에 내가 단 댓글은 넣지 않아요." else null,
    minPostsNote(available),
    if (RankingSort.ANSWER_RATIO in available)
        "${RankingSort.ANSWER_RATIO.metricName}은 내 글에 남이 단 댓글이 ${MIN_COMMENTS_FOR_ANSWER_RATIO}개 이상인 사람만 순위에 넣어요."
    else null,
    if (commentsSkipped) "흐린 기준은 댓글까지 모아야 셀 수 있어요." else null
)

private val RankingSort.metricName get() = label

private fun extraHint(extra: RankingExtra): String = when (extra) {
    RankingExtra.COVER -> "이미지 오른쪽 위에 대문 그림"
    RankingExtra.SUMMARY -> "참여자·글·댓글 수"
    RankingExtra.AWARDS -> "기준마다 1위"
    RankingExtra.POPULAR -> "조회수·댓글 많은 글"
    RankingExtra.KEYWORDS -> "많이 나온 낱말"
}
/** 기준·함께 넣기 요약 줄. 셋까지는 다 적고, 넘으면 "시간순·글순 외 2개". */
private fun sortSummary(labels: List<String>): String =
    if (labels.size <= 3) labels.joinToString("·") else "${labels.take(2).joinToString("·")} 외 ${labels.size - 2}개"

/** 저장을 누른 순간의 옵션. 저장하는 동안 화면에서 옵션을 바꿔도 이 값으로 그린다. */
private data class SaveOptions(val timeline: Boolean, val perDay: Boolean, val sorts: List<RankingSort>, val extras: List<RankingExtra>)

/**
 * 결과 화면. 미리보기를 맨 위에, 저장·복사를 바로 아래에 크게 두고, 옵션은 한 줄 요약만 보인다.
 * 요약 줄을 누르면 아래에서 시트가 올라와 고치고, 고친 값은 미리보기에 바로 반영한다. 복사·저장은 보고 있는 방식으로 한다.
 */
@Composable
private fun DoneCard(uiColors: UiColors, loaded: GalleryRankingResult, platform: RankingPlatform, onNew: () -> Unit,
                     onSendGuestbook: ((List<String>) -> Unit)?, guestbookSending: Boolean) {
    // 대문을 받았어도 그림으로 못 풀면(그림이 아닌 응답 등) 대문이 없는 결과로 본다. 고를 수 있는 항목에서도 빠진다.
    val cover = remember(loaded) { loaded.cover?.let(platform::decodeImage) }
    val result = remember(loaded, cover) { if (loaded.cover != null && cover == null) loaded.copy(cover = null) else loaded }
    // 일간·주간·월간·연간 모두 이미지부터 보여 준다(사용자 결정). 텍스트는 보고 있는 동안만 기억한다.
    var view by rememberSaveable { mutableStateOf(ResultView.IMAGE) }
    // 옵션은 지난번에 고른 대로 시작하고, 고칠 때마다 저장한다(새로 만들기·앱을 껐다 켜도 유지).
    val singleDay = result.dates.isSingleDay
    var saved by remember { mutableStateOf(platform.options.loadRankingOptions()) }
    // 고친 옵션은 잠깐 모았다가 화면 밖 스레드에서 한 번에 쓴다(Windows는 값마다 레지스트리에 바로 써서 입력이 버벅인다).
    // 순위 칸은 지우는 중간값("10"→"1")이 남지 않게 손을 멈춘 뒤의 값을, 비었거나 0이면 화면처럼 기본값을 쓴다.
    var changed by remember { mutableStateOf(false) }
    fun keep(options: RankingOptions) {
        saved = options
        changed = true
    }
    var topText by rememberSaveable { mutableStateOf(saved.top.toString()) }
    // 주·달·해만: 끄면 기간 총합, 켜면 하루 평균. 텍스트·이미지 공통.
    var perDay by rememberSaveable { mutableStateOf(saved.perDay) }
    // 하루짜리만 타임라인이 있다.
    var timeline by rememberSaveable { mutableStateOf(saved.timeline) }
    // 결과에 넣을 순서 기준. 기본은 시간·글·댓글이지만 주·달·해는 시간순을 끈다(기간 합계 활동시간은 잘 안 쓴다). 하나는 늘 남긴다.
    // 이 결과에 없는 기준(댓글을 건너뛰면 댓글 기준)은 빼고, 그러다 다 빠지면 기본 기준.
    var sorts by rememberSaveable { mutableStateOf(
        saved.sorts(singleDay).filter(result.availableSorts::contains)
            .ifEmpty { defaultSorts(singleDay, result.availableSorts) }) }
    // 순위에 넣을 사람이 없어도(모두 ㅇㅇ 유동) 갤 전체 인기글·키워드는 볼 수 있다.
    val noUsers = result.byTime.isEmpty()
    // 대문은 머리 장식이라 그것만 있으면 보여 줄 게 없는 것과 같다.
    val empty = noUsers && result.availableExtras.none { it != RankingExtra.COVER }
    // 갤 요약·부문별 1위·인기글·키워드. 기본은 요약·1위만(인기글·키워드는 길어 꺼 둔다). 다 꺼도 된다.
    // 순위가 비면 보여 줄 게 그것뿐이라 있는 것을 모두 켠다(저장하지 않는다).
    var extras by rememberSaveable { mutableStateOf(
        if (noUsers) result.availableExtras else result.availableExtras.filter(saved.extras::contains)) }
    val toSave = saved.copy(top = rankCountToSave(topText))
    LaunchedEffect(toSave, changed) {
        if (!changed) return@LaunchedEffect
        delay(OPTIONS_SAVE_DELAY_MS)
        withContext(deleteEngineDispatcher) { platform.options.saveRankingOptions(toSave) }
    }
    // 멈추기 전에 화면을 떠나면(새로 만들기 등) 그 자리에서 마저 쓴다.
    val latestSave by rememberUpdatedState(if (changed) toSave else null)
    DisposableEffect(Unit) {
        onDispose { latestSave?.let { options -> CoroutineScope(deleteEngineDispatcher).launch { platform.options.saveRankingOptions(options) } } }
    }
    var sheet by remember { mutableStateOf<ResultSheet?>(null) }
    var showLarge by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var savePercent by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<ResultNote?>(null) }
    val clipboard = LocalClipboardManager.current
    val measurer = rememberTextMeasurer()
    // 글자 재기(TextMeasurer)는 두 스레드가 같이 쓰면 글꼴 엔진이 죽는다. 미리보기·크게 보기·저장이 하나씩 그리게 한다.
    val renderLock = remember { Mutex() }
    val scope = rememberCoroutineScope()
    val period = !result.dates.isSingleDay
    // 집계는 모든 사람을 해 두고, 몇 위까지 보일지는 여기서 자른다. 비우거나 0이면 기본값.
    val topN = (topText.toIntOrNull()?.takeIf { it > 0 } ?: DEFAULT_TOP).coerceAtMost(result.byTime.size.coerceAtLeast(1))
    // 카드 보조 줄의 "N위"는 보이는 값 기준(하루 평균이면 반올림한 값)으로 다시 매긴다. 순위 수로 자르기 전에 매겨야 잘린 사람까지 바르게 센다.
    val shown = remember(result, topN, perDay) { result.withShownRanks(perDay).top(topN) }
    // 텍스트는 늘 순위마다 그 지표만 적는다(시간순엔 시간, 글순엔 글 수, 댓글순엔 댓글 수).
    val text = remember(shown, perDay, sorts, extras) { shown.toText(perDay = perDay, metricOnly = true, sorts = sorts, extras = extras) }
    val icons = remember(result) { result.icons.mapNotNull { (url, bytes) -> platform.decodeIcon(bytes)?.let { url to it } }.toMap() }
    // 순위 수와 상관없이 집계된 모든 고닉·반고닉. 유동은 방명록을 받을 수 없어 뺀다.
    val guestbookIds = remember(result) { result.guestbookIds() }
    // 댓글을 건너뛴 결과는 활동을 반쪽만 알아 타임라인을 그리지 않는다.
    // 타임라인은 시간순 묶음에만 들어가 시간순을 안 고르면 옵션도 숨긴다.
    val hasTimeline = view == ResultView.IMAGE && !period && !result.commentsSkipped && RankingSort.TIME in sorts

    // 미리보기는 앞부분만 그린다. 옵션을 바꿔도 새 그림이 나올 때까지 이전 그림을 그대로 둔다. 비우면 높이가 줄어 화면이 위로 튄다.
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var previewCut by remember { mutableStateOf(false) }
    var imagePages by remember { mutableStateOf(1) }
    var rendering by remember { mutableStateOf(false) }
    // 미리보기 상자가 처음 보여 줄 자리(그림 높이 대비). 첫 순위 묶음이라 1~3위가 바로 보인다.
    var previewStart by remember { mutableStateOf(0f) }
    if (view == ResultView.IMAGE && !empty) LaunchedEffect(shown, timeline, perDay, sorts, extras) {
        rendering = true
        val (image, bitmap) = renderLock.withLock { withContext(Dispatchers.Default) {
            RankingImage(shown, measurer, platform.rankingFont, icons, cover = cover, timeline = timeline, perDay = perDay, sorts = sorts, extras = extras).let { it to it.preview() }
        } }
        previewStart = image.rankStartRow.toFloat() / bitmap.height
        preview = bitmap
        previewCut = image.previewCut
        imagePages = image.pageCount
        rendering = false
    }

    // 마지막으로 저장에 성공한 모양. 같은 모양이면 "저장하고 갤로 가기"가 다시 저장하지 않는다(같은 그림이 두 장 생기지 않게).
    var lastSavedKey by remember(result) { mutableStateOf<Any?>(null) }

    /** [onSaved]가 있으면 저장에 성공한 뒤 부른다("갤에 올리기"). */
    fun saveImages(onSaved: (() -> Unit)? = null) {
        saving = true
        savePercent = 0
        message = null
        // 저장 도중 옵션을 바꿔도 누른 순간의 모양으로 나오게 고정한다. 배치(키워드 구름 등)는 화면을 멈추지 않게 밖에서 잰다.
        val (timeline, perDay, sorts, extras) = SaveOptions(timeline, perDay, sorts, extras)
        val key = listOf(shown, timeline, perDay, sorts, extras, cover)
        val stamp = result.dates.start.toString().replace("-", "")
        // 기준·함께 넣기를 달리해 저장해도 서로 덮어쓰지 않게 이름에 넣는다.
        val name = rankingImageName("갤창랭킹_${result.gallery.id}_${result.period.label}_${stamp}_" +
            (sorts.map { it.label } + extras.map { it.label }).joinToString("_") { it.replace(" ", "") })
        scope.launch {
            var pages = 1
            message = runCatching {
                // 화면을 떠나 이 scope가 취소돼도 나눈 장을 끝까지 저장한다(취소되면 앞 장만 남는다).
                val saved = withContext(NonCancellable) { renderLock.withLock {
                    val image = withContext(Dispatchers.Default) {
                        RankingImage(shown, measurer, platform.rankingFont, icons, cover = cover, timeline = timeline, perDay = perDay, sorts = sorts, extras = extras)
                    }
                    pages = image.pageCount
                    (0 until pages).map { page ->
                        val part = if (pages > 1) "_${page + 1}" else ""
                        platform.saveRankingImage("$name$part.png", image, page) { savePercent = (page * 100 + it) / pages }
                    }.last()
                } }
                val savedNote = if (pages > 1) "디시에 올릴 수 있게 ${pages}장으로 나눴어요. $saved" else saved
                ResultNote(if (onSaved != null) "$savedNote. 글쓰기에서 첨부해 주세요" else savedNote)
            }.getOrElse { ResultNote("이미지를 저장하지 못했어요. 다시 시도해 주세요", failed = true) }
            saving = false
            if (message?.failed == false) lastSavedKey = key
            // 저장 중 화면을 떠났으면(새로 만들기 등) 글쓰기를 열지 않는다.
            if (isActive && message?.failed == false) onSaved?.invoke()
        }
    }

    // 갤에 올리기: 지금 보는 모양을 먼저 저장(이미지)하거나 복사(텍스트)한 뒤 그 갤 글쓰기로 간다.
    val openGalleryWrite = rememberRankingWriteOpener()
    val uploadToGallery: () -> Unit = {
        when (view) {
            ResultView.IMAGE -> {
                val goToGallery = {
                    platform.showSavedImages()
                    openGalleryWrite(result.gallery)
                }
                if (lastSavedKey == listOf(shown, timeline, perDay, sorts, extras, cover)) {
                    message = ResultNote("방금 저장한 이미지를 글쓰기에서 첨부해 주세요")
                    goToGallery()
                } else saveImages(goToGallery)
            }
            ResultView.TEXT -> {
                if (clipboard.trySetText(text)) {
                    message = ResultNote("복사했어요. 글쓰기에 붙여 넣어 주세요")
                    openGalleryWrite(result.gallery)
                } else message = ResultNote(TEXT_TOO_LONG_TO_COPY, failed = true)
            }
        }
    }

    val imageActionLabel = if (saving) "저장 중… $savePercent%" else if (imagePages > 1) "이미지 ${imagePages}장 저장" else "이미지 저장"
    // 결과 화면과 크게 보기 창이 같이 쓰는 주 버튼.
    val (actionLabel, action) = when (view) {
        ResultView.IMAGE -> imageActionLabel to { saveImages() }
        ResultView.TEXT -> "텍스트 복사" to {
            message = if (clipboard.trySetText(text)) ResultNote("복사했어요. 붙여 넣어 확인해 주세요") else ResultNote(TEXT_TOO_LONG_TO_COPY, failed = true)
        }
    }

    // 만든 결과는 저장하지 않으면 사라지니, 새로 만들기 전에 한 번 묻는다. 빈 결과는 잃을 게 없어 바로 넘어간다.
    var confirmNew by remember { mutableStateOf(false) }
    // 제목·집계 수는 미리보기 안에 이미 있어 날짜와 갤 이름만 둔다. 이미지가 곧 카드라 흰 카드에 다시 담지 않는다.
    // '새로 만들기'는 반고닉 글 찾기의 '새로 찾기'와 같은 자리(머리 오른쪽 위)에 둔다.
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(headerDate(result), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                autoSize = TextAutoSize.StepBased(minFontSize = 13.sp, maxFontSize = MaterialTheme.typography.titleLarge.fontSize))
            Text(result.gallery.name, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SoftButton("새로 만들기", { if (empty) onNew() else confirmNew = true }, Modifier.heightIn(min = 48.dp), compact = true)
    }
    if (noUsers) {
        Spacer(Modifier.height(16.dp))
        // 아래에 볼 것(인기글·키워드)이 있으면 자리를 넓게 차지하지 않는다.
        StateCard(uiColors, Icons.Outlined.Info, Color.Unspecified, "이 기간에 쓴 글이 없거나 모두 기본 닉(ㅇㅇ) 유동이 쓴 글이에요",
            if (empty) null else "인기글·키워드는 볼 수 있어요", if (empty) with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.height * 0.45f).toDp() }.coerceIn(140.dp, 320.dp) else 0.dp)
    }
    if (!empty) {
        if (result.commentsMissing) Text("일부 댓글을 받지 못해 댓글 수가 실제보다 적을 수 있어요".keepWords(),
            style = MaterialTheme.typography.bodySmall, color = uiColors.warningText, modifier = Modifier.padding(start = 4.dp, top = 8.dp))

        Spacer(Modifier.height(12.dp))
        Segments(ResultView.entries, view, { it.label }, uiColors) { view = it; message = null }
        Spacer(Modifier.height(12.dp))
        PreviewBox(uiColors, image = view == ResultView.IMAGE, onOpen = if (view == ResultView.TEXT || preview != null) { { showLarge = true } } else null,
            start = if (view == ResultView.IMAGE) previewStart else 0f, startKey = if (view == ResultView.IMAGE) preview else view) {
            when (view) {
                ResultView.IMAGE -> {
                    val image = preview
                    if (image == null) Box(Modifier.fillMaxWidth().heightIn(min = 200.dp), contentAlignment = Alignment.Center) {
                        BusyIndicator(color = uiColors.primary)
                    } else Box(contentAlignment = Alignment.Center) {
                        Image(image, contentDescription = "이미지 미리보기", contentScale = ContentScale.FillWidth,
                            alpha = if (rendering) 0.5f else 1f, modifier = Modifier.widthIn(max = PREVIEW_MAX_WIDTH).fillMaxWidth())
                        if (rendering) BusyIndicator(color = uiColors.primary)
                    }
                }
                ResultView.TEXT -> Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(20.dp))
            }
        }
        // 미리보기 위를 덮지 않게 안내는 상자 밖 아래에 작게 둔다.
        val caption = when {
            view == ResultView.TEXT -> "눌러서 전체 보기 · 복사하면 다 들어가요"
            preview == null -> null
            // 상자가 첫 순위부터 보여 주면 그렇다고 알린다(머리·갤 요약은 크게 보기에서).
            previewCut && previewStart > 0f -> "순위부터 미리보기 · 눌러서 크게 보기"
            previewCut -> "앞부분 미리보기 · 눌러서 크게 보기"
            else -> "눌러서 크게 보기"
        }
        caption?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        }
        Spacer(Modifier.height(16.dp))

        // 옵션은 한 줄씩. 순위는 줄 안에서 바로 바꾸고, 기준·함께 넣기는 '지금 값 ›'을 눌러 시트에서 고친다.
        // 시트와 같은 순서: 순위 앞·뒤에 넣을 것 · 순위 안에.
        // 기준 줄처럼 셋까지만 적어 좁은 폭에서 말줄임으로 잘리지 않게 한다.
        val extrasLabels = extras.filter { view == ResultView.IMAGE || it != RankingExtra.COVER }.map { it.label } +
            listOfNotNull("타임라인".takeIf { hasTimeline && timeline })
        val extrasSummary = when {
            extrasLabels.isNotEmpty() -> sortSummary(extrasLabels)
            result.availableExtras.any { view == ResultView.IMAGE || it != RankingExtra.COVER } -> "없음"
            else -> null
        }
        AppCard(uiColors, padding = 0.dp) {
            Spacer(Modifier.height(8.dp))
            if (!noUsers) {
                // 순위는 집계된 사람 수까지만 늘릴 수 있다.
                OptionLine("순위", "집계된 ${grouped(result.byTime.size.toLong())}명까지", uiColors) {
                    RankStepper(topText, topN, max = result.byTime.size, uiColors) {
                        topText = it
                        changed = true
                    }
                }
                SummaryRow("기준", sortSummary(sorts.map { it.label }), uiColors) { sheet = ResultSheet.SORTS }
                if (result.commentsSkipped) Text("댓글을 건너뛰어 댓글이 필요한 기준은 빠졌어요", style = MaterialTheme.typography.bodySmall,
                    color = uiColors.textSecondary, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
            }
            // 기간 결과의 숫자를 기간 전체 합으로 볼지 하루 평균으로 볼지. 꾸밈이 아니라 세는 방식이라 따로 둔다.
            if (period) OptionLine("값 보기", null, uiColors) {
                Segments(listOf(false, true), perDay, { if (it) "하루 평균" else "기간 합계" }, uiColors, Modifier.width(168.dp)) { perDay = it; keep(saved.copy(perDay = it)) }
            }
            if (extrasSummary != null) SummaryRow("함께 넣기", extrasSummary, uiColors) {
                sheet = ResultSheet.EXTRAS
            }
            Spacer(Modifier.height(8.dp))
        }

        // 저장·갤로 가기는 미리보기가 길어도 늘 보이게 탭 바 위에 한 줄로 고정한다(오른쪽이 주 버튼).
        // 결과 문구는 버튼 위에 둔다: 문구가 떠도 버튼이 다른 탭의 고정 주 버튼처럼 맨 아래에 붙게(사용자 2026-12-09).
        PinnedBottomBar {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                message?.let {
                    Text(it.text, style = MaterialTheme.typography.bodySmall, color = it.color(uiColors),
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Polite })
                }
                // 큰 글씨에서 왼쪽 이름이 두 줄이 되어도 두 버튼 높이를 맞춘다.
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // 두 이름이 좁은 폰에서 한 줄에 들게 옆 여백을 줄인 공통 버튼 모양.
                    Button(
                        onClick = uploadToGallery,
                        enabled = !saving,
                        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f),
                            contentColor = MaterialTheme.colorScheme.onSurface),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        // 저장(복사)이 먼저라는 걸 이름에 담는다.
                        Text((if (view == ResultView.IMAGE) "저장하고 갤로 가기" else "복사하고 갤로 가기").keepWords(), maxLines = 2,
                            style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    }
                    Button(
                        onClick = action,
                        enabled = !saving,
                        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp),
                        shape = MaterialTheme.shapes.medium,
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) { Text(actionLabel, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                }
            }
        }
        // 결과를 다듬는 옵션과 다른 일이라 따로 묶는다.
        Spacer(Modifier.height(10.dp))
        AppCard(uiColors, padding = 0.dp) {
            Spacer(Modifier.height(8.dp))
            if (guestbookIds.isNotEmpty() && onSendGuestbook != null) AppRow(uiColors,
                if (guestbookSending) "방명록을 보내는 중이에요. 끝나면 넣을 수 있어요" else "방명록 받는 사람에 넣기 (${grouped(guestbookIds.size.toLong())}명)",
                icon = Icons.Outlined.PersonAdd, titleColor = if (guestbookSending) uiColors.textSecondary else Color.Unspecified,
                onClick = { onSendGuestbook(guestbookIds) }.takeIf { !guestbookSending })
            AppRow(uiColors, "어떻게 셌나요?", icon = Icons.Outlined.Info, onClick = { sheet = ResultSheet.RULES })
            Spacer(Modifier.height(8.dp))
        }
    }

    val closeSheet = { sheet = null }
    when (sheet) {
        ResultSheet.SORTS -> OptionSheet(uiColors, "기준",
            "여러 개 고르면 이 목록 순서대로 들어가요", closeSheet, doneLabel = "완료 · ${sorts.size}개") {
            // 모두 보여 주되, 이 결과에 없는 기준(댓글을 건너뛰면 댓글이 필요한 기준)은 고를 수 없게 흐리게 둔다. 마지막 하나는 끌 수 없다.
            // 비슷한 기준끼리 묶어 나란히 둔다(예: 총 받은 댓글 옆에 글 1개당 받은 댓글).
            fun pickSorts(next: List<RankingSort>) {
                sorts = next
                keep(saved.withSorts(singleDay, mergeChoice(saved.sorts(singleDay), next, result.availableSorts, RankingSort.entries)))
            }
            val defaults = defaultSorts(singleDay, result.availableSorts)
            SheetQuickPicks(uiColors,
                onAll = { pickSorts(result.availableSorts) }.takeIf { sorts != result.availableSorts },
                onDefault = { pickSorts(defaults) }.takeIf { sorts != defaults })
            RankingSort.entries.groupBy { it.group }.forEach { (title, group) ->
                // 모두 고를 수 없는 묶음은 이름도 흐리게.
                SheetGroupTitle(title, uiColors, enabled = group.any(result.availableSorts::contains))
                // 이름이 짧아 칩으로 늘어놓는다: 시트를 밀지 않고 모든 기준과 순서가 보인다.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.forEach { sort ->
                        PickChip(sort.label, sort in sorts, sort in result.availableSorts, uiColors) { on ->
                            if (on || sorts.size > 1) pickSorts(result.availableSorts.filter { if (it == sort) on else it in sorts })
                        }
                    }
                }
            }
            SortSheetNotes(sortSheetNotes(result.availableSorts, result.commentsSkipped), uiColors)
        }
        ResultSheet.EXTRAS -> OptionSheet(uiColors, "함께 넣기", "완료하면 미리보기에 보여요", closeSheet) {
            // 켜고 끄기만 있다: 오른쪽 동그라미 체크.
            // 대문(머리)·요약은 순위 앞, 부문별 1위·인기글·키워드는 순위 뒤에 붙는다(순위가 빨리 나오게). 다 꺼도 된다.
            // 대문은 이미지에만 들어가 텍스트로 볼 때는 숨긴다. 전체 선택·기본으로도 숨긴 대문은 그대로 둔다.
            val offered = result.availableExtras.filter { view == ResultView.IMAGE || it != RankingExtra.COVER }
            fun pickExtras(next: List<RankingExtra>, nextTimeline: Boolean = timeline) {
                extras = next
                var options = saved
                if (!noUsers) options = options.copy(extras = mergeChoice(saved.extras, next, result.availableExtras, RankingExtra.entries))
                if (hasTimeline) { timeline = nextTimeline; options = options.copy(timeline = nextTimeline) }
                if (options != saved) keep(options)
            }
            val allExtras = mergeChoice(extras, RankingExtra.entries, offered, result.availableExtras)
            val defaultExtras = mergeChoice(extras, RankingOptions().extras, offered, result.availableExtras)
            val defaultTimeline = RankingOptions().timeline
            SheetQuickPicks(uiColors,
                onAll = { pickExtras(allExtras, true) }.takeIf { extras != allExtras || (hasTimeline && !timeline) },
                onDefault = { pickExtras(defaultExtras, defaultTimeline) }
                    .takeIf { extras != defaultExtras || (hasTimeline && timeline != defaultTimeline) })
            val before = setOf(RankingExtra.COVER, RankingExtra.SUMMARY)
            listOf("순위 앞에" to offered.filter { it in before }, "순위 뒤에" to offered.filterNot { it in before })
                .forEach { (title, group) ->
                    if (group.isEmpty()) return@forEach
                    SheetGroupTitle(title, uiColors)
                    group.forEach { extra ->
                        CheckRow(extra.label, extraHint(extra), extra in extras, true, uiColors) { on ->
                            pickExtras(result.availableExtras.filter { if (it == extra) on else it in extras })
                        }
                    }
                }
            if (hasTimeline) {
                SheetGroupTitle("순위 안에", uiColors)
                CheckRow("타임라인", "활동시간 순위에 활동 시간대를 막대로", timeline, true, uiColors) { pickExtras(extras, it) }
            }
        }
        // 결과를 보는 사람이 "나는 왜 없지?"를 바로 풀 수 있게 이 결과에 해당하는 것만 묶음별로 보여 준다.
        ResultSheet.RULES -> OptionSheet(uiColors, "집계 기준", "이 결과를 센 방법이에요", closeSheet, doneLabel = "확인") {
            result.countingRules().forEach { (group, rules) ->
                SheetGroupTitle(group, uiColors)
                RuleGroup(rules, uiColors)
            }
        }
        null -> Unit
    }

    // 크게 보기: 1~3위·내 닉까지 보이게 첫 장을 길게(최대 LARGE_PREVIEW_ROWS줄) 따로 그린다. 그리는 동안은 작은 미리보기를 흐리게 둔다.
    // 닫으면 버려 메모리를 돌려준다. 텍스트는 전체를 그대로 보여 준다.
    var largeStrips by remember { mutableStateOf<List<ImageBitmap>?>(null) }
    var largeCut by remember { mutableStateOf(false) }
    if (showLarge && view == ResultView.IMAGE) LaunchedEffect(shown, timeline, perDay, sorts, extras) {
        val (strips, cut) = renderLock.withLock { withContext(Dispatchers.Default) {
            RankingImage(shown, measurer, platform.rankingFont, icons, cover = cover, timeline = timeline, perDay = perDay, sorts = sorts, extras = extras)
                .let { it.previewStrips(LARGE_PREVIEW_ROWS) to it.cutAt(LARGE_PREVIEW_ROWS) }
        } }
        largeStrips = strips
        largeCut = cut
    }
    val closeLarge = { showLarge = false; largeStrips = null }
    val small = preview
    if (showLarge && (view == ResultView.TEXT || small != null)) Dialog(onDismissRequest = closeLarge, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // 짧은 그림이면 창도 그만큼만 커져 아래에 빈 띠가 남지 않는다.
        Box(Modifier.fillMaxWidth(0.94f).fillMaxHeight(0.92f), contentAlignment = Alignment.Center) {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = uiColors.card) { Column {
                // 제목은 본문 시작선에 맞춘다.
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (view == ResultView.TEXT) "전체 텍스트" else "미리보기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = closeLarge) { Icon(Icons.Filled.Close, contentDescription = "닫기") }
                }
                // 아래가 더 있으면 버튼 위를 흐리게 해 알린다.
                val largeScroll = rememberScrollState()
                Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                Column(Modifier.fillMaxWidth().verticalScroll(largeScroll)
                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val strips = largeStrips
                    if (view == ResultView.TEXT || small == null) {
                        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth())
                    } else Box(Modifier.widthIn(max = 720.dp).fillMaxWidth().clip(MaterialTheme.shapes.small), contentAlignment = Alignment.TopCenter) {
                        if (strips == null) {
                            Image(small, contentDescription = "이미지 미리보기 크게", contentScale = ContentScale.FillWidth,
                                alpha = 0.5f, modifier = Modifier.fillMaxWidth())
                            BusyIndicator(color = uiColors.primary, modifier = Modifier.padding(top = 120.dp))
                        } else Column {
                            strips.forEach { strip ->
                                Image(strip, contentDescription = null, contentScale = ContentScale.FillWidth, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                    // 끝 표시: 그림이 끝났는지(또는 여기서 잘랐는지) 알 수 있게 여백을 두고 한 줄 적는다.
                    if (view == ResultView.IMAGE && strips != null) Text(if (largeCut) "여기까지 보여요. 저장하면 전체가 나와요" else "이미지 끝",
                        style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp))
                }
                if (largeScroll.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp).widthIn(max = 720.dp).fillMaxWidth().height(36.dp)
                    .background(Brush.verticalGradient((if (view == ResultView.IMAGE) RankingImageBackground else uiColors.card).let { listOf(it.copy(alpha = 0f), it) })))
                }
                // 크게 보고 바로 저장·복사할 수 있게. 지금 옵션으로 하고 결과 문구는 결과 화면과 같이 쓴다.
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    PrimaryButton(actionLabel, action, Modifier.fillMaxWidth(), enabled = !saving)
                    message?.let {
                        Text(it.text, style = MaterialTheme.typography.bodySmall, color = it.color(uiColors), textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite })
                    }
                }
            } }
        }
    }

    if (confirmNew) AlertDialog(
        onDismissRequest = { confirmNew = false },
        title = { Text("새로 만들까요?") },
        text = { Text("지금 결과는 사라져요. 필요하면 먼저 저장하거나 복사해 두세요.".keepWords()) },
        // 결과를 버리는 확인이라 반고닉 글 찾기의 '새로 찾기'와 같은 경고색을 쓴다.
        confirmButton = { DialogButtons("새로 만들기", { confirmNew = false; onNew() }, "취소", { confirmNew = false }, danger = true) }
    )
}

/**
 * 미리보기 상자. [PREVIEW_MAX_HEIGHT]까지만 보이고, 아래가 더 있으면 흐려지게 해 알린다. [onOpen]이 있으면 눌러 크게 본다.
 * 안에서 따로 밀리지 않는다: 상자 위에서 밀면 화면 전체가 밀린다(스크롤 안의 스크롤은 손가락이 갇힌다). 전체는 크게 보기에서.
 * [startKey]가 바뀔 때마다 내용 높이의 [start] 비율 자리를 보여 준다.
 */
@Composable
private fun PreviewBox(uiColors: UiColors, image: Boolean, onOpen: (() -> Unit)?, start: Float, startKey: Any?, content: @Composable () -> Unit) {
    // 순위 이미지는 테마와 상관없이 어두운 바탕이라 끝도 그 색으로 흐린다.
    val fade = if (image) RankingImageBackground else uiColors.card
    val scroll = rememberScrollState()
    var contentHeight by remember { mutableStateOf(0) }
    val startPx = (contentHeight * start).toInt()
    // 시작 자리 아래로 그림이 상자 높이만큼 남지 않으면 상자를 그만큼 줄인다(끝까지 밀어도 앞 구역 끝이 위에 걸치지 않게).
    val maxHeight = if (startPx > 0) with(LocalDensity.current) { minOf(PREVIEW_MAX_HEIGHT, (contentHeight - startPx).toDp()) }
        else PREVIEW_MAX_HEIGHT
    LaunchedEffect(startKey, contentHeight, scroll.maxValue) { if (contentHeight > 0) scroll.scrollTo(startPx) }
    // 얇은 테두리: 다크에서 어두운 이미지가 화면 바탕과 섞이지 않게.
    Box(Modifier.fillMaxWidth().heightIn(max = maxHeight).clip(MaterialTheme.shapes.medium).background(uiColors.card)
        .border(1.dp, uiColors.outline.copy(alpha = 0.5f), MaterialTheme.shapes.medium)
        .then(if (onOpen != null) Modifier.clickable(onClickLabel = "미리보기 크게 보기", onClick = onOpen) else Modifier)) {
        // 넓은 창에서도 이미지를 키우지 않고 가운데 둔다(흐려지지 않게).
        Column(Modifier.fillMaxWidth().verticalScroll(scroll, enabled = false).onSizeChanged { contentHeight = it.height },
            horizontalAlignment = Alignment.CenterHorizontally) { content() }
        if (scroll.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).widthIn(max = if (image) PREVIEW_MAX_WIDTH else Dp.Infinity).fillMaxWidth().height(36.dp)
            .background(Brush.verticalGradient(listOf(fade.copy(alpha = 0f), fade))))
    }
}

/** 옵션 요약 한 줄: 왼쪽 이름, 오른쪽 지금 값과 ›. 줄 전체를 누르면 시트가 열린다. */
@Composable
private fun SummaryRow(title: String, value: String, uiColors: UiColors, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "$title 바꾸기", role = Role.Button, onClick = onClick)
        .heightIn(min = 56.dp).padding(start = 20.dp, end = 12.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        // 큰 글씨에서 '외 N개'가 말줄임에 가리지 않게 두 줄까지 어절 단위로 내린다.
        Text(value.keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary, maxLines = 2,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f).padding(start = 12.dp))
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = uiColors.textSecondary)
    }
}

/** 옵션 한 줄: 왼쪽 이름(아래에 흐린 보조 글자), 오른쪽에 바로 바꾸는 조작. */
@Composable
private fun OptionLine(title: String, hint: String?, uiColors: UiColors, control: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        // 좁은 폭(360dp)에서 안내가 오른쪽 버튼을 밀어내지 않게 남는 폭 안에서 어절 단위로 줄을 바꾼다.
        Column(Modifier.weight(1f)) {
            Text(title.keepWords(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            if (hint != null) Text(hint.keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        }
        control()
    }
}

/** 옵션을 고치는 시트. 고친 값은 바로 반영되고 완료는 닫기만 한다. 끌기는 다른 시트처럼 끈다(sheetHeight 설명). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptionSheet(uiColors: UiColors, title: String, subtitle: String, onClose: () -> Unit, doneLabel: String = "완료",
                        content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        sheetGesturesEnabled = false, dragHandle = SheetTopSpacer, containerColor = uiColors.card) {
        OptionSheetContent(uiColors, title, subtitle, onClose, doneLabel, content)
    }
}

@Composable
internal fun OptionSheetContent(uiColors: UiColors, title: String, subtitle: String, onClose: () -> Unit, doneLabel: String, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
        Column(Modifier.padding(horizontal = 20.dp)) { SheetHeader(title, subtitle.keepWords(), onClose) }
        // 아래에 더 있으면 끝을 흐려 알린다(공용 SheetLayout과 같은 모양, 짧은 시트는 내용만큼만 크다).
        val scroll = rememberScrollState()
        Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = 20.dp, vertical = 8.dp), content = content)
            if (scroll.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(36.dp)
                .background(Brush.verticalGradient(listOf(uiColors.card.copy(alpha = 0f), uiColors.card))))
        }
        // 공통 SheetDoneBar와 같은 모양에 버튼 글자만 바꿀 수 있게(기준 시트는 고른 개수를 함께 보여 준다).
        PrimaryButton(doneLabel, onClose, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp))
    }

/** 시트 맨 위 '전체 선택'·'기본으로'. 눌러도 바뀌는 게 없으면(null) 흐리게 둔다(사라지면 줄이 들썩여서). 글자 끝을 본문 끝에 맞춘다. */
@Composable
internal fun SheetQuickPicks(uiColors: UiColors, onAll: (() -> Unit)?, onDefault: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().offset(x = 12.dp), horizontalArrangement = Arrangement.End) {
        listOf("전체 선택" to onAll, "기본으로" to onDefault).forEach { (label, onClick) ->
            TextButton(onClick = { onClick?.invoke() }, enabled = onClick != null) {
                Text(label, color = if (onClick != null) uiColors.primary else Color.Unspecified)
            }
        }
    }
}

/** 기준 칩 아래 설명들. 칩과 떨어뜨리고 설명끼리도 띄워 한 덩어리로 뭉치지 않게. */
@Composable
internal fun SortSheetNotes(notes: List<String>, uiColors: UiColors) =
    Column(Modifier.padding(top = 24.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        notes.forEach { Text(it.keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary) }
    }

/** 한 묶음의 규칙들을 옅은 판에 모아 묶음끼리 갈라 보인다. */
@Composable
internal fun RuleGroup(rules: List<Pair<String, String>>, uiColors: UiColors) =
    Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp).clip(MaterialTheme.shapes.medium).background(uiColors.surfaceVariant).padding(horizontal = 16.dp, vertical = 6.dp)) {
        rules.forEach { (title, detail) -> RuleRow(title, detail, uiColors) }
    }

/** 집계 기준 한 줄: 무엇을(굵게) · 왜·어디서(회색). 누를 것이 없어 체크·화살표를 두지 않는다. */
@Composable
internal fun RuleRow(title: String, detail: String, uiColors: UiColors) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        Text(detail.keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
    }
}

/** "약 1시간 3분"이 줄 끝에서 갈라지지 않게 붙인다. */
private fun String.oneTime() = TOTAL_ETA_LEAD.let { if (startsWith(it)) it + removePrefix(it).replace(' ', '\u00A0') else this }
private const val TOTAL_ETA_LEAD = "다 끝나기까지 "

@Composable
internal fun SheetGroupTitle(text: String, uiColors: UiColors, enabled: Boolean = true) {
    Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = uiColors.textSecondary.copy(alpha = if (enabled) 1f else 0.38f),
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))
}

/** 켜고 끄는 칩. 체크 자리를 늘 두어 눌러도 옆 칩이 밀리지 않는다. 보이는 높이는 40dp, 누르는 곳은 48dp. */
@Composable
internal fun PickChip(title: String, checked: Boolean, enabled: Boolean, uiColors: UiColors, onChange: (Boolean) -> Unit) {
    val ink = MaterialTheme.colorScheme.onSurface
    val color = if (checked) uiColors.primary else if (enabled) ink else ink.copy(alpha = 0.38f)
    Box(Modifier.toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange).heightIn(min = 48.dp).padding(vertical = 4.dp),
        contentAlignment = Alignment.Center) {
        Row(Modifier.heightIn(min = 40.dp).clip(MaterialTheme.shapes.small).background(if (checked) uiColors.primary.copy(alpha = 0.12f) else if (enabled) uiColors.card else ink.copy(alpha = 0.03f))
            // 꺼진 칩은 누를 수 있다고 보이게 테두리를 두르고, 못 고르는 칩은 테두리 없이 흐리게.
            .border(1.dp, if (checked || !enabled) Color.Transparent else ink.copy(alpha = 0.2f), MaterialTheme.shapes.small)
            .padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            // 꺼진 칩에 흐린 체크를 두면 켜진 것으로 읽혀 빈 네모로 둔다(여러 개를 고르는 칩이라 동그라미가 아니다).
            Icon(if (checked) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank, contentDescription = null, tint = if (checked) color else ink.copy(alpha = if (enabled) 0.45f else 0.2f), modifier = Modifier.size(16.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = color)
        }
    }
}

/** 체크로 켜고 끄는 줄. 줄 전체를 눌러도 된다. [enabled]가 아니면 흐리게 두고 못 누른다. */
@Composable
internal fun CheckRow(title: String, hint: String?, checked: Boolean, enabled: Boolean, uiColors: UiColors, onChange: (Boolean) -> Unit) {
    val alpha = if (enabled) 1f else 0.38f
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
        .toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
        .heightIn(min = 52.dp).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = if (checked) FontWeight.SemiBold else null,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha))
            // 못 고르는 까닭은 읽혀야 하니 흐리게 하지 않는다(보조 회색 그대로, 대비 4.5:1 이상).
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        }
        PickMark(uiColors, checked, multiple = true)
    }
}

/** − 숫자 + . 숫자는 직접 고쳐 쓸 수도 있다. 버튼은 [RANK_STEPS] 단계로, 집계한 사람 수([max])에서 멈춘다. */
@Composable
private fun RankStepper(text: String, value: Int, max: Int, uiColors: UiColors, onChange: (String) -> Unit) {
    val previous = previousRankStep(value)
    val next = nextRankStep(value).coerceAtMost(max.coerceAtLeast(1))
    val focusManager = LocalFocusManager.current
    // 처음 그릴 때(포커스 없음)는 고치지 않는다. 저장해 둔 순위 수가 이번 결과의 인원보다 커도 옵션은 그대로 둔다.
    var focused by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { previous?.let { onChange(it.toString()) } }, enabled = previous != null) {
            Icon(Icons.Filled.Remove, contentDescription = previous?.let { "${it}위로 줄이기" } ?: "순위 줄이기")
        }
        BasicTextField(
            value = text,
            onValueChange = { onChange(it.filter(Char::isDigit).take(6)) },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(uiColors.primary),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
            // 흰 카드 안에서 고쳐 쓸 수 있는 칸으로 보이게 회색 바탕을 깐다.
            modifier = Modifier.onFocusChanged {
                if (focused && !it.isFocused) rankTextOnBlur(text, max).takeIf { fixed -> fixed != text }?.let(onChange)
                focused = it.isFocused
            }.width(52.dp).clip(MaterialTheme.shapes.small).background(uiColors.surfaceVariant).padding(vertical = 8.dp)
        )
        IconButton(onClick = { onChange(next.toString()) }, enabled = value < max) {
            Icon(Icons.Filled.Add, contentDescription = if (value < max) "${next}위로 늘리기" else "순위 늘리기")
        }
    }
}

private const val DAY_MILLIS = 86_400_000L

/** 달력 글자를 우리 어순으로: 달 이름은 "2026년 12월", 고른 날은 "12월 21일 (월)"(기본은 "12월 2026", "2026. 12. 21."). */
@OptIn(ExperimentalMaterial3Api::class)
private object KoreanDates : DatePickerFormatter {
    private fun Long.day() = LocalDate.fromEpochDays(floorDiv(DAY_MILLIS))
    override fun formatMonthYear(monthMillis: Long?, locale: CalendarLocale) = monthMillis?.day()?.let { "${it.year}년 ${it.month.number}월" }
    fun label(millis: Long?) = millis?.day()?.let { "${it.month.number}월 ${it.day}일 (${weekday(it)})" }
    override fun formatDate(dateMillis: Long?, locale: CalendarLocale, forContentDescription: Boolean) =
        label(dateMillis)?.let { (if (forContentDescription) "${dateMillis?.day()?.year}년 " else "") + it }
}

/** DatePicker는 UTC 자정 밀리초를 쓴다. 오늘보다 뒤의 날은 고를 수 없다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RankingDatePicker(uiColors: UiColors, initial: LocalDate, latest: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    fun LocalDate.millis() = toEpochDays() * DAY_MILLIS
    fun Long.date() = LocalDate.fromEpochDays(floorDiv(DAY_MILLIS))
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.millis(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = !utcTimeMillis.date().isAfter(latest)
            override fun isSelectableYear(year: Int) = year <= latest.year
        }
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        colors = DatePickerDefaults.colors(containerColor = uiColors.card),
        shape = MaterialTheme.shapes.large,
        // 창이 버튼 자리에 따로 여백을 두지 않아(오른쪽 6dp) 본문과 같은 시작선에 맞춘다.
        confirmButton = {
            // 낮은 화면에서 달력이 버튼 밑으로 비치지 않게 같은 바탕을 깐다.
            Box(Modifier.background(uiColors.card).padding(start = 24.dp, end = 18.dp, top = 8.dp, bottom = 12.dp)) {
                DialogButtons("고르기", { state.selectedDateMillis?.let { onPick(it.date()) } ?: onDismiss() }, "취소", onDismiss)
            }
        }
    ) {
        // 가로 폰처럼 낮은 화면에서는 달력이 잘리므로 스크롤한다(고르기·취소 버튼은 창이 늘 보이게 둔다).
        // 달력 칸 크기는 고정이라 글씨가 아주 크면 "30"이 "3"으로 잘려 틀린 날짜로 보인다. 달력 안만 1.3배까지로 둔다.
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f))) {
            DatePicker(state = state, dateFormatter = KoreanDates, colors = DatePickerDefaults.colors(containerColor = uiColors.card,
                dividerColor = Color.Transparent, selectedDayContainerColor = uiColors.primary, todayContentColor = uiColors.primary, todayDateBorderColor = Color.Transparent,
                selectedYearContainerColor = uiColors.primary, currentYearContentColor = uiColors.primary),
                title = null, headline = {
                    Text(KoreanDates.label(state.selectedDateMillis).orEmpty(), style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 24.dp, top = 24.dp))
                },
                showModeToggle = false, modifier = Modifier.verticalScroll(rememberScrollState()))
        }
    }
}

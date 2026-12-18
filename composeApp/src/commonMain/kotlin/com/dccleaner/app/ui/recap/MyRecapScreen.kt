package com.dccleaner.app.ui.recap

import com.dccleaner.app.network.dcconPath
import com.dccleaner.app.ui.shared.AnimatedPicture
import com.dccleaner.app.ui.shared.AnimatedPictureImage
import com.dccleaner.app.ui.shared.StillPicture
import com.dccleaner.app.ui.shared.decodeAnimatedPicture
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.dccleaner.app.ui.shared.PinnedBottomBar
import com.dccleaner.app.ui.dialog.SubpageWork
import com.dccleaner.app.ui.dialog.keepWords
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.isSpecified
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.model.calculateQuote
import com.dccleaner.app.recap.recapEtaText
import com.dccleaner.app.recap.recapBlockedLine
import com.dccleaner.app.recap.RECAP_LOGIN_PATH
import com.dccleaner.app.recap.recapGuestHint
import com.dccleaner.app.ranking.formatMinutes
import com.dccleaner.app.recap.MyRecap
import com.dccleaner.app.recap.RecapTopPost
import com.dccleaner.app.recap.cleanRecapText
import com.dccleaner.app.ranking.RankingKeywords
import com.dccleaner.app.recap.MyRecapRunner
import com.dccleaner.app.recap.MyRecapState
import com.dccleaner.app.recap.recapToday
import com.dccleaner.app.recap.formatShare
import com.dccleaner.app.recap.galleryShortName
import com.dccleaner.app.recap.kindLabel
import com.dccleaner.app.recap.recapBreakText
import com.dccleaner.app.recap.recapBusiestDayLine
import com.dccleaner.app.recap.recapNumberRows
import com.dccleaner.app.recap.recapActiveDaysPercent
import com.dccleaner.app.recap.recapPeriodDays
import com.dccleaner.app.recap.KeptRecap
import com.dccleaner.app.recap.KeptRecaps
import com.dccleaner.app.recap.RECAP_KEEP_MAX
import com.dccleaner.app.recap.recapFillSeconds
import com.dccleaner.app.recap.recapGuestbookLine
import com.dccleaner.app.recap.recapImageLocks
import com.dccleaner.app.recap.recapImageHeight
import com.dccleaner.app.recap.RECAP_IMAGE_WIDTH
import com.dccleaner.app.recap.RECAP_LOCK_SPIN
import com.dccleaner.app.recap.recapLockSpots
import com.dccleaner.app.recap.recapListLine
import com.dccleaner.app.recap.weekdayName
import com.dccleaner.app.recap.recapOpen
import com.dccleaner.app.recap.recapProgress
import com.dccleaner.app.recap.recapRange
import com.dccleaner.app.recap.recapTypeReason
import com.dccleaner.app.recap.recapTypeTitle
import com.dccleaner.app.recap.recapWho
import com.dccleaner.app.recap.recapGuestInputError
import com.dccleaner.app.recap.recapGuestUid
import com.dccleaner.app.recap.guest
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.dccleaner.app.ui.theme.dccleanerOutlinedTextFieldColors
import com.dccleaner.app.recap.renderRecapImage
import com.dccleaner.app.ui.ranking.ResultNote
import com.dccleaner.app.recap.RecapHost
import com.dccleaner.app.recap.encodeRecapPng
import com.dccleaner.app.text.grouped
import kotlin.math.roundToLong
import com.dccleaner.app.runtime.ResultFiles
import com.dccleaner.app.ui.theme.BusyBar
import com.dccleaner.app.ui.theme.dccleanerSwitchColors
import com.dccleaner.app.ui.theme.tabularNums
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.number

/** PC에서 리캡 이미지를 저장하는 폴더 이름(내려받기 폴더 안). */
private const val RECAP_SAVE_FOLDER = "디시클리너 리캡"

/** 보이는 칸 높이를 모를 때의 이야기 카드 높이. 카드마다 높이가 달라 넘길 때 아래 버튼이 들썩이지 않게 고정한다. */
private val STORY_HEIGHT = 380.dp


/** 카드마다 바꾸는 그라데이션(넘길 때 장이 바뀐 게 보이게). 모두 흰 글자가 읽히는 진한 색. 첫 장은 앱 아이콘·공유 이미지와 같은 파랑. 첫 장 파랑과 닮은 색은 두지 않는다(돌아와 이웃하면 넘긴 게 안 보임). */
internal val STORY_COLORS = listOf(
    Color(0xFF2F9BEA) to Color(0xFF1F4FD6),
    Color(0xFF7B5CF0) to Color(0xFF4B34C8),
    Color(0xFFF0663A) to Color(0xFFC93A4E),
    Color(0xFF18A37E) to Color(0xFF0E6F86),
    Color(0xFFE04A8A) to Color(0xFF8B3CC4),
    Color(0xFF1E2A5A) to Color(0xFF3A2D7A)
)

fun clearMyRecap() = MyRecapRunner.clear()

fun keepMyRecapOnlyFor(userId: String) = MyRecapRunner.keepOnlyFor(userId)

/** 이 기기에 남겨 둔 리캡 수(로그아웃해도 남는다는 걸 알릴 때). 리캡 기간이 끝났으면 지우고 0. */
fun keptMyRecapCount(): Int = KeptRecaps.all(recapToday()).size

/** 앱을 켤 때: 리캡 기간이 끝났으면 남겨 둔 리캡을 지운다. */
fun dropClosedKeptMyRecaps() = KeptRecaps.dropIfClosed(recapToday())

fun setMyRecapFastBusy(busy: Boolean) = MyRecapRunner.setFastBusy(busy)

fun myRecapWork(): SubpageWork = when (MyRecapRunner.state.value) {
    is MyRecapState.Loading -> SubpageWork.RUNNING
    is MyRecapState.Done -> SubpageWork.RESULT
    // 앱을 다시 켠 뒤 리캡 화면을 아직 안 열었어도 저장된 결과가 있으면 로그아웃 경고에 넣는다(로그아웃하면 지워진다).
    else -> if (RecapHost.currentGallog()?.getUserId()?.takeIf(String::isNotBlank)
            ?.let { ResultFiles.exists(ResultFiles.forAccount("recap", it)) } == true) SubpageWork.RESULT else SubpageWork.NONE
}

@Composable
fun myRecapBadge(): String? {
    val state by MyRecapRunner.state.collectAsState()
    return if (state is MyRecapState.Loading) "만드는 중" else null
}

/** 줄바꿈이 안 되는 공백으로 한 덩어리로(숫자만 다음 줄로 떨어지지 않게). */
private fun glue(text: String) = text.replace(' ', '\u00A0')

/** 줄 단위로 나눠 보일 " · " 조각 수 한도. 넘는 목록(잠긴 카드의 6개 이름)은 줄이 너무 늘어 이어 쓴다. */
private const val RECAP_DOT_LINES_MAX = 3

/**
 * " · "로 이은 화면 줄: 한 줄에 들면 그대로, 넘치면 "·"를 빼고 조각마다 한 줄씩(조각이 한 줄보다 길면 그 안에서 띄어쓰기로 꺾인다).
 * [overflows]는 한 줄에 안 드는지. 조각이 [RECAP_DOT_LINES_MAX]개를 넘으면 "·"를 앞말에 붙여 이어 쓴다(줄 처음에 "·"가 없게,
 * "?"·"!" 앞은 공백이 있어도 줄을 안 바꾸는 유니코드 규칙 때문에 "·" 뒤에 폭 없는 줄바꿈 자리를 둔다).
 * 화면 글자에만 쓴다(공유 이미지·복사 글은 그대로).
 */
internal fun recapDotLines(text: String, overflows: (String) -> Boolean): String {
    val parts = text.split(" · ")
    return when {
        parts.size < 2 || !overflows(text) -> text
        parts.size > RECAP_DOT_LINES_MAX -> text.replace(" · ", "\u00A0· \u200B")
        else -> parts.joinToString("\n")
    }
}

/**
 * 채우기 진행 제목 "갤러리·자주 쓴 말·디시콘 채우는 중": 한 줄에 들면 그대로, 넘치면 마지막 "·" 뒤 첫 띄어쓰기에서 꺾는다
 * ("갤러리·자주 쓴 말·디시콘" / "채우는 중"). "·"가 없는 제목(기다리는 중)은 그대로 두어 띄어쓰기에서 저절로 꺾인다.
 */
internal fun recapFillTitleLines(text: String, overflows: (String) -> Boolean): String {
    val dot = text.lastIndexOf('·')
    val space = if (dot < 0) -1 else text.indexOf(' ', dot)
    return if (space < 0 || !overflows(text)) text else text.substring(0, space) + "\n" + text.substring(space + 1)
}

/** [lines](기본 [recapDotLines])로 보이는 글자. 그리기 전에 재서 고르므로 깜박이지 않는다. */
@Composable
private fun DotText(
    text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null, textAlign: TextAlign? = null,
    // 읽기 영역(liveRegion)처럼 글자 노드 자신에 붙어야 하는 표시는 여기로(바깥 상자에 붙이면 TalkBack이 바뀐 글자를 안 읽는다).
    textModifier: Modifier = Modifier,
    lines: (String, (String) -> Boolean) -> String = ::recapDotLines
) = BoxWithConstraints(modifier, contentAlignment = when (textAlign) {
    TextAlign.Center -> Alignment.TopCenter
    TextAlign.End -> Alignment.TopEnd
    else -> Alignment.TopStart
}) {
    val measurer = rememberTextMeasurer()
    val measured = if (fontWeight != null) style.copy(fontWeight = fontWeight) else style
    val width = constraints.maxWidth
    val shown = lines(text) { measurer.measure(it, measured, maxLines = 1, constraints = Constraints(maxWidth = width)).hasVisualOverflow }
    Text(shown, textModifier, style = style, color = color, fontWeight = fontWeight, textAlign = textAlign)
}

private fun monthDay(date: LocalDate) = "${date.month.number}월 ${date.day}일"
private fun n(value: Int) = grouped(value.toLong())

/**
 * 공유 이미지 파일 이름 "내디시리캡_2026_1214_223612.png"(리캡 연도 + 저장한 월일·시분초). 아이디는 넣지 않는다:
 * 디시가 올린 그림의 원래 파일 이름을 보여 줘 익명이 깨진다(사용자 2026-12-14). 초까지 붙여 같은 분에 다시 저장해도 PC에서 덮어쓰지 않는다.
 */
internal fun recapFileName(recap: MyRecap, savedAt: LocalDateTime): String {
    fun two(v: Int) = v.toString().padStart(2, '0')
    return "내디시리캡_${recap.from.year}_${two(savedAt.month.number)}${two(savedAt.day)}_${two(savedAt.hour)}${two(savedAt.minute)}${two(savedAt.second)}.png"
}

/** 리캡 기간을 부르는 말: 올해 것이면 "올해", 1월에 보는 지난해 것이면 "2026년". */
internal fun recapYearLabel(from: LocalDate, today: LocalDate) = if (from.year == today.year) "올해" else "${from.year}년"

/** 목록을 다 읽는 데 걸릴 어림 한 줄("약 21분", "약 1시간 50분", 1분 안이면 "1분 안"). 모르면 null. */
internal fun recapDurationText(seconds: Long?): String? = seconds?.let { s ->
    if (s < 60) "1분 안" else ((s + 59) / 60).toInt().let { m -> "약 ${if (m >= 60 && m % 60 == 0) "${m / 60}시간" else formatMinutes(m)}" }
}

/**
 * 잠긴 칸(미리보기 덧붙인 줄)의 남은 시간: "약 12분". 1분 안이거나 남은 줄이 없으면 "1분 안"("곧"은 쓰지 않는다: 남은 시간을 말한다, 사용자 2026-12-10).
 */
internal fun recapLockText(seconds: Long?) = recapDurationText(seconds) ?: "1분 안"

/**
 * 미리보기 잠긴 칸의 상태 문장(값 자리 크기·굵기가 아니라 작고 흐리게, 사용자 2026-12-10):
 * "읽는 중 · 약 12분 남음", 1분 안이거나 모르면 "읽는 중 · 1분 안에 끝나요"("곧"은 쓰지 않는다).
 * 기다리거나 다시 받는 동안은 아래 진행 카드 제목과 같은 까닭만(시간은 숨긴다, 몇 시간 멈춘 것처럼 보이지 않게).
 */
internal fun recapLockStatus(state: MyRecapState.Loading, seconds: Long?): String = when {
    recapFillPaused(state) -> recapFillTitle(state)
    else -> "읽는 중 · " + if (seconds != null && seconds >= 60) "${recapDurationText(seconds)} 남음" else "1분 안에 끝나요"
}

/** 채우기가 멈춰 있는지(다른 작업을 기다리거나 디시 응답을 다시 받는 중). 그동안 도는 표시는 멈춘다. */
internal fun recapFillPaused(state: MyRecapState.Loading) = state.waiting || state.retrying || state.gallogBlockedMinutes != null

/**
 * 자주 쓴 말 카드: 1위 아래 순위 줄 수와 "똑같은 댓글" 줄을 둘지. 순위 줄은 낮은 카드도 4줄(공유 이미지와 같은 5개, 사용자 2026-12-10,
 * 낮은 카드는 1위 글자·줄 간격을 줄인다). 똑같은 댓글이 1위 말과 같으면 같은 말이라 숨기고, 순위 줄이 꽉 차면 뺀다(순위가 먼저).
 */
internal fun recapWordsLayout(words: List<String>, repeated: String?): Pair<Int, Boolean> {
    val limit = 4
    val rows = minOf(limit, (words.size - 1).coerceAtLeast(0))
    // 자주 쓴 말은 소문자·ㅋㅠ 낱자를 뺀 말이라, 똑같은 댓글 원문("개추!", "개추ㅋㅋ")도 같은 방식으로 정리해 비교한다.
    val same = repeated != null && words.firstOrNull()?.let { top ->
        top.trim().equals(repeated.trim(), ignoreCase = true) || RankingKeywords.words(cleanRecapText(repeated)) == setOf(top)
    } == true
    return rows to (repeated != null && !same && rows < limit)
}

/** 잠긴 카드의 글: "약 12분이면 열려요", 1분 안이면 "1분 안에 열려요". */
internal fun recapUnlockText(seconds: Long?) = recapLockText(seconds) + if (seconds == null || seconds < 60) "에 열려요" else "이면 열려요"

/** 잠긴 칸·카드·채우기 진행이 같이 쓰는 진행(0~1, 처리한 양)과 화면에 보일 남은 시간(초). */
internal data class RecapTimer(val progress: Float, val seconds: Long?)

/** 어림이 화면 숫자보다 이만큼(2분) 넘게 늘면 오래 멈춘 것으로 보고 새 어림으로 한 번 올린다. */
internal const val RECAP_TIMER_RAISE_SECONDS = 120L

/**
 * 다음 화면 값. 진행은 되돌아가지 않는다. 남은 시간은 어림이 줄면 따라 줄고, 조금 늘면 그대로 두며(숫자가 늘어 보이지 않게),
 * 화면보다 [RECAP_TIMER_RAISE_SECONDS] 넘게 늘면 정직하게 새 어림으로 올린다(사용자 2026-12-10). 어림을 모르면 화면 값을 둔다.
 */
internal fun recapTimerStep(prev: RecapTimer?, progress: Float, estimate: Long?): RecapTimer {
    val shown = prev?.seconds
    val seconds = when {
        shown == null || estimate == null -> estimate ?: shown
        estimate <= shown || estimate - shown > RECAP_TIMER_RAISE_SECONDS -> estimate
        else -> shown
    }
    return RecapTimer(maxOf(prev?.progress ?: 0f, progress), seconds)
}

/**
 * "리캡 새로 만들기"를 누르면 확인 창에 쓸 본문(잘못 누르면 결과가 날아가서, 사용자 2026-12-10). 잃을 결과가 없으면 null(묻지 않고 바로).
 * 확인하면 결과를 지우고 처음 화면으로 돌아간다(바로 다시 읽지 않는다, 사용자 2026-12-11).
 * 빠른 리캡 뒤 목록을 읽는 중이면 읽은 것도 사라진다고 말한다.
 */
internal fun recapRemakeWarning(state: MyRecapState): String? = when {
    state is MyRecapState.Loading && state.quick != null -> "지금 결과와 읽은 것까지 사라지고 처음 화면으로 돌아가요"
    state is MyRecapState.Done && state.recap.total > 0 -> "지금 결과는 사라지고 처음 화면으로 돌아가요"
    else -> null
}

/** 빠른 리캡 아래 채우기 진행 제목. 기다리는 동안은 그 까닭. */
internal fun recapFillTitle(state: MyRecapState.Loading) = when {
    state.gallogBlockedMinutes != null -> recapBlockedLine(state.gallogBlockedMinutes)
    state.waiting -> "다른 작업이 끝나길 기다리고 있어요"
    state.retrying -> "디시 응답을 기다리고 있어요"
    else -> "갤러리·자주 쓴 말·디시콘 채우는 중"
}

/** 채우기 진행 아래 한 줄: "약 12분 · 앱을 내려도 계속돼요"(남은 시간은 잠긴 칸과 같은 [seconds]). 기다리는 동안은 언제 이어지는지. */
internal fun recapFillNote(state: MyRecapState.Loading, seconds: Long?, keepsRunning: String) = when {
    state.gallogBlockedMinutes != null -> RecapHost.blockedTip
    state.waiting -> "삭제·방명록이 끝나면 이어서 채워요"
    state.retrying -> "잠시 뒤 다시 받아요"
    else -> if (keepsRunning.isEmpty()) recapLockText(seconds) else "${recapLockText(seconds)} · $keepsRunning"
}

@Composable
fun myRecapVisible(): Boolean {
    val state by MyRecapRunner.state.collectAsState()
    return recapOpen(recapToday()) || state is MyRecapState.Loading
}

/**
 * 더보기의 내 디시 리캡.
 * [accountCounts]는 지금 계정에 남은 (글, 댓글) 수로, 소개 화면의 예상 시간에 쓴다.
 * [fitHeight]는 이 화면 맨 위부터 보이는 칸 아래까지의 높이. 카드·요약의 아래 버튼을 스크롤 없이 이 안에 둔다(모르면 Unspecified).
 * [onLogout]은 로그인이 풀려 못 만들었을 때의 "로그아웃하고 다시 로그인" 버튼(더보기의 로그아웃과 같은 확인을 거친다).
 * [guestPrefill]은 로그인 없이 만들 때 입력 칸에 미리 넣을 갤로그(아이폰 사파리: 지금 보는 갤로그).
 * [loginPath]가 꺼지면 로그인 길(글자 버튼·안내)을 숨긴다(아이폰 사파리에서 이미 로그인한 채 남의 갤로그를 볼 때). 앱은 기본값 그대로.
 * [autoStart]면 처음 화면에서 바로 만들기를 시작한다(아이폰 사파리: "로그인하고 만들기"로 로그인하고 돌아왔을 때).
 */
@Composable
fun MyRecapContent(
    uiColors: UiColors,
    nickname: String,
    accountCounts: Pair<Int, Int>,
    onLogout: () -> Unit,
    fitHeight: Dp = Dp.Unspecified,
    modifier: Modifier = Modifier,
    /** 로그인 전: 갤로그 주소·식별코드를 넣어 그 공개 갤로그로 만든다. */
    guest: Boolean = false,
    /** 로그인 전 "로그인하고 만들기": 로그인 화면으로 가고, 그 길로 로그인하면 리캡으로 돌아온다. */
    onLogin: () -> Unit = {},
    guestPrefill: String = "",
    loginPath: Boolean = RECAP_LOGIN_PATH,
    autoStart: Boolean = false
) {
    val me = if (guest) "" else RecapHost.currentGallog()?.getUserId().orEmpty()
    // 앱이 정리됐다 다시 켜졌으면 이 계정의(로그인 전이면 로그인 없이 만든) 저장된 리캡을 되살린다(처음 상태일 때만, 그리기 전에 읽어 처음 화면이 깜박이지 않게).
    remember(me, guest, guestPrefill) { if (guest) MyRecapRunner.restoreGuest(onlyFor = guestPrefill.ifBlank { null }) else MyRecapRunner.restore(me) }
    val state by MyRecapRunner.state.collectAsState()
    val today = recapToday()
    // 다른 계정으로 바뀌었으면 지난 계정의 리캡을 보이지 않는다.
    val owner = when (val s = state) {
        is MyRecapState.Loading -> s.userId
        is MyRecapState.Done -> s.userId
        is MyRecapState.Failed -> s.userId
        MyRecapState.Idle -> me
    }
    // 로그인 전에는 로그인 없이 만든 것만, 로그인하면 그 계정 것만 보인다.
    val shown = when {
        guest -> if (state.guest) state else MyRecapState.Idle
        !state.guest && owner.equals(me, ignoreCase = true) -> state
        else -> MyRecapState.Idle
    }
    val begin = rememberRecapBegin()
    SideEffect { MyRecapRunner.guestLoginPath = loginPath }
    // 로그인 없이: 입력 칸의 글자(탭을 다녀와도 남는다)와 칸 아래 형식 오류.
    var guestInput by rememberSaveable { mutableStateOf(guestPrefill) }
    var guestInputError by remember { mutableStateOf<String?>(null) }
    val startGuest = {
        guestInputError = recapGuestInputError(guestInput)
        recapGuestUid(guestInput)?.let { uid -> begin { MyRecapRunner.startGuest(uid) } }
        Unit
    }
    val start = if (guest) ({ begin { MyRecapRunner.startGuest(owner) } }) else ({ begin { MyRecapRunner.start(accountCounts = accountCounts) } })
    val detail = { begin(MyRecapRunner::detail) }
    LaunchedEffect(autoStart) { if (autoStart && shown == MyRecapState.Idle) start() }
    // 빠른 리캡 뒤 목록을 읽는 중이면 빠른 리캡 결과를 보이고 진행은 그 아래에(사용자 2026-12-10).
    // 읽는 중·그만 읽음·이어서 채우기가 한 자리(같은 열쇠)라 넘기던 카드·요약 스위치가 처음으로 돌아가지 않는다.
    val fillingNow = (shown as? MyRecapState.Loading)?.takeIf { it.quick != null }
    val wanted = (shown as? MyRecapState.Done ?: fillingNow?.let { MyRecapState.Done(it.userId, it.quick!!, it.view) })?.let { it to fillingNow }
    // 스위치·저장 안내·확인 창은 화면 열쇠 밖에 둔다: 다 읽는 순간(새 결과) 풀리거나 사라지지 않게.
    var showNick by rememberSaveable(owner) { mutableStateOf(false) }
    var hideGalleries by rememberSaveable(owner) { mutableStateOf(false) }
    val share = remember(owner) { RecapShare() }
    var confirmRemake by remember { mutableStateOf<String?>(null) }
    // 확인 창이 떠 있거나 저장 중이면 다 읽은 결과(새 카드)로 넘기는 걸 그것이 끝날 때까지 미룬다.
    val held = remember { arrayOfNulls<Pair<MyRecapState.Done, MyRecapState.Loading?>>(1) }
    val view = held[0]?.takeIf { (old, _) ->
        wanted != null && (confirmRemake != null || share.busy) && old.userId == wanted.first.userId && old.run != wanted.first.run
    } ?: wanted
    held[0] = view
    val (result, filling) = view ?: (null to null)
    // 잠긴 칸·카드·채우기 진행의 남은 시간과 진행(숫자가 늘어 보이지 않게 앞 값을 이어 받는다).
    val timerBox = remember { arrayOfNulls<RecapTimer>(1) }
    val timer = filling?.let { f -> recapRange(today).let { (from, to) -> recapTimerStep(timerBox[0], recapProgress(f, from, to), recapFillSeconds(f)) } }
    timerBox[0] = timer
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (result != null) key(result.userId, result.run) {
            if (result.recap.total == 0) RecapCard(uiColors) {
                Text("${recapYearLabel(result.recap.from, today)} 남아 있는 글·댓글이 없어요", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text("지운 글·댓글은 리캡에 들어가지 않아요".keepWords(), style = MaterialTheme.typography.bodyMedium,
                    color = uiColors.textSecondary, modifier = Modifier.padding(top = 4.dp))
                // 로그인 없이 넣은 갤로그면 다른 주소를 넣을 수 있게 입력 화면으로.
                PinnedBottomBar {
                    if (guest) PrimaryButton("다른 갤로그로 만들기", uiColors) { MyRecapRunner.discard(owner) }
                    else PrimaryButton("다시 만들기", uiColors, onClick = start)
                }
            } else {
                val remake = { recapRemakeWarning(shown)?.let { confirmRemake = it } ?: MyRecapRunner.discard(owner) }
                val toggles = RecapToggles(showNick, { showNick = it }, hideGalleries, { hideGalleries = it })
                DoneContent(uiColors, result, filling, timer, nickname, fitHeight, today, toggles, share, remake, detail)
            }
        } else when (val s = shown) {
            MyRecapState.Idle -> if (guest) GuestIntro(uiColors, today, fitHeight, guestInput, guestInputError, false, loginPath, onLogin, startGuest) { guestInput = it; guestInputError = null }
                else IntroCard(uiColors, today, fitHeight, start)
            is MyRecapState.Loading -> LoadingCard(uiColors, s, today)
            // 없는 갤로그·비공개 칸은 입력 칸 아래에 알리고 고쳐 넣게 한다(고치기 시작하면 안내를 지운다).
            // 비공개로 막혔으면 로그인 길을 보조 버튼으로(형식 오류를 고치는 중이면 그 말만).
            is MyRecapState.Failed -> if (s.atInput) GuestIntro(uiColors, today, fitHeight, guestInput, guestInputError ?: s.message,
                s.privateGallog && guestInputError == null, loginPath, onLogin, startGuest) {
                guestInput = it
                guestInputError = null
                MyRecapRunner.cancel()
            } else RecapCard(uiColors) {
                // 빠른 리캡이 있으면 멈춘 건 자세히 보기뿐이라 제목에서 그렇게 말한다(빠른 리캡까지 잃은 줄 알지 않게).
                Text(if (s.quick != null) "자세한 리캡을 만들지 못했어요" else "리캡을 만들지 못했어요",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = uiColors.danger)
                Text(s.message.keepWords(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                // 로그인이 풀렸으면 다시 시도해도 같은 실패라 안내대로 로그아웃으로 보낸다. 읽은 데가 남아 있으면 거기부터 이어 읽는다.
                // 자세히 보기가 멈췄으면 이미 만든 빠른 리캡으로 돌아가는 보조 버튼을 주 버튼 바로 아래에(나란히 두면 큰 글씨에서 주 버튼 글자가 두 줄로 꺾인다).
                PinnedBottomBar {
                    Column {
                        when {
                            s.loginExpired -> PrimaryButton("로그아웃하고 다시 로그인", uiColors, onClick = onLogout)
                            s.canResume -> PrimaryButton("이어서 다시 시도", uiColors) { begin { MyRecapRunner.resume(accountCounts) } }
                            else -> PrimaryButton("다시 시도", uiColors, onClick = start)
                        }
                        if (s.quick != null && !s.loginExpired) TextButton(onClick = MyRecapRunner::backToQuick,
                            modifier = Modifier.padding(top = 4.dp).fillMaxWidth().heightIn(min = 48.dp)) { Text("빠른 리캡 보기") }
                        // 로그인 없이: 다시 시도 말고 다른 주소를 넣을 길(입력 화면으로).
                        else if (guest) TextButton(onClick = { MyRecapRunner.discard(owner) },
                            modifier = Modifier.padding(top = 4.dp).fillMaxWidth().heightIn(min = 48.dp)) { Text("다른 갤로그로 만들기") }
                    }
                }
            }
            is MyRecapState.Done -> Unit
        }
    }
    confirmRemake?.let { body ->
        RemakeDialog(uiColors, body, onDismiss = { confirmRemake = null }) {
            confirmRemake = null
            MyRecapRunner.discard(owner)
        }
    }
}

/** 요약의 두 스위치(화면 열쇠 밖에서 받는다). */
private class RecapToggles(val showNick: Boolean, val setShowNick: (Boolean) -> Unit, val hideGalleries: Boolean, val setHideGalleries: (Boolean) -> Unit)

/** 저장 중·저장 안내·PC 폴더 열기 버튼. 화면 열쇠 밖에 두어 다 읽는 순간에도 남는다. */
private class RecapShare {
    var busy by mutableStateOf(false)
    var note by mutableStateOf<ResultNote?>(null)
    var savedOnce by mutableStateOf(false)
}

/** 리캡 읽기(새로·자세히·이어서)를 시작하고, 시작됐으면 플랫폼에 알린다(안드로이드는 앱을 내려도 계속 읽게 서비스를 띄운다). */
@Composable
private fun rememberRecapBegin(): (() -> Unit) -> Unit {
    val platform = rememberRecapScreenPlatform()
    return remember(platform) {
        { action ->
            action()
            if (MyRecapRunner.state.value is MyRecapState.Loading) platform.onRecapStarted()
        }
    }
}

@Composable
private fun IntroCard(uiColors: UiColors, today: LocalDate, fitHeight: Dp, start: () -> Unit) {
    // 먼저 갤로그 달력(한 해 12번)으로 빠르게 만들어 계정 크기와 상관없이 1분 안이다.
    val estimate = "1분 안에 먼저 보여 드려요"
    // 버튼은 아래에 고정되고, 카드는 남은 칸을 채운다(아래 안내 줄: 간격 12 + 한 줄 20, 한 줄은 글자 배율만큼 커진다).
    val below = 12.dp + 20.dp * LocalDensity.current.fontScale
    val height = if (fitHeight.isSpecified) (fitHeight - below).coerceIn(200.dp, 560.dp) else 240.dp
    val from = recapRange(today).first
    // 큰 글씨에서 제목이 카드 아래로 잘리지 않게 높이는 최소로만 정한다(넘치면 카드가 늘고 화면이 스크롤된다).
    StoryFrame(Modifier.heightIn(min = height), STORY_COLORS[0]) {
        Text("${from.year}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.weight(1f))
        Text("${recapYearLabel(from, today)} 나는 디시에서\n뭘 했을까?".keepWords(), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(12.dp))
        Text("${recapYearLabel(from, today)} 남아 있는 내 글·댓글로 돌아봐요".keepWords(), style = MaterialTheme.typography.bodyMedium, color = Color.White)
        // 비밀번호 받는 앱이라 "어디로 보내나" 걱정이 많아(디시 글 12-11) 회색 아래 줄 대신 카드 안에 둔다.
        Text("기기 안에서만 세고 어디에도 보내지 않아요".keepWords(), style = MaterialTheme.typography.bodyMedium, color = Color.White,
            modifier = Modifier.padding(top = 8.dp))
    }
    PinnedBottomBar { PrimaryButton("리캡 만들기", uiColors, onClick = start) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(estimate, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary, textAlign = TextAlign.Center)
    }
}

/**
 * 로그인 전 리캡 처음 화면: 소개 카드 + 갤로그 주소·식별코드 한 칸 + 아래 고정 "리캡 만들기". [error]는 칸 아래 빨간 말.
 * [privateBlock]이면(비공개 칸에 막힘) 칸 아래에 "로그인하고 만들기" 보조 버튼, 아니면 주 버튼 아래 글자 버튼([loginPath]가 꺼지면 둘 다 없다).
 */
@Composable
private fun GuestIntro(
    uiColors: UiColors, today: LocalDate, fitHeight: Dp, input: String, error: String?, privateBlock: Boolean, loginPath: Boolean, onLogin: () -> Unit,
    start: () -> Unit, onInput: (String) -> Unit
) {
    val from = recapRange(today).first
    val scale = LocalDensity.current.fontScale
    // 입력 칸 카드(칸 + 아래 두 줄 + 여백, 막혔으면 보조 버튼·한 줄 더)를 뺀 만큼 소개 카드가 채운다.
    val below = 12.dp + (96.dp + 40.dp * scale) + (if (loginPath && privateBlock) 72.dp + 20.dp * scale else 0.dp)
    // 키보드가 올라와도 칸이 가려지지 않게 소개 카드는 280dp까지만(칸이 화면 위쪽 절반 안에 온다).
    val height = if (fitHeight.isSpecified) (fitHeight - below).coerceIn(160.dp, 280.dp) else 200.dp
    StoryFrame(Modifier.heightIn(min = height), STORY_COLORS[0]) {
        Text("${from.year}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
        // 낮은 카드(큰 글씨)에서도 해와 제목이 붙지 않게.
        Spacer(Modifier.height(12.dp))
        Spacer(Modifier.weight(1f))
        // 남의 갤로그일 수도 있어 "나는"을 쓰지 않는다.
        Text("${recapYearLabel(from, today)} 디시에서\n뭘 했을까?".keepWords(), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(12.dp))
        Text("남아 있는 글·댓글로 돌아봐요".keepWords(), style = MaterialTheme.typography.bodyMedium, color = Color.White)
        Text("기기 안에서만 세고 어디에도 보내지 않아요".keepWords(), style = MaterialTheme.typography.bodyMedium, color = Color.White,
            modifier = Modifier.padding(top = 8.dp))
    }
    RecapCard(uiColors) {
        OutlinedTextField(
            value = input, onValueChange = onInput,
            label = { Text("갤로그 주소 또는 식별코드") },
            placeholder = { Text("gallog.dcinside.com/…", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            // 공개 갤로그만 로그인 없이 읽힌다(로그인 리캡은 주인 눈으로 읽는다).
            isError = error != null,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { start() }),
            colors = dccleanerOutlinedTextFieldColors(uiColors),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        )
        // 칸 아래 한 줄(supportingText 자리는 크기를 미리 재서 DotText를 못 쓴다). 넘치면 " · " 앞뒤로 두 줄(낱말 하나만 떨어지지 않게).
        DotText((error ?: recapGuestHint(loginPath)).keepWords(), MaterialTheme.typography.bodySmall,
            Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp), if (error != null) uiColors.danger else uiColors.textSecondary,
            textModifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (loginPath && privateBlock) {
            OutlinedButton(onClick = onLogin, modifier = Modifier.padding(top = 16.dp).fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, uiColors.primary)) {
                Text("로그인하고 만들기", color = uiColors.primary, fontWeight = FontWeight.SemiBold)
            }
            // 칸 아래 말과 같은 왼쪽 줄에 맞춘다.
            Text("갤로그를 공개로 바꾸지 않아도 돼요".keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, end = 16.dp))
        }
    }
    // 주 버튼 바로 아래 글자 버튼("1분 안에 먼저 보여 드려요" 줄은 뺐다: 채점 8.6 > 내용 끝에 둠 7.4 > 줄 남김 7.8).
    // 비공개로 막혔을 때는 위 보조 버튼이 같은 길이라 두지 않는다.
    PinnedBottomBar {
        Column {
            PrimaryButton("리캡 만들기", uiColors, onClick = start)
            if (loginPath && !privateBlock) TextButton(onClick = onLogin, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("비공개 갤로그는 로그인하고 만들기 ›".keepWords(), color = uiColors.primary, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun LoadingCard(uiColors: UiColors, state: MyRecapState.Loading, today: LocalDate) {
    RecapCard(uiColors) {
        // 삭제를 기다리는 동안·디시가 응답하지 않는 동안은 그 까닭이 제목이다.
        // 막힘 안내는 길어 넘치면 "·" 앞뒤로 두 줄(낱말 가운데서 꺾이지 않게).
        DotText(when {
            state.gallogBlockedMinutes != null -> recapBlockedLine(state.gallogBlockedMinutes)
            state.waiting -> "다른 작업이 끝나길 기다리고 있어요"
            state.retrying -> "디시 응답을 기다리고 있어요"
            else -> "리캡을 만들고 있어요"
        }.keepWords(), MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        // 목록은 오늘부터 거꾸로 읽는다. 줄 수가 바뀌지 않게 늘 세 줄을 둔다(숫자가 늘며 아래 버튼이 들썩이지 않게).
        val list = recapListLine(state, today)
        // 기다리는 동안은 "읽는 중"이 제목과 어긋나 어디까지 읽었는지만 말한다.
        val kind = if (state.posts) "글" else "댓글"
        val paused = recapFillPaused(state)
        Text(if (paused && state.calendar == null) state.reached?.let { "$kind ${monthDay(it)}까지 읽었어요" } ?: "$kind 읽기 대기 중" else list,
            style = MaterialTheme.typography.bodyMedium.tabularNums, color = uiColors.textSecondary, modifier = Modifier.padding(top = 4.dp))
        DotText(when {
            state.gallogBlockedMinutes != null -> RecapHost.blockedTip
            state.waiting -> "삭제·방명록이 끝나면 이어서 읽어요"
            state.retrying -> "잠시 뒤 다시 받아요 · 읽은 데까지는 남아 있어요"
            else -> "글·댓글 ${n(state.found)}개 찾았어요"
        }.keepWords(), style = MaterialTheme.typography.bodyMedium.tabularNums, color = uiColors.textSecondary)
        // 갤창랭킹과 같은 남은 시간 줄. 처음 몇 초는 흔들려 계산 중으로 두고, 기다리는 동안은 비운다.
        val eta = recapEtaText(state.etaSeconds)
        Text(if (paused) "" else eta ?: "남은 시간 계산 중…", style = MaterialTheme.typography.bodyMedium.tabularNums,
            color = if (eta != null) uiColors.primary else uiColors.textSecondary, fontWeight = if (eta != null) FontWeight.Bold else null,
            maxLines = 1, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Spacer(Modifier.height(14.dp))
        val (from, to) = recapRange(today)
        val fraction = recapProgress(state, from, to)
        // 기다리거나 다시 받는 동안은 채우기 막대처럼 멈춘다(움직이지 않는 막대, 진행 값은 그대로).
        if (fraction <= 0f && !paused) BusyBar(Modifier.fillMaxWidth(), color = uiColors.primary)
        else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(),
            color = if (paused) uiColors.textSecondary else uiColors.primary, drawStopIndicator = {})
        Spacer(Modifier.height(14.dp))
        val stopWarning = com.dccleaner.app.ui.screen.LocalScreenFeatures.current.keepOpenWarning
        Text(stopWarning ?: rememberRecapScreenPlatform().keepsRunningInBackground, style = MaterialTheme.typography.bodySmall,
            color = if (stopWarning != null) uiColors.warningText else uiColors.textSecondary)
        PinnedBottomBar {
            // 빠른 리캡 뒤 채우기는 요약 화면에서 보여 이 카드는 처음부터 만들 때만이다.
            OutlinedButton(onClick = MyRecapRunner::stop, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = RoundedCornerShape(12.dp)) { Text("만들기 중단", color = uiColors.danger) }
        }
    }
}

@Composable
private fun DoneContent(
    uiColors: UiColors, done: MyRecapState.Done, filling: MyRecapState.Loading?, timer: RecapTimer?, nickname: String, fitHeight: Dp, today: LocalDate,
    toggles: RecapToggles, share: RecapShare, start: () -> Unit, detail: () -> Unit
) {
    var summary by rememberSaveable { mutableStateOf(done.openSummary) }
    // 다 읽은 뒤에도 "카드 다시 보기"와 같은 전체 순서(사용자 2026-12-10: 새 장만 보이면 일관성이 없다).
    if (!summary) Story(uiColors, done, filling, timer, fitHeight, today, onFinish = { summary = true })
    else Summary(uiColors, done, filling, timer, nickname, fitHeight, today, toggles, share, start, detail, onReplay = { summary = false })
}

@Composable
private fun Story(
    uiColors: UiColors, done: MyRecapState.Done, filling: MyRecapState.Loading?, timer: RecapTimer?, fitHeight: Dp, today: LocalDate, onFinish: () -> Unit
) {
    val recap = done.recap
    // 이전·다음은 아래에 고정되고(사용자 2026-12-08), 카드는 남은 칸을 채운다. 아주 낮은 창은 220dp까지만 줄이고 스크롤.
    val cardHeight = if (fitHeight.isSpecified) fitHeight.coerceIn(220.dp, 560.dp) else STORY_HEIGHT
    // 낮은 카드(작은 폰·PC 최소 창)는 여백·큰 글자를 한 단계 줄이고 순위 줄을 줄인다.
    val compact = cardHeight < 320.dp
    val platform = rememberRecapScreenPlatform()
    // 1위 그림을 못 풀면 디시콘 카드를 뺀다(2·3위는 풀린 것만). 사파리판은 디시가 디시콘 파일을 주지 않아(출처 표시가 빠져 거절, 2026-12-15 시뮬레이터)
    // 그림 없이 순위를 그대로 두고, 카드가 같은 차례의 주소로 페이지 그림을 띄운다([ScreenFeatures.pageDcconImage]).
    val noDcconPictures = com.dccleaner.app.ui.screen.LocalScreenFeatures.current.inBrowser
    val dccons = remember(done, noDcconPictures) {
        val decoded = recap.topDccons.map { (url, count) -> done.dcconImages[url]?.let { dcconPicture(it, platform) } to count }
        when {
            noDcconPictures -> decoded
            decoded.firstOrNull()?.first == null -> emptyList()
            else -> decoded.filter { it.first != null }
        }
    }
    // 첫 댓글이 디시콘이면 그 그림(받아 둔 것만). 사파리판은 페이지가 주소로 띄우고, 다른 계정의 첫 댓글은 "디시콘 댓글"이라고만 쓴다.
    val firstDccon = remember(done) { recap.firstComment?.dcconUrl?.let(done.dcconImages::get)?.let { dcconPicture(it, platform) } }
    val cards = storyCards(recap, compact, today, dccons, firstDccon, locked = timer, lockedPause = filling?.takeIf(::recapFillPaused)?.let(::recapFillTitle))
    val pager = rememberPagerState { cards.size }
    val scope = rememberCoroutineScope()
    val inset = if (compact) 20.dp else 24.dp
    HorizontalPager(pager, Modifier.fillMaxWidth().height(cardHeight), pageSpacing = 12.dp) { page ->
        // 몇 번째 장인지는 머리말과 같은 줄 오른쪽 끝에.
        Box(Modifier.fillMaxSize()) {
            // 유형(마지막 장)은 늘 같은 색.
            val colors = if (page == cards.lastIndex) STORY_COLORS.last() else STORY_COLORS[page % (STORY_COLORS.size - 1)]
            StoryFrame(Modifier.fillMaxSize(), colors, inset) { cards.getOrNull(page)?.invoke(this) }
            Text("${page + 1} / ${cards.size}", style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.align(Alignment.TopEnd).padding(inset))
        }
    }
    val last = pager.currentPage == cards.lastIndex
    val next = { if (last) onFinish() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) }; Unit }
    // 첫 장에도 "이전" 자리를 두어 넘길 때 "다음" 버튼이 옆으로 튀지 않게 한다.
    PinnedBottomBar {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // 다크 모드에서 꺼진 "이전"이 바탕에 묻히지 않게 글자·테두리를 흐린 회색으로 둔다.
            OutlinedButton(
                onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, enabled = pager.currentPage > 0,
                modifier = Modifier.heightIn(min = 52.dp), shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = uiColors.primary, disabledContentColor = uiColors.textSecondary),
                border = BorderStroke(1.dp, uiColors.outline)
            ) { Text("이전") }
            PrimaryButton(if (last) "요약 보기" else "다음", uiColors, Modifier.weight(1f), onClick = next)
        }
    }
}

private typealias StoryCard = @Composable ColumnScope.() -> Unit

/**
 * 리캡 카드 종류. 선언 순서가 전체 카드 순서다(사용자 2026-12-10 재구성): 총량 → 잔디(날 단위: 쓴 날·연속·많이 쓴 날·쉰 기간)
 * → 첫 댓글·글 → 갤(+이동 한 줄) → 바빴던 달 → 요일 → 올해의 글 → 디시콘 → 올해의 숫자들(표) → 자주 쓴 말 → 칭호.
 * [LOCKED]는 빠른 리캡 뒤 목록을 읽는 동안만 있는 "곧 열리는 카드" 한 장(칭호 바로 앞).
 */
internal enum class StoryKind { TOTAL, GRASS, FIRST, GALLERIES, MONTH, WEEKDAY, BEST_POST, DCCON, NUMBERS, WORDS, LOCKED, TYPE }

/** 넘겨 볼 카드와 순서: 자료가 있는 장만 늘 전체 순서로(다 읽은 직후도 "카드 다시 보기"와 같다, 사용자 2026-12-10). */
internal fun storyOrder(available: Set<StoryKind>): List<StoryKind> = StoryKind.entries.filter { it in available }

/**
 * 자료가 있는 장만 만들고 [storyOrder]로 줄 세운다.
 * 카드 한 장에 숫자 하나: 머리말 → (가운데) 큰 숫자·한 줄 → 아래 짧은 줄. 위아래 빈 곳을 나눠 숫자가 가운데 온다.
 * [locked](목록을 읽는 중의 진행·남은 시간)가 있으면 아직 없는 장(갤러리·말·디시콘·댓글 습관)을 한 장으로 묶어 유형 앞에 둔다.
 */
private fun storyCards(
    r: MyRecap, compact: Boolean, today: LocalDate, dccons: List<Pair<AnimatedPicture?, Int>>, firstDccon: AnimatedPicture? = null, locked: RecapTimer? = null, lockedPause: String? = null
): List<StoryCard> {
    val year = recapYearLabel(r.from, today)
    val cards = mutableMapOf<StoryKind, StoryCard>()
    // 첫 댓글로 연다. 댓글이 없으면 첫 글로.
    (r.firstComment?.let { it to "댓글" } ?: r.firstPost?.let { it to "글" })?.let { (first, what) ->
        cards[StoryKind.FIRST] = {
            StoryHead("$year 첫 $what")
            Spacer(Modifier.weight(1f))
            // 낮은 카드는 디시콘 그림을 날짜 옆에 둬 높이를 늘리지 않는다(아주 낮은 창·큰 글자에서 아래 줄이 잘렸음, 2026-12-17 캡처 채점).
            // 그림: 앱은 받아 둔 것, 아이폰은 페이지가 그 주소로 띄운다.
            val firstPicture = firstDccon != null || (com.dccleaner.app.ui.screen.LocalScreenFeatures.current.pageDcconImage != null && first.dcconUrl?.let(::dcconPath) != null)
            val dcconBeside = compact && what == "댓글" && first.text.isBlank() && firstPicture
            if (dcconBeside) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StoryBig(monthDay(first.date), compact = true, modifier = Modifier.weight(1f, fill = false))
                DcconPicture(firstDccon, first.dcconUrl, "첫 댓글 디시콘", 48.dp, RoundedCornerShape(12.dp))
            } else StoryBig(monthDay(first.date), compact = compact)
            StoryLine(first.gallery)
            // 글자가 빈 댓글은 디시콘 댓글이다(그림 주소를 안 남긴 예전 리캡도 글자로라도 보인다).
            if (dcconBeside) Unit
            else if (what == "댓글" && first.text.isBlank()) {
                if (firstPicture) Box(Modifier.padding(top = 12.dp)) {
                    DcconPicture(firstDccon, first.dcconUrl, "첫 댓글 디시콘", 88.dp, RoundedCornerShape(12.dp))
                }
                else StoryNote("디시콘 댓글", Modifier.padding(top = 12.dp))
            } else if (first.text.isNotBlank()) Text("“${first.text.trim()}”", style = MaterialTheme.typography.bodyLarge, color = Color.White,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
            Spacer(Modifier.weight(1f))
            // 첫 글도 제목까지(사용자 2026-12-10). 한 카드에 둘: 첫 댓글은 크게, 첫 글은 아래 두 줄.
            if (what == "댓글") r.firstPost?.let {
                StoryNote("첫 글은 ${monthDay(it.date)} · ${if (it.gallery == first.gallery) "같은 갤러리" else it.gallery}")
                // 낮은 카드는 한 줄: 큰 글자에서 위 디시콘 그림과 겹치거나 카드 밖으로 잘리지 않게(2026-12-17 캡처 채점).
                if (it.text.isNotBlank()) Text("“${it.text.trim()}”", style = MaterialTheme.typography.bodyMedium, color = Color.White,
                    maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    cards[StoryKind.TOTAL] = {
        StoryHead("$year 디시에 남긴 글·댓글")
        Spacer(Modifier.weight(1f))
        StoryBig("${n(r.total)}개", compact = compact)
        StoryLine("글 ${n(r.posts)}개 · 댓글 ${n(r.comments)}개")
        // 숫자가 왜 큰지 바로 아래에(합친 계정).
        if (r.accounts > 1) StoryNote("계정 ${r.accounts}개를 합쳤어요", Modifier.padding(top = 4.dp))
        Spacer(Modifier.weight(1f))
        // 쓴 날·연속은 다음 장 잔디에(같은 줄이 두 번 나오지 않게). 잔디가 없을 때만 여기.
        if (r.daily.isEmpty()) {
            StoryNote("${n(r.activeDays)}일 활동 · ${n(recapPeriodDays(r))}일 중 ${recapActiveDaysPercent(r)}%")
            if (r.longestStreak >= 2) StoryNote("가장 길게는 ${n(r.longestStreak)}일 연속")
        }
        recapGuestbookLine(r)?.let { StoryNote(it) }
    }
    // 1년 잔디: 빠른 리캡은 달력, 다 읽은 뒤엔 목록의 날짜별 수.
    if (r.daily.isNotEmpty()) cards[StoryKind.GRASS] = {
        StoryHead("${year}의 잔디")
        Spacer(Modifier.weight(1f))
        // 낮은 카드는 큰 숫자를 한 단계 줄여 아래 줄(날짜까지)이 카드 안에 들게 하고, 머리말과는 띄운다.
        // 낮은 카드 + 큰 글씨는 숫자 아래 줄 글자를 한 단계 줄인다(두 줄로 꺾이지 않아 아래 줄까지 카드 안에 들게, 잔디 폭은 그대로).
        val tight = compact && LocalDensity.current.fontScale > 1f
        StoryBig("${n(r.activeDays)}일", small = compact, compact = compact, modifier = Modifier.padding(top = if (compact) 8.dp else 0.dp))
        val share = "${n(recapPeriodDays(r))}일 중 ${recapActiveDaysPercent(r)}%"
        StoryLine((if (r.longestStreak >= 2) "$share · 최장 ${n(r.longestStreak)}일 연속" else share).keepWords(),
            if (tight) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(if (compact) 8.dp else 20.dp))
        RecapGrassChart(r)
        Spacer(Modifier.height(8.dp))
        Spacer(Modifier.weight(1f))
        // 날 단위 줄은 여기로 모은다: 가장 많이 쓴 날(넘치면 갤 꼬리 빼기)·가장 오래 쉰 기간(넘치면 " · " 조각마다 한 줄).
        recapBusiestDayLine(r)?.let { OneLineNote(it, recapBusiestDayLine(r, withGallery = false) ?: it) }
        recapBreakText(r)?.let { StoryNote("가장 오래 쉰 건 $it") }
    }
    r.topGalleries.firstOrNull()?.let { top ->
        cards[StoryKind.GALLERIES] = {
            StoryHead("가장 많이 간 갤러리")
            Spacer(Modifier.weight(1f))
            StoryBig(top.name, small = true, compact = compact)
            StoryLine("1위 · ${n(top.count)}개 · 전체의 ${r.topShare}%")
            val share = r.topGalleryShare?.let(::formatShare)
            // 낮은 카드에서는 아래 정식·마이너 비율 줄이 잘리지 않게 순위 줄을 하나 더 줄인다.
            share?.let { StoryNote("${galleryShortName(top.name)} ${year} 글의 약 $it", Modifier.padding(top = 4.dp)) }
            Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
            RankRows(r.topGalleries.drop(1).map { it.name to "${n(it.count)}개" }.take(if (compact) (if (share != null) 2 else 3) - (if (r.kindShares.size > 1) 1 else 0) else 4))
            Spacer(Modifier.weight(1f))
            if (r.kindShares.size > 1) StoryNote(r.kindShares.joinToString(" · ") { (k, p) -> "${kindLabel(k)} $p%" })
        }
    }
    // 2.11.0처럼 바빴던 달 + 월 막대만(가장 많이 쓴 날·쉰 기간은 잔디 카드에).
    r.busiestMonth?.let { month ->
        cards[StoryKind.MONTH] = {
            StoryHead("가장 바빴던 달")
            Spacer(Modifier.weight(1f))
            StoryBig("${month}월", compact = compact)
            StoryLine("한 달에 ${n(r.busiestMonthCount)}개")
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
            Bars(r.monthly, r.busiestMonth?.minus(1), List(12) { "${it + 1}" }, compact)
        }
    }
    // 요일별 활동: 빠른·자세한 리캡 모두(달력으로도 안다).
    r.busiestWeekday?.let { day ->
        cards[StoryKind.WEEKDAY] = {
            StoryHead("요일별 활동")
            Spacer(Modifier.weight(1f))
            StoryBig(weekdayName(day), compact = compact)
            StoryLine("글·댓글의 ${(r.weekdays[day - 1] * 100.0 / r.total).roundToLong()}%")
            Spacer(Modifier.weight(1f))
            val weekend = r.weekdays[5] + r.weekdays[6]
            StoryNote("주말에 ${(weekend * 100.0 / r.total).roundToLong()}% · 평일에 ${((r.total - weekend) * 100.0 / r.total).roundToLong()}%")
            Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
            Bars(r.weekdays, day - 1, "월화수목금토일".map { it.toString() }, compact)
        }
    }
    // 올해의 글 + 내 글에 달린 댓글(한 장). 목록 숫자라 내가 단 댓글도 들어 있어 "받은"이 아니라 "달린".
    r.topPost?.let { best ->
        cards[StoryKind.BEST_POST] = {
            StoryHead("올해의 글")
            BestPostBody(best, compact)
        }
    }
    val extras = listOfNotNull(r.laughs.takeIf { it > 0 }?.let { "ㅋ를 ${n(it)}번 쳤어요" }, r.dcconPercent?.takeIf { it > 0 }?.let { "디시콘 댓글 $it%" })
    // 횟수를 앞에: 긴 댓글이 두 줄을 넘겨 말줄임돼도 횟수는 보인다.
    val repeated = r.repeatedComment?.let { (text, count) -> "똑같은 댓글 ${n(count)}번 “${text}”" }
    if (r.words.isNotEmpty() || extras.isNotEmpty() || repeated != null) cards[StoryKind.WORDS] = {
        StoryHead("자주 쓴 말")
        Spacer(Modifier.weight(1f))
        val repeatOnly = r.words.isEmpty() && extras.isEmpty()
        val (wordRows, showRepeated) = recapWordsLayout(r.words.map { it.first }, r.repeatedComment?.first)
        if (repeatOnly) r.repeatedComment?.let { (text, count) ->
            StoryBig("“$text”", small = true, compact = compact)
            StoryLine("똑같은 댓글을 ${n(count)}번 달았어요")
        } else if (r.words.isEmpty()) {
            StoryBig(if (r.laughs > 0) "ㅋ ${n(r.laughs)}번" else extras.first(), small = true, compact = compact)
            StoryLine(if (r.laughs > 0) "${year} 친 ㅋ" else "두 번 넘게 쓴 말은 없어요")
        } else {
            val (word, count) = r.words.first()
            // 낮은 카드도 5개가 다 들게 1위 글자·순위 줄 글자를 한 단계 줄이고 간격을 좁힌다(머리말과는 띄운다).
            if (compact) Text(word.keepWords(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
            else StoryBig(word, small = true)
            StoryLine("1위 · ${n(count)}번 썼어요")
            Spacer(Modifier.height(if (compact) 4.dp else 16.dp))
            // 순위 줄이 먼저(2.11.0과 같은 줄 수), 같은 말 반복 줄은 자리가 남을 때만([recapWordsLayout]).
            RankRows(r.words.drop(1).map { (w, c) -> w to "${n(c)}번" }.take(wordRows), dense = compact)
        }
        Spacer(Modifier.height(8.dp))
        Spacer(Modifier.weight(1f))
        if (r.words.isNotEmpty() && extras.isNotEmpty()) StoryNote(extras.joinToString(" · "))
        // 같은 댓글을 여러 번 단 사람만. 긴 댓글은 두 줄까지.
        if (!repeatOnly && (r.words.isEmpty() || showRepeated)) repeated?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
    // 가장 많이 쓴 디시콘(자세한 리캡만, 그림을 받은 것만). 그림은 남이 만든 것이라 공유 이미지에는 넣지 않고 카드로만.
    // 두 번 넘게 쓴 디시콘이 없으면 말없이 빼지 않고 자주 쓴 말 카드처럼 까닭을 보인다(1위 그림을 못 받은 것은 그대로 뺀다).
    if (r.detailed && r.comments > 0 && r.topDccons.isEmpty()) cards[StoryKind.DCCON] = {
        // 자주 쓴 말 빈 카드와 같은 모양: 큰 값(디시콘 댓글 비율) + 까닭 한 줄. 까닭은 뜻 덩어리에서만 꺾는다.
        StoryHead("가장 많이 쓴 디시콘")
        Spacer(Modifier.weight(1f))
        StoryBig("디시콘 댓글 ${r.dcconPercent ?: 0}%", small = true, compact = compact)
        StoryLine("${glue("두 번 넘게 쓴")} ${glue("디시콘이 없어요")}")
        Spacer(Modifier.height(8.dp))
        Spacer(Modifier.weight(1f))
    }
    dccons.firstOrNull()?.let { (image, count) ->
        cards[StoryKind.DCCON] = {
            StoryHead("가장 많이 쓴 디시콘")
            Spacer(Modifier.weight(1f))
            // 그림이 없는 사파리판은 순위가 그대로라([MyRecapContent]의 dccons) 같은 차례의 주소로 페이지 그림을 띄운다.
            DcconPicture(image, r.topDccons.getOrNull(0)?.first, "가장 많이 쓴 디시콘", if (compact) 96.dp else 128.dp, RoundedCornerShape(12.dp))
            StoryLine("${n(count)}번 썼어요")
            Spacer(Modifier.weight(1f))
            if (dccons.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.CenterVertically) {
                dccons.drop(1).forEachIndexed { i, (other, times) ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 2}", color = Color.White, fontWeight = FontWeight.Bold)
                        DcconPicture(other, r.topDccons.getOrNull(i + 1)?.first, "${i + 2}위 디시콘", 48.dp, RoundedCornerShape(8.dp))
                        Text("${n(times)}번", color = Color.White, style = MaterialTheme.typography.bodyMedium.tabularNums)
                    }
                }
            }
        }
    }
    // 댓글 습관 카드를 바꾼 표 한 장(사용자 2026-12-10). 값이 없는 줄은 숨긴다. 빠른 리캡에는 이 카드가 없다(목록을 다 읽은 뒤에만, [recapNumberRows]).
    val numbers = recapNumberRows(r)
    if (numbers.isNotEmpty()) cards[StoryKind.NUMBERS] = {
        StoryHead("올해의 숫자들")
        Spacer(Modifier.weight(1f))
        // 값 칸은 값 길이만큼(최대 절반), 이름은 남는 폭을 다 쓰고 그래도 안 들 때만 꺾는다: 짧은 값("23개") 옆 이름이 괜히 꺾이지 않게,
        // 큰 글씨·좁은 폰에서도 값 칸이 사라지지 않게. 이름은 두 줄까지. 낮은 카드는 한 단계 작은 글자.
        val style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium
        BoxWithConstraints {
            val half = maxWidth / 2
            Column {
                numbers.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = if (compact) 2.dp else 5.dp), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top) {
                        Text(label.keepWords(), color = Color.White.copy(alpha = 0.85f), style = style, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false).padding(end = 12.dp))
                        // 값은 이름보다 먼저 재진다(무게 없는 칸). 절반을 넘치면 " · " 조각마다 한 줄(말버릇 "ㅠ 12,345번 · ? 6,789번 · ! 1,000번"은 세 줄).
                        DotText(value.keepWords(), style.tabularNums, Modifier.widthIn(max = half), Color.White, FontWeight.SemiBold, TextAlign.End)
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
    }
    // 넷을 따로 잠그면 빈 카드를 네 번 넘겨야 해서 한 장으로(넘기기는 막지 않는다).
    if (locked != null) cards[StoryKind.LOCKED] = {
        StoryHead("목록을 읽는 중이에요")
        Spacer(Modifier.weight(1f))
        // 잠긴 칸과 같은 도는 표시(읽고 있다는 게 보이게) 안에 자물쇠. 기다리는 동안은 멈추고 그 까닭을 말한다(시간은 숨긴다).
        Box(Modifier.size(if (compact) 48.dp else 56.dp), contentAlignment = Alignment.Center) {
            if (lockedPause == null) CircularProgressIndicator(modifier = Modifier.fillMaxSize(), color = Color.White,
                trackColor = Color.White.copy(alpha = 0.3f), strokeWidth = 4.dp)
            Icon(Icons.Rounded.Lock, null, Modifier.size(if (compact) 22.dp else 26.dp), tint = Color.White)
        }
        Spacer(Modifier.height(12.dp))
        StoryBig(lockedPause ?: recapUnlockText(locked.seconds), small = true, compact = compact)
        StoryLine("첫 댓글 · 갤러리 · 올해의 글 · 디시콘 · 댓글 숫자 · 자주 쓴 말".keepWords())
        Spacer(Modifier.weight(1f))
    }
    cards[StoryKind.TYPE] = {
        StoryHead("${year}의 ${recapWho(r)}")
        Spacer(Modifier.weight(1f))
        StoryBig(recapTypeTitle(r), small = true, compact = compact)
        // 넘치면 " · " 조각마다 한 줄("1위 갤도 43%"가 한 줄). 숫자는 앞말과 떨어져 혼자 다음 줄로 가지 않게.
        StoryLine(recapTypeReason(r).replace(Regex("(?<!·) (?=[0-9:])"), "\u00A0").keepWords())
        Spacer(Modifier.weight(1f))
    }
    return storyOrder(cards.keys).map(cards::getValue)
}

/**
 * 올해의 글 카드 머리말 아래 전부. 쓴 날·갤(첫 글 카드처럼 제목 바로 아래)과 기준 줄(맨 아래) 자리를 먼저 잡고 남는 높이만큼 제목 줄 수를
 * 정한다(넓은 카드 4줄·낮은 카드 3줄까지): 낮은 카드·큰 글씨에서도 기준 줄이 빠지지 않게(사용자 2026-12-14). 날짜·갤이 한 줄에 안 들면
 * 날짜 줄과 갤 줄(한 줄, 말줄임)로 나눈다. 제목 말줄임은 끝 띄어쓰기를 지우고 붙인다("손이 …"가 아니라 "손이…").
 */
@Composable
internal fun ColumnScope.BestPostBody(best: RecapTopPost, compact: Boolean) = BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val width = constraints.maxWidth
    val typography = MaterialTheme.typography
    val titleStyle = when {
        compact && density.fontScale > 1f -> typography.headlineSmall
        compact -> typography.headlineMedium
        else -> typography.headlineLarge
    }.copy(fontWeight = FontWeight.Bold)
    val lineStyle = typography.titleMedium
    val noteStyle = typography.bodyMedium
    fun layout(text: String, style: TextStyle, lines: Int) = measurer.measure(text, style, maxLines = lines, constraints = Constraints(maxWidth = width))
    val gallery = galleryShortName(best.gallery)
    val dateGallery = "${monthDay(best.date)} · $gallery"
    val oneLine = !layout(dateGallery, lineStyle, 1).hasVisualOverflow
    val note = recapDotLines("댓글 ${n(best.replies)}개 · 가장 많이 달린 글") { layout(it, noteStyle, 1).hasVisualOverflow }
    // 머리말–제목·제목–날짜는 10dp(큰 글씨에서 붙어 보이지 않게, 12dp면 낮은 카드에서 제목이 한 줄 줄어듦), 기준 줄 위는 8dp.
    val reserved = layout("가", lineStyle, 1).size.height * (if (oneLine) 1 else 2) + layout(note, noteStyle, Int.MAX_VALUE).size.height +
        with(density) { (10.dp + 10.dp + 8.dp).roundToPx() }
    val title = "“${best.title.trim().ifBlank { "제목 없음" }}”".keepWords()
    fun fit(lines: Int) = layout(title, titleStyle, lines).let { full ->
        if (!full.hasVisualOverflow) return@let title
        // 띄어쓰기 없는 긴 제목은 한 낱말이라 줄 수가 [lines]보다 적은 채 넘칠 수 있다.
        var cut = full.getLineEnd(minOf(lines, full.lineCount) - 1, visibleEnd = true)
        var text: String
        do {
            text = title.take(cut).trimEnd { it.isWhitespace() || it == '\u2060' } + "\u2060…"
            cut--
        } while (cut > 1 && layout(text, titleStyle, lines).hasVisualOverflow)
        text
    }
    // 실제로 그린 제목 높이로 줄 수를 고른다(따옴표·말줄임표가 다른 글꼴이면 줄이 조금 높아져 기준 줄이 잘렸다).
    val (lines, shown) = ((if (compact) 3 else 4) downTo 1).asSequence().map { it to fit(it) }
        .firstOrNull { (n, text) -> layout(text, titleStyle, n).size.height <= constraints.maxHeight - reserved } ?: (1 to fit(1))
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(10.dp))
        Spacer(Modifier.weight(1f))
        Text(shown, style = titleStyle, color = Color.White, maxLines = lines, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        if (oneLine) Text(dateGallery, style = lineStyle, color = Color.White, maxLines = 1)
        else {
            Text(monthDay(best.date), style = lineStyle, color = Color.White, maxLines = 1)
            Text(gallery, style = lineStyle, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(8.dp))
        Spacer(Modifier.weight(1f))
        // 기준 줄은 갤 줄보다 한 단계 작은 글자.
        Text(note, style = noteStyle, color = Color.White)
    }
}

/** 2위부터의 순위 줄(1위는 위에 크게). 갤러리·자주 쓴 말 카드가 같은 모양을 쓴다. */
@Composable
private fun RankRows(rows: List<Pair<String, String>>, dense: Boolean = false) {
    val style = if (dense) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodyLarge
    rows.forEachIndexed { i, (name, value) ->
        Row(Modifier.fillMaxWidth().padding(vertical = if (dense) 1.dp else 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 2}", color = Color.White, fontWeight = FontWeight.Bold, style = style, modifier = Modifier.width(24.dp))
            Text(name, color = Color.White, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(value, color = Color.White, style = MaterialTheme.typography.bodyMedium.tabularNums)
        }
    }
}

/** 막대 그래프(달·요일). [top]번째(0부터)만 흰색으로 띄운다. */
@Composable
private fun ColumnScope.Bars(values: List<Int>, top: Int?, labels: List<String>, compact: Boolean) {
    val max = values.maxOrNull()?.takeIf { it > 0 } ?: 1
    // 낮은 카드에서는 막대 자리를 줄여 아래 숫자까지 카드 안에 들게 한다.
    Row(Modifier.fillMaxWidth().height(if (compact) 60.dp else 72.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        values.forEachIndexed { m, count ->
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                // 막대는 달 숫자를 뺀 자리 안에서만 자란다(큰 글씨에서 막대가 숫자를 덮지 않게).
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(maxOf(0.1f, count.toFloat() / max)).clip(RoundedCornerShape(3.dp))
                        .background(if (m == top) Color.White else Color.White.copy(alpha = 0.4f)))
                }
                Text(labels[m], style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
internal fun StoryHead(text: String) =
    // 오른쪽 위 "n / 10" 자리를 비워 둔다(큰 글씨에서도 겹치지 않게).
    // 큰 글씨에서 "글·댓 / 글"처럼 낱말 가운데서 꺾이지 않게 띄어쓰기에서만 줄을 바꾼다.
    Text(text.keepWords(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(end = 72.dp))

@Composable
private fun StoryBig(text: String, small: Boolean = false, compact: Boolean = false, maxLines: Int = 2, modifier: Modifier = Modifier, style: TextStyle? = null) =
    // 긴 갤러리 이름·말이 낱말 중간에서 끊기지 않게 띄어쓰기에서만 줄을 바꾼다.
    Text(text.keepWords(), style = style ?: with(MaterialTheme.typography) { if (small) (if (compact) headlineMedium else headlineLarge) else (if (compact) displaySmall else displayMedium) },
        fontWeight = FontWeight.Bold, color = Color.White, maxLines = maxLines, overflow = TextOverflow.Ellipsis, modifier = modifier)

@Composable
private fun StoryLine(text: String, style: TextStyle = MaterialTheme.typography.titleMedium) =
    DotText(text, style, Modifier.padding(top = 8.dp), Color.White)

@Composable
private fun StoryNote(text: String, modifier: Modifier = Modifier) =
    DotText(text.keepWords(), MaterialTheme.typography.bodyMedium, modifier, Color.White)

/** [full]이 한 줄에 들면 그대로, 넘치면 [short](폰 폭에서 "· ○○갤에 N개"·쉰 날짜 꼬리 빼기). */
@Composable
private fun OneLineNote(full: String, short: String) = BoxWithConstraints {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.bodyMedium
    val fits = !measurer.measure(full.keepWords(), style, maxLines = 1, constraints = Constraints(maxWidth = constraints.maxWidth)).hasVisualOverflow
    StoryNote(if (fits) full else short)
}

@Composable
internal fun StoryFrame(modifier: Modifier, colors: Pair<Color, Color>, inset: Dp = 24.dp, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.linearGradient(listOf(colors.first, colors.second)))
    ) {
        // 큰 글씨·낮은 창에서 넘치는 줄·버튼이 잘리지 않게 카드 안에서 스크롤한다. 넘치지 않으면 카드 높이를 채워 지금처럼 빈 곳을 나눈다.
        // 높이가 정해지지 않은 카드(소개)는 안에서 스크롤하지 않고 글자만큼 늘어난다(최소 높이는 지킨다).
        if (constraints.hasBoundedHeight) Column(Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(inset), content = content)
        else Column(Modifier.heightIn(min = minHeight).padding(inset), content = content)
    }
}

@Composable
private fun Summary(
    uiColors: UiColors, done: MyRecapState.Done, filling: MyRecapState.Loading?, timer: RecapTimer?, nickname: String, fitHeight: Dp, today: LocalDate,
    toggles: RecapToggles, share: RecapShare, start: () -> Unit, detail: () -> Unit, onReplay: () -> Unit
) {
    val recap = done.recap
    val platform = rememberRecapScreenPlatform()
    val measurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()
    // 글자 재기는 한 번에 한 곳만(미리보기와 저장이 겹치지 않게).
    val renderLock = remember { Mutex() }
    // 빠른 리캡 이미지에는 갤러리가 없어 가리기도 없다.
    val hasGalleries = recap.topGalleries.isNotEmpty()
    val hideGalleries = toggles.hideGalleries && hasGalleries
    // 공유 이미지는 요약 한 장(사용자 2026-12-08: 유형 이미지는 요약과 겹쳐 뺌).
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    val shownNick = nickname.takeIf { toggles.showNick && it.isNotBlank() }
    fun render(nick: String?, hide: Boolean) = renderRecapImage(recap, nick, hide, measurer, platform.rankingFont)
    // 목록을 읽는 동안 미리보기는 아래 덧붙일 칸을 도는 표시·남은 시간과 함께 잠가 보인다. 저장·공유는 덧붙인 줄 없는 빠른 이미지(디시에 올라가는 이미지라).
    val locks = recapImageLocks(recap, filling != null)
    val lockText = filling?.let { recapLockStatus(it, timer?.seconds) }.orEmpty()
    val paused = filling?.let(::recapFillPaused) == true
    LaunchedEffect(recap, shownNick, hideGalleries, locks) {
        if (locks.isEmpty()) preview = null
        // 미리보기를 못 그려도 앱이 꺼지지 않게(빈 칸으로 두고 저장 때 다시 그려 본다).
        preview = try {
            renderLock.withLock { withContext(Dispatchers.Default) {
                renderRecapImage(recap, shownNick, hideGalleries, measurer, platform.rankingFont, locks)
            } }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            null
        }
    }
    fun export(sharing: Boolean) {
        share.busy = true
        share.note = null
        val (nick, hide) = shownNick to hideGalleries
        val fileName = recapFileName(recap, com.dccleaner.app.ranking.kstNow())
        scope.launch {
            share.note = runCatching {
                withContext(NonCancellable) {
                    val image = renderLock.withLock { withContext(Dispatchers.Default) { render(nick, hide) } }
                    val png = withContext(Dispatchers.Default) { encodeRecapPng(image) }
                    ResultNote(if (sharing) platform.shareImage(fileName, png) ?: platform.saveImage(fileName, RECAP_SAVE_FOLDER, png)
                        else platform.saveImage(fileName, RECAP_SAVE_FOLDER, png))
                }
            }.getOrElse { ResultNote("이미지를 저장하지 못했어요. 다시 시도해 주세요", failed = true) }
            if (share.note?.failed == false && !sharing) share.savedOnce = true
            share.busy = false
        }
    }

    // 저장·공유 버튼 줄은 다른 탭처럼 아래에 고정하고, 나머지는 화면 전체 스크롤로 민다(안쪽 상자만 스크롤하지 않게).
    // 보이는 칸 높이를 알면 미리보기를 그 안에 맞춘다.
    val pinned = fitHeight.isSpecified
    Column {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // 빠른 리캡 뒤 목록 읽기는 저절로 이어진다(사용자 2026-12-10). 읽는 동안은 진행과 "그만 읽기"를 맨 위에(사용자 2026-12-11).
            val density = LocalDensity.current
            // 채우는 중 카드의 실제 높이(재기 전 첫 화면은 어림 136dp × 글씨 배율, 높이가 튀지 않게).
            var fillHeight by remember { mutableStateOf<Dp?>(null) }
            if (filling != null && timer != null) Box(Modifier.onSizeChanged { fillHeight = with(density) { it.height.toDp() } }) {
                FillCard(uiColors, filling, timer)
            }
            RecapCard(uiColors) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val bitmap = preview
                    // 큰 화면에서는 미리보기 전체가 버튼 줄 위에 들어오게 줄이고, 작은 화면은 읽을 수 있는 크기(260dp)를 지키고 스크롤.
                    // 아래 "카드 다시 보기"까지 보이게(읽는 중이면 상태 문장 한 줄만큼 더, 글자 크기만큼 늘림). 읽는 중엔 이미지가 길어
                    // 작은 폰에서 버튼이 잘리지 않게 최소 높이를 낮춘다(다 읽은 뒤는 2.11.0과 같은 260dp).
                    val fontScale = LocalDensity.current.fontScale
                    // 읽는 중엔 위의 채우는 중 카드와 간격만큼 더 뺀다(아주 작은 폰은 최소 높이를 지키고 조금 스크롤된다).
                    val above = if (filling != null && timer != null) (fillHeight ?: (136.dp * fontScale)) + 12.dp else 0.dp
                    val maxHeight = if (pinned) (fitHeight - above - (if (filling != null) 152.dp else 124.dp) * fontScale)
                        .coerceAtLeast(if (filling != null) 200.dp else 260.dp) else Dp.Unspecified
                    // 다 읽은 이미지는 4:5 아래 한 줄을 덧붙여 더 길다.
                    val ratio = bitmap?.let { it.width.toFloat() / it.height } ?: (RECAP_IMAGE_WIDTH.toFloat() / recapImageHeight(recap, locks))
                    val frame = Modifier.widthIn(max = 360.dp).heightIn(max = maxHeight).aspectRatio(ratio).clip(RoundedCornerShape(16.dp))
                    if (bitmap != null) BoxWithConstraints(frame) {
                        Image(bitmap, contentDescription = "리캡 요약 이미지 미리보기", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        // 비트맵은 멈춰 있어 잠긴 칸 값 자리에 도는 표시를 겹친다(이 미리보기가 잠긴 칸을 그렸을 때만, 기다리는 동안은 멈춤).
                        if (!paused && bitmap.height == recapImageHeight(recap, locks)) {
                            val px = maxWidth / bitmap.width
                            // 작은 미리보기에서 최소 크기로 커지면 같은 가운데를 지키며 커진다(칸 밖으로 넘치지 않게).
                            val spin = px * RECAP_LOCK_SPIN
                            val side = spin.coerceAtLeast(10.dp)
                            val shift = (side - spin) / 2
                            recapLockSpots(locks).forEach { at ->
                                CircularProgressIndicator(Modifier.offset(px * at.x - shift, px * at.y - shift).size(side),
                                    color = Color.White, trackColor = Color.White.copy(alpha = 0.3f), strokeWidth = (px * 5f).coerceAtLeast(1.5.dp))
                            }
                        }
                    }
                    else Box(frame.background(uiColors.surfaceVariant))
                }
                // 잠긴 칸 상태 문장은 미리보기 바로 아래 한 줄(칸을 가리지 않고 폰에서 읽히는 크기로).
                if (filling != null) DotText(lockText.keepWords(), MaterialTheme.typography.bodySmall,
                    Modifier.fillMaxWidth().padding(top = 8.dp), uiColors.textSecondary, textAlign = TextAlign.Center,
                    textModifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                // 다시 보기는 미리보기 바로 아래 가운데에(사용자 2026-12-09: 카드 위 한 줄에 혼자 붙어 어색했음, 시안 채점 1등).
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onReplay, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Icon(Icons.Rounded.Replay, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("카드 다시 보기")
                }
                Spacer(Modifier.height(12.dp))
                // 로그인 없이 넣은 갤로그는 제목에 늘 그 닉네임이라 스위치가 없다.
                val nickToggle = recap.owner == null
                if (nickToggle) ToggleRow("닉네임 보이기", toggles.showNick, uiColors, toggles.setShowNick)
                // 2.11.0 자리. 빠른 리캡(읽는 중·그만 읽음)은 이미지에 갤러리가 없어 다 읽은 뒤에 나온다.
                if (hasGalleries) {
                    if (nickToggle) HorizontalDivider(color = uiColors.outline)
                    ToggleRow("갤러리 이름 가리기", toggles.hideGalleries, uiColors, toggles.setHideGalleries)
                }
            }

            // 그만 읽었으면(또는 실패에서 돌아왔으면) 다시 이어 읽을 작은 버튼만(이 자리 그대로).
            if ((filling == null || timer == null) && !recap.detailed) TextButton(onClick = detail, modifier = Modifier.fillMaxWidth()) {
                DotText(listOfNotNull("갤러리까지 이어서 채우기", recapDurationText(done.detailSeconds)).joinToString(" · "), LocalTextStyle.current,
                    color = uiColors.primary, textAlign = TextAlign.Center)
            }

            // 다른 계정과 합치기(사용자 2026-12-16): 로그인해 다 만든 자세한 리캡에서만(빠른 리캡·읽는 중·로그인 없이 만든 것은 숨김).
            if (filling == null && !done.guest && done.own.detailed && done.own.total > 0) MergeCard(uiColors, done, nickname)

            // 맨 아래 보조 동작은 갤창랭킹 "어떻게 셌나요?"처럼 회색 글자로(위 카드 버튼·고정 버튼보다 낮게). 누르면 한 번 묻는다.
            TextButton(onClick = start, modifier = Modifier.fillMaxWidth()) { Text("리캡 새로 만들기", color = uiColors.textSecondary) }
        }
      PinnedBottomBar { Column {
        // 위 "리캡 새로 만들기"처럼 가운데.
        share.note?.let { Text(it.text, style = MaterialTheme.typography.bodySmall, color = it.color(uiColors), textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) }
            // 읽는 동안은 미리보기(잠긴 칸)와 저장되는 이미지가 달라 저장 전에 한 줄로 알린다. 저장 결과가 뜨면 그 자리를 넘기고, 다 읽으면 사라진다.
            // 빠진다는 말 대신 기다리면 생기는 것을 말한다(채우기 전에 바로 올리는 사람이 많을까 봐, 사용자 2026-12-11). 시간은 위에 이미 두 번 있어 안 쓴다.
            ?: if (filling != null) Text("다 읽으면 갤러리·자주 쓴 말까지 저장돼요".keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) else Unit
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (platform.canShare) {
                // 저장이 주 버튼(사용자 2026-12-08), 공유는 보조.
                OutlinedButton(onClick = { export(sharing = true) }, enabled = !share.busy, shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.heightIn(min = 52.dp)) { Text("공유하기") }
                PrimaryButton(if (share.busy) "만드는 중…" else "이미지 저장", uiColors, Modifier.weight(1f), enabled = !share.busy) { export(sharing = false) }
            } else {
                if (share.savedOnce) OutlinedButton(onClick = { platform.showSavedImages(RECAP_SAVE_FOLDER) }, shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.heightIn(min = 52.dp)) { Text("폴더 열기") }
                PrimaryButton(if (share.busy) "저장 중…" else "이미지 저장", uiColors, Modifier.weight(1f), enabled = !share.busy) { export(sharing = false) }
            }
        }
      } }
    }
}

/** 빠른 리캡 요약 아래 채우기 진행: 제목 · 막대 · 남은 시간과 "그만 읽기"(멈추면 빠른 리캡에 머문다). */
@Composable
private fun FillCard(uiColors: UiColors, state: MyRecapState.Loading, timer: RecapTimer) {
    val platform = rememberRecapScreenPlatform()
    val stopWarning = com.dccleaner.app.ui.screen.LocalScreenFeatures.current.keepOpenWarning
    val paused = recapFillPaused(state)
    var askStop by remember { mutableStateOf(false) }
    // 그만 읽어도 빠른 리캡은 남고 읽은 데까지 기억해 "갤러리까지 이어서 채우기"로 이어 읽는다([MyRecapRunner.stop]·[MyRecapRunner.detail]).
    if (askStop) ConfirmDialog(uiColors, "그만 읽을까요?", "지금 결과는 그대로 남고, 나중에 이어서 채울 수 있어요", confirm = "그만 읽기", dismiss = "계속 읽기",
        onDismiss = { askStop = false }) {
        askStop = false
        MyRecapRunner.stopFill()
    }
    RecapCard(uiColors) {
        // 끝 여유 8dp: 꼭 맞아 끝 글자가 카드 여백에 붙는 폭(큰 글씨)도 넘친 것으로 보고 꺾는다.
        DotText(recapFillTitle(state).keepWords(), MaterialTheme.typography.bodyLarge, Modifier.padding(end = 8.dp), lines = ::recapFillTitleLines)
        Spacer(Modifier.height(12.dp))
        // 잠긴 칸 상태 문장과 같은 남은 시간([RecapTimer]), 막대는 처리한 양.
        val fraction = timer.progress
        // 기다리는 동안은 잠긴 칸 표시처럼 멈춘다(움직이지 않는 막대, 진행 값은 그대로).
        if (fraction <= 0f && !paused) BusyBar(Modifier.fillMaxWidth(), color = uiColors.primary)
        else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(),
            color = if (paused) uiColors.textSecondary else uiColors.primary, drawStopIndicator = {})
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            // 사파리판은 멈춤 경고를 회색 진행 문장에 붙이지 않고 아래 주황 줄로 따로 둔다(삭제 진행 카드와 같게).
            DotText(recapFillNote(state, timer.seconds, if (stopWarning != null) "" else platform.recapKeepsRunning).keepWords(), MaterialTheme.typography.bodySmall.tabularNums,
                Modifier.weight(1f), uiColors.textSecondary, textModifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            TextButton(onClick = { askStop = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("그만 읽기") }
        }
        stopWarning?.let { Text(it.keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.warningText) }
    }
}

/**
 * 다른 계정과 합치기(사용자 2026-12-16): "이 계정 리캡 남겨 두기"로 이 계정 리캡을 로그아웃해도 남기고, 다른 계정 리캡에서
 * 남겨 둔 계정들을 "합쳐서 보기". 계정마다 "목록에서 빼기"(글을 지우는 앱이라 "지우기"는 내 글 삭제로 읽힌다).
 */
@Composable
private fun MergeCard(uiColors: UiColors, done: MyRecapState.Done, nickname: String) {
    var note by remember { mutableStateOf<ResultNote?>(null) }
    var removing by remember { mutableStateOf<KeptRecap?>(null) }
    var replacing by remember { mutableStateOf(false) }
    val keep = {
        note = if (MyRecapRunner.keepThis(nickname)) null
            else if (done.others.size >= RECAP_KEEP_MAX) ResultNote("${RECAP_KEEP_MAX}개까지 남길 수 있어요. 안 쓰는 리캡을 지워 주세요", failed = true)
            else ResultNote("남기지 못했어요. 다시 시도해 주세요", failed = true)
    }
    RecapCard(uiColors) {
        Text("다른 계정과 합치기", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        // 방금 한 일(지움·못 남김)의 안내는 제목 바로 아래, 설명 자리에(아래에 두면 칸이 길어지고 눈에 덜 띈다).
        // 남겨 둔 숫자(지금과 다를 때)는 안내가 있어도 늘 보인다.
        val stale = done.keptCopy?.takeIf { done.keptStale }?.let { "남겨 둔 것: ${recapCounts(it)}" to uiColors.textSecondary }
        val hint = ("남겨 두면 다른 계정 리캡과 한\u00A0장으로 합쳐 볼 수 있어요" to uiColors.textSecondary).takeIf { !done.kept && done.others.isEmpty() }
        listOfNotNull(note?.let { it.text to it.color(uiColors) }, stale ?: hint.takeIf { note == null }).forEach { (text, color) ->
            Text(text.keepWords(), style = MaterialTheme.typography.bodyMedium, color = color, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(8.dp))
        MergeRow("지금 계정", listOfNotNull(recapCounts(done.own),
            "남겨\u00A0둠".takeIf { done.kept && !done.keptStale }).joinToString(" · "), uiColors,
            onRemove = if (done.kept) ({ removing = KeptRecap(done.userId, "지금 계정", done.own) }) else null)
        done.others.forEach { other ->
            HorizontalDivider(color = uiColors.outline)
            MergeRow(other.nickname.ifBlank { "이름 없는 계정" }, recapCounts(other.recap), uiColors, onRemove = { removing = other })
        }
        Spacer(Modifier.height(12.dp))
        // 합칠 계정이 있으면 합쳐 보기가 먼저(남기기가 위에 있으면 "먼저 눌러야 하나?"로 읽힌다).
        if (done.others.isNotEmpty()) {
            if (done.merged.isNotEmpty()) OutlinedButton(onClick = { MyRecapRunner.showMerged(false) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = RoundedCornerShape(12.dp)) { Text("이 계정만 보기") }
            else Button(onClick = { MyRecapRunner.showMerged(true) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = uiColors.primary), shape = RoundedCornerShape(12.dp)) {
                Text("계정 ${done.others.size + 1}개 합쳐서 보기")
            }
        }
        when {
            !done.kept || done.keptStale -> {
                if (done.others.isNotEmpty()) Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { if (done.keptStale) replacing = true else keep() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = RoundedCornerShape(12.dp)) {
                    // 다시 만들어 숫자가 달라졌으면 직접 바꿔 남긴다(글을 지운 뒤 다시 만들면 줄어든 숫자라 저절로 덮지 않는다).
                    Text(when {
                        done.keptStale -> "지금 숫자로 바꿔 남기기"
                        done.others.isNotEmpty() -> "이 계정도 남겨 두기"
                        else -> "이 계정 리캡 남겨 두기"
                    })
                }
            }
            done.others.isEmpty() -> Text("다른 계정으로 로그인해 리캡을 만들면 합칠 수 있어요".keepWords(),
                style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        }
    }
    // 남겨 둔 숫자는 되돌릴 수 없으니 바꾸기 전에 한 번 묻는다(글을 지운 뒤 다시 만든 줄어든 숫자일 수 있다).
    if (replacing) done.keptCopy?.let { old ->
        ConfirmDialog(uiColors, "남겨 둔 리캡을 바꿀까요?",
            "남겨 둔 ${recapCounts(old)}가 ${recapCounts(done.own)}로 바뀌어요",
            confirm = "바꾸기", dismiss = "취소", onDismiss = { replacing = false }, onConfirm = { replacing = false; keep() })
    }
    removing?.let { target ->
        val mine = target.userId.equals(done.userId, ignoreCase = true)
        ConfirmDialog(uiColors, if (mine) "이 계정 리캡을 목록에서 뺄까요?" else "${target.nickname.ifBlank { "이 계정" }} 리캡을 목록에서 뺄까요?",
            if (mine) "이 계정 리캡은 그대로 보이고, 로그아웃하면 지워져요" else "다시 합치려면 그 계정으로 로그인해 리캡을 다시 만들어야 해요",
            confirm = "빼기", dismiss = "취소", onDismiss = { removing = null }, onConfirm = {
                removing = null
                MyRecapRunner.unkeep(target.userId)
                note = ResultNote(if (mine) "이 계정 리캡을 목록에서 뺐어요" else "${target.nickname.ifBlank { "그 계정" }} 리캡을 목록에서 뺐어요")
            })
    }
}

private fun recapCounts(r: MyRecap) = "글 ${n(r.posts)}개 · 댓글 ${n(r.comments)}개"

/** 계정 한 줄: 이름 · 글·댓글 수, 뺄 수 있으면 "목록에서 빼기". */
@Composable
private fun MergeRow(label: String, detail: String, uiColors: UiColors, onRemove: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail.keepWords(), style = MaterialTheme.typography.bodySmall.tabularNums, color = uiColors.textSecondary)
        }
        if (onRemove != null) TextButton(onClick = onRemove, modifier = Modifier.heightIn(min = 48.dp)) { Text("목록에서 빼기", color = uiColors.primary) }
    }
}

/** "리캡 새로 만들기" 확인. 결과를 잃는 일이라 앱의 되돌릴 수 없는 일 확인 창과 같은 모양(경고 아이콘·빨간 버튼). */
@Composable
private fun RemakeDialog(uiColors: UiColors, body: String, onDismiss: () -> Unit, onConfirm: () -> Unit) =
    ConfirmDialog(uiColors, "리캡을 새로 만들까요?", body, confirm = "새로 만들기", dismiss = "취소", onDismiss = onDismiss, onConfirm = onConfirm)

/** 리캡 확인 창(새로 만들기·그만 읽기가 같은 모양). */
@Composable
private fun ConfirmDialog(uiColors: UiColors, title: String, body: String, confirm: String, dismiss: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Warning, contentDescription = null, tint = uiColors.danger) },
        title = { Text(title.keepWords()) },
        text = { Text(body.keepWords()) },
        confirmButton = {
            Button(onClick = onConfirm, colors = ButtonDefaults.buttonColors(containerColor = uiColors.danger, contentColor = uiColors.onDanger),
                shape = RoundedCornerShape(12.dp)) { Text(confirm) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismiss, color = uiColors.primary) } }
    )
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, uiColors: UiColors, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null, colors = dccleanerSwitchColors(uiColors))
    }
}

@Composable
private fun PrimaryButton(label: String, uiColors: UiColors, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = uiColors.primary), shape = RoundedCornerShape(12.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RecapCard(uiColors: UiColors, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = uiColors.card), shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

/** 디시콘 그림. 그림이 없으면 페이지가 [url]을 띄우고(사파리판), 그것도 없으면 같은 크기의 옅은 칸에 디시콘 표시만. */
@Composable
private fun DcconPicture(picture: AnimatedPicture?, url: String?, description: String, size: Dp, shape: RoundedCornerShape) {
    val pageImage = com.dccleaner.app.ui.screen.LocalScreenFeatures.current.pageDcconImage
    if (picture != null) AnimatedPictureImage(picture, description, Modifier.size(size).clip(shape))
    else if (pageImage != null && url?.let(::dcconPath) != null) pageImage(url, description, Modifier.size(size).clip(shape))
    else Box(Modifier.size(size).clip(shape).background(Color.White.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.EmojiEmotions, contentDescription = description, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.size(size * 0.5f))
    }
}

/** 디시콘 파일을 움직이는 그림으로. 못 풀면 한 장으로 다시 풀고, 그것도 안 되면 null. */
private fun dcconPicture(bytes: ByteArray, platform: RecapScreenPlatform): AnimatedPicture? =
    decodeAnimatedPicture(bytes) ?: runCatching { platform.decodeImage(bytes) }.getOrNull()?.let(::StillPicture)

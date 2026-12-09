package com.dccleaner.app.ui.recap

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
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.dccleaner.app.ui.shared.PinnedBottomBar
import com.dccleaner.app.ui.dialog.SubpageWork
import com.dccleaner.app.ui.dialog.keepWords
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.model.calculateQuote
import com.dccleaner.app.ranking.formatEta
import com.dccleaner.app.ranking.formatMinutes
import com.dccleaner.app.recap.MyRecap
import com.dccleaner.app.recap.MyRecapRunner
import com.dccleaner.app.recap.MyRecapState
import com.dccleaner.app.recap.RECAP_ZONE
import com.dccleaner.app.recap.formatShare
import com.dccleaner.app.recap.galleryShortName
import com.dccleaner.app.recap.kindLabel
import com.dccleaner.app.recap.recapEstimateSeconds
import com.dccleaner.app.recap.recapOpen
import com.dccleaner.app.recap.recapProgress
import com.dccleaner.app.recap.recapRange
import com.dccleaner.app.recap.recapTypeReason
import com.dccleaner.app.recap.recapTypeTitle
import com.dccleaner.app.recap.renderRecapImage
import com.dccleaner.app.recap.writeRecapPng
import com.dccleaner.app.ui.ranking.ResultNote
import com.dccleaner.app.ui.ranking.rememberRankingPlatform
import com.dccleaner.app.ui.screen.CommentDccons
import com.dccleaner.app.ui.theme.BusyBar
import com.dccleaner.app.ui.theme.dccleanerSwitchColors
import com.dccleaner.app.ui.theme.tabularNums
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** PC에서 리캡 이미지를 저장하는 폴더 이름(내려받기 폴더 안). */
private const val RECAP_SAVE_FOLDER = "디시클리너 리캡"

/** 보이는 칸 높이를 모를 때의 이야기 카드 높이. 카드마다 높이가 달라 넘길 때 아래 버튼이 들썩이지 않게 고정한다. */
private val STORY_HEIGHT = 380.dp


/** 카드마다 바꾸는 그라데이션(넘길 때 장이 바뀐 게 보이게). 모두 흰 글자가 읽히는 진한 색. 첫 장은 앱 아이콘·공유 이미지와 같은 파랑. */
private val STORY_COLORS = listOf(
    Color(0xFF2F9BEA) to Color(0xFF1F4FD6),
    Color(0xFF7B5CF0) to Color(0xFF4B34C8),
    Color(0xFFF0663A) to Color(0xFFC93A4E),
    Color(0xFF18A37E) to Color(0xFF0E6F86),
    Color(0xFFE04A8A) to Color(0xFF8B3CC4),
    Color(0xFF3B6FE0) to Color(0xFF2A3FA8),
    Color(0xFF1E2A5A) to Color(0xFF3A2D7A)
)

actual fun clearMyRecap() = MyRecapRunner.clear()

actual fun keepMyRecapOnlyFor(userId: String) = MyRecapRunner.keepOnlyFor(userId)

actual fun setMyRecapFastBusy(busy: Boolean) = MyRecapRunner.setFastBusy(busy)

actual fun myRecapWork(): SubpageWork = when (MyRecapRunner.state.value) {
    is MyRecapState.Loading -> SubpageWork.RUNNING
    is MyRecapState.Done -> SubpageWork.RESULT
    else -> SubpageWork.NONE
}

@Composable
actual fun myRecapBadge(): String? {
    val state by MyRecapRunner.state.collectAsState()
    return if (state is MyRecapState.Loading) "만드는 중" else null
}

private fun monthDay(date: LocalDate) = "${date.monthValue}월 ${date.dayOfMonth}일"
private fun n(value: Int) = "%,d".format(value)

/** 리캡 기간을 부르는 말: 올해 것이면 "올해", 1월에 보는 지난해 것이면 "2026년". */
internal fun recapYearLabel(from: LocalDate, today: LocalDate) = if (from.year == today.year) "올해" else "${from.year}년"

/** 소개 화면의 예상 시간 한 줄. 계정 전체 개수로 세어 실제는 이보다 짧거나 같다. 모르면 null. */
internal fun recapEstimateLine(posts: Int, comments: Int): String? = recapEstimateSeconds(posts, comments)?.let { s ->
    if (s < 60) "1분 안에 끝나요" else "길어도 ${formatMinutes(((s + 59) / 60).toInt())} 걸려요"
}

@Composable
actual fun myRecapVisible(): Boolean {
    val state by MyRecapRunner.state.collectAsState()
    return recapOpen(LocalDate.now(RECAP_ZONE)) || state is MyRecapState.Loading
}

@Composable
actual fun MyRecapContent(
    uiColors: UiColors,
    nickname: String,
    accountCounts: Pair<Int, Int>,
    onLogout: () -> Unit,
    fitHeight: Dp,
    modifier: Modifier
) {
    val state by MyRecapRunner.state.collectAsState()
    val today = LocalDate.now(RECAP_ZONE)
    val me = CommentDccons.cleaner?.getUserId().orEmpty()
    // 다른 계정으로 바뀌었으면 지난 계정의 리캡을 보이지 않는다.
    val owner = when (val s = state) {
        is MyRecapState.Loading -> s.userId
        is MyRecapState.Done -> s.userId
        is MyRecapState.Failed -> s.userId
        MyRecapState.Idle -> me
    }
    val shown = if (owner.equals(me, ignoreCase = true)) state else MyRecapState.Idle
    val start = rememberRecapStart(accountCounts)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        when (val s = shown) {
            MyRecapState.Idle -> IntroCard(uiColors, today, accountCounts, fitHeight, start)
            is MyRecapState.Loading -> LoadingCard(uiColors, s, today)
            is MyRecapState.Failed -> RecapCard(uiColors) {
                Text("리캡을 만들지 못했어요", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = uiColors.danger)
                Text(s.message.keepWords(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                // 로그인이 풀렸으면 다시 시도해도 같은 실패라 안내대로 로그아웃으로 보낸다.
                PinnedBottomBar {
                    if (s.loginExpired) PrimaryButton("로그아웃", uiColors, onClick = onLogout)
                    else PrimaryButton("다시 시도", uiColors, onClick = start)
                }
            }
            is MyRecapState.Done -> key(s.userId, s.run) {
                if (s.recap.total == 0) RecapCard(uiColors) {
                    Text("${recapYearLabel(s.recap.from, today)} 남아 있는 글·댓글이 없어요", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("지운 글·댓글은 리캡에 들어가지 않아요".keepWords(), style = MaterialTheme.typography.bodyMedium,
                        color = uiColors.textSecondary, modifier = Modifier.padding(top = 4.dp))
                    PinnedBottomBar { PrimaryButton("다시 만들기", uiColors, onClick = start) }
                } else DoneContent(uiColors, s, nickname, fitHeight, today, start)
            }
        }
    }
}

/** 리캡 읽기를 시작하고, 시작됐으면 플랫폼에 알린다(안드로이드는 앱을 내려도 계속 읽게 서비스를 띄운다). */
@Composable
private fun rememberRecapStart(accountCounts: Pair<Int, Int>): () -> Unit {
    val platform = rememberRankingPlatform()
    return remember(platform, accountCounts) {
        {
            MyRecapRunner.start(accountCounts = accountCounts)
            if (MyRecapRunner.state.value is MyRecapState.Loading) platform.onRecapStarted()
        }
    }
}

@Composable
private fun IntroCard(uiColors: UiColors, today: LocalDate, accountCounts: Pair<Int, Int>, fitHeight: Dp, start: () -> Unit) {
    val estimate = recapEstimateLine(accountCounts.first, accountCounts.second)
    // 버튼은 아래에 고정되고, 카드는 남은 칸을 채운다(아래 안내 줄: 간격 12 + 한 줄 20, 예상 시간 줄이 있으면 한 줄 더).
    val below = if (estimate != null) 52.dp else 32.dp
    val height = if (fitHeight.isSpecified) (fitHeight - below).coerceIn(200.dp, 560.dp) else 240.dp
    val from = recapRange(today).first
    // 큰 글씨에서 제목이 카드 아래로 잘리지 않게 높이는 최소로만 정한다(넘치면 카드가 늘고 화면이 스크롤된다).
    StoryFrame(Modifier.heightIn(min = height), STORY_COLORS[0]) {
        Text("${from.year}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.weight(1f))
        Text("${recapYearLabel(from, today)} 나는 디시에서\n뭘 했을까?".keepWords(), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold, color = Color.White)
        Spacer(Modifier.height(12.dp))
        Text("${recapYearLabel(from, today)} 남아 있는 내 글·댓글로 돌아봐요".keepWords(), style = MaterialTheme.typography.bodyMedium, color = Color.White)
    }
    PinnedBottomBar { PrimaryButton("리캡 만들기", uiColors, onClick = start) }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        estimate?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary, textAlign = TextAlign.Center) }
        Text("기기 안에서만 세고 어디에도 보내지 않아요", style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary,
            textAlign = TextAlign.Center)
    }
}

@Composable
private fun LoadingCard(uiColors: UiColors, state: MyRecapState.Loading, today: LocalDate) {
    RecapCard(uiColors) {
        // 삭제를 기다리는 동안은 그 까닭이 제목이다.
        Text(if (state.waiting) "다른 작업이 끝나길 기다리고 있어요" else "리캡을 만들고 있어요",
            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        // 목록은 오늘부터 거꾸로 읽는다. 줄 수가 바뀌지 않게 늘 세 줄을 둔다(숫자가 늘며 아래 버튼이 들썩이지 않게).
        val list = if (state.posts) "글 읽는 중" else "댓글 읽는 중"
        // 기다리는 동안은 "읽는 중"이 제목과 어긋나 어디까지 읽었는지만 말한다.
        val kind = if (state.posts) "글" else "댓글"
        Text(if (state.waiting) state.reached?.let { "$kind ${monthDay(it)}까지 읽었어요" } ?: "$kind 읽기 대기 중"
            else state.reached?.let { "$list · ${monthDay(it)}까지" } ?: list,
            style = MaterialTheme.typography.bodyMedium.tabularNums, color = uiColors.textSecondary, modifier = Modifier.padding(top = 4.dp))
        Text(if (state.waiting) "삭제·방명록이 끝나면 이어서 읽어요" else "글·댓글 ${n(state.found)}개 찾았어요",
            style = MaterialTheme.typography.bodyMedium.tabularNums, color = uiColors.textSecondary)
        // 갤창랭킹과 같은 남은 시간 줄. 처음 몇 초는 흔들려 계산 중으로 두고, 기다리는 동안은 비운다.
        val eta = formatEta(state.etaSeconds)
        Text(if (state.waiting) "" else eta ?: "남은 시간 계산 중…", style = MaterialTheme.typography.bodyMedium.tabularNums,
            color = if (eta != null) uiColors.primary else uiColors.textSecondary, fontWeight = if (eta != null) FontWeight.Bold else null,
            maxLines = 1, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Spacer(Modifier.height(14.dp))
        val (from, to) = recapRange(today)
        val fraction = recapProgress(state, from, to)
        // 기다리는 동안은 막대를 채우지 않고 움직이는 막대로(거의 찬 막대에 "기다리는 중"이 붙어 보이지 않게).
        if (fraction <= 0f || state.waiting) BusyBar(Modifier.fillMaxWidth(), color = uiColors.primary)
        else LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(), color = uiColors.primary, drawStopIndicator = {})
        Spacer(Modifier.height(14.dp))
        Text(rememberRankingPlatform().keepsRunningInBackground, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        PinnedBottomBar {
            OutlinedButton(onClick = MyRecapRunner::cancel, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = RoundedCornerShape(12.dp)) { Text("만들기 중단", color = uiColors.danger) }
        }
    }
}

@Composable
private fun DoneContent(
    uiColors: UiColors, done: MyRecapState.Done, nickname: String, fitHeight: Dp, today: LocalDate, start: () -> Unit
) {
    var summary by rememberSaveable { mutableStateOf(false) }
    if (!summary) Story(uiColors, done, fitHeight, today, onFinish = { summary = true })
    else Summary(uiColors, done.recap, nickname, fitHeight, start, onReplay = { summary = false })
}

@Composable
private fun Story(uiColors: UiColors, done: MyRecapState.Done, fitHeight: Dp, today: LocalDate, onFinish: () -> Unit) {
    val recap = done.recap
    // 이전·다음은 아래에 고정되고(사용자 2026-12-08), 카드는 남은 칸을 채운다. 아주 낮은 창은 220dp까지만 줄이고 스크롤.
    val cardHeight = if (fitHeight.isSpecified) fitHeight.coerceIn(220.dp, 560.dp) else STORY_HEIGHT
    // 낮은 카드(작은 폰·PC 최소 창)는 여백·큰 글자를 한 단계 줄이고 순위 줄을 줄인다.
    val compact = cardHeight < 320.dp
    val cards = storyCards(recap, compact, today)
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
            OutlinedButton(
                onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, enabled = pager.currentPage > 0,
                modifier = Modifier.heightIn(min = 52.dp), shape = RoundedCornerShape(12.dp)
            ) { Text("이전") }
            PrimaryButton(if (last) "요약 보기" else "다음", uiColors, Modifier.weight(1f), onClick = next)
        }
    }
}

private typealias StoryCard = @Composable ColumnScope.() -> Unit

/**
 * 카드 흐름(사용자 2026-12-08): 첫 댓글 → 총량·활동한 날 → 많이 간 갤 → 달력 → 말 → 댓글 습관 → 유형. 자료가 없는 장은 뺀다.
 * 카드 한 장에 숫자 하나: 머리말 → (가운데) 큰 숫자·한 줄 → 아래 짧은 줄. 위아래 빈 곳을 나눠 숫자가 가운데 온다.
 */
private fun storyCards(r: MyRecap, compact: Boolean, today: LocalDate): List<StoryCard> {
    val year = recapYearLabel(r.from, today)
    val cards = mutableListOf<StoryCard>()
    // 첫 댓글로 연다. 댓글이 없으면 첫 글로.
    (r.firstComment?.let { it to "댓글" } ?: r.firstPost?.let { it to "글" })?.let { (first, what) ->
        cards += {
            StoryHead("$year 첫 $what")
            Spacer(Modifier.weight(1f))
            StoryBig(monthDay(first.date), compact = compact)
            StoryLine(first.gallery)
            if (first.text.isNotBlank()) Text("“${first.text.trim()}”", style = MaterialTheme.typography.bodyLarge, color = Color.White,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 12.dp))
            Spacer(Modifier.weight(1f))
            if (what == "댓글") r.firstPost?.let { StoryNote("첫 글은 ${monthDay(it.date)} · ${if (it.gallery == first.gallery) "같은 갤러리" else it.gallery}") }
        }
    }
    cards += {
        StoryHead("$year 디시에 남긴 글·댓글")
        Spacer(Modifier.weight(1f))
        StoryBig("${n(r.total)}개", compact = compact)
        StoryLine("글 ${n(r.posts)}개 · 댓글 ${n(r.comments)}개")
        Spacer(Modifier.weight(1f))
        val days = ChronoUnit.DAYS.between(r.from, r.to).toInt() + 1
        StoryNote("${n(r.activeDays)}일 활동 · ${n(days)}일 중 ${Math.round(r.activeDays * 100.0 / days)}%")
        StoryNote("지금 남아 있는 글·댓글 기준")
    }
    r.topGalleries.firstOrNull()?.let { top ->
        cards += {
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
    r.busiestMonth?.let { month ->
        cards += {
            StoryHead("가장 바빴던 달")
            Spacer(Modifier.weight(1f))
            StoryBig("${month}월", compact = compact)
            StoryLine("한 달에 ${n(r.busiestMonthCount)}개")
            Spacer(Modifier.weight(1f))
            r.busiestDay?.let { StoryNote("가장 많이 쓴 날 ${monthDay(it)} · ${n(r.busiestDayCount)}개") }
            StoryNote(if (r.longestStreak >= 2) "가장 길게는 ${n(r.longestStreak)}일 연속" else "하루씩 띄엄띄엄 썼어요")
            Spacer(Modifier.height(if (compact) 8.dp else 12.dp))
            MonthBars(r, compact)
        }
    }
    val extras = listOfNotNull(r.laughs.takeIf { it > 0 }?.let { "ㅋ를 ${n(it)}번 쳤어요" }, r.dcconPercent?.takeIf { it > 0 }?.let { "디시콘 댓글 $it%" })
    if (r.words.isNotEmpty() || extras.isNotEmpty()) cards += {
        StoryHead("자주 쓴 말")
        Spacer(Modifier.weight(1f))
        if (r.words.isEmpty()) {
            StoryBig(if (r.laughs > 0) "ㅋ ${n(r.laughs)}번" else extras.first(), small = true, compact = compact)
            StoryLine(if (r.laughs > 0) "${year} 친 ㅋ" else "두 번 넘게 쓴 말은 없어요")
        } else {
            val (word, count) = r.words.first()
            StoryBig(word, small = true, compact = compact)
            StoryLine("1위 · ${n(count)}번 썼어요")
            Spacer(Modifier.height(if (compact) 8.dp else 16.dp))
            RankRows(r.words.drop(1).map { (w, c) -> w to "${n(c)}번" }.take(if (compact) 2 else 4))
        }
        Spacer(Modifier.weight(1f))
        if (r.words.isNotEmpty() && extras.isNotEmpty()) StoryNote(extras.joinToString(" · "))
    }
    if (r.comments > 0) cards += {
        StoryHead("댓글 습관")
        Spacer(Modifier.weight(1f))
        if (r.commentedPosts > 0) {
            StoryBig("${n(r.commentedPosts)}개", compact = compact)
            StoryLine("글에 댓글을 달았어요")
        } else {
            StoryBig("${n(r.comments)}개", compact = compact)
            StoryLine("댓글을 남겼어요")
        }
        Spacer(Modifier.weight(1f))
        // 아래는 두 줄까지: 한 글 최다·글댓비 / 내 글에 단 댓글 비율.
        listOfNotNull(r.mostCommentsOnOnePost.takeIf { it >= 2 }?.let { "한 글에 최다 ${n(it)}개" }, r.ratioText?.let { "글댓비 $it" })
            .takeIf { it.isNotEmpty() }?.let { StoryNote(it.joinToString(" · ")) }
        r.ownPostCommentPercent?.takeIf { r.posts > 0 }?.let { StoryNote("댓글 중 내 글에 단 것 $it%") }
    }
    cards += {
        StoryHead("${year}의 나는")
        Spacer(Modifier.weight(1f))
        StoryBig(recapTypeTitle(r), small = true, compact = compact)
        StoryLine(recapTypeReason(r))
        Spacer(Modifier.weight(1f))
    }
    return cards
}

/** 2위부터의 순위 줄(1위는 위에 크게). 갤러리·자주 쓴 말 카드가 같은 모양을 쓴다. */
@Composable
private fun RankRows(rows: List<Pair<String, String>>) {
    rows.forEachIndexed { i, (name, value) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 2}", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.width(24.dp))
            Text(name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(value, color = Color.White, style = MaterialTheme.typography.bodyMedium.tabularNums)
        }
    }
}

@Composable
private fun ColumnScope.MonthBars(r: MyRecap, compact: Boolean) {
    val max = r.monthly.maxOrNull()?.takeIf { it > 0 } ?: 1
    // 낮은 카드에서는 막대 자리를 줄여 달 숫자까지 카드 안에 들게 한다.
    Row(Modifier.fillMaxWidth().height(if (compact) 60.dp else 72.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        r.monthly.forEachIndexed { m, count ->
            Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                // 막대는 달 숫자를 뺀 자리 안에서만 자란다(큰 글씨에서 막대가 숫자를 덮지 않게).
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(maxOf(0.1f, count.toFloat() / max)).clip(RoundedCornerShape(3.dp))
                        .background(if (m + 1 == r.busiestMonth) Color.White else Color.White.copy(alpha = 0.4f)))
                }
                Text("${m + 1}", style = MaterialTheme.typography.labelSmall, color = Color.White, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun StoryHead(text: String) =
    // 오른쪽 위 "n / 7" 자리를 비워 둔다.
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Color.White, modifier = Modifier.padding(end = 52.dp))

@Composable
private fun StoryBig(text: String, small: Boolean = false, compact: Boolean = false) =
    // 긴 갤러리 이름·말이 낱말 중간에서 끊기지 않게 띄어쓰기에서만 줄을 바꾼다.
    Text(text.keepWords(), style = with(MaterialTheme.typography) { if (small) (if (compact) headlineMedium else headlineLarge) else (if (compact) displaySmall else displayMedium) },
        fontWeight = FontWeight.Bold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)

@Composable
private fun StoryLine(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.padding(top = 8.dp))

@Composable
private fun StoryNote(text: String, modifier: Modifier = Modifier) =
    Text(text.keepWords(), style = MaterialTheme.typography.bodyMedium, color = Color.White, modifier = modifier)

@Composable
private fun StoryFrame(modifier: Modifier, colors: Pair<Color, Color>, inset: Dp = 24.dp, content: @Composable ColumnScope.() -> Unit) {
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
    uiColors: UiColors, recap: MyRecap, nickname: String, fitHeight: Dp, start: () -> Unit, onReplay: () -> Unit
) {
    val platform = rememberRankingPlatform()
    val measurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()
    // 글자 재기는 한 번에 한 곳만(미리보기와 저장이 겹치지 않게).
    val renderLock = remember { Mutex() }
    var showNick by rememberSaveable { mutableStateOf(false) }
    var hideGalleries by rememberSaveable { mutableStateOf(false) }
    // 공유 이미지는 요약 한 장(사용자 2026-12-08: 유형 이미지는 요약과 겹쳐 뺌).
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<ResultNote?>(null) }
    var savedOnce by remember { mutableStateOf(false) }
    val shownNick = nickname.takeIf { showNick && it.isNotBlank() }
    fun render(nick: String?, hide: Boolean) = renderRecapImage(recap, nick, hide, measurer, platform.rankingFont)
    LaunchedEffect(recap, shownNick, hideGalleries) {
        preview = null
        preview = renderLock.withLock { withContext(Dispatchers.Default) { render(shownNick, hideGalleries) } }
    }
    val fileName = "내디시리캡_${recap.from.year}_${"%02d%02d".format(recap.to.monthValue, recap.to.dayOfMonth)}.png"

    fun export(share: Boolean) {
        busy = true
        note = null
        val (nick, hide) = shownNick to hideGalleries
        scope.launch {
            note = runCatching {
                withContext(NonCancellable) {
                    val image = renderLock.withLock { withContext(Dispatchers.Default) { render(nick, hide) } }
                    val write = { out: java.io.OutputStream -> writeRecapPng(image, out) }
                    ResultNote(if (share) platform.shareImage(fileName, write) ?: platform.saveImage(fileName, RECAP_SAVE_FOLDER, write)
                        else platform.saveImage(fileName, RECAP_SAVE_FOLDER, write))
                }
            }.getOrElse { ResultNote("이미지를 저장하지 못했어요. 다시 시도해 주세요", failed = true) }
            if (note?.failed == false && !share) savedOnce = true
            busy = false
        }
    }

    // 저장·공유 버튼 줄은 다른 탭처럼 아래에 고정하고, 나머지는 화면 전체 스크롤로 민다(안쪽 상자만 스크롤하지 않게).
    // 보이는 칸 높이를 알면 미리보기를 그 안에 맞춘다.
    val pinned = fitHeight.isSpecified
    Column {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RecapCard(uiColors) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val bitmap = preview
                    // 큰 화면에서는 미리보기 전체가 버튼 줄 위에 들어오게 줄이고, 작은 화면은 읽을 수 있는 크기(260dp)를 지키고 스크롤.
                    val maxHeight = if (pinned) (fitHeight - 100.dp).coerceAtLeast(260.dp) else Dp.Unspecified
                    val frame = Modifier.widthIn(max = 360.dp).heightIn(max = maxHeight).aspectRatio(0.8f).clip(RoundedCornerShape(16.dp))
                    if (bitmap != null) Image(bitmap, contentDescription = "리캡 요약 이미지 미리보기", contentScale = ContentScale.Fit, modifier = frame)
                    else Box(frame.background(uiColors.surfaceVariant))
                }
                // 다시 보기는 미리보기 바로 아래 가운데에(사용자 2026-12-09: 카드 위 한 줄에 혼자 붙어 어색했음, 시안 채점 1등).
                Spacer(Modifier.height(4.dp))
                TextButton(onClick = onReplay, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                    Icon(Icons.Rounded.Replay, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("카드 다시 보기")
                }
                Spacer(Modifier.height(12.dp))
                ToggleRow("닉네임 보이기", showNick, uiColors) { showNick = it }
                HorizontalDivider(color = uiColors.outline)
                ToggleRow("갤러리 이름 가리기", hideGalleries, uiColors) { hideGalleries = it }
            }

            // 맨 아래 보조 동작은 갤창랭킹 "어떻게 셌나요?"처럼 회색 글자로(위 카드 버튼·고정 버튼보다 낮게).
            TextButton(onClick = start, modifier = Modifier.fillMaxWidth()) { Text("리캡 새로 만들기", color = uiColors.textSecondary) }
        }
      PinnedBottomBar { Column {
        note?.let { Text(it.text, style = MaterialTheme.typography.bodySmall, color = it.color(uiColors), modifier = Modifier.padding(bottom = 8.dp)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (platform.canShare) {
                // 저장이 주 버튼(사용자 2026-12-08), 공유는 보조.
                OutlinedButton(onClick = { export(share = true) }, enabled = !busy, shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.heightIn(min = 52.dp)) { Text("공유하기") }
                PrimaryButton(if (busy) "만드는 중…" else "이미지 저장", uiColors, Modifier.weight(1f), enabled = !busy) { export(share = false) }
            } else {
                if (savedOnce) OutlinedButton(onClick = { platform.showSavedImages(RECAP_SAVE_FOLDER) }, shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.heightIn(min = 52.dp)) { Text("폴더 열기") }
                PrimaryButton(if (busy) "저장 중…" else "이미지 저장", uiColors, Modifier.weight(1f), enabled = !busy) { export(share = false) }
            }
        }
      } }
    }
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

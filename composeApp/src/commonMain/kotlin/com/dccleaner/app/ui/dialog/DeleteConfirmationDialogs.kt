package com.dccleaner.app.ui.dialog

import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.lazy.rememberLazyListState
import com.dccleaner.app.ui.proxy.ULTRA_STRONG
import com.dccleaner.app.ui.theme.tabularNums
import com.dccleaner.app.ui.theme.SoftButton
import com.dccleaner.app.ui.theme.PrimaryButton
import com.dccleaner.app.ui.theme.ignoringEarlyPress
import com.dccleaner.app.ui.theme.IconChip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.sp
import androidx.compose.material3.LocalTextStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.model.ProxyCleanerQuote
import com.dccleaner.app.model.fastBudgetCounts
import com.dccleaner.app.model.calculateQuote
import com.dccleaner.app.model.formatWon
import com.dccleaner.app.model.ProxyGalleryHint
import com.dccleaner.app.model.PROXY_TOO_MANY_GALLERIES_MESSAGE
import com.dccleaner.app.ui.proxy.UltraButton

/** Extra checks shown when the deletion runs on the proxy cleaner server. */
data class ProxyStartSummary(
    val estimatedCount: Int,
    val estimateIsUpperBound: Boolean,
    /** Available deletion count. */
    val balance: Long?,
    val activeJob: Boolean,
    val starting: Boolean,
    val speedMultiplier: Int?,
    val pricing: ProxyCleanerPricing? = null,
    /** 충전 탭에 채워 넣을 갤로그 글·댓글 수. */
    val chargePostCount: Int = 0,
    val chargeCommentCount: Int = 0,
    /** 남은 삭제 개수를 다시 읽는 중. */
    val refreshing: Boolean = false,
    /** [activeJob] 중 이 계정 작업을 중단했고 정산을 기다리는 중("마무리 중"). */
    val settling: Boolean = false,
    /** 고른 갤러리 수 안내. [ProxyGalleryHint.TooMany]면 시작하지 않는다. */
    val galleryHint: ProxyGalleryHint? = null
) {
    /** 충전 탭이 채울 개수(계정 전체 − 잔고)의 견적. 잔고로 다 지울 수 있으면 null. 최소 결제 금액이 있어 개수가 더 늘 수 있다. */
    val chargeQuote: ProxyCleanerQuote?
        get() = fastBudgetCounts(chargePostCount, chargeCommentCount, balance)
            .takeIf { it.first + it.second > 0 }?.let { pricing?.calculateQuote(it.first, it.second) }
}

/** 글+댓글을 함께 지울 때 시작 확인 창의 한 단계. */
data class DeleteDialogPhase(val label: String, val galleryNames: List<String>, val filters: List<String>)

/** 이 창의 주인공: 몇 개를 지우나(크게), 얼마나 걸리나(그 아래). [text]는 [directEstimateText] 모양. */
@Composable
private fun EstimateHero(text: String, uiColors: UiColors, showTime: Boolean, total: Int? = null) {
    Column(Modifier.fillMaxWidth()) {
        Text(if (total != null) "전체 ${formatNumber(total.toLong())}개 중" else "삭제 대상", style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
        BasicText(text.substringBefore('\n').replace("\u2060", "").removePrefix("삭제 대상 "),
            style = MaterialTheme.typography.headlineMedium.tabularNums.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface),
            maxLines = 1, autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = if (LocalDensity.current.fontScale >= 1.2f) 24.sp else 32.sp))
        if (showTime) text.substringAfter('\n', "").takeIf { it.isNotEmpty() }?.let {
            Text(it, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
        }
    }
}

/** 지울 종류 하나: 갤러리(누르면 전부 펼침)와 적용 조건 전부. 조건은 접지 않는다. */
@Composable
private fun PhaseSummary(index: Int?, phase: DeleteDialogPhase, uiColors: UiColors, restrictedNote: Boolean = false, galleryCount: Int = phase.galleryNames.size) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth()) {
        // 차례로 지울 때는 순서 번호, 아니면 종류 그림.
        if (index != null) Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f), CircleShape), contentAlignment = Alignment.Center) {
            Text("${index + 1}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        } else IconChip(if (phase.label == "게시글") Icons.AutoMirrored.Filled.Article else Icons.AutoMirrored.Filled.Chat)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { expanded = !expanded }.heightIn(min = 48.dp),
                verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text("${phase.label} · 갤러리 ${formatNumber(galleryCount.toLong())}개".keepWords(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (!expanded) GallerySummaryLine(phase.galleryNames, uiColors)
                }
                Icon(
                    if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, tint = uiColors.textSecondary,
                    contentDescription = if (expanded) "${phase.label} 갤러리 접기" else "${phase.label} 갤러리 펼치기"
                )
            }
            if (expanded) phase.galleryNames.forEach { Text(it, Modifier.padding(bottom = 6.dp), style = MaterialTheme.typography.bodyMedium) }
            Spacer(Modifier.height(4.dp))
            // 거르는 조건은 무엇이 지워지는지라 진하게, "조건 없이"는 보통.
            phase.filters.ifEmpty { listOf("조건 없이 모두 지워요") }.forEach {
                ConditionBullet(it, if (phase.filters.isEmpty()) uiColors.textSecondary else MaterialTheme.colorScheme.onSurface)
            }
            if (restrictedNote) ConditionBullet("삭제 제한 말머리 글: 작업 중에 물어봐요", uiColors.textSecondary)
        }
    }
}

/** "갤1 · 갤2 외 N개" 한 줄. 좁거나 글씨가 크면 이름만 말줄임하고 "외 N개"는 늘 다 보인다("외 1…"로 잘리지 않게). */
@Composable
private fun GallerySummaryLine(names: List<String>, uiColors: UiColors) {
    Row {
        Text(names.take(2).joinToString(" · "), Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = uiColors.textSecondary)
        if (names.size > 2) Text(" 외 ${formatNumber((names.size - 2).toLong())}개", maxLines = 1, softWrap = false, color = uiColors.textSecondary)
    }
}

/** 조건 한 줄. 줄이 넘치면 글머리표 뒤에 맞춰 낱말 단위로 바꾼다(정규식·작성일 문장이 길어 좁은 창에서 두 줄이 된다). */
@Composable
internal fun ConditionBullet(text: String, color: Color) = Text(
    "• $text".keepWords(), Modifier.padding(top = 2.dp),
    color = color,
    style = MaterialTheme.typography.bodyMedium.copy(textIndent = TextIndent(restLine = 12.sp))
)

@Composable
fun StartDeletionDialog(
    uiColors: UiColors,
    deleteType: String,
    selectedGalleryCount: Int,
    selectedGalleryNames: List<String>,
    checkingSession: Boolean,
    questionPostsMayBeExcluded: Boolean,
    activeFilters: List<String>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    proxy: ProxyStartSummary? = null,
    onCharge: () -> Unit = {},
    useProxy: Boolean = false,
    /** 계정에 남은 댓글 수. 없으면 댓글도 지우라고 권하지 않는다. */
    remainingCommentCount: Int = 0,
    onAddComments: () -> Unit = {},
    /** 글만 지우려 할 때 댓글도 함께 지우라고 권할지. */
    adviseAddComments: Boolean = false,
    /** 글+댓글을 함께 지울 때의 단계. 비어 있으면 한 종류만 지운다. */
    phases: List<DeleteDialogPhase> = emptyList(),
    /** 일반 삭제의 (로그인 때 글·댓글 수 합, 갤러리 일부·조건 때문에 더 적을 수 있는지). 모르면 null. */
    directEstimate: Pair<Int, Boolean>? = null,
    /** 2Captcha 키가 있어 캡챠를 자동으로 푸는지. 없으면 예상 시간에 "직접 풀면 더 걸린다"를 붙인다. */
    twoCaptchaConfigured: Boolean = false,
    /** [directEstimate] 중 조건 때문에 절반 속도로 지우는 개수. */
    directHalvedCount: Int = 0,
    /** 일부만 지울 때 개수 대신 크게 보일 말([deleteScopeTitle]), 전부면 null. */
    directSubset: String? = null,
    /** 끝나면 방명록에 가동 기록을 남기는지(더보기 설정). 초고속은 남기지 않아 알리지 않는다. */
    recordGuestbookLog: Boolean = false,
    /** 남은 삭제 개수를 못 읽었을 때 "다시 확인". null이면 버튼이 없다. */
    onRetryBalance: (() -> Unit)? = null
) {
    val activeProxy = proxy?.takeIf { useProxy }
    val needsCharge = activeProxy != null && !activeProxy.activeJob && activeProxy.balance != null &&
        activeProxy.balance < 1L
    val proxyBlocked = proxy?.activeJob == true || proxy?.starting == true ||
        (activeProxy != null && (activeProxy.balance == null || activeProxy.galleryHint == ProxyGalleryHint.TooMany))
    val targetLabel = if (deleteType == "posting") "게시글" else "댓글"
    // 폰을 눕히면 창이 낮아 큰 글씨와 같은 문제가 생긴다. 창 안에서 높이를 재면 안 된다: 안드로이드 창은 내용에 맞춰 줄어드니
    // 줄어든 높이로 글자를 줄이고, 그래서 또 줄어 창이 끝없이 떨린다(2026-12-23). 40dp는 창 위아래 여백.
    val short = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } - 40.dp < 400.dp

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(20.dp).heightIn(max = 760.dp),
            color = uiColors.card,
            shape = MaterialTheme.shapes.extraLarge
        ) {
            // 좁거나 큰 글씨면 제목·개수를 줄여 조건이 첫 화면에 들어오게 한다.
            val tight = short || LocalDensity.current.fontScale >= 1.2f
            // 아주 큰 글씨면 무엇을 지우는지가 먼저 보이게 걸리는 시간을 아래로 보낸다.
            val timeLast = short || LocalDensity.current.fontScale >= 1.6f
            val guestbookNote = "끝나면 내 방명록에 기록해요".keepWords().takeIf { recordGuestbookLog && !useProxy }
            val listState = rememberLazyListState()
            Column {
                Box(Modifier.weight(1f, fill = false)) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = if (tight) 20.dp else 24.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(if (tight) 14.dp else 20.dp)
                ) {
                    // 몇 개를 지우고 얼마나 걸리는지는 시작 전에 가장 먼저 볼 것이라 제목 바로 아래에 크게 둔다(초고속은 개수만).
                    val estimate = if (proxy != null && useProxy) "삭제 대상 ${if (proxy.estimateIsUpperBound) "최대 " else ""}${formatNumber(proxy.estimatedCount.toLong())}개"
                        else directEstimateText(directEstimate, twoCaptchaConfigured, directHalvedCount, directSubset)
                    item {
                        // 좁은 창에서 "삭제할까/요?"로 끊기지 않게 어구 사이에서 줄을 바꾼다.
                        // 초고속은 "동시에"를 제목에 둔다(사용자 2026-12-03, 아래 회색 줄을 옮김).
                        Text(when {
                            phases.isEmpty() -> "${targetLabel}을 삭제할까요?".keepWords()
                            phases.size == 1 -> "${phases[0].label}을 삭제할까요?".keepWords()
                            useProxy -> "글과 댓글을\n동시에 삭제할까요?".keepWords()
                            else -> "${phases.joinToString("과 ") { it.label }}을\n차례로 삭제할까요?".keepWords()
                        }.let { if (short) it.replace('\n', ' ') else it }, style = if (tight) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    estimate?.let { item { EstimateHero(it, uiColors, showTime = !timeLast, total = directEstimate?.first?.takeIf { directSubset != null && !(proxy != null && useProxy) }) } }
                    // 삭제 제한 말머리 글 안내는 게시글에만 해당하므로 그 조건 목록에 붙인다.
                    if (phases.isEmpty()) item {
                        PhaseSummary(null, DeleteDialogPhase(targetLabel, selectedGalleryNames, activeFilters), uiColors, questionPostsMayBeExcluded, selectedGalleryCount)
                    } else phases.forEachIndexed { index, phase ->
                        item { PhaseSummary(index.takeUnless { useProxy || phases.size == 1 }, phase, uiColors, questionPostsMayBeExcluded && phase.label == "게시글") }
                    }
                    if (timeLast) estimate?.substringAfter('\n', "")?.takeIf { it.isNotEmpty() }?.let {
                        item { Text(it, style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary) }
                    }
                    // 아주 큰 글씨·눕힌 폰에서는 버튼 위에 고정하면 무엇을 지우는지가 가려져 목록 끝에 둔다.
                    if (guestbookNote != null && timeLast) item {
                        Text(guestbookNote, style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
                    }
                    // 방식은 클리너 탭 "어떻게 지울까요"에서 고르고, 이 창은 고른 방식만 보여 준다(사용자 2026-12-07: 스위치 없앰).
                    // 일반을 골랐으면 초고속 상자를 두지 않는다. 초고속을 골랐는데 최근부터 삭제 때문에 못 쓰면 그 까닭과 해결 버튼만 둔다.
                    if (proxy != null && useProxy) item {
                        Row(Modifier.fillMaxWidth()) {
                            IconChip(Icons.Default.Bolt, Color.White, SolidColor(ULTRA_STRONG))
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("초고속 삭제", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                val speed = proxy.speedMultiplier?.takeIf { it > 1 }
                                    ?.let { "평균 ${it}배 빠르게" } ?: "더 빠르게"
                                Text(
                                    "캡챠 없이 $speed".keepWords() + "\n" + (if (com.dccleaner.app.ui.screen.LocalScreenFeatures.current.inBrowser) "페이지를 닫아도 계속 지워요" else "앱을 꺼도 계속 지워요").keepWords(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = uiColors.textSecondary
                                )
                                if (proxy.galleryHint == ProxyGalleryHint.SuggestAll) Text(
                                    "전부 고르면 더 빨리 지워요",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = uiColors.textSecondary
                                )
                                // 조건은 저장돼 다음에도 켜진 채라 설정을 다시 안 열어도 여기서 알 수 있게 한다.
                                newestFirstSlowNotice(if (phases.isEmpty()) activeFilters else phases.flatMap { it.filters })?.let {
                                    Text(it.keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.warningText)
                                }
                                if (useProxy) {
                                    // 갤러리가 너무 많으면 시작할 수 없어 빨간 안내가 카드 마지막 줄이 되게 잔고 안내를 숨긴다.
                                    val tooMany = !proxy.activeJob && proxy.galleryHint == ProxyGalleryHint.TooMany
                                    val warning = when {
                                        // 무엇이 도는지는 아래 버튼이 말한다("초고속 삭제 마무리 중"·"진행 중").
                                        proxy.activeJob -> "끝나면 시작할 수 있어요"
                                        proxy.galleryHint == ProxyGalleryHint.TooMany -> PROXY_TOO_MANY_GALLERIES_MESSAGE
                                        proxy.balance == null -> "남은 개수를 못 읽었어요"
                                        else -> null
                                    }
                                    if (warning != null) Row(verticalAlignment = Alignment.CenterVertically) {
                                        // 작업이 끝나길 기다리는 건 오류가 아니라 주황으로 둔다.
                                        // 갤러리 안내는 카드 다른 줄과 같은 크기로 둔다.
                                        Text(warning.keepWords(), Modifier.weight(1f), color = if (proxy.activeJob) uiColors.warningText else uiColors.danger,
                                            style = if (tooMany) MaterialTheme.typography.bodySmall else LocalTextStyle.current,
                                            fontWeight = if (tooMany) null else FontWeight.Medium)
                                        if (!proxy.activeJob && proxy.balance == null && onRetryBalance != null) {
                                            TextButton(onClick = onRetryBalance, enabled = !proxy.refreshing) {
                                                Text(if (proxy.refreshing) "확인 중…" else "다시 확인")
                                            }
                                        }
                                    }
                                    val partial = !tooMany && !proxy.activeJob && !needsCharge && proxy.balance != null && proxy.balance < proxy.estimatedCount
                                    val quote = proxy.chargeQuote
                                    // 결제 전에 금액을 먼저 보여 준다. 잔고가 없는 건 오류가 아니라 다음 단계다.
                                    if ((needsCharge || partial) && !proxy.activeJob) Surface(
                                        color = uiColors.surfaceVariant,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = if (partial) 4.dp else 12.dp)) {
                                            Text(
                                                (if (needsCharge && tooMany) "갤러리를 다시 고른 뒤 시작할\u00A0수\u00A0있어요"
                                                else if (needsCharge) "충전하면 바로 시작할 수 있어요"
                                                else "남은 ${formatNumber(proxy.balance ?: 0L)}개만 지우고 멈춰요").keepWords(),
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            val quoteText = quote?.let { "${formatNumber(it.creditedCount)}개 충전 · ${formatWon(it.finalPrice.toDouble())}" }
                                            // 일부만 지울 때는 금액과 충전 버튼을 한 줄로(잔고가 없으면 아래 큰 버튼이 충전한다).
                                            // 글씨를 키워 두 줄이 되면 알약 모양 버튼 모서리가 첫 글자를 잘라 낸다. 네모로 두고 낱말 단위로 줄을 바꾼다.
                                            if (partial) TextButton(onClick = onCharge, contentPadding = PaddingValues(0.dp), shape = RectangleShape) {
                                                Text("${quoteText?.replace("개 충전", "개 충전하기") ?: "충전하기"} ›".keepWords(), fontWeight = FontWeight.Bold)
                                            } else if (quoteText != null) Text(quoteText, color = uiColors.primary, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    if (!tooMany) Text(
                                        proxy.balance?.takeIf { !needsCharge && !partial && !proxy.activeJob }
                                            ?.let { "남은 ${formatNumber(it)}개 중 지운 만큼만 빠져요" }?.keepWords() ?: "지운 만큼만 빠져요",
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }
                    if (proxy != null && !useProxy && proxy.activeJob) item {
                        // 일반 시작 버튼은 그대로 두고(꺼짐) 무엇을 기다리는지 여기서 말한다.
                        Text((if (proxy.settling) "초고속 마무리가 끝나면 시작할 수 있어요" else "초고속 삭제가 끝나면 시작할 수 있어요").keepWords(),
                            color = uiColors.warningText, fontWeight = FontWeight.Medium)
                    }
                    // 초고속 카드의 잔고·충전 안내를 밀어내지 않게 카드 아래에 둔다. 잔고가 없으면 어차피 충전부터 해야 하니 안내하지 않는다.
                    if (adviseAddComments && remainingCommentCount > 0 && activeProxy?.activeJob == false &&
                        (activeProxy.balance ?: 0L) > 0) item { AddCommentsAdvice(uiColors, onAddComments) }
                }
                // 조건이 더 있으면 글 끝이 흐려져 아래로 이어진다는 것이 보인다.
                if (listState.canScrollForward) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(36.dp)
                    .background(Brush.verticalGradient(listOf(uiColors.card.copy(alpha = 0f), uiColors.card))))
                }
                if (listState.canScrollForward) HorizontalDivider(color = uiColors.outline)
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp)) {
                    // 스위치가 더보기에 있어 켜 둔 걸 잊을 수 있다. 본인 계정으로 글이 써지니 목록이 길어도 늘 보이게 여기서 알린다.
                    if (guestbookNote != null && !timeLast) Text(guestbookNote, Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        color = uiColors.textSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                    // 누르기 바로 전에 읽게 버튼 위에 고정한다(목록이 길어도 늘 보인다).
                    Text("지운 글·댓글은 되돌릴 수 없어요", Modifier.fillMaxWidth().padding(bottom = 12.dp), color = uiColors.danger,
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                    val confirm = ignoringEarlyPress(onConfirm)
                    val charge = ignoringEarlyPress(onCharge)
                    val start: @Composable (Modifier, Boolean) -> Unit = { modifier, brief ->
                        if (activeProxy != null && !needsCharge) UltraButton(
                            text = when {
                                activeProxy.starting -> "초고속 삭제 요청 중…"
                                activeProxy.activeJob -> activeJobLabel(activeProxy)
                                else -> "초고속 삭제 시작"
                            },
                            onClick = confirm,
                            enabled = !checkingSession && !proxyBlocked,
                            modifier = modifier
                        ) else PrimaryButton(
                            when {
                                needsCharge -> "삭제 개수 충전하기"
                                checkingSession -> if (brief) "확인 중…" else "로그인 상태 확인 중…"
                                else -> "삭제 시작"
                            },
                            onClick = if (needsCharge) charge else confirm,
                            enabled = needsCharge || (!checkingSession && !proxyBlocked),
                            danger = !needsCharge, tight = true, modifier = modifier
                        )
                    }
                    BoxWithConstraints {
                        val narrow = maxWidth / LocalDensity.current.fontScale
                        // "삭제 시작"은 짧아 더 좁아도 나란히 들어간다(쌓으면 지울 것이 화면 밖으로 밀린다).
                        // 로그인 확인이 끝날 때 배치가 바뀌면 "돌아가기"를 누르려던 손가락 밑에 "삭제 시작"이 오므로 확인 중인지는 보지 않는다.
                        val short = activeProxy == null
                        if (narrow >= 215.dp || short && narrow >= 170.dp) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SoftButton("돌아가기", onDismiss, Modifier.weight(1f), tight = true)
                            start(Modifier.weight(if (narrow >= 215.dp) 1.8f else 1.1f), narrow < 215.dp)
                        } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            start(Modifier.fillMaxWidth(), false)
                            SoftButton("돌아가기", onDismiss, Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

/** 초고속 삭제를 글만 하려는 사람에게 댓글도 함께 지우라고 권한다. 고르는 건 사용자 몫이라 아래 '초고속 삭제 시작'은 그대로 둔다. */
@Composable
private fun AddCommentsAdvice(uiColors: UiColors, onAddComments: () -> Unit) {
    Surface(
        color = uiColors.primary.copy(alpha = 0.08f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("댓글도 동시에 지우면 더 빨라요", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, color = uiColors.primary)
            Text("글과 댓글을 동시에 지워서 따로 지우는 것보다 빨리 끝나요.",
                style = MaterialTheme.typography.bodyMedium)
            SoftButton("댓글도 동시에 지우기", onAddComments, Modifier.fillMaxWidth(), color = uiColors.primary)
            Text("댓글 갤러리와 조건을 확인한 뒤 시작해요",
                style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

/**
 * 일반 삭제 시작 창의 개수·시간 한 줄. 시간은 비교 창과 같은 시간당 1,800개(캡챠를 자동으로 풀 때)로 세고,
 * 그중 [halvedCount]개는 조건 카드의 "조건 때문에 절반"과 같은 속도로 센다.
 * 키가 없으면 캡챠를 직접 풀어야 해 더 걸린다고 덧붙인다. 개수를 모르면 null.
 */
internal fun directEstimateText(estimate: Pair<Int, Boolean>?, twoCaptchaConfigured: Boolean, halvedCount: Int = 0, subset: String? = null): String? {
    val (count, upperBound) = estimate?.takeIf { it.first > 0 } ?: return null
    val halved = halvedCount.coerceIn(0, count).toLong()
    val seconds = kotlin.math.ceil((count - halved) * 3_600.0 / directDeletionsPerHour(false) +
        halved * 3_600.0 / directDeletionsPerHour(true)).toLong()
    // "예상 약 3시간 30분"은 한 덩어리로 줄을 바꾼다.
    val duration = "예상 ${if (subset != null) "최대 " else ""}약 ${formatQuoteDuration(seconds).removePrefix("약 ")}".replace(' ', '\u00A0')
    val line = (if (subset != null) "삭제 대상 $subset" else "삭제 대상 ${if (upperBound) "최대 " else ""}${formatNumber(count.toLong())}개").keepWords() + "\n" + duration.keepWords()
    return line + if (twoCaptchaConfigured) "" else "\n" + (if (subset != null) "(캡챠 푸는 시간은 뺐어요)" else "(캡챠를 직접 풀면 더 걸려요)").keepWords()
}

/** 한 종류를 얼마나 지우는지: 갤러리를 일부만 골랐는지, 거르는 조건이 있는지. 둘 다 아니면 전체. */
internal data class DeleteScope(val someGalleries: Boolean, val filtered: Boolean) { val all get() = !someGalleries && !filtered }

/**
 * 갤러리를 일부만 고르거나 조건을 걸었을 때 시작 창에 개수 대신 크게 보일 말. 몇 개가 맞을지 몰라 계정 전체 수를 크게 보이면 다 지우는 줄 안다.
 * 안 지우는 종류는 null. 한쪽이 전체면 줄여 말하지 않는다. 모두 전체면 null(개수를 보인다).
 */
internal fun deleteScopeTitle(posts: DeleteScope?, comments: DeleteScope?): String? {
    val scopes = listOfNotNull(posts, comments)
    val kinds = listOfNotNull(posts?.let { "글" }, comments?.let { "댓글" }).joinToString("·")
    return when {
        scopes.all { it.all } -> null
        posts?.all == true -> "글 전체·댓글 일부"
        comments?.all == true -> "글 일부·댓글 전체"
        scopes.all { it.someGalleries } -> "고른 갤러리 ${kinds}만"
        scopes.none { it.someGalleries } -> "조건에 맞는 ${kinds}만"
        else -> "$kinds 일부"
    }
}

/** 초고속 작업이 돌거나 마무리 중이라 시작할 수 없을 때 꺼진 초고속 시작 버튼 글자. 왜 못 누르는지 버튼에서 바로 보이게 한다. */
private fun activeJobLabel(proxy: ProxyStartSummary) = if (proxy.settling) "초고속 삭제 마무리 중" else "초고속 삭제 진행 중"

/** 초고속 시작 창의 "최근부터라 느려요" 한 줄. [filters]는 [com.dccleaner.app.model.conditionLines] 문장들, 최근부터가 없으면 null. */
internal fun newestFirstSlowNotice(filters: List<String>): String? {
    val items = listOf("글", "댓글").filter { "최근 ${it}부터 지워요" in filters }
    if (items.isEmpty()) return null
    return "최근 ${items.joinToString("·")}부터라 느려요\n다 지울 거면 꺼 주세요"
}

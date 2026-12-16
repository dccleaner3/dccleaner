package com.dccleaner.app.ui.dialog

import com.dccleaner.app.ui.proxy.ultraAccent
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.unit.sp
import androidx.compose.material3.LocalTextStyle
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.foundation.BorderStroke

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

@Composable
private fun PhaseSummary(index: Int?, phase: DeleteDialogPhase, uiColors: UiColors, restrictedNote: Boolean = false) {
    var expanded by remember { mutableStateOf(false) }
    // 갤러리 상자와 같은 이유로 글자색을 직접 정한다(다크에서 기본값이 파랑).
    Surface(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth(), color = uiColors.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface, shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("${index?.let { "${it + 1}. " }.orEmpty()}${phase.label} · 갤러리 ${formatNumber(phase.galleryNames.size.toLong())}개", fontWeight = FontWeight.SemiBold)
                    if (!expanded) GallerySummaryLine(phase.galleryNames, uiColors)
                }
                Icon(
                    if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (expanded) "${phase.label} 갤러리 접기" else "${phase.label} 갤러리 펼치기"
                )
            }
            if (expanded) phase.galleryNames.forEach { Text(it, modifier = Modifier.padding(top = 6.dp)) }
            Spacer(Modifier.height(8.dp))
            phase.filters.ifEmpty { listOf("조건 없이 모두 지워요") }.forEach { ConditionBullet(it, uiColors) }
            if (restrictedNote) RestrictedPostsNote(uiColors)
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

@Composable
private fun RestrictedPostsNote(uiColors: UiColors) = ConditionBullet("삭제 제한 말머리 글: 작업 중에 물어봐요", uiColors)

/** 조건 한 줄. 줄이 넘치면 글머리표 뒤에 맞춰 낱말 단위로 바꾼다(정규식·작성일 문장이 길어 좁은 창에서 두 줄이 된다). */
@Composable
internal fun ConditionBullet(text: String, uiColors: UiColors) = Text(
    "• $text".keepWords(),
    color = uiColors.textSecondary,
    style = LocalTextStyle.current.copy(textIndent = TextIndent(restLine = 12.sp))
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
    /** 남은 삭제 개수를 못 읽었을 때 "다시 확인". null이면 버튼이 없다. */
    onRetryBalance: (() -> Unit)? = null
) {
    val activeProxy = proxy?.takeIf { useProxy }
    val needsCharge = activeProxy != null && !activeProxy.activeJob && activeProxy.balance != null &&
        activeProxy.balance < 1L
    val proxyBlocked = proxy?.activeJob == true || proxy?.starting == true ||
        (activeProxy != null && (activeProxy.balance == null || activeProxy.galleryHint == ProxyGalleryHint.TooMany))
    val targetLabel = if (deleteType == "posting") "게시글" else "댓글"
    var galleriesExpanded by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(20.dp).heightIn(max = 760.dp),
            color = uiColors.card,
            shape = RoundedCornerShape(28.dp)
        ) {
            Column {
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    contentPadding = PaddingValues(24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (phases.isNotEmpty()) {
                        item {
                            // 좁은 창에서 "삭제할까/요?"로 끊기지 않게 어구 사이에서 줄을 바꾼다.
                            // 초고속은 "동시에"를 제목에 둔다(사용자 2026-12-03, 아래 회색 줄을 옮김).
                            Text(if (useProxy) "글과 댓글을\n동시에 삭제할까요?"
                                else "${phases.joinToString("과 ") { it.label }}을\n차례로 삭제할까요?",
                                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(4.dp))
                            // 차례·동시는 제목과 아래 번호 붙은 상자가 말한다.
                            Text("지운 글·댓글은 되돌릴 수 없어요", color = uiColors.danger, fontWeight = FontWeight.Medium)
                        }
                        // 삭제 제한 말머리 글 안내는 게시글 단계에만 해당하므로 그 상자 안 조건 목록에 붙인다.
                        phases.forEachIndexed { index, phase ->
                            item { PhaseSummary(index.takeUnless { useProxy }, phase, uiColors, questionPostsMayBeExcluded && phase.label == "게시글") }
                        }
                    } else item {
                        Text("${targetLabel}을 삭제할까요?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text("지운 글·댓글은 되돌릴 수 없어요", color = uiColors.danger, fontWeight = FontWeight.Medium)
                    }
                    if (phases.isEmpty()) item {
                        Surface(
                            onClick = { galleriesExpanded = !galleriesExpanded },
                            modifier = Modifier.fillMaxWidth(),
                            color = uiColors.surfaceVariant,
                            // 이 회색은 다크에서 강조 상자 색과 같아 기본 글자색이 파랑이 된다(라이트는 검정). 직접 정한다.
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("삭제할 갤러리 · ${formatNumber(selectedGalleryCount.toLong())}개", fontWeight = FontWeight.SemiBold)
                                    if (!galleriesExpanded) GallerySummaryLine(selectedGalleryNames, uiColors)
                                }
                                Icon(
                                    if (galleriesExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                    contentDescription = if (galleriesExpanded) "갤러리 목록 접기" else "갤러리 목록 펼치기"
                                )
                            }
                        }
                    }
                    if (phases.isEmpty() && galleriesExpanded) items(selectedGalleryNames) { galleryName ->
                        Text(galleryName, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                        HorizontalDivider(color = uiColors.outline)
                    }
                    if (phases.isEmpty()) item {
                        Spacer(Modifier.height(4.dp))
                        Text("적용 조건", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        activeFilters.ifEmpty { listOf("조건 없이 모두 지워요") }.forEach { ConditionBullet(it, uiColors) }
                        if (questionPostsMayBeExcluded) RestrictedPostsNote(uiColors)
                    }
                    // 일반 삭제도 얼마나 지우고 얼마나 걸릴지 시작 전에 보여 준다(초고속은 아래 카드가 개수를 보여 준다).
                    directEstimateText(directEstimate, twoCaptchaConfigured, directHalvedCount)?.takeIf { activeProxy == null }?.let { text ->
                        item {
                            Text(text, style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
                        }
                    }
                    // 초고속도 삭제 대상 개수는 일반 삭제와 같은 자리(조건 아래)에 둔다.
                    if (proxy != null && useProxy) item {
                        Text("삭제 대상 ${if (proxy.estimateIsUpperBound) "최대 " else ""}${formatNumber(proxy.estimatedCount.toLong())}개",
                            style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
                    }
                    // 방식은 클리너 탭 "어떻게 지울까요"에서 고르고, 이 창은 고른 방식만 보여 준다(사용자 2026-12-07: 스위치 없앰).
                    // 일반을 골랐으면 초고속 상자를 두지 않는다. 초고속을 골랐는데 최근부터 삭제 때문에 못 쓰면 그 까닭과 해결 버튼만 둔다.
                    // 누르는 상자가 아니라 테두리 없이 연한 바탕만 둔다(시작 버튼이 초고속 색을 보여 준다).
                    if (proxy != null && useProxy) item {
                        Surface(
                            color = if (useProxy) ultraAccent(uiColors).copy(alpha = 0.08f) else uiColors.surfaceVariant,
                            shape = RoundedCornerShape(12.dp),
                            // 갤러리 상자와 같은 이유(다크에서 기본 글자색이 파랑)로 직접 정한다.
                            contentColor = MaterialTheme.colorScheme.onSurface
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                // 초고속 표시는 앱 다른 곳과 같은 번개 아이콘(이모지는 기기마다 모양이 다름).
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Bolt, contentDescription = null, tint = ultraAccent(uiColors), modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("초고속 삭제", fontWeight = FontWeight.Bold)
                                }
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
                                        color = uiColors.card,
                                        shape = RoundedCornerShape(10.dp),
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
                                        style = MaterialTheme.typography.bodySmall,
                                        color = uiColors.textSecondary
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
                HorizontalDivider(color = uiColors.outline)
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (activeProxy != null && !needsCharge) UltraButton(
                        text = when {
                            activeProxy.starting -> "초고속 삭제 요청 중…"
                            activeProxy.activeJob -> activeJobLabel(activeProxy)
                            else -> "초고속 삭제 시작"
                        },
                        onClick = onConfirm,
                        enabled = !checkingSession && !proxyBlocked,
                        modifier = Modifier.fillMaxWidth()
                    ) else Button(
                        onClick = if (needsCharge) onCharge else onConfirm,
                        enabled = needsCharge || (!checkingSession && !proxyBlocked),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (needsCharge) uiColors.primary else uiColors.danger
                        ),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            when {
                                needsCharge -> "삭제 개수 충전하기"
                                checkingSession -> "로그인 상태 확인 중…"
                                else -> "삭제 시작"
                            }
                        )
                    }
                    TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("돌아가기") }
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
        border = BorderStroke(1.dp, uiColors.primary.copy(alpha = 0.45f)),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("댓글도 동시에 지우면 더 빨라요", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold, color = uiColors.primary)
            Text("글과 댓글을 동시에 지워서 따로 지우는 것보다 빨리 끝나요.",
                style = MaterialTheme.typography.bodyMedium)
            Button(
                onClick = onAddComments,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = uiColors.primary),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("댓글도 동시에 지우기", fontWeight = FontWeight.Bold)
            }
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
internal fun directEstimateText(estimate: Pair<Int, Boolean>?, twoCaptchaConfigured: Boolean, halvedCount: Int = 0): String? {
    val (count, upperBound) = estimate?.takeIf { it.first > 0 } ?: return null
    val halved = halvedCount.coerceIn(0, count).toLong()
    val seconds = kotlin.math.ceil((count - halved) * 3_600.0 / directDeletionsPerHour(false) +
        halved * 3_600.0 / directDeletionsPerHour(true)).toLong()
    // "예상 약 3시간 30분"은 한 덩어리로 줄을 바꾼다.
    val duration = "예상 약 ${formatQuoteDuration(seconds).removePrefix("약 ")}".replace(' ', '\u00A0')
    val line = "삭제 대상 ${if (upperBound) "최대 " else ""}${formatNumber(count.toLong())}개".keepWords() + "\n" + duration.keepWords()
    return line + if (twoCaptchaConfigured) "" else "\n" + "(캡챠를 직접 풀면 더 걸려요)".keepWords()
}

/** 초고속 작업이 돌거나 마무리 중이라 시작할 수 없을 때 꺼진 초고속 시작 버튼 글자. 왜 못 누르는지 버튼에서 바로 보이게 한다. */
private fun activeJobLabel(proxy: ProxyStartSummary) = if (proxy.settling) "초고속 삭제 마무리 중" else "초고속 삭제 진행 중"

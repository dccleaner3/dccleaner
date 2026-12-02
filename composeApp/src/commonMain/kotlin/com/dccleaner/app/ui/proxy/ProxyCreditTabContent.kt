package com.dccleaner.app.ui.proxy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.Icons
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import com.dccleaner.app.model.CreditLedgerEntry
import com.dccleaner.app.model.CreditPurchase
import com.dccleaner.app.model.PRIVACY_POLICY_URL
import com.dccleaner.app.model.PurchaseActivity
import com.dccleaner.app.model.hasSummary
import com.dccleaner.app.model.summary
import com.dccleaner.app.model.UiColors
import androidx.compose.material3.Surface
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.IconButton
import com.dccleaner.app.model.creditLedgerKindLabel
import com.dccleaner.app.model.formatWon
import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.ui.dialog.formatNumber
import com.dccleaner.app.ui.dialog.isConfiguredKakaoOpenChatUrl
import com.dccleaner.app.ui.dialog.keepWords
import kotlinx.coroutines.delay

@Composable
fun ProxyCreditTabContent(
    uiColors: UiColors,
    controller: ProxyCleanerController,
    onRefresh: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenProgress: (() -> Unit)?,
    /** 충전 시트를 연다(초고속 줄과 같은 시트, 사용자 2026-11-30 사는 화면을 시트 하나로). */
    onCharge: () -> Unit,
    onShowPendingCharge: (CreditPurchase) -> Unit,
    /** 충전 뒤 삭제 시작 창으로 간다. 지금 시작할 수 없으면(삭제가 도는 중 등) null. */
    onStartDelete: (() -> Unit)? = null
) {
    val activePricing = controller.pricing
    val kakaoReady = activePricing?.kakaoOpenChatUrl?.isConfiguredKakaoOpenChatUrl() == true
    var showLedger by remember { mutableStateOf(false) }
    // 진행 중인 신청의 만료. 만료 순간에 한 번만 바뀐다(탭 전체를 1초마다 다시 그리지 않게).
    val pendingExpiresAt = controller.purchase?.expiresAtMillis
    val pendingExpired by produceState(pendingExpiresAt != null && currentTimeMillis() >= pendingExpiresAt, pendingExpiresAt) {
        if (pendingExpiresAt == null) { value = false; return@produceState }
        // 키가 바로 바뀌면 이전 신청의 값(true)을 물고 오지 않게 먼저 지금 시각으로 맞춘다.
        value = currentTimeMillis() >= pendingExpiresAt
        delay((pendingExpiresAt - currentTimeMillis()).coerceAtLeast(0))
        value = true
    }
    // 이어서 할 수 있는 신청이 있으면 그 카드의 "이어서 하기"가 주 버튼이고, 새 충전은 보조 버튼이다(두 번 신청 방지).
    val resumable = controller.purchase != null && !pendingExpired
    // 탭을 열 때 한 번만 최근 충전을 읽는다. 'n분 전'은 기기에서 흘러가니 다시 물을 필요가 없다.
    LaunchedEffect(controller) { controller.loadPurchaseActivity() }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        // 방금 충전한 사람에게 다음 할 일(삭제 시작)을 맨 위에 보여 준다. 새 신청을 만들거나 삭제를 시작하면 사라진다.
        val justCharged = controller.justCharged?.takeIf { controller.purchase == null }
        justCharged?.let { charged ->
            // 충전 탭·충전 창을 내려 둔 채 충전되면 카드가 화면 밖에 생긴다. 맨 위로 올려 보여 준다.
            val chargedCard = remember { BringIntoViewRequester() }
            LaunchedEffect(charged) {
                withFrameNanos { } // 카드가 놓인 뒤에 올린다.
                chargedCard.bringIntoView()
            }
            Box(Modifier.bringIntoViewRequester(chargedCard)) { BalanceCard(uiColors) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = uiColors.success, modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(8.dp))
                    // 제목은 한 마디만(좁은 폭에서 "지울 수 / 있어요"로 끊겼다). 개수와 다음 할 일은 아래 줄.
                    Text("충전됐어요", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, color = uiColors.success)
                }
                Text(
                    ("${formatNumber(charged)}개 지울 수 있어요\n" + (if (onStartDelete != null) "바로 삭제를 시작할 수 있어요"
                    else "진행 중인 삭제가 끝나면 이어서 쓸 수 있어요")).keepWords(),
                    color = uiColors.textSecondary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
                if (onStartDelete != null) Button(
                    onClick = onStartDelete,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = uiColors.primary)
                ) { Text("삭제 시작하기", fontWeight = FontWeight.Bold) }
            } }
        }
        // 남은 개수가 0개면 크게 볼 필요가 없다. 한 줄로 줄여 충전 칸을 위로 올리고, 쓰는 방법은 충전 칸 아래 줄이 말한다.
        // 초고속 작업 중에는 잔고가 0으로 읽혀도 줄여 접지 않는다(작업이 쓰는 만큼 줄어든다는 설명을 보여 준다).
        if (controller.balance == 0L && !controller.hasActiveJob) BalanceCard(uiColors, loading = controller.isRefreshing, compact = true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("남은 삭제 개수 0개".keepWords(), Modifier.weight(1f), color = uiColors.textSecondary)
                // 글자 오른쪽 끝을 카드 본문과 맞춘다.
                TextButton(onClick = onRefresh, enabled = !controller.isRefreshing, modifier = Modifier.offset(x = 12.dp)) {
                    Text(if (controller.isRefreshing) "새로고침 중…" else "새로고침")
                }
            }
            controller.loadError?.let { Text(it, color = uiColors.danger, style = MaterialTheme.typography.bodySmall) }
        } else BalanceCard(uiColors, loading = controller.isRefreshing) {
            Text("남은 삭제 개수", color = uiColors.textSecondary)
            val balance = controller.balance
            Text(
                balance?.let { "${formatNumber(it)}개" } ?: "—",
                style = MaterialTheme.typography.headlineLarge,
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(
                    minFontSize = MaterialTheme.typography.bodyMedium.fontSize,
                    maxFontSize = MaterialTheme.typography.headlineLarge.fontSize
                ),
                fontWeight = FontWeight.ExtraBold
            )
            // 설명은 남은 개수가 있을 때만(못 읽었으면 숨긴다).
            if (balance != null) Text((if (controller.hasActiveJob) "진행 중인 작업이 삭제하는 만큼 줄어들어요. 여러 계정의 작업이 남은 삭제 개수를 함께 써요."
                else "글·댓글 1개 삭제할 때마다 1개씩 사용해요. 다른 계정에도 쓸 수 있어요.").keepWords(),
                style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
            controller.loadError?.let { Text(it, color = uiColors.danger, style = MaterialTheme.typography.bodySmall) }
            // 글자 왼쪽 끝을 카드 본문과 맞춘다(글자 버튼 안쪽 여백만큼 왼쪽으로).
            TextButton(onClick = onRefresh, enabled = !controller.isRefreshing, modifier = Modifier.offset(x = (-12).dp)) {
                Text(if (controller.isRefreshing) "새로고침 중…" else "새로고침")
            }
        }
        // 남은 개수가 왜 줄어드는지 바로 이어 볼 수 있게 잔고 카드 바로 아래에 둔다.
        if (controller.hasActiveJob && onOpenProgress != null) {
            UltraButton("진행 중인 초고속 삭제 보기", onOpenProgress, Modifier.fillMaxWidth())
        }
        // 신청 뒤 앱으로 돌아온 사람에게 지금 무엇을 기다리는지 보여 준다. 충전되면 컨트롤러가 비운다.
        controller.purchase?.let { pending ->
            BalanceCard(uiColors) {
                if (pendingExpired) {
                    // 만료된 신청은 열어도 이어 갈 수 없다. 닫으면 카드만 숨긴다(서버는 그대로, 새로고침해도 다시 뜨지 않는다).
                    Row(verticalAlignment = Alignment.Top) {
                        Text("${formatNumber(pending.creditedCount)}개 충전이 시간이 지나 취소됐어요".keepWords(), Modifier.weight(1f).padding(top = 10.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        IconButton(onClick = { controller.clearExpiredPurchase() }) {
                            Icon(Icons.Rounded.Close, contentDescription = "닫기", tint = uiColors.textSecondary)
                        }
                    }
                    Text("이미 송금했다면 오픈채팅으로 알려 주세요".keepWords(), style = MaterialTheme.typography.bodySmall,
                        color = uiColors.textSecondary)
                    return@BalanceCard
                }
                Text("충전 진행 중 · 2단계 중 ${if (controller.requestSeen) 2 else 1}단계",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                // 어떤 신청인지(오픈채팅에 보낼 코드·개수·금액).
                Text(listOfNotNull(pending.code?.let { "코드 $it" }, "${formatNumber(pending.creditedCount)}개", formatWon(pending.amountWon.toDouble()))
                    .joinToString(" · ").keepWords(), fontWeight = FontWeight.SemiBold)
                // 회색 두 줄: 지금 할 일 · 남은 시간 / 시간이 지나도 손해가 없다는 것(재촉으로 읽히지 않게, 운영자 2026-11-25).
                // 신청서가 확인되기 전에는 송금 안내를 하지 않는다. 단계가 바뀐 것은 위 제목 줄이 화면 읽기 프로그램에 알린다.
                val step = if (controller.requestSeen) "${formatWon(pending.amountWon.toDouble())}을 송금해 주세요" else "카톡으로 코드를 보내 주세요"
                val expiresAt = pending.expiresAtMillis
                val now = if (expiresAt != null) rememberTickingNow().value else 0L
                Text((if (expiresAt == null) step else "$step · ${chargeTimeLeftText(expiresAt - now)}").keepWords(),
                    style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                if (expiresAt != null) Text(CHARGE_EXPIRY_NOTE.keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                Button(
                    onClick = { onShowPendingCharge(pending) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = uiColors.primary)
                ) { Text("충전 이어서 하기", fontWeight = FontWeight.Bold) }
            }
        }
        // 사는 화면은 시트 하나다. 탭에는 그 시트를 여는 버튼과 결제 방법·실제 충전 한 줄만 둔다.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val chargeEnabled = !controller.isCreatingPurchase
            // 가격·오픈채팅 주소를 못 받았으면 다시 받는다(아래 줄이 그렇게 안내한다).
            val onChargeClick = { if (kakaoReady) onCharge() else onRefresh() }
            val chargeLabel = @Composable {
                // 방금 충전했으면 이 버튼은 "또 사기"다. 다음 단계로 오해하지 않게 말과 모양을 낮춘다.
                Text(if (justCharged != null) "더 충전하기" else "충전하기", fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
            // 이어서 할 수 있는 신청이 있으면 그 카드의 버튼이 주 버튼이고, 새 충전은 보조 버튼이다(두 번 신청 방지).
            // 진행 중인 신청 카드의 "충전 이어서 하기"와 같은 크기의 테두리 버튼을 두면 둘 중 무엇을 누를지 헷갈렸다. 글자 버튼으로 낮춘다.
            if (justCharged != null || resumable) TextButton(
                onClick = onChargeClick,
                enabled = chargeEnabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) { chargeLabel() }
            else Button(
                onClick = onChargeClick,
                enabled = chargeEnabled,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = uiColors.primary)
            ) { chargeLabel() }
            Text(
                when {
                    kakaoReady -> PAY_METHOD_NOTE
                    activePricing == null && controller.pricingFailed -> "가격을 불러오지 못했어요. 충전하기를 다시 눌러 주세요."
                    activePricing == null -> "가격을 불러오고 있어요…"
                    else -> "오픈채팅 주소를 불러오지 못했어요. 잠시 뒤 다시 눌러 주세요."
                }.keepWords(),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = if (activePricing == null && controller.pricingFailed) uiColors.danger else uiColors.textSecondary,
                textAlign = TextAlign.Center
            )
            // 실제로 충전한 사람이 있다는 것만 한 줄로 알린다.
            controller.purchaseActivity?.takeIf { it.hasSummary }?.let { PurchaseActivityLine(uiColors, it, Modifier.fillMaxWidth(), centered = true) }
        }

        // 설정 목록 한 줄처럼(높이 52dp, 글자 왼쪽은 다른 카드 본문과 같은 20dp, 오른쪽 ›). 펼치면 아래에 내역.
        if (controller.ledger.isNotEmpty()) Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = uiColors.card),
            shape = RoundedCornerShape(16.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { showLedger = !showLedger }
                    .heightIn(min = 52.dp).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(if (showLedger) "충전·사용 내역 접기" else "충전·사용 내역 보기", Modifier.weight(1f))
                Text("›", color = uiColors.textSecondary, style = MaterialTheme.typography.titleMedium)
            }
            if (showLedger) Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp)) {
                controller.ledger.forEach { LedgerRow(uiColors, it) }
            }
        }

        // 오류 안내가 "사용자 코드와 함께 문의해 주세요"라고 하므로 코드를 볼 곳이 있어야 한다. 충전한 적이 없으면 코드도 없다.
        controller.userCode?.let { code ->
            @Suppress("DEPRECATION")
            val clipboard = LocalClipboardManager.current
            var copied by remember(code) { mutableStateOf(false) }
            TextButton(onClick = { clipboard.setText(AnnotatedString(code)); copied = true }, modifier = Modifier.fillMaxWidth()) {
                Text("문의용 내 번호 $code · ${if (copied) "복사했어요" else "복사"}", color = uiColors.textSecondary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        TextButton(onClick = { onOpenUrl(PRIVACY_POLICY_URL) }, modifier = Modifier.fillMaxWidth()) {
            Text("개인정보처리방침", color = uiColors.textSecondary)
        }
    }
}

@Composable
private fun LedgerRow(uiColors: UiColors, entry: CreditLedgerEntry) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(creditLedgerKindLabel(entry.kind), fontWeight = FontWeight.Medium)
            Text(
                listOf(entry.createdAt, entry.note).filter(String::isNotBlank).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = uiColors.textSecondary
            )
        }
        Text(
            (if (entry.delta > 0) "+" else "") + "${formatNumber(entry.delta)}개",
            color = if (entry.delta > 0) uiColors.success else MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold
        )
    }
}

/** 'n초 전'이 흘러가도록 보이는 동안만 1초마다 바뀌는 지금 시각. 지급 시각은 서버가 준 경과 초로 구해 기기 시계 오차가 없다. */
@Composable
private fun rememberTickingNow() = produceState(currentTimeMillis()) {
    while (true) {
        delay(1_000)
        value = currentTimeMillis()
    }
}

/**
 * 최근 실제 충전을 한 줄로 요약한다(충전 탭, 왼쪽 정렬 카드 안이라 왼쪽에 붙인다). 보여 줄 만큼 활동이 없으면 아무것도 그리지 않는다.
 * 숫자를 부풀리거나 재촉하지 않고, 사실만 조용히 알린다.
 */
@Composable
internal fun PurchaseActivityLine(uiColors: UiColors, activity: PurchaseActivity, modifier: Modifier = Modifier, centered: Boolean = false) {
    val now by rememberTickingNow()
    val parts = activity.summary(now) ?: return
    // 폭이 모자라면 '마지막 충전 n분 전'이 통째로 다음 줄로 가서, 글자 하나만 떨어지지 않는다.
    // 두 덩어리는 가운뎃점 대신 간격과 색으로 나눈다. 줄이 바뀌어도 둘째 줄이 기호로 시작하지 않는다.
    FlowRow(
        modifier.semantics(mergeDescendants = true) {},
        // 충전 탭은 위 결제 방법 줄(가운데)과 맞춰 가운데에 둔다.
        horizontalArrangement = if (centered) Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        // 점과 첫 문장은 한 덩어리라, 글자를 크게 키워도 점만 따로 한 줄에 남지 않는다.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(uiColors.success, CircleShape))
            Spacer(Modifier.width(6.dp))
            Text(parts.first(), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium)
        }
        parts.getOrNull(1)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        }
    }
}

@Composable
private fun BalanceCard(uiColors: UiColors, loading: Boolean = false, compact: Boolean = false, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = uiColors.card),
        shape = RoundedCornerShape(16.dp)
    ) {
        Box {
            // 한 줄 카드(남은 0개)는 글자 버튼(48dp) 위아래 4dp만 둬 높이 약 56dp.
            Column(Modifier.padding(horizontal = 20.dp, vertical = if (compact) 4.dp else 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
            // 카드 윗변에 겹쳐 그려 요청 중에도 내용이 밀리지 않는다.
            RequestProgressBar(loading, Modifier.align(Alignment.TopCenter),
                color = uiColors.primary)
        }
    }
}

/** 충전 진행 카드의 남은 시간 아래 작은 글. */
// 좁은 폭에서는 " · "에서만 줄이 바뀌게 덩어리 안 띄어쓰기를 붙인다.
internal const val CHARGE_EXPIRY_NOTE = "남은\u00A0시간\u00A0안에\u00A0송금하면\u00A0돼요 · 그\u00A0전엔\u00A0돈이\u00A0안\u00A0나가요"

/** 충전 진행 카드의 신청 남은 시간 "3시간 12분 남음". 분은 올린다(1초 남아도 "1분 남음"). */
internal fun chargeTimeLeftText(remainingMillis: Long): String {
    if (remainingMillis <= 0) return "신청 시간이 지났어요"
    val minutes = (remainingMillis + 59_999) / 60_000
    return when {
        minutes < 60 -> "${minutes}분 남음"
        minutes % 60 == 0L -> "${minutes / 60}시간 남음"
        else -> "${minutes / 60}시간 ${minutes % 60}분 남음"
    }
}

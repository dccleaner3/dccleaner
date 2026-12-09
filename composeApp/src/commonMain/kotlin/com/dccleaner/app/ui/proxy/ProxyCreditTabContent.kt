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
import androidx.compose.material3.OutlinedButton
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
import com.dccleaner.app.model.calculateQuote
import androidx.compose.ui.graphics.Color
import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.ui.dialog.formatNumber
import com.dccleaner.app.ui.dialog.isConfiguredKakaoOpenChatUrl
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.shared.PinnedBottomBar
import com.dccleaner.app.ui.theme.BusyIndicator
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
    /** 충전하기를 눌러 남은 삭제 개수를 읽는 중. 버튼을 "확인 중"으로 잠근다. */
    chargeChecking: Boolean = false,
    /** 충전 뒤 삭제 시작 창으로 간다. 지금 시작할 수 없으면(삭제가 도는 중 등) null. */
    onStartDelete: (() -> Unit)? = null
) {
    val activePricing = controller.pricing
    val kakaoReady = activePricing?.kakaoOpenChatUrl?.isConfiguredKakaoOpenChatUrl() == true
    var showLedger by remember { mutableStateOf(false) }
    // 진행 중인 신청의 시각. 이어 쓸 수 없게 되는 순간(만료 1시간 전)과 만료 순간에만 바뀐다(탭 전체를 1초마다 다시 그리지 않게).
    val pendingExpiresAt = controller.purchase?.expiresAtMillis
    val pendingNow by produceState(currentTimeMillis(), pendingExpiresAt) {
        // 키가 바로 바뀌면 이전 신청 때의 시각을 물고 오지 않게 먼저 지금 시각으로 맞춘다.
        value = currentTimeMillis()
        if (pendingExpiresAt == null) return@produceState
        // 확인된 신청은 만료 10분 전에 이어 쓸 수 없게 된다([SEEN_REUSE_MIN_REMAINING_MILLIS]). 세 경계 모두에서 다시 그린다.
        for (at in listOf(pendingExpiresAt - REUSE_MIN_REMAINING_MILLIS, pendingExpiresAt - SEEN_REUSE_MIN_REMAINING_MILLIS, pendingExpiresAt)) {
            val wait = at - currentTimeMillis()
            if (wait > 0) delay(wait)
            value = maxOf(currentTimeMillis(), at + 1)
        }
    }
    val pendingExpired = pendingExpiresAt != null && pendingNow >= pendingExpiresAt
    // 이어서 할 수 있는 신청이 있으면 그 카드의 "이어서 하기"가 주 버튼이고, 새 충전은 보조 버튼이다(두 번 신청 방지).
    // 3줄·충전 시트와 같은 기준(만료까지 1시간 넘게 남고 지금 가격과 같은 금액)이다. 아니면 새 충전으로 보낸다.
    val resumable = reusablePendingPurchase(controller.purchase, activePricing, pendingNow, controller.requestSeen) != null
    val notReusableNote = pendingNotReusableNote(controller.purchase, activePricing, pendingNow, controller.requestSeen)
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
                // 바로 시작할 수 있으면 탭 아래 고정된 "삭제 시작하기" 버튼이 다음 할 일을 말한다.
                Text(
                    ("${formatNumber(charged)}개 지울 수 있어요" + (if (onStartDelete != null) ""
                    else "\n진행 중인 삭제가 끝나면 이어서 쓸 수 있어요")).keepWords(),
                    color = uiColors.textSecondary,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            } }
        }
        // 신청 뒤 앱으로 돌아온 사람에게 지금 무엇을 기다리는지 보여 준다. 충전되면 컨트롤러가 비운다.
        // 잔고 카드보다 위에 둔다: 낮은 화면에서도 코드·금액·남은 시간이 첫 화면에 보이고, 고정된 "충전 이어서 하기"가 무엇을 잇는지 바로 보인다.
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
                if (notReusableNote != null) {
                    // 이어 쓸 수 없는 신청: 코드·금액은 남겨 두고(이미 송금했을 수 있다) 새로 충전하라고 알린다. 아래 주 버튼이 "새로 충전하기"다.
                    // 제목이 무슨 일인지, 이유 줄이 왜·얼마인지 말한다.
                    val note = notReusableNote
                    Text(note.title.keepWords(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    // 이유 줄은 제목과 겨루지 않게 보통 굵기로, 경고일 때만 색을 입힌다.
                    Text(note.reason.keepWords(), color = if (note.warn) uiColors.warningText else Color.Unspecified)
                    // 코드·금액은 이미 송금한 사람만 쓰니 그 안내와 한 줄로 둔다(회색으로 묻지 않는다). 두 번 내지 않게 새 충전을 말린다.
                    // 가격이 바뀌었으면 "이전 금액"이라고 밝힌다(새 금액과 헷갈린다). 그대로면 "신청한" 금액이다.
                    // 코드는 운영자가 신청을 찾는 값이라 붙여 두되 줄 중간에서 끊기지 않게 한 덩어리로 둔다.
                    Text(((if (note.priceChanged) "이전 금액 " else "신청한 ") + formatWon(pending.amountWon.toDouble()) + (pending.code?.let { "(코드\u00A0$it)" } ?: "") +
                        "을 이미 송금했다면 알려 주세요. 확인 뒤 충전해 드려요").keepWords(), style = MaterialTheme.typography.bodyMedium)
                    // 이미 송금한 사람이 바로 알릴 곳. 큰 "새로 충전하기"만 보여 두 번 송금하지 않게 버튼으로 둔다. 오픈채팅 주소를 모르면 두지 않는다.
                    activePricing?.kakaoOpenChatUrl?.takeIf { kakaoReady }?.let { url ->
                        OutlinedButton(onClick = { onOpenUrl(url) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text("송금했다고 카톡으로 알리기", color = uiColors.primary, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    // 이미 보낸 사람이 아래 파란 버튼으로 두 번 내지 않게, 그 버튼이 누구 것인지 버튼 바로 위(카드 끝)에서 말한다.
                    // 안 보낸 사람이 받아 둔 코드·금액으로 늦게 보내지 않게도 한다.
                    Text("안 보냈다면 아래에서 새로 충전해 주세요".keepWords(),
                        style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                    return@BalanceCard
                }
                // 큰 글씨에서 "계"만 다음 줄로 가지 않게 단계는 한 덩어리로, 가운뎃점은 앞 말에 붙인다.
                Text("충전 진행 중\u00A0· 2단계\u00A0중\u00A0${if (controller.requestSeen) 2 else 1}단계".keepWords(),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                // 지금 할 일을 제목 바로 아래 굵게 먼저(이 카드에서 사용자가 할 일은 이것 하나다). 파란색은 눌리는 글로 읽혀 쓰지 않는다.
                // 신청서가 확인되기 전에는 송금 안내를 하지 않는다. 단계가 바뀐 것은 위 제목 줄이 화면 읽기 프로그램에 알린다.
                val step = if (controller.requestSeen) "${formatWon(pending.amountWon.toDouble())}을 송금해 주세요" else "카톡으로 코드를 보내 주세요"
                Text(step.keepWords(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                // 어떤 신청인지(오픈채팅에 보낼 코드·개수, 송금 전이면 금액도). 송금 단계는 금액을 위 줄이 이미 말한다.
                Text(listOfNotNull(pending.code?.let { "코드 $it" }, "${formatNumber(pending.creditedCount)}개",
                    formatWon(pending.amountWon.toDouble()).takeIf { !controller.requestSeen })
                    .joinToString(" · ").keepWords(), style = MaterialTheme.typography.bodyMedium)
                // 회색: 남은 시간 / 시간이 지나도 손해가 없다는 것(재촉으로 읽히지 않게, 운영자 2026-11-25).
                val expiresAt = pending.expiresAtMillis
                val now = if (expiresAt != null) rememberTickingNow().value else 0L
                if (expiresAt != null) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // 남은 시간은 한 덩어리로 붙인다(좁은 폭·큰 글씨에서 "남음"만 다음 줄로 가지 않게).
                    Text(chargeTimeLeftText(expiresAt - now).replace(' ', '\u00A0').keepWords(),
                        style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                    // 바로 위 줄이 남은 시간이라 "남은 시간 안에 송금하면 돼요"는 뺐다(사용자 12-09 겹치는 말 줄이기).
                    Text(CHARGE_REASSURANCE.keepWords(), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                }
            }
        }
        // 남은 개수가 0개면 크게 볼 필요가 없다. 한 줄로 줄여 충전 칸을 위로 올리고, 쓰는 방법은 충전 칸 아래 줄이 말한다.
        // 초고속 작업 중에는 잔고가 0으로 읽혀도 줄여 접지 않는다(작업이 쓰는 만큼 줄어든다는 설명을 보여 준다).
        // 이어 쓸 수 없는 신청 카드가 떠 있으면 "0개" 줄은 뺀다: 할 일은 그 카드와 "새로 충전하기"가 말한다(사용자 12-09). 읽기 오류는 그대로 보인다.
        val staleCardShown = controller.purchase != null && !pendingExpired && notReusableNote != null
        if (controller.balance == 0L && !controller.anyJobActive && staleCardShown && controller.loadError == null) Unit
        else if (controller.balance == 0L && !controller.anyJobActive) BalanceCard(uiColors, loading = controller.isRefreshing, compact = true) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("남은 삭제 개수 0개".keepWords(), Modifier.weight(1f), color = uiColors.textSecondary)
                // 글자 오른쪽 끝을 카드 본문과 맞춘다.
                TextButton(onClick = onRefresh, enabled = !controller.isRefreshing, modifier = Modifier.offset(x = 12.dp)) {
                    Text(if (controller.isRefreshing) "새로고침 중…" else "새로고침")
                }
            }
            // 다시 읽는 동안은 지난 실패 문구를 숨긴다(카드 위 진행 막대가 읽는 중임을 보여 준다).
            controller.loadError?.takeIf { !controller.isRefreshing }?.let { Text(it, color = uiColors.danger, style = MaterialTheme.typography.bodySmall) }
        } else BalanceCard(uiColors, loading = controller.isRefreshing) {
            Text("남은 삭제 개수", color = uiColors.textSecondary)
            val balance = controller.balance
            // 아직 못 읽고 읽는 중이면 숫자 자리에 도는 표시("—"는 무슨 뜻인지 알기 어렵다). 자리 높이는 숫자와 같게.
            if (balance == null && controller.isRefreshing) Box(Modifier.heightIn(min = 40.dp), contentAlignment = Alignment.CenterStart) {
                BusyIndicator(Modifier.size(28.dp), color = uiColors.primary, strokeWidth = 3.dp)
            } else Text(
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
            // 1개 지울 때 1개 쓰는 건 이름("남은 삭제 개수")이 말한다. 모를 만한 것(기한 없음·다른 계정에도 씀)만.
            // "기한 없이"는 충전 시트에서 옮겨 왔다(사용자 2026-12-03). 앱 안에서 기한 없음을 말하는 곳은 여기뿐이다.
            if (balance != null) Text((if (controller.anyJobActive) "작업이 지우는 만큼 줄어요 · 여러 계정이 함께 써요"
                else "기한 없이, 다른 계정에도 쓸 수 있어요").keepWords(),
                style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
            // 다시 읽는 동안은 지난 실패 문구를 숨긴다(카드 위 진행 막대가 읽는 중임을 보여 준다).
            controller.loadError?.takeIf { !controller.isRefreshing }?.let { Text(it, color = uiColors.danger, style = MaterialTheme.typography.bodySmall) }
            // 글자 왼쪽 끝을 카드 본문과 맞춘다(글자 버튼 안쪽 여백만큼 왼쪽으로).
            // 충전하기가 남은 개수를 읽는 동안은 버튼 "남은 개수 확인 중…"이 같은 말을 한다.
            if (!chargeChecking && !(balance == null && controller.isRefreshing)) TextButton(onClick = onRefresh, enabled = !controller.isRefreshing, modifier = Modifier.offset(x = (-12).dp)) {
                Text(if (controller.isRefreshing) "새로고침 중…" else "새로고침")
            }
        }
        // 남은 개수가 왜 줄어드는지 바로 이어 볼 수 있게 잔고 카드 바로 아래에 둔다.
        if (controller.hasActiveJob && onOpenProgress != null) {
            UltraButton("진행 중인 초고속 삭제 보기", onOpenProgress, Modifier.fillMaxWidth())
        }
        // 사는 화면은 시트 하나다. 탭에는 그 시트를 여는 버튼과 결제 방법·실제 충전 한 줄만 둔다.
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val chargeEnabled = !controller.isCreatingPurchase && !chargeChecking
            // 가격·오픈채팅 주소를 못 받았으면 다시 받는다(아래 줄이 그렇게 안내한다).
            val onChargeClick = { if (kakaoReady) onCharge() else onRefresh() }
            // 이어서 할 신청 카드가 있으면 그 카드가 "돈이 안 나가요"를 이미 말한다.
            val chargeNote = @Composable {
                // 이어 쓸 수 없는 신청 카드가 있으면 "송금 전엔 돈이 안 나가요"는 이미 송금한 사람에게 맞지 않아 뺀다(오류 안내는 그대로).
                if (!(kakaoReady && (resumable || notReusableNote != null))) Text(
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
            }
            // 이 탭의 주 버튼 하나(방금 충전 → 삭제 시작하기, 이어서 할 신청 → 충전 이어서 하기, 그 밖 → 충전하기)는
            // 낮은 화면에서도 보이게 탭 바 바로 위에 고정한다. 바로 시작할 수 없는 방금 충전 화면은 고정할 주 버튼이 없다.
            val pendingToResume = controller.purchase?.takeIf { resumable }
            if (justCharged != null && onStartDelete != null) PinnedBottomBar {
                PinnedPrimaryButton("삭제 시작하기", uiColors, onClick = onStartDelete)
            } else if (pendingToResume != null) PinnedBottomBar {
                PinnedPrimaryButton("충전 이어서 하기", uiColors, onClick = { onShowPendingCharge(pendingToResume) })
            } else if (justCharged == null) PinnedBottomBar {
                // 안내는 버튼 위에 둔다: 버튼이 다른 탭의 고정 주 버튼처럼 맨 아래에 붙게(사용자 2026-12-09).
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    chargeNote()
                    // 이어 쓸 수 없는 신청이 있으면 이 버튼이 새 신청임을 밝힌다(이미 송금한 사람이 이어 내는 것으로 읽지 않게).
                    PinnedPrimaryButton(if (chargeChecking) "남은 개수 확인 중…" else if (notReusableNote != null) "새로 충전하기" else "충전하기", uiColors,
                        enabled = chargeEnabled, onClick = onChargeClick)
                }
            }
            // 이어서 할 수 있는 신청이 있으면 그 카드의 버튼이 주 버튼이고, 새 충전은 보조 버튼이다(두 번 신청 방지).
            // 진행 중인 신청 카드의 "충전 이어서 하기"와 같은 크기의 테두리 버튼을 두면 둘 중 무엇을 누를지 헷갈렸다. 글자 버튼으로 낮춘다.
            val secondaryCharge = @Composable {
                TextButton(
                    onClick = onChargeClick,
                    enabled = chargeEnabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    // 방금 충전했으면 이 버튼은 "또 사기"다. 다음 단계로 오해하지 않게 말과 모양을 낮춘다.
                    Text(if (chargeChecking) "남은 개수 확인 중…" else if (justCharged != null) "더 충전하기" else "충전하기", fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                }
                chargeNote()
            }
            // 실제로 충전한 사람이 있다는 것만 한 줄로 알린다.
            val activityLine = @Composable {
                controller.purchaseActivity?.takeIf { it.hasSummary }?.let { PurchaseActivityLine(uiColors, it, Modifier.fillMaxWidth(), centered = true) }
            }
            // 이어서 할 신청이 있으면 새 "충전하기"는 실제 충전 줄 아래로 내린다(고정된 "충전 이어서 하기" 바로 위에 붙어 입구가 둘로 보이지 않게).
            if (resumable) { activityLine(); secondaryCharge() }
            else { if (justCharged != null) secondaryCharge(); activityLine() }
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

        // 오류 안내가 "문의용 내 번호와 함께 문의해 주세요"라고 하므로 코드를 볼 곳이 있어야 한다. 충전한 적이 없으면 코드도 없다.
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

/** 탭 바 위에 고정하는 주 버튼(다른 탭의 고정 주 버튼과 같은 글자). */
@Composable
private fun PinnedPrimaryButton(text: String, uiColors: UiColors, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = uiColors.primary)
    ) { Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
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
internal fun rememberTickingNow() = produceState(currentTimeMillis()) {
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
            // 카드 윗변 안쪽에 겹쳐 그려 요청 중에도 내용이 밀리지 않는다. 둥근 모서리에 잘리지 않게 본문 폭만큼 들인다.
            // 한 줄 카드(위아래 4dp)는 글자에 닿지 않게 아랫변에 둔다.
            RequestProgressBar(loading, Modifier.align(if (compact) Alignment.BottomCenter else Alignment.TopCenter)
                .padding(horizontal = 20.dp, vertical = if (compact) 2.dp else 6.dp),
                color = uiColors.primary)
        }
    }
}

/** 충전 진행 카드의 남은 시간 아래 작은 글. */
// 좁은 폭에서는 " · "에서만 줄이 바뀌게 덩어리 안 띄어쓰기를 붙인다.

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

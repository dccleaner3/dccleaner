package com.dccleaner.app.ui.proxy

import com.dccleaner.app.platform.FastReviewSummary
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import com.dccleaner.app.ui.screen.SheetTopSpacer
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.delay
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dccleaner.app.model.CreditPurchase
import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.model.PurchaseActivity
import com.dccleaner.app.model.hasSummary
import com.dccleaner.app.model.calculateQuote
import com.dccleaner.app.model.priceBreakdownText
import com.dccleaner.app.ui.dialog.formatProxyDuration
import com.dccleaner.app.ui.dialog.generalShownSlower
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.platform.LocalFocusManager
import com.dccleaner.app.model.PRIVACY_POLICY_URL
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.model.formatWon
import com.dccleaner.app.ui.dialog.CAPTCHA_INTERVAL_MINUTES
import com.dccleaner.app.ui.dialog.directDeletionsPerHour
import com.dccleaner.app.ui.dialog.formatNumber
import com.dccleaner.app.ui.dialog.formatQuoteDuration
import androidx.compose.ui.platform.LocalClipboardManager
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.platform.PlatformFamily
import com.dccleaner.app.platform.currentPlatform
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.dccleaner.app.ui.theme.BusyIndicator

@Composable
fun ProxyConsentDialog(
    uiColors: UiColors,
    onAgree: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onDismiss: () -> Unit
) {
    ProxySheetDialog(onDismiss) { ScrollBodyWithButtons(uiColors, body = {
        IconBadge(Icons.Rounded.Shield, uiColors.primary)
        Spacer(Modifier.height(20.dp))
        Text(if (com.dccleaner.app.ui.screen.LocalScreenFeatures.current.inBrowser) "폰 대신\n서버가 지워요" else "앱 대신\n서버가 지워요", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text("계정 정보는 이렇게 보호돼요", color = uiColors.textSecondary)
        Spacer(Modifier.height(24.dp))
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            ConsentRow(uiColors, Icons.Rounded.Lock, "AES-256 암호화로 보내요",
                "금융권에서도 쓰는 암호화 방식이에요.")
            ConsentRow(uiColors, Icons.Rounded.Bolt, "사람 손 없이 자동으로 처리돼요",
                "비밀번호는 로그에도 남기지 않아요.")
            ConsentRow(uiColors, Icons.Rounded.DeleteForever, "작업이 끝나면 바로 폐기돼요",
                "완료·실패·취소 모두 똑같아요.")
        }
        Spacer(Modifier.height(8.dp))
    }) {
        // 동의 문장은 버튼 바로 위 고정 칸에 둔다: 낮은 화면에서 본문만 스크롤돼 이 줄을 못 보고 동의하지 않게.
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 큰 글씨에서 앞 문장이 줄을 다 차지해 "보기"가 눌리지 않게, 앞 문장만 줄바꿈한다.
            Text("개인정보처리방침에 동의하고 진행해요 · ".keepWords(), Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
            Text(
                "보기",
                style = MaterialTheme.typography.bodySmall,
                color = uiColors.textSecondary,
                textDecoration = TextDecoration.Underline,
                // 글자는 작게 두고 누르는 자리만 48dp로 넓힌다.
                modifier = Modifier.minimumInteractiveComponentSize().clickable { onOpenUrl(PRIVACY_POLICY_URL) }
            )
        }
        Spacer(Modifier.height(4.dp))
        PrimaryButton("동의하고 계속하기", uiColors, onClick = onAgree)
        SecondaryButton("다음에 할게요", uiColors, onDismiss)
    } }
}

@Composable
fun ProxyPasswordDialog(
    uiColors: UiColors,
    userId: String,
    title: String = "DC 비밀번호를 입력해 주세요",
    confirmLabel: String = "초고속 삭제 시작",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var password by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val submit = { if (password.isNotEmpty()) onConfirm(password) }
    ProxySheetDialog(onDismiss) { ScrollBodyWithButtons(uiColors, body = {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.background(uiColors.surfaceVariant, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Person, null, Modifier.size(16.dp), tint = uiColors.textSecondary)
                Spacer(Modifier.width(6.dp))
                Text(userId, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            }
            Text(" 계정으로 대신 로그인해요".keepWords(), color = uiColors.textSecondary)
        }
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            placeholder = { Text("비밀번호") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done
            ),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { visible = !visible }) {
                    Icon(
                        if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = if (visible) "비밀번호 숨기기" else "비밀번호 보기"
                    )
                }
            },
            modifier = Modifier.fillMaxWidth().focusRequester(focus)
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, null, Modifier.size(14.dp), tint = uiColors.textSecondary)
            Spacer(Modifier.width(6.dp))
            Text("암호화해서 보내고, 작업이 끝나면 바로 폐기해요".keepWords(),
                style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        }
        // 버튼 위 간격 24dp = 여기 12 + 버튼 칸 12.
        Spacer(Modifier.height(12.dp))
    }) {
        PrimaryButton(confirmLabel, uiColors, enabled = password.isNotEmpty(), onClick = submit)
        SecondaryButton("취소", uiColors, onDismiss)
    } }
}

/**
 * 오픈채팅에 보내는 충전 신청서(복사되는 내용). 운영자 폰이 신청 코드로 신청을 찾고, 개수·금액은 운영자가 눈으로 대조한다.
 * 코드가 없으면(이전 서버) null.
 */
internal fun CreditPurchase.applicationText(): String? = code?.let { chargeApplicationText(it, creditedCount, amountWon) }

private fun chargeApplicationText(code: String, creditedCount: Long, amountWon: Int) =
    "초고속 삭제 충전 신청 $code\n${formatNumber(creditedCount)}개 · ${formatWon(amountWon.toDouble())}"

/** 충전 신청 단계. 운영자 폰이 오픈채팅에서 신청서를 확인해야 송금 단계로 넘어간다(확인 전에는 송금 안내를 보여 주지 않는다). */
enum class ChargeStage { SEND_REQUEST, TRANSFER, CHARGED }

/** 신청서 확인 전에 충전 창을 닫은 사람에게 다시 알리기까지 기다리는 시간. */
const val CHARGE_REMINDER_DELAY_MILLIS = 15 * 60_000L

const val CHARGE_REMINDER_MESSAGE = "충전이 아직 안 끝났어요 · 카톡에 코드 4글자만 보내면 이어져요"

/**
 * 충전 창을 닫은 뒤 [CHARGE_REMINDER_DELAY_MILLIS]가 지나 알림을 보낼지. 신청서 확인 전(1단계)에 닫았고, 신청이 아직 대기 중([status])이며
 * 신청서가 확인되지 않았고 만료 전일 때만. 같은 신청에는 한 번만([alreadyReminded]), 충전 화면을 보고 있으면 보내지 않는다.
 * 알림이 꺼져 있으면([canNotify] false) 보내지도 세지도 않는다.
 */
fun shouldRemindCharge(
    closedStage: ChargeStage, closedAtMillis: Long, nowMillis: Long, expiresAtMillis: Long?,
    status: String?, requestSeen: Boolean, alreadyReminded: Boolean, viewingCharge: Boolean, canNotify: Boolean = true
): Boolean = closedStage == ChargeStage.SEND_REQUEST && !alreadyReminded && !viewingCharge && canNotify &&
    nowMillis - closedAtMillis >= CHARGE_REMINDER_DELAY_MILLIS &&
    (expiresAtMillis == null || nowMillis < expiresAtMillis) &&
    status == "pending" && !requestSeen

/** 오픈채팅 주소 QR의 칸(true = 검은 칸). PC에서만 만든다. 만들 수 없는 곳(Android)이나 실패하면 null. */
internal expect fun qrModules(text: String): List<BooleanArray>?

/** 다른 앱 위에도 잠깐 보이는 시스템 알림(Android Toast). 카카오톡으로 넘어가기 직전에 쓴다. PC는 아무것도 안 한다. */
@Composable
internal expect fun rememberSystemToast(): (String) -> Unit

/** 충전 버튼 아래 안심 한 줄(초고속 충전 시트·충전 탭). 결제 방법은 버튼("카카오톡으로 … 충전하기")이 말한다(사용자 2026-12-03).
 * 좁은 폭에서는 " · "에서만 줄이 바뀐다. */
internal const val PAY_METHOD_NOTE = "송금 전엔 돈이 안 나가요\u00A0· 실명 안 보여요"

/** 휴대폰에서 시트의 결제 버튼이 신청서를 복사하고 카카오톡을 열기 직전에 띄우는 알림. */
internal const val KAKAO_HANDOFF_TOAST = "메시지를 복사했어요 · 붙여넣고 보내 주세요"

/**
 * 충전하기를 누른 뒤 충전될 때까지 열어 두는 창. 메시지(코드) 보내기 → 송금 → 충전 완료를 한 단계씩 보여 준다.
 * 신청서는 이미 클립보드에 있고, 송금이 확인되기 전에는 아무것도 결제되지 않는다.
 */
@Composable
fun ChargeRequestDialog(
    uiColors: UiColors,
    amountWon: Int,
    creditedCount: Long,
    code: String?,
    stage: ChargeStage,
    onOpenKakao: () -> Unit,
    onDismiss: () -> Unit,
    /** 충전된 뒤 바로 삭제를 시작한다. 지금 시작할 수 없으면(삭제가 도는 중 등) null이고 "확인"만 보인다. */
    onStartDelete: (() -> Unit)? = null,
    /** PC에서 휴대폰 카메라로 찍을 오픈채팅 주소. */
    kakaoUrl: String? = null,
    /** 신청서를 클립보드에 다시 넣는다(1단계 "메시지 다시 복사"). null이면 버튼을 숨긴다. */
    onCopyRequest: (() -> Unit)? = null,
    /** 신청이 끝나는 시각. 송금 단계 아래 줄이 남은 시간을 보여 준다. */
    expiresAtMillis: Long? = null
) {
    ProxySheetDialog(onDismiss) {
        ChargeRequestContent(uiColors, amountWon, creditedCount, code, stage, onOpenKakao, onDismiss, onStartDelete, kakaoUrl,
            onCopyRequest = onCopyRequest, expiresAtMillis = expiresAtMillis)
    }
}

/** 충전 신청 창 내용. 단계별 안내는 스스로 스크롤하고 버튼(카카오톡·닫기·한 줄)은 창 아래에 둔다. */
@Composable
internal fun ColumnScope.ChargeRequestContent(
    uiColors: UiColors,
    amountWon: Int,
    creditedCount: Long,
    code: String?,
    stage: ChargeStage,
    onOpenKakao: () -> Unit,
    onDismiss: () -> Unit,
    onStartDelete: (() -> Unit)? = null,
    kakaoUrl: String? = null,
    /** 휴대폰이면 복사한 신청서를 붙여넣고, PC면 QR로 휴대폰 오픈채팅에 들어가 신청 코드를 보내거나 PC 카카오톡에 붙여넣는다. */
    onPhone: Boolean = currentPlatform.family == PlatformFamily.Android,
    onCopyRequest: (() -> Unit)? = null,
    expiresAtMillis: Long? = null
) {
    val amount = formatWon(amountWon.toDouble())
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    // PC 클립보드는 휴대폰에 없다. QR을 만들 수 있고 코드가 있을 때만 PC 안내(QR + 코드)를 쓴다.
    val qr = remember(kakaoUrl, onPhone) { kakaoUrl?.takeIf { !onPhone && code != null }?.let(::qrModules) }
    val count = "${formatNumber(creditedCount)}개"
    // 아이폰 사파리판은 신청이 만들어진 뒤(누름 밖) 복사해 사파리가 막을 수 있다: 복사해 뒀다고 하지 않고 "메시지 복사"를 누르게 한다.
    val copiedUpfront = !com.dccleaner.app.ui.screen.LocalScreenFeatures.current.inBrowser
    val done = stage == ChargeStage.CHARGED
    val accent by animateColorAsState(if (done) uiColors.success else uiColors.primary, tween(300), label = "chargeAccent")
    // 머리(진행 막대)와 버튼은 그대로 두고, 단계별 안내만 바꿔 끼운다. 창 높이는 부드럽게 맞춰진다.
    // 단계 아이콘은 두지 않는다(진행 막대·"3단계 중"·제목과 같은 말을 한 번 더 했다).
    ScrollBodyWithButtons(uiColors, body = {
    ChargeProgress(uiColors, stage, accent)
    Spacer(Modifier.height(12.dp))
    AnimatedContent(
        stage,
        transitionSpec = { fadeIn(tween(220, delayMillis = 60)) togetherWith fadeOut(tween(60)) using SizeTransform(clip = false) },
        label = "chargeStage"
    ) { s ->
        Column {
            // 할 일은 둘(메시지 보내기·송금)이다. 마지막 "충전됐어요"는 할 일이 없어 단계로 세지 않는다.
            if (s != ChargeStage.CHARGED) {
                Text("2단계 중 ${s.ordinal + 1}단계", style = MaterialTheme.typography.labelLarge,
                    color = uiColors.primary, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
            }
            Text(
                when (s) {
                    ChargeStage.SEND_REQUEST -> "카톡으로 코드를 보내 주세요"
                    // 금액은 바로 아래 "보낼 금액" 칸이 크게 보여 준다(제목에 또 쓰면 긴 금액이 좁은 폭에서 "요"만 다음 줄로 갔다).
                    ChargeStage.TRANSFER -> "송금해 주세요"
                    ChargeStage.CHARGED -> "충전됐어요"
                },
                style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                // 화면 읽기 프로그램이 단계가 바뀐 걸 알린다.
                modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }
            )
            Spacer(Modifier.height(8.dp))
            Text(
                when (s) {
                    // 보내는 법은 아래 그림이 보여 주므로 한 줄만. 그림이 없을 때(코드를 주지 않는 이전 서버)는 예전 두 줄.
                    ChargeStage.SEND_REQUEST -> when {
                        qr != null -> "휴대폰과 PC 중 편한 쪽으로 보내 주세요."
                        // 아이폰: 아래 "카카오톡 열기"가 누르는 순간 메시지를 복사하고 카카오톡을 연다(누름 안이라 사파리도 복사를 막지 않는다).
                        !copiedUpfront -> "카카오톡 열기를 누르면 메시지가 복사돼요. 오픈채팅에 붙여넣어 보내 주세요."
                        code != null -> "보낼 메시지를 복사해 뒀어요."
                        else -> "보낼 메시지를 복사해 뒀어요.\n카카오톡 오픈채팅에 붙여넣어 보내 주세요."
                    }
                    ChargeStage.TRANSFER -> "$count 충전 메시지를 확인했어요.\n채팅방 왼쪽 아래 + → 송금에서 이\u00A0금액을 붙여넣어 주세요."
                    ChargeStage.CHARGED -> "${count} 지울 수 있어요."
                }.keepWords(),
                style = MaterialTheme.typography.bodyLarge, color = uiColors.textSecondary
            )
            // 휴대폰: 붙여넣기가 안 될 때 코드만 보내도 된다는 걸 주 안내 바로 아래에 굵게 둔다.
            if (s == ChargeStage.SEND_REQUEST && qr == null && code != null) {
                Spacer(Modifier.height(4.dp))
                CodeFallbackLine(uiColors, code)
            }
            if (s == ChargeStage.SEND_REQUEST) {
                Spacer(Modifier.height(16.dp))
                if (qr != null && code != null) {
                    QrSendGuide(uiColors, qr, code, kakaoUrl!!)
                    Spacer(Modifier.height(12.dp))
                    ChargeCodeRow(uiColors, code, "$count · $amount")
                    onCopyRequest?.let { CopyAgainButton(uiColors, it) }
                } else {
                    // 아이폰은 위 설명이 순서(열기 → 붙여넣기 → 보내기)를 말해 말풍선 아래 같은 줄을 두지 않는다.
                    SendRequestGuide(uiColors, code?.let { chargeApplicationText(it, creditedCount, amountWon) }, steps = copiedUpfront)
                    onCopyRequest?.let { CopyAgainButton(uiColors, it, label = if (copiedUpfront) "메시지 다시 복사" else "메시지 복사") }
                }
            }
            // 송금 단계: 보낼 금액과 복사 버튼. 붙여넣으라는 말은 위 본문에 한 번만(사용자 2026-12-03).
            if (s == ChargeStage.TRANSFER) {
                Spacer(Modifier.height(16.dp))
                TransferAmountRow(uiColors, amount) { clipboard.setText(AnnotatedString(chargeTransferAmountClip(amountWon))) }
            }
            if (s != ChargeStage.CHARGED) {
                Spacer(Modifier.height(20.dp))
                ChargeWaitingRow(uiColors, s, inBrowser = !copiedUpfront)
            }
            // 1단계: 다음 단계는 위 대기 줄이 말하고, 돈을 먼저 보내지 않는다는 것만 한 줄로.
            if (s == ChargeStage.SEND_REQUEST) Text(CHARGE_REASSURANCE, Modifier.padding(start = 24.dp, top = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        }
    }
    // 버튼 위 간격 24dp = 여기 12 + 버튼 칸 12.
    Spacer(Modifier.height(12.dp))
    }) {
    // 충전을 마친 사람의 다음 할 일은 삭제다. 창을 닫은 뒤 충전 탭의 큰 "충전하기"를 다음 단계로 알고 또 누르지 않게 한다.
    if (done && onStartDelete != null) {
        PrimaryButton("삭제 시작하기", uiColors, onClick = onStartDelete)
        SecondaryButton("닫기", uiColors, onDismiss)
    } else if (done) PrimaryButton("확인", uiColors, onClick = onDismiss)
    else {
        // PC에서 QR을 보여 주는 동안 이 버튼은 PC 카카오톡을 연다(휴대폰은 QR로 들어간다).
        PrimaryButton(when {
            stage == ChargeStage.TRANSFER -> "카카오톡에서 송금하기"
            qr != null -> "PC 카카오톡으로 열기"
            else -> "카카오톡 열기"
        }, uiColors, onClick = onOpenKakao)
        SecondaryButton("닫기", uiColors, onDismiss)
        Crossfade(stage, animationSpec = tween(250), label = "chargeNote") { s ->
            Text(
                if (s == ChargeStage.SEND_REQUEST) "닫아도 충전 탭에서 이어서 할 수 있어요"
                else transferDeadlineNote(expiresAtMillis?.let { it - rememberTickingNow().value }),
                style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)
            )
        }
    }
    }
}

/** 송금 단계 "금액 복사"가 넣는 글(송금 칸에 붙여넣을 숫자만). */
internal fun chargeTransferAmountClip(amountWon: Int): String = amountWon.toString()

/**
 * 신청 창 카카오톡 버튼이 복사할 글. 송금 단계는 송금 금액([chargeTransferAmountClip]과 같다), 그 밖엔 신청 메시지([application]).
 * 송금 단계에서 신청 메시지를 복사하면 "금액 복사"로 넣어 둔 금액이 덮인다.
 */
internal fun chargeKakaoClip(stage: ChargeStage, amountWon: Int, application: () -> String): String =
    if (stage == ChargeStage.TRANSFER) chargeTransferAmountClip(amountWon) else application()

/** 두 칸 진행 막대(메시지 보내기·송금). 충전되면 둘 다 찬다. 글자(2단계 중 N단계)가 같은 내용을 읽어 준다. */
@Composable
private fun ChargeProgress(uiColors: UiColors, stage: ChargeStage, accent: Color) {
    Row(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(2) { i ->
            val fill by animateColorAsState(if (i <= stage.ordinal) accent else accent.copy(alpha = 0.15f), tween(300), label = "chargeStep")
            Box(Modifier.weight(1f).height(4.dp).background(fill, RoundedCornerShape(2.dp)))
        }
    }
}

/** 이 창이 스스로 바뀐다는 걸 알린다. 한참 그대로면 무엇을 확인할지 알려 준다. */
@Composable
private fun ChargeWaitingRow(uiColors: UiColors, stage: ChargeStage, inBrowser: Boolean) {
    var slow by remember(stage) { mutableStateOf(false) }
    LaunchedEffect(stage) { delay(CHARGE_SLOW_MILLIS); slow = true }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.semantics(mergeDescendants = true) {}) {
        BusyIndicator(Modifier.size(14.dp), color = uiColors.textSecondary, strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            when {
                stage == ChargeStage.SEND_REQUEST && slow -> "확인이 늦어지고 있어요. 메시지를 보냈는지 오픈채팅을 확인해 주세요."
                // 아이폰: 카카오톡에 가 있는 동안 사파리는 이 화면을 멈춰 둔다. 송금까지 카카오톡에서 마치고 돌아오면 바뀐다.
                inBrowser && !slow -> "송금을 마치면 사파리로 돌아와 주세요"
                stage == ChargeStage.SEND_REQUEST -> "보통 1분 안에 송금 안내로 바뀌어요"
                slow -> "확인이 늦어지고 있어요. 송금했다면 오픈채팅에 알려 주세요."
                else -> "송금을 받으면 이 화면이 바로 바뀌어요"
            }.keepWords(),
            style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary
        )
    }
}

private const val CHARGE_SLOW_MILLIS = 3 * 60_000L

/** 충전 창 1단계 안심 한 줄. 다음 단계("보통 1분 안에 송금 안내로 바뀌어요")는 대기 줄이 말한다(사용자 2026-12-03). */
internal const val CHARGE_REASSURANCE = "송금\u00A0전엔\u00A0돈이\u00A0안\u00A0나가요"

/**
 * 송금 단계 창 아래 한 줄: 실제 남은 시간(충전 탭 진행 카드와 같은 [chargeTimeLeftText]) · 송금 전엔 돈이 안 나가요.
 * 남은 시간은 한 덩어리로 붙여 "남음"만 다음 줄로 가지 않게 한다. 시각을 모르면 안심 문구만.
 */
internal fun transferDeadlineNote(remainingMillis: Long?): String =
    (if (remainingMillis == null) CHARGE_REASSURANCE
    else chargeTimeLeftText(remainingMillis).replace(' ', '\u00A0') + "\u00A0· " + CHARGE_REASSURANCE).keepWords()

/** PC에서 휴대폰 채팅방에 손으로 칠 신청 코드와, 운영자가 대조할 개수·금액([detail]). */
@Composable
private fun ChargeCodeRow(uiColors: UiColors, code: String, detail: String) {
    Row(
        Modifier.fillMaxWidth().background(uiColors.surfaceVariant, RoundedCornerShape(16.dp)).padding(16.dp)
            // 한 글자씩 읽어 줘야 받아 적을 수 있다.
            .clearAndSetSemantics { contentDescription = "코드 ${code.toList().joinToString(" ")}. $detail" },
        verticalAlignment = Alignment.Bottom
    ) {
        Column(Modifier.weight(1f)) {
            Text("코드", style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
            Spacer(Modifier.height(4.dp))
            Text(code, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold,
                letterSpacing = 4.sp, color = uiColors.primary)
        }
        Text(detail.keepWords(), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End, modifier = Modifier.padding(bottom = 4.dp))
    }
}

/** 1단계 "메시지 다시 복사"·2단계 "금액 복사". 누르면 잠시 "복사했어요"로 바뀐다. */
@Composable
private fun CopyAgainButton(uiColors: UiColors, onCopy: () -> Unit, label: String = "메시지 다시 복사",
                            modifier: Modifier = Modifier.fillMaxWidth()) {
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(2_000); copied = false } }
    TextButton(onClick = { onCopy(); copied = true }, modifier = modifier) {
        Text(if (copied) "복사했어요" else label, color = uiColors.primary, fontWeight = FontWeight.Medium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
}

/** 2단계 보낼 금액 한 줄과 "금액 복사"(숫자만 복사한다). */
@Composable
private fun TransferAmountRow(uiColors: UiColors, amount: String, onCopy: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(uiColors.surfaceVariant, RoundedCornerShape(16.dp))
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text("보낼 금액", style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
            Text(amount, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = uiColors.primary)
        }
        CopyAgainButton(uiColors, onCopy, label = "금액 복사", modifier = Modifier.heightIn(min = 48.dp))
    }
}

/** 휴대폰: 신청서를 붙여넣을 수 없을 때 코드만 보내도 된다는 한 줄. 주 안내 바로 아래에 굵게 둔다. */
@Composable
private fun CodeFallbackLine(uiColors: UiColors, code: String) {
    Text(
        buildAnnotatedString {
            append("붙여넣기가 안 되면 ".keepWords())
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = uiColors.primary, letterSpacing = 2.sp)) { append(code.keepWords()) }
            // 코드와 "만"이 줄 끝에서 떨어지지 않게 붙인다.
            append("\u2060만 보내도 돼요".keepWords())
        },
        style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold,
        // 한 글자씩 읽어 줘야 받아 적을 수 있다.
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
            contentDescription = "붙여넣기가 안 되면 코드 ${code.toList().joinToString(" ")}만 보내도 돼요"
        }
    )
}

/**
 * 휴대폰 1단계 그림: 오픈채팅에 보낼 신청서를 말풍선으로 보여 주고, 아래에 순서를 한 줄로 둔다(번호는 위 "2단계 중"과 겹쳐 쓰지 않는다).
 * [text]가 없으면(코드를 주지 않는 이전 서버) 말풍선 없이 순서만.
 */
@Composable
private fun SendRequestGuide(uiColors: UiColors, text: String?, steps: Boolean = true) {
    Column(
        Modifier.fillMaxWidth().background(uiColors.surfaceVariant, RoundedCornerShape(16.dp)).padding(16.dp)
            .semantics(mergeDescendants = true) {}
    ) {
        if (text != null) {
            // 위 "보낼 메시지를 복사해 뒀어요"가 이 말풍선의 이름이다(따로 머리글을 두지 않는다).
            // 내가 보낸 말풍선처럼 오른쪽에 붙인다. 꼬리 쪽(오른쪽 위) 모서리만 덜 둥글게.
            Text(
                text,
                modifier = Modifier.align(Alignment.End).widthIn(max = 240.dp)
                    .background(uiColors.primary, RoundedCornerShape(topStart = 16.dp, topEnd = 4.dp, bottomEnd = 16.dp, bottomStart = 16.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                // 어두운 화면의 밝은 파랑 위에서도 읽히게 버튼 글자색을 쓴다.
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimary
            )
            Spacer(Modifier.height(12.dp))
        }
        if (steps) StepsLine("카카오톡 열기 → 붙여넣기 → 보내기", Modifier.fillMaxWidth(), TextAlign.Center)
    }
}

@Composable
private fun StepsLine(text: String, modifier: Modifier, align: TextAlign) {
    Text(text.keepWords(), modifier, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, textAlign = align)
}

/** PC 1단계 그림: 두 길을 나눠 보인다. 위는 휴대폰(QR 찍고 코드 보내기), 아래는 PC 카카오톡(신청서는 PC 클립보드에 복사돼 있다). */
@Composable
private fun QrSendGuide(uiColors: UiColors, modules: List<BooleanArray>, code: String, url: String) {
    Column(Modifier.fillMaxWidth().background(uiColors.surfaceVariant, RoundedCornerShape(16.dp)).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 어두운 화면에서도 카메라가 읽게 늘 흰 바탕에 검은 칸. 둘레 여백(조용한 칸)을 둔다.
            Canvas(
                Modifier.size(116.dp).background(Color.White, RoundedCornerShape(8.dp)).padding(8.dp)
                    .semantics { contentDescription = "오픈채팅방 QR 코드" }
            ) {
                val cell = size.width / modules.size
                modules.forEachIndexed { y, row ->
                    row.forEachIndexed { x, dark ->
                        // 칸 사이 틈이 보이지 않게 살짝 겹쳐 그린다.
                        if (dark) drawRect(Color.Black, Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
                    }
                }
            }
            Spacer(Modifier.width(16.dp))
            // QR을 찍으면 무엇이 열리는지와 실제 주소(가격 파일의 오픈채팅 주소)를 보여 줘 낯선 QR로 보이지 않게 한다(운영자 2026-11-25).
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // 줄 전체를 붙이면(빈칸 없음) PC 최소 창 폭에서 낱말 가운데가 끊겼다. 낱말 단위로만 줄을 바꾼다.
                Text("휴대폰 카메라로 찍으면\n카카오톡 오픈채팅이 열려요".keepWords(), style = MaterialTheme.typography.bodySmall,
                    color = uiColors.textSecondary)
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = uiColors.primary, letterSpacing = 1.sp)) { append(code) }
                    append(" 보내기")
                }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                // 주소는 한 줄로 두고, 칸보다 길면 자르지 않고 글자를 줄인다. 손으로 옮겨 적거나 복사할 수 있게 고를 수 있다.
                SelectionContainer {
                    Text(url.removePrefix("https://").removePrefix("http://"), color = uiColors.textSecondary,
                        fontFamily = FontFamily.Monospace, maxLines = 1, softWrap = false,
                        autoSize = TextAutoSize.StepBased(minFontSize = 6.sp, maxFontSize = 11.sp, stepSize = 0.5.sp))
                }
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = uiColors.outline)
        SendWay(uiColors, "PC 카카오톡", AnnotatedString("아래 버튼 누르고 붙여넣기"), Modifier.fillMaxWidth())
    }
}

@Composable
private fun SendWay(uiColors: UiColors, title: String, how: AnnotatedString, modifier: Modifier) {
    Column(modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        Text(how, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ProxySheetDialog(
    onDismiss: () -> Unit,
    /** 창 전체는 스크롤하지 않는다. 내용이 [ScrollBodyWithButtons]로 본문만 스크롤하고 버튼은 창 아래에 둔다. */
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.padding(horizontal = 20.dp).widthIn(max = 420.dp).fillMaxWidth()
        ) {
            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 16.dp), content = content)
        }
    }
}

/**
 * 본문만 스크롤하고 [buttons]는 늘 창·시트 맨 아래에 보인다(낮은 화면에서 결제 버튼이 스크롤 아래로 숨지 않게, 삭제 시작 창과 같은 방식).
 * 버튼 위 12dp는 여기서 둔다. 본문이 버튼 아래로 더 이어질 때만 그 사이에 선을 그린다(자리는 바뀌지 않는다).
 */
@Composable
private fun ColumnScope.ScrollBodyWithButtons(
    uiColors: UiColors,
    body: @Composable ColumnScope.() -> Unit,
    buttons: @Composable ColumnScope.() -> Unit
) {
    val scroll = rememberScrollState()
    Column(Modifier.weight(1f, fill = false).verticalScroll(scroll), content = body)
    Column(Modifier.fillMaxWidth().drawBehind {
        if (scroll.canScrollForward) drawLine(uiColors.outline, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
    }.padding(top = 12.dp), content = buttons)
}

@Composable
private fun IconBadge(icon: ImageVector, tint: Color) {
    Box(Modifier.size(56.dp).background(tint.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(28.dp), tint = tint)
    }
}

@Composable
private fun ConsentRow(uiColors: UiColors, icon: ImageVector, title: String, body: String) {
    Row {
        Box(Modifier.size(36.dp).background(uiColors.surfaceVariant, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp), tint = uiColors.primary)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title.keepWords(), fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(body.keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
        }
    }
}

/**
 * 초고속 충전 시트(사용자 2026-11-26: 충전 탭으로 튕기지 않게, 시안 3개 흐름 채점 1등 8.5). 사는 화면은 이 시트 하나다(사용자 2026-11-30):
 * 초고속 줄·시작 창·잔고를 다 써 멈춘 작업·충전 탭의 "충전하기"가 모두 이걸 연다.
 * 계정 전체 − 잔고 개수([defaultCounts])의 시간·금액을 보여 주고, 개수는 시트 안에서 고치며, 버튼 하나로 충전 신청을 만든다(휴대폰은 카카오톡까지 연다).
 * [asDialog]면 삭제 중·캡챠·시작 창 위라 같은 내용을 신청 창과 같은 창 틀로 띄운다(시트는 진행 창 아래 깔릴 수 있다).
 * [dismissLabel]은 일반 삭제가 도는 중이면 "일반 삭제 계속하기"([com.dccleaner.app.ui.cleaner.fastChargeDismissLabel]).
 * [onStartDelete]는 충전을 마친 뒤의 "삭제 시작하기"와 같은 일. 잔고로 계정 전체를 지울 수 있으면 충전 대신 이 버튼을 보인다([fastSheetPrimary]).
 * 삭제가 도는 중이라 시작할 수 없으면 null.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FastChargeSheet(
    uiColors: UiColors, pricing: ProxyCleanerPricing, defaultCounts: Pair<Int, Int>, balance: Long, busy: Boolean,
    onCharge: (requestedCount: Int, shownWon: Int) -> Unit, onDismiss: () -> Unit,
    asDialog: Boolean = false, dismissLabel: String = "닫기", reviews: FastReviewSummary? = null, activity: PurchaseActivity? = null,
    onStartDelete: (() -> Unit)? = null, pendingCount: Int? = null, countsKnown: Boolean = true
) {
    if (asDialog) ProxySheetDialog({ if (!busy) onDismiss() }) {
        FastChargeSheetContent(uiColors, pricing, defaultCounts, balance, busy, onCharge, onDismiss, dismissLabel, reviews, activity,
            onStartDelete = onStartDelete, pendingCount = pendingCount, countsKnown = countsKnown,
            modifier = Modifier.fillMaxWidth())
    } else {
        // busy를 State로 읽는다. 값을 바로 잡으면 busy가 바뀔 때마다 새 시트 상태가 만들어져 시트가 내려갔다 올라온다.
        val currentBusy by rememberUpdatedState(busy)
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = { it != SheetValue.Hidden || !currentBusy })
        ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, sheetGesturesEnabled = false, dragHandle = SheetTopSpacer,
            containerColor = uiColors.card) {
            // 바텀시트는 스스로 스크롤하지 않는다. 본문은 시트 안에서 스크롤하고 결제 버튼은 늘 아래에 보인다.
            // 개수 칸에 키보드가 올라오면 시트 전체를 그만큼 올린다(버튼은 키보드 바로 위, 본문은 줄어든 칸에서 스크롤).
            FastChargeSheetContent(uiColors, pricing, defaultCounts, balance, busy, onCharge, onDismiss, dismissLabel, reviews, activity,
            onStartDelete = onStartDelete, pendingCount = pendingCount, countsKnown = countsKnown,
                modifier = Modifier.fillMaxWidth().imePadding().navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, bottom = 12.dp))
        }
    }
}

/**
 * [FastChargeSheet] 본문. 시트는 화면 캡처에 안 그려져 따로 둔다. [startEditing]이면 개수 칸을 펼친 채로 연다.
 * 본문은 스스로 스크롤하고 버튼(결제·안내 한 줄·닫기)은 아래에 둔다. [modifier]에 스크롤을 넣지 않는다.
 */
@Composable
internal fun FastChargeSheetContent(
    uiColors: UiColors, pricing: ProxyCleanerPricing, defaultCounts: Pair<Int, Int>, balance: Long, busy: Boolean,
    onCharge: (requestedCount: Int, shownWon: Int) -> Unit, onDismiss: () -> Unit,
    dismissLabel: String = "닫기",
    reviews: FastReviewSummary? = null,
    activity: PurchaseActivity? = null,
    startEditing: Boolean = false,
    onStartDelete: (() -> Unit)? = null,
    /** 아직 낼 수 있는 충전 신청의 개수. 있으면 그 개수로 열고 신청이 진행 중이라고 알린다. */
    pendingCount: Int? = null,
    /** 계정 글·댓글 수를 읽었는지. 모르면(갤로그가 막힘·아직 못 읽음) [defaultCounts]의 0을 "다 지울 수 있음"으로 보지 않는다. */
    countsKnown: Boolean = true,
    modifier: Modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 12.dp)
) {
    // 칸을 고치기 전에는 기본값(계정 전체 − 잔고)을 따라간다. 고치면 그 값으로 둔다(일반 삭제 중엔 기본값이 계속 줄어 입력이 지워지지 않게).
    // 진행 중인 신청이 있으면 그 개수를 넣어 둔다(같은 개수로 결제하면 그 신청을 이어 쓴다).
    var edited by remember { mutableStateOf(pendingSheetEdit(pendingCount, defaultCounts, balance, countsKnown)) }
    // 지울 개수가 0이면 처음부터 칸을 연다. 잔고로 계정 전체를 지울 수 있고 지금 시작할 수 있으면 접어 두고 "삭제 시작하기"를 보인다.
    var editing by remember { mutableStateOf(fastSheetStartsEditing(startEditing, balance, defaultCounts, onStartDelete != null, countsKnown)) }
    val postText = edited?.first ?: defaultCounts.first.toString()
    val commentText = edited?.second ?: defaultCounts.second.toString()
    val counts = sheetCounts(edited, defaultCounts)
    val inBrowser = com.dccleaner.app.ui.screen.LocalScreenFeatures.current.inBrowser
    // 금액·시간·충전 개수는 충전 탭에 있던 것과 같은 계산 하나로 낸다.
    val quote = pricing.calculateQuote(counts.first, counts.second)
    val count = quote.totalCount.toLong()
    // 잔고로 계정 전체를 지울 수 있다(개수를 아직 넣지 않았다). 제목이 그 소식을 말하고, 접힌 동안은 개수·금액 줄을 숨긴다.
    val coversAll = balanceCoversAccount(balance, defaultCounts, countsKnown) && count == 0L
    val primary = fastSheetPrimary(balance, defaultCounts, count, onStartDelete != null, countsKnown)
    Column(modifier) { ScrollBodyWithButtons(uiColors, body = {
        Text("초고속 삭제", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = uiColors.primary)
        Spacer(Modifier.height(4.dp))
        // 결과(다 지우는 시간)를 먼저, 그 바로 아래 초고속의 방법(캡챠 없음·앱을 꺼도 계속), 일반 삭제 비교는 그 아래 줄.
        // ("5분마다 캡챠" 바로 다음 줄이 "캡챠 없이"로 시작하면 두 줄이 한 방법의 설명처럼 엇갈려 읽혔다.) 개수를 고치면 바로 다시 계산한다.
        // 좁은 창(시작 창 위 창)에서 "지워요"만 다음 줄로 가지 않게 "다 지워요"를 붙인다.
        // 다 지우는 시간은 충전할 개수(모자란 만큼)가 아니라 남은 개수까지 더한 전체다(기본값이면 계정 전체). 금액·충전 개수는 모자란 만큼.
        val allCount = count + balance.coerceAtLeast(0L)
        val allSeconds = pricing.calculateQuote(allCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), 0).estimatedSeconds
        if (count > 0) Text("약 ${formatProxyDuration(allSeconds).removePrefix("약 ")}이면 다\u00A0지워요".keepWords(),
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
        else Text(if (coversAll) "남은 ${formatNumber(balance)}개로 계정 전체를 지울 수 있어요".keepWords() else "지울 개수를 넣어 주세요", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() })
        Spacer(Modifier.height(4.dp))
        Text((if (com.dccleaner.app.ui.screen.LocalScreenFeatures.current.inBrowser) "캡챠 없이 · 페이지를 닫아도 서버가 계속 지워요" else "캡챠 없이 · 앱을 꺼도 서버가 계속 지워요").keepWords(), color = uiColors.textSecondary)
        // 일반 삭제 시간은 시작 창·계산 페이지(docs/estimate.html)와 같은 시간당 개수에 10분 반올림.
        val generalSeconds = allCount * 3_600 / directDeletionsPerHour(false)
        if (count > 0 && generalShownSlower(allSeconds, generalSeconds)) {
            val generalTime = formatQuoteDuration(generalSeconds, stepMinutes = 10L).removePrefix("약 ")
            // 좁은 창에서 "캡챠"만 다음 줄로 가지 않게 " · "에서만 줄이 바뀐다.
            Text(("일반 삭제로는 약 $generalTime".replace(' ', '\u00A0') + " · " + "${CAPTCHA_INTERVAL_MINUTES}분마다 캡챠".replace(' ', '\u00A0'))
                .keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
        }
        Spacer(Modifier.height(16.dp))
        // 개수는 아래 결제 금액과 같은 오른쪽 끝에 맞춘다. 설명과 "개수 바꾸기"는 그 바로 아래 한 줄(설명이 숫자 옆에 끼면 좁은 창에서 두세 줄로 쪼개졌다).
        val folded = coversAll && !editing
        if (!folded) Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("지울 개수", Modifier.weight(1f), color = uiColors.textSecondary)
            Text("${formatNumber(count)}개", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
        // 설명은 기본값일 때만(고친 개수에는 맞지 않는다).
        val note = when {
            // 잔고로 다 지울 수 있다는 말은 제목에 있다.
            coversAll -> null
            pendingCount != null -> "진행 중인 충전 신청이 있어요" + (if (editing) " · " else "\n") + "개수를 바꾸면 새로 신청해요".replace(' ', '\u00A0')
            counts != defaultCounts -> null
            // 계정 수를 모르면 "계정 전체" 설명이 틀린 말이다(위 제목이 개수를 넣어 달라고 한다).
            !countsKnown -> null
            balance > 0 -> "계정 전체에서 남은 ${formatNumber(balance)}개를 뺐어요"
            // 칸을 펼치면 한 줄. "개수 바꾸기" 옆 좁은 칸에서는 " · "로 이으면 폰 폭에서 줄 끝에 "·"만 남아 두 줄로 나눈다.
            else -> "계정 전체 글·댓글 수예요" + (if (editing) " · " else "\n") + "일부만 지우면 줄일 수 있어요".replace(' ', '\u00A0')
        }
        if (note != null || !editing) Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).layout { m, c ->
            // "개수 바꾸기"의 누르는 높이(44dp) 때문에 생기는 위 틈을 당겨 설명이 개수 줄에 붙어 보이게 한다.
            val p = m.measure(c)
            val cut = if (editing || folded) 0 else 8.dp.roundToPx()
            layout(p.width, p.height - cut) { p.place(0, -cut) }
        }, verticalAlignment = Alignment.CenterVertically) {
            // 접힌 "삭제 시작하기" 시트에서는 더 충전하려는 사람만 칸을 펼친다(글 버튼을 왼쪽에, 설명 없이).
            if (folded) TextButton(onClick = { editing = true }, enabled = !busy, modifier = Modifier.heightIn(min = 44.dp),
                contentPadding = PaddingValues(start = 0.dp, end = 12.dp)) { Text("더 충전하려면 개수 바꾸기") }
            else {
                Text(note.orEmpty().keepWords(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                if (!editing) TextButton(onClick = { editing = true }, enabled = !busy, modifier = Modifier.heightIn(min = 44.dp),
                    contentPadding = PaddingValues(start = 12.dp, end = 0.dp)) { Text("개수 바꾸기") }
            }
        }
        // 충전 탭에 있던 칸 그대로(숫자만, 9자리까지). 0이면 아래 버튼이 꺼진다.
        if (editing) Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CountField(postText, { edited = it to commentText }, "게시글 수", enabled = !busy, modifier = Modifier.weight(1f))
            CountField(commentText, { edited = postText to it }, "댓글 수", enabled = !busy, modifier = Modifier.weight(1f))
        }
        if (!folded) Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("금액", Modifier.weight(1f), color = uiColors.textSecondary)
            Text(if (count == 0L) "—" else formatWon(quote.finalPrice.toDouble()), style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, color = if (count == 0L) uiColors.textSecondary else Color.Unspecified)
        }
        // 개수를 고치는 동안은 1개당 값(많이 지울수록 싸진다)을 같이 보여 준다(충전 탭에 있던 줄).
        if (editing && count > 0) priceBreakdownText(quote.originalPrice, quote.finalPrice, quote.discountPercent, quote.creditedCount)
            ?.let { Text(it.keepWords(), style = MaterialTheme.typography.bodySmall,
                color = if (quote.discountPercent > 0) uiColors.success else uiColors.textSecondary) }
        // 최소 결제 금액 때문에 더 충전되면 그 자리에서 알린다.
        if (count > 0 && quote.creditedCount > count) Text(minimumBonusText(pricing.minimumPrice, quote.creditedCount, count).keepWords(),
            style = MaterialTheme.typography.bodySmall, color = uiColors.success)
        // "기한 없이"는 충전 탭 잔고 카드로 옮겼다(사용자 2026-12-03).
        // 실제 이용 후기(바로 공개, 운영자가 숨긴 글은 빠짐, 5개 모이기 전엔 아무것도 안 그림)와 실제 충전 한 줄(충전 탭과 같은 줄).
        FastReviewsBlock(reviews, uiColors, Modifier.padding(top = 16.dp))
        activity?.takeIf { it.hasSummary }?.let { PurchaseActivityLine(uiColors, it, Modifier.fillMaxWidth().padding(top = 12.dp)) }
        // 버튼 위 간격 20dp = 여기 8 + 버튼 칸 12.
        Spacer(Modifier.height(8.dp))
    }) {
        // 누르면 신청을 만들고(휴대폰은 메시지 복사 + 카카오톡 열기까지) 신청 창이 남는다. 돈은 송금할 때 나간다(아래 줄).
        if (primary == FastSheetPrimary.START_DELETE && onStartDelete != null) PrimaryButton("삭제 시작하기", uiColors, enabled = !busy, onClick = onStartDelete)
        // 아이폰 사파리판은 이 버튼이 카카오톡을 바로 열지 않는다(신청 창의 "카카오톡 열기"가 연다).
        else PrimaryButton(if (busy) "금액 확인 중…" else if (count > 0) ((if (inBrowser) "" else "카카오톡으로 ") + "${formatWon(quote.finalPrice.toDouble())} 충전하기").keepWords()
            else if (inBrowser) "충전하기" else "카카오톡으로 충전하기", uiColors,
            enabled = !busy && count > 0, onClick = { onCharge(quote.totalCount, quote.finalPrice) })
        // 결제 안내는 충전 버튼일 때만.
        if (primary == FastSheetPrimary.CHARGE) Text(PAY_METHOD_NOTE.keepWords(),
            style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp), textAlign = TextAlign.Center)
        // 신청을 만드는 중에는 닫지 않는다(닫은 뒤 신청 창이 저절로 뜨지 않게, 바깥 터치·뒤로 가기도 같다).
        SecondaryButton(dismissLabel, uiColors) { if (!busy) onDismiss() }
    } }
}

/** 최소 결제 금액 때문에 더 충전될 때 "최소 3,000원이라 10,000개를 드려요 (7,000개 더)". 손해가 아니라 덤으로 읽히게. */
internal fun minimumBonusText(minimumPriceWon: Int, creditedCount: Long, requestedCount: Long): String =
    "최소 ${formatWon(minimumPriceWon.toDouble())}이라 ${formatNumber(creditedCount)}개를 드려요 (${formatNumber(creditedCount - requestedCount)}개 더)"

/** 시트의 게시글·댓글 수 칸. 숫자만 받고 9자리에서 자른다(충전 탭 칸과 같은 검증). */
@Composable
private fun CountField(value: String, onValueChange: (String) -> Unit, label: String, enabled: Boolean, modifier: Modifier) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = { input -> onValueChange(input.filter(Char::isDigit).take(9)) },
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        // 위 "지울 개수 1,078,333개"와 같게 칸에도 쉼표를 보인다(값은 숫자만).
        visualTransformation = ThousandsTransformation,
        modifier = modifier
    )
}

/** 숫자만 든 칸에 천 단위 쉼표를 보여 준다. */
private object ThousandsTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val digits = text.text
        // 앞에 0이 붙은 값("05")은 그대로 보인다(쉼표 글과 숫자 수가 어긋나지 않게).
        val number = digits.toLongOrNull()?.takeIf { it.toString() == digits } ?: return TransformedText(text, OffsetMapping.Identity)
        val out = formatNumber(number)
        // 쉼표는 j번째 숫자 앞(j > 0, 뒤에 남은 숫자가 3의 배수)에 들어간다.
        fun commasBefore(offset: Int) = (1 until offset.coerceAtMost(digits.length)).count { (digits.length - it) % 3 == 0 }
        return TransformedText(AnnotatedString(out), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = offset + commasBefore(offset)
            override fun transformedToOriginal(offset: Int) = (offset - out.take(offset).count { it == ',' }).coerceIn(0, digits.length)
        })
    }
}

@Composable
private fun PrimaryButton(text: String, uiColors: UiColors, enabled: Boolean = true, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        enabled = enabled,
        // 긴 글("카카오톡으로 102,300원 충전하기")이 좁은 창에서 두 줄이 돼도 잘리지 않게 높이는 최소만 둔다.
        // 앱의 다른 주 버튼(탭 아래 고정 버튼·진행 화면)과 같은 높이·모서리.
        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(containerColor = uiColors.primary)
    ) { Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center) }
}

@Composable
private fun SecondaryButton(text: String, uiColors: UiColors, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(text, color = uiColors.textSecondary, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ProxyCancelDialog(uiColors: UiColors, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("초고속 삭제를 중단할까요?") },
        text = { Text("몇 초 안에 멈추고, 안 쓴 개수는\u00A0돌려드려요.".keepWords()) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("삭제 중단", color = uiColors.danger) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("계속 지우기") } }
    )
}

/**
 * 일반 삭제 중에 충전되면 초고속 삭제로 바꿀지 묻는다. 바꾸면 일반 삭제를 끝내고 삭제 시작 창을 연다.
 * 충전 완료 창 바로 뒤에 뜨므로 같은 시트 모양을 쓴다.
 * [remainingCount]는 로그인 때 받은 글·댓글 수로 낸 추정치라 모르면(0) 줄을 숨긴다.
 */
@Composable
internal fun ProxyHandOffDialog(uiColors: UiColors, remainingCount: Long, balance: Long, onConfirm: () -> Unit, onDismiss: () -> Unit,
                                /** 이번 작업의 실제 남은 대상(갤러리 일부·조건이면 그 대상, 모르면 0). 경고·"N개만" 버튼은 이것과 잔고로 정한다. */
                                taskRemaining: Long = remainingCount) {
    ProxySheetDialog(onDismiss) { ScrollBodyWithButtons(uiColors, body = {
        IconBadge(Icons.Rounded.Bolt, uiColors.primary)
        Spacer(Modifier.height(20.dp))
        // 동의 창처럼 두 줄로 나눠 큰 글씨에서도 단어 중간에 끊기지 않게 한다.
        Text("초고속 삭제로\n바꿀까요?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
            modifier = Modifier.semantics { heading() })
        // 잔고가 모자라면(또는 남은 대상을 모르면) 일부만 지우고 멈춘다는 걸 제목 바로 아래에서 먼저 알린다.
        val partial = handOffPartial(taskRemaining, balance)
        if (partial) {
            Spacer(Modifier.height(12.dp))
            Text(
                // 넘기기 전에 나머지를 이어 지울 길이 있다는 걸 알아야 정할 수 있다(멈춘 화면의 버튼은 넘긴 뒤에야 보인다).
                ((if (taskRemaining <= 0L) "남은 삭제 개수 ${formatNumber(balance)}개를 다 쓰면 초고속 삭제가\u00A0멈춰요."
                else "남은 ${formatNumber(balance)}개만큼 초고속으로 지우고\u00A0멈춰요.") +
                    " 나머지는 충전하거나 일반 삭제로 이어서\u00A0지워요.").keepWords(),
                style = MaterialTheme.typography.bodyMedium, color = uiColors.warningText,
                modifier = Modifier.fillMaxWidth().background(uiColors.warning.copy(alpha = 0.14f), RoundedCornerShape(12.dp)).padding(12.dp)
            )
        }
        Spacer(Modifier.height(12.dp))
        Text("일반 삭제를 끝내고 시작 화면에서 초고속으로 이어서 지워요.".keepWords(),
            style = MaterialTheme.typography.bodyLarge, color = uiColors.textSecondary)
        Spacer(Modifier.height(20.dp))
        Column(Modifier.fillMaxWidth().background(uiColors.surfaceVariant, RoundedCornerShape(16.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (remainingCount > 0) HandOffCountRow("남은 대상", "약 ${formatNumber(remainingCount)}개", uiColors)
            HandOffCountRow("남은 삭제 개수", "${formatNumber(balance)}개", uiColors)
        }
        // 버튼 위 간격 24dp = 여기 12 + 버튼 칸 12.
        Spacer(Modifier.height(12.dp))
    }) {
        // 남은 대상을 알 때만 "N개만"이라고 쓴다(모르면 잔고가 남은 대상보다 많을 수도 있다).
        PrimaryButton(if (taskRemaining > 0 && balance < taskRemaining) "${formatNumber(balance)}개만 초고속으로 지우기"
            else "초고속으로 바꾸기", uiColors, onClick = onConfirm)
        SecondaryButton("일반 삭제 계속하기", uiColors, onDismiss)
    } }
}

/**
 * 넘기기 창이 "남은 N개만큼 지우고 멈춰요"를 알릴지. 보이는 개수(계정 기준, 시작 창과 같은 수)가 아니라 이번 작업의 실제 남은 대상
 * [taskRemaining] 대비 잔고가 모자랄 때만(결정 기록 "모자란 채로 넘길 때"). 남은 대상을 모르면(0) 알린다.
 */
internal fun handOffPartial(taskRemaining: Long, balance: Long): Boolean = taskRemaining <= 0L || balance < taskRemaining

@Composable
private fun HandOffCountRow(label: String, value: String, uiColors: UiColors) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = uiColors.textSecondary)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

/**
 * 잔고가 있고 기본 지울 개수(계정 전체 − 잔고)가 0이다: 잔고로 계정 전체를 지울 수 있다.
 * 계정 글·댓글 수를 모르면([countsKnown] false, 0으로 들어온다) 모르는 것이라 false.
 */
internal fun balanceCoversAccount(balance: Long, defaults: Pair<Int, Int>, countsKnown: Boolean = true): Boolean =
    countsKnown && balance > 0 && defaults.first.toLong() + defaults.second == 0L

/** 충전 시트의 주 버튼. */
internal enum class FastSheetPrimary { START_DELETE, CHARGE }

/**
 * 잔고로 계정 전체를 지울 수 있고, 개수를 넣지 않았고(0개), 지금 시작할 수 있으면([canStart]: 삭제가 도는 중이 아니다) "삭제 시작하기".
 * 개수를 넣으면(더 충전) 또는 시작할 수 없으면 지금처럼 충전 버튼(0개면 꺼짐).
 */
internal fun fastSheetPrimary(balance: Long, defaults: Pair<Int, Int>, count: Long, canStart: Boolean, countsKnown: Boolean = true): FastSheetPrimary =
    if (canStart && count == 0L && balanceCoversAccount(balance, defaults, countsKnown)) FastSheetPrimary.START_DELETE else FastSheetPrimary.CHARGE

/** 시트를 열 때 개수 칸을 펼칠지. 지울 개수가 0이면 펼치되, 잔고로 다 지울 수 있고 바로 시작할 수 있으면 접어 둔다. */
internal fun fastSheetStartsEditing(startEditing: Boolean, balance: Long, defaults: Pair<Int, Int>, canStart: Boolean, countsKnown: Boolean = true): Boolean =
    startEditing || (defaults.first.toLong() + defaults.second == 0L && !(canStart && balanceCoversAccount(balance, defaults, countsKnown)))

/**
 * 진행 중인 신청([pendingCount])이 있으면 시트 칸에 처음 넣어 둘 (게시글, 댓글) 글. 금액은 합계로만 정해지므로 게시글 칸을 기본값까지 채우고
 * 나머지를 댓글 칸에 둔다. 신청이 없거나, 개수가 기본값과 같거나, 잔고로 계정 전체를 지울 수 있으면(시트가 "삭제 시작하기") null.
 */
internal fun pendingSheetEdit(pendingCount: Int?, defaults: Pair<Int, Int>, balance: Long, countsKnown: Boolean = true): Pair<String, String>? {
    if (pendingCount == null || pendingCount <= 0 || balanceCoversAccount(balance, defaults, countsKnown)) return null
    if (pendingCount.toLong() == defaults.first.toLong() + defaults.second) return null
    val posts = minOf(defaults.first.coerceAtLeast(0), pendingCount)
    return posts.toString() to (pendingCount - posts).toString()
}

/** 시트가 신청할 (게시글, 댓글) 수. 고친 칸이 있으면 그 값(빈 칸·숫자 아님은 0), 없으면 기본값(계정 전체 − 잔고). */
internal fun sheetCounts(edited: Pair<String, String>?, defaults: Pair<Int, Int>): Pair<Int, Int> =
    if (edited == null) defaults else (edited.first.toIntOrNull() ?: 0) to (edited.second.toIntOrNull() ?: 0)

package com.dccleaner.app.ui.cleaner

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Icon
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.dccleaner.app.ui.theme.IconChip
import com.dccleaner.app.ui.theme.PickMark
import com.dccleaner.app.ui.theme.pickedBackground
import com.dccleaner.app.ui.theme.tabularNums
import com.dccleaner.app.model.ProxyCleanerPricing
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.model.calculateQuote
import com.dccleaner.app.model.formatWon
import com.dccleaner.app.ui.dialog.directDeletionsPerHour
import com.dccleaner.app.ui.card.MIN_TRUSTED_SPEED_PER_HOUR
import com.dccleaner.app.ui.dialog.formatNumber
import com.dccleaner.app.ui.dialog.hourlyDeletionCount
import com.dccleaner.app.ui.dialog.keepWords

/** "어떻게 지울까요" 3줄. 화면에 보이는 순서와 같다. */
enum class DeleteMethod { GENERAL, FAST, TWO_CAPTCHA }

/**
 * 지금 모드. 초고속 스위치(서버 삭제)가 켜졌으면 초고속, 아니면 확인된 2Captcha 키가 있고 "쓰지 않음"이 아니면 2Captcha, 아니면 일반.
 * 삭제 중 화면은 [useProxy] false, [hasTwoCaptchaKey]에 엔진이 실제로 키를 쓰는지를 넘긴다.
 */
internal fun currentDeleteMethod(useProxy: Boolean, hasTwoCaptchaKey: Boolean, twoCaptchaOff: Boolean): DeleteMethod = when {
    useProxy -> DeleteMethod.FAST
    hasTwoCaptchaKey && !twoCaptchaOff -> DeleteMethod.TWO_CAPTCHA
    else -> DeleteMethod.GENERAL
}

/**
 * 삭제 작업(엔진)에 넘길 2Captcha 키. 클리너 탭 표시([currentDeleteMethod]의 "키 있음 + 확인 성공")와 같은 기준이라
 * 확인 전·확인 실패(네트워크 포함)·쓰지 않음이면 빈 키다. 일반으로 보이는데 2Captcha 돈이 나가는 일이 없게 한다.
 */
fun twoCaptchaKeyForTask(key: String, valid: Boolean?, off: Boolean): String =
    if (off || valid != true) "" else key

/**
 * 키 확인이 끝났을 때 Cleaner·도는 삭제에 넣을 키. 확인 성공이고 그 사이 키를 고치지 않았을 때만 넣고([checkedKey] == [currentKey]),
 * 쓰지 않음이면 빈 키. null이면 아무것도 바꾸지 않는다(틀림·확인 못 함·늦게 끝난 옛 키 확인).
 */
fun twoCaptchaKeyAfterCheck(checkedKey: String, currentKey: String, valid: Boolean?, off: Boolean): String? =
    if (valid == true && checkedKey == currentKey) twoCaptchaKeyForTask(checkedKey, valid, off) else null

/**
 * 3줄이 보는 "초고속 작업이 돈다". 계정을 바꾼 직후 남아 있는 예전 계정의 작업([jobForCurrentAccount] false)은 보지 않는다.
 * 시작 요청 중([starting])은 계정과 상관없이 잠깐이라 그대로 본다.
 */
internal fun fastJobRunning(starting: Boolean, jobForCurrentAccount: Boolean, active: Boolean, needsSettlement: Boolean): Boolean =
    starting || (jobForCurrentAccount && (active || needsSettlement))

/** 3줄 중 하나를 눌렀을 때 할 일. */
internal enum class MethodAction {
    /** 일반 모드(초고속 끔, 2Captcha 키는 두고 쓰지 않음). */
    USE_GENERAL,
    /** 2Captcha 모드(초고속 끔, 쓰지 않음 해제). */
    USE_TWO_CAPTCHA,
    /** 2Captcha 설정 창(키가 없거나 이미 2Captcha 모드일 때). */
    OPEN_TWO_CAPTCHA_SETUP,
    /** 초고속 모드(시작 창의 초고속 스위치를 켠 상태). */
    USE_FAST,
    /** 개수를 넣은 충전 화면. */
    CHARGE,
    /** 일반 삭제를 끝내고 초고속으로 바꿀지 묻는 창. */
    HAND_OFF,
    /** 로그인 뒤 잔고를 아직 못 읽었다. 잔고를 확인한 뒤 다시 판단한다(기존 구매자를 충전으로 보내지 않게). */
    CHECK_BALANCE,
    /** 초고속 작업이 도는 중이다(잔고가 0으로 읽힌다). 초고속 진행 화면을 연다. */
    OPEN_FAST_PROGRESS,
    /** 삭제 중인데 잔고는 있지만 지금은 바꿀 수 없다(이유를 한 줄로 알린다, 충전으로 보내지 않는다). */
    CANT_SWITCH,
    /** 초고속이 도는 중에(진행 화면·클리너 탭) 다른 방식을 골랐다. 초고속을 멈출지 묻고, 멈추면 그 방식으로 모드만 바꾼다(새 삭제는 시작하지 않는다). */
    STOP_FAST_FIRST,
    /** 초고속을 이미 멈췄고 정산을 기다리는 중에 다른 방식을 골랐다. 멈출 게 없어 끝날 때까지 기다리라고 알린다. */
    FAST_FINISHING
}

/**
 * [picked]를 눌렀을 때 할 일. [deleting]이면 일반 삭제 중(진행·캡챠 화면)이라 초고속은 잔고가 있으면 바꾸기 창(바꿀 수 있는 상황,
 * [canHandOff]; 잔고가 남은 대상보다 적으면 그만큼 지우고 멈춘다), 없으면 충전이다. [remaining]은 지금 판단에 쓰지 않는다.
 * 클리너 탭에서는 남은 삭제 개수가 있으면 초고속 모드, 없거나 이미 초고속이면 충전 시트.
 * 초고속 작업이 돌거나([fastRunning]) 잔고를 아직 못 읽었으면([balanceChecked] false) 충전으로 보내지 않는다.
 * [fastDeleting]이면 초고속 진행 화면이라 초고속은 그대로(진행 화면), 다른 줄은 초고속을 먼저 멈춰야 한다.
 * 클리너 탭에서 이 계정 초고속이 돌 때([fastRunning], 일반 삭제 중 아님)도 다른 줄은 진행 화면과 같다.
 * 정산을 기다리는 중이면([fastSettling]) 멈출 게 없어 [MethodAction.FAST_FINISHING].
 */
internal fun methodAction(
    picked: DeleteMethod, current: DeleteMethod, deleting: Boolean,
    hasTwoCaptchaKey: Boolean, balance: Long?, remaining: Long?, canHandOff: Boolean,
    balanceChecked: Boolean = true, fastRunning: Boolean = false, fastDeleting: Boolean = false,
    fastSettling: Boolean = false
): MethodAction {
    if (fastDeleting && picked == DeleteMethod.FAST) return MethodAction.OPEN_FAST_PROGRESS
    if (picked != DeleteMethod.FAST && (fastDeleting || (fastRunning && !deleting))) {
        return if (fastSettling) MethodAction.FAST_FINISHING else MethodAction.STOP_FAST_FIRST
    }
    val credits = balance ?: 0L
    return when (picked) {
        DeleteMethod.GENERAL -> MethodAction.USE_GENERAL
        DeleteMethod.TWO_CAPTCHA ->
            if (hasTwoCaptchaKey && current != DeleteMethod.TWO_CAPTCHA) MethodAction.USE_TWO_CAPTCHA else MethodAction.OPEN_TWO_CAPTCHA_SETUP
        // 잔고를 먼저 본다: 계정을 바꾼 직후 읽기 전에는 이 계정의 작업도 모른다(예전 계정 작업으로 "진행 중"이 되지 않게).
        DeleteMethod.FAST -> when {
            !balanceChecked -> MethodAction.CHECK_BALANCE
            fastRunning -> if (deleting) MethodAction.CANT_SWITCH else MethodAction.OPEN_FAST_PROGRESS
            // 이미 초고속을 쓰는 중이면 다시 눌러 충전 시트를 연다("N개 부족" 글도 이 줄 안에 있다). 2Captcha 줄이 키 설정을 여는 것과 같다.
            !deleting -> if (credits > 0 && current != DeleteMethod.FAST) MethodAction.USE_FAST else MethodAction.CHARGE
            // 남은 잔고만큼은 언제나 넘길 수 있다(모자라면 넘기기 창이 그만큼 지우고 멈춘다고 알린다, 사용자 2026-11-26).
            credits > 0 -> if (canHandOff) MethodAction.HAND_OFF else MethodAction.CANT_SWITCH
            else -> MethodAction.CHARGE
        }
    }
}

/** 잔고 없이 초고속 줄을 눌렀을 때 여는 곳. [DIALOG]는 시트와 같은 내용을 창으로(진행 창 아래 깔리지 않게). */
internal enum class FastChargeEntry { CHARGE_TAB, SHEET, DIALOG }

/**
 * 충전하러 갈 때(초고속 줄·시작 창·잔고를 다 써 멈춘 작업·충전 탭) 어디로 갈지. 카톡 주소·가격을 모르면 충전 탭(오류·새로고침이 거기 있다),
 * 삭제 화면(진행·캡챠·시작 창) 위라면 충전 창, 아니면 클리너 위 충전 시트(사용자 2026-11-26).
 * 낼 수 있는 신청이 있어도 시트를 연다(그 개수를 넣어 두고, 같은 개수면 그 신청을 이어 쓴다, 사용자 2026-12-01).
 * 지울 개수가 0이어도 시트를 연다(시트 안에서 개수를 넣는다, 사용자 2026-11-30 사는 화면을 시트 하나로).
 */
internal fun fastChargeEntry(kakaoReady: Boolean, overDeleteScreen: Boolean): FastChargeEntry = when {
    !kakaoReady -> FastChargeEntry.CHARGE_TAB
    overDeleteScreen -> FastChargeEntry.DIALOG
    else -> FastChargeEntry.SHEET
}

/** 충전 뒤 "삭제 시작하기"가 할 일. */
internal enum class AfterChargeStart { KEEP_START_DIALOG, OPEN_START_DIALOG }

/**
 * 충전 뒤 "삭제 시작하기". 시작 창이 아직 열려 있으면(시작 창에서 충전하러 왔다: 충전 시트·신청 창은 그 위에 뜬다) 충전 창만 닫아
 * 그 시작 창을 그대로 보여 준다. 다시 열면 세션 확인이 또 돌고 창이 처음 값으로 다시 만들어진다. 아니면 클리너 탭에서 새로 연다.
 * 어느 쪽이든 화면은 초고속을 켠다(방금 돈을 내고 누른 버튼).
 */
internal fun afterChargeStart(startDialogOpen: Boolean): AfterChargeStart =
    if (startDialogOpen) AfterChargeStart.KEEP_START_DIALOG else AfterChargeStart.OPEN_START_DIALOG

/** 충전 창의 닫기 글. 그 뒤에서 일반 삭제가 도는 중이면 "일반 삭제 계속하기", 2Captcha로 도는 중이거나 지우는 중이 아니면 "닫기". */
internal fun fastChargeDismissLabel(deleting: Boolean, running: DeleteMethod): String =
    if (deleting && running == DeleteMethod.GENERAL) "일반 삭제 계속하기" else "닫기"

/**
 * 충전 시트의 결제 버튼으로 신청을 만든 뒤 바로 카카오톡을 열지. 휴대폰이고 신청 코드가 왔을 때만(복사한 신청서를 그 폰에 붙여넣는다).
 * PC는 휴대폰 QR로 보내는 사람이 많아 신청 창(QR·PC 카카오톡 버튼)만 띄운다.
 */
internal fun opensKakaoRightAway(onPhone: Boolean, code: String?, shownWon: Int? = null, requestWon: Int? = null): Boolean =
    // 버튼에 보인 금액과 서버가 정한 신청 금액이 다르면(가격을 바꾼 직후 등) 카톡으로 넘기지 않고 신청 창에서 서버 금액을 먼저 보게 한다.
    onPhone && code != null && shownWon == requestWon

/**
 * 클리너 탭 3줄에서 초고속을 "사용 중"으로 보일지. 이 계정 초고속이 돌면(정산 대기 포함) 고른 방식과 상관없이 초고속,
 * 초고속을 골랐는데([fastPicked]) 잔고를 아직 모르면 초고속(금액 자리 "확인 중"), 아니면 시작 버튼과 같은 조건([runOnServer]).
 * 시작 창도 이 값으로 방식을 굳힌다(잔고를 못 읽었다고 일반으로 몰래 시작하지 않게).
 */
internal fun fastShownInCleaner(runOnServer: Boolean, fastRunning: Boolean, fastPicked: Boolean, balanceChecked: Boolean): Boolean =
    fastRunning || runOnServer || (fastPicked && !balanceChecked)

/** 클리너 탭 아래 시작 버튼이 시작 대신 할 일. */
internal enum class StartButtonOverride { OPEN_FAST_PROGRESS, CHECK_BALANCE }

/**
 * 클리너 탭 아래 시작 버튼을 시작 대신 쓸 때 그 글자와 할 일. 이 계정 초고속이 돌면(정산 대기 포함) 진행 화면을 열고,
 * (무엇이 도는지는 위 띠·3줄이 말하므로 버튼은 할 일만 말한다)
 * 초고속을 골랐는데 잔고를 아직 모르면 잔고를 다시 확인한다(일반으로 시작하지 않는다). null이면 평소 시작 버튼.
 */
internal fun startButtonOverride(
    fastRunning: Boolean, fastSettling: Boolean, fastPicked: Boolean, balanceChecked: Boolean
): Pair<String, StartButtonOverride>? = when {
    fastSettling -> "진행 상황 보기" to StartButtonOverride.OPEN_FAST_PROGRESS
    fastRunning -> "진행 상황 보기" to StartButtonOverride.OPEN_FAST_PROGRESS
    fastPicked && !balanceChecked -> "남은 개수 다시 확인" to StartButtonOverride.CHECK_BALANCE
    else -> null
}

/** 초고속 금액 아래 "충전 이어서 ›". 낼 수 있는 신청이 있고([pendingResumable], 카톡 주소를 알 때) 초고속 작업이 돌지 않을 때. */
internal fun resumeChargeNote(pendingResumable: Boolean, kakaoReady: Boolean, balanceChecked: Boolean, fastRunning: Boolean): String? =
    if (pendingResumable && kakaoReady && balanceChecked && !fastRunning) "충전 이어서 ›" else null

/**
 * 초고속 진행 화면에서 "멈추고 바꾸기"를 한 뒤 할 일: 고른 방식([picked])을 그대로 적용한다. 지금 모드·잔고는 다시 보지 않는다
 * (멈춘 직후엔 잔고를 다시 읽지 않아 지금 모드가 이미 2Captcha로 읽힐 수 있다). 화면은 일반·2Captcha 모두 초고속을 끈다.
 */
internal fun methodAfterFastStop(picked: DeleteMethod, hasTwoCaptchaKey: Boolean): MethodAction = when (picked) {
    DeleteMethod.GENERAL -> MethodAction.USE_GENERAL
    DeleteMethod.TWO_CAPTCHA -> if (hasTwoCaptchaKey) MethodAction.USE_TWO_CAPTCHA else MethodAction.OPEN_TWO_CAPTCHA_SETUP
    DeleteMethod.FAST -> MethodAction.OPEN_FAST_PROGRESS
}

/**
 * 초고속을 멈출지 묻는 창을 둘지. 창을 연 3줄이 보이지 않게 됐거나([pickerVisible]: 초고속 진행 화면 또는 일반 삭제가 돌지 않는 클리너 탭)
 * 창이 떠 있는 사이 작업이 끝났으면 닫는다(끝난 작업에 묻지 않게).
 */
internal fun stopFastDialogStillValid(pickerVisible: Boolean, jobForCurrentAccount: Boolean, jobActive: Boolean): Boolean =
    pickerVisible && jobForCurrentAccount && jobActive

/**
 * 초고속 줄 오른쪽 글자. 초고속 작업이 돌면 "진행 중"(중단 뒤 정산을 기다리면([fastSettling]) "마무리 중"), 남은 삭제 개수(잔고)가 있으면
 * "남은 N개", 아니면 [count]개 견적 금액(최소 결제 포함, 충전과 같은 계산). 잔고를 아직 못 읽었으면([balanceChecked] false) "확인 중",
 * 읽다가 실패했으면([checkFailed]) "확인 못 함". 가격·개수를 모르면 "—".
 */
internal fun fastPriceText(
    pricing: ProxyCleanerPricing?, count: Long?, balance: Long?,
    balanceChecked: Boolean = true, fastRunning: Boolean = false, fastSettling: Boolean = false, checkFailed: Boolean = false,
    /** 중단을 요청해 러너가 멈추는 중이다(진행 창 제목 "중단하는 중"과 같게). */
    fastStopping: Boolean = false
): String = when {
    !balanceChecked -> if (checkFailed) "확인 못 함" else "확인 중"
    fastRunning -> if (fastStopping) "중단하는 중" else if (fastSettling) "마무리 중" else "진행 중"
    balance != null && balance > 0 -> "남은 ${formatNumber(balance)}개"
    pricing == null || count == null || count <= 0 -> "—"
    else -> formatWon(maxOf(pricing.calculateQuote(count.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), 0).finalPrice,
        pricing.minimumPrice).toDouble())
}

/**
 * 초고속을 쓰는 중인데 남은 삭제 개수가 [count](금액과 같은 계정 전체 글·댓글 수)보다 적으면 금액 아래 작은 글 "N개 부족".
 * 금액 자리가 "남은 N개"일 때만(잔고를 읽었고 초고속 작업이 돌지 않을 때) 붙는다.
 */
internal fun fastShortText(
    inUse: Boolean, count: Long?, balance: Long?,
    balanceChecked: Boolean = true, fastRunning: Boolean = false
): String? {
    if (!inUse || !balanceChecked || fastRunning || balance == null || balance <= 0 || count == null || balance >= count) return null
    return "${formatNumber(count - balance)}개 부족"
}

/**
 * 2Captcha 키는 있는데 확인되지 않았다(앱을 켤 때 연결이 안 돼 확인 못 함, 또는 키가 맞지 않음). 이때 삭제는 일반으로 돌고,
 * 2Captcha 줄 오른쪽에 "키 확인 ›"를 둔다. 쓰지 않음이면 알리지 않는다.
 */
fun twoCaptchaNeedsCheck(key: String, valid: Boolean?, checking: Boolean, off: Boolean): Boolean =
    key.isNotBlank() && valid != true && !checking && !off

/** 확인 못 한 키를 다시 확인하는 최소 간격. */
const val TWO_CAPTCHA_RECHECK_MILLIS = 60_000L

/**
 * 앱으로 돌아왔을 때 확인 못 한 저장된 키([unverifiedKey], 연결 문제로 결과를 못 받은 키)를 다시 확인할지.
 * 그사이 키를 고쳤거나(설정 창에서 직접 확인한다) 확인 중이면 하지 않고, 마지막 확인 뒤 1분이 지나야 한다.
 */
fun twoCaptchaRecheckDue(key: String, unverifiedKey: String?, valid: Boolean?, checking: Boolean, sinceLastCheckMillis: Long): Boolean =
    unverifiedKey != null && key == unverifiedKey && key.isNotBlank() && valid == null && !checking &&
        sinceLastCheckMillis >= TWO_CAPTCHA_RECHECK_MILLIS

/** 3줄 속도 배수 상한. 넘으면 "×50+". */
internal const val METHOD_SPEED_CAP = 50

/** 실제 속도를 기준으로 쓰기 전에 처리해야 하는 개수. 그 전에는 숫자가 크게 흔들린다. */
internal const val METHOD_SPEED_MIN_PROCESSED = 20

/** 3줄 속도 배수를 다시 계산하는 간격. 숫자가 자주 바뀌어 깜빡이지 않게 1분에 한 번. */
internal const val METHOD_SPEED_REFRESH_MILLIS = 60_000L

/**
 * 지금 방식 대비 배수(내림한 정수, 실제보다 부풀리지 않는다). [minimum]보다 작으면 [minimum], 1배도 안 되면(더 느린 방식)·모르면 null.
 * 3줄과 시작 창의 초고속 배수가 같이 쓴다.
 */
internal fun speedTimes(perHour: Int?, basePerHour: Int, minimum: Int = 1): Int? {
    if (perHour == null || perHour <= 0 || basePerHour <= 0) return null
    val times = perHour / basePerHour
    return if (times < 1) null else maxOf(times, minimum)
}

/** 3줄의 "속도 ×N". 지금 쓰는 줄은 늘 ×1. 다른 줄은 [speedTimes], [METHOD_SPEED_CAP]을 넘으면 "×50+". */
internal fun methodSpeedText(perHour: Int?, basePerHour: Int, current: Boolean, minimum: Int = 1): String? {
    if (current) return "×1"
    val times = speedTimes(perHour, basePerHour, minimum) ?: return null
    return if (times > METHOD_SPEED_CAP) "×$METHOD_SPEED_CAP+" else "×$times"
}

/** 초고속 예상 시간당 개수. 일반처럼 조건 때문에 글·댓글을 하나씩 더 열어 보면([halved]) 절반이다(서버도 같은 삭제 엔진). 가격을 모르면 null. */
internal fun fastDeletionsPerHour(pricing: ProxyCleanerPricing?, halved: Boolean = false): Int? =
    pricing?.let { hourlyDeletionCount(it.deletionsPerSecond) }?.let { if (halved) it / 2 else it }

/** 최근부터를 켠 초고속 작업의 예상 속도 배수. 2026-12-06 실측 없음, 첫 작업 실측으로 고칠 것. */
internal const val FAST_NEWEST_FIRST_SPEED_FACTOR = 0.5

/** 초고속 예상 속도·시간을 낼 가격표. 최근부터면 속도만 [FAST_NEWEST_FIRST_SPEED_FACTOR]배로 낮춘다(금액은 그대로). */
internal fun ProxyCleanerPricing.forFastEstimate(newestFirst: Boolean): ProxyCleanerPricing =
    if (newestFirst) copy(deletionsPerSecond = deletionsPerSecond * FAST_NEWEST_FIRST_SPEED_FACTOR) else this

/**
 * 세 줄의 속도 배수. 지금 고른 방식과 상관없이 늘 일반 삭제를 ×1로 둔 배수를 보인다(사용자 2026-11-26: 초고속을 골라도 설명이 사라지지 않게).
 * 기준은 일반·2Captcha로 지우는 중이면 잰 속도([measuredPerHour]), 아니면 같은 조건의 예상 속도([directDeletionsPerHour]).
 * 2Captcha는 같은 조건의 예상 속도(일반보다 느리지 않아 최소 ×1), 초고속은 [fastDeletionsPerHour](최소 ×2).
 */
internal fun methodSpeedTexts(
    measuredPerHour: Int?, pricing: ProxyCleanerPricing?, halved: Boolean = false
): Map<DeleteMethod, String?> {
    val direct = directDeletionsPerHour(halved)
    val base = measuredPerHour ?: direct
    return mapOf(
        DeleteMethod.GENERAL to "×1",
        DeleteMethod.FAST to methodSpeedText(fastDeletionsPerHour(pricing, halved), base, current = false, minimum = 2),
        DeleteMethod.TWO_CAPTCHA to methodSpeedText(maxOf(direct, base), base, current = false)
    )
}

/**
 * 3줄 속도 배수의 기준이 되는 잰 속도. 삭제 중 화면·캡챠 화면이 이 하나를 같이 본다. 처음과 기준을 못 믿을 때는 null(같은 조건의 예상 속도).
 * 엔진의 속도는 이번 실행·이번 단계의 평균이다(캡챠 대기는 한 번당 2분까지만 넣고, 캡챠를 기다리는 동안은 바뀌지 않는다). 앞 갱신에서 1분이 지나야 바꾸고, 이번 단계에서 처리한 개수가
 * [METHOD_SPEED_MIN_PROCESSED]보다 적거나 속도가 [MIN_TRUSTED_SPEED_PER_HOUR]보다 느리면(진행 카드가 "계산 중"으로 두는 속도) 쓰지 않는다.
 * 글→댓글처럼 단계가 바뀌면 버리고 다시 잰다.
 */
internal class MethodSpeedBase(startedAtMillis: Long) {
    var perHour: Int? = null
        private set
    private var updatedAt = startedAtMillis
    private var phase: String? = null

    /** 기준이 바뀌었으면 true. [processedThisPhase]는 이번 실행·이번 단계에서 처리한(지움 + 남김) 개수. */
    fun update(nowMillis: Long, measuredPerHour: Int, processedThisPhase: Int, phase: String): Boolean {
        if (phase != this.phase) {
            val first = this.phase == null
            this.phase = phase
            if (first) return false
            // 새 단계: 기준을 버리고 다시 1분을 기다린다.
            updatedAt = nowMillis
            val had = perHour != null
            perHour = null
            return had
        }
        if (nowMillis - updatedAt < METHOD_SPEED_REFRESH_MILLIS) return false
        updatedAt = nowMillis
        val next = measuredPerHour.takeIf { processedThisPhase >= METHOD_SPEED_MIN_PROCESSED && it >= MIN_TRUSTED_SPEED_PER_HOUR }
        if (next == perHour) return false
        perHour = next
        return true
    }
}

/** 2Captcha 최소 충전(약 $3). 이보다 적게는 넣을 수 없다. */
internal const val TWO_CAPTCHA_MIN_CHARGE_WON = 4_500

/**
 * 2Captcha 줄 금액: [count]개를 다 지울 때 2Captcha에 넣을 돈. 200개마다 캡챠 1번·1번 4원(예전 견적 계산 그대로),
 * 최소 충전보다 적으면 최소 충전(22만 5천 개까지 4,500원). 개수를 모르면 최소 충전.
 */
internal fun twoCaptchaPriceWon(count: Long?): Int =
    maxOf(TWO_CAPTCHA_MIN_CHARGE_WON, ((count ?: 0).coerceAtLeast(0) + 199).div(200).times(4).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())

/**
 * "어떻게 지울까요" 3줄(일반 → 초고속 → 2Captcha). 클리너 탭·일반 삭제 중 화면·캡챠 화면·초고속 진행 화면이 같이 쓴다.
 * 줄 전체가 라디오 버튼 하나다. [fastPrice]가 null이면 초고속 줄을 두지 않는다(초고속을 쓸 수 없는 빌드).
 * 속도 배수([generalSpeed]·[fastSpeed]·[twoCaptchaSpeed], [methodSpeedTexts])가 null이면 "속도 ×N" 없이 캡챠 글만 둔다.
 */
@Composable
fun DeleteMethodPicker(
    uiColors: UiColors,
    current: DeleteMethod,
    fastPrice: String?,
    fastSpeed: String?,
    onPick: (DeleteMethod) -> Unit,
    modifier: Modifier = Modifier,
    /** 초고속 금액 아래 작은 글("N개 부족"). */
    fastPriceNote: String? = null,
    /** 있으면 [fastPriceNote]가 누를 수 있는 파란 글("신청 이어서 ›")이고 누르면 이 일을 한다. */
    onFastPriceNote: (() -> Unit)? = null,
    /** 2Captcha 키가 확인되지 않았다([twoCaptchaNeedsCheck]). 금액 자리에 "키 확인 ›". */
    twoCaptchaNeedsCheck: Boolean = false,
    /** 2Captcha 줄 금액([twoCaptchaPriceWon]). */
    twoCaptchaPriceWon: Int = TWO_CAPTCHA_MIN_CHARGE_WON,
    generalSpeed: String? = "×1",
    twoCaptchaSpeed: String? = "×1",
    /** 낮은 화면이라 세 칸도 낮춘다(그림이 작아진다). */
    low: Boolean = false
) {
    fun detail(speed: String?, captcha: String?, bold: Boolean) = buildAnnotatedString {
        speed?.let {
            if (bold) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("속도 $it") } else append("속도 $it")
            if (captcha != null) append(" · ")
        }
        captcha?.let { append(it.split(" · ").joinToString(" · ") { part -> part.replace(' ', '\u00A0').keepWords() }) }
    }
    Column(modifier.fillMaxWidth()) {
        CleanerSectionLabel("어떻게 지울까요")
        Spacer(Modifier.height(10.dp))
        val twoCaptchaOn = current == DeleteMethod.TWO_CAPTCHA
        val fontScale = LocalDensity.current.fontScale
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // 금액을 나란히 비교하는 세 칸. 좁거나 글씨가 크면 한 줄씩.
            val tiles = maxWidth / fontScale >= 300.dp
            @Composable
            fun method(method: DeleteMethod, icon: ImageVector, chip: Brush?, name: String, detail: AnnotatedString, price: String, priceColor: Color,
                       itemModifier: Modifier, note: String? = null, noteWarning: Boolean = false, onNote: (() -> Unit)? = null) {
                val selected = current == method
                if (tiles) MethodTile(uiColors, icon, chip, name, selected, detail, price, note, priceColor, noteWarning, onNote, low, itemModifier) { onPick(method) }
                else MethodRow(uiColors, icon, chip, name, selected, detail, price, note, priceColor, noteWarning, onNote) { onPick(method) }
            }
            val content: @Composable (Modifier) -> Unit = { item ->
                method(DeleteMethod.GENERAL, Icons.Filled.TouchApp, null, "일반", detail = detail(generalSpeed, null, bold = false),
                    price = "무료", priceColor = Color.Unspecified, itemModifier = item)
                // 초고속을 쓸 수 없는 빌드면 두지 않는다.
                if (fastPrice != null) method(DeleteMethod.FAST, Icons.Filled.Bolt, SolidColor(com.dccleaner.app.ui.proxy.ULTRA_STRONG), "초고속",
                    detail = detail(fastSpeed, com.dccleaner.app.ui.screen.LocalScreenFeatures.current.fastMethodDetail, bold = true),
                    price = fastPrice, priceColor = uiColors.primary, itemModifier = item,
                    note = fastPriceNote, noteWarning = onFastPriceNote == null, onNote = onFastPriceNote)
                method(DeleteMethod.TWO_CAPTCHA, Icons.Filled.SmartToy, null, "2Captcha", detail = detail(twoCaptchaSpeed, "캡챠 자동", bold = false),
                    price = when { twoCaptchaOn -> "키 설정 ›"; twoCaptchaNeedsCheck -> "키 확인 ›"; else -> formatWon(twoCaptchaPriceWon.toDouble()) },
                    priceColor = when { twoCaptchaOn -> uiColors.primary; twoCaptchaNeedsCheck -> uiColors.warningText; else -> Color.Unspecified },
                    itemModifier = item)
            }
            if (tiles) Row(Modifier.selectableGroup().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                content(Modifier.weight(1f).fillMaxHeight())
            } else Column(Modifier.selectableGroup().background(uiColors.card, MaterialTheme.shapes.large).padding(4.dp)) { content(Modifier) }
        }
    }
}

/** 방식 한 칸: 이름, 금액, 속도·캡챠. 고른 칸은 파란 테두리와 체크. [low]면 그림을 이름 앞에 작게 두고 체크를 오른쪽 아래로 옮긴 낮은 칸. */
@Composable
private fun MethodTile(
    uiColors: UiColors, icon: ImageVector, chip: Brush?, name: String, selected: Boolean, detail: AnnotatedString,
    price: String, note: String?, priceColor: Color, noteWarning: Boolean, onNote: (() -> Unit)?, low: Boolean, modifier: Modifier, onClick: () -> Unit
) {
    val shape = MaterialTheme.shapes.large
    Box(
        modifier.clip(shape).background(pickedBackground(uiColors, selected))
            .border(1.5.dp, if (selected) uiColors.primary else Color.Transparent, shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(if (low) 10.dp else 12.dp)
    ) {
      if (low) PickMark(uiColors, selected, modifier = Modifier.align(Alignment.BottomEnd), size = 20.dp)
      Column(Modifier.fillMaxWidth()) {
        if (!low) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconChip(icon, if (chip != null) Color.White else Color.Unspecified, chip)
                Spacer(Modifier.weight(1f))
                PickMark(uiColors, selected)
            }
            Spacer(Modifier.height(8.dp))
        }
        // 잔고는 "초고속 남은 / 30,000개"로 나눠 숫자를 옆 칸 금액과 같은 크기로 둔다.
        val left = price.startsWith("남은 ")
        Row(Modifier.padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (low) Icon(icon, null, Modifier.padding(end = 4.dp).size(16.dp), tint = if (chip != null) uiColors.primary else uiColors.textSecondary)
            Text(buildAnnotatedString {
                append(name)
                if (left) withStyle(SpanStyle(color = uiColors.textSecondary, fontWeight = FontWeight.Normal)) { append(" 남은") }
            }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1,
                autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.bodyMedium.fontSize))
        }
        // "327,400원"도 한 줄에 들어가게 줄인다.
        BasicText(price.removePrefix("남은 ").keepWords(), style = MaterialTheme.typography.titleMedium.tabularNums.copy(fontWeight = FontWeight.Bold,
            color = priceColor.takeOrElse { MaterialTheme.colorScheme.onSurface }), maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = 17.sp))
        note?.let {
            Text(it.keepWords(), style = MaterialTheme.typography.bodySmall,
                color = when { onNote != null -> uiColors.primary; noteWarning -> uiColors.warningText; else -> uiColors.textSecondary },
                fontWeight = if (onNote != null) FontWeight.SemiBold else null,
                modifier = onNote?.let { Modifier.clickable(role = Role.Button, onClick = it).padding(vertical = 4.dp) } ?: Modifier)
        }
        // 칸이 좁아 "속도 ×5 · 캡챠 자동"을 두 줄로 나눈다.
        detail.text.split(" · ").filter { it.isNotEmpty() }.forEachIndexed { index, line ->
            Text(line.keepWords(), Modifier.padding(top = if (index == 0) 4.dp else 0.dp), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
        }
      }
    }
}

@Composable
private fun MethodRow(
    uiColors: UiColors,
    icon: ImageVector,
    chip: Brush?,
    name: String,
    selected: Boolean,
    detail: androidx.compose.ui.text.AnnotatedString,
    price: String,
    note: String?,
    priceColor: Color,
    /** 금액 아래 작은 글이 경고("N개 부족")라 주황. */
    noteWarning: Boolean = false,
    /** 금액 아래 작은 글을 따로 누를 수 있다(파란 글, 줄 누르기와 따로). */
    onNote: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        // 선택 표시(옅은 파란 바탕·체크)는 실제로 고른 줄 하나에만.
        color = if (selected) uiColors.primary.copy(alpha = 0.09f).compositeOver(uiColors.card) else uiColors.card,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Row(Modifier.heightIn(min = 52.dp).padding(start = 12.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconChip(icon, if (chip != null) Color.White else Color.Unspecified, chip)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                // 금액은 이름과 같은 줄에. 설명 옆에 두면 설명이 두 줄로 꺾여 다른 방법이 화면 밖으로 밀린다. 자리가 모자라면 금액이 아랫줄로 간다.
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(name, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.titleSmall.fontSize))
                    Column(horizontalAlignment = Alignment.End) { MethodPrice(uiColors, price, note, priceColor, noteWarning, onNote, TextAlign.End) }
                }
                // 자리가 모자라 줄이 바뀌어도 가운뎃점이 줄 끝에 남지 않게 사이만 띄운다.
                if (detail.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    var start = 0
                    detail.text.split(" · ").forEach { part ->
                        Text(detail.subSequence(start, start + part.length), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                        start += part.length + 3
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            PickMark(uiColors, selected)
        }
    }
}

/** 방식 줄의 금액과 그 아래 작은 글. */
@Composable
private fun MethodPrice(uiColors: UiColors, price: String, note: String?, priceColor: Color, noteWarning: Boolean, onNote: (() -> Unit)?, align: TextAlign) {
    // "키 설정 ›"처럼 누르면 창이 열리는 글은 글자 버튼 모양, 금액은 줄 이름과 같은 크기.
    val action = price.endsWith("›")
    Text(price.keepWords(), style = if (action) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
        fontWeight = if (action) null else FontWeight.Bold, color = priceColor, textAlign = align)
    note?.let {
        // "N개 부족" 같은 긴 글은 360dp에서 낱말 단위로 두 줄까지 간다.
        Text(it.keepWords(), style = MaterialTheme.typography.bodySmall, textAlign = align,
            color = when { onNote != null -> uiColors.primary; noteWarning -> uiColors.warningText; else -> uiColors.textSecondary },
            fontWeight = if (onNote != null) FontWeight.SemiBold else null,
            modifier = onNote?.let { Modifier.clickable(role = Role.Button, onClick = it).padding(vertical = 2.dp) } ?: Modifier)
    }
}

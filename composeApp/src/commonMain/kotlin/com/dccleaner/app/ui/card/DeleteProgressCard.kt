package com.dccleaner.app.ui.card

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.dccleaner.app.model.USER_STOPPED_REASON
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.*
import com.dccleaner.app.util.formatDuration
import com.dccleaner.app.ui.proxy.rememberUltraBrush
import androidx.compose.foundation.background
import com.dccleaner.app.ui.theme.BusyBar
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.theme.tabularNums

/** 이보다 느리게 잰 속도(1분에 1개 미만)로는 남은 시간을 보이지 않는다("계산 중"). */
internal const val MIN_TRUSTED_SPEED_PER_HOUR = 60

@Composable
fun DeleteProgressCard(
    uiColors: UiColors,
    deleteType: String,
    isCompleted: Boolean,
    isDeleting: Boolean,
    totalPosts: Int,
    deletedPosts: Int,
    currentProgress: Float,
    estimatedTimeLeft: Long,
    currentDeletionSpeedPerHour: Int,
    nextCaptchaEstimatedTimeLeft: Long,
    isTwoCaptchaConfigured: Boolean,
    deleteLog: List<String>,
    onClose: () -> Unit,
    onComplete: () -> Unit,
    onStop: () -> Unit,
    currentGallery: String = "",
    proxyMode: Boolean = false,
    proxyTitle: String? = null,
    cumulativeSpeedPerHour: Int = 0,
    resultSummary: List<String> = emptyList(),
    /** 함께 지울 때 단계 안내. 없으면 "게시글 정리"/"댓글 정리". */
    subtitle: String? = null,
    /** 상태 줄을 이 색·문구로 바꾼다(초고속: 연결이 불안정해요·중단하는 중이에요). 다른 경우와 같은 자리·모양. */
    statusOverride: Pair<Color, String>? = null,
    stopLabel: String = "삭제 중단",
    stopEnabled: Boolean = true,
    /** false면 중단 버튼을 숨긴다(읽기 전용 보기). */
    showStop: Boolean = true,
    /** 끝난 화면의 버튼 문구. 실패·취소는 '완료'가 어색하므로 바꿔 쓴다. */
    completeLabel: String = "완료",
    /** 작업 전체 남은 시간. 알 수 없으면 null. */
    overallTimeLeft: Long? = null,
    /** true면 진행률·남은 시간이 작업 전체 기준이고 [currentGallery]는 갤러리 이름이 아닌 세부 상태 한 줄이다(초고속 글·댓글 동시 삭제). */
    combinedProgress: Boolean = false,
    /** 지움·조건으로 남김·못 지움 개수. 일반 삭제는 지금 단계, 초고속 삭제는 작업 누적(지운 개수가 곧 차감 개수). */
    itemCounts: DeleteItemCounts? = null,
    /** 끝난 일반 삭제의 결과. 있으면 끝난 화면에서 [itemCounts] 대신 쓰고 못 지운 이유를 보여 준다. */
    runResult: DeleteRunResult? = null,
    /** 못 지운 것만 다시 지우는 작업을 시작한다. */
    onRetryFailed: (() -> Unit)? = null,
    /** 일반 삭제가 끝나기 전에 멈춘 까닭([USER_STOPPED_REASON]이면 사용자가 중단). 모르면 null. */
    stopReason: String? = null,
    /**
     * 진행률이 개수 기준일 때 그 바탕 (처리한 개수, 전체 개수). 있으면 갤러리 수 대신 "약 X / Y개"를 % 옆에 보인다.
     * %가 이 개수로 계산된 것일 때만 넘긴다(아니면 둘이 어긋난다). 초고속 합친 진행은 그렇지 않으면 진행 줄로 따로 보인다.
     */
    itemProgressCounts: Pair<Int, Int>? = null,
    /** 지우는 중 진행 카드 아래에 둘 "어떻게 지울까요" 3줄(일반·2Captcha·초고속 진행 모두). */
    methodPicker: (@Composable () -> Unit)? = null,
    /** 끝난 화면에서 결과 아래에 둘 내용(초고속 첫 완료 뒤 후기 묻기). */
    finishedExtra: (@Composable () -> Unit)? = null,
    /** 끝난(멈춘) 화면의 큰 버튼 위에 둘 버튼들. */
    secondaryActions: (@Composable ColumnScope.() -> Unit)? = null,
    /** 끝난(멈춘) 화면의 큰 버튼 아래에 둘 버튼들(초고속 잔고 소진: "일반 삭제로 이어서"·닫기). */
    trailingActions: (@Composable ColumnScope.() -> Unit)? = null,
    /** 있으면 일반 삭제가 캡챠를 기다리는 중이다. 닫아 둔 캡챠 화면을 다시 여는 버튼을 둔다. */
    onOpenCaptcha: (() -> Unit)? = null
) {
    val resultCounts = if (isCompleted) runResult?.counts ?: itemCounts else itemCounts
    // 못 지운 것 다시 시도·삭제 제한 말머리 저장분은 조건을 다시 보지 않아 "조건으로 남김"이 늘 0이고, 갤러리도 하나뿐이다.
    val numbersOnly = !proxyMode && isNumbersOnlyJob(currentGallery)
    val retryCount = runResult?.failures?.let { it.postNumbers.size + it.commentNumbers.size } ?: 0
    var showLogs by remember { mutableStateOf(false) }
    // 번호만 지우는 작업은 갤러리 자리에 작업 이름("못 지운 댓글 다시 시도")이 들어가고 위 합계와 같아 갤러리별 결과를 두지 않는다.
    val completedGalleries = remember(deleteLog, numbersOnly) { if (numbersOnly) emptyList() else deleteLog.filter { it.isDeleteGalleryCompletionLog() } }
    val solvingCaptcha = deleteLog.lastOrNull()?.contains("2Captcha 캡챠 해결 중") == true
    // 일반 삭제가 끝나지 않고 멈췄다. 사용자가 중단한 것만 "중단했어요"라고 하고, 오류·저장 실패 등은 까닭을 함께 보인다.
    val stopped = !proxyMode && !isDeleting && !isCompleted
    val userStopped = stopReason == USER_STOPPED_REASON
    val stopNote = stopReason?.takeIf { stopped && !userStopped && it.isNotBlank() }
    val running = !isCompleted && !stopped
    val waitingCaptcha = onOpenCaptcha != null && isDeleting && !proxyMode
    val close = if (isCompleted) onComplete else onClose
    // 오른쪽 위 X는 늘 닫기만 한다(초고속 끝 화면의 아래 버튼은 충전 같은 다른 일을 할 수 있다). 끝난 일반 삭제는 결과를 정리해야 해 완료와 같다.
    val closeX = if (isCompleted && !proxyMode) onComplete else onClose
    // 일반 삭제는 로그 맨 아래 줄이 없어서, 그 줄에서만 보이던 2Captcha 재시도·방명록 기록을 상태 줄에 올린다.
    val liveNote = if (!proxyMode && isDeleting && !waitingCaptcha) deleteLog.deleteLiveNote() else null
    // 상태 줄 하나: 모든 경우 같은 자리·모양(점 + 글자)이고 색과 문구만 바뀐다. 할 말이 없으면 줄을 두지 않는다.
    val status: Pair<Color, AnnotatedString>? = when {
        statusOverride != null -> statusOverride.first to AnnotatedString(statusOverride.second)
        waitingCaptcha -> uiColors.warning to AnnotatedString("캡챠를 풀면 이어서 지워요")
        isDeleting && proxyMode -> uiColors.success to AnnotatedString("초고속으로 지우는 중")
        liveNote != null -> (if (liveNote.warning) uiColors.warning else uiColors.success) to AnnotatedString(liveNote.text)
        isDeleting && isTwoCaptchaConfigured -> uiColors.success to AnnotatedString("2Captcha가 캡챠를 풀어요")
        isDeleting -> {
            val nextCaptcha = when {
                nextCaptchaEstimatedTimeLeft > 0 -> "약 ${formatDuration(nextCaptchaEstimatedTimeLeft)} 후"
                nextCaptchaEstimatedTimeLeft < 0 -> "곧 발생 가능"
                else -> "계산 중"
            }
            uiColors.warning to buildAnnotatedString {
                append("다음 캡챠 ")
                withStyle(SpanStyle(color = uiColors.warningText)) { append(nextCaptcha.replace(' ', ' ')) }
            }
        }
        stopped -> {
            // 함께 지우기의 두 번째 단계에서 멈췄으면 앞 단계에서 지운 것까지 더한 수를 알린다(아래 칸은 지금 단계 수).
            val earlier = resultCounts?.earlierPhasesDeleted ?: 0
            val lines = listOfNotNull(stopNote,
                if (earlier > 0) "앞 단계까지 모두 ${formatCompactNumber((resultCounts?.deleted ?: 0) + earlier)}개 지웠어요" else null)
            (if (stopNote != null) uiColors.warning else uiColors.textSecondary) to
                AnnotatedString(lines.ifEmpty { listOf(if (userStopped) "클리너 탭에서 다시 시작하면 멈춘 곳부터 지워요" else "다시 시작하면 멈춘 곳부터 지워요") }.joinToString("\n") { it.keepWords() })
        }
        proxyMode -> {
            // 초고속이 끝나거나 멈추면 서버가 알린 결과(돌려준 개수·오류 등)를 이 줄에 둔다.
            val failed = resultCounts?.failed ?: 0
            if (failed <= 0 && resultSummary.isEmpty()) null
            else (if (failed > 0) uiColors.danger else uiColors.textSecondary) to buildAnnotatedString {
                if (failed > 0) withStyle(SpanStyle(color = uiColors.danger)) { append("못 지움 ${formatCompactNumber(failed)}개") }
                // 상태 줄 문구는 마침표 없이 끝낸다(다른 상태 줄과 같게).
                resultSummary.forEachIndexed { i, line -> if (i > 0 || failed > 0) append("\n"); append(line.removeSuffix(".").keepWords()) }
            }
        }
        resultCounts == null -> null
        // 목록을 읽지 못해 건너뛴 갤러리가 있으면 "모두 처리했어요" 대신 주황 글로 알리고, 못 지움이 있으면 그 아래 줄에 붙인다.
        resultCounts.failed <= 0 && (runResult?.unreadGalleries ?: 0) > 0 ->
            uiColors.warning to buildAnnotatedString { withStyle(SpanStyle(color = uiColors.warningText)) { append(unreadGalleriesLine(runResult!!.unreadGalleries)) } }
        resultCounts.failed > 0 -> uiColors.danger to buildAnnotatedString {
            append("못 지움 ${formatCompactNumber(resultCounts.failed)}개".keepWords())
            // 이유는 다음 줄에 숫자만 둔다("네트워크 12 · 디시 거절 7"). 한 줄에 이으면 줄 끝 "·"·외톨이 "7개"가 생겼다.
            runResult?.failures?.takeIf { it.total > 0 }?.let { f ->
                append("\n")
                append(listOf("네트워크" to f.network, "디시 거절" to f.refused, "캡챠" to f.captcha)
                    .filter { it.second > 0 }.joinToString(" ·\u00A0") { "${it.first} ${formatCompactNumber(it.second)}".keepWords() })
            }
            runResult?.unreadGalleries?.takeIf { it > 0 }?.let {
                append("\n")
                withStyle(SpanStyle(color = uiColors.warningText)) { append(unreadGalleriesLine(it)) }
            }
        }
        else -> uiColors.success to AnnotatedString("모두 처리했어요")
    }
    Surface(modifier = Modifier.fillMaxSize(), color = uiColors.background) {
        val listState = rememberLazyListState()
        Column(Modifier.fillMaxSize()) {
            // 끝난 화면은 내용이 짧아 버튼을 맨 아래에 붙이면 가운데가 비었다. 버튼을 결과 바로 아래에 둔다(길면 그대로 스크롤).
            LazyColumn(Modifier.weight(1f, fill = isDeleting), state = listState, verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)) {
                item {
                    // 닫기는 방명록 진행 창처럼 제목 오른쪽 X로 둔다. 닫아도 삭제는 계속된다.
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            proxyTitle ?: if (isCompleted) "삭제 완료" else if (waitingCaptcha) "캡챠 해결 필요" else if (solvingCaptcha) "캡챠 해결 중" else if (isDeleting) "삭제 중"
                            else if (stopped) (if (userStopped) "삭제를 중단했어요" else "삭제가 멈췄어요") else "삭제 작업",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.headlineMedium
                        )
                        IconButton(onClick = closeX) { Icon(Icons.Default.Close, contentDescription = "닫기") }
                    }
                    // 제목 아래는 늘 무엇을 지우는지만 말한다. 결과·상태는 카드 맨 위 상태 줄이 말한다.
                    Text(subtitle ?: if (deleteType == "posting") "게시글 정리" else "댓글 정리", color = uiColors.textSecondary)
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = uiColors.card), shape = RoundedCornerShape(16.dp)) {
                        status?.let { (dot, text) ->
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                // 점은 첫 줄 가운데에 맞춘다(문구가 두 줄이 될 수 있다).
                                // 끝난 화면의 안내가 한 줄뿐이면 점이 목록 머리표처럼 보여 뺀다(여러 줄이면 둔다).
                                val showDot = isDeleting || text.contains('\n')
                                if (showDot) {
                                    Box(Modifier.padding(top = 7.dp).size(8.dp).background(dot, CircleShape))
                                    Spacer(Modifier.width(10.dp))
                                }
                                // 일반 삭제 중에는 한 줄로 둔다(문구가 바뀌어도 카드 높이가 그대로).
                                Text(text, Modifier.weight(1f), maxLines = if (isDeleting && !proxyMode) 1 else Int.MAX_VALUE,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium.tabularNums, fontWeight = FontWeight.Medium,
                                    color = if (dot == uiColors.danger && !proxyMode) uiColors.danger else if (stopNote != null || liveNote?.warning == true) uiColors.warningText
                                        // 점을 뺀 "모두 처리했어요"는 초록 점 대신 글자를 초록으로.
                                        else if (!showDot && dot == uiColors.success) uiColors.success else Color.Unspecified)
                            }
                            HorizontalDivider(color = uiColors.outline)
                        }
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            // 끝난 작업(직접·초고속)은 제목이 완료를 말하므로 100%·막대 대신 결과 개수만 보여 준다.
                            // 멈춘 뒤에는 진행률·갤러리 수가 멈춘 값이라 숨기고 개수만 남긴다.
                            val showProgress = !(isCompleted && resultCounts != null) && !stopped
                            if (showProgress) {
                                // 남은 시간은 % 줄 오른쪽에 둔다. 초고속은 평균 대신 지금 속도 기준으로 다시 계산한다.
                                // 캡챠를 기다리는 동안은 멈춰 있어 남은 시간·속도가 맞지 않으므로 숨긴다(같은 줄 안이라 높이는 그대로).
                                val timeLeft = if (running && !waitingCaptcha) {
                                    val recentTimeLeft = if (proxyMode && estimatedTimeLeft > 0 && cumulativeSpeedPerHour > 0 &&
                                        currentDeletionSpeedPerHour > 0 && currentDeletionSpeedPerHour != cumulativeSpeedPerHour) {
                                        (estimatedTimeLeft * cumulativeSpeedPerHour + currentDeletionSpeedPerHour - 1) / currentDeletionSpeedPerHour
                                    } else estimatedTimeLeft
                                    // 일반 삭제는 전체 남은 시간을 알면 그것을, 모르면 현재 갤러리 남은 시간을 보여 준다.
                                    // 초고속은 동시 삭제일 때만 작업 전체 시간이고, 차례로 지우면 서버가 지금 갤러리의 남은 시간을 보낸다
                                    // (갤러리 하나·단계 하나면 그것이 곧 전체).
                                    val wholeJob = if (proxyMode) combinedProgress || (totalPosts <= 1 && subtitle == null)
                                        else overallTimeLeft != null || combinedProgress || numbersOnly
                                    val label = if (wholeJob) "남은 시간" else "갤러리 남은 시간"
                                    val value = when {
                                        // 속도를 아직 제대로 못 쟀다(캡챠를 오래 기다려 평균이 거의 0 등). 몇 년 같은 값을 보이지 않는다.
                                        currentDeletionSpeedPerHour in 1 until MIN_TRUSTED_SPEED_PER_HOUR -> "계산 중"
                                        !proxyMode && overallTimeLeft != null -> "약 ${formatDuration(overallTimeLeft)}"
                                        estimatedTimeLeft < 0 -> "확인 불가"
                                        recentTimeLeft > 0 -> "약 ${formatDuration(recentTimeLeft)}"
                                        else -> "계산 중"
                                    }
                                    label to value
                                } else null
                                // 남은 시간은 값 길이가 바뀌어도 한 줄로 둔다. 좁으면 이름("갤러리 남은 시간")만 말줄임하고 값은 다 보인다.
                                // 초고속을 큰 글씨로 보면 말줄임에 뜻이 다 가려 두 줄까지 허용한다(보통 글씨는 흔들림 없게 한 줄, 12-01 결정).
                                val lines = if (proxyMode && LocalDensity.current.fontScale >= 1.2f) 2 else 1
                                Row(verticalAlignment = Alignment.Bottom) {
                                    Text("${(currentProgress.coerceIn(0f, 1f) * 100).toInt()}%", Modifier.alignByBaseline(),
                                        style = MaterialTheme.typography.headlineMedium.tabularNums)
                                    timeLeft?.let { (label, value) ->
                                        if (lines > 1) Column(Modifier.weight(1f).alignByBaseline().padding(start = 8.dp), horizontalAlignment = Alignment.End) {
                                            // 큰 글씨: 이름 아래 값. 한 줄에 두면 이름이 값 양옆으로 갈라져 읽힌다.
                                            Text(label.keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary,
                                                textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Text(value, style = MaterialTheme.typography.bodyMedium.tabularNums,
                                                fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                                        } else {
                                            Text(label, Modifier.weight(1f).alignByBaseline().padding(start = 8.dp, end = 4.dp),
                                                style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary, textAlign = TextAlign.End,
                                                maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                            Text(value, Modifier.alignByBaseline(), style = MaterialTheme.typography.bodyMedium.tabularNums,
                                                fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                                if (totalPosts > 0) {
                                    if (solvingCaptcha) BusyBar(modifier = Modifier.fillMaxWidth())
                                    else LinearProgressIndicator(progress = { currentProgress }, modifier = Modifier.fillMaxWidth())
                                }
                                // 막대 아래 작은 줄: 왼쪽은 %가 무엇의 진행인지, 오른쪽은 지금 속도.
                                // 합친 진행은 글·댓글 갤러리를 따로 세어 고른 갤러리 수와 어긋나므로 개수를 받았을 때만 개수를 붙인다.
                                val countText = progressCountText(itemProgressCounts, deletedPosts, totalPosts).takeIf {
                                    totalPosts > 0 && !solvingCaptcha && !numbersOnly && (!combinedProgress || itemProgressCounts != null)
                                }
                                // 함께 지우는 단계면 "이번 단계", 합친 진행이나 개수가 없으면 "전체".
                                val scope = if (subtitle != null && !isCompleted && !combinedProgress) "이번 단계"
                                    else if (combinedProgress || countText == null) "전체" else null
                                val speed = if (!running || waitingCaptcha) null
                                    else if (currentDeletionSpeedPerHour <= 0) "속도 계산 중"
                                    else "시간당 ${formatCompactNumber(currentDeletionSpeedPerHour)}개"
                                // 끝난 초고속은 "전체"만 남아 뜻이 없으므로 줄을 두지 않는다.
                                // 속도 글자 길이가 바뀌어도 줄 수가 바뀌지 않게 한 줄로 두고, 좁으면 왼쪽 글만 말줄임한다.
                                if (running || countText != null) Row {
                                    Text(listOfNotNull(scope, countText).joinToString(" · ").let { if (lines > 1) it.keepWords() else it }, Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodySmall.tabularNums, color = uiColors.textSecondary,
                                        maxLines = lines, softWrap = lines > 1, overflow = TextOverflow.Ellipsis)
                                    speed?.let {
                                        Text(it, Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall.tabularNums,
                                            color = uiColors.textSecondary, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                            resultCounts?.let { c ->
                                ProgressStatRow(Modifier, *listOfNotNull(
                                    ProgressStatCell("지움", c.deleted),
                                    // 다시 시도에서 원글이 남의 글로 확인된 댓글은 남김이 된다: 그때는 번호만 지우는 작업이어도 보인다(갤러리별 줄을 숨겨 여기에만 남는다).
                                    ProgressStatCell("남김", c.kept, uiColors.textSecondary).takeIf { !numbersOnly || c.kept > 0 },
                                    ProgressStatCell("못 지움", c.failed, if (c.failed > 0) uiColors.danger else uiColors.textSecondary)
                                ).toTypedArray())
                            }
                            // 일반 삭제의 현재 갤러리 진행은 갤러리 이름 오른쪽에 둔다: 최근 N일만이라 지울 쪽을 찾는 중이면 "최근 글 찾는 중 3쪽",
                            // 지우는 중이면 "412/980개". 둘은 같은 진행 줄이 바뀌는 것이라 함께 있지 않다. 전체 수를 모르면 숫자를 두지 않는다.
                            val galleryTick = if (!proxyMode && isDeleting && !combinedProgress && currentGallery.isNotBlank())
                                deleteLog.currentRecentPageSearch()?.let { (label, page) -> "최근 $label 찾는 중 ${formatCompactNumber(page)}쪽" }
                                    ?: deleteLog.currentGalleryProgress()?.let { (done, total) -> total?.let { "${formatCompactNumber(done)}/${formatCompactNumber(it)}개" } }
                            else null
                            // 지우는 동안 갤러리 줄은 늘 한 줄 자리를 잡아 둔다(위 상태 줄도 한 줄). 글 길이·진행 종류가 바뀌어도
                            // 카드 높이가 그대로라 아래 "어떻게 지울까요"가 흔들리지 않는다. 긴 갤러리 이름은 말줄임하고 개수는 늘 보인다.
                            // 초고속은 서버가 보낸 지금 상태를 갤러리 이름 바로 아래에 붙인다. 일반 삭제는 이 줄을 두지 않는다(사용자 2026-12-07:
                            // 필요한 것은 위 상태 줄·갤러리 줄에 올렸고, 전체 로그는 "로그 ›"). 갤러리 이름 줄이 있으면 "🚀 갤러리 삭제 시작"도 같은 말이라 숨긴다.
                            val galleryShown = currentGallery.isNotBlank() && !isCompleted
                            val proxyStatus = if (running && proxyMode) deleteLog.lastOrNull()?.takeIf { !(galleryShown && it.isDeleteGalleryStartLog()) } else null
                            // 글·댓글을 함께 지우는 초고속은 상태 줄을 따로 잡아 두지 않는다(사용자 2026-12-10: 거의 늘 빈 줄이었음).
                            // "캡챠 해결 중" 같은 상태가 오면 그동안 세부 상태("게시글 완료 · …") 자리에 대신 띄워 카드 높이가 그대로다.
                            // 진행 줄·"삭제 진행 중"은 위 %·개수와 같은 말이고, 이름 없는 갤러리 개수는 전체 진행과 헷갈려 띄우지 않는다.
                            val mergedStatus = proxyStatus?.takeIf { combinedProgress && !it.isDeleteProgressLog() && it.substringAfter("] ", it) != "삭제 진행 중" }
                            if (galleryShown) {
                                // 세부 상태 글자는 숨겨도 자리를 차지해 두어, 상태가 오가도 높이가 같다.
                                if (combinedProgress) Box(contentAlignment = Alignment.CenterStart) {
                                    Text(currentGallery, if (mergedStatus == null) Modifier else Modifier.alpha(0f).clearAndSetSemantics {},
                                        style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary,
                                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                    mergedStatus?.let { DeleteLogLine(it, showProgress = isDeleting, singleLine = true) }
                                }
                                else Row {
                                    Text(buildAnnotatedString {
                                        if (!proxyMode && isDeleting && !numbersOnly) withStyle(SpanStyle(color = uiColors.textSecondary)) { append("지금 ") }
                                        append(currentGallery)
                                    }, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                    galleryTick?.let {
                                        Text(" · $it", style = MaterialTheme.typography.bodyMedium.tabularNums, color = uiColors.textSecondary,
                                            maxLines = 1, softWrap = false)
                                    }
                                }
                            } else if (running && !combinedProgress) Text("", style = MaterialTheme.typography.bodyMedium)
                            if (running && proxyMode && !combinedProgress) proxyStatus
                                .let { if (it != null) DeleteLogLine(it, showProgress = isDeleting, singleLine = true)
                                    else Text("", style = MaterialTheme.typography.bodySmall) }
                            if (isCompleted && !proxyMode) {
                                // 위 개수는 합계라, 갤러리별 줄이 합계의 일부로 읽히지 않게 선과 이름으로 나눈다.
                                if (completedGalleries.isNotEmpty()) {
                                    HorizontalDivider(color = uiColors.outline)
                                    Text("갤러리별 결과", style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                                }
                                completedGalleries.forEach { GalleryResultRow(it, uiColors) }
                                // 결과 개수가 없으면 마지막 로그 줄로 결과를 알린다.
                                deleteLog.lastOrNull()?.takeIf { resultCounts == null }?.let { DeleteLogLine(it, showProgress = false) }
                            }
                        }
                        // 맨 아래 줄: 창을 닫아도 계속된다는 안내와 상세 로그. 일반 삭제는 이 기기에서 돌아 앱을 끄면 멈춘다(안드로이드도 최근 앱에서 밀어 끄면 중단). 서버는 상세 로그를 보내지 않으므로 초고속에는 로그가 없다.
                        // 캡챠를 기다리는 동안은 멈춰 있어 "계속돼요"가 틀린 말이라 두지 않는다(위 상태 줄이 캡챠를 풀면 이어진다고 알린다).
                        val reassurance = if (!isDeleting || waitingCaptcha) null else if (proxyMode) (if (com.dccleaner.app.ui.screen.LocalScreenFeatures.current.inBrowser) "이 페이지를 닫아도 서버가 계속 지워요" else "앱을 꺼도 서버가 계속 지워요")
                            else com.dccleaner.app.ui.screen.LocalScreenFeatures.current.keepOpenNote ?: "이 창을 닫아도\u00A0계속돼요 · 앱은\u00A0켜\u00A0두세요"
                        if (reassurance == null && !proxyMode) {
                            // 안내가 없으면(끝남·중단·캡챠 대기) 줄 전체를 "상세 로그 ⌄" 목록 줄로 둔다(사용자 2026-12-09: 오른쪽 "로그 ›"만 남아
                            // 왼쪽이 비어 어색했음, 시안 채점 1등). 아래로 펼쳐지므로 ›가 아닌 ⌄/⌃.
                            HorizontalDivider(color = uiColors.outline)
                            val label = if (showLogs) "상세 로그 접기" else "상세 로그 보기"
                            Row(Modifier.fillMaxWidth().clickable(onClickLabel = label, role = Role.Button) { showLogs = !showLogs }
                                .semantics { contentDescription = label }
                                .heightIn(min = 48.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("상세 로그", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Icon(if (showLogs) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null,
                                    Modifier.size(20.dp), tint = uiColors.textSecondary)
                            }
                        } else if (reassurance != null) {
                            HorizontalDivider(color = uiColors.outline)
                            // 초고속은 로그 버튼이 없어 위아래를 넓혀 일반 진행 화면의 아래 칸과 높이를 맞춘다.
                            val warning = com.dccleaner.app.ui.screen.LocalScreenFeatures.current.keepOpenWarning?.takeIf { !proxyMode }
                            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = if (proxyMode) 14.dp else 8.dp,
                                bottom = if (proxyMode) 14.dp else if (warning != null) 0.dp else 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(reassurance.keepWords(), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                                if (!proxyMode) LogToggle(showLogs) { showLogs = !showLogs }
                            }
                            // 경고는 "로그 ›"와 한 줄을 다투지 않게 아래 줄 전체 폭으로(아이폰: 사파리를 떠나면 멈춘다).
                            warning?.let { Text(it.keepWords(), Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
                                style = MaterialTheme.typography.bodySmall, color = uiColors.warningText) }
                        }
                    }
                }
                if (showLogs) {
                    items(deleteLog.size) { index ->
                        DeleteLogLine(deleteLog[deleteLog.lastIndex - index], showProgress = isDeleting)
                    }
                }
                // 진행 카드(펼친 상세 로그 포함) 아래에 둔다. 로그는 카드 맨 아래 "로그 ›"에 붙어 있어야 해서 그 사이에 두지 않는다.
                if (methodPicker != null && isDeleting) item { methodPicker() }
                if (finishedExtra != null && !isDeleting) item { finishedExtra() }
            }
            // 본문이 버튼 아래로 더 이어질 때만 경계선(클리너 탭 고정 버튼·캡챠 화면의 아래 칸과 같은 모양). 그리기만 해 높이는 그대로다.
            Column(Modifier.fillMaxWidth().drawBehind {
                if (listState.canScrollForward) drawLine(uiColors.outline, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx())
            }.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isDeleting) {
                    if (waitingCaptcha) Button(onClick = onOpenCaptcha!!, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(12.dp)) {
                        Text("캡챠 풀기")
                    }
                    if (showStop) OutlinedButton(onClick = onStop, enabled = stopEnabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(12.dp)) {
                        Text(stopLabel, color = if (stopEnabled) uiColors.danger else uiColors.textSecondary)
                    }
                } else {
                    secondaryActions?.invoke(this)
                    if (isCompleted && retryCount > 0 && onRetryFailed != null) {
                        OutlinedButton(onClick = onRetryFailed, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(12.dp)) {
                            // 테두리 버튼 기본 글자색은 회색이라 꺼진 버튼처럼 보인다(방명록 "실패한 N명 다시 보내기"와 같은 색).
                            Text("못 지운 ${formatCompactNumber(retryCount)}개 다시 시도", color = uiColors.primary)
                        }
                    }
                    Button(shape = RoundedCornerShape(12.dp), onClick = close, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text(if (isCompleted) completeLabel else "닫기")
                    }
                    trailingActions?.invoke(this)
                }
            }
        }
    }
}

/** "[시각] ✅ 갤 게시글 삭제 완료 (삭제 5개 · 남김 1개)"를 갤러리 이름과 "지움 5개 · 남김 1개" 두 줄로 보여 준다. 모양이 다르면 로그 그대로. */
@Composable
private fun GalleryResultRow(log: String, uiColors: UiColors) {
    val message = log.deleteLogDisplayText().substringAfter("] ")
    val name = message.substringBefore(" 삭제 완료 (", "")
    if (name.isEmpty()) return DeleteLogLine(log, showProgress = false)
    // 진행 창의 숫자 칸과 같은 이름(지움·남김·못 지움)으로 보여 준다.
    val result = message.substringAfter(" 삭제 완료 (").removeSuffix(")").replace(Regex("(^| · )삭제 "), "\$1지움 ")
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(name, style = MaterialTheme.typography.bodyMedium)
        // 어느 갤러리에서 못 지웠는지 보이게 "못 지움 N개"만 빨갛게 칠한다.
        Text(buildAnnotatedString {
            result.split(" · ").forEachIndexed { i, part ->
                if (i > 0) append(" · ")
                if (part.startsWith("못 지움") || part == com.dccleaner.app.runtime.UNREADABLE_GALLERY_RESULT) withStyle(SpanStyle(color = uiColors.danger)) { append(part) } else append(part)
            }
        }, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
    }
}

internal class ProgressStatCell(val label: String, value: Int, val color: Color = Color.Unspecified) {
    val text = "${formatCompactNumber(value)}개"
}

/**
 * 나란한 개수 칸들. 360dp에서 큰 수("1,234,567개")가 넘치지 않게 가장 넓은 값에 맞춰 글자 크기를 한 번 정하고
 * 모든 칸에 같이 쓴다(칸마다 따로 줄이면 크기가 제각각이 된다).
 */
@Composable
internal fun ProgressStatRow(modifier: Modifier, vararg cells: ProgressStatCell) {
    val gap = 8.dp
    // 숫자 폭을 고르게 해 값이 늘 때 글자 크기·위치가 자릿수가 바뀔 때만 바뀐다.
    val base = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold).tabularNums
    // 360dp에서 "1,234,567개"도 들어가게 충분히 작게까지 줄인다(세 칸은 같은 크기).
    val minSize = 9.sp
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // 칸을 꽉 채우면 옆 칸 글자에 붙어 보여 글자 폭은 칸보다 8dp 좁게 맞춘다.
        val cellPx = with(density) { ((maxWidth - gap * (cells.size - 1)) / cells.size - 8.dp).toPx() }
        val texts = cells.map { it.text }
        val fontSize = remember(texts, cellPx, base, minSize) {
            var size = base.fontSize
            while (size > minSize && texts.any { text ->
                    measurer.measure(text, base.copy(fontSize = size), maxLines = 1, softWrap = false).size.width > cellPx
                }) size = (size.value - 1f).sp
            size
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            cells.forEach { cell ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(cell.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(cell.text, style = base.copy(fontSize = fontSize), color = cell.color, maxLines = 1,
                        softWrap = false, overflow = TextOverflow.Clip)
                }
            }
        }
    }
}

/**
 * 카드 마지막 줄 끝의 작은 상세 로그 버튼. 누르는 영역은 최소 터치 크기(48dp)를 지키되, 줄은 32dp로만 잡아
 * 줄 높이를 늘리지 않는다(버튼은 위아래로 8dp씩 줄 밖, 카드 여백 안에 놓인다). 글자 끝을 카드 내용 끝에 맞춘다.
 */
@Composable
private fun LogToggle(open: Boolean, onClick: () -> Unit) {
    val label = if (open) "상세 로그 접기" else "상세 로그 보기"
    TextButton(
        onClick = onClick,
        modifier = Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minHeight = 0))
                val rowHeight = 32.dp.roundToPx()
                layout(placeable.width, rowHeight) { placeable.place(0, (rowHeight - placeable.height) / 2) }
            }
            .offset(x = 8.dp)
            .semantics { contentDescription = label },
        contentPadding = PaddingValues(horizontal = 8.dp)
    ) {
        Text(if (open) "로그 접기" else "로그 ›", style = MaterialTheme.typography.labelLarge)
    }
}

/**
 * 진행률 아래 한 줄. 진행률이 개수 기준이면([itemCounts] = 처리한 개수, 전체) "약 X / Y개"(로그인 때 개수라 어림),
 * 아니면 엔진 진행률과 같은 기준인 "N / M 갤러리 완료".
 */
fun progressCountText(itemCounts: Pair<Int, Int>?, galleriesDone: Int, galleriesTotal: Int): String =
    itemCounts?.takeIf { it.second > 0 }?.let { (done, total) ->
        "약 ${formatCompactNumber(done.coerceIn(0, total))} / ${formatCompactNumber(total)}개"
    } ?: "$galleriesDone / $galleriesTotal 갤러리 완료"

private fun formatCompactNumber(value: Int): String =
    value.toString().reversed().chunked(3).joinToString(",").reversed()

/** 끝 화면 맨 위 줄의 건너뛴 갤러리 안내(알림·로그는 [com.dccleaner.app.model.unreadGalleriesNote]). */
private fun unreadGalleriesLine(count: Int): String = "갤러리 ${count}개는 목록을 못 읽어 건너뛰었어요".keepWords()

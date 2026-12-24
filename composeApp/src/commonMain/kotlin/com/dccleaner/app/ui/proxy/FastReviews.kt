package com.dccleaner.app.ui.proxy

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.platform.FAST_REVIEW_MAX_LENGTH
import com.dccleaner.app.platform.FastReviewSummary
import com.dccleaner.app.platform.codePointLength
import com.dccleaner.app.platform.takeCodePoints
import com.dccleaner.app.ui.dialog.formatNumber
import com.dccleaner.app.ui.dialog.keepWords
import com.dccleaner.app.ui.theme.AppCard
import com.dccleaner.app.ui.theme.dccleanerOutlinedTextFieldColors
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 별 색. 앱 경고 주황보다 노란 쪽이라 별로 읽힌다. 빈 별은 테두리 색. */
private val STAR = Color(0xFFFFB400)

/** 전체 후기가 이보다 적으면 평균이 흔들려 보여 블록을 그리지 않는다. */
private const val MIN_REVIEWS_FOR_BLOCK = 5

/** 숨기지 않은 글 있는 후기가 하나라도 있고 전체가 5개 이상일 때만 보여 준다. */
internal fun shouldShowFastReviews(summary: FastReviewSummary?): Boolean =
    summary != null && summary.count >= MIN_REVIEWS_FOR_BLOCK && summary.recent.isNotEmpty()

/** 서버가 내린 개수를 대략 단위 글자로: 30,000 → "3만 개", 3,000 → "3천 개", 30 → "30개". */
internal fun fastReviewCountLabel(deletedFloor: Long): String = when {
    deletedFloor >= 10_000 -> "${formatNumber(deletedFloor / 10_000)}만 개"
    deletedFloor >= 1_000 -> "${deletedFloor / 1_000}천 개"
    else -> "${deletedFloor}개"
}

/** "2026-11-28" → "11월 28일". 모양이 다르면 빈 글자. */
internal fun fastReviewDayLabel(day: String): String {
    val parts = day.split('-')
    val month = parts.getOrNull(1)?.toIntOrNull() ?: return ""
    val date = parts.getOrNull(2)?.toIntOrNull() ?: return ""
    return "${month}월 ${date}일"
}

/** 4.56 → "4.6". 서버가 이미 한 자리로 주지만 소수 표기가 기기마다 달라지지 않게 직접 만든다. */
internal fun fastReviewAverageLabel(average: Double): String {
    val tenths = (average * 10).roundToInt()
    return "${tenths / 10}.${tenths % 10}"
}

/**
 * 첫 초고속 작업이 끝난 뒤 한 번 묻는 후기. 별을 누르는 순간 [onRate]로 저장하고("고마워요 · 별점이 저장됐어요"),
 * 그 아래 한마디 칸은 고르면 [onAddBody]로 붙인다. 둘 다 [ProxyCleanerController.rateReview]·[ProxyCleanerController.addReviewBody]를
 * 그대로 넘기면 된다(다음 단계와, 다시 누르면 될 때의 오류 문구). 저장한 별은 바꾸지 않는다.
 */
@Composable
fun FastReviewPrompt(
    uiColors: UiColors,
    onRate: suspend (rating: Int) -> Pair<FastReviewStep, String?>,
    onAddBody: suspend (body: String) -> Pair<FastReviewStep, String?>,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf(FastReviewStep.Stars) }
    var rating by remember { mutableStateOf(0) }
    var body by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun send(call: suspend () -> Pair<FastReviewStep, String?>) {
        sending = true; error = null
        scope.launch {
            try {
                val (next, message) = call()
                step = next; error = message
            } finally { sending = false }
        }
    }
    AppCard(uiColors, modifier, padding = 0.dp) {
        // 별 단계는 48dp 버튼(건너뛰기·별)이 위아래 끝이라 그 안쪽 여백만큼 덜어 다른 카드와 눈에 보이는 여백을 맞춘다.
        val edge = if (step == FastReviewStep.Stars) 8.dp else 20.dp
        Column(Modifier.padding(horizontal = 20.dp, vertical = edge), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (step) {
                FastReviewStep.Thanks ->
                    Text("고마워요", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                FastReviewStep.Stars -> {
                    // 받은 후기는 충전 시트에 초고속 후기로 보인다. 앱 전체 평이 아니라 초고속 삭제를 묻는다는 걸 제목에서 밝힌다.
                    // 건너뛰기는 제목 줄 오른쪽(사용자 2026-12-09: 별 아래 줄 오른쪽 끝에 혼자 있어 어색했음, 시안 채점 1등). 별 5개와 한 줄에 두면 360dp에서 넘친다.
                    // 글자는 버튼 안 여백만큼 밀어 카드 오른쪽 선에 맞춘다. 큰 글씨에서 제목이 줄을 바꿔도 낱말 단위로, 위 여백은 옆 여백만큼(카드 8 + 글 12).
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("초고속 삭제는 어땠나요?".keepWords(), Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface)
                        TextButton(onClick = onSkip, enabled = !sending, modifier = Modifier.offset(x = 12.dp)) {
                            Text("건너뛰기", color = uiColors.textSecondary)
                        }
                    }
                    // 할 일은 별 누르기 하나라 별을 카드 폭에 고르게 크게 편다.
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        for (star in 1..5) {
                            IconButton(
                                onClick = { rating = star; send { onRate(star) } },
                                enabled = !sending,
                                modifier = Modifier.semantics {
                                    contentDescription = "별 ${star}개"; role = Role.RadioButton; selected = rating == star
                                }
                            ) {
                                Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(40.dp),
                                    tint = if (star <= rating) STAR else emptyStar(uiColors))
                            }
                        }
                    }
                }
                FastReviewStep.Body -> {
                    val sendButton = remember { BringIntoViewRequester() }
                    LaunchedEffect(body) {
                        withFrameNanos { }
                        sendButton.bringIntoView()
                    }
                    Text("고마워요 · 별점이 저장됐어요".keepWords(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface)
                    FixedStars(rating, uiColors, 20.dp)
                    Text("한마디 더 남기기\n(닉네임 없이 다른 이용자에게 보여요)".keepWords(), Modifier.padding(top = 8.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                    // 쓴 글이 다 보이게 칸은 전체 폭, 길면 3줄까지 늘어난다. 내용은 그대로 한 줄 글(줄바꿈은 띄어쓰기로, 엔터는 키보드 닫기).
                    OutlinedTextField(
                        value = body,
                        onValueChange = { body = it.replace('\n', ' ').replace('\r', ' ').takeCodePoints() },
                        maxLines = 3,
                        shape = MaterialTheme.shapes.small,
                        colors = dccleanerOutlinedTextFieldColors(uiColors),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        enabled = !sending,
                        supportingText = if (body.codePointLength() >= FAST_REVIEW_MAX_LENGTH - 10) {
                            { Text("${body.codePointLength()}/$FAST_REVIEW_MAX_LENGTH") }
                        } else null,
                        // 남기기는 칸 안 보내기 아이콘(사용자 2026-12-09: 칸 아래 오른쪽 끝 버튼만 있어 어색했음, 시안 채점 1등). 글을 쓰면 파랗게.
                        trailingIcon = {
                            val canSend = body.isNotBlank() && !sending
                            IconButton(onClick = { send { onAddBody(body.trim()) } }, enabled = canSend) {
                                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "남기기",
                                    tint = if (canSend) MaterialTheme.colorScheme.primary else uiColors.textSecondary.copy(alpha = 0.5f))
                            }
                        },
                        // 별을 누른 뒤·글을 쓰는 동안(키보드가 칸을 줄여도) 보내기 아이콘이 든 칸까지 보이게 올린다.
                        modifier = Modifier.fillMaxWidth().bringIntoViewRequester(sendButton)
                    )
                }
            }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = uiColors.danger) }
        }
    }
}

/** 누를 수 없는 별 [rating]개 표시. */
@Composable
private fun FixedStars(rating: Int, uiColors: UiColors, size: Dp) {
    Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "별 ${rating}개" }) {
        for (star in 1..5) Icon(Icons.Rounded.Star, contentDescription = null, modifier = Modifier.size(size),
            tint = if (star <= rating) STAR else emptyStar(uiColors))
    }
}

/** 빈 별. 테두리 색(outline)은 후기 칸·다크 카드 바탕과 거의 같아 별이 안 보였다. */
private fun emptyStar(uiColors: UiColors) = uiColors.textSecondary.copy(alpha = 0.4f)

/** "★4.6 · 후기 38개"와 최근 후기 카드. [shouldShowFastReviews]가 아니면 아무것도 그리지 않는다. */
@Composable
fun FastReviewsBlock(summary: FastReviewSummary?, uiColors: UiColors, modifier: Modifier = Modifier) {
    if (summary == null || !shouldShowFastReviews(summary)) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(Icons.Rounded.Star, contentDescription = null, tint = STAR, modifier = Modifier.size(20.dp))
            Text("${fastReviewAverageLabel(summary.average)} · 후기 ${formatNumber(summary.count.toLong())}개",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { contentDescription = "별점 평균 ${fastReviewAverageLabel(summary.average)}, 후기 ${summary.count}개" })
        }
        // 후기는 칸에 넣지 않고 글을 먼저, 별·개수·날짜는 그 아래 작게 둔다. 후기끼리는 간격으로만 나눈다.
        summary.recent.forEach { review ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // 어절 중간에서 끊겨 "요"만 다음 줄로 가지 않게.
                Text(review.body.keepWords(), style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FixedStars(review.rating, uiColors, 14.dp)
                    Text(listOf(fastReviewCountLabel(review.deletedFloor), fastReviewDayLabel(review.day))
                        .filter(String::isNotEmpty).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                }
            }
        }
    }
}

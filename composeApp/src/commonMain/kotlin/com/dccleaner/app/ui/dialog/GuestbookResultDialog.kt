package com.dccleaner.app.ui.dialog

import com.dccleaner.app.model.*

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle

/** "성공 N명 · 실패 N명" — 실패가 있으면 실패 부분만 빨간색. */
@Composable
fun GuestbookResultSummary(uiColors: UiColors, successCount: Int, failCount: Int) {
    Text(
        buildAnnotatedString {
            append("성공 ${successCount}명 · ")
            if (failCount > 0) withStyle(SpanStyle(color = uiColors.danger)) { append("실패 ${failCount}명") }
            else append("실패 0명")
        },
        style = MaterialTheme.typography.bodyMedium,
        color = uiColors.textSecondary
    )
}

/** 실패 이유 줄: 많은 순으로 3줄까지, 넘치면 셋째 줄부터 "그 밖의 이유"로 묶는다. */
fun guestbookFailReasonLines(failReasons: Map<String, Int>): List<Pair<String, Int>> {
    val sorted = failReasons.entries.sortedByDescending { it.value }.map { it.key to it.value }
    if (sorted.size <= 3) return sorted
    return sorted.take(2) + ("그 밖의 이유" to sorted.drop(2).sumOf { it.second })
}

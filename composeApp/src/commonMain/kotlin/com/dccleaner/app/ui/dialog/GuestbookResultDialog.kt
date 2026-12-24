package com.dccleaner.app.ui.dialog

import com.dccleaner.app.model.*
import com.dccleaner.app.text.grouped
import com.dccleaner.app.ui.theme.tabularNums

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** 성공·실패 인원을 나란히 큰 숫자로. 실패가 있으면 실패 숫자만 빨간색. */
@Composable
fun GuestbookResultSummary(uiColors: UiColors, successCount: Int, failCount: Int) {
    // 큰 글씨에서는 만 명대 숫자도 반 칸에서 꺾이지 않게 한 단계 줄인다.
    val number = if (LocalDensity.current.fontScale > 1.15f) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(
            Triple("성공", successCount, if (successCount > 0) MaterialTheme.colorScheme.onSurface else uiColors.textSecondary),
            Triple("실패", failCount, if (failCount > 0) uiColors.danger else uiColors.textSecondary)
        ).forEach { (label, count, color: Color) ->
            // 화면 읽기에서 "성공 1,190명"으로 한 번에 읽힌다.
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = uiColors.textSecondary)
                Text("${grouped(count.toLong())}명", style = number.tabularNums, fontWeight = FontWeight.Bold, color = color)
            }
        }
    }
}

/** 실패 이유 줄: 많은 순으로 3줄까지, 넘치면 셋째 줄부터 "그 밖의 이유"로 묶는다. */
fun guestbookFailReasonLines(failReasons: Map<String, Int>): List<Pair<String, Int>> {
    val sorted = failReasons.entries.sortedByDescending { it.value }.map { it.key to it.value }
    if (sorted.size <= 3) return sorted
    return sorted.take(2) + ("그 밖의 이유" to sorted.drop(2).sumOf { it.second })
}

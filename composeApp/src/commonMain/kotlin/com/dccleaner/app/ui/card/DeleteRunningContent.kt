package com.dccleaner.app.ui.card

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.model.deleteLogDisplayText
import com.dccleaner.app.model.isNumbersOnlyJob
import com.dccleaner.app.ui.theme.BusyBar
import com.dccleaner.app.ui.dialog.formatNumber
import com.dccleaner.app.ui.theme.tabularNums

@Composable
fun DeleteRunningContent(
    uiColors: UiColors,
    loginId: String,
    currentGallery: String,
    progress: Float,
    deletedCount: Int,
    totalCount: Int,
    latestLog: String?,
    itemCounts: com.dccleaner.app.model.DeleteItemCounts,
    onStop: () -> Unit,
    /** 있으면 삭제 중단 버튼 위에 진행 창을 다시 여는 버튼을 둔다. */
    onOpenProgress: (() -> Unit)? = null,
    /** 진행률이 개수 기준일 때 (처리한 개수, 전체 개수). 있으면 갤러리 수 대신 개수를 보인다. */
    itemProgressCounts: Pair<Int, Int>? = null,
    /** 직접 풀 캡챠를 기다리는 중(진행 바와 같게 제목·버튼이 캡챠를 알린다. 버튼은 캡챠 화면을 연다). */
    waitingCaptcha: Boolean = false
) {
    val safeProgress = progress.coerceIn(0f, 1f)
    val solvingCaptcha = latestLog?.contains("2Captcha 캡챠 해결 중") == true
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = uiColors.card),

        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(20.dp)) {
            // 화면 제목("삭제 작업")과 겹치지 않게 카드 제목은 캡챠를 풀어야 할 때만 둔다.
            if (waitingCaptcha) {
                Text("캡챠 해결 필요", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
            }
            // 진행 창과 같은 세 칸. 다시 시도 같은 번호만 지우는 작업은 조건을 보지 않아 남김이 늘 0이라 뺀다.
            val numbersOnly = isNumbersOnlyJob(currentGallery)
            ProgressStatRow(Modifier, *listOfNotNull(
                ProgressStatCell("지움", itemCounts.deleted),
                ProgressStatCell("남김", itemCounts.kept, uiColors.textSecondary).takeIf { !numbersOnly },
                ProgressStatCell("못 지움", itemCounts.failed, if (itemCounts.failed > 0) uiColors.danger else uiColors.textSecondary)
            ).toTypedArray())
            if (loginId.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text("계정: $loginId", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(16.dp))
            // 갤러리 줄·진행 줄·로그 줄은 늘 한 줄씩 자리를 둔다. 글 길이·로그 종류(2Captcha가 풀 때 등)가 바뀌어도 버튼이 밀리지 않는다.
            Text(
                currentGallery.ifBlank { "갤러리 정보를 불러오는 중이에요" },
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            if (solvingCaptcha) {
                BusyBar(modifier = Modifier.fillMaxWidth(), color = uiColors.primary)
            } else {
                LinearProgressIndicator(
                    progress = { safeProgress },
                    modifier = Modifier.fillMaxWidth(),
                    color = uiColors.primary
                )
            }
            // 번호만 지우는 작업은 갤러리가 하나라 갤러리 수·퍼센트 줄 없이 아래 진행 줄("3/7 (42%)")만 둔다.
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    if (solvingCaptcha) latestLog.deleteLogDisplayText().substringAfter("] ")
                    else if (numbersOnly) ""
                    else if (totalCount > 0 || itemProgressCounts != null) progressCountText(itemProgressCounts, deletedCount, totalCount) else "수집 중",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall.tabularNums,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false, overflow = TextOverflow.Ellipsis
                )
                if (!solvingCaptcha && !numbersOnly) {
                    Text(
                        "${(safeProgress * 100).toInt()}%",
                        modifier = Modifier.padding(start = 8.dp),
                        style = MaterialTheme.typography.bodySmall.tabularNums,
                        color = uiColors.primary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                latestLog?.takeIf { it.isNotBlank() && !solvingCaptcha }?.deleteLogDisplayText().orEmpty(),
                style = MaterialTheme.typography.bodySmall.tabularNums,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(20.dp))
            onOpenProgress?.let {
                // 진행 창·캡챠 화면의 버튼과 같은 높이.
                Button(onClick = it, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(12.dp)) {
                    Text(if (waitingCaptcha) "캡챠 풀기" else "진행 보기")
                }
                Spacer(Modifier.height(8.dp))
            }
            OutlinedButton(shape = RoundedCornerShape(12.dp),
                onClick = onStop,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = uiColors.danger)
            ) {
                Text("삭제 중단")
            }
        }
    }
}

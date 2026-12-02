package com.dccleaner.app.ui.card

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.DeleteTaskProgress
import com.dccleaner.app.model.savedConditionSummary
import com.dccleaner.app.model.DeleteTaskState
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.platform.currentTimeMillis
import com.dccleaner.app.ui.dialog.DeleteTaskRecordDialog
import com.dccleaner.app.ui.theme.BusyIndicator

@Composable
fun InterruptedDeleteTasksCard(
    uiColors: UiColors,
    tasks: List<DeleteTaskProgress>,
    resumeEnabled: Boolean,
    restoringTaskId: String?,
    focusedTaskId: String?,
    /** 이어하기. 저장된 조건을 화면에 넣고 삭제 시작 창을 연다(번호만 지우는 작업은 바로 이어 간다). */
    onResume: (DeleteTaskProgress) -> Unit,
    onDelete: (DeleteTaskProgress) -> Unit,
    onDeleteAll: () -> Unit
) {
    if (tasks.isEmpty()) return

    var expanded by remember { mutableStateOf(false) }
    var showDeleteAllConfirmation by remember { mutableStateOf(false) }
    if (showDeleteAllConfirmation) {
        DeleteTaskRecordDialog(
            uiColors = uiColors,
            taskCount = tasks.size,
            onConfirm = {
                showDeleteAllConfirmation = false
                if (resumeEnabled) onDeleteAll()
            },
            onDismiss = { showDeleteAllConfirmation = false }
        )
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = uiColors.card),

        shape = RoundedCornerShape(16.dp)
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, null, tint = uiColors.warningText)
                Text(
                    "이어할 작업",
                    modifier = Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(12.dp))

            tasks.sortedWith(
                compareByDescending<DeleteTaskProgress> { it.id == focusedTaskId }
                    .thenByDescending { it.updatedAt }
            ).let { if (expanded) it else it.take(1) }.forEach { task ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (task.id == focusedTaskId) {
                            uiColors.warning.copy(alpha = 0.16f)
                        } else uiColors.surfaceVariant
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            // 함께 지우기 작업은 남은 단계까지 보여 준다(예: 댓글 → 게시글 삭제).
                            listOfNotNull(task.deleteType, task.followUp?.deleteType)
                                .joinToString(" → ") { if (it == "posting") "게시글" else "댓글" } + " 삭제 · " +
                                    "${task.completedGalleries}/${task.selectedGalleries.size} 갤러리",
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            // 이어 삭제 두 번째 단계면 앞 단계에서 지운 개수도 합친다.
                            "${relativeTime(task.updatedAt)} · 지금까지 ${task.totalDeleted + task.carriedDeletedPosts + task.carriedDeletedComments}개 지움",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (task.currentGalleryName.isNotBlank()) {
                            Text(task.currentGalleryName, style = MaterialTheme.typography.bodySmall)
                        }
                        if (task.hasPersistedQueue || task.queueSize > 0) {
                            Text(
                                "남은 항목 ${(task.queueSize - task.queueCursor).coerceAtLeast(0)}개",
                                style = MaterialTheme.typography.bodySmall,
                                color = uiColors.primary
                            )
                        }
                        Text(
                            taskStatus(task),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (task.captchaRequired) uiColors.danger else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        // 이어하기는 이 저장된 조건으로 지운다(지금 화면 조건이 아니다). 버튼 바로 위에 둬 그 관계가 보이게 한다.
                        val (firstCondition, moreConditions) = task.savedConditionSummary()
                        // 위 작업 정보(상태 줄)와 나눠 "버튼이 쓸 조건"으로 읽히게 띄운다.
                        Row(Modifier.padding(top = 6.dp)) {
                            Text(
                                firstCondition,
                                modifier = Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (moreConditions > 0) Text(
                                " 외 ${moreConditions}개",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(shape = RoundedCornerShape(12.dp),
                                onClick = { onResume(task) },
                                enabled = resumeEnabled,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (task.id == restoringTaskId) {
                                    BusyIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Text(
                                        "설정 복원 중",
                                        modifier = Modifier.padding(start = 8.dp),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                } else {
                                    Icon(Icons.Default.Refresh, null)
                                    Text(
                                        if (task.state == DeleteTaskState.CAPTCHA_REQUIRED) {
                                            "캡챠 해결/이어하기"
                                        } else {
                                            "이어하기"
                                        },
                                        modifier = Modifier.padding(start = 6.dp),
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            TextButton(
                                onClick = { onDelete(task) },
                                enabled = resumeEnabled,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("기록 지우기", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            if (tasks.size > 1) {
                TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (expanded) "접기" else "다른 작업 ${tasks.size - 1}개 보기")
                }
                TextButton(
                    onClick = { showDeleteAllConfirmation = true },
                    enabled = resumeEnabled,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("기록 모두 지우기", color = uiColors.danger)
                }
            }

        }
    }
}

private fun relativeTime(time: Long): String {
    val elapsedMillis = (currentTimeMillis() - time).coerceAtLeast(0L)
    val minutes = elapsedMillis / 60_000L
    val hours = minutes / 60L
    val days = hours / 24L
    return when {
        minutes < 1L -> "방금 전"
        minutes < 60L -> "${minutes}분 전"
        hours < 24L -> "${hours}시간 전"
        days < 30L -> "${days}일 전"
        else -> "${days / 30L}개월 전"
    }
}

private fun taskStatus(task: DeleteTaskProgress): String = when (task.state) {
    DeleteTaskState.CAPTCHA_REQUIRED -> "캡챠를 풀어야 이어서 할 수 있어요"
    DeleteTaskState.NETWORK_ERROR -> task.statusMessage.ifBlank { "네트워크 오류로 중단됐어요" }
    DeleteTaskState.SERVICE_TIMEOUT -> "Android 백그라운드 시간 제한으로 중단됐어요"
    DeleteTaskState.PAUSED_BY_USER -> "직접 중단했어요"
    DeleteTaskState.INTERRUPTED -> task.statusMessage.ifBlank { "앱이 꺼져서 중단됐어요" }
    DeleteTaskState.RUNNING -> "도는 중이거나 갑자기 꺼진 작업이에요"
}

package com.dccleaner.app.ui.dialog

import com.dccleaner.app.model.*
import com.dccleaner.app.text.grouped
import com.dccleaner.app.ui.theme.DialogButtons

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun GuestbookConfirmDialog(
    uiColors: UiColors,
    userCount: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    messagePreview: String = "",
    /** 방금 보낸 명단과 같으면 한 번 더 받게 된다고 알린다. */
    justSent: Boolean = false,
    /** 보낸 기록을 남길 수 없다(아이폰 권한 없음): 이미 보낸 사람을 빼지 못한다고 알린다. 앱은 늘 false. */
    noSentRecord: Boolean = false,
    secret: Boolean = false,
    recipients: List<String> = emptyList()
) {
    val count = grouped(userCount.toLong())
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${if (secret) "비밀글로 " else ""}${count}명에게 보낼까요?".keepWords(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (recipients.isNotEmpty()) Text(recipientsLine(recipients), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (messagePreview.isNotBlank()) Text(
                    messagePreview,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().background(uiColors.surfaceVariant, MaterialTheme.shapes.medium)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                )
                val warning = when {
                    justSent -> "방금 보낸 명단이에요. 보내면 같은 사람들이 한 번 더 받아요"
                    noSentRecord -> "이미 보낸 사람을 뺄 수 없어요. 전에 받은 사람도 또 받아요"
                    else -> null
                }
                if (warning != null) Text(warning.keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.warningText)
                Text("보낸 뒤에는 되돌릴 수 없어요".keepWords(), style = MaterialTheme.typography.bodyMedium, color = uiColors.textSecondary)
            }
        },
        confirmButton = { DialogButtons("${count}명에게 보내기", onConfirm, "취소", onDismiss) },
        containerColor = uiColors.card,
        shape = MaterialTheme.shapes.large
    )
}

/** "friend77, friend78 외 3명". 잘못 넣은 사람을 보내기 전에 알아보게 앞의 셋만 보인다. */
internal fun recipientsLine(ids: List<String>): String =
    ids.take(3).joinToString(", ") + if (ids.size > 3) " 외\u00A0${grouped((ids.size - 3).toLong())}명" else ""

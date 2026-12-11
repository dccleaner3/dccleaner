package com.dccleaner.app.ui.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors

/** 더보기 안 화면(갤창랭킹·반고닉 글 찾기·리캡)이 지금 무엇을 들고 있는지. 로그아웃·앱 닫기 전에 알릴 때 쓴다. */
enum class SubpageWork { NONE, RUNNING, RESULT }

/**
 * 로그아웃·앱 닫기로 멈추는 일과 지워지는 결과(한 줄씩). 비면 묻지 않고 바로 한다.
 * 로그아웃은 결과도 지우므로 [SubpageWork.RESULT]도 알리고, 앱 닫기는 도는 일만 알린다(호출하는 쪽이 RESULT를 넘기지 않는다).
 * 리캡도 같다: 로그아웃은 결과까지, 앱 닫기는 만드는 중일 때만 알린다(2026-12-09).
 * 댓글 자동 정리는 알리지 않는다. 차단 목록이 있으면 늘 켜져 있어 설정한 사람은 매번 물음을 받았고, 다시 로그인하거나 앱을 켜면 저절로 다시 돈다.
 */
fun workLossLines(
    deleting: Boolean = false,
    guestbookSending: Boolean,
    ranking: SubpageWork,
    userPosts: SubpageWork,
    recap: SubpageWork = SubpageWork.NONE,
    /** 방명록 탭에 써 둔 명단·메시지가 있음(보내는 중이 아닐 때). 로그아웃하면 지워진다. */
    guestbookDraft: Boolean = false
): List<String> = buildList {
    if (deleting) add("삭제가 멈춰요")
    if (guestbookSending) add("방명록 보내기가 멈춰요") else if (guestbookDraft) add("방명록에 써 둔 명단·메시지가 지워져요")
    when (ranking) {
        SubpageWork.RUNNING -> add("만들던 갤창랭킹이 멈춰요")
        SubpageWork.RESULT -> add("갤창랭킹 결과가 지워져요")
        SubpageWork.NONE -> Unit
    }
    when (userPosts) {
        SubpageWork.RUNNING -> add("반고닉 글 찾기가 멈춰요")
        SubpageWork.RESULT -> add("찾은 반고닉 글이 지워져요")
        SubpageWork.NONE -> Unit
    }
    when (recap) {
        SubpageWork.RUNNING -> add("만들던 리캡이 멈춰요")
        SubpageWork.RESULT -> add("리캡 결과가 지워져요")
        SubpageWork.NONE -> Unit
    }
}

/** [lines]를 보여 주고 [confirmLabel](로그아웃·닫기)을 할지 묻는다. [note]는 목록 아래 덧붙이는 한 줄(예: 서버에서 계속되는 일). */
@Composable
fun WorkLossDialog(
    uiColors: UiColors,
    title: String,
    lines: List<String>,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    note: String? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                // 한 줄뿐이면 목록 점 없이 문장으로 둔다.
                lines.forEach { Text(if (lines.size == 1) it else "· $it") }
                // 멈추는 일 목록의 한 줄로 읽히지 않게 띄운다.
                note?.let { Text(it, color = uiColors.textSecondary, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel, color = uiColors.danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } }
    )
}

package com.dccleaner.app.ui.dialog

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dccleaner.app.model.UiColors

/**
 * 아이폰판 업데이트 안내. 설치 파일(스크립트 글자 페이지)만 열리면 거기서 뭘 할지 몰라서 단계를 먼저 보여 준다.
 * [onOpenInstall]은 사파리가 누름 안에서만 새 탭을 열어 주므로 버튼 onClick에서 바로 부른다.
 */
@Composable
fun UpdateGuideDialog(uiColors: UiColors, onOpenInstall: () -> Unit, onOpenPictures: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("업데이트 방법") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "아래 버튼으로 설치 파일을 열어요",
                    "주소창 왼쪽 메뉴 버튼에서 Userscripts를 눌러요",
                    "노란 줄을 누르고 Install을 눌러요",
                    "이 탭으로 돌아와 새로고침해요"
                ).forEachIndexed { i, step ->
                    Row {
                        Text("${i + 1}", Modifier.width(20.dp), color = uiColors.primary, fontWeight = FontWeight.SemiBold)
                        Text(step.keepWords())
                    }
                }
                TextButton(onClick = onOpenPictures, contentPadding = PaddingValues(horizontal = 0.dp)) { Text("그림으로 보기 ›") }
            }
        },
        confirmButton = { TextButton(onClick = onOpenInstall) { Text("설치 파일 열기") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("닫기") } }
    )
}

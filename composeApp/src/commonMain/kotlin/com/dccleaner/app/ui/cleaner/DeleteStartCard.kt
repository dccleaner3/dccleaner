package com.dccleaner.app.ui.cleaner

import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import com.dccleaner.app.model.*

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.Icons
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dccleaner.app.ui.proxy.UltraButton
import com.dccleaner.app.ui.shared.PinnedBottomBar

@Composable
fun DeleteStartControls(
    uiColors: UiColors,
    onShowDeleteDialog: () -> Unit,
    runOnServer: Boolean = false,
    /** 버튼 글자. 함께 지울 때는 "댓글 → 게시글 삭제 시작"처럼 순서를 보여 준다. */
    startLabel: String = "삭제 시작",
    startEnabled: Boolean = true,
    /** 초고속 삭제 버튼 글자. 함께 지울 때는 함께 지운다고 보여 준다. */
    ultraLabel: String = "초고속 삭제 시작",
    /** 시작 대신 쓰는 초고속 버튼(글자, 누르면 할 일). 초고속이 돌면 진행 화면 열기, 잔고를 모르면 다시 확인. null이면 평소 시작 버튼. */
    startOverride: Pair<String, () -> Unit>? = null
) {
    // 시작 버튼은 작은 화면에서도 스크롤 없이 보이게 탭 바 위에 고정한다.
    PinnedBottomBar {
        if (startOverride != null) UltraButton(startOverride.first, startOverride.second, Modifier.fillMaxWidth())
        else if (runOnServer) UltraButton(if (startEnabled) ultraLabel else startLabel, onShowDeleteDialog, Modifier.fillMaxWidth(), enabled = startEnabled)
        else DeleteStartButton(primaryColor = uiColors.primary, onShowDeleteDialog = onShowDeleteDialog, label = startLabel, enabled = startEnabled)
    }
}

@Composable
private fun DeleteStartButton(
    primaryColor: androidx.compose.ui.graphics.Color,
    onShowDeleteDialog: () -> Unit,
    label: String = "삭제 시작",
    enabled: Boolean = true
) {
    Button(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp),
        onClick = onShowDeleteDialog,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(containerColor = primaryColor)
    ) {
        Icon(
            Icons.Default.Delete,
            contentDescription = null,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            label,
            // 큰 글씨에서 "삭/제 시작"으로 꺾이지 않게 한 줄에 맞춰 줄인다(초고속 버튼과 같게).
            maxLines = 1,
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = MaterialTheme.typography.titleMedium.fontSize),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
    }
}

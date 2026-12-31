package com.dccleaner.app.ui.card

import com.dccleaner.app.platform.FullScreenDialogWindow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.theme.AppCard

@Composable
fun TaskProgressDialog(
    /** 있으면 안드로이드 뒤로 가기(PC Esc)가 이것을 부른다(진행 창의 X와 같게). 없으면 막는다. */
    onBack: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Dialog(
        onDismissRequest = { onBack?.invoke() },
        properties = DialogProperties(
            dismissOnBackPress = onBack != null,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        FullScreenDialogWindow()
        content()
    }
}

/** 진행 창 틀: 제목과 닫기, 스크롤되는 카드 하나, 아래 고정 단추. */
@Composable
fun TaskProgressCard(
    uiColors: UiColors,
    title: String,
    onClose: () -> Unit,
    /** 내용이 적은 끝난 화면은 카드를 남은 자리의 가운데보다 조금 위에 둔다. */
    centered: Boolean = false,
    progressContent: @Composable ColumnScope.() -> Unit,
    actionContent: @Composable () -> Unit
) {
    Surface(Modifier.fillMaxSize(), color = uiColors.background) {
        Column(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.weight(1f)) { val areaHeight = maxHeight; Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    // X 그림의 오른쪽 끝을 카드 끝에 맞춘다.
                    IconButton(onClick = onClose, modifier = Modifier.offset(x = 12.dp)) { Icon(Icons.Default.Close, contentDescription = "닫기") }
                }
                Column(if (centered) Modifier.heightIn(min = areaHeight - 72.dp - 20.dp) else Modifier) {
                    if (centered) Spacer(Modifier.weight(2f))
                    AppCard(uiColors, content = progressContent)
                    if (centered) Spacer(Modifier.weight(3f))
                }
                Spacer(Modifier.height(20.dp))
            } }
            Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 20.dp)) { actionContent() }
        }
    }
}

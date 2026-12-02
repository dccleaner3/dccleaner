package com.dccleaner.app.ui.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import androidx.compose.ui.Modifier
import com.dccleaner.app.model.UiColors

@Composable
actual fun CommentCleanerTabContent(
    running: Boolean,
    onStartCommentCleaner: (List<String>, Int, Int) -> Unit,
    onStopCommentCleaner: () -> Unit,
    uiColors: UiColors,
    modifier: Modifier
) {
    val scope = rememberCoroutineScope()
    CommentCleanerScreen(
        state = rememberCommentMonitorState(remember { desktopCommentMonitorStorage() }),
        running = running,
        platformNote = "PC에서는 이 앱이 켜져 있을 때만 동작해요",
        uiColors = uiColors,
        onStartCommentCleaner = onStartCommentCleaner,
        onStopCommentCleaner = onStopCommentCleaner,
        modifier = modifier,
        backupOnPc = true,
        pickBackupFile = { onPicked ->
            val dialog = FileDialog(null as Frame?, "디시 앱 백업 파일 고르기", FileDialog.LOAD)
            dialog.isVisible = true // 고를 때까지 기다린다.
            val file = dialog.file?.let { File(dialog.directory, it) }
            scope.launch {
                onPicked(file?.let { withContext(Dispatchers.IO) { readBackupText(it.length()) { it.inputStream() } } })
            }
        }
    )
}

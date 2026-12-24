package com.dccleaner.app.ui.screen

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.dccleaner.app.model.UiColors

@Composable
actual fun CommentCleanerTabContent(
    running: Boolean,
    onStartCommentCleaner: (List<String>, Int, Int) -> Unit,
    onStopCommentCleaner: () -> Unit,
    uiColors: UiColors,
    modifier: Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var onPicked by remember { mutableStateOf<((String?) -> Unit)?>(null) }
    // 시스템 파일 고르기 창: 권한 없이 사용자가 고른 파일 하나만 읽는다.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val done = onPicked ?: return@rememberLauncherForActivityResult
        onPicked = null
        if (uri == null) return@rememberLauncherForActivityResult done(null)
        scope.launch {
            done(withContext(Dispatchers.IO) {
                val size = runCatching {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
                }.getOrNull() ?: -1L
                readBackupText(size) { context.contentResolver.openInputStream(uri) ?: error("열 수 없음") }
            })
        }
    }
    CommentCleanerScreen(
        state = rememberCommentMonitorState(remember(context) { androidCommentMonitorStorage(context) }),
        running = running,
        platformNote = "앱을 닫아도 알림을 띄워 두고 계속 지켜봐요",
        uiColors = uiColors,
        onStartCommentCleaner = onStartCommentCleaner,
        onStopCommentCleaner = onStopCommentCleaner,
        modifier = modifier,
        pickBackupFile = { callback ->
            onPicked = callback
            launcher.launch(arrayOf("*/*"))
        },
        openDcApp = {
            context.packageManager.getLaunchIntentForPackage("com.dcinside.app.android")
                ?.let { runCatching { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess } == true
        }
    )
}

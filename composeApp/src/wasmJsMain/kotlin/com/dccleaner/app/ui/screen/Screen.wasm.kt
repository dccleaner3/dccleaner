package com.dccleaner.app.ui.screen

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.dccleaner.app.model.UiColors

@Composable
actual fun CommentCleanerTabContent(
    running: Boolean, onStartCommentCleaner: (List<String>, Int, Int) -> Unit, onStopCommentCleaner: () -> Unit,
    uiColors: UiColors, modifier: Modifier,
) {}
@Composable actual fun commentCleanerBadge(running: Boolean): String? = null
// 휴대폰처럼 스크롤 막대는 그리지 않는다.
@Composable actual fun PlatformVerticalScrollbar(scrollState: ScrollState, uiColors: UiColors, modifier: Modifier) {}

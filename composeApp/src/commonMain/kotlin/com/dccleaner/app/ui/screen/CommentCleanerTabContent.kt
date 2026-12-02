package com.dccleaner.app.ui.screen

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.dccleaner.app.model.UiColors

/** 더보기 안의 "댓글 자동 정리" 화면. 저장소와 플랫폼 안내만 플랫폼마다 다르다. */
@Composable
expect fun CommentCleanerTabContent(
    running: Boolean,
    onStartCommentCleaner: (List<String>, Int, Int) -> Unit,
    onStopCommentCleaner: () -> Unit,
    uiColors: UiColors,
    modifier: Modifier = Modifier
)

/** 더보기 줄의 "멈춤" 배지 글자(주황으로 보인다). */
const val COMMENT_CLEANER_STOPPED_BADGE = "멈춤"

/** 더보기 줄 배지: 도는 중이면 "사용 중", 차단할 것이 있는데 멈췄으면 "멈춤", 아니면 null. */
@Composable
expect fun commentCleanerBadge(running: Boolean): String?

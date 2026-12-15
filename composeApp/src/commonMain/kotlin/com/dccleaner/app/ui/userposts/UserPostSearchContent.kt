package com.dccleaner.app.ui.userposts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ui.dialog.SubpageWork
import com.dccleaner.app.userposts.UserPostSearchRunner
import com.dccleaner.app.userposts.UserPostSearchState

/** 더보기의 반고닉 글 찾기 화면. 화면은 [UserPostSearchBody](공용), 되살리기·알림·앱 붙잡기는 플랫폼마다. */
@Composable
expect fun UserPostSearchContent(uiColors: UiColors, modifier: Modifier = Modifier)

/** 로그아웃하면 찾던 것과 찾은 글을 모두 지운다. 화면을 떠났다 오는 것만으로는 지우지 않는다. */
fun clearUserPostSearch() = UserPostSearchRunner.clear()

/** 로그아웃·앱 닫기 전에 알릴 상태(찾는 중·찾은 글 있음). */
// 앱을 다시 켠 뒤 화면을 열기 전이어도(로그아웃·업데이트 확인) 저장해 둔 결과를 센다. 화면 스레드에서 불려 파일은 읽지 않고 있는지만 본다.
fun userPostSearchWork(): SubpageWork = if (UserPostSearchRunner.hasUnrestoredSaved()) SubpageWork.RESULT else when (val s = UserPostSearchRunner.state.value) {
    is UserPostSearchState.Starting -> SubpageWork.RUNNING
    is UserPostSearchState.Active -> when {
        s.loading -> SubpageWork.RUNNING
        s.posts.isNotEmpty() -> SubpageWork.RESULT
        else -> SubpageWork.NONE
    }
    else -> SubpageWork.NONE
}

/** 더보기 줄에 띄울 진행 상태. 찾는 중이 아니면 null. */
@Composable
fun userPostSearchBadge(): String? {
    val state by UserPostSearchRunner.state.collectAsState()
    val searching = when (val s = state) {
        is UserPostSearchState.Starting -> true
        is UserPostSearchState.Active -> s.loading
        else -> false
    }
    return if (searching) "찾는 중" else null
}

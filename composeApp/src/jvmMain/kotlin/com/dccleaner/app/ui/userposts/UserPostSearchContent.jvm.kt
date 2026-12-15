package com.dccleaner.app.ui.userposts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ranking.RankingGallery
import com.dccleaner.app.ui.ranking.rememberRankingPlatform
import com.dccleaner.app.userposts.UserPostSearchRunner
import com.dccleaner.app.userposts.UserPostSearchState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 갤러리에 글을 쓰러 간다. 안드로이드는 디시 앱의 그 갤(없으면 모바일 글쓰기), PC는 글쓰기 페이지. */
@Composable
internal expect fun rememberGalleryWriteOpener(): (RankingGallery) -> Unit

@Composable
actual fun UserPostSearchContent(uiColors: UiColors, modifier: Modifier) {
    // 큰 결과(글 수만 개)는 읽고 푸는 데 오래 걸릴 수 있어 화면 스레드 밖에서 되살린다(갤창랭킹과 같게).
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { UserPostSearchRunner.restoreSaved() } }
    val state by UserPostSearchRunner.state.collectAsState()
    val platform = rememberRankingPlatform()
    val searching = when (val s = state) {
        is UserPostSearchState.Starting -> true
        is UserPostSearchState.Active -> s.loading
        else -> false
    }
    LaunchedEffect(Unit) { platform.onUserPostsShown() }
    // 찾기가 시작될 때마다(새로 찾기·더 불러오기·다시 시도) 안드로이드는 앱을 붙잡는 서비스를 띄운다. 서비스는 멈추면 스스로 내려간다.
    LaunchedEffect(searching) { if (searching) platform.onUserPostsStarted() }
    // 백그라운드에서 앱이 멈춰 검색이 실패했다면, 돌아왔을 때 같은 자리부터 한 번 다시 찾는다(처음 화면에 들어올 때는 하지 않는다).
    // 내려갈 때 찾는 중이었던 경우만 본다. PC는 창 포커스만 옮겨도 멈춤으로 오고, 이미 실패해 있던 상태는 사용자가 정하게 둔다.
    var searchingAtPause by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (searchingAtPause) UserPostSearchRunner.retryAfterInterruption()
        searchingAtPause = false
        onPauseOrDispose { searchingAtPause = (UserPostSearchRunner.state.value as? UserPostSearchState.Active)?.loading == true }
    }
    UserPostSearchBody(uiColors, modifier)
}

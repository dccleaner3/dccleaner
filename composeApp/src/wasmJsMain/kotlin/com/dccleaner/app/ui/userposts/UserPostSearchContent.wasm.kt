package com.dccleaner.app.ui.userposts

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.dccleaner.app.model.UiColors
import com.dccleaner.app.ranking.RankingGallery
import com.dccleaner.app.userposts.UserPostSearchRunner
import com.dccleaner.app.userposts.UserPostSearchState
import com.dccleaner.app.web.webAwaitHidden
import com.dccleaner.app.web.webAwaitVisibleAgain
import com.dccleaner.app.userposts.mobilePostUrl
import kotlinx.browser.window

// 아이폰 사파리: 앱과 같은 화면. 이 탭에 저장한 결과가 있으면 되살린다. 찾는 동안 화면은 찾기가 켜 둔다(사파리는 꺼지면 탭을 멈춘다).
@Composable
actual fun UserPostSearchContent(uiColors: UiColors, modifier: Modifier) {
    LaunchedEffect(Unit) { UserPostSearchRunner.restoreSaved() }
    // 앱처럼: 찾는 중에 탭이 가려졌다가(사파리가 멈춰 실패했을 수 있다) 돌아오면 같은 자리부터 한 번 다시 찾는다.
    // 가려질 때 찾는 중이 아니었으면(이미 실패해 있던 것 등) 사람이 정하게 둔다.
    LaunchedEffect(Unit) {
        while (true) {
            webAwaitHidden()
            val searchingAtHide = (UserPostSearchRunner.state.value as? UserPostSearchState.Active)?.loading == true
            webAwaitVisibleAgain()
            if (searchingAtHide) UserPostSearchRunner.retryAfterInterruption()
        }
    }
    UserPostSearchBody(uiColors, modifier)
}

/** 모바일 글 보기를 새 탭으로 연다(갤로그 페이지와 앱은 그대로 둔다). */
@Composable
internal actual fun rememberPostOpener(): (RankingGallery, Long) -> Unit =
    { gallery, no -> runCatching { window.open(gallery.mobilePostUrl(no), "_blank") } }

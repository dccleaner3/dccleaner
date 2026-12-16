package com.dccleaner.app.ui.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.launch

/** 화면 틀이 스크롤 칸 밖(탭 바 바로 위)에 그려 주는 자리. 탭 화면이 [PinnedBottomBar]로 내용을 넣는다. */
class PinnedBottomBarHost {
    var content by mutableStateOf<(@Composable () -> Unit)?>(null)
        internal set
}

val LocalPinnedBottomBar = staticCompositionLocalOf<PinnedBottomBarHost?> { null }

/**
 * 주 버튼을 스크롤 없이 늘 보이게 탭 바 바로 위에 고정한다.
 * 틀이 자리를 주지 않으면(다른 화면 안에 들어간 경우) 제자리에 그린다.
 */
// 건너뛰지 않는다: 같은 람다 객체(안의 값만 바뀜)로 불려도 매번 고정 자리에 다시 넘긴다.
@NonSkippableComposable
@Composable
fun PinnedBottomBar(content: @Composable () -> Unit) {
    val host = LocalPinnedBottomBar.current
    if (host == null) {
        content()
        return
    }
    val slot = remember { Slot(content) }
    val scope = rememberCoroutineScope()
    // 안드로이드에서 값만 바뀐 같은 람다는 고정 자리에서 다시 그려지지 않았다(버튼이 옛 글자에 멈춤, 2026-12-09 기기 녹화·에뮬레이터 재현):
    // 탭 화면은 틀이 크기를 재는 도중에 그려져 그때 바꾸면 놓치고, 다시 그려도 같은 람다라 건너뛴다.
    // 그래서 재기가 끝난 뒤 번호를 올려 고정 자리를 다시 그린다. 번호는 정적 CompositionLocal로 넘겨 안쪽이 하나도 건너뛰지 않게
    // 하되(값이 바뀐 정적 로컬 아래는 건너뛰기 금지), key처럼 새로 만들지는 않는다: 진행 중 매번 버튼을 새로 만들면 "중단" 누름이 씹혔다.
    SideEffect { scope.launch { slot.content = content; slot.version++ } }
    DisposableEffect(host) {
        val draw: @Composable () -> Unit = { CompositionLocalProvider(LocalSlotVersion provides slot.version) { slot.content() } }
        host.content = draw
        onDispose { if (host.content === draw) host.content = null }
    }
}

private val LocalSlotVersion = staticCompositionLocalOf { 0 }

private class Slot(var content: @Composable () -> Unit) {
    var version by mutableIntStateOf(0)
}

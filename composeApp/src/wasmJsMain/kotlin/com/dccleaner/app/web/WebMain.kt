package com.dccleaner.app.web

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.window.ComposeViewport
import com.dccleaner.app.model.dccleanerUiColors
import com.dccleaner.app.network.WebGallogGate
import com.dccleaner.app.network.loggedInUidFrom
import com.dccleaner.app.ui.ranking.webRankingFontBytes
import kotlinx.browser.document
import org.w3c.dom.HTMLElement

// 아이폰 사파리(유저스크립트): 앱 화면을 같은 코드로 갤로그 페이지 위에 띄운다.

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val host = document.getElementById("dcc-app") as? HTMLElement ?: document.body!!
    com.dccleaner.app.runtime.deleteOldRecapResults()
    webFixKeyboards()
    ComposeViewport(host) { WebApp() }
}

/** 갤로그 위 로그인 단추가 "로그아웃"이면 로그인한 채로 보고 있다(로그인 안 했으면 "로그인", 앱도 이 단추로 로그인 풀림을 본다). */
private fun pageLoggedIn(): Boolean = (document.querySelector("a.btn_top_loginout") as? HTMLElement)?.textContent?.trim() == "로그아웃"

/**
 * 로그인했으면 내 식별코드: 갤로그 첫 주소(/)를 받아 읽는다(loggedInUidFrom). 로그인 안 하면 / 는 "로그인을 해야" 알림 스크립트다(2026-12-13 확인).
 * 모르면 식별코드 없이 로그인 안내로 간다. 페이지는 로그인했는데 갤로그가 막혔거나 못 받았으면 로그인하라고 하지 않고 그 까닭(둘째 값)을 보인다.
 */
private suspend fun loggedInUid(): Pair<String?, String?> {
    if (!pageLoggedIn()) return null to null
    val reply = runCatching { WebGallogGate.get("/") }.getOrElse {
        val left = WebGallogGate.blockedLeftMillis()
        return null to if (left != null) blockedNotice(((left + 59_999) / 60_000).toInt())
            else "로그인 상태를 확인하지 못했어요 · 잠시 뒤 다시 열어 주세요"
    }
    return loggedInUidFrom(reply.url, reply.text) to null
}

private fun blockedNotice(minutes: Int) = "디시가 갤로그를 잠시 막았어요 · 약 ${minutes}분 뒤 저절로 다시 확인해요"

@Composable
private fun WebApp() {
    val fonts = LocalFontFamilyResolver.current
    var ready by remember { mutableStateOf(false) }
    var me by remember { mutableStateOf<String?>(null) }
    var loginNotice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        // 캔버스로 그려 기기 글꼴을 못 쓴다: 한글 글꼴을 받아 모자란 글자에 쓰고, 갤창랭킹 이미지 글꼴로도 쓴다.
        webFontBytes()?.let { bytes ->
            webRankingFontBytes = bytes
            runCatching { fonts.preload(FontFamily(Font("dcc-ko", bytes))) }
        }
        // 글꼴로 첫 프레임을 그린 뒤에 덮개를 보인다(그 전엔 로더 버튼이 "여는 중…"). 로그인 확인·요청 대기와는 상관없다.
        withFrameNanos { }
        if (!webMarkReady()) return@LaunchedEffect
        loggedInUid().let { (uid, notice) -> me = uid; loginNotice = notice }
        ready = true
    }
    if (!ready) {
        // 글꼴·로그인 확인 전: 빈 바탕(덮개는 첫 프레임 뒤에 보인다).
        Box(Modifier.fillMaxSize().background(dccleanerUiColors(darkTheme = webDarkTheme()).background))
        return
    }
    // 막혀서 로그인을 확인하지 못했으면 풀릴 때까지 남은 분을 고치다가 풀리면 다시 확인한다(덮개를 닫았다 열지 않아도 된다).
    LaunchedEffect(loginNotice != null && me == null && WebGallogGate.blockedLeftMillis() != null) {
        if (loginNotice == null || me != null || WebGallogGate.blockedLeftMillis() == null) return@LaunchedEffect
        WebGallogGate.awaitOpen { minutes -> loginNotice = blockedNotice(minutes) }
        loggedInUid().let { (uid, notice) -> me = uid; loginNotice = notice }
    }
    // 로그인한 사람이 바뀌면(막힘이 풀려 확인됨) 화면 상태를 새로 만든다.
    key(me) {
        WebCleanerApp(me, loginNotice = loginNotice)
    }
}

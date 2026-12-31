package com.dccleaner.app.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import java.awt.Dimension
import org.jetbrains.skia.Image
import java.awt.event.WindowEvent
import java.awt.event.WindowAdapter
import com.dccleaner.app.dm.dmInviteId
import com.dccleaner.app.ui.dm.DmNav
import com.dccleaner.app.runtime.KeepAwake
import com.dccleaner.app.runtime.ScreenInView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.awt.Desktop
import java.awt.desktop.QuitResponse
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

fun main(args: Array<String>) {
    if (args.contentEquals(arrayOf("--verify-storage-runtime"))) {
        verifyPackagedStorageRuntime()
        return
    }

    // 윈도우는 초대 링크를 누르면 주소를 붙여 앱을 새로 실행한다.
    val link = args.firstOrNull { dmInviteId(it) != null }?.take(100)
    val instanceLock = DesktopSingleInstanceLock.tryAcquire()
    if (instanceLock == null) {
        // 이미 켜진 앱의 창을 앞으로 가져오고 끝낸다.
        if (!DesktopSingleInstanceLock.signalRunningInstance(link = link)) System.err.println("DCCleaner Mobile is already running.")
        return
    }
    // 삭제·갤창랭킹이 도는 동안 PC가 잠들지 않게 한다.
    KeepAwake.platform = ::desktopKeepAwake
    // 두 번째 실행이 보낸 "앞으로" 요청. 창이 뜨기 전에 와도 잃지 않게 횟수로 센다.
    val activations = MutableStateFlow(0)
    instanceLock.listenForActivation { received -> received?.let(DmNav::invite); activations.update { it + 1 } }
    link?.let(DmNav::invite)
    registerInviteLinks()
    instanceLock.use {
        application {
            val appIcon = remember {
                Thread.currentThread().contextClassLoader
                    .getResourceAsStream("icons/app.png")
                    ?.use { Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap() }
                    ?.let(::BitmapPainter)
            }
            val windowState = rememberWindowState(
                width = 450.dp,
                height = 800.dp,
                position = WindowPosition(Alignment.Center)
            )
            // 창 닫기·맥 종료(⌘Q)는 바로 끝내지 않고 앱에 넘긴다. 돌던 일이 있으면 앱이 묻는다.
            // 맥 종료는 답(QuitResponse)을 들고 있다가 닫기면 그대로 끝내고(전과 같다), 취소면 종료를 취소한다.
            var closeRequested by remember { mutableStateOf(false) }
            var pendingQuit by remember { mutableStateOf<QuitResponse?>(null) }
            DisposableEffect(Unit) {
                // 맥은 초대 링크를 누르면 앱을 새로 켜지 않고 주소를 알려 준다.
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_OPEN_URI))
                    Desktop.getDesktop().setOpenURIHandler { event -> if (DmNav.invite(event.uri.toString())) activations.update { it + 1 } }
                val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop().takeIf { it.isSupported(Desktop.Action.APP_QUIT_HANDLER) } else null
                desktop?.setQuitHandler { _, response ->
                    pendingQuit?.cancelQuit()
                    pendingQuit = response
                    closeRequested = true
                }
                onDispose { runCatching { desktop?.setQuitHandler(null) } }
            }
            Window(
                state = windowState,
                onCloseRequest = { closeRequested = true },
                title = "디시클리너",
                onPreviewKeyEvent = DmNav::onKey,
                icon = appIcon
            ) {
                LaunchedEffect(Unit) {
                    window.minimumSize = Dimension(380, 640)
                }
                // 창이 활성인지를 알림 쪽(ScreenInView)에 바로 알린다. 최소화하면 화면을 다시 그리지 않아 화면 쪽에서 알리면 늦는다.
                DisposableEffect(window) {
                    val listener = object : WindowAdapter() {
                        override fun windowGainedFocus(e: WindowEvent) { ScreenInView.foreground = true }
                        override fun windowLostFocus(e: WindowEvent) { ScreenInView.foreground = false }
                        override fun windowIconified(e: WindowEvent) { ScreenInView.foreground = false }
                    }
                    window.addWindowFocusListener(listener)
                    window.addWindowListener(listener)
                    ScreenInView.foreground = window.isFocused
                    onDispose {
                        window.removeWindowFocusListener(listener)
                        window.removeWindowListener(listener)
                        ScreenInView.foreground = false
                    }
                }
                fun bringToFront() {
                    windowState.isMinimized = false
                    window.isVisible = true
                    window.toFront()
                    // 윈도우는 다른 앱이 앞에 있으면 toFront만으로는 작업 표시줄만 깜빡인다. 잠깐 항상 위로 두었다 푼다.
                    window.isAlwaysOnTop = true
                    window.isAlwaysOnTop = false
                    // 창 자체에 초점을 주면 화면이 자판을 못 받는다(종료 창의 Esc·Tab, 2026-12-25). 앞서 쓰던 자리에 돌려준다.
                    (window.mostRecentFocusOwner ?: window).requestFocus()
                    runCatching {
                        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.APP_REQUEST_FOREGROUND)) {
                            Desktop.getDesktop().requestForeground(true)
                        }
                    }
                }
                LaunchedEffect(Unit) {
                    activations.collect { if (it > 0) bringToFront() }
                }
                DesktopDccleanerApp(
                    onBringToFront = ::bringToFront,
                    closeRequested = closeRequested,
                    onCloseCancelled = {
                        closeRequested = false
                        pendingQuit?.cancelQuit()
                        pendingQuit = null
                    },
                    onExit = { pendingQuit?.performQuit() ?: exitApplication() }
                )
            }
        }
    }
}

package com.dccleaner.app.desktop

import androidx.compose.runtime.snapshotFlow
import com.dccleaner.app.runtime.DccleanerTaskController
import com.dccleaner.app.runtime.ScreenInView
import com.dccleaner.app.ui.proxy.ProxyCleanerController
import com.dccleaner.app.ui.screen.ShownDeleteProgress
import com.dccleaner.app.ui.screen.sharedDeleteProgress
import com.dccleaner.app.ui.screen.sharedDeleteProgressLine
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.awt.Frame
import java.awt.Taskbar
import java.awt.Taskbar.Feature

/** 작업 표시줄(윈도우)·Dock(맥)에 보일 모양. */
internal enum class TaskbarMode { OFF, NORMAL, INDETERMINATE, CAPTCHA }

internal data class TaskbarStatus(val mode: TaskbarMode, val percent: Int = 0)

/**
 * 진행값 → 작업 표시줄 모양. 일반 삭제가 앞서고, 일반 삭제가 없을 때 돌고 있는 초고속 작업([fastProgress], 없으면 null).
 * [totalCount]가 0이면 아직 전체를 모르는 것(목록을 읽는 중)이라 불확정.
 */
internal fun taskbarStatus(deleting: Boolean, progress: Float, totalCount: Int, captcha: Boolean, fastProgress: Float?): TaskbarStatus {
    fun percent(p: Float) = (p * 100).toInt().coerceIn(0, 100)
    return when {
        deleting && captcha -> TaskbarStatus(TaskbarMode.CAPTCHA, if (totalCount > 0) percent(progress) else 0)
        deleting && totalCount > 0 -> TaskbarStatus(TaskbarMode.NORMAL, percent(progress))
        deleting -> TaskbarStatus(TaskbarMode.INDETERMINATE)
        fastProgress != null -> TaskbarStatus(TaskbarMode.NORMAL, percent(fastProgress))
        else -> TaskbarStatus(TaskbarMode.OFF)
    }
}

internal const val TRAY_IDLE_TOOLTIP = "디시클리너"

/** 트레이 아이콘 툴팁. [progressLine]은 sharedDeleteProgressLine(화면 진행 카드와 같은 글). */
internal fun trayTooltip(deleting: Boolean, captcha: Boolean, progressLine: String): String = when {
    deleting && captcha -> "$TRAY_IDLE_TOOLTIP · 캡챠를 풀면 이어서 지워요"
    // "갤러리 목록을 모으는 중" 앞에 "삭제 중"을 붙이면 어색해 그대로 둔다.
    deleting && progressLine.startsWith("갤러리 목록") -> "$TRAY_IDLE_TOOLTIP · $progressLine"
    deleting -> "$TRAY_IDLE_TOOLTIP · 삭제 중 $progressLine"
    else -> TRAY_IDLE_TOOLTIP
}

/** 캡챠마다 한 번, 창을 보고 있지 않을 때만 주의를 끈다(보다가 떠나면 그때). */
internal fun needsAttention(captchaWaiting: Boolean, foreground: Boolean, episode: Long, alertedEpisode: Long): Boolean =
    captchaWaiting && !foreground && episode != alertedEpisode

/** JDK [Taskbar]로 진행 막대·배지·주의 끌기. 지원 안 되는 기능은 건너뛰고, 오류는 삼킨다(앱이 죽지 않게). */
internal object DesktopTaskbar {
    private val taskbar: Taskbar? = runCatching { if (Taskbar.isTaskbarSupported()) Taskbar.getTaskbar() else null }.getOrNull()

    private fun has(feature: Feature) = taskbar?.let { runCatching { it.isSupported(feature) }.getOrDefault(false) } ?: false

    // 메인 창은 하나뿐이다(캡챠·충전 창은 Dialog라 Frame이 아님).
    private fun window(): Frame? = Frame.getFrames().firstOrNull { it.isDisplayable }

    fun show(status: TaskbarStatus) {
        val tb = taskbar ?: return
        runCatching {
            val w = window()
            if (w != null && has(Feature.PROGRESS_STATE_WINDOW)) {
                // 윈도우: 값을 먼저 넣어야 일시정지(노랑) 막대가 그 위치에 선다.
                if (status.mode == TaskbarMode.NORMAL || status.mode == TaskbarMode.CAPTCHA) {
                    if (has(Feature.PROGRESS_VALUE_WINDOW)) tb.setWindowProgressValue(w, status.percent)
                }
                tb.setWindowProgressState(w, when (status.mode) {
                    TaskbarMode.OFF -> Taskbar.State.OFF
                    TaskbarMode.NORMAL -> Taskbar.State.NORMAL
                    TaskbarMode.INDETERMINATE -> Taskbar.State.INDETERMINATE
                    TaskbarMode.CAPTCHA -> Taskbar.State.PAUSED
                })
            } else if (has(Feature.PROGRESS_VALUE)) {
                // 맥: 불확정 막대가 없어 전체를 모르면 막대를 숨긴다(-1).
                tb.setProgressValue(if (status.mode == TaskbarMode.NORMAL || status.mode == TaskbarMode.CAPTCHA) status.percent else -1)
            }
        }
        if (has(Feature.ICON_BADGE_TEXT)) runCatching { tb.setIconBadge(if (status.mode == TaskbarMode.CAPTCHA) "!" else null) }
    }

    fun requestAttention() {
        val tb = taskbar ?: return
        runCatching {
            val w = window()
            when {
                w != null && has(Feature.USER_ATTENTION_WINDOW) -> tb.requestWindowUserAttention(w)
                // 맥: critical=false면 Dock 아이콘이 한 번 튀어 오른다.
                has(Feature.USER_ATTENTION) -> tb.requestUserAttention(true, false)
            }
        }
    }

    /**
     * 삭제·초고속 진행을 따라 막대를 바꾸고, 캡챠를 기다리면 주의를 끈다. 멈추면(앱 종료 포함) 막대·배지를 지운다.
     * 트레이 아이콘 툴팁에도 일반 삭제 진행을 적는다(진행은 풍선 알림으로 보내지 않는다).
     */
    suspend fun follow(controller: DccleanerTaskController, proxy: ProxyCleanerController, tray: DesktopTrayNotifier) {
        try {
            coroutineScope {
                launch {
                    val fast = snapshotFlow { proxy.job?.takeIf { it.isActive }?.progress }
                    // 화면과 같은 숫자(개수 기준)를 쓰고, 없으면 엔진의 갤러리 기준.
                    val shown = combine(controller.itemCounts, ShownDeleteProgress.accountTotals, controller.currentDeleteType, controller.progress, ::sharedDeleteProgress)
                    combine(controller.isDeleting, shown, controller.totalCount, controller.showCaptchaDialog, fast) { d, p, t, c, f ->
                        taskbarStatus(d, p, t, c, f)
                    }.distinctUntilChanged().conflate().collect {
                        show(it)
                        delay(1000) // 1초에 한 번 이하. 그사이 바뀐 값은 conflate가 마지막 것만 남긴다.
                    }
                }
                launch {
                    val line = combine(controller.itemCounts, ShownDeleteProgress.accountTotals, controller.currentDeleteType,
                        controller.deletedCount, controller.totalCount, ::sharedDeleteProgressLine)
                    combine(controller.isDeleting, controller.showCaptchaDialog, line, ::trayTooltip)
                        .distinctUntilChanged().conflate().collect {
                            tray.setTooltip(it)
                            delay(2000) // 바뀔 때만, 2초에 한 번 이하.
                        }
                }
                launch {
                    var alerted = 0L
                    combine(controller.showCaptchaDialog, controller.captchaEpisode, ScreenInView.foregroundFlow) { w, e, f -> Triple(w, e, f) }
                        .collect { (waiting, episode, foreground) ->
                            if (needsAttention(waiting, foreground, episode, alerted)) {
                                alerted = episode
                                requestAttention()
                            }
                        }
                }
            }
        } finally {
            show(TaskbarStatus(TaskbarMode.OFF))
        }
    }
}

package com.dccleaner.app.runtime

import com.dccleaner.app.ui.screen.COMMENT_CLEANER_TAB
import com.dccleaner.app.ui.screen.DccleanerScreenState
import com.dccleaner.app.ui.screen.GUESTBOOK_TAB
import com.dccleaner.app.ui.screen.RANKING_TAB
import com.dccleaner.app.ui.screen.RECAP_TAB
import com.dccleaner.app.ui.screen.USER_POSTS_TAB
import com.dccleaner.app.ui.screen.deleteBlocksScreen
import com.dccleaner.app.ui.screen.shownTab
import com.dccleaner.app.ui.screen.visibleTab
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 알림을 보내는 일. 그 일을 보여 주는 화면을 보고 있으면 결과가 화면에 이미 나오므로 알림을 보내지 않는다.
 * [CAPTCHA]는 알림을 눌렀을 때 열 곳으로만 쓴다(클리너 탭 + 닫아 둔 캡챠 화면). 보고 있는지는 [CLEANER]로 본다.
 */
enum class NoticeScreen { CLEANER, GUESTBOOK, RANKING, FAST_DELETE, CHARGE, COMMENT_CLEANER, CAPTCHA, RECAP, USER_POSTS }

/**
 * 사용자가 지금 보고 있는 화면. 화면(UI)이 바꾸고, 알림을 보내는 쪽(삭제 엔진·서비스, 다른 스레드)이 읽는다.
 * [foreground]는 앱이 맨 앞인지(PC는 창이 활성인지)로, 화면을 다시 그리지 않아도 바로 바뀌게 따로 둔다.
 */
object ScreenInView {
    /** 앱이 맨 앞인지. false가 되는 순간 [sendWhenHidden]으로 미뤄 둔 알림을 보낸다. */
    @Volatile var foreground = false
        set(value) {
            if (value && !field) returns.incrementAndGet()
            field = value
            foregroundFlow.value = value
            if (!value) sendDeferred()
        }
    private var foregroundOwner: Any? = null

    /**
     * 화면([owner], 안드로이드는 액티비티마다)이 맨 앞인지 알린다. 새 화면이 맨 앞이 된 뒤 늦게 멈추거나 닫히는 옛 화면의 false는
     * 무시한다(안드로이드 로그아웃은 새 화면을 띄운 다음 옛 화면을 닫는다. 그대로 받으면 보고 있는데도 "뒤에 있음"으로 남는다).
     */
    @Synchronized fun setForeground(owner: Any, value: Boolean) {
        if (value) foregroundOwner = owner else if (foregroundOwner != null && foregroundOwner !== owner) return
        foreground = value
    }

    /** [foreground]를 지켜볼 때(앱으로 돌아온 순간 할 일). */
    val foregroundFlow = MutableStateFlow(false)
    /**
     * 앱으로 돌아온 횟수(뒤 → 맨 앞). 값만 가끔 보는 쪽은 그 사이 떠났다 돌아온 것을 놓칠 수 있어,
     * 이 수가 늘었는지로 "돌아왔다"를 안다(캡챠 대기가 다시 지워 보는 도중 돌아와도 놓치지 않게).
     */
    val returns = java.util.concurrent.atomic.AtomicLong()
    @Volatile var screens: Set<NoticeScreen> = emptySet()
    /** 충전 신청 창이 떠 있다(어느 탭 위든). 창이 단계를 보여 주므로 충전 탭을 보는 것과 같다. */
    @Volatile var chargeDialogShown = false
    private val deferred = LinkedHashMap<String, () -> Unit>()

    fun showing(screen: NoticeScreen) = foreground && (screen in screens || screen == NoticeScreen.CHARGE && chargeDialogShown)

    /**
     * 보고 있어서 보내지 않았지만 놓치면 안 되는 알림(캡챠처럼 사용자가 풀어야 이어지는 것). 사용자가 앱을 떠나면 [send]를 부른다.
     * 같은 [key]면 덮어쓰고, 그사이 해결되면 [cancelWhenHidden]으로 지운다.
     */
    @Synchronized fun sendWhenHidden(key: String, send: () -> Unit) { deferred[key] = send }

    @Synchronized fun cancelWhenHidden(key: String) { deferred.remove(key) }

    private fun sendDeferred() {
        val sends = synchronized(this) { deferred.values.toList().also { deferred.clear() } }
        sends.forEach { runCatching { it() } }
    }
}

/** [ScreenInView.sendWhenHidden] 키: 삭제 중 캡챠 해결이 필요하다는 알림. */
const val CAPTCHA_NOTICE = "captcha"

/** 충전 탭(하단 탭 순서: 클리너 0 · 충전 3 · 더보기 4). */
private const val CHARGE_TAB = 3

/** 알림을 눌렀을 때 열 탭(안드로이드 알림의 여는 탭과 같다). 초고속 삭제는 진행 버튼이 있는 클리너 탭. */
fun tabOf(screen: NoticeScreen): Int = when (screen) {
    NoticeScreen.CLEANER, NoticeScreen.FAST_DELETE, NoticeScreen.CAPTCHA -> 0
    NoticeScreen.GUESTBOOK -> GUESTBOOK_TAB
    NoticeScreen.RANKING -> RANKING_TAB
    NoticeScreen.CHARGE -> CHARGE_TAB
    NoticeScreen.COMMENT_CLEANER -> COMMENT_CLEANER_TAB
    NoticeScreen.RECAP -> RECAP_TAB
    NoticeScreen.USER_POSTS -> USER_POSTS_TAB
}

/**
 * 보이는 탭 화면과 떠 있는 창으로 지금 보이는 일을 정한다. 삭제·방명록·초고속 진행 창은 어느 탭에서든 떠서 그 일을 보여 준다.
 * [shownTab]은 [visibleTab]: 로그인 화면·"삭제 작업" 화면이면 null이라 진행 창만 세고, 로그인 전에 연 갤창랭킹은 그 화면을 센다.
 */
internal fun screensInView(shownTab: Int?, deleteShown: Boolean, guestbookShown: Boolean,
                           proxyShown: Boolean): Set<NoticeScreen> = buildSet {
    fun onTab(t: Int) = shownTab == t
    if (deleteShown || onTab(0)) add(NoticeScreen.CLEANER)
    if (guestbookShown || onTab(GUESTBOOK_TAB)) add(NoticeScreen.GUESTBOOK)
    if (onTab(RANKING_TAB)) add(NoticeScreen.RANKING)
    if (onTab(RECAP_TAB)) add(NoticeScreen.RECAP)
    if (onTab(USER_POSTS_TAB)) add(NoticeScreen.USER_POSTS)
    // 초고속 삭제는 클리너 탭에 진행 버튼이 있고, 진행 창은 어느 탭에서든 뜬다.
    if (proxyShown || onTab(0)) add(NoticeScreen.FAST_DELETE)
    if (onTab(CHARGE_TAB)) add(NoticeScreen.CHARGE)
    if (onTab(COMMENT_CLEANER_TAB)) add(NoticeScreen.COMMENT_CLEANER)
}

/** 이 화면 상태에서 보이는 일들을 [ScreenInView]에 알린다. [proxyProgressShown]은 초고속 진행 창이 떠 있는지. */
fun DccleanerScreenState.publishScreensInView(proxyProgressShown: Boolean) {
    ScreenInView.screens = screensInView(shownTab,
        deleteShown = showDeleteProgressDialog || deleteBlocksScreen, guestbookShown = showGuestbookProgressDialog,
        proxyShown = proxyProgressShown)
}

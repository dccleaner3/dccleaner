package com.dccleaner.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.dccleaner.app.service.DcCleanerNotifier

/**
 * 앱 바로가기 입구. 시스템은 바로가기를 열 때 그 화면의 작업을 지우고 새로 만든다(떠 있던 앱 화면이 사라져 로그인이 풀림).
 * 그래서 바로가기는 따로 떨어진 이 빈 화면이 받고, 표시값을 그대로 떠 있는 앱 화면에 넘긴 뒤 바로 닫는다.
 */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(
            // 아이콘과 같은 모양으로 열어야 앱을 처음 연 것이 바로가기여도 나중에 아이콘으로 열 때 화면이 하나 더 쌓이지 않는다.
            DcCleanerNotifier.launcherIntent(this)
                .putExtras(intent)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        )
        finish()
    }
}

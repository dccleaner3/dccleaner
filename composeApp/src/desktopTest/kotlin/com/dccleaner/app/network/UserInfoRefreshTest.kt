package com.dccleaner.app.network

import com.dccleaner.app.model.UserInfo
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UserInfoRefreshTest {
    private fun count(n: String) = "<section><div><header><div><h2><span>$n</span></h2></div></header></div></section>"
    private val gallog = """<div id="top_bg"><div class="galler_info"><strong>닉네임</strong></div></div>
        <div id="container"><article><div><div class="wrap_right"><section><section>프로필</section>${count("(1,234)")}${count("(56)")}</section></div></div></article></div>"""

    @Test fun readsNicknameAndCountsFromGallog() {
        assertEquals(UserInfo("닉네임", "1,234", "56", "abc"), parseUserInfo(gallog, "abc"))
        // 오류·점검 페이지처럼 닉네임 자리가 없으면 못 읽은 것으로 본다(빈 닉네임으로 덮어쓰지 않게).
        assertNull(parseUserInfo("<html><body>잠시 후 다시 시도해 주세요</body></html>", "abc"))
    }

    @Test fun failedReadKeepsWhatWasShown() = runBlocking {
        val shown = UserInfo("닉네임", "10", "20", "abc")
        val fresh = UserInfo("닉네임", "11", "20", "abc")
        assertEquals(fresh, pickUserInfo(shown, "abc", 0) { fresh })
        // 앱에 돌아온 순간 못 읽으면 보이던 값을 그대로 둔다.
        assertEquals(shown, pickUserInfo(shown, "abc", 0) { null })
        // 다른 계정 값은 남기지 않고, 로그인 직후 처음 못 읽으면 한 번 더 읽는다.
        val reads = mutableListOf<Int>()
        assertEquals(fresh, pickUserInfo(shown.copy(userId = "other"), "abc", 0) { reads += 1; if (reads.size == 2) fresh else null })
        assertEquals(UserInfo("", "0", "0", "abc"), pickUserInfo(null, "abc", 0) { null })
        // 닉네임이 빈 임시값(앱을 다시 열어 로그인을 이어받은 직후)은 보이던 값이 아니다: 한 번 더 읽는다(2026-12-04).
        val placeholder = UserInfo("", "0", "0", "abc")
        val tries = mutableListOf<Int>()
        assertEquals(fresh, pickUserInfo(placeholder, "abc", 0) { tries += 1; if (tries.size == 2) fresh else null })
    }
}

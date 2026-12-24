package com.dccleaner.app.network

import com.dccleaner.app.model.GallListResult
import com.dccleaner.app.model.UserInfo
import com.dccleaner.app.model.fillCounts
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UserInfoRefreshTest {
    // 2026-12-23 실제 갤로그 첫 화면에서 옮김.
    private fun box(name: String, path: String, n: String) = """<section><div class="gallog_cont"><header><div class="cont_head clear">
        <h2 class="tit" onclick="location.href='/abc/$path';" style="cursor:pointer">$name<span class="num">($n)</span></h2><span class="greybox">비공개</span></div></header></div></section>"""
    private fun gallog(first: String = "") = """<div id="top_bg"><div class="galler_info"><strong class="nick_name">닉네임</strong>의 갤로그입니다.</div></div>
        <main id="container"><article><h2 class="blind">갤로그 홈</h2><div class="conent_wrap clear"><div id="right_cont_wrap" class="wrap_right"><section>$first<div id="jquery_jplayer"></div>
        ${box("게시물", "posting", "1,234")}${box("댓글", "comment", "56")}${box("스크랩", "scrap", "7")}${box("방명록", "guestbook", "8")}</section></div></div></article></main>"""

    @Test fun readsNicknameAndCountsFromGallog() {
        assertEquals(UserInfo("닉네임", "1,234", "56", "abc"), parseUserInfo(gallog(), "abc"))
        // 앞에 칸이 끼어도 같은 수를 읽는다(칸 순서로 찾다가 "알 수 없음"이 됨, 2026-12-23).
        assertEquals(UserInfo("닉네임", "1,234", "56", "abc"), parseUserInfo(gallog("<section><h2>2026 리캡</h2></section><div></div>"), "abc"))
        // 오류·점검 페이지처럼 닉네임 자리가 없으면 못 읽은 것으로 본다(빈 닉네임으로 덮어쓰지 않게).
        assertNull(parseUserInfo("<html><body>잠시 후 다시 시도해 주세요</body></html>", "abc"))
    }

    @Test fun missingCountsAreFilledFromTheGalleryLists() {
        // 전체 목록 위 탭. "전체 보기"나 갤러리 종류별 수가 아니라 "전체"를 읽는다.
        val tabs = """<button class="on" onclick="location.href='/abc/posting'">전체<span class="num">(1,234)</span></button>
            <button onclick="location.href='/abc/posting/main'">갤러리<span class="num">(1,000)</span></button><button>전체 보기</button>"""
        assertEquals(1234, gallogAllTabCount(org.jsoup.Jsoup.parse(tabs)))
        assertNull(gallogAllTabCount(org.jsoup.Jsoup.parse("<button>전체 보기</button>")))
        val posting = GallListResult.Success(emptyMap(), 1234)
        val unread = parseUserInfo("""<div id="top_bg"><div class="galler_info"><strong>닉네임</strong></div></div>""", "abc")!!
        assertEquals(UserInfo("닉네임", "1234", "56", "abc"), unread.fillCounts(posting, GallListResult.Success(emptyMap(), 56), null))
        // 못 받은 목록은 모름 그대로 두고, 첫 화면에서 읽은 수(0 포함)는 덮지 않는다.
        assertEquals(unread, unread.fillCounts(GallListResult.Blocked, null, null))
        // 한쪽만 알면 그 수만으로 금액이 나오지 않게 둘 다 모름. 보이던 값이 있으면 그 값(다른 계정 값은 안 씀).
        assertEquals(unread, unread.fillCounts(posting, GallListResult.Blocked, null))
        val shown = UserInfo("닉네임", "1300", "60", "abc")
        assertEquals(shown, unread.fillCounts(posting, GallListResult.Blocked, shown))
        assertEquals(unread, unread.fillCounts(posting, GallListResult.Blocked, shown.copy(userId = "other")))
        // 삭제 뒤 새로 받은 수가 보이던 옛 수보다 먼저다.
        assertEquals("1234", unread.fillCounts(posting, GallListResult.Success(emptyMap(), 56), shown).article_num)
        // 로그아웃된 비공개 갤로그의 "전체(0)"은 믿지 않는다.
        val zero = "<button>전체<span class='num'>(0)</span></button>"
        assertNull(gallogAllTabCount(org.jsoup.Jsoup.parse(zero)))
        assertEquals(0, gallogAllTabCount(org.jsoup.Jsoup.parse("<a class='btn_top_loginout'>로그아웃</a>$zero")))
        val read = UserInfo("닉네임", "0", "5", "abc")
        assertEquals(read, read.fillCounts(posting, posting, null))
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
        assertEquals(UserInfo("", "", "", "abc"), pickUserInfo(null, "abc", 0) { null })
        // 닉네임이 빈 임시값(앱을 다시 열어 로그인을 이어받은 직후)은 보이던 값이 아니다: 한 번 더 읽는다(2026-12-04).
        val placeholder = UserInfo("", "", "", "abc")
        val tries = mutableListOf<Int>()
        assertEquals(fresh, pickUserInfo(placeholder, "abc", 0) { tries += 1; if (tries.size == 2) fresh else null })
    }
}

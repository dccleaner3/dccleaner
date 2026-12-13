package com.dccleaner.app.recap

import com.dccleaner.app.userposts.UserPostSearchCrawler
import org.jsoup.Jsoup

/*
 * 로그인 없이 만드는 리캡(사용자 2026-12-13): 갤로그 주소나 식별코드를 넣으면 그 공개 갤로그를 읽는다.
 * 먼저 갤로그 첫 화면을 한 번 받아 닉네임과 글·댓글 칸의 공개 여부를 본다(받으면 달력에 쓰는 ci_c 쿠키도 생긴다).
 */

/** 넣은 글자(PC·모바일 갤로그 주소 또는 식별코드)를 식별코드로. 못 읽으면 null. 반고닉 글 찾기와 같은 해석. */
internal fun recapGuestUid(input: String): String? = UserPostSearchCrawler.normalizeUid(input)

/** 입력 칸이 틀렸을 때 칸 아래 말. 맞으면 null. */
internal fun recapGuestInputError(input: String): String? = when {
    input.isBlank() -> "갤로그 주소나 식별코드를 넣어 주세요"
    recapGuestUid(input) == null -> "식별코드는 영문·숫자로 돼 있어요. 닉네임이 아니라 갤로그 주소나 식별코드를 넣어 주세요"
    else -> null
}

/** 갤로그 첫 화면에서 본 것. [postsPrivate]·[commentsPrivate]는 그 칸에 "비공개" 표시가 있는지. */
internal data class RecapGuestHome(val nickname: String, val postsPrivate: Boolean, val commentsPrivate: Boolean)

/**
 * 갤로그 첫 화면(로그인 없이 받은 것)을 푼다. 칸마다 제목 `<h2 class="tit" onclick="location.href='/아이디/posting';">` 옆에
 * `<span class="greybox">비공개</span>`가 붙는다(2026-12-13 실제 첫 화면). 닉네임이나 글·댓글 칸이 없으면 다른 페이지로 보고 null.
 */
internal fun parseRecapGuestHome(html: String): RecapGuestHome? {
    val doc = Jsoup.parse(html)
    val nickname = doc.selectFirst(".galler_info .nick_name")?.text()?.trim()?.takeIf(String::isNotEmpty) ?: return null
    fun private(kind: String): Boolean? = doc.select("div.cont_head")
        .firstOrNull { it.selectFirst("h2.tit")?.attr("onclick")?.contains("/$kind'") == true }
        ?.select("span.greybox")?.any { it.text().trim() == "비공개" }
    return RecapGuestHome(nickname, private("posting") ?: return null, private("comment") ?: return null)
}

/** 비공개 칸이 있을 때 알릴 말(어느 칸인지). 둘 다 공개면 null. */
internal fun recapGuestPrivateMessage(home: RecapGuestHome): String? {
    val what = when {
        home.postsPrivate && home.commentsPrivate -> "글과 댓글이"
        home.postsPrivate -> "글이"
        home.commentsPrivate -> "댓글이"
        else -> return null
    }
    // 로그인 길이 꺼져 있으면 로그인을 말하지 않고 공개로 바꾸는 길만 알린다. 큰 글씨에서 "없어요" 한 낱말만 떨어지지 않게 "만들 수 없어요"는 붙인다.
    return if (RECAP_LOGIN_PATH) "$what 비공개라 로그인 없이는 만들\u00A0수\u00A0없어요"
    else "$what 비공개라 만들\u00A0수\u00A0없어요 · 공개로 바꾸면 만들 수 있어요"
}

/** 입력 칸 아래 회색 한 줄(로그인 길이 꺼져 있으면 로그인을 말하지 않는다). */
internal val RECAP_GUEST_HINT = if (RECAP_LOGIN_PATH) "공개 갤로그면 로그인 없이 만들\u00A0수\u00A0있어요" else "공개 갤로그만 만들\u00A0수\u00A0있어요"

/**
 * 손님 입력 화면의 "로그인하고 만들기" 길(글자 버튼·비공개일 때 보조 버튼과 그 아래 줄)을 보일지.
 * "로그인하면 비공개 갤로그도 리캡이 된다"는 실제 확인 전이라(사용자 2026-12-13), 틀렸으면 false 하나로 끈다.
 */
internal const val RECAP_LOGIN_PATH = true

internal const val RECAP_GUEST_NOT_FOUND = "갤로그를 찾지 못했어요 · 식별코드가 틀렸거나 탈퇴한 계정이에요"

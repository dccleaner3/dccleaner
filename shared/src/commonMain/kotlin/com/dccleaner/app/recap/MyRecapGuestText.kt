package com.dccleaner.app.recap

/* 로그인 없이 만드는 리캡에서 화면에 보일 말(앱·유저스크립트 공용). */

/** 갤로그 첫 화면에서 본 것. [postsPrivate]·[commentsPrivate]는 그 칸에 "비공개" 표시가 있는지. */
data class RecapGuestHome(val nickname: String, val postsPrivate: Boolean, val commentsPrivate: Boolean)

/** 비공개 칸이 있을 때 알릴 말(어느 칸인지). 둘 다 공개면 null. [loginPath]가 꺼지면(사파리에서 이미 로그인한 채) 로그인을 말하지 않는다. */
fun recapGuestPrivateMessage(home: RecapGuestHome, loginPath: Boolean = RECAP_LOGIN_PATH): String? {
    val what = when {
        home.postsPrivate && home.commentsPrivate -> "글과 댓글이"
        home.postsPrivate -> "글이"
        home.commentsPrivate -> "댓글이"
        else -> return null
    }
    // 로그인 길이 꺼져 있으면 로그인을 말하지 않고 공개로 바꾸는 길만 알린다. 큰 글씨에서 "없어요" 한 낱말만 떨어지지 않게 "만들 수 없어요"는 붙인다.
    return if (loginPath) "$what 비공개라 로그인 없이는 만들\u00A0수\u00A0없어요"
    else "$what 비공개라 만들\u00A0수\u00A0없어요 · 공개로 바꾸면 만들 수 있어요"
}

/** 로그인 없이 만들기 입력 칸 아래 한 줄. [loginPath]가 꺼지면(앱 설정, 또는 사파리에서 이미 로그인한 채) 로그인을 말하지 않는다. */
fun recapGuestHint(loginPath: Boolean) = if (loginPath) "공개 갤로그면 로그인 없이 만들\u00A0수\u00A0있어요" else "공개 갤로그만 만들\u00A0수\u00A0있어요"
val RECAP_GUEST_HINT = recapGuestHint(RECAP_LOGIN_PATH)

/**
 * 손님 입력 화면의 "로그인하고 만들기" 길(글자 버튼·비공개일 때 보조 버튼과 그 아래 줄)을 보일지.
 * "로그인하면 비공개 갤로그도 리캡이 된다"는 실제 확인 전이라(사용자 2026-12-13), 틀렸으면 false 하나로 끈다.
 */
const val RECAP_LOGIN_PATH = true

const val RECAP_GUEST_NOT_FOUND = "갤로그를 찾지 못했어요 · 식별코드가 틀렸거나 탈퇴한 계정이에요"

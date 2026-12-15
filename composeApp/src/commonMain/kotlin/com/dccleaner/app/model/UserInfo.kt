package com.dccleaner.app.model

data class UserInfo(
    val nickname: String,
    val article_num: String,
    val comment_num: String,
    val userId: String = ""
)

/**
 * 글·댓글 수를 실제로 읽었는지(초고속 "계정 전체를 지울 수 있음" 판단용, 화면 표시는 그대로).
 * 못 읽으면 빈 글자이고, 앱이 두 번 못 읽었을 때는 닉네임 없이 "0"을 채운다(pickUserInfo) — 둘 다 모름.
 */
fun UserInfo.countsKnown(): Boolean = nickname.isNotEmpty() && article_num.isNotEmpty() && comment_num.isNotEmpty()

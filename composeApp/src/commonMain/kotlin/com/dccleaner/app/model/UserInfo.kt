package com.dccleaner.app.model

data class UserInfo(
    val nickname: String,
    val article_num: String,
    val comment_num: String,
    val userId: String = ""
)

/**
 * 글·댓글 수를 실제로 읽었는지(초고속 "계정 전체를 지울 수 있음" 판단용). 못 읽으면 빈 글자다.
 */
fun UserInfo.countsKnown(): Boolean = article_num.isNotEmpty() && comment_num.isNotEmpty()

/** 갤로그 첫 화면 제목("게시물(1,234)")에서 개수. 칸 순서로 찾으면 디시가 칸을 하나 끼울 때 비거나 다른 숫자를 읽는다(2026-12-23). */
fun gallogHeadingCount(headings: List<String>, label: String): String =
    headings.firstNotNullOfOrNull { Regex("^$label\\s*\\(?([0-9][0-9,]*)\\)?").find(it.trim())?.groupValues?.get(1) }.orEmpty()

/**
 * 첫 화면에서 못 읽은 글·댓글 수를 이어서 받은 갤러리 목록 페이지의 전체 수로, 그것도 없으면 [shown](같은 계정에서 보이던 값)으로 채운다.
 * 한쪽만 알면 둘 다 모름으로 둔다: 모르는 쪽이 0으로 계산돼 초고속 금액이 적게 나온다.
 */
fun UserInfo.fillCounts(posting: GallListResult?, comment: GallListResult?, shown: UserInfo?): UserInfo {
    fun total(list: GallListResult?) = (list as? GallListResult.Success)?.total?.toString().orEmpty()
    val filled = copy(article_num = article_num.ifEmpty { total(posting) }, comment_num = comment_num.ifEmpty { total(comment) })
    return when {
        filled.countsKnown() -> filled
        shown != null && shown.userId == userId && shown.countsKnown() -> copy(article_num = shown.article_num, comment_num = shown.comment_num)
        else -> copy(article_num = "", comment_num = "")
    }
}

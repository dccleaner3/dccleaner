package com.dccleaner.app.model

data class CollectedPost(
    val postNo: String,
    val postUrl: String? = null,
    val isDccon: Boolean = false,
    val text: String = "",
    val date: String? = null,
    /** 갤로그 목록에 보이는 갤러리 이름. 내 디시 리캡과 삭제 제한 말머리 질문에 쓴다. */
    val galleryName: String? = null,
    /** 디시콘 댓글이면 그 디시콘 그림 주소(src 전체). 리캡의 "가장 많이 쓴 디시콘"에 쓴다. */
    val dcconUrl: String? = null,
    /** 글 줄의 댓글 수(`.comment_num` "[3]", 없으면 0). 댓글 줄은 null. 리캡의 "올해의 글"에 쓴다. */
    val commentCount: Int? = null
)

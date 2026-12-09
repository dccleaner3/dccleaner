package com.dccleaner.app.model

data class CollectedPost(
    val postNo: String,
    val postUrl: String? = null,
    val isDccon: Boolean = false,
    val text: String = "",
    val date: String? = null,
    /** 갤로그 목록에 보이는 갤러리 이름. 내 디시 리캡과 삭제 제한 말머리 질문에 쓴다. */
    val galleryName: String? = null
)

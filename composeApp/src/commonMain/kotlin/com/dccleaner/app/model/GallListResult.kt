package com.dccleaner.app.model

sealed class GallListResult {
    object Blocked : GallListResult()
    object SessionExpired : GallListResult()
    /** [total] = 목록 페이지에 적힌 전체 글(댓글) 수. 자리가 없으면 null. */
    data class Success(val galleries: Map<String, String>, val total: Int? = null) : GallListResult()
}

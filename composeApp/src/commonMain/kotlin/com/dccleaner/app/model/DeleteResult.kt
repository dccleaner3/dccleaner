package com.dccleaner.app.model

sealed class DeleteResult {
    data class Success(val data: Map<String, Any?>) : DeleteResult()
    /**
     * [restricted]: 디시가 삭제 제한 말머리 글이라 확인을 요구해 건너뛰었다.
     * [confirm]: 디시가 삭제 확인을 물었다(캡챠는 통과했다). 빈 응답처럼 디시 답을 모르는 경우는 false.
     */
    data class Excluded(val message: String, val restricted: Boolean = false, val confirm: Boolean = false) : DeleteResult()
    object Failed : DeleteResult()
    object Blocked : DeleteResult()
    data class Error(val message: String) : DeleteResult()
}

package com.dccleaner.app.runtime

/**
 * 오래 걸려 얻은 결과(리캡·갤창랭킹·반고닉 글 찾기)와 방명록 초안을 앱이 꺼져도 남게 두는 곳.
 * 앱은 기기 파일, 아이폰 사파리는 그 사이트의 저장소(localStorage). 서버로 보내지 않는다.
 */
expect object ResultFiles {
    /** 계정마다 따로 두는 이름(아이디는 소문자, 파일 이름에 못 쓰는 글자는 _). */
    fun forAccount(kind: String, userId: String): String
    fun exists(name: String): Boolean
    fun read(name: String): String?
    /** 실패하면 false(결과는 화면에 그대로 있다). */
    fun write(name: String, text: String): Boolean
    fun delete(name: String)
    /** [prefix]로 시작하는 것을 모두 지운다. */
    fun deleteAll(prefix: String)
    /** [prefix]로 시작하는 이름들(쓰다 남은 임시 파일은 빼고). */
    fun list(prefix: String): List<String>
}

package com.dccleaner.app.runtime

/**
 * 오래 걸려 얻은 결과(갤창랭킹·반고닉 글 찾기)와 방명록 초안을 앱이 꺼져도 남게 두는 곳.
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
}

/** 3.2.0에서 뺀 "내 디시 리캡"이 이 기기에 남긴 결과(여러 계정을 합치려고 남겨 둔 것까지)를 지운다. 앱을 켤 때마다 부른다. */
fun deleteOldRecapResults() {
    ResultFiles.deleteAll("recap_")
    ResultFiles.deleteAll("recapkeep_")
}

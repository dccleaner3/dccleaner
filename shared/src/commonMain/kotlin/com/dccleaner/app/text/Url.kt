package com.dccleaner.app.text

/** 주소 글자 풀기(UTF-8, "+"는 띄어쓰기). 틀린 %XX면 예외. */
expect fun urlDecode(text: String): String

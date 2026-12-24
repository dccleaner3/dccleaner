package com.dccleaner.re2kt

/** 앱 화면이 "긴 댓글은 남겨요"를 보일지 정할 때 쓴다. [anchorsAtEnd]는 앱 구역과 글자까지 같게 둬야 해서 따로 연다. */
fun regexLooksAtEnd(regex: String): Boolean = anchorsAtEnd(regex)

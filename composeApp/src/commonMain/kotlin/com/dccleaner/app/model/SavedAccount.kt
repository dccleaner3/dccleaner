package com.dccleaner.app.model

data class SavedAccount(
    val id: String,
    val password: String,
    val nickname: String = ""
)

/** 디시 아이디는 대소문자를 가리지 않는다. 예전 판이 앞뒤 공백째 저장한 것도 같은 계정으로 본다. */
fun SavedAccount.hasSameId(other: String): Boolean = id.trim().equals(other.trim(), ignoreCase = true)

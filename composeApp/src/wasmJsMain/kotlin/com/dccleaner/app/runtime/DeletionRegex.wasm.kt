package com.dccleaner.app.runtime

import com.dccleaner.re2kt.deletionRegexProblem

// 앱 re2j를 코틀린으로 옮긴 판(re2kt)으로 앱과 같은 규칙을 본다.
actual fun deletionRegexProblemCode(text: String): String? = deletionRegexProblem(text)

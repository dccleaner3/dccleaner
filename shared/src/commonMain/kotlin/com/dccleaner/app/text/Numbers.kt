package com.dccleaner.app.text

/** 천 단위 쉼표("12,345"). */
expect fun grouped(value: Long): String

/** 소수 [digits]자리(점은 늘 "."), 반올림. */
expect fun fixed(value: Double, digits: Int): String

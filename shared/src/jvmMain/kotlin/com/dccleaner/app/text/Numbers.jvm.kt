package com.dccleaner.app.text

import java.util.Locale

// 앱이 예전부터 쓰던 형식 그대로(쉼표는 기기 언어 기준).
actual fun grouped(value: Long): String = "%,d".format(value)

actual fun fixed(value: Double, digits: Int): String = String.format(Locale.ROOT, "%.${digits}f", value)

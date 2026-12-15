package com.dccleaner.app.text

import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.round

actual fun grouped(value: Long): String {
    val out = abs(value).toString().reversed().chunked(3).joinToString(",").reversed()
    return if (value < 0) "-$out" else out
}

// 자바 String.format("%.Nf")처럼 가장 짧은 10진 표기에서 반올림(HALF_UP)한다: 1.45 → "1.5".
actual fun fixed(value: Double, digits: Int): String {
    if (value.isNaN() || value.isInfinite()) return value.toString()
    val sign = if (value < 0 || (value == 0.0 && 1 / value < 0)) "-" else ""
    var text = abs(value).toString()
    // shortcut: 지수 표기(아주 크거나 작은 값)는 이진 반올림으로 대신한다, 리캡 값은 퍼센트·평균이라 안 나온다.
    if ('e' in text || 'E' in text) {
        val scale = 10.0.pow(digits)
        text = (round(abs(value) * scale) / scale).toString()
        if ('e' in text || 'E' in text) return sign + text
    }
    val whole = text.substringBefore('.')
    val frac = text.substringAfter('.', "") + "0".repeat(digits + 1)
    val kept = (whole + frac.take(digits)).toCharArray()
    if (frac[digits] >= '5') {
        var i = kept.lastIndex
        while (i >= 0 && kept[i] == '9') kept[i--] = '0'
        if (i >= 0) kept[i] = kept[i] + 1
    }
    var number = kept.concatToString()
    if (frac[digits] >= '5' && kept.all { it == '0' }) number = "1$number"
    val intPart = number.dropLast(digits).ifEmpty { "0" }
    return sign + if (digits == 0) intPart else "$intPart.${number.takeLast(digits)}"
}

package com.dccleaner.re2kt

// java.lang.Character 대신(Wasm에는 없다). 자바와 같은 뜻.

/** Character.codePointAt(CharSequence, int). */
internal fun codePointAt(s: CharSequence, index: Int): Int {
    val c1 = s[index]
    if (c1.isHighSurrogate() && index + 1 < s.length) {
        val c2 = s[index + 1]
        if (c2.isLowSurrogate()) return toCodePoint(c1, c2)
    }
    return c1.code
}

/** Character.codePointBefore(CharSequence, int). */
internal fun codePointBefore(s: CharSequence, index: Int): Int {
    val c2 = s[index - 1]
    if (c2.isLowSurrogate() && index - 2 >= 0) {
        val c1 = s[index - 2]
        if (c1.isHighSurrogate()) return toCodePoint(c1, c2)
    }
    return c2.code
}

private fun toCodePoint(high: Char, low: Char): Int = ((high.code - 0xD800) shl 10) + (low.code - 0xDC00) + 0x10000

/** Character.charCount(int). */
internal fun charCount(codePoint: Int): Int = if (codePoint >= 0x10000) 2 else 1

/** StringBuilder.appendCodePoint(int). */
internal fun StringBuilder.appendCodePoint(codePoint: Int): StringBuilder {
    if (codePoint < 0x10000) return append(codePoint.toChar())
    val v = codePoint - 0x10000
    append((0xD800 + (v ushr 10)).toChar())
    return append((0xDC00 + (v and 0x3FF)).toChar())
}

/** new String(Character.toChars(codePoint)). */
internal fun runeToString(codePoint: Int): String = StringBuilder(2).appendCodePoint(codePoint).toString()

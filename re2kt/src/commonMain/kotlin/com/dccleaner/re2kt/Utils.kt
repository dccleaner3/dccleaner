// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../Utils.java.
package com.dccleaner.re2kt

/** Various constants and helper utilities. */
internal object Utils {
    val EMPTY_INTS: IntArray = IntArray(0)

    // Returns true iff |c| is an ASCII letter or decimal digit.
    fun isalnum(c: Int): Boolean =
        ('0'.code <= c && c <= '9'.code) || ('A'.code <= c && c <= 'Z'.code) || ('a'.code <= c && c <= 'z'.code)

    // If |c| is an ASCII hex digit, returns its value, otherwise -1.
    fun unhex(c: Int): Int {
        if ('0'.code <= c && c <= '9'.code) {
            return c - '0'.code
        }
        if ('a'.code <= c && c <= 'f'.code) {
            return c - 'a'.code + 10
        }
        if ('A'.code <= c && c <= 'F'.code) {
            return c - 'A'.code + 10
        }
        return -1
    }

    private const val METACHARACTERS = "\\.+*?()|[]{}^$"

    // Appends a RE2 literal to |out| for rune |rune|,
    // with regexp metacharacters escaped.
    fun escapeRune(out: StringBuilder, rune: Int) {
        if (Unicode.isPrint(rune)) {
            if (METACHARACTERS.indexOf(rune.toChar()) >= 0) {
                out.append('\\')
            }
            out.appendCodePoint(rune)
            return
        }

        when (rune) {
            '"'.code -> out.append("\\\"")
            '\\'.code -> out.append("\\\\")
            '\t'.code -> out.append("\\t")
            '\n'.code -> out.append("\\n")
            '\r'.code -> out.append("\\r")
            0x08 -> out.append("\\b")
            0x0C -> out.append("\\f")
            else -> {
                val s = rune.toUInt().toString(16) // Integer.toHexString
                if (rune < 0x100) {
                    out.append("\\x")
                    if (s.length == 1) {
                        out.append('0')
                    }
                    out.append(s)
                } else {
                    out.append("\\x{").append(s).append('}')
                }
            }
        }
    }

    // Returns the array of runes in the specified Java UTF-16 string.
    fun stringToRunes(str: String): IntArray {
        val charlen = str.length
        var runelen = 0
        run {
            var c = 0
            while (c < charlen) {
                c += charCount(codePointAt(str, c))
                runelen++
            }
        }
        val runes = IntArray(runelen)
        var r = 0
        var c = 0
        while (c < charlen) {
            val rune = codePointAt(str, c)
            runes[r++] = rune
            c += charCount(rune)
        }
        return runes
    }

    // Returns the Java UTF-16 string containing the single rune |r|.
    // Same as the Java original, which truncates to one char: `new String(Character.toChars((char) r))`.
    fun runeToString(r: Int): String = r.toChar().toString()

    // Returns a new copy of the specified subarray.
    fun subarray(array: IntArray, start: Int, end: Int): IntArray {
        val r = IntArray(end - start)
        for (i in start until end) {
            r[i - start] = array[i]
        }
        return r
    }

    // Returns a new copy of the specified subarray.
    fun subarray(array: ByteArray, start: Int, end: Int): ByteArray {
        val r = ByteArray(end - start)
        for (i in start until end) {
            r[i - start] = array[i]
        }
        return r
    }

    // Returns the index of the first occurrence of array |target| within
    // array |source| after |fromIndex|, or -1 if not found.
    fun indexOf(source: ByteArray, target: ByteArray, fromIndex: Int): Int {
        var fromIndex = fromIndex
        if (fromIndex >= source.size) {
            return if (target.size == 0) source.size else -1
        }
        if (fromIndex < 0) {
            fromIndex = 0
        }
        if (target.size == 0) {
            return fromIndex
        }

        val first = target[0]
        var i = fromIndex
        val max = source.size - target.size
        while (i <= max) {
            // Look for first byte.
            if (source[i] != first) {
                i++
                while (i <= max && source[i] != first) {
                    i++
                }
            }

            // Found first byte, now look at the rest of v2.
            if (i <= max) {
                var j = i + 1
                val end = j + target.size - 1
                var k = 1
                while (j < end && source[j] == target[k]) {
                    j++
                    k++
                }

                if (j == end) {
                    return i // found whole array
                }
            }
            i++
        }
        return -1
    }

    // isWordRune reports whether r is consider a ``word character''
    // during the evaluation of the \b and \B zero-width assertions.
    // These assertions are ASCII-only: the word characters are [A-Za-z0-9_].
    fun isWordRune(r: Int): Boolean =
        ('A'.code <= r && r <= 'Z'.code) || ('a'.code <= r && r <= 'z'.code) || ('0'.code <= r && r <= '9'.code) || r == '_'.code

    //// EMPTY_* flags

    const val EMPTY_BEGIN_LINE = 0x01
    const val EMPTY_END_LINE = 0x02
    const val EMPTY_BEGIN_TEXT = 0x04
    const val EMPTY_END_TEXT = 0x08
    const val EMPTY_WORD_BOUNDARY = 0x10
    const val EMPTY_NO_WORD_BOUNDARY = 0x20
    const val EMPTY_ALL = -1 // (impossible)

    // emptyOpContext returns the zero-width assertions satisfied at the position
    // between the runes r1 and r2, a bitmask of EMPTY_* flags.
    // Passing r1 == -1 indicates that the position is at the beginning of the text.
    // Passing r2 == -1 indicates that the position is at the end of the text.
    fun emptyOpContext(r1: Int, r2: Int): Int {
        var op = 0
        if (r1 < 0) {
            op = op or (EMPTY_BEGIN_TEXT or EMPTY_BEGIN_LINE)
        }
        if (r1 == '\n'.code) {
            op = op or EMPTY_BEGIN_LINE
        }
        if (r2 < 0) {
            op = op or (EMPTY_END_TEXT or EMPTY_END_LINE)
        }
        if (r2 == '\n'.code) {
            op = op or EMPTY_END_LINE
        }
        op = if (isWordRune(r1) != isWordRune(r2)) {
            op or EMPTY_WORD_BOUNDARY
        } else {
            op or EMPTY_NO_WORD_BOUNDARY
        }
        return op
    }
}

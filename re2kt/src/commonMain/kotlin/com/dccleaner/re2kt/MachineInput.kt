// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../MachineInput.java.
// Only the UTF-16 (CharSequence) input is ported; the UTF-8 byte[] input is not used here.
package com.dccleaner.re2kt

/** MachineInput abstracts the input text supplied to the Machine. It provides one-character lookahead. */
internal abstract class MachineInput {

    // Returns the rune at the specified index (UTF-16 char units). Returns the width of the rune in the lower 3 bits,
    // and the rune (Unicode code point) in the high bits. Never negative, except for EOF which is -1 << 3 | 0.
    abstract fun step(pos: Int): Int

    // can we look ahead without losing info?
    abstract fun canCheckPrefix(): Boolean

    // Returns the index relative to |pos| at which |re2.prefix| is found in this input stream, or a negative value
    // if not found.
    abstract fun index(re2: RE2, pos: Int): Int

    // Returns a bitmask of EMPTY_* flags.
    abstract fun context(pos: Int): Int

    // Returns the end position in the same units as step().
    abstract fun endPos(): Int

    // |pos| and |width| are in Java "char" units.
    private class UTF16Input(val str: CharSequence, val start: Int, val end: Int) : MachineInput() {

        override fun step(pos: Int): Int {
            var pos = pos
            pos += start
            if (pos < end) {
                val rune = codePointAt(str, pos)
                return (rune shl 3) or charCount(rune)
            } else {
                return EOF
            }
        }

        override fun canCheckPrefix(): Boolean = true

        override fun index(re2: RE2, pos: Int): Int {
            var pos = pos
            pos += start
            val i = indexOf(str, re2.prefix, pos)
            return if (i < 0) i else i - pos
        }

        override fun context(pos: Int): Int {
            var pos = pos
            pos += start
            val r1 = if (pos > 0 && pos <= str.length) codePointBefore(str, pos) else -1
            val r2 = if (pos < str.length) codePointAt(str, pos) else -1
            return Utils.emptyOpContext(r1, r2)
        }

        override fun endPos(): Int = end

        private fun indexOf(hayStack: CharSequence, needle: String, pos: Int): Int {
            // Java uses String.indexOf / StringBuilder.indexOf here (same result as Kotlin's indexOf).
            if (hayStack is String || hayStack is StringBuilder) {
                return hayStack.indexOf(needle, pos)
            }
            return indexOfFallback(hayStack, needle, pos)
        }

        // Modified version of String#indexOf(String) that allows a CharSequence.
        private fun indexOfFallback(hayStack: CharSequence, needle: String, fromIndex: Int): Int {
            var fromIndex = fromIndex
            if (fromIndex >= hayStack.length) {
                return if (needle.isEmpty()) 0 else -1
            }
            if (fromIndex < 0) {
                fromIndex = 0
            }
            if (needle.isEmpty()) {
                return fromIndex
            }

            val first = needle[0]
            val max = hayStack.length - needle.length

            var i = fromIndex
            while (i <= max) {
                // Look for first character.
                if (hayStack[i] != first) {
                    while (++i <= max && hayStack[i] != first) {
                    }
                }

                // Found first character, now look at the rest of v2
                if (i <= max) {
                    var j = i + 1
                    val end = j + needle.length - 1
                    var k = 1
                    while (j < end && hayStack[j] == needle[k]) {
                        j++
                        k++
                    }

                    if (j == end) {
                        // Found whole string.
                        return i
                    }
                }
                i++
            }
            return -1
        }
    }

    companion object {
        const val EOF = (-1 shl 3)

        fun fromUTF16(s: CharSequence): MachineInput = UTF16Input(s, 0, s.length)

        fun fromUTF16(s: CharSequence, start: Int, end: Int): MachineInput = UTF16Input(s, start, end)
    }
}

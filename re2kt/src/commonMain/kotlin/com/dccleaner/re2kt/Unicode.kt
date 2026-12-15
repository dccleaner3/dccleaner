// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../Unicode.java.
package com.dccleaner.re2kt

/** Utilities for dealing with Unicode better than Java does. */
internal object Unicode {
    // The highest legal rune value.
    const val MAX_RUNE = 0x10FFFF

    // The highest legal ASCII value.
    const val MAX_ASCII = 0x7f

    // The highest legal Latin-1 value.
    const val MAX_LATIN1 = 0xFF

    // Minimum and maximum runes involved in folding.
    const val MIN_FOLD = 0x0041
    const val MAX_FOLD = 0x1044f

    // is32 uses binary search to test whether rune is in the specified
    // slice of 32-bit ranges.
    private fun is32(ranges: Array<IntArray>, r: Int): Boolean {
        // binary search over ranges
        var lo = 0
        var hi = ranges.size
        while (lo < hi) {
            val m = lo + (hi - lo) / 2
            val range = ranges[m] // [lo, hi, stride]
            if (range[0] <= r && r <= range[1]) {
                return ((r - range[0]) % range[2]) == 0
            }
            if (r < range[0]) {
                hi = m
            } else {
                lo = m + 1
            }
        }
        return false
    }

    // is tests whether rune is in the specified table of ranges.
    private fun `is`(ranges: Array<IntArray>, r: Int): Boolean {
        // common case: rune is ASCII or Latin-1, so use linear search.
        if (r <= MAX_LATIN1) {
            for (range in ranges) { // range = [lo, hi, stride]
                if (r > range[1]) {
                    continue
                }
                if (r < range[0]) {
                    return false
                }
                return ((r - range[0]) % range[2]) == 0
            }
            return false
        }
        return ranges.size > 0 && r >= ranges[0][0] && is32(ranges, r)
    }

    // isUpper reports whether the rune is an upper case letter.
    fun isUpper(r: Int): Boolean {
        // See comment in isGraphic.
        if (r <= MAX_LATIN1) {
            return Characters.isUpperCaseLatin1(r)
        }
        return `is`(UnicodeTables.Upper, r)
    }

    // isPrint reports whether the rune is printable (Unicode L/M/N/P/S or ' ').
    fun isPrint(r: Int): Boolean {
        if (r <= MAX_LATIN1) {
            return (r >= 0x20 && r < 0x7F) || (r >= 0xA1 && r != 0xAD)
        }
        return `is`(UnicodeTables.L, r) ||
            `is`(UnicodeTables.M, r) ||
            `is`(UnicodeTables.N, r) ||
            `is`(UnicodeTables.P, r) ||
            `is`(UnicodeTables.S, r)
    }

    // simpleFold iterates over Unicode code points equivalent under
    // the Unicode-defined simple case folding.  Among the code points
    // equivalent to rune (including rune itself), SimpleFold returns the
    // smallest r >= rune if one exists, or else the smallest r >= 0.
    // Derived from Go's unicode.SimpleFold.
    fun simpleFold(r: Int): Int {
        // Consult caseOrbit table for special cases.
        if (r < UnicodeTables.CASE_ORBIT.size && UnicodeTables.CASE_ORBIT[r].code != 0) {
            return UnicodeTables.CASE_ORBIT[r].code
        }

        // No folding specified.  This is a one- or two-element
        // equivalence class containing rune and toLower(rune)
        // and toUpper(rune) if they are different from rune.
        // dccleaner patch (2026-11-22): CASE_ORBIT is RE2J's own (older) Unicode table while Characters uses the
        // platform's (JDK or Android) case mapping. For runes such as U+1C80 (toUpperCase = U+0412, whose own pair is
        // U+0432) the walk never came back to the start rune, so every "for (f = simpleFold(r); f != r; ...)" loop spun
        // forever on a pattern like "(?i)ᲀ". Outside CASE_ORBIT, fold only within an exact two-rune pair whose
        // partner is also outside CASE_ORBIT; otherwise the rune folds to itself. Every walk then ends, on any platform.
        val p = casePartner(r)
        if (p != r && !inCaseOrbit(p) && casePartner(p) == r) {
            return p
        }
        return r
    }

    private fun casePartner(r: Int): Int {
        val l = Characters.toLowerCase(r)
        return if (l != r) l else Characters.toUpperCase(r)
    }

    private fun inCaseOrbit(r: Int): Boolean =
        r < UnicodeTables.CASE_ORBIT.size && UnicodeTables.CASE_ORBIT[r].code != 0

    // equalsIgnoreCase performs case-insensitive equality comparison
    // on the given runes |r1| and |r2|, with special consideration
    // for the likely scenario where both runes are ASCII characters.
    // If non-ASCII, Unicode case folding will be performed on |r1|
    // to compare it to |r2|.
    // -1 is interpreted as the end-of-file mark.
    fun equalsIgnoreCase(r1: Int, r2: Int): Boolean {
        var r1 = r1
        var r2 = r2
        // Runes already match, or one of them is EOF
        if (r1 < 0 || r2 < 0 || r1 == r2) {
            return true
        }

        // Fast path for the common case where both runes are ASCII characters.
        // Coerces both runes to lowercase if applicable.
        if (r1 <= MAX_ASCII && r2 <= MAX_ASCII) {
            if ('A'.code <= r1 && r1 <= 'Z'.code) {
                r1 = r1 or 0x20
            }

            if ('A'.code <= r2 && r2 <= 'Z'.code) {
                r2 = r2 or 0x20
            }

            return r1 == r2
        }

        // Fall back to full Unicode case folding otherwise.
        // Invariant: r1 must be non-negative
        var r = simpleFold(r1)
        while (r != r1) {
            if (r == r2) {
                return true
            }
            r = simpleFold(r)
        }

        return false
    }
}

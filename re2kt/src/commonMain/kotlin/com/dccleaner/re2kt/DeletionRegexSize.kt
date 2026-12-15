// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../DeletionRegexSize.java.
// dccleaner patch: added file.
package com.dccleaner.re2kt

/**
 * Size of the regex the compiler would expand, counted on the parse tree (repeats are not expanded yet, so nested
 * repeats are counted in microseconds). Counting characters of the pattern text instead was fooled by forms like
 * `a{500}(?i){166}` or `[[:alpha:][]...]` (2026-11-22 review, runner out of memory).
 */
public object DeletionRegexSize {
    private const val CAP = 1_000_000_000L

    /** @throws PatternSyntaxException if the pattern is not valid RE2 syntax. */
    public fun of(pattern: String): Long = size(Parser.parse(pattern, RE2.PERL))

    private fun size(re: Regexp): Long {
        var size: Long = if (re.op == Regexp.Op.LITERAL && re.runes != null) maxOf(1, re.runes!!.size).toLong() else 1L
        val subs = re.subs
        if (subs != null) {
            for (sub in subs) {
                size = minOf(CAP, size + size(sub!!))
            }
        }
        if (re.op == Regexp.Op.REPEAT) {
            size = minOf(CAP, size * maxOf(1, maxOf(re.min, re.max)) + 1)
        }
        return size
    }
}

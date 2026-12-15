// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../Pattern.java.
// Only compile/matcher are ported (no split, quote, byte[] input, serialization, named groups).
package com.dccleaner.re2kt

/** A compiled representation of an RE2 regular expression, mimicking the java.util.regex.Pattern API. */
class Pattern internal constructor(
    // The pattern string at construction time.
    private val pattern: String,
    // The flags at construction time.
    private val flags: Int,
    // The compiled RE2 regexp.
    private val re2: RE2
) {
    /** Releases memory used by internal caches associated with this pattern. */
    fun reset() {
        re2.reset()
    }

    /** Returns the flags used in the constructor. */
    fun flags(): Int = flags

    /** Returns the pattern used in the constructor. */
    fun pattern(): String = pattern

    internal fun re2(): RE2 = re2

    /** Matches a string against a regular expression. */
    fun matches(input: String): Boolean = this.matcher(input).matches()

    /** Creates a new Matcher matching the pattern against the input. */
    fun matcher(input: CharSequence): Matcher = Matcher(this, input)

    override fun toString(): String = pattern

    /** Returns the program size of this pattern. */
    fun programSize(): Int = re2.numberOfInstructions()

    /** Returns the number of capturing groups in this pattern. */
    fun groupCount(): Int = re2.numberOfCapturingGroups()

    override fun equals(other: Any?): Boolean {
        if (this === other) {
            return true
        }
        if (other == null || other !is Pattern) {
            return false
        }
        return flags == other.flags && pattern == other.pattern
    }

    override fun hashCode(): Int {
        var result = pattern.hashCode()
        result = 31 * result + flags
        return result
    }

    companion object {
        /** Flag: case insensitive matching. */
        const val CASE_INSENSITIVE = 1

        /** Flag: dot (.) matches all characters, including newline. */
        const val DOTALL = 2

        /** Flag: multiline matching: ^ and $ match at beginning and end of line, not just beginning and end of input. */
        const val MULTILINE = 4

        /** Flag: Unicode groups (e.g. \p{Greek}) will be syntax errors. */
        const val DISABLE_UNICODE_GROUPS = 8

        /** Flag: matches longest possible string. */
        const val LONGEST_MATCH = 16

        /** Creates and returns a new Pattern corresponding to compiling regex with the default flags (0). */
        fun compile(regex: String): Pattern = compile(regex, regex, 0)

        /** Creates and returns a new Pattern corresponding to compiling regex with the given flags. */
        fun compile(regex: String, flags: Int): Pattern {
            var flregex = regex
            if ((flags and CASE_INSENSITIVE) != 0) {
                flregex = "(?i)$flregex"
            }
            if ((flags and DOTALL) != 0) {
                flregex = "(?s)$flregex"
            }
            if ((flags and MULTILINE) != 0) {
                flregex = "(?m)$flregex"
            }
            if ((flags and (MULTILINE or DOTALL or CASE_INSENSITIVE or DISABLE_UNICODE_GROUPS or LONGEST_MATCH).inv()) != 0) {
                throw IllegalArgumentException(
                    "Flags should only be a combination " +
                        "of MULTILINE, DOTALL, CASE_INSENSITIVE, DISABLE_UNICODE_GROUPS, LONGEST_MATCH"
                )
            }
            return compile(flregex, regex, flags)
        }

        private fun compile(flregex: String, regex: String, flags: Int): Pattern {
            var re2Flags = RE2.PERL
            if ((flags and DISABLE_UNICODE_GROUPS) != 0) {
                re2Flags = re2Flags and RE2.UNICODE_GROUPS.inv()
            }
            return Pattern(regex, flags, RE2.compileImpl(flregex, re2Flags, (flags and LONGEST_MATCH) != 0))
        }

        /** Matches a string against a regular expression. */
        fun matches(regex: String, input: CharSequence): Boolean = compile(regex).matcher(input).matches()
    }
}

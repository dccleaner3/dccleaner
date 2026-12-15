// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../Matcher.java.
// Only the CharSequence matching API is ported (no named groups, replace, byte[] input).
package com.dccleaner.re2kt

/** A stateful iterator that interprets a regex [Pattern] on a specific input. */
class Matcher private constructor(
    // The pattern being matched.
    private val pattern: Pattern
) {
    private val re2: RE2 = pattern.re2()

    // The number of submatches (groups) in the pattern.
    private val groupCount: Int = re2.numberOfCapturingGroups()

    // The group indexes, in [start, end) pairs.  Zeroth pair is overall match.
    private val groups: IntArray = IntArray(2 + 2 * groupCount)

    // The number of instructions in the pattern.
    private val numberOfInstructions: Int = re2.numberOfInstructions()

    private var matcherInput: MatcherInput? = null

    // The input length in UTF16 codes.
    private var inputLength = 0

    // The append position: where the next append should start.
    private var appendPos = 0

    // Is there a current match?
    private var hasMatch = false

    // Have we found the submatches (groups) of the current match? group[0], group[1] are set regardless.
    private var hasGroups = false

    // The anchor flag to use when repeating the match to find subgroups.
    private var anchorFlag = 0

    internal constructor(pattern: Pattern, input: CharSequence) : this(pattern) {
        reset(input)
    }

    /** Returns the Pattern associated with this Matcher. */
    fun pattern(): Pattern = pattern

    /** Resets the Matcher, rewinding input and discarding any match information. */
    fun reset(): Matcher {
        inputLength = matcherInput!!.length()
        appendPos = 0
        hasMatch = false
        hasGroups = false
        return this
    }

    /** Resets the Matcher and changes the input. */
    fun reset(input: CharSequence): Matcher = reset(MatcherInput.utf16(input))

    private fun reset(input: MatcherInput): Matcher {
        matcherInput = input
        reset()
        return this
    }

    /** Returns the start position of the most recent match. */
    fun start(): Int = start(0)

    /** Returns the end position of the most recent match. */
    fun end(): Int = end(0)

    /** Returns the start position of a subgroup of the most recent match. */
    fun start(group: Int): Int {
        loadGroup(group)
        return groups[2 * group]
    }

    /** Returns the end position of a subgroup of the most recent match. */
    fun end(group: Int): Int {
        loadGroup(group)
        return groups[2 * group + 1]
    }

    /** Returns the program size of this pattern. */
    fun programSize(): Int = numberOfInstructions

    /** Returns the most recent match, or throws if there was none. */
    fun group(): String? = group(0)

    /** Returns the subgroup of the most recent match, or null if the group was not matched. */
    fun group(group: Int): String? {
        val start = start(group)
        val end = end(group)
        if (start < 0 && end < 0) {
            // Means the subpattern didn't get matched at all.
            return null
        }
        return substring(start, end)
    }

    /** Returns the number of subgroups in this pattern. */
    fun groupCount(): Int = groupCount

    // Helper: finds subgroup information if needed for group.
    private fun loadGroup(group: Int) {
        if (group < 0 || group > groupCount) {
            throw IndexOutOfBoundsException("Group index out of bounds: $group")
        }
        if (!hasMatch) {
            throw IllegalStateException("perhaps no match attempted")
        }
        if (group == 0 || hasGroups) {
            return
        }

        // Include the character after the matched text (if there is one). See Matcher.java.
        var end = groups[1] + 1
        if (end > inputLength) {
            end = inputLength
        }

        val ok = re2.match(matcherInput!!, groups[0], end, anchorFlag, groups, 1 + groupCount)
        // Must match - hasMatch says that the last call with these parameters worked just fine.
        if (!ok) {
            throw IllegalStateException("inconsistency in matching group data")
        }
        hasGroups = true
    }

    /** Matches the entire input against the pattern (anchored start and end). */
    fun matches(): Boolean = genMatch(0, RE2.ANCHOR_BOTH)

    /** Matches the beginning of input against the pattern (anchored start). */
    fun lookingAt(): Boolean = genMatch(0, RE2.ANCHOR_START)

    /** Matches the input against the pattern (unanchored), starting after the previous match. */
    fun find(): Boolean {
        var start = 0
        if (hasMatch) {
            start = groups[1]
            if (groups[0] == groups[1]) { // empty match - nudge forward
                start++
            }
        }
        return genMatch(start, RE2.UNANCHORED)
    }

    /** Matches the input against the pattern (unanchored), starting at a specified position. */
    fun find(start: Int): Boolean {
        if (start < 0 || start > inputLength) {
            throw IndexOutOfBoundsException("start index out of bounds: $start")
        }
        reset()
        return genMatch(start, 0)
    }

    // Helper: does match starting at start, with RE2 anchor flag.
    private fun genMatch(startByte: Int, anchor: Int): Boolean {
        val ok = re2.match(matcherInput!!, startByte, inputLength, anchor, groups, 1)
        if (!ok) {
            return false
        }
        hasMatch = true
        hasGroups = false
        anchorFlag = anchor

        return true
    }

    internal fun substring(start: Int, end: Int): String =
        matcherInput!!.asCharSequence().subSequence(start, end).toString()

    internal fun inputLength(): Int = inputLength
}

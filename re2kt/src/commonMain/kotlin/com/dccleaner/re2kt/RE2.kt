// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../RE2.java.
// Only compile and the CharSequence match path are ported (no replace/find-all/UTF-8 helpers).
package com.dccleaner.re2kt

internal class RE2 private constructor(
    val expr: String, // as passed to Compile
    val prog: Prog, // compiled program
    val numSubexp: Int,
    var longest: Boolean
) {
    val cond: Int = prog.startCond() // EMPTY_* bitmask: empty-width conditions required at start of match

    var prefix: String = "" // required UTF-16 prefix in unanchored matches (Java: null until compileImpl sets it)
    var prefixComplete = false // true iff prefix is the entire regexp
    var prefixRune = 0 // first rune in prefix

    // Cache of machines for running regexp. Java uses a Treiber stack (AtomicReference); single-threaded here.
    private var pooled: Machine? = null

    fun numberOfCapturingGroups(): Int = numSubexp

    fun numberOfInstructions(): Int = prog.numInst()

    // get() returns a machine to use for matching |this|.  It uses |this|'s machine cache if possible.
    fun get(): Machine? {
        // Pop a machine off the stack if available.
        val head = pooled
        if (head != null) {
            pooled = head.next
        }
        return head
    }

    // Clears the memory associated with this machine.
    fun reset() {
        pooled = null
    }

    // put() returns a machine to |this|'s machine cache.
    fun put(m: Machine, isNew: Boolean) {
        var m = m
        val head = pooled
        if (!isNew && head != null) {
            m = Machine(m)
        }
        if (m.next !== head) {
            m.next = head
        }
        pooled = m
    }

    override fun toString(): String = expr

    // doExecute() finds the leftmost match in the input and returns the position of its subexpressions.
    private fun doExecute(`in`: MachineInput, pos: Int, anchor: Int, ncap: Int): IntArray? {
        var m = get()
        // The Treiber stack cannot reuse nodes, unless the node to be reused has only ever been at
        // the bottom of the stack (i.e., next == null).
        var isNew = false
        if (m == null) {
            m = Machine(this)
            isNew = true
        } else if (m.next != null) {
            m = Machine(m)
            isNew = true
        }

        m.init(ncap)
        val cap = if (m.match(`in`, pos, anchor)) m.submatches() else null
        put(m, isNew)
        return cap
    }

    /** Returns true iff this regexp matches the string [s]. */
    fun match(s: CharSequence): Boolean = doExecute(MachineInput.fromUTF16(s), 0, UNANCHORED, 0) != null

    fun match(input: CharSequence, start: Int, end: Int, anchor: Int, group: IntArray?, ngroup: Int): Boolean =
        match(MatcherInput.utf16(input), start, end, anchor, group, ngroup)

    /**
     * Matches the regular expression against input starting at position start and ending at position end, with the
     * given anchoring. Records the submatch boundaries in group, which is [start, end) pairs of offsets.
     */
    fun match(input: MatcherInput, start: Int, end: Int, anchor: Int, group: IntArray?, ngroup: Int): Boolean {
        if (start > end) {
            return false
        }
        val machineInput = MachineInput.fromUTF16(input.asCharSequence(), 0, end)
        val groupMatch = doExecute(machineInput, start, anchor, 2 * ngroup) ?: return false

        if (group != null) {
            groupMatch.copyInto(group, 0, 0, groupMatch.size)
        }
        return true
    }

    companion object {
        //// Parser flags.

        // Fold case during matching (case-insensitive).
        const val FOLD_CASE = 0x01

        // Treat pattern as a literal string instead of a regexp.
        const val LITERAL = 0x02

        // Allow character classes like [^a-z] and [[:space:]] to match newline.
        const val CLASS_NL = 0x04

        // Allow '.' to match newline.
        const val DOT_NL = 0x08

        // Treat ^ and $ as only matching at beginning and end of text, not around embedded newlines.
        const val ONE_LINE = 0x10

        // Make repetition operators default to non-greedy.
        const val NON_GREEDY = 0x20

        // allow Perl extensions
        const val PERL_X = 0x40

        // Allow \p{Han}, \P{Han} for Unicode group and negation.
        const val UNICODE_GROUPS = 0x80

        // Regexp END_TEXT was $, not \z.  Internal use only.
        const val WAS_DOLLAR = 0x100

        const val MATCH_NL = CLASS_NL or DOT_NL

        // As close to Perl as possible.
        const val PERL = CLASS_NL or ONE_LINE or PERL_X or UNICODE_GROUPS

        // POSIX syntax.
        const val POSIX = 0

        //// Anchors
        const val UNANCHORED = 0
        const val ANCHOR_START = 1
        const val ANCHOR_BOTH = 2

        fun compile(expr: String): RE2 = compileImpl(expr, PERL, false)

        fun compilePOSIX(expr: String): RE2 = compileImpl(expr, POSIX, true)

        /** @throws PatternSyntaxException */
        fun compileImpl(expr: String, mode: Int, longest: Boolean): RE2 {
            var re = Parser.parse(expr, mode)
            val maxCap = re.maxCap() // (may shrink during simplify)
            re = Simplify.simplify(re)
            val prog = Compiler.compileRegexp(re)
            val re2 = RE2(expr, prog, maxCap, longest)
            val prefixBuilder = StringBuilder()
            re2.prefixComplete = prog.prefix(prefixBuilder)
            re2.prefix = prefixBuilder.toString()
            if (re2.prefix.isNotEmpty()) {
                re2.prefixRune = codePointAt(re2.prefix, 0)
            }
            return re2
        }

        /** Returns true iff textual regular expression [pattern] matches string [s]. */
        fun match(pattern: String, s: CharSequence): Boolean = compile(pattern).match(s)
    }
}

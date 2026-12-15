// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../Parser.java.
package com.dccleaner.re2kt

/**
 * A parser of regular expression patterns.
 *
 * The only public entry point is [parse].
 * Java `==` on Regexp objects is identity: written `===` here because Regexp overrides equals.
 */
internal class Parser(private val wholeRegexp: String, flags: Int) {
    // Flags control the behavior of the parser and record information about
    // regexp context.
    private var flags: Int = flags // parse mode flags

    // Stack of parsed expressions.
    private val stack = ArrayList<Regexp>()
    private var free: Regexp? = null
    private var numCap = 0 // number of capturing groups seen
    private val namedGroups = HashMap<String, Int>()

    // Allocate a Regexp, from the free list if possible.
    private fun newRegexp(op: Regexp.Op): Regexp {
        val re = free
        if (re != null && re.subs != null && re.subs!!.size > 0) {
            free = re.subs!![0]
            re.reinit()
            re.op = op
            return re
        }
        return Regexp(op)
    }

    private fun reuse(re: Regexp) {
        if (re.subs != null && re.subs!!.size > 0) {
            re.subs!![0] = free
        }
        free = re
    }

    // Parse stack manipulation.

    private fun pop(): Regexp = stack.removeAt(stack.size - 1)

    private fun popToPseudo(): Array<Regexp?> {
        val n = stack.size
        var i = n
        while (i > 0 && !stack[i - 1].op.isPseudo()) {
            i--
        }
        val r = arrayOfNulls<Regexp>(n - i)
        for (k in i until n) {
            r[k - i] = stack[k]
        }
        stack.subList(i, n).clear() // removeRange(i, n)
        return r
    }

    // push pushes the regexp re onto the parse stack and returns the regexp.
    // Returns null for a CHAR_CLASS that can be merged with the top-of-stack.
    private fun push(re: Regexp): Regexp? {
        if (re.op == Regexp.Op.CHAR_CLASS && re.runes!!.size == 2 && re.runes!![0] == re.runes!![1]) {
            // Collapse range [x-x] -> single rune x.
            if (maybeConcat(re.runes!![0], flags and RE2.FOLD_CASE.inv())) {
                return null
            }
            re.op = Regexp.Op.LITERAL
            re.runes = intArrayOf(re.runes!![0])
            re.flags = flags and RE2.FOLD_CASE.inv()
        } else if ((re.op == Regexp.Op.CHAR_CLASS &&
                re.runes!!.size == 4 &&
                re.runes!![0] == re.runes!![1] &&
                re.runes!![2] == re.runes!![3] &&
                Unicode.simpleFold(re.runes!![0]) == re.runes!![2] &&
                Unicode.simpleFold(re.runes!![2]) == re.runes!![0]) ||
            (re.op == Regexp.Op.CHAR_CLASS &&
                re.runes!!.size == 2 &&
                re.runes!![0] + 1 == re.runes!![1] &&
                Unicode.simpleFold(re.runes!![0]) == re.runes!![1] &&
                Unicode.simpleFold(re.runes!![1]) == re.runes!![0])
        ) {
            // Case-insensitive rune like [Aa] or [Δδ].
            if (maybeConcat(re.runes!![0], flags or RE2.FOLD_CASE)) {
                return null
            }

            // Rewrite as (case-insensitive) literal.
            re.op = Regexp.Op.LITERAL
            re.runes = intArrayOf(re.runes!![0])
            re.flags = flags or RE2.FOLD_CASE
        } else {
            // Incremental concatenation.
            maybeConcat(-1, 0)
        }

        stack.add(re)
        return re
    }

    // maybeConcat implements incremental concatenation
    // of literal runes into string nodes.  The parser calls this
    // before each push, so only the top fragment of the stack
    // might need processing.  Since this is called before a push,
    // the topmost literal is no longer subject to operators like *
    // (Otherwise ab* would turn into (ab)*.)
    // If (r >= 0 and there's a node left over, maybeConcat uses it
    // to push r with the given flags.
    // maybeConcat reports whether r was pushed.
    private fun maybeConcat(r: Int, flags: Int): Boolean {
        val n = stack.size
        if (n < 2) {
            return false
        }
        val re1 = stack[n - 1]
        val re2 = stack[n - 2]
        if (re1.op != Regexp.Op.LITERAL ||
            re2.op != Regexp.Op.LITERAL ||
            (re1.flags and RE2.FOLD_CASE) != (re2.flags and RE2.FOLD_CASE)
        ) {
            return false
        }

        // Push re1 into re2.
        re2.runes = concatRunes(re2.runes!!, re1.runes!!)

        // Reuse re1 if possible.
        if (r >= 0) {
            re1.runes = intArrayOf(r)
            re1.flags = flags
            return true
        }

        pop()
        reuse(re1)
        return false // did not push r
    }

    // newLiteral returns a new LITERAL Regexp with the given flags
    private fun newLiteral(r: Int, flags: Int): Regexp {
        var r = r
        val re = newRegexp(Regexp.Op.LITERAL)
        re.flags = flags
        if ((flags and RE2.FOLD_CASE) != 0) {
            r = minFoldRune(r)
        }
        re.runes = intArrayOf(r)
        return re
    }

    // literal pushes a literal regexp for the rune r on the stack
    // and returns that regexp.
    private fun literal(r: Int) {
        push(newLiteral(r, flags))
    }

    // op pushes a regexp with the given op onto the stack
    // and returns that regexp.
    private fun op(op: Regexp.Op): Regexp? {
        val re = newRegexp(op)
        re.flags = flags
        return push(re)
    }

    // repeat replaces the top stack element with itself repeated according to
    // op, min, max.  beforePos is the start position of the repetition operator.
    // Pre: t is positioned after the initial repetition operator.
    // Post: t advances past an optional perl-mode '?', or stays put.
    //       Or, it fails with PatternSyntaxException.
    private fun repeat(op: Regexp.Op, min: Int, max: Int, beforePos: Int, t: StringIterator, lastRepeatPos: Int) {
        var flags = this.flags
        if ((flags and RE2.PERL_X) != 0) {
            if (t.more() && t.lookingAt('?')) {
                t.skip(1) // '?'
                flags = flags xor RE2.NON_GREEDY
            }
            if (lastRepeatPos != -1) {
                // In Perl it is not allowed to stack repetition operators:
                // a** is a syntax error, not a doubled star, and a++ means
                // something else entirely, which we don't support!
                throw PatternSyntaxException(ERR_INVALID_REPEAT_OP, t.from(lastRepeatPos))
            }
        }
        val n = stack.size
        if (n == 0) {
            throw PatternSyntaxException(ERR_MISSING_REPEAT_ARGUMENT, t.from(beforePos))
        }
        val sub = stack[n - 1]
        if (sub.op.isPseudo()) {
            throw PatternSyntaxException(ERR_MISSING_REPEAT_ARGUMENT, t.from(beforePos))
        }
        val re = newRegexp(op)
        re.min = min
        re.max = max
        re.flags = flags
        re.subs = arrayOf<Regexp?>(sub)
        stack[n - 1] = re
    }

    // concat replaces the top of the stack (above the topmost '|' or '(') with
    // its concatenation.
    private fun concat(): Regexp? {
        maybeConcat(-1, 0)

        // Scan down to find pseudo-operator | or (.
        val subs = popToPseudo()

        // Empty concatenation is special case.
        if (subs.size == 0) {
            return push(newRegexp(Regexp.Op.EMPTY_MATCH))
        }

        return push(collapse(subs, Regexp.Op.CONCAT))
    }

    // alternate replaces the top of the stack (above the topmost '(') with its
    // alternation.
    private fun alternate(): Regexp? {
        // Scan down to find pseudo-operator (.
        // There are no | above (.
        val subs = popToPseudo()

        // Make sure top class is clean.
        // All the others already are (see swapVerticalBar).
        if (subs.size > 0) {
            cleanAlt(subs[subs.size - 1]!!)
        }

        // Empty alternate is special case
        // (shouldn't happen but easy to handle).
        if (subs.size == 0) {
            return push(newRegexp(Regexp.Op.NO_MATCH))
        }

        return push(collapse(subs, Regexp.Op.ALTERNATE))
    }

    // cleanAlt cleans re for eventual inclusion in an alternation.
    private fun cleanAlt(re: Regexp) {
        if (re.op == Regexp.Op.CHAR_CLASS) {
            re.runes = CharClass(re.runes!!).cleanClass().toArray()
            if (re.runes!!.size == 2 && re.runes!![0] == 0 && re.runes!![1] == Unicode.MAX_RUNE) {
                re.runes = null
                re.op = Regexp.Op.ANY_CHAR
            } else if (re.runes!!.size == 4 &&
                re.runes!![0] == 0 &&
                re.runes!![1] == '\n'.code - 1 &&
                re.runes!![2] == '\n'.code + 1 &&
                re.runes!![3] == Unicode.MAX_RUNE
            ) {
                re.runes = null
                re.op = Regexp.Op.ANY_CHAR_NOT_NL
            }
        }
    }

    // collapse returns the result of applying op to subs[start:end].
    // If (sub contains op nodes, they all get hoisted up
    // so that there is never a concat of a concat or an
    // alternate of an alternate.
    private fun collapse(subs: Array<Regexp?>, op: Regexp.Op): Regexp {
        if (subs.size == 1) {
            return subs[0]!!
        }
        // Concatenate subs iff op is same.
        // Compute length in first pass.
        var len = 0
        for (sub in subs) {
            len += if (sub!!.op == op) sub.subs!!.size else 1
        }
        val newsubs = arrayOfNulls<Regexp>(len)
        var i = 0
        for (sub in subs) {
            if (sub!!.op == op) {
                sub.subs!!.copyInto(newsubs, i, 0, sub.subs!!.size)
                i += sub.subs!!.size
                reuse(sub)
            } else {
                newsubs[i++] = sub
            }
        }
        var re = newRegexp(op)
        re.subs = newsubs

        if (op == Regexp.Op.ALTERNATE) {
            re.subs = factor(re.subs!!, re.flags)
            if (re.subs!!.size == 1) {
                val old = re
                re = re.subs!![0]!!
                reuse(old)
            }
        }
        return re
    }

    // factor factors common prefixes from the alternation list sub.  It
    // returns a replacement list that reuses the same storage and frees
    // (passes to p.reuse) any removed *Regexps.
    //
    // For example,
    //     ABC|ABD|AEF|BCX|BCY
    // simplifies by literal prefix extraction to
    //     A(B(C|D)|EF)|BC(X|Y)
    // which simplifies by character class introduction to
    //     A(B[CD]|EF)|BC[XY]
    //
    // Go    Java/Kotlin
    // sub   (array, s, lensub)
    // out   (array, 0, lenout)   // (always a prefix of |array|)
    @Suppress("UNUSED_PARAMETER")
    private fun factor(array: Array<Regexp?>, flags: Int): Array<Regexp?> {
        if (array.size < 2) {
            return array
        }

        var s = 0 // offset of first |sub| within array.
        var lensub = array.size // = len(sub)
        var lenout = 0 // = len(out)

        // Round 1: Factor out common literal prefixes.
        // Note: (str, strlen) and (istr, istrlen) are like Go slices
        // onto a prefix of some Regexp's runes array (hence offset=0).
        var str: IntArray? = null
        var strlen = 0
        var strflags = 0
        var start = 0
        for (i in 0..lensub) {
            // Invariant: the Regexps that were in sub[0:start] have been
            // used or marked for reuse, and the slice space has been reused
            // for out (len <= start).
            //
            // Invariant: sub[start:i] consists of regexps that all begin
            // with str as modified by strflags.
            var istr: IntArray? = null
            var istrlen = 0
            var iflags = 0
            if (i < lensub) {
                // NB, we inlined Go's leadingString() since Java has no pair return.
                var re = array[s + i]!!
                if (re.op == Regexp.Op.CONCAT && re.subs!!.size > 0) {
                    re = re.subs!![0]!!
                }
                if (re.op == Regexp.Op.LITERAL) {
                    istr = re.runes
                    istrlen = re.runes!!.size
                    iflags = re.flags and RE2.FOLD_CASE
                }
                // istr is the leading literal string that re begins with.
                // The string refers to storage in re or its children.

                if (iflags == strflags) {
                    var same = 0
                    while (same < strlen && same < istrlen && str!![same] == istr!![same]) {
                        same++
                    }
                    if (same > 0) {
                        // Matches at least one rune in current range.
                        // Keep going around.
                        strlen = same
                        continue
                    }
                }
            }

            // Found end of a run with common leading literal string:
            // sub[start:i] all begin with str[0:strlen], but sub[i]
            // does not even begin with str[0].
            //
            // Factor out common string and append factored expression to out.
            if (i == start) {
                // Nothing to do - run of length 0.
            } else if (i == start + 1) {
                // Just one: don't bother factoring.
                array[lenout++] = array[s + start]
            } else {
                // Construct factored form: prefix(suffix1|suffix2|...)
                val prefix = newRegexp(Regexp.Op.LITERAL)
                prefix.flags = strflags
                prefix.runes = Utils.subarray(str!!, 0, strlen)

                for (j in start until i) {
                    array[s + j] = removeLeadingString(array[s + j]!!, strlen)
                }
                // Recurse.
                val suffix = collapse(subarray(array, s + start, s + i), Regexp.Op.ALTERNATE)
                val re = newRegexp(Regexp.Op.CONCAT)
                re.subs = arrayOf<Regexp?>(prefix, suffix)
                array[lenout++] = re
            }

            // Prepare for next iteration.
            start = i
            str = istr
            strlen = istrlen
            strflags = iflags
        }
        // In Go: sub = out
        lensub = lenout
        s = 0

        // Round 2: Factor out common complex prefixes,
        // just the first piece of each concatenation,
        // whatever it is.  This is good enough a lot of the time.
        start = 0
        lenout = 0
        var first: Regexp? = null
        for (i in 0..lensub) {
            // Invariant: the Regexps that were in sub[0:start] have been
            // used or marked for reuse, and the slice space has been reused
            // for out (lenout <= start).
            //
            // Invariant: sub[start:i] consists of regexps that all begin with
            // ifirst.
            var ifirst: Regexp? = null
            if (i < lensub) {
                ifirst = leadingRegexp(array[s + i]!!)
                if (first != null &&
                    first.equals(ifirst) &&
                    (isCharClass(first) ||
                        (first.op == Regexp.Op.REPEAT &&
                            first.min == first.max &&
                            isCharClass(first.subs!![0]!!)))
                ) {
                    continue
                }
            }

            // Found end of a run with common leading regexp:
            // sub[start:i] all begin with first but sub[i] does not.
            //
            // Factor out common regexp and append factored expression to out.
            if (i == start) {
                // Nothing to do - run of length 0.
            } else if (i == start + 1) {
                // Just one: don't bother factoring.
                array[lenout++] = array[s + start]
            } else {
                // Construct factored form: prefix(suffix1|suffix2|...)
                val prefix = first
                for (j in start until i) {
                    val reuse = j != start // prefix came from sub[start]
                    array[s + j] = removeLeadingRegexp(array[s + j]!!, reuse)
                }
                // recurse
                val suffix = collapse(subarray(array, s + start, s + i), Regexp.Op.ALTERNATE)
                val re = newRegexp(Regexp.Op.CONCAT)
                re.subs = arrayOf(prefix, suffix)
                array[lenout++] = re
            }

            // Prepare for next iteration.
            start = i
            first = ifirst
        }
        // In Go: sub = out
        lensub = lenout
        s = 0

        // Round 3: Collapse runs of single literals into character classes.
        start = 0
        lenout = 0
        for (i in 0..lensub) {
            // Invariant: the Regexps that were in sub[0:start] have been
            // used or marked for reuse, and the slice space has been reused
            // for out (lenout <= start).
            //
            // Invariant: sub[start:i] consists of regexps that are either
            // literal runes or character classes.
            if (i < lensub && isCharClass(array[s + i]!!)) {
                continue
            }

            // sub[i] is not a char or char class;
            // emit char class for sub[start:i]...
            if (i == start) {
                // Nothing to do - run of length 0.
            } else if (i == start + 1) {
                array[lenout++] = array[s + start]
            } else {
                // Make new char class.
                // Start with most complex regexp in sub[start].
                var max = start
                for (j in start + 1 until i) {
                    val subMax = array[s + max]!!
                    val subJ = array[s + j]!!
                    if (subMax.op.ordinal < subJ.op.ordinal ||
                        (subMax.op == subJ.op &&
                            (subMax.runes?.size ?: 0) < (subJ.runes?.size ?: 0))
                    ) {
                        max = j
                    }
                }
                // swap sub[start], sub[max].
                val tmp = array[s + start]
                array[s + start] = array[s + max]
                array[s + max] = tmp

                for (j in start + 1 until i) {
                    mergeCharClass(array[s + start]!!, array[s + j]!!)
                    reuse(array[s + j]!!)
                }
                cleanAlt(array[s + start]!!)
                array[lenout++] = array[s + start]
            }

            // ... and then emit sub[i].
            if (i < lensub) {
                array[lenout++] = array[s + i]
            }
            start = i + 1
        }
        // In Go: sub = out
        lensub = lenout
        s = 0

        // Round 4: Collapse runs of empty matches into a single empty match.
        start = 0
        lenout = 0
        for (i in 0 until lensub) {
            if (i + 1 < lensub &&
                array[s + i]!!.op == Regexp.Op.EMPTY_MATCH &&
                array[s + i + 1]!!.op == Regexp.Op.EMPTY_MATCH
            ) {
                continue
            }
            array[lenout++] = array[s + i]
        }
        // In Go: sub = out
        lensub = lenout
        s = 0

        return subarray(array, s, lensub)
    }

    // removeLeadingString removes the first n leading runes
    // from the beginning of re.  It returns the replacement for re.
    private fun removeLeadingString(re: Regexp, n: Int): Regexp {
        var re = re
        if (re.op == Regexp.Op.CONCAT && re.subs!!.size > 0) {
            // Removing a leading string in a concatenation
            // might simplify the concatenation.
            val sub = removeLeadingString(re.subs!![0]!!, n)
            re.subs!![0] = sub
            if (sub.op == Regexp.Op.EMPTY_MATCH) {
                reuse(sub)
                when (re.subs!!.size) {
                    0, 1 -> {
                        // Impossible but handle.
                        re.op = Regexp.Op.EMPTY_MATCH
                        re.subs = null
                    }
                    2 -> {
                        val old = re
                        re = re.subs!![1]!!
                        reuse(old)
                    }
                    else -> re.subs = subarray(re.subs!!, 1, re.subs!!.size)
                }
            }
            return re
        }

        if (re.op == Regexp.Op.LITERAL) {
            re.runes = Utils.subarray(re.runes!!, n, re.runes!!.size)
            if (re.runes!!.size == 0) {
                re.op = Regexp.Op.EMPTY_MATCH
            }
        }
        return re
    }

    // removeLeadingRegexp removes the leading regexp in re.
    // It returns the replacement for re.
    // If reuse is true, it passes the removed regexp (if no longer needed) to
    // reuse.
    private fun removeLeadingRegexp(re: Regexp, reuse: Boolean): Regexp {
        var re = re
        if (re.op == Regexp.Op.CONCAT && re.subs!!.size > 0) {
            if (reuse) {
                reuse(re.subs!![0]!!)
            }
            re.subs = subarray(re.subs!!, 1, re.subs!!.size)
            when (re.subs!!.size) {
                0 -> {
                    re.op = Regexp.Op.EMPTY_MATCH
                    re.subs = Regexp.EMPTY_SUBS
                }
                1 -> {
                    val old = re
                    re = re.subs!![0]!!
                    reuse(old)
                }
            }
            return re
        }
        if (reuse) {
            reuse(re)
        }
        return newRegexp(Regexp.Op.EMPTY_MATCH)
    }

    // Parsing.

    // StringIterator: a stream of runes with an opaque cursor, permitting
    // rewinding.  The units of the cursor are not specified beyond the
    // fact that ASCII characters are single width.  (Cursor positions
    // could be UTF-8 byte indices, UTF-16 code indices or rune indices.)
    //
    // In particular, be careful with:
    // - skip(int): only use this to advance over ASCII characters
    //   since these always have a width of 1.
    // - skip(String): only use this to advance over strings which are
    //   known to be at the current position, e.g. due to prior call to
    //   lookingAt().
    // Only use pop() to advance over possibly non-ASCII runes.
    private class StringIterator(private val str: String) { // a stream of UTF-16 codes
        private var pos = 0 // current position in UTF-16 string

        // Returns the cursor position.  Do not interpret the result!
        fun pos(): Int = pos

        // Resets the cursor position to a previous value returned by pos().
        fun rewindTo(pos: Int) {
            this.pos = pos
        }

        // Returns true unless the stream is exhausted.
        fun more(): Boolean = pos < str.length

        // Returns the rune at the cursor position.
        // Precondition: |more()|.
        fun peek(): Int = codePointAt(str, pos)

        // Advances the cursor by |n| positions, which must be ASCII runes.
        fun skip(n: Int) {
            pos += n
        }

        // Advances the cursor by the number of cursor positions in |s|.
        fun skipString(s: String) {
            pos += s.length
        }

        // Returns the rune at the cursor position, and advances the cursor
        // past it.  Precondition: |more()|.
        fun pop(): Int {
            val r = codePointAt(str, pos)
            pos += charCount(r)
            return r
        }

        // Equivalent to both peek() == c but more efficient because we
        // don't support surrogates.  Precondition: |more()|.
        fun lookingAt(c: Char): Boolean = str[pos] == c

        // Equivalent to rest().startsWith(s).
        fun lookingAt(s: String): Boolean = rest().startsWith(s)

        // Returns the rest of the pattern as a Java UTF-16 string.
        fun rest(): String = str.substring(pos)

        // Returns the substring from |beforePos| to the current position.
        // |beforePos| must have been previously returned by |pos()|.
        fun from(beforePos: Int): String = str.substring(beforePos, pos)

        override fun toString(): String = rest()
    }

    private fun parseInternal(): Regexp {
        if ((flags and RE2.LITERAL) != 0) {
            // Trivial parser for literal string.
            return literalRegexp(wholeRegexp, flags)
        }

        // Otherwise, must do real work.
        var lastRepeatPos = -1
        var min = -1
        var max = -1
        val t = StringIterator(wholeRegexp)
        while (t.more()) {
            var repeatPos = -1
            run bigswitch@{
                when (t.peek()) {
                    '('.code -> {
                        if ((flags and RE2.PERL_X) != 0 && t.lookingAt("(?")) {
                            // Flag changes and non-capturing groups.
                            parsePerlFlags(t)
                            return@bigswitch
                        }
                        op(Regexp.Op.LEFT_PAREN)!!.cap = ++numCap
                        t.skip(1) // '('
                    }
                    '|'.code -> {
                        parseVerticalBar()
                        t.skip(1) // '|'
                    }
                    ')'.code -> {
                        parseRightParen()
                        t.skip(1) // ')'
                    }
                    '^'.code -> {
                        if ((flags and RE2.ONE_LINE) != 0) {
                            op(Regexp.Op.BEGIN_TEXT)
                        } else {
                            op(Regexp.Op.BEGIN_LINE)
                        }
                        t.skip(1) // '^'
                    }
                    '$'.code -> {
                        if ((flags and RE2.ONE_LINE) != 0) {
                            val re = op(Regexp.Op.END_TEXT)!!
                            re.flags = re.flags or RE2.WAS_DOLLAR
                        } else {
                            op(Regexp.Op.END_LINE)
                        }
                        t.skip(1) // '$'
                    }
                    '.'.code -> {
                        if ((flags and RE2.DOT_NL) != 0) {
                            op(Regexp.Op.ANY_CHAR)
                        } else {
                            op(Regexp.Op.ANY_CHAR_NOT_NL)
                        }
                        t.skip(1) // '.'
                    }
                    '['.code -> parseClass(t)
                    '*'.code, '+'.code, '?'.code -> {
                        repeatPos = t.pos()
                        var repOp: Regexp.Op? = null
                        when (t.pop()) {
                            '*'.code -> repOp = Regexp.Op.STAR
                            '+'.code -> repOp = Regexp.Op.PLUS
                            '?'.code -> repOp = Regexp.Op.QUEST
                        }
                        repeat(repOp!!, min, max, repeatPos, t, lastRepeatPos)
                        // (min and max are now dead.)
                    }
                    '{'.code -> {
                        repeatPos = t.pos()
                        val minMax = parseRepeat(t)
                        if (minMax < 0) {
                            // If the repeat cannot be parsed, { is a literal.
                            t.rewindTo(repeatPos)
                            literal(t.pop()) // '{'
                            return@bigswitch
                        }
                        min = minMax shr 16
                        max = (minMax and 0xffff).toShort().toInt() // sign extend
                        repeat(Regexp.Op.REPEAT, min, max, repeatPos, t, lastRepeatPos)
                    }
                    '\\'.code -> {
                        val savedPos = t.pos()
                        t.skip(1) // '\\'
                        if ((flags and RE2.PERL_X) != 0 && t.more()) {
                            val c = t.pop()
                            when (c) {
                                'A'.code -> {
                                    op(Regexp.Op.BEGIN_TEXT)
                                    return@bigswitch
                                }
                                'b'.code -> {
                                    op(Regexp.Op.WORD_BOUNDARY)
                                    return@bigswitch
                                }
                                'B'.code -> {
                                    op(Regexp.Op.NO_WORD_BOUNDARY)
                                    return@bigswitch
                                }
                                'C'.code ->
                                    // any byte; not supported
                                    throw PatternSyntaxException(ERR_INVALID_ESCAPE, "\\C")
                                'Q'.code -> {
                                    // \Q ... \E: the ... is always literals
                                    var lit = t.rest()
                                    val i = lit.indexOf("\\E")
                                    if (i >= 0) {
                                        lit = lit.substring(0, i)
                                    }
                                    t.skipString(lit)
                                    t.skipString("\\E")
                                    var j = 0
                                    while (j < lit.length) {
                                        val codepoint = codePointAt(lit, j)
                                        literal(codepoint)
                                        j += charCount(codepoint)
                                    }
                                    return@bigswitch
                                }
                                'z'.code -> {
                                    op(Regexp.Op.END_TEXT)
                                    return@bigswitch
                                }
                                else -> t.rewindTo(savedPos)
                            }
                        }

                        val re = newRegexp(Regexp.Op.CHAR_CLASS)
                        re.flags = flags

                        // Look for Unicode character group like \p{Han}
                        if (t.lookingAt("\\p") || t.lookingAt("\\P")) {
                            val cc = CharClass()
                            if (parseUnicodeClass(t, cc)) {
                                re.runes = cc.toArray()
                                push(re)
                                return@bigswitch
                            }
                        }

                        // Perl character class escape.
                        val cc = CharClass()
                        if (parsePerlClassEscape(t, cc)) {
                            re.runes = cc.toArray()
                            push(re)
                            return@bigswitch
                        }

                        t.rewindTo(savedPos)
                        reuse(re)

                        // Ordinary single-character escape.
                        literal(parseEscape(t))
                    }
                    else -> literal(t.pop())
                }
                Unit
            }
            lastRepeatPos = repeatPos
        }

        concat()
        if (swapVerticalBar()) {
            pop() // pop vertical bar
        }
        alternate()

        val n = stack.size
        if (n != 1) {
            throw PatternSyntaxException(ERR_MISSING_PAREN, wholeRegexp)
        }
        stack[0].namedGroups = namedGroups
        return stack[0]
    }

    // parsePerlFlags parses a Perl flag setting or non-capturing group or both,
    // like (?i) or (?: or (?i:.
    // Pre: t at "(?".  Post: t after ")".
    // Sets numCap.
    private fun parsePerlFlags(t: StringIterator) {
        val startPos = t.pos()

        // Check for named captures, first introduced in Python's regexp library.
        val s = t.rest()
        if (s.startsWith("(?P<") || s.startsWith("(?<")) {
            // Pull out name.
            val begin = if (s[2] == 'P') 4 else 3
            val end = s.indexOf('>', begin)
            if (end < 0) {
                throw PatternSyntaxException(ERR_INVALID_NAMED_CAPTURE, s)
            }
            val name = s.substring(begin, end) // "name"
            t.skipString(name)
            t.skip(begin + 1) // "(?P<>" or "(?<>"
            if (!isValidCaptureName(name)) {
                throw PatternSyntaxException(ERR_INVALID_NAMED_CAPTURE, s.substring(0, end + 1)) // "(?P<name>" or "(?<name>"
            }
            // Like ordinary capture, but named.
            val re = op(Regexp.Op.LEFT_PAREN)!!
            re.cap = ++numCap
            if (namedGroups.put(name, numCap) != null) {
                throw PatternSyntaxException(ERR_DUPLICATE_NAMED_CAPTURE, name)
            }
            re.name = name
            return
        }

        // Non-capturing group.  Might also twiddle Perl flags.
        t.skip(2) // "(?"
        var flags = this.flags
        var sign = +1
        var sawFlag = false
        loop@ while (t.more()) {
            val c = t.pop()
            when (c) {
                // Flags.
                'i'.code -> {
                    flags = flags or RE2.FOLD_CASE
                    sawFlag = true
                }
                'm'.code -> {
                    flags = flags and RE2.ONE_LINE.inv()
                    sawFlag = true
                }
                's'.code -> {
                    flags = flags or RE2.DOT_NL
                    sawFlag = true
                }
                'U'.code -> {
                    flags = flags or RE2.NON_GREEDY
                    sawFlag = true
                }
                // Switch to negation.
                '-'.code -> {
                    if (sign < 0) {
                        break@loop
                    }
                    sign = -1
                    // Invert flags so that | above turn into &~ and vice versa.
                    // We'll invert flags again before using it below.
                    flags = flags.inv()
                    sawFlag = false
                }
                // End of flags, starting group or not.
                ':'.code, ')'.code -> {
                    if (sign < 0) {
                        if (!sawFlag) {
                            break@loop
                        }
                        flags = flags.inv()
                    }
                    if (c == ':'.code) {
                        // Open new group
                        op(Regexp.Op.LEFT_PAREN)
                    }
                    this.flags = flags
                    return
                }
                else -> break@loop
            }
        }

        throw PatternSyntaxException(ERR_INVALID_PERL_OP, t.from(startPos))
    }

    // parseVerticalBar handles a | in the input.
    private fun parseVerticalBar() {
        concat()

        // The concatenation we just parsed is on top of the stack.
        // If it sits above an opVerticalBar, swap it below
        // (things below an opVerticalBar become an alternation).
        // Otherwise, push a new vertical bar.
        if (!swapVerticalBar()) {
            op(Regexp.Op.VERTICAL_BAR)
        }
    }

    // If the top of the stack is an element followed by an opVerticalBar
    // swapVerticalBar swaps the two and returns true.
    // Otherwise it returns false.
    private fun swapVerticalBar(): Boolean {
        // If above and below vertical bar are literal or char class,
        // can merge into a single char class.
        val n = stack.size
        if (n >= 3 &&
            stack[n - 2].op == Regexp.Op.VERTICAL_BAR &&
            isCharClass(stack[n - 1]) &&
            isCharClass(stack[n - 3])
        ) {
            var re1 = stack[n - 1]
            var re3 = stack[n - 3]
            // Make re3 the more complex of the two.
            if (re1.op.ordinal > re3.op.ordinal) {
                val tmp = re3
                re3 = re1
                re1 = tmp
                stack[n - 3] = re3
            }
            mergeCharClass(re3, re1)
            reuse(re1)
            pop()
            return true
        }

        if (n >= 2) {
            val re1 = stack[n - 1]
            val re2 = stack[n - 2]
            if (re2.op == Regexp.Op.VERTICAL_BAR) {
                if (n >= 3) {
                    // Now out of reach.
                    // Clean opportunistically.
                    cleanAlt(stack[n - 3])
                }
                stack[n - 2] = re1
                stack[n - 1] = re2
                return true
            }
        }
        return false
    }

    // parseRightParen handles a ')' in the input.
    private fun parseRightParen() {
        concat()
        if (swapVerticalBar()) {
            pop() // pop vertical bar
        }
        alternate()

        val n = stack.size
        if (n < 2) {
            throw PatternSyntaxException(ERR_INTERNAL_ERROR, "stack underflow")
        }
        val re1 = pop()
        val re2 = pop()
        if (re2.op != Regexp.Op.LEFT_PAREN) {
            throw PatternSyntaxException(ERR_MISSING_PAREN, wholeRegexp)
        }
        // Restore flags at time of paren.
        this.flags = re2.flags
        if (re2.cap == 0) {
            // Just for grouping.
            push(re1)
        } else {
            re2.op = Regexp.Op.CAPTURE
            re2.subs = arrayOf<Regexp?>(re1)
            push(re2)
        }
    }

    // parsePerlClassEscape parses a leading Perl character class escape like \d
    // from the beginning of |t|.  If one is present, it appends the characters
    // to cc and returns true.  The iterator is advanced past the escape
    // on success, undefined on failure, in which case false is returned.
    private fun parsePerlClassEscape(t: StringIterator, cc: CharClass): Boolean {
        val beforePos = t.pos()
        if ((flags and RE2.PERL_X) == 0 ||
            !t.more() ||
            t.pop() != '\\'.code || // consume '\\'
            !t.more()
        ) {
            return false
        }
        t.pop() // e.g. advance past 'd' in "\\d"
        val g = CharGroup.PERL_GROUPS[t.from(beforePos)] ?: return false
        cc.appendGroup(g, (flags and RE2.FOLD_CASE) != 0)
        return true
    }

    // parseNamedClass parses a leading POSIX named character class like
    // [:alnum:] from the beginning of t.  If one is present, it appends the
    // characters to cc, advances the iterator, and returns true.
    // Pre: t at "[:".  Post: t after ":]".
    // On failure (no class of than name), throws PatternSyntaxException.
    // On misparse, returns false; t.pos() is undefined.
    private fun parseNamedClass(t: StringIterator, cc: CharClass): Boolean {
        // (Go precondition check deleted.)
        val cls = t.rest()
        val i = cls.indexOf(":]")
        if (i < 0) {
            return false
        }
        val name = cls.substring(0, i + 2) // "[:alnum:]"
        t.skipString(name)
        val g = CharGroup.POSIX_GROUPS[name] ?: throw PatternSyntaxException(ERR_INVALID_CHAR_RANGE, name)
        cc.appendGroup(g, (flags and RE2.FOLD_CASE) != 0)
        return true
    }

    // parseUnicodeClass() parses a leading Unicode character class like \p{Han}
    // from the beginning of t.  If one is present, it appends the characters to
    // to |cc|, advances |t| and returns true.
    //
    // Returns false if such a pattern is not present or UNICODE_GROUPS
    // flag is not enabled; |t.pos()| is not advanced in this case.
    // Indicates error by throwing PatternSyntaxException.
    private fun parseUnicodeClass(t: StringIterator, cc: CharClass): Boolean {
        val startPos = t.pos()
        if ((flags and RE2.UNICODE_GROUPS) == 0 || (!t.lookingAt("\\p") && !t.lookingAt("\\P"))) {
            return false
        }
        t.skip(1) // '\\'
        // Committed to parse or throw exception.
        var sign = +1
        var c = t.pop() // 'p' or 'P'
        if (c == 'P'.code) {
            sign = -1
        }
        if (!t.more()) {
            t.rewindTo(startPos)
            throw PatternSyntaxException(ERR_INVALID_CHAR_RANGE, t.rest())
        }
        c = t.pop()
        var name: String
        if (c != '{'.code) {
            // Single-letter name.
            name = Utils.runeToString(c)
        } else {
            // Name is in braces.
            val rest = t.rest()
            val end = rest.indexOf('}')
            if (end < 0) {
                t.rewindTo(startPos)
                throw PatternSyntaxException(ERR_INVALID_CHAR_RANGE, t.rest())
            }
            name = rest.substring(0, end) // e.g. "Han"
            t.skipString(name)
            t.skip(1) // '}'
            // Don't use skip(end) because it assumes UTF-16 coding, and
            // StringIterator doesn't guarantee that.
        }

        // Group can have leading negation too.
        //  \p{^Han} == \P{Han}, \P{^Han} == \p{Han}.
        if (!name.isEmpty() && name[0] == '^') {
            sign = -sign
            name = name.substring(1)
        }

        val pair = unicodeTable(name) ?: throw PatternSyntaxException(ERR_INVALID_CHAR_RANGE, t.from(startPos))
        val tab = pair.first
        val fold = pair.second // fold-equivalent table

        // Variation of CharClass.appendGroup() for tables.
        if ((flags and RE2.FOLD_CASE) == 0 || fold == null) {
            cc.appendTableWithSign(tab, sign)
        } else {
            // Merge and clean tab and fold in a temporary buffer.
            // This is necessary for the negative case and just tidy
            // for the positive case.
            val tmp = CharClass().appendTable(tab).appendTable(fold).cleanClass().toArray()
            cc.appendClassWithSign(tmp, sign)
        }
        return true
    }

    // parseClass parses a character class and pushes it onto the parse stack.
    //
    // NOTES:
    // Pre: at '['; Post: after ']'.
    // Mutates stack.  Advances iterator.  May throw.
    private fun parseClass(t: StringIterator) {
        val startPos = t.pos()
        t.skip(1) // '['
        val re = newRegexp(Regexp.Op.CHAR_CLASS)
        re.flags = flags
        val cc = CharClass()

        var sign = +1
        if (t.more() && t.lookingAt('^')) {
            sign = -1
            t.skip(1) // '^'

            // If character class does not match \n, add it here,
            // so that negation later will do the right thing.
            if ((flags and RE2.CLASS_NL) == 0) {
                cc.appendRange('\n'.code, '\n'.code)
            }
        }

        var first = true // ']' and '-' are okay as first char in class
        while (!t.more() || t.peek() != ']'.code || first) {
            // POSIX: - is only okay unescaped as first or last in class.
            // Perl: - is okay anywhere.
            if (t.more() && t.lookingAt('-') && (flags and RE2.PERL_X) == 0 && !first) {
                val s = t.rest()
                if (s == "-" || !s.startsWith("-]")) {
                    t.rewindTo(startPos)
                    throw PatternSyntaxException(ERR_INVALID_CHAR_RANGE, t.rest())
                }
            }
            first = false

            val beforePos = t.pos()

            // Look for POSIX [:alnum:] etc.
            if (t.lookingAt("[:")) {
                if (parseNamedClass(t, cc)) {
                    continue
                }
                t.rewindTo(beforePos)
            }

            // Look for Unicode character group like \p{Han}.
            if (parseUnicodeClass(t, cc)) {
                continue
            }

            // Look for Perl character class symbols (extension).
            if (parsePerlClassEscape(t, cc)) {
                continue
            }
            t.rewindTo(beforePos)

            // Single character or simple range.
            val lo = parseClassChar(t, startPos)
            var hi = lo
            if (t.more() && t.lookingAt('-')) {
                t.skip(1) // '-'
                if (t.more() && t.lookingAt(']')) {
                    // [a-] means (a|-) so check for final ].
                    t.skip(-1)
                } else {
                    hi = parseClassChar(t, startPos)
                    if (hi < lo) {
                        throw PatternSyntaxException(ERR_INVALID_CHAR_RANGE, t.from(beforePos))
                    }
                }
            }
            if ((flags and RE2.FOLD_CASE) == 0) {
                cc.appendRange(lo, hi)
            } else {
                cc.appendFoldedRange(lo, hi)
            }
        }
        t.skip(1) // ']'

        cc.cleanClass()
        if (sign < 0) {
            cc.negateClass()
        }
        re.runes = cc.toArray()
        push(re)
    }

    companion object {
        // Unexpected error
        private const val ERR_INTERNAL_ERROR = "regexp/syntax: internal error"

        // Parse errors
        private const val ERR_INVALID_CHAR_RANGE = "invalid character class range"
        private const val ERR_INVALID_ESCAPE = "invalid escape sequence"
        private const val ERR_INVALID_NAMED_CAPTURE = "invalid named capture"
        private const val ERR_INVALID_PERL_OP = "invalid or unsupported Perl syntax"
        private const val ERR_INVALID_REPEAT_OP = "invalid nested repetition operator"
        private const val ERR_INVALID_REPEAT_SIZE = "invalid repeat count"
        private const val ERR_MISSING_BRACKET = "missing closing ]"
        private const val ERR_MISSING_PAREN = "missing closing )"
        private const val ERR_MISSING_REPEAT_ARGUMENT = "missing argument to repetition operator"
        private const val ERR_TRAILING_BACKSLASH = "trailing backslash at end of expression"
        private const val ERR_DUPLICATE_NAMED_CAPTURE = "duplicate capture group name"

        // minFoldRune returns the minimum rune fold-equivalent to r.
        private fun minFoldRune(r: Int): Int {
            if (r < Unicode.MIN_FOLD || r > Unicode.MAX_FOLD) {
                return r
            }
            var min = r
            val r0 = r
            var f = Unicode.simpleFold(r)
            while (f != r0) {
                if (min > f) {
                    min = f
                }
                f = Unicode.simpleFold(f)
            }
            return min
        }

        // leadingRegexp returns the leading regexp that re begins with.
        // The regexp refers to storage in re or its children.
        private fun leadingRegexp(re: Regexp): Regexp? {
            if (re.op == Regexp.Op.EMPTY_MATCH) {
                return null
            }
            if (re.op == Regexp.Op.CONCAT && re.subs!!.size > 0) {
                val sub = re.subs!![0]!!
                if (sub.op == Regexp.Op.EMPTY_MATCH) {
                    return null
                }
                return sub
            }
            return re
        }

        private fun literalRegexp(s: String, flags: Int): Regexp {
            val re = Regexp(Regexp.Op.LITERAL)
            re.flags = flags
            re.runes = Utils.stringToRunes(s)
            return re
        }

        /** Parse regular expression pattern [pattern] with mode flags [flags]. */
        fun parse(pattern: String, flags: Int): Regexp = Parser(pattern, flags).parseInternal()

        // parseRepeat parses {min} (max=min) or {min,} (max=-1) or {min,max}.
        // If |t| is not of that form, it returns -1.
        // If |t| has the right form but the values are negative or too big,
        // it returns -2.
        // On success, returns a nonnegative number encoding min/max in the
        // high/low signed halfwords of the result.  (Note: min >= 0; max may
        // be -1.)
        //
        // On success, advances |t| beyond the repeat; otherwise |t.pos()| is
        // undefined.
        private fun parseRepeat(t: StringIterator): Int {
            val start = t.pos()
            if (!t.more() || !t.lookingAt('{')) {
                return -1
            }
            t.skip(1) // '{'
            val min = parseInt(t) // (can be -2)
            if (min == -1) {
                return -1
            }
            if (!t.more()) {
                return -1
            }
            val max: Int
            if (!t.lookingAt(',')) {
                max = min
            } else {
                t.skip(1) // ','
                if (!t.more()) {
                    return -1
                }
                if (t.lookingAt('}')) {
                    max = -1
                } else {
                    max = parseInt(t) // (can be -2)
                    if (max == -1) {
                        return -1
                    }
                }
            }
            if (!t.more() || !t.lookingAt('}')) {
                return -1
            }
            t.skip(1) // '}'
            if (min < 0 || min > 1000 || max == -2 || max > 1000 || (max >= 0 && min > max)) {
                // Numbers were negative or too big, or max is present and min > max.
                throw PatternSyntaxException(ERR_INVALID_REPEAT_SIZE, t.from(start))
            }
            return (min shl 16) or (max and 0xffff) // success
        }

        // isValidCaptureName reports whether name
        // is a valid capture name: [A-Za-z0-9_]+.
        // PCRE limits names to 32 bytes.
        // Python rejects names starting with digits.
        // We don't enforce either of those.
        private fun isValidCaptureName(name: String): Boolean {
            if (name.isEmpty()) {
                return false
            }
            for (i in 0 until name.length) {
                val c = name[i]
                if (c != '_' && !Utils.isalnum(c.code)) {
                    return false
                }
            }
            return true
        }

        // parseInt parses a nonnegative decimal integer.
        // -1 => bad format.  -2 => format ok, but integer overflow.
        private fun parseInt(t: StringIterator): Int {
            val start = t.pos()
            while (t.more()) {
                val c = t.peek()
                if (c < '0'.code || c > '9'.code) {
                    break
                }
                t.skip(1) // digit
            }
            val n = t.from(start)
            if (n.isEmpty() || (n.length > 1 && n[0] == '0')) { // disallow leading zeros
                return -1 // bad format
            }
            if (n.length > 8) {
                return -2 // overflow
            }
            return n.toInt() // can't fail
        }

        // can this be represented as a character class?
        // single-rune literal string, char class, ., and .|\n.
        private fun isCharClass(re: Regexp): Boolean =
            ((re.op == Regexp.Op.LITERAL && re.runes!!.size == 1) ||
                re.op == Regexp.Op.CHAR_CLASS ||
                re.op == Regexp.Op.ANY_CHAR_NOT_NL ||
                re.op == Regexp.Op.ANY_CHAR)

        // does re match r?
        private fun matchRune(re: Regexp, r: Int): Boolean {
            when (re.op) {
                Regexp.Op.LITERAL -> return re.runes!!.size == 1 && re.runes!![0] == r
                Regexp.Op.CHAR_CLASS -> {
                    var i = 0
                    while (i < re.runes!!.size) {
                        if (re.runes!![i] <= r && r <= re.runes!![i + 1]) {
                            return true
                        }
                        i += 2
                    }
                    return false
                }
                Regexp.Op.ANY_CHAR_NOT_NL -> return r != '\n'.code
                Regexp.Op.ANY_CHAR -> return true
                else -> {}
            }
            return false
        }

        // mergeCharClass makes dst = dst|src.
        // The caller must ensure that dst.Op >= src.Op,
        // to reduce the amount of copying.
        private fun mergeCharClass(dst: Regexp, src: Regexp) {
            when (dst.op) {
                Regexp.Op.ANY_CHAR -> {
                    // src doesn't add anything.
                }
                Regexp.Op.ANY_CHAR_NOT_NL ->
                    // src might add \n
                    if (matchRune(src, '\n'.code)) {
                        dst.op = Regexp.Op.ANY_CHAR
                    }
                Regexp.Op.CHAR_CLASS ->
                    // src is simpler, so either literal or char class
                    if (src.op == Regexp.Op.LITERAL) {
                        dst.runes = CharClass(dst.runes!!).appendLiteral(src.runes!![0], src.flags).toArray()
                    } else {
                        dst.runes = CharClass(dst.runes!!).appendClass(src.runes!!).toArray()
                    }
                Regexp.Op.LITERAL -> {
                    // both literal
                    if (src.runes!![0] == dst.runes!![0] && src.flags == dst.flags) {
                        return
                    }
                    dst.op = Regexp.Op.CHAR_CLASS
                    dst.runes = CharClass()
                        .appendLiteral(dst.runes!![0], dst.flags)
                        .appendLiteral(src.runes!![0], src.flags)
                        .toArray()
                }
                else -> {}
            }
        }

        // parseEscape parses an escape sequence at the beginning of s
        // and returns the rune.
        // Pre: t at '\\'.  Post: after escape.
        private fun parseEscape(t: StringIterator): Int {
            val startPos = t.pos()
            t.skip(1) // '\\'
            if (!t.more()) {
                throw PatternSyntaxException(ERR_TRAILING_BACKSLASH)
            }
            var c = t.pop()
            // `return@bigswitch` is Java's `break bigswitch` (falls to the invalid-escape throw below).
            run bigswitch@{
                // Octal escapes ('1'..'7' fall through to '0' in Java).
                if (c >= '1'.code && c <= '7'.code) {
                    // Single non-zero digit is a backreference; not supported
                    if (!t.more() || t.peek() < '0'.code || t.peek() > '7'.code) {
                        return@bigswitch
                    }
                }
                if (c >= '0'.code && c <= '7'.code) {
                    // Consume up to three octal digits; already have one.
                    var r = c - '0'.code
                    for (i in 1 until 3) {
                        if (!t.more() || t.peek() < '0'.code || t.peek() > '7'.code) {
                            break
                        }
                        r = r * 8 + t.peek() - '0'.code
                        t.skip(1) // digit
                    }
                    return r
                }
                when (c) {
                    // Hexadecimal escapes.
                    'x'.code -> {
                        if (!t.more()) {
                            return@bigswitch
                        }
                        c = t.pop()
                        if (c == '{'.code) {
                            // Any number of digits in braces.
                            // Perl accepts any text at all; it ignores all text
                            // after the first non-hex digit.  We require only hex digits,
                            // and at least one.
                            var nhex = 0
                            var r = 0
                            while (true) {
                                if (!t.more()) {
                                    return@bigswitch
                                }
                                c = t.pop()
                                if (c == '}'.code) {
                                    break
                                }
                                val v = Utils.unhex(c)
                                if (v < 0) {
                                    return@bigswitch
                                }
                                r = r * 16 + v
                                if (r > Unicode.MAX_RUNE) {
                                    return@bigswitch
                                }
                                nhex++
                            }
                            if (nhex == 0) {
                                return@bigswitch
                            }
                            return r
                        }

                        // Easy case: two hex digits.
                        val x = Utils.unhex(c)
                        if (!t.more()) {
                            return@bigswitch
                        }
                        c = t.pop()
                        val y = Utils.unhex(c)
                        if (x < 0 || y < 0) {
                            return@bigswitch
                        }
                        return x * 16 + y
                    }
                    // C escapes.  There is no case 'b', to avoid misparsing
                    // the Perl word-boundary \b as the C backspace \b
                    // when in POSIX mode.  In Perl, /\b/ means word-boundary
                    // but /[\b]/ means backspace.  We don't support that.
                    // If you want a backspace, embed a literal backspace
                    // character or use \x08.
                    'a'.code -> return 7 // No \a in Java
                    'f'.code -> return 0x0C // '\f'
                    'n'.code -> return '\n'.code
                    'r'.code -> return '\r'.code
                    't'.code -> return '\t'.code
                    'v'.code -> return 11 // No \v in Java
                    else -> {
                        if (!Utils.isalnum(c)) {
                            // Escaped non-word characters are always themselves.
                            // PCRE is not quite so rigorous: it accepts things like
                            // \q, but we don't.  We once rejected \_, but too many
                            // programs and people insist on using it, so allow \_.
                            return c
                        }
                    }
                }
                Unit
            }
            throw PatternSyntaxException(ERR_INVALID_ESCAPE, t.from(startPos))
        }

        // parseClassChar parses a character class character and returns it.
        // wholeClassPos is the position of the start of the entire class "[...".
        // Pre: t at class char; Post: t after it.
        private fun parseClassChar(t: StringIterator, wholeClassPos: Int): Int {
            if (!t.more()) {
                throw PatternSyntaxException(ERR_MISSING_BRACKET, t.from(wholeClassPos))
            }

            // Allow regular escape sequences even though
            // many need not be escaped in this context.
            if (t.lookingAt('\\')) {
                return parseEscape(t)
            }

            return t.pop()
        }

        // RangeTables are represented as int[][], a list of triples (start, end,
        // stride).
        private val ANY_TABLE: Array<IntArray> = arrayOf(intArrayOf(0, Unicode.MAX_RUNE, 1))

        // unicodeTable() returns the Unicode RangeTable identified by name
        // and the table of additional fold-equivalent code points.
        // Returns null if |name| does not identify a Unicode character range.
        private fun unicodeTable(name: String): Pair<Array<IntArray>, Array<IntArray>?>? {
            // Special case: "Any" means any.
            if (name == "Any") {
                return Pair(ANY_TABLE, ANY_TABLE)
            }
            var table = UnicodeTables.CATEGORIES[name]
            if (table != null) {
                return Pair(table, UnicodeTables.FOLD_CATEGORIES[name])
            }
            table = UnicodeTables.SCRIPTS[name]
            if (table != null) {
                return Pair(table, UnicodeTables.FOLD_SCRIPT[name])
            }
            return null
        }

        //// Utilities

        // Returns a new copy of the specified subarray.
        fun subarray(array: Array<Regexp?>, start: Int, end: Int): Array<Regexp?> {
            val r = arrayOfNulls<Regexp>(end - start)
            for (i in start until end) {
                r[i - start] = array[i]
            }
            return r
        }

        private fun concatRunes(x: IntArray, y: IntArray): IntArray {
            val z = IntArray(x.size + y.size)
            x.copyInto(z, 0, 0, x.size)
            y.copyInto(z, x.size, 0, y.size)
            return z
        }
    }
}

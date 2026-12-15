// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../Simplify.java.
package com.dccleaner.re2kt

internal object Simplify {
    // Returns regexp equivalent to re without counted repetition (REPEAT). Java returns null for null; here the
    // argument is non-null (a null child would throw NullPointerException during compile in Java too).
    fun simplify(re: Regexp): Regexp {
        when (re.op) {
            Regexp.Op.CAPTURE, Regexp.Op.CONCAT, Regexp.Op.ALTERNATE -> {
                // Simplify children, building new Regexp if children change.
                var nre = re
                for (i in 0 until re.subs!!.size) {
                    val sub = re.subs!![i]!!
                    val nsub = simplify(sub)
                    if (nre === re && nsub !== sub) {
                        // Start a copy.
                        nre = Regexp(re) // shallow copy
                        nre.runes = null
                        nre.subs = Parser.subarray(re.subs!!, 0, re.subs!!.size) // clone
                    }
                    if (nre !== re) {
                        nre.subs!![i] = nsub
                    }
                }
                return nre
            }
            Regexp.Op.STAR, Regexp.Op.PLUS, Regexp.Op.QUEST -> {
                val sub = simplify(re.subs!![0]!!)
                return simplify1(re.op, re.flags, sub, re)
            }
            Regexp.Op.REPEAT -> {
                // Special special case: x{0} matches the empty string
                // and doesn't even need to consider x.
                if (re.min == 0 && re.max == 0) {
                    return Regexp(Regexp.Op.EMPTY_MATCH)
                }
                // The fun begins.
                val sub = simplify(re.subs!![0]!!)

                // x{n,} means at least n matches of x.
                if (re.max == -1) {
                    // Special case: x{0,} is x*.
                    if (re.min == 0) {
                        return simplify1(Regexp.Op.STAR, re.flags, sub, null)
                    }
                    // Special case: x{1,} is x+.
                    if (re.min == 1) {
                        return simplify1(Regexp.Op.PLUS, re.flags, sub, null)
                    }
                    // General case: x{4,} is xxxx+.
                    val nre = Regexp(Regexp.Op.CONCAT)
                    val subs = ArrayList<Regexp?>()
                    for (i in 0 until re.min - 1) {
                        subs.add(sub)
                    }
                    subs.add(simplify1(Regexp.Op.PLUS, re.flags, sub, null))
                    nre.subs = subs.toTypedArray()
                    return nre
                }
                // Special case x{0} handled above.

                // Special case: x{1} is just x.
                if (re.min == 1 && re.max == 1) {
                    return sub
                }

                // General case: x{n,m} means n copies of x and m copies of x?
                // The machine will do less work if we nest the final m copies,
                // so that x{2,5} = xx(x(x(x)?)?)?

                // Build leading prefix: xx.
                var prefixSubs: ArrayList<Regexp?>? = null
                if (re.min > 0) {
                    prefixSubs = ArrayList()
                    for (i in 0 until re.min) {
                        prefixSubs.add(sub)
                    }
                }

                // Build and attach suffix: (x(x(x)?)?)?
                if (re.max > re.min) {
                    var suffix = simplify1(Regexp.Op.QUEST, re.flags, sub, null)
                    for (i in re.min + 1 until re.max) {
                        val nre2 = Regexp(Regexp.Op.CONCAT)
                        nre2.subs = arrayOf<Regexp?>(sub, suffix)
                        suffix = simplify1(Regexp.Op.QUEST, re.flags, nre2, null)
                    }
                    if (prefixSubs == null) {
                        return suffix
                    }
                    prefixSubs.add(suffix)
                }
                if (prefixSubs != null) {
                    val prefix = Regexp(Regexp.Op.CONCAT)
                    prefix.subs = prefixSubs.toTypedArray()
                    return prefix
                }

                // Some degenerate case like min > max or min < max < 0.
                // Handle as impossible match.
                return Regexp(Regexp.Op.NO_MATCH)
            }
            else -> {}
        }
        return re
    }

    // simplify1 implements Simplify for the unary OpStar,
    // OpPlus, and OpQuest operators.  It returns the simple regexp
    // equivalent to
    //
    //      Regexp{Op: op, Flags: flags, Sub: {sub}}
    //
    // under the assumption that sub is already simple, and
    // without first allocating that structure.  If the regexp
    // to be returned turns out to be equivalent to re, simplify1
    // returns re instead.
    //
    // simplify1 is factored out of Simplify because the implementation
    // for other operators generates these unary expressions.
    // Letting them call simplify1 makes sure the expressions they
    // generate are simple.
    private fun simplify1(op: Regexp.Op, flags: Int, sub: Regexp, re: Regexp?): Regexp {
        // Special case: repeat the empty string as much as
        // you want, but it's going to match only once.
        if (sub.op == Regexp.Op.EMPTY_MATCH) {
            return sub
        }
        // The operators are idempotent if the flags match.
        if (op == sub.op && (flags and RE2.NON_GREEDY) == (sub.flags and RE2.NON_GREEDY)) {
            return sub
        }
        if (re != null &&
            re.op == op &&
            (re.flags and RE2.NON_GREEDY) == (flags and RE2.NON_GREEDY) &&
            sub === re.subs!![0]
        ) {
            return re
        }

        val nre = Regexp(op)
        nre.flags = flags
        nre.subs = arrayOf<Regexp?>(sub)
        return nre
    }
}

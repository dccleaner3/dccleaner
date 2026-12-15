// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../Compiler.java.
package com.dccleaner.re2kt

/** Compiler from Regexp (RE2 abstract syntax) to Prog. The only entry point is [compileRegexp]. */
internal class Compiler private constructor() {

    /** A fragment of a compiled regular expression program. */
    private class Frag(
        val i: Int = 0, // an instruction address (pc).
        var out: Int = 0, // a patch list; see explanation in Prog
        var nullable: Boolean = false // whether the fragment can match the empty string
    )

    private val prog = Prog() // Program being built

    init {
        newInst(Inst.FAIL) // always the first instruction
    }

    private fun newInst(op: Int): Frag {
        prog.addInst(op)
        return Frag(prog.numInst() - 1, 0, true)
    }

    // Returns a no-op fragment.  Sometimes unavoidable.
    private fun nop(): Frag {
        val f = newInst(Inst.NOP)
        f.out = f.i shl 1
        return f
    }

    private fun fail(): Frag = Frag()

    // Given a fragment a, returns a fragment with capturing parens around a.
    private fun cap(arg: Int): Frag {
        val f = newInst(Inst.CAPTURE)
        f.out = f.i shl 1
        prog.getInst(f.i).arg = arg
        if (prog.numCap < arg + 1) {
            prog.numCap = arg + 1
        }
        return f
    }

    // Given fragments a and b, returns ab
    private fun cat(f1: Frag, f2: Frag): Frag {
        // concat of failure is failure
        if (f1.i == 0 || f2.i == 0) {
            return fail()
        }
        prog.patch(f1.out, f2.i)
        return Frag(f1.i, f2.out, f1.nullable && f2.nullable)
    }

    // Given fragments for a and b, returns fragment for a|b.
    private fun alt(f1: Frag, f2: Frag): Frag {
        // alt of failure is other
        if (f1.i == 0) {
            return f2
        }
        if (f2.i == 0) {
            return f1
        }
        val f = newInst(Inst.ALT)
        val i = prog.getInst(f.i)
        i.out = f1.i
        i.arg = f2.i
        f.out = prog.append(f1.out, f2.out)
        f.nullable = f1.nullable || f2.nullable
        return f
    }

    // loop returns the fragment for the main loop of a plus or star.
    private fun loop(f1: Frag, nongreedy: Boolean): Frag {
        val f = newInst(Inst.ALT)
        val i = prog.getInst(f.i)
        if (nongreedy) {
            i.arg = f1.i
            f.out = f.i shl 1
        } else {
            i.out = f1.i
            f.out = (f.i shl 1) or 1
        }
        prog.patch(f1.out, f.i)
        return f
    }

    // Given a fragment for a, returns a fragment for a? or a?? (if nongreedy)
    private fun quest(f1: Frag, nongreedy: Boolean): Frag {
        val f = newInst(Inst.ALT)
        val i = prog.getInst(f.i)
        if (nongreedy) {
            i.arg = f1.i
            f.out = f.i shl 1
        } else {
            i.out = f1.i
            f.out = (f.i shl 1) or 1
        }
        f.out = prog.append(f.out, f1.out)
        return f
    }

    // Given a fragment a, returns a fragment for a* or a*? (if nongreedy)
    private fun star(f1: Frag, nongreedy: Boolean): Frag {
        if (f1.nullable) {
            return quest(plus(f1, nongreedy), nongreedy)
        }
        return loop(f1, nongreedy)
    }

    // Given a fragment for a, returns a fragment for a+ or a+? (if nongreedy)
    private fun plus(f1: Frag, nongreedy: Boolean): Frag = Frag(f1.i, loop(f1, nongreedy).out, f1.nullable)

    // op is a bitmask of EMPTY_* flags.
    private fun empty(op: Int): Frag {
        val f = newInst(Inst.EMPTY_WIDTH)
        prog.getInst(f.i).arg = op
        f.out = f.i shl 1
        return f
    }

    private fun rune(rune: Int, flags: Int): Frag = rune(intArrayOf(rune), flags)

    // flags : parser flags
    private fun rune(runes: IntArray, flags: Int): Frag {
        var flags = flags
        val f = newInst(Inst.RUNE)
        f.nullable = false
        val i = prog.getInst(f.i)
        i.runes = runes
        flags = flags and RE2.FOLD_CASE // only relevant flag is FoldCase
        if (runes.size != 1 || Unicode.simpleFold(runes[0]) == runes[0]) {
            flags = flags and RE2.FOLD_CASE.inv() // and sometimes not even that
        }
        i.arg = flags
        f.out = f.i shl 1
        // Special cases for exec machine.
        if (((flags and RE2.FOLD_CASE) == 0 && runes.size == 1) || (runes.size == 2 && runes[0] == runes[1])) {
            i.op = Inst.RUNE1
        } else if (runes.size == 2 && runes[0] == 0 && runes[1] == Unicode.MAX_RUNE) {
            i.op = Inst.RUNE_ANY
        } else if (runes.size == 4 && runes[0] == 0 && runes[1] == '\n'.code - 1 && runes[2] == '\n'.code + 1 &&
            runes[3] == Unicode.MAX_RUNE
        ) {
            i.op = Inst.RUNE_ANY_NOT_NL
        }
        return f
    }

    private fun compile(re: Regexp): Frag {
        when (re.op) {
            Regexp.Op.NO_MATCH -> return fail()
            Regexp.Op.EMPTY_MATCH -> return nop()
            Regexp.Op.LITERAL -> {
                if (re.runes!!.size == 0) {
                    return nop()
                } else {
                    var f: Frag? = null
                    for (r in re.runes!!) {
                        val f1 = rune(r, re.flags)
                        f = if (f == null) f1 else cat(f, f1)
                    }
                    return f!!
                }
            }
            Regexp.Op.CHAR_CLASS -> return rune(re.runes!!, re.flags)
            Regexp.Op.ANY_CHAR_NOT_NL -> return rune(ANY_RUNE_NOT_NL, 0)
            Regexp.Op.ANY_CHAR -> return rune(ANY_RUNE, 0)
            Regexp.Op.BEGIN_LINE -> return empty(Utils.EMPTY_BEGIN_LINE)
            Regexp.Op.END_LINE -> return empty(Utils.EMPTY_END_LINE)
            Regexp.Op.BEGIN_TEXT -> return empty(Utils.EMPTY_BEGIN_TEXT)
            Regexp.Op.END_TEXT -> return empty(Utils.EMPTY_END_TEXT)
            Regexp.Op.WORD_BOUNDARY -> return empty(Utils.EMPTY_WORD_BOUNDARY)
            Regexp.Op.NO_WORD_BOUNDARY -> return empty(Utils.EMPTY_NO_WORD_BOUNDARY)
            Regexp.Op.CAPTURE -> {
                val bra = cap(re.cap shl 1)
                val sub = compile(re.subs!![0]!!)
                val ket = cap((re.cap shl 1) or 1)
                return cat(cat(bra, sub), ket)
            }
            Regexp.Op.STAR -> return star(compile(re.subs!![0]!!), (re.flags and RE2.NON_GREEDY) != 0)
            Regexp.Op.PLUS -> return plus(compile(re.subs!![0]!!), (re.flags and RE2.NON_GREEDY) != 0)
            Regexp.Op.QUEST -> return quest(compile(re.subs!![0]!!), (re.flags and RE2.NON_GREEDY) != 0)
            Regexp.Op.CONCAT -> {
                if (re.subs!!.size == 0) {
                    return nop()
                } else {
                    var f: Frag? = null
                    for (sub in re.subs!!) {
                        val f1 = compile(sub!!)
                        f = if (f == null) f1 else cat(f, f1)
                    }
                    return f!!
                }
            }
            Regexp.Op.ALTERNATE -> {
                if (re.subs!!.size == 0) {
                    return nop()
                } else {
                    var f: Frag? = null
                    for (sub in re.subs!!) {
                        val f1 = compile(sub!!)
                        f = if (f == null) f1 else alt(f, f1)
                    }
                    return f!!
                }
            }
            else -> throw IllegalStateException("regexp: unhandled case in compile")
        }
    }

    companion object {
        fun compileRegexp(re: Regexp): Prog {
            val c = Compiler()
            val f = c.compile(re)
            c.prog.patch(f.out, c.newInst(Inst.MATCH).i)
            c.prog.start = f.i
            return c.prog
        }

        private val ANY_RUNE_NOT_NL = intArrayOf(0, '\n'.code - 1, '\n'.code + 1, Unicode.MAX_RUNE)
        private val ANY_RUNE = intArrayOf(0, Unicode.MAX_RUNE)
    }
}

// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../Prog.java.
package com.dccleaner.re2kt

/** A Prog is a compiled regular expression program. */
internal class Prog {
    var inst: Array<Inst?> = arrayOfNulls(10)
    var instSize = 0
    var start = 0 // index of start instruction
    var numCap = 2 // number of CAPTURE insts in re; 2 => implicit ( and ) for whole match $0

    // Returns the instruction at the specified pc.
    fun getInst(pc: Int): Inst = inst[pc]!!

    // Returns the number of instructions in this program.
    fun numInst(): Int = instSize

    // Adds a new instruction to this program, with operator |op| and |pc| equal to |numInst()|.
    fun addInst(op: Int) {
        if (instSize >= inst.size) {
            inst = inst.copyOf(inst.size * 2)
        }
        inst[instSize] = Inst(op)
        instSize++
    }

    // skipNop() follows any no-op or capturing instructions and returns the resulting instruction.
    fun skipNop(pc: Int): Inst {
        var pc = pc
        var i = inst[pc]!!
        while (i.op == Inst.NOP || i.op == Inst.CAPTURE) {
            i = inst[pc]!!
            pc = i.out
        }
        return i
    }

    // prefix() returns a pair of a literal string that all matches for the regexp must start with, and a boolean
    // which is true if the prefix is the entire match.  The string is returned by appending to |prefix|.
    fun prefix(prefix: StringBuilder): Boolean {
        var i = skipNop(start)

        // Avoid allocation of buffer if prefix is empty.
        if (!Inst.isRuneOp(i.op) || i.runes!!.size != 1) {
            return i.op == Inst.MATCH // (append "" to prefix)
        }

        // Have prefix; gather characters.
        while (Inst.isRuneOp(i.op) && i.runes!!.size == 1 && (i.arg and RE2.FOLD_CASE) == 0) {
            prefix.appendCodePoint(i.runes!![0]) // an int, not a byte.
            i = skipNop(i.out)
        }
        return i.op == Inst.MATCH
    }

    // startCond() returns the leading empty-width conditions that must be true in any match.
    // It returns -1 (all bits set) if no matches are possible.
    fun startCond(): Int {
        var flag = 0 // bitmask of EMPTY_* flags
        var pc = start
        loop@ while (true) {
            val i = inst[pc]!!
            when (i.op) {
                Inst.EMPTY_WIDTH -> flag = flag or i.arg
                Inst.FAIL -> return -1
                Inst.CAPTURE, Inst.NOP -> Unit // skip
                else -> break@loop
            }
            pc = i.out
        }
        return flag
    }

    // --- Patch list --- (see Prog.java)

    fun next(l: Int): Int {
        val i = inst[l shr 1]!!
        if ((l and 1) == 0) {
            return i.out
        }
        return i.arg
    }

    fun patch(l: Int, `val`: Int) {
        var l = l
        while (l != 0) {
            val i = inst[l shr 1]!!
            if ((l and 1) == 0) {
                l = i.out
                i.out = `val`
            } else {
                l = i.arg
                i.arg = `val`
            }
        }
    }

    fun append(l1: Int, l2: Int): Int {
        if (l1 == 0) {
            return l2
        }
        if (l2 == 0) {
            return l1
        }
        var last = l1
        while (true) {
            val next = next(last)
            if (next == 0) {
                break
            }
            last = next
        }
        val i = inst[last shr 1]!!
        if ((last and 1) == 0) {
            i.out = l2
        } else {
            i.arg = l2
        }
        return l1
    }

    override fun toString(): String {
        val out = StringBuilder()
        for (pc in 0 until instSize) {
            val len = out.length
            out.append(pc)
            if (pc == start) {
                out.append('*')
            }
            out.append("        ".substring(out.length - len)).append(inst[pc]).append('\n')
        }
        return out.toString()
    }
}

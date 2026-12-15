// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../Inst.java.
package com.dccleaner.re2kt

internal class Inst(var op: Int) {
    var out = 0 // all but MATCH, FAIL
    var arg = 0 // ALT, ALT_MATCH, CAPTURE, EMPTY_WIDTH
    var runes: IntArray? = null // length==1 => exact match, otherwise [lo,hi] pairs (hi inclusive)

    // MatchRune returns true if the instruction matches (and consumes) r.
    // It should only be called when op == InstRune.
    fun matchRune(r: Int): Boolean {
        val runes = runes!!
        // Special case: single-rune slice is from literal string, not char class.
        if (runes.size == 1) {
            val r0 = runes[0]
            if ((arg and RE2.FOLD_CASE) != 0) {
                return Unicode.equalsIgnoreCase(r0, r)
            }
            return r == r0
        }

        // Peek at the first few pairs.
        var j = 0
        while (j < runes.size && j <= 8) {
            if (r < runes[j]) {
                return false
            }
            if (r <= runes[j + 1]) {
                return true
            }
            j += 2
        }

        // Otherwise binary search.
        var lo = 0
        var hi = runes.size / 2
        while (lo < hi) {
            val m = lo + (hi - lo) / 2
            val c = runes[2 * m]
            if (c <= r) {
                if (r <= runes[2 * m + 1]) {
                    return true
                }
                lo = m + 1
            } else {
                hi = m
            }
        }
        return false
    }

    override fun toString(): String = when (op) {
        ALT -> "alt -> $out, $arg"
        ALT_MATCH -> "altmatch -> $out, $arg"
        CAPTURE -> "cap $arg -> $out"
        EMPTY_WIDTH -> "empty $arg -> $out"
        MATCH -> "match"
        FAIL -> "fail"
        NOP -> "nop -> $out"
        RUNE -> if (runes == null) "rune <null>"
        else "rune " + escapeRunes(runes!!) + (if ((arg and RE2.FOLD_CASE) != 0) "/i" else "") + " -> " + out
        RUNE1 -> "rune1 " + escapeRunes(runes!!) + " -> " + out
        RUNE_ANY -> "any -> $out"
        RUNE_ANY_NOT_NL -> "anynotnl -> $out"
        else -> throw IllegalStateException("unhandled case in Inst.toString")
    }

    companion object {
        const val ALT = 1
        const val ALT_MATCH = 2
        const val CAPTURE = 3
        const val EMPTY_WIDTH = 4
        const val FAIL = 5
        const val MATCH = 6
        const val NOP = 7
        const val RUNE = 8
        const val RUNE1 = 9
        const val RUNE_ANY = 10
        const val RUNE_ANY_NOT_NL = 11

        fun isRuneOp(op: Int): Boolean = RUNE <= op && op <= RUNE_ANY_NOT_NL

        // Returns an RE2 expression matching exactly |runes|.
        private fun escapeRunes(runes: IntArray): String {
            val out = StringBuilder()
            out.append('"')
            for (rune in runes) {
                Utils.escapeRune(out, rune)
            }
            out.append('"')
            return out.toString()
        }
    }
}

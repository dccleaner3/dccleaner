// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../Regexp.java.
package com.dccleaner.re2kt

/**
 * Regular expression abstract syntax tree. Produced by parser, used by compiler.
 * Debug printing (toString/appendTo) is not ported.
 */
internal class Regexp {
    enum class Op {
        NO_MATCH, // Matches no strings.
        EMPTY_MATCH, // Matches empty string.
        LITERAL, // Matches runes[] sequence
        CHAR_CLASS, // Matches Runes interpreted as range pair list
        ANY_CHAR_NOT_NL, // Matches any character except '\n'
        ANY_CHAR, // Matches any character
        BEGIN_LINE, // Matches empty string at end of line
        END_LINE, // Matches empty string at end of line
        BEGIN_TEXT, // Matches empty string at beginning of text
        END_TEXT, // Matches empty string at end of text
        WORD_BOUNDARY, // Matches word boundary `\b`
        NO_WORD_BOUNDARY, // Matches word non-boundary `\B`
        CAPTURE, // Capturing subexpr with index cap, optional name name
        STAR, // Matches subs[0] zero or more times.
        PLUS, // Matches subs[0] one or more times.
        QUEST, // Matches subs[0] zero or one times.
        REPEAT, // Matches subs[0] [min, max] times; max=-1 => no limit.
        CONCAT, // Matches concatenation of subs[]
        ALTERNATE, // Matches union of subs[]

        // Pseudo ops, used internally by Parser for parsing stack:
        LEFT_PAREN,
        VERTICAL_BAR;

        fun isPseudo(): Boolean = ordinal >= LEFT_PAREN.ordinal
    }

    var op: Op // operator
    var flags = 0 // bitmap of parse flags
    // subexpressions, if any. Null until set, like the Java original; the parser's free list stores null in subs[0].
    var subs: Array<Regexp?>? = null
    var runes: IntArray? = null // matched runes, for LITERAL, CHAR_CLASS
    var min = 0 // min for REPEAT
    var max = 0 // max for REPEAT
    var cap = 0 // capturing index, for CAPTURE
    var name: String? = null // capturing name, for CAPTURE
    var namedGroups: Map<String, Int> = emptyMap() // map of group name -> capturing index
    // Do update copy ctor when adding new fields!

    constructor(op: Op) {
        this.op = op
    }

    // Shallow copy constructor.
    constructor(that: Regexp) {
        this.op = that.op
        this.flags = that.flags
        this.subs = that.subs
        this.runes = that.runes
        this.min = that.min
        this.max = that.max
        this.cap = that.cap
        this.name = that.name
        this.namedGroups = that.namedGroups
    }

    fun reinit() {
        this.flags = 0
        subs = EMPTY_SUBS
        runes = null
        max = 0
        min = 0
        cap = 0
        name = null
        this.namedGroups = emptyMap()
    }

    // maxCap() walks the regexp to find the maximum capture index.
    fun maxCap(): Int {
        var m = 0
        if (op == Op.CAPTURE) {
            m = cap
        }
        val subs = subs
        if (subs != null) {
            for (sub in subs) {
                val n = sub!!.maxCap()
                if (m < n) {
                    m = n
                }
            }
        }
        return m
    }

    override fun hashCode(): Int {
        var hashcode = op.hashCode()
        when (op) {
            Op.END_TEXT -> hashcode += 31 * (flags and RE2.WAS_DOLLAR)
            Op.LITERAL, Op.CHAR_CLASS -> hashcode += 31 * runes.contentHashCode()
            Op.ALTERNATE, Op.CONCAT -> hashcode += 31 * subs.contentDeepHashCode()
            Op.STAR, Op.PLUS, Op.QUEST -> hashcode += 31 * (flags and RE2.NON_GREEDY) + 31 * subs!![0]!!.hashCode()
            Op.REPEAT -> hashcode += 31 * min + 31 * max + 31 * subs!![0]!!.hashCode()
            Op.CAPTURE -> hashcode += 31 * cap + 31 * (name?.hashCode() ?: 0) + 31 * subs!![0]!!.hashCode()
            else -> {}
        }
        return hashcode
    }

    // equals() returns true if this and that have identical structure.
    override fun equals(other: Any?): Boolean {
        if (other !is Regexp) {
            return false
        }
        val x = this
        val y = other
        if (x.op != y.op) {
            return false
        }
        when (x.op) {
            Op.END_TEXT ->
                // The parse flags remember whether this is \z or \Z.
                if ((x.flags and RE2.WAS_DOLLAR) != (y.flags and RE2.WAS_DOLLAR)) {
                    return false
                }
            Op.LITERAL, Op.CHAR_CLASS ->
                if (!(x.runes contentEquals y.runes)) {
                    return false
                }
            Op.ALTERNATE, Op.CONCAT -> {
                if (x.subs!!.size != y.subs!!.size) {
                    return false
                }
                for (i in 0 until x.subs!!.size) {
                    if (!x.subs!![i]!!.equals(y.subs!![i])) {
                        return false
                    }
                }
            }
            Op.STAR, Op.PLUS, Op.QUEST ->
                if ((x.flags and RE2.NON_GREEDY) != (y.flags and RE2.NON_GREEDY) ||
                    !x.subs!![0]!!.equals(y.subs!![0])
                ) {
                    return false
                }
            Op.REPEAT ->
                if ((x.flags and RE2.NON_GREEDY) != (y.flags and RE2.NON_GREEDY) ||
                    x.min != y.min ||
                    x.max != y.max ||
                    !x.subs!![0]!!.equals(y.subs!![0])
                ) {
                    return false
                }
            Op.CAPTURE ->
                if (x.cap != y.cap ||
                    x.name != y.name ||
                    !x.subs!![0]!!.equals(y.subs!![0])
                ) {
                    return false
                }
            else -> {}
        }
        return true
    }

    companion object {
        val EMPTY_SUBS: Array<Regexp?> = arrayOfNulls(0)
    }
}

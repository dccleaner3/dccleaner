// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../CharGroup.java.
package com.dccleaner.re2kt

internal class CharGroup private constructor(val sign: Int, val cls: IntArray) {
    companion object {
        private val code1 = intArrayOf(/* \d */ 0x30, 0x39)
        private val code2 = intArrayOf(/* \s */ 0x9, 0xa, 0xc, 0xd, 0x20, 0x20)
        private val code3 = intArrayOf(/* \w */ 0x30, 0x39, 0x41, 0x5a, 0x5f, 0x5f, 0x61, 0x7a)

        val PERL_GROUPS: HashMap<String, CharGroup> = HashMap<String, CharGroup>().apply {
            put("\\d", CharGroup(+1, code1))
            put("\\D", CharGroup(-1, code1))
            put("\\s", CharGroup(+1, code2))
            put("\\S", CharGroup(-1, code2))
            put("\\w", CharGroup(+1, code3))
            put("\\W", CharGroup(-1, code3))
        }

        private val code4 = intArrayOf(/* [:alnum:] */ 0x30, 0x39, 0x41, 0x5a, 0x61, 0x7a)
        private val code5 = intArrayOf(/* [:alpha:] */ 0x41, 0x5a, 0x61, 0x7a)
        private val code6 = intArrayOf(/* [:ascii:] */ 0x0, 0x7f)
        private val code7 = intArrayOf(/* [:blank:] */ 0x9, 0x9, 0x20, 0x20)
        private val code8 = intArrayOf(/* [:cntrl:] */ 0x0, 0x1f, 0x7f, 0x7f)
        private val code9 = intArrayOf(/* [:digit:] */ 0x30, 0x39)
        private val code10 = intArrayOf(/* [:graph:] */ 0x21, 0x7e)
        private val code11 = intArrayOf(/* [:lower:] */ 0x61, 0x7a)
        private val code12 = intArrayOf(/* [:print:] */ 0x20, 0x7e)
        private val code13 = intArrayOf(/* [:punct:] */ 0x21, 0x2f, 0x3a, 0x40, 0x5b, 0x60, 0x7b, 0x7e)
        private val code14 = intArrayOf(/* [:space:] */ 0x9, 0xd, 0x20, 0x20)
        private val code15 = intArrayOf(/* [:upper:] */ 0x41, 0x5a)
        private val code16 = intArrayOf(/* [:word:] */ 0x30, 0x39, 0x41, 0x5a, 0x5f, 0x5f, 0x61, 0x7a)
        private val code17 = intArrayOf(/* [:xdigit:] */ 0x30, 0x39, 0x41, 0x46, 0x61, 0x66)

        val POSIX_GROUPS: HashMap<String, CharGroup> = HashMap<String, CharGroup>().apply {
            put("[:alnum:]", CharGroup(+1, code4))
            put("[:^alnum:]", CharGroup(-1, code4))
            put("[:alpha:]", CharGroup(+1, code5))
            put("[:^alpha:]", CharGroup(-1, code5))
            put("[:ascii:]", CharGroup(+1, code6))
            put("[:^ascii:]", CharGroup(-1, code6))
            put("[:blank:]", CharGroup(+1, code7))
            put("[:^blank:]", CharGroup(-1, code7))
            put("[:cntrl:]", CharGroup(+1, code8))
            put("[:^cntrl:]", CharGroup(-1, code8))
            put("[:digit:]", CharGroup(+1, code9))
            put("[:^digit:]", CharGroup(-1, code9))
            put("[:graph:]", CharGroup(+1, code10))
            put("[:^graph:]", CharGroup(-1, code10))
            put("[:lower:]", CharGroup(+1, code11))
            put("[:^lower:]", CharGroup(-1, code11))
            put("[:print:]", CharGroup(+1, code12))
            put("[:^print:]", CharGroup(-1, code12))
            put("[:punct:]", CharGroup(+1, code13))
            put("[:^punct:]", CharGroup(-1, code13))
            put("[:space:]", CharGroup(+1, code14))
            put("[:^space:]", CharGroup(-1, code14))
            put("[:upper:]", CharGroup(+1, code15))
            put("[:^upper:]", CharGroup(-1, code15))
            put("[:word:]", CharGroup(+1, code16))
            put("[:^word:]", CharGroup(-1, code16))
            put("[:xdigit:]", CharGroup(+1, code17))
            put("[:^xdigit:]", CharGroup(-1, code17))
        }
    }
}

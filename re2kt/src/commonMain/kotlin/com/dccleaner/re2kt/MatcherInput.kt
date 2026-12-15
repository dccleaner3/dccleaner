// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../MatcherInput.java.
// Only the UTF-16 (CharSequence) input is ported; the UTF-8 byte[] input is not used here.
package com.dccleaner.re2kt

/** Abstract the representations of input text supplied to Matcher. */
internal abstract class MatcherInput {

    abstract fun asCharSequence(): CharSequence

    abstract fun length(): Int

    class Utf16MatcherInput(var charSequence: CharSequence) : MatcherInput() {
        override fun asCharSequence(): CharSequence = charSequence

        override fun length(): Int = charSequence.length
    }

    companion object {
        /** Return the MatcherInput for UTF_16 encoding. */
        fun utf16(charSequence: CharSequence): MatcherInput = Utf16MatcherInput(charSequence)
    }
}

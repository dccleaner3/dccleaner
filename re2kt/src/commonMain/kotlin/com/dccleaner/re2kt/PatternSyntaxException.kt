// Ported from google/re2j 1.8 (BSD, re2j/LICENSE) + dccleaner patches; keep in sync with re2j/src/.../PatternSyntaxException.java.
package com.dccleaner.re2kt

/** An exception thrown by the parser if the pattern was invalid (unchecked, like the Java original). */
public class PatternSyntaxException : RuntimeException {
    private val error: String // the nature of the error
    private val input: String // the partial input at the point of error.

    public constructor(error: String, input: String) : super("error parsing regexp: $error: `$input`") {
        this.error = error
        this.input = input
    }

    public constructor(error: String) : super("error parsing regexp: $error") {
        this.error = error
        this.input = ""
    }

    public fun getIndex(): Int = -1

    public fun getDescription(): String = error

    public fun getPattern(): String = input
}

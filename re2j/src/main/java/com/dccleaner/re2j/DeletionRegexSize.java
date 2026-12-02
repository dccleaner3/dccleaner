// dccleaner patch: added file.
package com.dccleaner.re2j;

/**
 * Size of the regex the compiler would expand, counted on the parse tree (repeats are not expanded yet, so nested
 * repeats are counted in microseconds). Counting characters of the pattern text instead was fooled by forms like
 * {@code a{500}(?i){166}} or {@code [[:alpha:][]...]} (2026-11-22 review, runner out of memory).
 */
public final class DeletionRegexSize {
  private static final long CAP = 1_000_000_000L;

  private DeletionRegexSize() {}

  /** @throws PatternSyntaxException if the pattern is not valid RE2 syntax. */
  public static long of(String pattern) {
    return size(Parser.parse(pattern, RE2.PERL));
  }

  private static long size(Regexp re) {
    long size = re.op == Regexp.Op.LITERAL && re.runes != null ? Math.max(1, re.runes.length) : 1;
    if (re.subs != null) {
      for (Regexp sub : re.subs) {
        size = Math.min(CAP, size + size(sub));
      }
    }
    if (re.op == Regexp.Op.REPEAT) {
      size = Math.min(CAP, size * Math.max(1, Math.max(re.min, re.max)) + 1);
    }
    return size;
  }
}

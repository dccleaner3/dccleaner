# re2j (patched copy)

Source: https://repo1.maven.org/maven2/com/google/re2j/re2j/1.8/re2j-1.8-sources.jar, package `com.google.re2j` → `com.dccleaner.re2j`.

Changes (search `dccleaner patch`):
- `Unicode.simpleFold`: fold only to a partner that folds back. Upstream loops forever on patterns like `(?i)\u1c80`
  because its own case-orbit table is older than the JDK's case mapping (found 2026-11-22).
- `DeletionRegexSize`: added, counts the parse-tree size before compiling (the app's regex size limit).

Kept byte-for-byte identical in `dccleaner` and `dccleaner-fast`.

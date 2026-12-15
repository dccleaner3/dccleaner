package com.dccleaner.re2kt

import kotlin.random.Random

/** 대조할 엔진(자바 re2j·코틀린 re2kt). 컴파일 오류는 PatternSyntaxException 문구 그대로 돌려준다. */
interface EngineUnderTest {
    /** 파서 트리 크기. 문법 오류면 그 오류 문구로 [SyntaxError]. */
    fun size(pattern: String): Long
    fun compile(pattern: String, flags: Int): Any
    /** 맞으면 (시작, 끝), 안 맞으면 null. */
    fun find(compiled: Any, text: String): Pair<Int, Int>?
}

class SyntaxError(message: String) : Exception(message)

/** 같은 시드로 모든 플랫폼에서 같은 식·글을 만든다(kotlin.random은 시드가 같으면 플랫폼과 상관없이 같은 수열). */
object Corpus {
    private val chars = listOf(
        "a", "A", "b", "B", "k", "K", "\u212A", "s", "S", "\u017F", "ß", "\u1E9E", "é", "É", "ㅋ", "ㅎ", "가", "힣", "Σ", "σ", "ς",
        "0", "9", "_", "-", " ", "\n", "\r", "\t", "😀", "\u1C80", "В", "в", "İ", "ı", "i", "I", "ǅ", "Ǆ", "ǆ", "µ", "Μ", "μ",
        "Å", "å", "\u212B", "ア", "一", "\u0085", "\u2028", "/", "!", "?", "ㅠ", "ㅇ"
    )
    private val tokens = listOf(
        ".", "\\d", "\\D", "\\w", "\\W", "\\s", "\\S", "\\b", "\\B", "^", "$", "\\A", "\\z", "[a-c]", "[^가-힣]", "[[:alpha:]]",
        "[[:^digit:]]", "\\pL", "\\p{Hangul}", "\\p{Greek}", "\\PN", "\\p{Lu}", "[\\p{Ll}x]", "(", ")", "(?:", "(?i)", "(?-i)", "(?s)",
        "(?m)", "(?i:", "(?P<n>", "(?U)", "|", "|", "*", "+", "?", "*?", "+?", "??", "{2}", "{1,3}", "{2,}", "{0}", "{0,1}", "\\Q", "\\E",
        "\\x{AC00}", "\\x41", "\\n", "\\.", "[", "]", "{", "}", "\\1", "(?=", "(?!", "(?<=", "\\K", "\\C", "[a-]", "[]a]", "[^\\n]",
        "\\pN", "[ㅋㅎ]", "[ -\u2800]", "\\x{1C80}", "[k-s]", "[^a]", "[[:space:]]", "\\v", "\\h", "(?i)\u1C80", "\\p{Han}", "\\pZ",
        "\\p{^Greek}", "\\P{Lu}", "[[:word:]]", "\\0", "\\8", "\\z", "\\Z", "\\G", "(?<n>", "(?#", "\\Pz", "\\p{Foo}", "x{1001}",
        "(a{100}){100}", ".{1,100}", "ㅋ{3,}", "[가-힣]+", "\\x{110000}", "\\x{D800}", "[\\d-z]", "[a-\\d]", "**", "(?i)k", "[[:alpha:][]"
    )

    private fun text(r: Random): String = buildString { repeat(r.nextInt(0, 12)) { append(chars[r.nextInt(chars.size)]) } }

    fun pattern(r: Random): String = buildString {
        repeat(r.nextInt(1, 9)) {
            append(if (r.nextInt(3) == 0) chars[r.nextInt(chars.size)] else tokens[r.nextInt(tokens.size)])
        }
    }

    /** 식 [patterns]개 × 글 [textsPer]개의 결과를 한 줄씩. 두 엔진의 줄이 모두 같아야 한다. */
    fun outcomes(engine: EngineUnderTest, seed: Int = 20261214, patterns: Int = 20_000, textsPer: Int = 8): Sequence<String> = sequence {
        val r = Random(seed)
        repeat(patterns) { n ->
            val p = pattern(r)
            val flags = r.nextInt(8) // CASE_INSENSITIVE 1 · DOTALL 2 · MULTILINE 4
            val texts = List(textsPer) { text(r) } + ""
            val head = "$n\u0001$p\u0001$flags\u0001"
            val size = try { engine.size(p) } catch (e: SyntaxError) { yield(head + "E " + e.message); return@repeat }
            if (size > 2_000) { yield(head + "L $size"); return@repeat }
            val compiled = try { engine.compile(p, flags) } catch (e: SyntaxError) { yield(head + "C " + e.message); return@repeat }
            yield(head + "S $size " + texts.joinToString(" ") { t -> engine.find(compiled, t)?.let { "${it.first},${it.second}" } ?: "-" })
        }
    }

    /** [outcomes]를 64비트 FNV-1a로 줄인 값. */
    fun digest(engine: EngineUnderTest): Long {
        var h = -0x340d631b7bdddcdbL
        for (line in outcomes(engine)) for (c in line) {
            h = (h xor c.code.toLong()) * 0x100000001b3L
            h = (h xor '\n'.code.toLong()) * 0x100000001b3L
        }
        return h
    }
}

/** 코틀린 re2kt. */
object KotlinEngine : EngineUnderTest {
    override fun size(pattern: String): Long = try { DeletionRegexSize.of(pattern) } catch (e: PatternSyntaxException) { throw SyntaxError(e.message ?: "") }
    override fun compile(pattern: String, flags: Int): Any =
        try { Pattern.compile(pattern, flags) } catch (e: PatternSyntaxException) { throw SyntaxError(e.message ?: "") }
    override fun find(compiled: Any, text: String): Pair<Int, Int>? =
        (compiled as Pattern).matcher(text).let { m -> if (m.find()) m.start() to m.end() else null }
}

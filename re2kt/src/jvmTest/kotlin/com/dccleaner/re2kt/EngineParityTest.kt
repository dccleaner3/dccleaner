package com.dccleaner.re2kt

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import com.dccleaner.re2j.DeletionRegexSize as JDeletionRegexSize
import com.dccleaner.re2j.Pattern as JPattern
import com.dccleaner.re2j.PatternSyntaxException as JPatternSyntaxException

/** 앱이 쓰는 자바 re2j. */
private object JavaEngine : EngineUnderTest {
    override fun size(pattern: String): Long = try { JDeletionRegexSize.of(pattern) } catch (e: JPatternSyntaxException) { throw SyntaxError(e.message ?: "") }
    override fun compile(pattern: String, flags: Int): Any =
        try { JPattern.compile(pattern, flags) } catch (e: JPatternSyntaxException) { throw SyntaxError(e.message ?: "") }
    override fun find(compiled: Any, text: String): Pair<Int, Int>? =
        (compiled as JPattern).matcher(text).let { m -> if (m.find()) m.start() to m.end() else null }
}

/** 코틀린 판(웹)이 앱의 자바 re2j와 같은 답을 내는지. */
class EngineParityTest {
    @Test fun corpusMatchesTheJavaEngineLineByLine() {
        val java = Corpus.outcomes(JavaEngine).iterator()
        val kotlin = Corpus.outcomes(KotlinEngine).iterator()
        var n = 0
        val kinds = HashMap<Char, Int>()
        var matched = 0
        while (java.hasNext()) {
            val line = java.next()
            assertEquals(line, kotlin.next())
            n++
            val result = line.split('\u0001')[3]
            kinds[result[0]] = (kinds[result[0]] ?: 0) + 1
            if (result[0] == 'S') matched += result.split(' ').drop(2).count { it != "-" }
        }
        assertEquals(java.hasNext(), kotlin.hasNext())
        assertEquals(20_000, n)
        println("corpus: $kinds, matches $matched")
        // 대조가 뜻있게: 문법 오류만이 아니라 컴파일·맞춤까지 간 식이 충분히 많아야 한다.
        assertTrue((kinds['S'] ?: 0) > 5_000 && (kinds['E'] ?: 0) > 1_000 && matched > 10_000, "$kinds $matched")
    }

    /** Wasm 시험([GoldenDigestTest])이 쓰는 값이 지금 자바 엔진 결과와 같은지. 앱 엔진이 바뀌면 여기서 먼저 깨진다. */
    @Test fun goldenDigestIsTheJavaEngines() {
        assertEquals(GOLDEN_DIGEST, Corpus.digest(JavaEngine), "GOLDEN_DIGEST를 이 값으로 바꾼다")
    }

    /** 대소문자 무시의 바탕(한 글자씩 접기)을 모든 코드 포인트에서 자바 판과 대조한다. 고친 무한 루프 글자(U+1C80) 포함. */
    @Test fun simpleFoldMatchesForEveryCodePoint() {
        val javaFold = Class.forName("com.dccleaner.re2j.Unicode").getDeclaredMethod("simpleFold", Int::class.javaPrimitiveType).apply { isAccessible = true }
        for (r in 0..0x10FFFF) assertEquals(javaFold.invoke(null, r) as Int, Unicode.simpleFold(r), "U+${r.toString(16)}")
    }

    /** 대소문자 바꾸기 표가 지금 JDK(앱 PC판 21)와 같은지. */
    @Test fun caseMappingIsTheJdks() {
        for (r in 0..0x10FFFF) {
            assertEquals(Character.toLowerCase(r), Characters.toLowerCase(r), "lower U+${r.toString(16)}")
            assertEquals(Character.toUpperCase(r), Characters.toUpperCase(r), "upper U+${r.toString(16)}")
        }
        for (r in 0..0xFF) assertEquals(Character.isUpperCase(r.toChar()), Characters.isUpperCaseLatin1(r))
    }
}

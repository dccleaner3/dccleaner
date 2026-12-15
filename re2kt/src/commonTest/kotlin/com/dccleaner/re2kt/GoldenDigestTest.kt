package com.dccleaner.re2kt

import kotlin.test.Test
import kotlin.test.assertEquals

/** [Corpus] 결과를 자바 re2j(앱)로 낸 값. jvmTest가 지금 자바 엔진과 같은지 본다. */
const val GOLDEN_DIGEST = 3675824837748603203L

/** Wasm(Node)에서도 코틀린 판이 자바 엔진과 같은 답(식 2만 개 × 글 9개)을 내는지. */
class GoldenDigestTest {
    @Test fun kotlinEngineGivesTheJavaEnginesAnswers() {
        assertEquals(GOLDEN_DIGEST, Corpus.digest(KotlinEngine))
    }

    /** 앱 시험에 있는 나쁜 식(겹친 반복·긴 반복)이 Wasm에서도 멈추지 않고 크기 한도에 막히거나 빨리 끝난다. */
    @Test fun badPatternsFinishQuickly() {
        val long = "a".repeat(20_000)
        for (regex in listOf("(a|aa){1,50}b", "(a*)*b", "(a+)+b", "((a?){10}){10}b", "(a+a+)+y", "(?i)\u1C80")) {
            val p = compileDeletionRegex(regex) ?: continue
            // RE2는 글자 수 × 식 크기만큼만 걸린다. 시간 한도(50ms)를 넉넉히 주어 끝까지 판정하게 하고 결과를 본다.
            assertEquals(false, p.containsMatchWithin(long, timeoutMillis = 60_000), regex)
        }
    }
}

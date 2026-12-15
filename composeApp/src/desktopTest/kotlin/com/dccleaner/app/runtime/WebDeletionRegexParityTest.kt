package com.dccleaner.app.runtime

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import com.dccleaner.re2kt.compileDeletionRegex as webCompile
import com.dccleaner.re2kt.deletionRegexProblem as webProblem
import com.dccleaner.re2kt.selectsForDeletion as webSelects

/**
 * 아이폰 유저스크립트(Wasm)의 정규식 규칙(re2kt `DeletionRules.kt`)이 앱의 공유 규칙(이 모듈 `Re2DeletionRegex.kt`)과
 * 같은 답을 내는지 무작위 입력으로 대조한다. 엔진 자체 대조는 re2kt `EngineParityTest`.
 */
class WebDeletionRegexParityTest {
    private val parts = listOf(
        "/", "/", "/i", "/ims", "/gi", "/I", "/x", "/view", "\\/", "광고", "공지|일기", "ㅋ{3,}", "^", "$", "\\z", "[$]", "\\$", "(?i)",
        "(?=a)", "\\1", "(", ")", "[", "]", "a*", "|", ".*", ".+", "(a{100}){100}", "k", "\u212A", "é", "\n", "\r", "\u0085", "\u2028",
        "\\W", "\\B", "[^\\w]", "&&", "[가-힣]+", "\\d", " ", "1", "\u1C80", "ß"
    )
    private val words = listOf("", "광고", "공지 사항", "오늘 일기", "ㅋㅋㅋ", "KELVIN \u212A", "É", "a\nb", "board/view", "/a/", "가".repeat(180),
        "ㅋ".repeat(200), "x\u0085", "1234", "\u1C80", "SS ß")

    @Test fun webRulesGiveTheAppsAnswers() {
        val r = Random(1214)
        repeat(30_000) {
            val text = buildString { repeat(r.nextInt(1, 6)) { append(parts[r.nextInt(parts.size)]) } }
            assertEquals(deletionRegexProblem(text), webProblem(text), text)
            val app = compileDeletionRegex(text)
            val web = webCompile(text)
            assertEquals(app == null, web == null, text)
            if (app == null || web == null) return@repeat
            assertEquals(app.pattern(), web.pattern(), text)
            assertEquals(app.flags(), web.flags(), text)
            for (w in words) for (negate in listOf(false, true)) for (cut in listOf(false, true)) {
                assertEquals(app.selectsForDeletion(w, negate, cut), web.webSelects(w, negate, cut), "$text / $w / $negate / $cut")
            }
        }
    }
}

package com.dccleaner.app.ui.recap

import com.dccleaner.app.ui.dialog.keepWords
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * " · "로 이은 화면 줄: 한 줄에 들면 그대로, 넘치면 "·" 없이 조각마다 한 줄, 조각이 넷 이상이면 "·"를 앞말에 붙여 이어 쓴다.
 * 글꼴에 따라 폭이 달라 실제로 재지 않고 넘침 판단만 바꿔 본다.
 */
class RecapDotsTest {
    private val marks = "ㅠ 12,345번 · ? 6,789번 · ! 1,000번"

    @Test fun keepsOneLineWhenItFits() = assertEquals(marks, recapDotLines(marks) { false })

    @Test fun putsEachPieceOnItsOwnLineWhenTooLong() =
        assertEquals("ㅠ 12,345번\n? 6,789번\n! 1,000번", recapDotLines(marks) { true })

    @Test fun leavesTextWithoutDotsAlone() = assertEquals("글댓비 1 : 6.3", recapDotLines("글댓비 1 : 6.3") { true })

    @Test fun longListsKeepTheDotWithTheWordBefore() {
        val many = "첫 댓글 · 갤러리 · 올해의 글 · 디시콘 · 댓글 숫자 · 자주 쓴 말"
        assertEquals(many.replace(" · ", " · ​"), recapDotLines(many) { true })
    }

    @Test fun fillTitleBreaksAfterTheLastDotOnlyWhenTooLong() {
        val title = "갤러리·자주 쓴 말·디시콘 채우는 중"
        assertEquals(title, recapFillTitleLines(title) { false })
        assertEquals("갤러리·자주 쓴 말·디시콘\n채우는 중", recapFillTitleLines(title) { true })
        // 화면은 단어 안을 붙인 글자(keepWords)를 넘긴다.
        val kept = title.keepWords()
        assertEquals(kept.substringBefore(" 채") + "\n채" + kept.substringAfter(" 채"), recapFillTitleLines(kept) { true })
        // "·"가 없는 제목(기다리는 중)은 그대로.
        assertEquals("디시 응답을 기다리고 있어요", recapFillTitleLines("디시 응답을 기다리고 있어요") { true })
    }
}

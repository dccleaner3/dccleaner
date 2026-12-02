package com.dccleaner.app.ui.screen

import kotlin.test.Test
import kotlin.test.assertEquals

class LocalRemainingTest {
    @Test fun resumedJobSubtractsOnlyThisRun() {
        // 로그인 정보는 이어 하기 전 지운 것이 이미 빠진 수(글 900개). 이번 실행에서 30개를 지웠으면 870개가 남는다.
        assertEquals(LocalRemaining(870, 0, false), localRemaining(emptyList(), "posting", 900, 400, deletedThisRun = 30, upperBound = false))
    }

    @Test fun laterPhasesCountInFullAndEarlierPhasesAreDone() {
        // 댓글 → 게시글 순서에서 댓글 단계면 게시글은 아직 다 남았다.
        assertEquals(LocalRemaining(900, 350, true), localRemaining(listOf("comment", "posting"), "comment", 900, 400, 50, true))
        // 게시글 단계로 넘어가면 댓글은 끝난 것이라 세지 않는다.
        assertEquals(LocalRemaining(890, 0, false), localRemaining(listOf("comment", "posting"), "posting", 900, 400, 10, false))
    }

    @Test fun neverBelowZero() {
        assertEquals(0L, localRemaining(emptyList(), "comment", 0, 5, 9, false).total)
    }
}

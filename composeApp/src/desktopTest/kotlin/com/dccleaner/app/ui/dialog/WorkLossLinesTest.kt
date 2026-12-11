package com.dccleaner.app.ui.dialog

import kotlin.test.Test
import kotlin.test.assertEquals

class WorkLossLinesTest {
    // 댓글 자동 정리는 받지도 않는다: 그것만 켜져 있으면(다른 일이 없으면) 로그아웃·앱 닫기에서 묻지 않는다.
    @Test fun nothingRunningAsksNothingEvenWithCommentCleanerOn() {
        assertEquals(emptyList(), workLossLines(guestbookSending = false, ranking = SubpageWork.NONE,
            userPosts = SubpageWork.NONE))
    }

    @Test fun listsWhatStopsAndWhatIsCleared() {
        assertEquals(
            listOf("삭제가 멈춰요", "방명록 보내기가 멈춰요", "갤창랭킹 결과가 지워져요", "반고닉 글 찾기가 멈춰요"),
            workLossLines(deleting = true, guestbookSending = true, ranking = SubpageWork.RESULT,
                userPosts = SubpageWork.RUNNING)
        )
        assertEquals(listOf("만들던 갤창랭킹이 멈춰요", "찾은 반고닉 글이 지워져요"),
            workLossLines(guestbookSending = false, ranking = SubpageWork.RUNNING,
                userPosts = SubpageWork.RESULT))
    }

    @Test fun listsTheRecap() {
        assertEquals(listOf("만들던 리캡이 멈춰요"), workLossLines(guestbookSending = false, ranking = SubpageWork.NONE,
            userPosts = SubpageWork.NONE, recap = SubpageWork.RUNNING))
        assertEquals(listOf("갤창랭킹 결과가 지워져요", "리캡 결과가 지워져요"), workLossLines(guestbookSending = false,
            ranking = SubpageWork.RESULT, userPosts = SubpageWork.NONE, recap = SubpageWork.RESULT))
    }

    @Test fun listsAGuestbookDraftOnlyWhenNotSending() {
        assertEquals(listOf("방명록에 써 둔 명단·메시지가 지워져요"), workLossLines(guestbookSending = false,
            ranking = SubpageWork.NONE, userPosts = SubpageWork.NONE, guestbookDraft = true))
        assertEquals(listOf("방명록 보내기가 멈춰요"), workLossLines(guestbookSending = true,
            ranking = SubpageWork.NONE, userPosts = SubpageWork.NONE, guestbookDraft = true))
    }
}

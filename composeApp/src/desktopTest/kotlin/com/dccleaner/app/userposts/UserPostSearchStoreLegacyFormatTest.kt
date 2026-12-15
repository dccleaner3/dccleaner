package com.dccleaner.app.userposts

import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.ranking.RankingGallery
import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

/** 옛 코드(java.time, 커밋 f2733784)가 실제로 쓴 저장 글자를 새 코드가 그대로 읽고 쓰는지. 초가 0이면 글자에서 초가 빠지는 점도 본다. */
class UserPostSearchStoreLegacyFormatTest {
    private val legacy = """{"v":1,"request":{"gallery":"https://gall.dcinside.com/mgallery/board/lists/?id=g","kind":"IP","value":"118.235","nickname":"ㅇㅇ"},"target":{"galleryId":"g","galleryKind":"MINOR","galleryName":"테스트 \"갤\"","coverUrl":"https://img/x.png","kind":"IP","value":"118.235","nickname":"ㅇㅇ"},"posts":[{"no":12,"title":"제목 \\ \"따옴표\"","subject":"말머리","kind":"IMAGE","recommended":true,"comments":3,"nick":"ㅇㅇ","uid":"","ip":"118.235","time":"2026-12-11T09:05:07","views":1234,"recommends":5},{"no":7,"title":"두 번째","subject":"","kind":"TEXT","recommended":false,"comments":0,"nick":"ㅇㅇ","uid":"","ip":"118.235","time":"2025-01-02T00:00","views":0,"recommends":0},{"no":8,"title":"초만 0","subject":"","kind":"TEXT","recommended":false,"comments":0,"nick":"ㅇㅇ","uid":"","ip":"118.235","time":"2025-03-04T23:59","views":1,"recommends":0},{"no":9,"title":"나노 없음 끝","subject":"","kind":"TEXT","recommended":false,"comments":0,"nick":"ㅇㅇ","uid":"","ip":"118.235","time":"2025-03-04T05:06:59","views":1,"recommends":0}],"progress":0.25,"checkedPosts":30000,"lastRoundEmpty":true,"error":"잠시 후 다시","cursor":{"window":"-40000","page":3,"windowLastPage":7,"totalPositions":50000,"rowsSeen":120,"rowsWithWriter":118,"exhausted":false}}"""

    private val gallery = RankingGallery("g", GalleryKind.MINOR, "테스트 \"갤\"", "https://img/x.png")
    private val target = UserPostTarget(gallery, UserPostTargetKind.IP, "118.235", "ㅇㅇ")
    private fun p(no: Long, title: String, kind: PostKind, rec: Boolean, c: Int, t: LocalDateTime, v: Int, r: Int, subject: String = "") =
        FoundPost(no, title, subject, kind, rec, c, "ㅇㅇ", "", "118.235", t, v, r)
    private val posts = listOf(
        p(12, "제목 \\ \"따옴표\"", PostKind.IMAGE, true, 3, LocalDateTime(2026, 12, 11, 9, 5, 7), 1234, 5, "말머리"),
        p(7, "두 번째", PostKind.TEXT, false, 0, LocalDateTime(2025, 1, 2, 0, 0), 0, 0),
        p(8, "초만 0", PostKind.TEXT, false, 0, LocalDateTime(2025, 3, 4, 23, 59, 0), 1, 0),
        p(9, "나노 없음 끝", PostKind.TEXT, false, 0, LocalDateTime(2025, 3, 4, 5, 6, 59), 1, 0))
    private val state = UserPostSearchState.Active(
        UserPostSearchRequest("https://gall.dcinside.com/mgallery/board/lists/?id=g", UserPostTargetKind.IP, "118.235", "ㅇㅇ"),
        target, posts, loading = false, exhausted = false, progress = 0.25f, lastRoundEmpty = true, error = "잠시 후 다시", checkedPosts = 30_000)
    private val cursor = SearchCursor("-40000", 3, 7, 50_000, 120, 118, false)

    @Test fun readsTextWrittenByTheOldCode() {
        val (back, backCursor) = requireNotNull(UserPostSearchStore.decode(legacy))
        assertEquals(state, back)
        assertEquals(cursor, backCursor)
    }

    @Test fun writesTheSameTextAsTheOldCode() {
        assertEquals(legacy, UserPostSearchStore.encode(state, cursor))
    }
}

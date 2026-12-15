package com.dccleaner.app.ranking

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** java.time/java.util.Base64 시절(커밋 f2733784)의 옛 코드가 실제로 쓴 저장 글자를 새 코드가 그대로 읽고 쓰는지. */
class GalleryRankingStoreLegacyFormatTest {
    private val legacy = """{"v":1,"input":"gall.dcinside.com/mgallery/board/lists/?id=test","period":"DAY","from":"2026-01-02","to":"2026-01-02","result":{"gallery":["test","MINOR","테스트 \"갤\"","https://dcimg.dcinside.com/cover.png"],"period":"DAY","from":"2026-01-02","to":"2026-01-02","posts":2,"comments":1,"skipped":false,"summary":[3,2,1,100.0,0,0,0.0],"popular":[[[1,"","철수(chulsoo)",0,2,false,0]],[[1,"","철수(chulsoo)",0,2,false,0]]],"keywords":[],"sorts":{"TIME":"0,1,2","POST":"0,1","COMMENT":"2","CONCEPT":"","NO_REPLY":"0","AVG_VIEWS":"","RECEIVED":"1","AVG_REPLIES":"","ANSWER_RATIO":"","RATIO":"","REAL":"2","DCCON":""},"icons":{"https://i/a.gif":"AQ==","https://i/b.gif":"Af8=","https://i/c.gif":"AP8H"},"cover":"//5+fwA=","users":3}}
["지나가던","5.6",1,1,0,2,0,[1439,1439],0,null,null,"",false,0,1,0,1,0,0,0,0]
["철수","chulsoo",1,1,0,1,0,[0,0],2,null,null,"",true,1,1,0,0,0,0,0,1]
["영희","younghee",1,0,1,0,1,[630,630],null,null,null,"",true,0,0,0,0,0,0,0,0]"""

    private fun expected(): GalleryRankingState.Done {
        val day = LocalDate(2026, 1, 2)
        val gallery = RankingGallery("test", GalleryKind.MINOR, "테스트 \"갤\"", "https://dcimg.dcinside.com/cover.png")
        val acc = GalleryRankingAggregator.Accumulator(day..day, setOf("갤기본닉"))
        acc.addPost(RankingPost(1, "철수", "chulsoo", "", NickType.HALF, LocalDateTime(2026, 1, 2, 0, 0), 2))
        acc.addPost(RankingPost(2, "지나가던", "", "5.6", NickType.ANON, LocalDateTime(2026, 1, 2, 23, 59), 0))
        acc.addComment(RankingComment("영희", "younghee", "", NickType.HALF, LocalDateTime(2026, 1, 2, 10, 30), "ㅋㅋ").copy(postNo = 1), 0L)
        val icons = mapOf("https://i/a.gif" to byteArrayOf(1), "https://i/b.gif" to byteArrayOf(1, -1), "https://i/c.gif" to byteArrayOf(0, -1, 7))
        return GalleryRankingState.Done(GalleryRankingRequest("gall.dcinside.com/mgallery/board/lists/?id=test", RankingPeriod.DAY, day..day),
            acc.result(gallery, RankingPeriod.DAY, Int.MAX_VALUE, skipComments = false).copy(icons = icons, cover = byteArrayOf(-1, -2, 126, 127, 0)))
    }

    @Test fun readsTextWrittenByTheOldCode() {
        val want = expected()
        val back = assertNotNull(GalleryRankingStore.decode(legacy))
        assertEquals(LocalDate(2026, 1, 2), back.request.dates.start)
        assertEquals(want.request, back.request)
        assertEquals(want.result.copy(icons = emptyMap(), cover = null), back.result.copy(icons = emptyMap(), cover = null))
        assertEquals(want.result.icons.keys, back.result.icons.keys)
        want.result.icons.forEach { (url, bytes) -> assertContentEquals(bytes, back.result.icons[url], url) } // 패딩 0·1·2개
        assertContentEquals(want.result.cover, back.result.cover) // '/'·'+' 들어간 Base64
    }

    @Test fun writesTheSameTextAsTheOldCode() {
        assertEquals(legacy, GalleryRankingStore.encode(expected()))
    }
}

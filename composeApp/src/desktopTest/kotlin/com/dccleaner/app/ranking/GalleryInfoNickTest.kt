package com.dccleaner.app.ranking

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GalleryInfoNickTest {
    // 로그인한 채 받은 글쓰기 페이지(아이폰 사파리판): 기본 닉 칸 없이 광고 설정 안 갤 정보에만 남는다(2026-12-15 시뮬레이터에서 받은 모양).
    private val loggedIn = """<input name="nick" type="text" id="bnikname" title="차단 닉네임 입력" class="intxt">
        <script>{"platform":"pc","gallery":{"id":"baseball_new13","contextId":"sports,baseball,kbo,baseball_new13,tag_main","type":"G","nick":"야갤러"},"slots":{}}</script>"""

    @Test
    fun readsTheDefaultNickFromTheGalleryInfoWhenTheWriteFormHasNone() {
        assertNull(RankingHtml.defaultNick(loggedIn))
        assertEquals("야갤러", galleryInfoNick(loggedIn, "baseball_new13"))
    }

    @Test
    fun ignoresOtherGalleriesAndEscapes() {
        assertNull(galleryInfoNick(loggedIn, "programming"))
        assertEquals("프갤러", galleryInfoNick(""""gallery":{"id":"programming","nick":"프갤러"}""", "programming"))
        assertNull(galleryInfoNick(""""gallery":{"id":"programming","nick":""}""", "programming"))
        assertNull(galleryInfoNick("<html></html>", "programming"))
    }
}

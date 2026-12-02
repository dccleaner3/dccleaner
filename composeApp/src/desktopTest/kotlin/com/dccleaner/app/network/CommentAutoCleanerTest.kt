package com.dccleaner.app.network

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CommentAutoCleanerTest {
    @Test
    fun matchesAnyKeywordIgnoringCaseAndBlanks() {
        assertTrue(commentContainsBlockedKeyword("광고 TeSt 댓글", listOf("", "test")))
        assertFalse(commentContainsBlockedKeyword("일반 댓글", listOf("광고", "도배")))
    }

    @Test
    fun matchesMultipleRegexRulesWithoutChangingLiteralKeywords() {
        val patterns = commentCleanerPatterns(listOf("광고", "정규식:홍보\\d+", "정규식:도배|스팸"))
        assertTrue(commentContainsBlockedKeyword("홍보123 댓글", listOf("광고"), patterns))
        assertTrue(commentContainsBlockedKeyword("SPAM 댓글", emptyList(), commentCleanerPatterns(listOf("정규식:spam"))))
        assertFalse(commentContainsBlockedKeyword("광고123 댓글", listOf("광고\\d+"), emptyList()))
        assertFailsWith<IllegalArgumentException> { commentCleanerPatterns(listOf("정규식:")) }
        assertFailsWith<IllegalArgumentException> { commentCleanerPatterns(listOf("정규식:[")) }
    }

    @Test
    fun parsesVisibleCommentsAndSkipsDeletedComments() {
        val page = parseMonitoredCommentPage(
            """{"total_cnt":"101","comments":[{"no":"7","memo":"광고<br>댓글","del_yn":"N"},{"no":"8","memo":"삭제됨","del_yn":"Y"}]}"""
        )

        assertTrue(page != null && page.totalCount == 101)
        assertTrue(page.comments.single() == MonitoredPostComment("7", "광고 댓글"))
    }

    @Test
    fun readsWriterAndDcconsFromComments() {
        // 움직이는 콘은 data-src(콘 주소)와 <source>(뒤에 더 붙은 주소)가 다르다. 콘 주소만 써야 팩 목록과 맞는다.
        val page = parseMonitoredCommentPage("""{"comments":[
            {"no":"1","user_id":"Abc123","name":"고닉","ip":"","memo":"<img class=\"written_dccon \" src=\"https://dcimg5.dcinside.com/dccon.php?no=aaa111\" alt=\"리라\">"},
            {"no":"2","user_id":"","name":"ㅇㅇ","ip":"118.235","memo":"<video class=\"written_dccon bigdccon\" data-src=\"https://dcimg5.dcinside.com/dccon.php?no=bbb222\" alt=\"30\"><source src=\"https://dcimg5.dcinside.com/dccon.php?no=bbb222ffff\"></video>"}
        ]}""")!!
        assertEquals(listOf(DcconRef("aaa111", "리라")), page.comments[0].dccons)
        assertEquals("Abc123", page.comments[0].userId)
        assertEquals(listOf(DcconRef("bbb222", "30")), page.comments[1].dccons)
        assertEquals("118.235", page.comments[1].ip)
        assertEquals("ㅇㅇ", page.comments[1].nick)
    }

    @Test
    fun readsBlockedUserLines() {
        assertEquals("유저:abc1234", blockedIdRule(" ABC1234 "))
        assertEquals("유저:abc1234", blockedIdRule("https://gallog.dcinside.com/abc1234/posting"))
        assertEquals("유저:abc1234", blockedIdRule("m.dcinside.com/gallog/abc1234"))
        assertNull(blockedIdRule("닉네임만"))
        assertEquals("IP:118.235", blockedIpRule("118.235"))
        assertEquals("IP:118.235", blockedIpRule("118.235.12.34")) // 댓글엔 앞 두 자리만 보인다
        assertEquals("유저:ㅇㅇ(118.235)", blockedIpRule("ㅇㅇ (118.235)"))
        assertNull(blockedIpRule("118"))
        assertNull(blockedIpRule("300.1"))
        assertNull(blockedIpRule("ㅇㅇ(118)"))
        assertEquals("닉:광고봇", blockedNickRule(" 광고봇 "))
        assertNull(blockedNickRule("  "))
    }

    @Test
    fun matchesPeopleDcconsAndWordsFromOneRuleList() {
        val rules = CommentRules(listOf("광고", "정규식:홍보\\d+", "유저:abc1234", "유저:ㅇㅇ(118.235)", "디시콘:aaa111"))
        fun comment(text: String = "", id: String = "", nick: String = "", ip: String = "", dccon: String? = null) =
            MonitoredPostComment("1", text, id, nick, ip, listOfNotNull(dccon?.let { DcconRef(it) }))
        assertTrue(rules.matches(comment("광고 댓글")))
        assertTrue(rules.matches(comment("홍보12")))
        assertTrue(rules.matches(comment("안녕", id = "ABC1234")))
        assertTrue(rules.matches(comment("안녕", nick = "ㅇㅇ", ip = "118.235")))
        assertTrue(rules.matches(comment(dccon = "aaa111")))
        // 닉만 같은 다른 대역 유동, 다른 콘, 식별코드가 있는 같은 닉은 지우지 않는다.
        assertFalse(rules.matches(comment("안녕", nick = "ㅇㅇ", ip = "39.7")))
        assertFalse(rules.matches(comment(dccon = "aaa1112")))
        assertFalse(rules.matches(comment("안녕", id = "other", nick = "ㅇㅇ", ip = "118.235")))
        // 규칙 줄 머리는 낱말로 쓰이지 않는다("유저:" 글자가 든 댓글을 지우지 않음).
        assertFalse(rules.matches(comment("유저:abc1234 디시콘:aaa111")))
    }

    @Test
    fun matchesIpRangeAndNicknameLikeDcBlockSettings() {
        val rules = CommentRules(listOf("IP:39.7", "닉:광고봇"))
        fun comment(id: String = "", nick: String = "", ip: String = "") = MonitoredPostComment("1", "안녕", id, nick, ip)
        // IP는 그 대역 유동이면 닉 상관없이, 닉네임은 고닉·유동 상관없이.
        assertTrue(rules.matches(comment(nick = "ㅇㅇ", ip = "39.7")))
        assertTrue(rules.matches(comment(nick = "아무개", ip = "39.7")))
        assertTrue(rules.matches(comment(id = "bot1", nick = "광고봇")))
        assertTrue(rules.matches(comment(nick = " 광고봇 ", ip = "1.2")))
        assertFalse(rules.matches(comment(nick = "ㅇㅇ", ip = "39.70")))
        assertFalse(rules.matches(comment(id = "abc", nick = "고닉")))
        assertFalse(rules.matches(comment(nick = "광고봇2", ip = "1.2")))
        assertFalse(rules.matches(comment())) // 닉·IP가 빈 댓글
    }

    @Test
    fun readsDcconPackageDetail() {
        val pack = parseDcconPackage("""{"info":{"package_idx":"167449","title":"정하연콘3"},"detail":[{"path":"p1"},{"path":"p2"}]}""")
        assertEquals(DcconPackage("167449", "정하연콘3", listOf("p1", "p2")), pack)
        assertNull(parseDcconPackage("fail"))
        assertNull(parseDcconPackage("""{"info":{"package_idx":"1","title":"빈 팩"},"detail":[]}"""))
    }

    @Test
    fun readsTwoDcconsInOneCommentAndEscapedUrls() {
        val page = parseMonitoredCommentPage("""{"comments":[{"no":"1","memo":"<img class=\"written_dccon\" src=\"https://dcimg5.dcinside.com/dccon.php?no=aaa&amp;x=1\"><img class=\"written_dccon\" src=\"https://dcimg5.dcinside.com/dccon.php?no=bbb\">"}]}""")!!
        assertEquals(listOf("aaa", "bbb"), page.comments.single().dccons.map { it.path })
        // 이름·IP가 비어 있는 댓글은 유동 규칙에 걸리지 않는다.
        assertFalse(CommentRules(listOf("유저:ㅇㅇ(118.235)")).matches(MonitoredPostComment("1", "")))
    }
}

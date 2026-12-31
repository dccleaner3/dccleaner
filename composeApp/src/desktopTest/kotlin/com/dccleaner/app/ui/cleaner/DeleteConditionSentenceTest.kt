package com.dccleaner.app.ui.cleaner

import com.dccleaner.app.model.CollectedPost
import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.PostDetails
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.network.CleanerPort
import com.dccleaner.app.runtime.DccleanerExecutionTiming
import com.dccleaner.app.runtime.DccleanerTaskController
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 삭제 설정 카드의 글(맨 위 문장·조건 줄·"남겨요" 줄)이 말하는 대상과 실제 엔진이 지우는 대상이 모든 조건 조합에서 같은지.
 * 글만 읽어 고른 번호와, 디시 요청만 가짜로 두고 엔진을 돌려 지운 번호를 맞춰 본다.
 */
class DeleteConditionSentenceTest {
    private data class Item(val no: String, val age: Long?, val text: String, val details: PostDetails, val mine: Boolean, val dccon: Boolean)

    /** 기준값 바로 아래와 기준값(경계)을 모두 섞은 글·댓글. 갤로그 한 쪽처럼 오래된 것부터 두고, 날짜를 못 읽은 것도 넣는다. */
    private fun items(texts: List<String>) = buildList {
        for (age in listOf(DAYS.toLong(), DAYS - 1L, null)) for (text in texts)
            for (r in listOf(9, 10)) for (c in listOf(4, 5)) for (v in listOf(999, 1000)) for (mine in listOf(true, false))
                // 디시콘만 단 댓글은 목록에 글자가 없다.
                add(Item("${1000 + size}", age, text, PostDetails(r, c, v), mine, dccon = text.isEmpty()))
    }
    private val posts = items(listOf("광고 글", "그냥 글"))
    private val comments = items(listOf("광고 글", "그냥 글", "그냥 " + "가".repeat(180) + " 광고", "그냥 " + "가".repeat(180), ""))

    private class FakeDc(private val all: List<Item>, private val user: String) : CleanerPort {
        private val byNo = all.associateBy { it.no }
        private val queue = ArrayDeque<String>()
        val deleted = mutableSetOf<String>()
        private fun url(no: String) = "https://gall.dcinside.com/board/view/?id=g&no=$no"
        private fun item(url: String) = byNo[url.substringAfter("no=")]

        @Synchronized override fun getPostListSize() = queue.size
        @Synchronized override fun getFirstPost() = queue.firstOrNull()
        @Synchronized override fun removeFirstPost() { queue.removeFirstOrNull() }
        @Synchronized override fun clearPostData() = queue.clear()
        @Synchronized override fun importCollectedPosts(posts: List<CollectedPost>) { queue.clear(); posts.forEach { queue.addLast(it.postNo) } }
        override fun exportCollectedPosts(postNumbers: List<String>) = postNumbers.map { CollectedPost(it, url(it)) }
        override suspend fun getPageCount(gno: String, postType: String) = 1
        override suspend fun getPostList(gno: String, postType: String, page: Int, cachePostData: Boolean): PostListResult {
            val shown = if (page > 1) emptyList() else synchronized(this) { all.filter { it.no !in deleted } }
            return PostListResult.Success(shown.map { it.no }, true, shown.size, shown.map { CollectedPost(it.no, url(it.no)) })
        }
        @Synchronized private fun remove(no: String) { deleted += no }
        override suspend fun deletePost(postNo: String, postType: String, solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult {
            remove(postNo)
            return DeleteResult.Success(emptyMap())
        }
        override suspend fun getPostDetails(postUrl: String) = item(postUrl)?.details
        override suspend fun getPostWriterUid(postUrl: String) = if (item(postUrl)?.mine == true) user else "someone"
        override suspend fun recordCleanerRunGuestbookLog(deletedPosts: Int, deletedComments: Int, onProgress: (String) -> Unit) = true
        override fun getPostUrl(postNo: String) = url(postNo)
        override fun isPostDccon(postNo: String) = byNo[postNo]?.dccon == true
        override fun getPostText(postNo: String) = byNo[postNo]?.text.orEmpty()
        override fun getUserId() = user
        override fun getPostAgeDays(postNo: String) = byNo[postNo]?.age
        override fun has2CaptchaKey() = false
        override fun restore2CaptchaKey(key: String) = Unit
    }

    /** 한 문장이 말하는 조건. 모르는 말이 하나라도 섞이면 실패한다. null("조건 없이 모두 지워요")이면 전부. */
    private fun sentenceMatches(sentence: String, posting: Boolean, regex: String): (Item) -> Boolean {
        val item = if (posting) "글" else "댓글"
        val field = if (posting) "제목" else "내용"
        val first = """(?:(작성 후 (\d+)일 지[난났]고?|최근 (\d+)일 안에 [쓴썼]고?) ?)?(?:${field}이 (?:‘.+?’ )?정규식과 (맞는|맞지 않는) ?)?"""
        val second = if (posting) """(?:(?:추천 (\d+)개 미만)?(?:이고 )?(?:댓글 (\d+)개 미만)?(?:이고 )?(?:조회 (\d+)회 미만)?인 글)?"""
            else """(내 글에 단 댓글)?( 또는 )?(디시콘 댓글)?"""
        val match = assertNotNull(Regex("^$first(?:$item 중 )?$second(?:$item)?만 지워요$").find(sentence.replace('\u00A0', ' ')
            // 기호 없는 말은 다른 문장으로 보인다. 뜻은 같아야 한다.
            .replace(Regex("에 ‘.+?’ 글자가 (?:하나도 )?안 들어간"), "이 정규식과 맞지 않는").replace(Regex("에 ‘.+?’ 글자가 들어간"), "이 정규식과 맞는")), "읽을 수 없는 문장: $sentence")
        val g = match.groupValues
        return { i ->
            (g[2].isEmpty() || i.age != null && i.age >= g[2].toLong()) && (g[3].isEmpty() || i.age != null && i.age < g[3].toLong()) &&
                (g[4].isEmpty() || Regex(regex).containsMatchIn(i.text) == (g[4] == "맞는")) &&
                if (posting) (g[5].isEmpty() || i.details.recommendCount!! < g[5].toInt()) && (g[6].isEmpty() || i.details.commentCount!! < g[6].toInt()) &&
                    (g[7].isEmpty() || i.details.viewCount!! < g[7].toInt())
                else g[5].isEmpty() && g[7].isEmpty() || g[5].isNotEmpty() && i.mine || g[7].isNotEmpty() && i.dccon
        }
    }

    /** 화면에 보이는 글(맨 위 문장, 켜진 조건 줄, "남겨요" 줄)만 보고 지울 번호를 고른다. */
    private fun selectedBy(headline: String?, rows: List<String>, switches: List<String>, note: String?, posting: Boolean): Set<String> {
        val items = if (posting) posts else comments
        val item = if (posting) "글" else "댓글"
        // 정규식은 줄에 있는 것을 쓴다(문장에서는 길면 빠진다).
        val regex = rows.firstOrNull { '\n' in it }?.substringAfter('\n')
            ?: rows.firstNotNullOfOrNull { row -> Regex("‘(.+?)’").findAll(row).map { it.groupValues[1] }.toList().takeIf { it.isNotEmpty() }?.joinToString("|") }.orEmpty()
        val counted = headline?.let { Regex("^조건 (\\d+)개에 모두 맞는 ${item}만 지워요$|^조건 (\\d+)개에 모두 맞고\n(.+)이면 지워요$").find(it) }
        val tests = when {
            headline == null -> emptyList()
            counted == null -> listOf(sentenceMatches(headline, posting, regex))
            else -> {
                val rest = counted.groupValues[3].let { if (it.isEmpty()) it else it + "만 지워요" }
                val all = rows.map { it.substringBefore('\n') } + if (rest.isEmpty()) switches else emptyList()
                assertEquals(all.size, (counted.groupValues[1] + counted.groupValues[2]).toInt(), "문장이 센 수와 켜진 줄 수: $headline")
                (all.map { it.removeSuffix("만") + "만 지워요" } + listOf(rest).filter { it.isNotEmpty() }).map { sentenceMatches(it, posting, regex) }
            }
        }
        return items.filter { i ->
            tests.all { it(i) } && note?.removePrefix("남겨요 · ")?.split(", ").orEmpty().none { when (it) {
                "180자 이상인 긴 댓글" -> i.text.length >= 180
                "디시콘만 단 댓글" -> i.text.isEmpty()
                else -> error("모르는 줄: $it")
            } }
        }.map { it.no }.toSet()
    }

    @Test fun everyCombinationSaysWhatTheEngineDeletes() = runBlocking {
        val onOff = listOf(false, true)
        var run = 0
        for (posting in onOff) for (recent in listOf(null, false, true)) for (negate in listOf(null, false, true))
            for (regex in if (negate == null) listOf("") else listOf("광고", "홍보|광고", "광고$", LONG_REGEX))
                for (a in onOff) for (b in onOff) for (c in if (posting) onOff else listOf(false)) {
                    // a·b·c: 글은 추천·댓글·조회, 댓글은 내 글·디시콘.
                    val options = buildList {
                        if (posting && a) add(DeleteFilterOption(DeleteFilterType.RECOMMEND, "10"))
                        if (posting && b) add(DeleteFilterOption(DeleteFilterType.COMMENT_COUNT, "5"))
                        if (c) add(DeleteFilterOption(DeleteFilterType.VIEW_COUNT, "1000"))
                        if (negate != null) add(DeleteFilterOption(if (posting) DeleteFilterType.POST_TITLE_REGEX else DeleteFilterType.COMMENT_CONTENT_REGEX, regex, negate = negate))
                        if (recent != null) add(DeleteFilterOption(DeleteFilterType.AGE_DAYS, "$DAYS", recentOnly = recent))
                    }
                    val headline = if (posting) postConditionHeadline(options) else commentConditionHeadline(options, a, b)
                    val rows = options.map { it.valueText(if (posting) "글" else "댓글") }
                    val switches = if (posting) emptyList() else listOfNotNull("내 글에 단 댓글만".takeIf { a }, "디시콘 댓글만".takeIf { b })
                    val note = if (posting) null else commentKeepNote(options)
                    // 조건으로 남긴 글 기억은 계정마다 따로라 조합마다 다른 계정으로 돌린다.
                    val dc = FakeDc(if (posting) posts else comments, "sentence-test-${run++}")
                    val controller = DccleanerTaskController(timing = DccleanerExecutionTiming.Immediate).also { it.setCleaner(dc) }
                    try {
                        controller.startDeletion(
                            listOf("g"), if (posting) "posting" else "comment", mapOf("g" to "갤"), recordGuestbookLog = false,
                            recommendFilterEnabled = posting && a, minRecommendToKeep = if (posting && a) 10 else -1,
                            commentFilterEnabled = posting && b, minCommentToKeep = if (posting && b) 5 else -1,
                            viewFilterEnabled = c, minViewToKeep = if (c) 1000 else -1,
                            postContentFilterEnabled = posting && negate != null, postContentRegex = if (posting) regex else "",
                            postContentRegexNegate = posting && negate == true,
                            commentContentFilterEnabled = !posting && negate != null, commentRegexFilter = if (posting) "" else regex,
                            commentContentRegexNegate = !posting && negate == true,
                            myPostFilterEnabled = !posting && a, dcconOnlyFilterEnabled = !posting && b,
                            dateFilterEnabled = recent != null, minPostAgeDaysToDelete = if (recent != null) DAYS else -1, dateRecentOnly = recent == true
                        )
                        withTimeout(30_000) { while (!controller.isCompleted.value) delay(2) }
                        assertEquals(selectedBy(headline, rows, switches, note, posting), synchronized(dc) { dc.deleted.toSet() }, "문장: $headline, 줄: $rows $switches $note")
                    } finally { controller.close() }
                }
        assertEquals(3 * 9 * 8 + 3 * 9 * 4, run)
    }

    @Test fun longRegexIsLeftOutWholeNotCut() {
        val options = listOf(DeleteFilterOption(DeleteFilterType.POST_TITLE_REGEX, LONG_REGEX, negate = true))
        assertEquals("제목이 정규식과 맞지\u00A0않는 글만 지워요", postDeleteConditionSummary(options)?.withoutLongRegex(options))
        assertTrue(LONG_REGEX.length > 20)
    }

    private companion object {
        const val DAYS = 30
        const val LONG_REGEX = "광고|홍보합니다|판매합니다|구매합니다|무료나눔"
    }
}

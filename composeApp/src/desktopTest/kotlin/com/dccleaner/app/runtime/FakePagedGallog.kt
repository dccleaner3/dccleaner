package com.dccleaner.app.runtime

import com.dccleaner.app.model.CollectedPost
import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.PostDetails
import com.dccleaner.app.model.PostListResult
import com.dccleaner.app.network.CleanerPort
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 가짜 갤로그: [items]는 최신순(번호 to 쓴 지 며칠), 한 쪽 [pageSize]개, 실제처럼 쪽 안은 오래된 것부터 돌려준다.
 * 지우면 뒤 글이 앞 쪽으로 당겨진다. [onList]는 목록 요청 전마다 불러 실패(false)를 주거나 새 글을 끼울 수 있다.
 * 글마다 제목([texts])·추천 등([details])·원글 글쓴이([writers])·삭제 답([deleteAnswer])을 바꿀 수 있다.
 */
internal class FakePagedGallog(items: List<Pair<String, Long?>>, val pageSize: Int = 3) : CleanerPort {
    private val ages = items.toMap().toMutableMap()
    val live = items.map { it.first }.toMutableList()
    private val queue = ArrayDeque<String>()
    /** 지워진 번호(성공한 삭제만, 순서대로). */
    val deletes = CopyOnWriteArrayList<String>()
    /** 삭제 요청을 보낸 번호(실패 포함). */
    val attempts = CopyOnWriteArrayList<String>()
    /** 읽은 목록 쪽(실패한 요청은 빼고). */
    val pages = CopyOnWriteArrayList<Int>()
    /** 글 상세를 연 번호. */
    val detailReads = CopyOnWriteArrayList<String>()
    var onList: FakePagedGallog.(page: Int) -> Boolean = { true }
    var texts: Map<String, String> = emptyMap()
    var details: (String) -> PostDetails? = { PostDetails(0, 0, 0) }
    var writers: (String) -> String? = { "tester" }
    var deleteAnswer: (String) -> DeleteResult = { DeleteResult.Success(emptyMap()) }
    /** 방명록 가동 기록을 쓰기 직전에 부른다(그 단계에서 붙잡아 두려고). */
    var onGuestbook: () -> Unit = {}

    @Synchronized fun insertNewest(no: String, age: Long) { ages[no] = age; live.add(0, no) }

    private fun url(no: String) = "https://gall.dcinside.com/board/view/?id=g&no=$no"
    private fun noOf(url: String) = url.substringAfterLast("no=")

    override suspend fun deletePost(postNo: String, postType: String, solveCaptcha: Boolean, deleteQuestionPosts: Boolean): DeleteResult =
        synchronized(this) {
            attempts += postNo
            deleteAnswer(postNo).also { if (it is DeleteResult.Success) { deletes += postNo; live.remove(postNo) } }
        }

    override suspend fun getPageCount(gno: String, postType: String): Int = synchronized(this) { maxOf(1, (live.size + pageSize - 1) / pageSize) }

    override suspend fun getPostList(gno: String, postType: String, page: Int, cachePostData: Boolean): PostListResult {
        // 시작 기준(전체 목록 1쪽)을 읽는 요청은 세지 않고 늘 답한다. 기준은 KeepNewItemsTest가 본다.
        if (gno.isEmpty()) return synchronized(this) { PostListResult.Success(live.take(pageSize).reversed()) }
        if (!onList(page)) return PostListResult.Failed
        pages += page
        val (shown, total) = synchronized(this) { live.drop((page - 1) * pageSize).take(pageSize).reversed() to live.size }
        return PostListResult.Success(shown, true, total, shown.map { CollectedPost(it, url(it)) })
    }

    override suspend fun getPostDetails(postUrl: String): PostDetails? = noOf(postUrl).let { detailReads += it; details(it) }
    override suspend fun getPostWriterUid(postUrl: String) = writers(noOf(postUrl))
    override suspend fun recordCleanerRunGuestbookLog(deletedPosts: Int, deletedComments: Int, onProgress: (String) -> Unit): Boolean {
        onGuestbook()
        return true
    }
    @Synchronized override fun getPostListSize() = queue.size
    @Synchronized override fun getFirstPost() = queue.firstOrNull()
    @Synchronized override fun removeFirstPost() { queue.removeFirstOrNull() }
    @Synchronized override fun clearPostData() = queue.clear()
    override fun exportCollectedPosts(postNumbers: List<String>) = postNumbers.map { CollectedPost(it, url(it)) }
    @Synchronized override fun importCollectedPosts(posts: List<CollectedPost>) { queue.clear(); posts.forEach { queue.addLast(it.postNo) } }
    override fun getPostUrl(postNo: String) = url(postNo)
    override fun isPostDccon(postNo: String) = false
    override fun getPostText(postNo: String) = texts[postNo].orEmpty()
    override fun getUserId() = "tester"
    @Synchronized override fun getPostAgeDays(postNo: String): Long? = ages[postNo]
    override fun has2CaptchaKey() = false
    override fun restore2CaptchaKey(key: String) = Unit
}

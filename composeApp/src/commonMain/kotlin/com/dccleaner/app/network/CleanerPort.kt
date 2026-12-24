package com.dccleaner.app.network

import com.dccleaner.app.model.CollectedPost
import com.dccleaner.app.model.DeleteResult
import com.dccleaner.app.model.PostDetails
import com.dccleaner.app.model.PostListResult

interface CleanerPort {
    fun getPostListSize(): Int
    fun getFirstPost(): String?
    fun removeFirstPost()
    fun clearPostData()
    fun exportCollectedPosts(postNumbers: List<String>): List<CollectedPost>
    fun importCollectedPosts(posts: List<CollectedPost>)
    fun getPostUrl(postNo: String): String?
    fun isPostDccon(postNo: String): Boolean
    fun getPostText(postNo: String): String
    /** 갤로그 목록에 적힌 그 글의 갤러리 이름. */
    fun getPostGalleryName(postNo: String): String? = null
    fun getUserId(): String
    fun getPostAgeDays(postNo: String): Long?
    fun has2CaptchaKey(): Boolean
    fun restore2CaptchaKey(key: String)

    suspend fun deletePost(
        postNo: String,
        postType: String,
        solveCaptcha: Boolean = false,
        deleteQuestionPosts: Boolean = false
    ): DeleteResult
    /**
     * 캡챠 대기 중 자동 확인용 한 번 시도. [deletePost]의 실패 뒤 10초 재시도를 하지 않아 확인 간격이 지켜진다
     * (삭제 확인 같은 디시와 주고받는 단계는 그대로 한다). 캡챠는 풀지 않는다.
     */
    suspend fun deletePostOnce(postNo: String, postType: String, deleteQuestionPosts: Boolean): DeleteResult =
        deletePost(postNo, postType, solveCaptcha = false, deleteQuestionPosts = deleteQuestionPosts)
    /** 목록 쪽 수. 못 읽으면 -1, 로그인이 풀린 목록이면 [PAGE_COUNT_LOGGED_OUT], 403이면 [PAGE_COUNT_BLOCKED]. */
    suspend fun getPageCount(gno: String, postType: String): Int
    suspend fun getPostList(
        gno: String,
        postType: String,
        page: Int,
        cachePostData: Boolean = true
    ): PostListResult
    /** [getPostList]와 같고 못 받은 까닭(로그인 풀림·갤로그 막힘)도 준다. 삭제 엔진이 다시 받을지·무엇이라 알릴지 정한다. */
    suspend fun readPostList(gno: String, postType: String, page: Int): GallogListRead =
        GallogListRead(getPostList(gno, postType, page))
    suspend fun getPostDetails(postUrl: String): PostDetails?
    suspend fun getPostWriterUid(postUrl: String): String?
    suspend fun recordCleanerRunGuestbookLog(
        deletedPosts: Int,
        deletedComments: Int,
        onProgress: (String) -> Unit = {}
    ): Boolean
}

/** [CleanerPort.getPageCount]: 로그인이 풀린 목록이 왔다(다시 받아도 같다). */
/**
 * 쪽 칸 링크([links]: 글자 → 주소)에서 마지막 쪽. 링크가 없으면 1쪽뿐이다.
 * 디시 주소는 `?p=1&p=26`처럼 지금 쪽 뒤에 갈 쪽을 붙이므로 뒤의 것을 읽는다. 링크는 있는데 쪽 번호를 하나도 못 읽으면 -1(1쪽으로 보면 나머지를 안 지우고 끝났다고 한다).
 */
internal fun lastPageOf(links: List<Pair<String, String>>): Int = if (links.isEmpty()) 1
    else links.flatMap { (text, href) -> listOf(text.trim().toIntOrNull(), PAGE_IN_HREF.findAll(href).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()) }
        .filterNotNull().maxOrNull() ?: -1

private val PAGE_IN_HREF = Regex("""[?&]p=(\d+)""")

const val PAGE_COUNT_LOGGED_OUT = -2
/** [CleanerPort.getPageCount]: 403(막힘). 목록 쪽 [com.dccleaner.app.model.PostListResult.Blocked]처럼 다시 받지 않는다. */
const val PAGE_COUNT_BLOCKED = -3

/**
 * 디시 시계 − 기기 시계. [server]는 응답의 Date 머리, [sent]·[received]는 그 요청을 보낸·받은 기기 시각.
 * 기기 시계로도 그 사이에 온 답이면(1분까지 봐줌) 0: 시계가 맞으면 응답이 늦거나 탭이 멈췄다 깨도 "오늘"이 바뀌지 않는다.
 */
internal fun clockOffsetMillis(server: Long, sent: Long, received: Long): Long = when {
    // 요청 도중 시계가 뒤로 고쳐졌다. 앞서 잰 값도 고치기 전 시계 것이라 버리고 기기 시계를 쓴다(다음 응답이 다시 잰다).
    received < sent - 60_000 -> 0L
    server > received + 60_000 -> server - received
    server < sent - 60_000 -> server - sent
    else -> 0L
}

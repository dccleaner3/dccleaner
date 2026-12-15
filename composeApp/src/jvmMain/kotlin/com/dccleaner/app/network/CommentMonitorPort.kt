package com.dccleaner.app.network

/** 댓글 자동 정리가 쓰는 디시 요청. 테스트에서 가짜로 바꿔 끼운다. */
interface CommentMonitorPort {
    suspend fun getRecentWrittenPosts(page: Int = 1): List<MonitoredWrittenPost>?
    suspend fun getMonitoredPostComments(post: MonitoredWrittenPost): List<MonitoredPostComment>?
    suspend fun deleteMonitoredPostComment(post: MonitoredWrittenPost, commentId: String): Boolean
}

package com.dccleaner.app.dm

import com.dccleaner.app.network.GuestbookSendResult

/** 방명록 글 하나. [writer]는 식별코드, [post]는 지울 때 쓰는 번호. */
class DmEntry(val no: Long, val writer: String, val nick: String, val memo: String, val at: Long, val post: String)

/** 방명록 한 쪽. [viewer]는 이 화면을 본 로그인 계정(로그인이 풀렸으면 null), [writable]은 그 계정이 글을 쓸 수 있는지. [numbers]는 비회원 글처럼 [entries]에서 뺀 것까지 모든 글 번호. */
class DmPage(val entries: List<DmEntry>, val hasNext: Boolean, val viewer: String?, val writable: Boolean, val numbers: List<Long> = entries.map { it.no })

/** 갤로그가 막혔으면 [com.dccleaner.app.runtime.GallogBlocked]를 던진다. */
interface DmGuestbook {
    /** 못 읽었으면(연결 문제·점검 화면) null. */
    suspend fun read(owner: String, page: Int): DmPage?
    suspend fun write(owner: String, memo: String): GuestbookSendResult
    /** [post]를 지운다. 디시가 거절하면 false, 답을 못 받았으면 null. */
    suspend fun delete(owner: String, post: String): Boolean?
}

package com.dccleaner.app.recap

import com.dccleaner.app.network.GallogCalendarReply
import com.dccleaner.app.network.GallogHomeReply
import com.dccleaner.app.network.GallogListRead
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate

/** 리캡이 디시에 보내는 요청. 앱은 로그인한 [com.dccleaner.app.network.Cleaner], 아이폰 사파리는 같은 사이트 요청. */
interface RecapGallog {
    fun getUserId(): String
    suspend fun appLog(tag: String, message: String)
    /** 갤로그 첫 화면(로그인 없이 만드는 리캡: 닉네임·비공개 칸 확인). */
    suspend fun gallogHome(): GallogHomeReply
    /** 갤로그 달력 한 달. */
    suspend fun gallogCalendar(year: Int, month: Int): GallogCalendarReply
    /** 내 갤로그 목록(전체 갤러리, [type]은 posting·comment) 한 쪽. */
    suspend fun readRecapList(type: String, page: Int): GallogListRead
    /** 로그인이 살아 있는지(모르면 null). */
    suspend fun checkLoginSession(): Boolean?
    /** 디시콘 그림. 못 받으면 null. */
    suspend fun dcconImage(path: String): ByteArray?
}

/** 플랫폼마다 다른 리캡의 바탕: 로그인한 계정, 갤로그 문(다른 작업과 겹치지 않게), 잠자기 막기, 시간. */
internal expect object RecapHost {
    /** 지금 로그인한 계정의 요청(없으면 null). */
    fun currentGallog(): RecapGallog?
    /** 로그인 없이 [uid]의 공개 갤로그를 읽는 요청. */
    fun guestGallog(uid: String): RecapGallog
    /** 이 기기에서 갤로그에 몰아 보내는 일(삭제·방명록)이 도는지. */
    val busy: Flow<Boolean>
    /** 막힌 적 있는 기기(요청 간격이 느리다). */
    val slowed: Boolean
    /** 디시가 갤로그를 막았으면 풀릴 때까지 기다린다(남은 분을 [onMinutes]로). */
    suspend fun awaitGallogOpen(onMinutes: (Int) -> Unit = {})
    suspend fun <T> reading(block: suspend () -> T): T
    suspend fun <T> notReading(block: suspend () -> T): T
    /** PC 잠자기 막기(닫으면 푼다). 없는 플랫폼은 아무것도 안 한다. */
    fun keepAwake(): AutoCloseable
    /** 디시가 갤로그를 막았을 때 보이는 조언(앱은 [RECAP_BLOCKED_TIP], 사파리는 같은 브라우저라 다른 탭 이야기). */
    val blockedTip: String
    val dispatcher: CoroutineDispatcher
    /** 디시콘 그림 사이 간격. */
    val pageDelayMillis: Long
    /** 오늘(한국 시간). */
    fun today(): LocalDate
    /** 단조 시계(나노초). */
    fun nanoTime(): Long
}

/**
 * 갤로그 첫 화면(로그인 없이 받은 것)을 푼다. 칸마다 제목 `<h2 class="tit" onclick="location.href='/아이디/posting';">` 옆에
 * `<span class="greybox">비공개</span>`가 붙는다(2026-12-13 실제 첫 화면). 닉네임이나 글·댓글 칸이 없으면 다른 페이지로 보고 null.
 */
internal expect fun parseRecapGuestHome(html: String): RecapGuestHome?

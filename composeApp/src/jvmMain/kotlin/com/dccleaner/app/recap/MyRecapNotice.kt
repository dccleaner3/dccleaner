package com.dccleaner.app.recap

import com.dccleaner.app.ranking.formatEta
import java.time.LocalDate

/** 안드로이드 진행 알림 한 장. [percent]가 null이면 움직이는 막대. [stage]가 바뀌면(글→댓글, 기다림) 바로 다시 그린다. */
data class RecapNotice(val title: String, val text: String, val percent: Int?, val stage: Any)

/** 진행 알림 내용. 화면 진행 카드와 같은 말·막대에 남은 시간(기다리는 동안·아직 날짜를 모르면 움직이는 막대). */
fun recapProgressNotice(state: MyRecapState.Loading, today: LocalDate): RecapNotice {
    val list = if (state.posts) "글 읽는 중" else "댓글 읽는 중"
    val text = if (state.waiting) "삭제·방명록이 끝나면 이어서 읽어요"
        else listOfNotNull(list, state.reached?.let { "${it.monthValue}월 ${it.dayOfMonth}일까지" },
            formatEta(state.etaSeconds) ?: "남은 시간 계산 중…").joinToString(" · ")
    val (from, to) = recapRange(today)
    val percent = if (state.waiting || state.reached == null) null else (recapProgress(state, from, to) * 100).toInt().coerceIn(0, 100)
    return RecapNotice("내 디시 리캡 만드는 중", text, percent, state.posts to state.waiting)
}

/** 안드로이드 서비스가 붙잡고 있을 진행(리캡 만들기). 아니면 null(끝남). */
fun recapServiceNotice(state: MyRecapState, today: LocalDate): RecapNotice? = (state as? MyRecapState.Loading)?.let { recapProgressNotice(it, today) }

/** 끝났을 때 알림의 (제목, 본문). 중단(처음 상태로 돌아감)은 알리지 않는다(null). */
fun recapResultNotice(state: MyRecapState): Pair<String, String>? = when (state) {
    is MyRecapState.Done -> if (state.recap.total == 0) "내 디시 리캡을 다 읽었어요" to "${state.recap.from.year}년에 남아 있는 글·댓글이 없어요"
        else "내 디시 리캡이 완성됐어요" to "${state.recap.from.year}년 글·댓글 ${"%,d".format(state.recap.total)}개 · 눌러서 보기"
    is MyRecapState.Failed -> "리캡을 만들지 못했어요" to state.message
    else -> null
}

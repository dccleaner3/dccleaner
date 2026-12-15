package com.dccleaner.app.recap

import com.dccleaner.app.ranking.formatEta
import com.dccleaner.app.text.grouped
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number

/** 안드로이드 진행 알림 한 장. [percent]가 null이면 움직이는 막대. [stage]가 바뀌면(글→댓글, 기다림) 바로 다시 그린다. */
data class RecapNotice(val title: String, val text: String, val percent: Int?, val stage: Any)

/** 진행 알림 내용. 화면 진행 카드와 같은 말·막대에 남은 시간(기다리는 동안·아직 진행을 모르면 움직이는 막대). */
fun recapProgressNotice(state: MyRecapState.Loading, today: LocalDate): RecapNotice {
    val list = recapListLine(state, today)
    val text = when {
        state.gallogBlockedMinutes != null -> recapBlockedLine(state.gallogBlockedMinutes)
        state.waiting -> "삭제·방명록이 끝나면 이어서 읽어요"
        state.retrying -> "디시 응답을 기다리는 중 · 잠시 뒤 다시 받아요"
        else -> listOfNotNull(list, recapEtaText(state.etaSeconds) ?: "남은 시간 계산 중…").joinToString(" · ")
    }
    val (from, to) = recapRange(today)
    val known = state.calendar != null || state.expected != null || state.reached != null
    val paused = state.waiting || state.retrying || state.gallogBlockedMinutes != null
    val percent = if (paused || !known) null else (recapProgress(state, from, to) * 100).toInt().coerceIn(0, 100)
    return RecapNotice("내 디시 리캡 만드는 중", text, percent, Triple(state.calendar != null, state.posts, paused))
}

/** 디시가 갤로그를 막아 쉬는 동안의 첫 줄(사용자 2026-12-11). 화면·진행 알림이 같이 쓴다. */
fun recapBlockedLine(minutes: Int) = "디시가 갤로그를 잠시 막았어요 · 약 ${minutes}분 뒤 이어서 읽어요"

/** 쉬는 동안의 둘째 줄(사용자 2026-12-11). 막혔을 때만 보인다. */
const val RECAP_BLOCKED_TIP = "읽는 동안 브라우저로 갤로그를 자주 열면 더 막히기 쉬워요"

/**
 * 지금 읽는 것 한 줄: "올해 활동 세는 중"(달력, 진행은 막대로, 사용자 2026-12-10), "글 읽는 중 · 9월 3일까지". 화면 진행 카드와 알림이 같이 쓴다.
 * 1월에 보는 지난해 리캡이면 "2026년 활동 세는 중".
 */
fun recapListLine(state: MyRecapState.Loading, today: LocalDate = recapToday()): String = state.calendar?.let {
    val from = recapRange(today).first
    "${if (from.year == today.year) "올해" else "${from.year}년"} 활동 세는 중"
}
    ?: listOfNotNull(if (state.posts) "글 읽는 중" else "댓글 읽는 중", state.reached?.let { "${it.month.number}월 ${it.day}일까지" })
        .joinToString(" · ")

/** 안드로이드 서비스가 붙잡고 있을 진행(리캡 만들기). 아니면 null(끝남). */
fun recapServiceNotice(state: MyRecapState, today: LocalDate): RecapNotice? = (state as? MyRecapState.Loading)?.let { recapProgressNotice(it, today) }

/** 끝났을 때 알림의 (제목, 본문). 중단(처음 상태로, 또는 자세히 보기를 멈추고 빠른 리캡으로 돌아감)은 알리지 않는다(null). */
fun recapResultNotice(state: MyRecapState): Pair<String, String>? = when {
    state is MyRecapState.Done && state.openSummary -> null
    state is MyRecapState.Done && state.recap.total == 0 -> "내 디시 리캡을 다 읽었어요" to "${state.recap.from.year}년에 남아 있는 글·댓글이 없어요"
    state is MyRecapState.Done -> "내 디시 리캡이 완성됐어요" to "${state.recap.from.year}년 글·댓글 ${grouped(state.recap.total.toLong())}개 · 눌러서 보기"
    // 빠른 리캡 뒤 이어 읽기가 멈췄으면 빠른 리캡은 남아 있어 그렇게 말한다(화면 제목과 같은 말).
    state is MyRecapState.Failed -> (if (state.quick != null) "자세한 리캡을 만들지 못했어요" else "리캡을 만들지 못했어요") to state.message
    else -> null
}

/**
 * 빠른 리캡 뒤 나머지를 채우는 데 남은 어림 시간(초): 읽는 속도로 잰 값, 아직 모르면(처음 몇 초·기다리는 중) 남은 줄 수로 어림.
 * 빠른 리캡 없이 읽는 중이면 null.
 */
fun recapFillSeconds(state: MyRecapState.Loading): Long? {
    val quick = state.quick ?: return null
    return state.etaSeconds ?: recapEstimateSeconds((quick.total - state.found).coerceAtLeast(0), 0)
}

/** 리캡 남은 시간 한 줄: "약 3분 남았어요", 1분 안이면 "1분 안에 끝나요"("곧"은 쓰지 않는다, 사용자 2026-12-10). 모르면 null. */
fun recapEtaText(seconds: Long?): String? = seconds?.let { if (it < 60) "1분 안에 끝나요" else formatEta(it) }

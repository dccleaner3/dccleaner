package com.dccleaner.app.runtime

import com.dccleaner.app.model.DeleteItemCounts
import com.dccleaner.app.model.DeleteTaskState
import com.dccleaner.app.model.ProxyJob
import com.dccleaner.app.ui.dialog.formatNumber

// 앱 밖 알림(PC 트레이·안드로이드 알림)의 문구. 엔진이 RuntimeNotifier로 넘기는 제목은 플랫폼이 그대로 쓰므로,
// 알림 종류를 가를 때는 글자 일부("캡챠" 등)가 아니라 아래 상수와 같은지로 본다.

/** 일반 삭제가 끝났을 때 제목. */
const val DELETE_DONE_TITLE = "삭제가 끝났어요"
/** 삭제 중 캡챠를 풀어야 할 때 제목·본문(두 플랫폼 같게). */
const val CAPTCHA_NOTICE_TITLE = "캡챠 해결이 필요해요"
const val CAPTCHA_NOTICE_BODY = "캡챠를 풀면 이어서 지워요"
/** 멈춘 일반 삭제를 잇는 법. 지운 것은 목록에서 빠지므로 같은 갤러리·조건으로 다시 시작하면 남은 것부터 지운다. */
const val RESTART_HINT = "다시 시작하면 멈춘 곳부터 지워요"
/** 앱이 꺼져 삭제가 멈췄을 때. */
const val APP_CLOSED_PAUSE_MESSAGE = "앱이 꺼져서 삭제가 멈췄어요. $RESTART_HINT."

/**
 * 삭제 완료 본문. 앱 결과 카드와 같은 이름(지움·남김·못 지움)으로, 0개인 남김·못 지움은 뺀다.
 * 함께 지우기면 [byKind](단계 순서대로 종류 이름 to 지운 수)로 "댓글 2개 · 글 3개 지움"처럼 종류별로 보인다.
 */
fun deleteDoneBody(counts: DeleteItemCounts, byKind: List<Pair<String, Int>>? = null): String = buildList {
    add(byKind?.joinToString(" · ", postfix = " 지움") { (kind, n) -> "$kind ${count(n)}" } ?: "지움 ${count(counts.deleted)}")
    if (counts.kept > 0) add("남김 ${count(counts.kept)}")
    if (counts.failed > 0) add("못 지움 ${count(counts.failed)}")
}.joinToString(" · ")

private fun count(n: Int) = "${formatNumber(n.toLong())}개"

/** 삭제가 멈췄을 때 제목. 본문은 [pausedNoticeBody]. */
fun pausedNoticeTitle(state: DeleteTaskState): String = when (state) {
    DeleteTaskState.CAPTCHA_REQUIRED -> CAPTCHA_NOTICE_TITLE
    DeleteTaskState.SERVICE_TIMEOUT -> "백그라운드 실행 시간이 다 돼 멈췄어요"
    DeleteTaskState.NETWORK_ERROR -> "네트워크 오류로 삭제가 멈췄어요"
    else -> "삭제가 멈췄어요"
}

/** 멈춘 삭제를 이어 가는 법. 멈춤 알림 본문(제목이 이미 멈췄다고 말한다). */
const val PAUSED_RESUME_HINT = "앱에서 $RESTART_HINT"

/**
 * 멈춤 알림 본문. 작업 기록 문구([message])가 제목과 같은 말("멈췄어요")만 되풀이하는 경우는 이어 가는 법만 쓰고,
 * 그 밖(무엇을 확인할지 담은 문구)은 그대로 쓴다.
 */
fun pausedNoticeBody(state: DeleteTaskState, message: String): String =
    if (state == DeleteTaskState.SERVICE_TIMEOUT || message == APP_CLOSED_PAUSE_MESSAGE) PAUSED_RESUME_HINT else message

/** 초고속 작업이 끝났을 때 제목. 충전한 개수를 다 써서 멈춘 것은 다 지운 것과 구분한다. */
fun proxyJobFinishedTitle(job: ProxyJob): String = when {
    job.stoppedByBalance -> "충전한 만큼 다 지웠어요"
    job.status == "completed" -> "초고속 삭제가 끝났어요"
    job.status == "cancelled" -> "초고속 삭제를 중단했어요"
    else -> "초고속 삭제가 멈췄어요"
}

/** 초고속 작업이 끝났을 때 알림 본문. 제목이 상태를 말하므로 지운 개수와 다음 할 일만. */
fun proxyJobFinishedBody(job: ProxyJob): String {
    val deleted = "${count(job.deletedCount)} 지웠어요"
    return when {
        job.stoppedByBalance -> "$deleted · 충전하면 이어서 지워요"
        job.status == "completed" || job.status == "cancelled" -> deleted
        else -> "$deleted · 앱에서 확인해 주세요"
    }
}

/**
 * 한 줄 알림 문구("충전됐어요 · N개 지울 수 있어요", "메시지를 확인했어요. 오픈채팅에서 …")를 제목과 본문으로 나눈다.
 * 첫 " · " 또는 ". " 앞이 제목. 나눌 곳이 없으면 통째로 제목.
 */
fun splitNotice(message: String): Pair<String, String> {
    val cut = listOf(" · ", ". ").map { message.indexOf(it) to it.length }.filter { it.first > 0 }.minByOrNull { it.first }
        ?: return message to ""
    return message.substring(0, cut.first) to message.substring(cut.first + cut.second)
}

package com.dccleaner.app.runtime

import com.dccleaner.app.model.DeleteResult

/** 지난번에 남긴 글에서 본 추천·댓글·조회 수. 모르는 값은 -1. */
internal data class KeptCounts(val recommend: Int, val comment: Int, val view: Int)

/**
 * 추천·댓글·조회 기준([minRecommend] 등, 끄면 -1) 중 하나라도 넘으면 남긴다. 모르는 값(null·음수)은 넘지 않은 것으로 본다.
 * 글을 새로 열어 본 값과 지난번에 기억한 값에 똑같이 쓴다.
 */
internal fun keepsForCounts(recommend: Int?, comment: Int?, view: Int?, minRecommend: Int, minComment: Int, minView: Int): Boolean =
    (minRecommend >= 0 && recommend != null && recommend >= 0 && recommend >= minRecommend) ||
        (minComment >= 0 && comment != null && comment >= 0 && comment >= minComment) ||
        (minView >= 0 && view != null && view >= 0 && view >= minView)

/**
 * 기억한 값만으로 남길 수 있으면 true(글을 열지 않는다). 아니면 글을 열어 지금처럼 확인한다.
 * 추천·조회 수는 줄지 않아 기억한 값이 기준을 넘으면 지금도 넘는다. 댓글 수는 줄 수 있지만 그러면 남기는 쪽으로만 틀린다.
 */
internal fun keptByMemory(stored: KeptCounts?, minRecommend: Int, minComment: Int, minView: Int): Boolean =
    stored != null && keepsForCounts(stored.recommend, stored.comment, stored.view, minRecommend, minComment, minView)

/** 못 지운 이유. 삭제 제한 말머리라 건너뛴 것(null)은 조건으로 남긴 것이다. */
internal enum class FailReason { NETWORK, REFUSED, CAPTCHA }

internal fun failReasonOf(result: DeleteResult): FailReason? = when (result) {
    is DeleteResult.Success -> null
    is DeleteResult.Excluded -> if (result.restricted) null else FailReason.REFUSED
    DeleteResult.Failed, DeleteResult.Blocked -> FailReason.NETWORK
    is DeleteResult.Error -> if (result.message.contains("captcha", ignoreCase = true)) FailReason.CAPTCHA else FailReason.REFUSED
}

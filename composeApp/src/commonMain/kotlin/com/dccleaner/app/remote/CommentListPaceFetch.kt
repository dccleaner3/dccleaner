package com.dccleaner.app.remote

import com.dccleaner.app.proxy.SUPABASE_URL

/** 서버가 하루 한 번 재 두는 댓글 목록 속도(1초당 요청 수). 누구에게나 같은 숫자 하나이고, 보내는 정보는 없다. */
internal const val COMMENT_LIST_PACE_URL = "$SUPABASE_URL/rest/v1/rpc/comment_list_pace"

internal fun parseCommentListPace(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it > 0 }

/** 못 받았거나 잰 지 오래됐으면 null(앱에 든 기본 속도를 쓴다). */
internal expect suspend fun fetchCommentListPace(): Int?

package com.dccleaner.app.model

import androidx.compose.runtime.Immutable

/** "다시 묻지 않기"로 답한 결정의 키. 이번 작업의 모든 갤러리에 적용한다. */
const val RESTRICTED_ALL_GALLERIES = "*"

/**
 * "삭제 제한 말머리 글도 삭제하기"가 꺼진 작업에서 삭제 제한 말머리 글을 만나 사용자 답을 기다리는 갤러리.
 * [key]는 게시판 갤러리 ID, [postNumbers]는 건너뛰고 저장해 둔 갤로그 글 번호다.
 */
@Immutable
data class RestrictedGallery(val key: String, val name: String, val postNumbers: List<String>)

/**
 * 기기에 저장하는 삭제 제한 말머리 질문(앱·서비스가 다시 떠도 이어지게). [owner]는 질문이 나온 작업 id라 그 작업을 이어하면 지우지 않는다.
 * [galleries]는 답을 기다리거나 "삭제"로 답하고 아직 못 지운 갤러리의 저장분, [answers]는 갤러리별 답(true = 삭제).
 * [loginId]는 질문이 나온 계정. 다른 계정으로 로그인했으면 버린다(글 번호는 그 계정 갤로그의 번호라).
 */
data class RestrictedSnapshot(
    val owner: String? = null,
    val galleries: List<RestrictedGallery> = emptyList(),
    val answers: Map<String, Boolean> = emptyMap(),
    val loginId: String? = null
)

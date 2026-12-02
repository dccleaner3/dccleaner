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

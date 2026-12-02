package com.dccleaner.app.model

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 갤러리 고르기 목록에 붙이는 종류 표시. 갤로그 갤러리 번호 → "마이너"·"미니".
 * 정식 갤러리와 아직 모르는 갤러리는 없다. 지금 로그인한 계정 것만 담는다.
 */
object GalleryBadges {
    val labels = MutableStateFlow<Map<String, String>>(emptyMap())
    /** 종류를 알아내는 중이면 그 진행. 확인할 게 없으면 null. */
    val progress = MutableStateFlow<GalleryKindProgress?>(null)
}

/**
 * [done]개 확인, 전체 [total]개. [paused]는 삭제·방명록이 끝나길 기다리는 중,
 * [stopped]는 막혀서 이번엔 그만둠(다음에 목록을 불러올 때 다시 한다). 그때 [total] - [done]이 못 본 갤러리 수다.
 */
data class GalleryKindProgress(val done: Int, val total: Int, val paused: Boolean = false, val stopped: Boolean = false) {
    /** 남은 갤러리마다 간격 1초 + 요청 시간(약 0.3초)을 어림잡는다. */
    val secondsLeft: Int get() = ((total - done) * 13 + 9) / 10
}

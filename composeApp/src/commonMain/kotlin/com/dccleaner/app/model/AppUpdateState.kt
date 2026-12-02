package com.dccleaner.app.model

/** 앱 안 업데이트 진행 상태. 화면은 이것만 보고 그린다. */
sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    /** 새 버전 파일을 받는 중. [progress]는 0..1, 크기를 모르면 -1. */
    data class Downloading(val progress: Float) : AppUpdateState
    /** 설치를 맡겼다. [message]는 다음에 일어날 일. [canHide]면 창을 닫을 수 있다(안드로이드: 결과가 안 올 수도 있음). */
    data class Installing(val message: String, val canHide: Boolean = false) : AppUpdateState
    /** 사용자가 한 번 더 해 줄 일이 있다. [canRetry]면 "다시 시도", [offersQuit]면 "앱 끄기"(맥에서 직접 바꿀 때). */
    data class Waiting(val title: String, val message: String, val canRetry: Boolean, val offersQuit: Boolean = false) : AppUpdateState
    /** 고장이 아니라 지금은 안 되는 경우(삭제 중, 이미 최신). */
    data class Notice(val title: String, val message: String) : AppUpdateState
    /** 실패. "다시 시도"와 "직접 받기"(릴리스 페이지)를 보여 준다. */
    data class Failed(val message: String) : AppUpdateState
}

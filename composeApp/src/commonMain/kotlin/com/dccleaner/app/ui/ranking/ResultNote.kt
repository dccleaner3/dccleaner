package com.dccleaner.app.ui.ranking

import com.dccleaner.app.model.UiColors

/** 저장·복사 뒤 버튼 옆(결과 화면은 위, 크게 보기는 아래)에 뜨는 한 줄. 실패는 빨강으로 보인다(문구로 가리지 않고 종류로). */
internal data class ResultNote(val text: String, val failed: Boolean = false) {
    fun color(uiColors: UiColors) = if (failed) uiColors.danger else uiColors.success
}

package com.dccleaner.app.ranking

import com.dccleaner.app.text.fixed
import com.dccleaner.app.text.grouped
import kotlin.math.roundToLong

enum class GalleryKind(val listPath: String, val commentType: String) {
    MAJOR("board", "G"), MINOR("mgallery/board", "M"), MINI("mini/board", "MI")
}

/** [coverUrl]은 갤러리 정보의 대문 이미지 주소. 없으면 빈 칸. */
data class RankingGallery(val id: String, val kind: GalleryKind, val name: String, val coverUrl: String = "")

/** 10 미만은 소수 한 자리(.0은 뗀다), 10 이상은 반올림. */
fun decimal(value: Double): String =
    if (value >= 10) grouped(value.roundToLong()) else fixed(value, 1).removeSuffix(".0")

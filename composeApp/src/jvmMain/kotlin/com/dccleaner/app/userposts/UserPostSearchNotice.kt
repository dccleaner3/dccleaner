package com.dccleaner.app.userposts

/** 찾는 중이면 진행 알림의 제목·본문, 아니면 null(안드로이드 서비스가 이것으로 끝났는지 안다). */
fun userPostProgressNotice(state: UserPostSearchState): Pair<String, String>? = when (state) {
    is UserPostSearchState.Starting -> "반고닉 글 찾는 중" to "갤러리를 확인하고 있어요"
    is UserPostSearchState.Active -> if (!state.loading) null else {
        // 화면 요약 줄과 같은 말. 진행률은 큰 갤러리에서 거의 늘지 않아 화면처럼 쓰지 않는다.
        val checked = if (state.checkedPosts >= 10_000) " · 최근 글 약 ${"%,d".format((state.checkedPosts + 5_000) / 10_000)}만 개 확인" else ""
        (if (state.untilEnd) "처음 글까지 찾는 중" else "반고닉 글 찾는 중") to
            "${state.target.gallery.name} · 찾은 글 ${"%,d".format(state.posts.size)}개$checked"
    }
    else -> null
}

/** 찾기가 멈췄을 때 알릴 제목·본문. 결과를 닫았으면(처음 화면) null. */
fun userPostResultNotice(state: UserPostSearchState): Pair<String, String>? {
    val found = (state as? UserPostSearchState.Active)?.let { "찾은 글 ${"%,d".format(it.posts.size)}개" }
    return when {
        state is UserPostSearchState.Failed -> "반고닉 글을 찾지 못했어요" to state.message
        state !is UserPostSearchState.Active || state.loading -> null
        state.error != null -> "반고닉 글 찾기가 멈췄어요" to state.error
        state.exhausted -> "반고닉 글 찾기가 끝났어요" to "$found · 처음 글까지 다 확인했어요"
        state.lastRoundEmpty -> "최근 범위에서 더 못 찾았어요" to "$found · 눌러서 계속 찾기"
        else -> "반고닉 글을 찾았어요" to "$found · 눌러서 보기"
    }
}

package com.dccleaner.app.model

object DeleteTaskStartValidator {
    fun hasCompleteGalleryMap(
        selectedGalleries: List<String>,
        galleryMap: Map<String, String>
    ): Boolean = selectedGalleries.isNotEmpty() &&
            selectedGalleries.all { galleryId ->
                !galleryMap[galleryId].isNullOrBlank()
            }

    /**
     * 고른 갤러리의 id → 이름. 목록에서 사라진 갤러리는 뺀다(화면을 그리는 중에도 불려서 예외를 던지면 안 된다).
     * 시작할 때는 [hasCompleteGalleryMap]으로 먼저 막으므로 빠지는 갤러리 없이 지운다.
     */
    fun selectedGalleryMap(
        selectedGalleries: List<String>,
        galleryMap: Map<String, String>
    ): Map<String, String> = selectedGalleries.mapNotNull { galleryId -> galleryMap[galleryId]?.let { galleryId to it } }.toMap()

    fun retainAvailableSelection(
        selectedGalleries: List<String>,
        galleryMap: Map<String, String>
    ): List<String> = selectedGalleries.filter(galleryMap::containsKey)

    /**
     * 갤러리 목록을 다시 받은 뒤의 선택과, 목록이 빈 동안 기억해 둘 선택([SelectionRefresh.remembered]).
     * 디시가 오류에도 빈 목록을 돌려주므로, 목록이 비면 그 직전 선택을 기억했다가 목록이 돌아오면
     * 그 선택에서 지금 있는 갤러리만 되살린다(한 번 실패한 뒤 몰래 전체 선택이 되지 않게).
     * 기억한 것도 고른 것도 없이 빈 목록에서 돌아올 때만(로그인 때 목록을 못 받음) 로그인처럼 고른다([initialSelection], 기기에 저장한 선택 [saved]).
     */
    fun refreshSelection(
        selected: List<String>,
        remembered: List<String>?,
        listWasEmpty: Boolean,
        galleryMap: Map<String, String>,
        saved: List<String>? = null,
        previous: Collection<String> = emptyList()
    ): SelectionRefresh = when {
        // 전부 골라 두었으면 기억하지 않는다. 다 지워 목록이 빈 뒤 새 갤러리에 쓰면 옛 목록만 되살아나 '전체'가 고정 목록이 됐다. 저장분이 없으니 다시 전체가 된다.
        galleryMap.isEmpty() -> SelectionRefresh(emptyList(), remembered ?: selected.takeUnless {
            listWasEmpty && it.isEmpty() || previous.isNotEmpty() && previous.all(it::contains)
        })
        remembered != null -> SelectionRefresh(retainAvailableSelection(remembered, galleryMap), null)
        listWasEmpty && selected.isEmpty() -> SelectionRefresh(initialSelection(saved, galleryMap), null)
        // 옛 목록([previous])을 전부 골라 두었으면 새로 생긴 갤러리도 고른다. 안 그러면 '전체'가 고정 목록으로 저장돼 다음부터 새 갤러리가 빠진다.
        previous.isNotEmpty() && previous.all(selected::contains) -> SelectionRefresh(galleryMap.keys.toList(), null)
        else -> SelectionRefresh(retainAvailableSelection(selected, galleryMap), null)
    }

    /**
     * 로그인 때(목록을 처음 받음) 고를 갤러리: 기기에 저장한 이 계정의 선택([saved]) 중 지금 목록에 있는 것만. 저장분이 없으면 모두.
     * 저장한 갤러리가 모두 목록에서 빠졌으면(다 지움) 빈 선택이다(전체로 넓히지 않는다).
     */
    fun initialSelection(saved: List<String>?, galleryMap: Map<String, String>): List<String> =
        saved?.let { retainAvailableSelection(it, galleryMap) } ?: galleryMap.keys.toList()

    /**
     * 글+댓글([types] 두 개)일 때 실제로 지울 종류(순서 그대로). 갤러리 목록이 비었고 내 정보([info])에서도 그 종류 수가 0인
     * 종류(쓴 게 없음)는 빼고 나머지로 시작한다. 수를 모르거나 0이 아니면 목록을 못 받은 것일 수 있어 빼지 않는다(고르라는 안내 그대로).
     * 둘 다 빠지면 그대로 둔다.
     */
    fun typesToDelete(types: List<String>, galleries: (String) -> Map<String, String>, info: UserInfo?): List<String> {
        if (types.size < 2 || info == null || !info.countsKnown()) return types
        fun nothingWritten(type: String) = galleries(type).isEmpty() &&
            (if (type == "posting") info.article_num else info.comment_num).filter(Char::isDigit).toIntOrNull() == 0
        return types.filterNot(::nothingWritten).ifEmpty { types }
    }

    /** 기기에 남길 선택. 목록 전체를 골랐으면 null(남기지 않음: 다음에도 전체라 새로 생긴 갤러리도 들어간다). */
    fun selectionToSave(selection: List<String>, galleryMap: Map<String, String>): List<String>? =
        selection.takeUnless { galleryMap.keys.all(selection::contains) }
}

/** [DeleteTaskStartValidator.refreshSelection]의 결과. [remembered]는 목록이 빈 동안만 null이 아니다. */
data class SelectionRefresh(val selection: List<String>, val remembered: List<String>?)

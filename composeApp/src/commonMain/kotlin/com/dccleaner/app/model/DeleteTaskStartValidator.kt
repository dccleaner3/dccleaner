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
     * 기억한 것도 고른 것도 없이 빈 목록에서 돌아올 때만(로그인 때 목록을 못 받음) 로그인처럼 모두 고른다.
     */
    fun refreshSelection(
        selected: List<String>,
        remembered: List<String>?,
        listWasEmpty: Boolean,
        galleryMap: Map<String, String>
    ): SelectionRefresh = when {
        galleryMap.isEmpty() -> SelectionRefresh(emptyList(), remembered ?: selected.takeUnless { listWasEmpty && it.isEmpty() })
        remembered != null -> SelectionRefresh(retainAvailableSelection(remembered, galleryMap), null)
        listWasEmpty && selected.isEmpty() -> SelectionRefresh(galleryMap.keys.toList(), null)
        else -> SelectionRefresh(retainAvailableSelection(selected, galleryMap), null)
    }
}

/** [DeleteTaskStartValidator.refreshSelection]의 결과. [remembered]는 목록이 빈 동안만 null이 아니다. */
data class SelectionRefresh(val selection: List<String>, val remembered: List<String>?)

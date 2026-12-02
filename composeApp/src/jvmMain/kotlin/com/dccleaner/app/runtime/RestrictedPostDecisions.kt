package com.dccleaner.app.runtime

import com.dccleaner.app.model.RESTRICTED_ALL_GALLERIES
import com.dccleaner.app.model.RestrictedGallery
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * "삭제 제한 말머리 글도 삭제하기"가 꺼진 작업에서 만난 삭제 제한 말머리 글. 갤러리마다 사용자에게 한 번 묻고,
 * 답 전에는 건너뛰고 번호를 저장해 둔다. 삭제로 답한 갤러리는 앞으로의 삭제에 확인 값을 넣고 저장분을 다시 지운다.
 * 답은 이번 작업에서만 기억한다.
 */
class RestrictedPostDecisions {
    private val answers = mutableMapOf<String, Boolean>()
    private val saved = linkedMapOf<String, LinkedHashSet<String>>()
    private val names = mutableMapOf<String, String>()
    private val origin = mutableMapOf<String, String>() // 글 번호 → 갤러리
    private var owner: String? = null
    private val _pending = MutableStateFlow(emptyList<RestrictedGallery>())
    /** 답을 기다리는 갤러리(만난 순서). */
    val pending: StateFlow<List<RestrictedGallery>> = _pending.asStateFlow()

    @Synchronized fun reset() {
        answers.clear(); saved.clear(); names.clear(); origin.clear(); owner = null; publish()
    }

    /** 다른 작업이 시작·재개되면 비운다. 같은 작업(이어하기)이나 [keep](다음 단계·저장분 작업)이면 그대로 둔다. */
    @Synchronized fun claim(taskId: String, keep: Boolean) {
        if (!keep && taskId != owner) reset()
        owner = taskId
    }

    /** 갤러리에 따로 한 답이 먼저다. "다시 묻지 않기"는 아직 답하지 않은 갤러리에만 적용한다. */
    private fun answerOf(key: String): Boolean? = answers[key] ?: answers[RESTRICTED_ALL_GALLERIES]

    @Synchronized fun allows(key: String?): Boolean = key != null && answerOf(key) == true

    /** 건너뛴 글을 기록한다. 건너뛰기로 답한 갤러리는 버리고, 삭제로 답했지만 요청이 먼저 나간 글은 다시 지울 몫으로 남긴다. */
    @Synchronized fun record(key: String, name: String, postNo: String) {
        if (answerOf(key) == false) return
        saved.getOrPut(key, ::LinkedHashSet) += postNo
        names.putIfAbsent(key, name)
        origin[postNo] = key
        publish()
    }

    /** [gallery]가 [RESTRICTED_ALL_GALLERIES]면 이번 작업의 모든 갤러리에 적용한다. 같은 답이 다시 오면 false. */
    @Synchronized fun answer(gallery: String, delete: Boolean): Boolean {
        if (answers[gallery] == delete) return false
        answers[gallery] = delete
        if (!delete) saved.keys.removeAll { answerOf(it) == false }
        publish()
        return true
    }

    /** 삭제로 답한 갤러리의 저장분을 꺼낸다. */
    @Synchronized fun takeRetries(): List<String> {
        val keys = saved.keys.filter { answerOf(it) == true }
        return keys.flatMap { saved.remove(it).orEmpty() }
    }

    /** 지우다 멈춘 번호를 되돌린다(재개 때 다시 지운다). */
    @Synchronized fun putBack(postNumbers: Collection<String>) {
        postNumbers.forEach { no -> origin[no]?.let { saved.getOrPut(it, ::LinkedHashSet) += no } }
        publish()
    }

    /** 작업이 끝났는데 삭제로 답하고 못 지운 갤러리는 답을 지워 다시 묻는다. 화면이 저장분만 지우는 작업으로 넘긴다. */
    @Synchronized fun reopenUndone() {
        val undone = saved.keys.filter { answerOf(it) == true }
        if (undone.isEmpty()) return
        undone.forEach(answers::remove)
        if (answers[RESTRICTED_ALL_GALLERIES] == true) answers.remove(RESTRICTED_ALL_GALLERIES)
        publish()
    }

    /** 저장해 둔 질문을 되살린다(안드로이드 서비스가 다시 뜰 때). 이미 질문이 있으면 그대로 둔다. */
    @Synchronized fun restore(galleries: List<RestrictedGallery>) {
        if (saved.isNotEmpty()) return
        galleries.forEach { g -> g.postNumbers.forEach { record(g.key, g.name, it) } }
    }

    /** 이어 지우는 작업이 맡은 번호는 대기 목록에서 뺀다. */
    @Synchronized fun forget(postNumbers: Collection<String>) {
        saved.values.forEach { it.removeAll(postNumbers.toSet()) }
        saved.values.removeAll { it.isEmpty() }
        publish()
    }

    private fun publish() {
        _pending.value = saved.filter { answerOf(it.key) == null }
            .map { (key, posts) -> RestrictedGallery(key, names[key] ?: key, posts.toList()) }
    }
}

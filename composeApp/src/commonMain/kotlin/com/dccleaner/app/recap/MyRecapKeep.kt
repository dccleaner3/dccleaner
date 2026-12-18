package com.dccleaner.app.recap

import com.dccleaner.app.runtime.ResultFiles
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 다른 계정과 합치려고 "이 기기에 남겨 두기"를 누른 리캡(사용자 2026-12-16). 로그아웃해도 남고([MyRecapStore.deleteAll]은 "recap_"만 지운다),
 * 직접 지우거나 리캡 기간이 끝나면 지운다. 다른 계정 리캡 화면에서 이것들을 합쳐 본다. 로그인 없이 만든 리캡은 남기지 않는다.
 */
data class KeptRecap(val userId: String, val nickname: String, val recap: MyRecap)

/** 이 기기에 남겨 둘 수 있는 계정 수. */
const val RECAP_KEEP_MAX = 5

private const val KEEP_KIND = "recapkeep"

/** 남긴 파일 글자 수 한도(그림 없이 요약만이라 보통 5천 자 안팎). */
private const val KEEP_FILE_MAX = 100_000

internal object KeptRecaps {
    private fun name(userId: String) = ResultFiles.forAccount(KEEP_KIND, userId)

    /** 남겨 둔다. 이미 남긴 계정이면 새것으로 바꾼다. 다른 계정이 [RECAP_KEEP_MAX]개 차 있거나 쓰지 못하면 false. */
    fun keep(userId: String, nickname: String, recap: MyRecap): Boolean {
        // 다시 읽을 때 걸러질 것은 쓰지 않는다(덮어쓴 뒤 지워져 예전 사본까지 잃지 않게).
        if (userId.isBlank() || recap.owner != null || !recap.detailed || !recapPartSane(recap.trimmed())) return false
        if (!isKept(userId) && ResultFiles.list(KEEP_KIND + "_").size >= RECAP_KEEP_MAX) return false
        return runCatching {
            ResultFiles.write(name(userId), JsonObject(recapJson(userId, recap, emptyMap(), false) + ("nick" to JsonPrimitive(nickname))).toString())
        }.getOrDefault(false)
    }

    fun isKept(userId: String) = userId.isNotBlank() && ResultFiles.exists(name(userId))

    fun unkeep(userId: String) { if (userId.isNotBlank()) ResultFiles.delete(name(userId)) }

    fun deleteAll() = ResultFiles.deleteAll(KEEP_KIND + "_")

    /**
     * 남겨 둔 리캡들(오늘 열린 리캡 기간의 것만). 기간이 끝났으면 모두 지우고, 깨졌거나 다른 해 것이거나 숫자가 서로 안 맞는 파일도 지운다.
     */
    fun all(today: LocalDate): List<KeptRecap> {
        if (!recapOpen(today)) { deleteAll(); return emptyList() }
        val from = recapRange(today).first
        return ResultFiles.list(KEEP_KIND + "_").mapNotNull { file ->
            // 앱이 쓰는 남긴 파일은 수 KB: 너무 큰(고쳐진) 파일은 읽지 않고 지운다.
            val text = ResultFiles.read(file)?.takeIf { it.length <= KEEP_FILE_MAX } ?: run { ResultFiles.delete(file); return@mapNotNull null }
            val kept = runCatching {
                val saved = decodeRecap(text) ?: return@runCatching null
                val nick = Json.parseToJsonElement(text).jsonObject["nick"]?.jsonPrimitive?.content.orEmpty()
                KeptRecap(saved.userId, nick.take(TEXT_MAX), saved.recap.trimmed())
            }.onFailure { if (it.isOutOfMemory()) return@mapNotNull null }.getOrNull()
            kept?.takeIf { it.userId.isNotBlank() && file == name(it.userId) && it.recap.from == from && it.recap.detailed && it.recap.owner == null && recapPartSane(it.recap) }
                ?: run { ResultFiles.delete(file); null }
        }
    }

    /** 기간이 끝났으면 남겨 둔 리캡을 지운다(앱을 켤 때 부른다). */
    fun dropIfClosed(today: LocalDate) { if (!recapOpen(today)) deleteAll() }
}

/** 한 칸 수 한도(넘침 방지). 한 해 글·댓글이 이보다 많은 계정은 없다. */
private const val COUNT_MAX = 10_000_000
/** 남긴 리캡 안 글자(갤 이름·자주 쓴 말·첫 글 등) 한도. */
internal const val TEXT_MAX = 200

/**
 * 고쳐졌거나 깨진 남긴 리캡 파일이 화면을 망가뜨리지 않게: 수는 0~[COUNT_MAX], 비율은 0~100, 상위 목록·날 수는 전체 이하, 날짜는 기간 안,
 * 합계(월·요일·날짜별)가 전체와 같은지. 합은 Long으로 센다(넘쳐서 맞아 보이지 않게).
 */
internal fun recapPartSane(r: MyRecap): Boolean {
    val total = r.posts.toLong() + r.comments
    fun inRange(d: LocalDate?) = d == null || (d >= r.from && d <= r.to)
    val counts = listOf(r.posts, r.comments, r.laughs, r.receivedReplies, r.busiestDayCount, r.mostCommentsOnOnePost, r.galleryCount,
        r.activeGalleryCount, r.activeDays, r.longestStreak, r.guestbook ?: 0, r.marks.cries, r.marks.questions, r.marks.exclaims, r.topPost?.replies ?: 0) +
        r.monthly + r.weekdays + r.daily.values
    val parts = r.topGalleries.map { it.count } + r.words.map { it.second } + r.topDccons.map { it.second } +
        listOfNotNull(r.repeatedComment?.second, r.galleryCount, r.activeGalleryCount)
    // 같은 갤·말을 여러 번 넣어 합칠 때 부풀리지 못하게: 앱이 만드는 개수 이하, 겹침 없음, 갤 합은 전체 이하.
    val lists = r.topGalleries.size <= 5 && r.topGalleries.distinctBy { it.key }.size == r.topGalleries.size &&
        r.topGalleries.sumOf { it.count.toLong() } <= total &&
        r.words.size <= 5 && r.words.distinctBy { it.first }.size == r.words.size &&
        r.topDccons.size <= 3 && r.topDccons.distinctBy { it.first }.size == r.topDccons.size &&
        r.kindShares.distinctBy { it.first }.size == r.kindShares.size &&
        r.mostCommentsOnOnePost <= r.comments && r.busiestDayCount <= total &&
        (r.busiestDayGallery?.count ?: 0) <= r.busiestDayCount
    val percents = listOfNotNull(r.dcconPercent, r.ownPostCommentPercent) + r.kindShares.map { it.second }
    return counts.all { it in 0..COUNT_MAX } && parts.all { it in 0..total } && percents.all { it in 0..100 } && total <= COUNT_MAX && lists &&
        r.to >= r.from && r.to.year == r.from.year &&
        r.monthly.sumOf { it.toLong() } == total && r.weekdays.sumOf { it.toLong() } == total && r.daily.values.sumOf { it.toLong() } == total &&
        r.daily.keys.all { it >= r.from && it <= r.to } && listOf(r.busiestDay, r.firstPost?.date, r.firstComment?.date, r.topPost?.date).all(::inRange)
}

/** 글자를 [TEXT_MAX]자로 자른다(카드에 한없이 긴 글자가 들어가지 않게). */
internal fun MyRecap.trimmed(): MyRecap {
    fun t(s: String) = s.take(TEXT_MAX)
    return copy(
        topGalleries = topGalleries.map { it.copy(name = t(it.name), key = t(it.key)) },
        words = words.map { t(it.first) to it.second },
        // 디시콘 그림 주소는 길어(100자 넘음) 따로 넉넉히: 잘리면 이 계정 그림과 맞춰지지 않는다.
        topDccons = topDccons.map { it.first.take(TEXT_MAX * 5) to it.second },
        firstPost = firstPost?.let { it.copy(gallery = t(it.gallery), text = t(it.text)) },
        firstComment = firstComment?.let { it.copy(gallery = t(it.gallery), text = t(it.text), dcconUrl = it.dcconUrl?.take(TEXT_MAX * 5)) },
        topPost = topPost?.let { it.copy(gallery = t(it.gallery), title = t(it.title)) },
        repeatedComment = repeatedComment?.let { t(it.first) to it.second },
        busiestDayGallery = busiestDayGallery?.let { it.copy(name = t(it.name), key = t(it.key)) }
    )
}

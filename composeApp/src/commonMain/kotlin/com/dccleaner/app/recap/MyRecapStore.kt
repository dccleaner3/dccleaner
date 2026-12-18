package com.dccleaner.app.recap

import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.runtime.ResultFiles
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.datetime.LocalDate
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** 파일에서 되살린 리캡: 숫자와 많이 쓴 디시콘 그림(주소 → 파일), 이 기기에 남겨 둔 다른 계정 리캡과 합쳐 보고 있었는지. */
internal data class SavedRecap(
    val userId: String, val recap: MyRecap, val dcconImages: Map<String, ByteArray>, val merged: Boolean = false
)

private const val RECAP_FILE_VERSION = 1

/**
 * 다 만든 리캡(빠른 리캡이면 그것)을 계정별 파일로(사용자 2026-12-11: 안드로이드가 앱을 정리해도 결과가 남게).
 * 숫자·갤 이름·자주 쓴 말·디시콘 그림만 쓰고, 읽어 온 글·댓글 목록과 읽던 위치는 쓰지 않는다.
 */
internal object MyRecapStore {
    /**
     * 로그인 없이 만든 리캡은 이 파일 하나에만(사용자 2026-12-13). 식별코드에 없는 글자(-)를 넣어 계정 파일과 겹치지 않고,
     * "recap_"로 시작해 로그아웃 때 [deleteAll]에 같이 지워진다.
     */
    private val GUEST = ResultFiles.forAccount("recap", "-guest")

    /** [recap]의 [MyRecap.owner]가 있으면(로그인 없이 만든 것) 손님 파일로, 아니면 계정 파일로. */
    fun save(userId: String, recap: MyRecap, images: Map<String, ByteArray>, merged: Boolean = false) {
        // 글자로 바꾸다 실패해도(메모리 부족 등) 다 만든 리캡은 화면에 그대로 둔다(파일만 건너뜀).
        if (userId.isNotBlank()) runCatching {
            ResultFiles.write(if (recap.owner != null) GUEST else ResultFiles.forAccount("recap", userId), encodeRecap(userId, recap, images, merged))
        }
    }

    /** 로그인 없이 만든 리캡. 없거나 깨졌으면 null(깨졌으면 지운다). */
    fun loadGuest(): SavedRecap? {
        val text = ResultFiles.read(GUEST) ?: return null
        val decoded = try { decodeRecap(text) } catch (e: Throwable) { if (e.isOutOfMemory()) return null else throw e }
        return decoded?.takeIf { it.recap.owner != null } ?: run { ResultFiles.delete(GUEST); null }
    }

    fun deleteGuest() = ResultFiles.delete(GUEST)

    /** 이 계정의 저장된 리캡. 없으면 null, 깨졌거나 남의 것이면 지우고 null. */
    fun load(userId: String): SavedRecap? {
        if (userId.isBlank()) return null
        val name = ResultFiles.forAccount("recap", userId)
        val text = ResultFiles.read(name) ?: return null
        // 메모리가 모자라 못 읽은 건 깨진 파일이 아니라 지우지 않는다(다음에 다시 읽는다).
        val decoded = try { decodeRecap(text) } catch (e: Throwable) { if (e.isOutOfMemory()) return null else throw e }
        return decoded?.takeIf { it.userId.equals(userId, ignoreCase = true) } ?: run { ResultFiles.delete(name); null }
    }

    fun delete(userId: String) {
        if (userId.isNotBlank()) ResultFiles.delete(ResultFiles.forAccount("recap", userId))
    }

    fun deleteAll() = ResultFiles.deleteAll("recap_")
}

@OptIn(ExperimentalEncodingApi::class)
internal fun encodeRecap(userId: String, r: MyRecap, images: Map<String, ByteArray>, merged: Boolean = false): String =
    recapJson(userId, r, images, merged).toString()

@OptIn(ExperimentalEncodingApi::class)
internal fun recapJson(userId: String, r: MyRecap, images: Map<String, ByteArray>, merged: Boolean): JsonObject = JsonObject(mapOf(
    "v" to num(RECAP_FILE_VERSION),
    "merged" to JsonPrimitive(merged),
    "user" to str(userId),
    "images" to JsonObject(images.mapValues { str(Base64.Default.encode(it.value)) }),
    "from" to str(r.from), "to" to str(r.to),
    "posts" to num(r.posts), "comments" to num(r.comments),
    "topGalleries" to JsonArray(r.topGalleries.map(::galleryJson)),
    "galleryCount" to num(r.galleryCount), "activeGalleryCount" to num(r.activeGalleryCount),
    "monthly" to ints(r.monthly), "busiestMonth" to num(r.busiestMonth),
    "activeDays" to num(r.activeDays), "longestStreak" to num(r.longestStreak),
    "commentsPerPost" to num(r.commentsPerPost), "dcconPercent" to num(r.dcconPercent),
    "words" to counted(r.words), "type" to str(r.type.name),
    "firstPost" to momentJson(r.firstPost), "firstComment" to momentJson(r.firstComment),
    "busiestDay" to str(r.busiestDay), "busiestDayCount" to num(r.busiestDayCount),
    "kindShares" to counted(r.kindShares.map { it.first.name to it.second }),
    "mostCommentsOnOnePost" to num(r.mostCommentsOnOnePost), "ownPostCommentPercent" to num(r.ownPostCommentPercent),
    "laughs" to num(r.laughs), "topGalleryShare" to num(r.topGalleryShare), "weekdays" to ints(r.weekdays),
    "detailed" to JsonPrimitive(r.detailed), "topDccons" to counted(r.topDccons), "guestbook" to num(r.guestbook),
    "longestBreak" to (r.longestBreak?.let { (a, b) -> JsonArray(listOf(str(a), str(b))) } ?: JsonNull),
    "topPost" to (r.topPost?.let { JsonObject(mapOf("date" to str(it.date), "gallery" to str(it.gallery), "title" to str(it.title), "replies" to num(it.replies))) } ?: JsonNull),
    "receivedReplies" to num(r.receivedReplies),
    "repeatedComment" to (r.repeatedComment?.let { counted(listOf(it)).first() } ?: JsonNull),
    "marks" to ints(listOf(r.marks.cries, r.marks.questions, r.marks.exclaims)),
    "busiestDayGallery" to (r.busiestDayGallery?.let(::galleryJson) ?: JsonNull),
    "daily" to JsonObject(r.daily.entries.associate { it.key.toString() to num(it.value) }),
    "owner" to str(r.owner)
))

/** 파일 글자 → 리캡. 판이 다르거나 하나라도 못 읽으면 null(깨진 파일). */
@OptIn(ExperimentalEncodingApi::class)
internal fun decodeRecap(text: String): SavedRecap? = runCatching {
    val o = Json.parseToJsonElement(text).jsonObject
    if (o.int("v") != RECAP_FILE_VERSION) return null
    val images = o.getValue("images").jsonObject.mapValues { Base64.Default.decode(it.value.jsonPrimitive.content) }
    val marks = o.ints("marks")
    val recap = MyRecap(
        from = o.date("from")!!, to = o.date("to")!!,
        posts = o.int("posts")!!, comments = o.int("comments")!!,
        topGalleries = o.getValue("topGalleries").jsonArray.map { gallery(it.jsonObject) },
        galleryCount = o.int("galleryCount")!!, activeGalleryCount = o.int("activeGalleryCount")!!,
        monthly = o.ints("monthly").also { require(it.size == 12) }, busiestMonth = o.int("busiestMonth"),
        activeDays = o.int("activeDays")!!, longestStreak = o.int("longestStreak")!!,
        commentsPerPost = o.double("commentsPerPost"), dcconPercent = o.int("dcconPercent"),
        words = o.counted("words"), type = RecapType.valueOf(o.str("type")!!),
        firstPost = o.moment("firstPost"), firstComment = o.moment("firstComment"),
        busiestDay = o.date("busiestDay"), busiestDayCount = o.int("busiestDayCount")!!,
        kindShares = o.counted("kindShares").map { GalleryKind.valueOf(it.first) to it.second },
        mostCommentsOnOnePost = o.int("mostCommentsOnOnePost")!!, ownPostCommentPercent = o.int("ownPostCommentPercent"),
        laughs = o.int("laughs")!!, topGalleryShare = o.double("topGalleryShare"),
        weekdays = o.ints("weekdays").also { require(it.size == 7) },
        detailed = o.getValue("detailed").jsonPrimitive.boolean, topDccons = o.counted("topDccons"), guestbook = o.int("guestbook"),
        longestBreak = o.obj("longestBreak")?.jsonArray?.let { LocalDate.parse(it[0].jsonPrimitive.content) to LocalDate.parse(it[1].jsonPrimitive.content) },
        topPost = o.obj("topPost")?.jsonObject?.let { RecapTopPost(it.date("date")!!, it.str("gallery")!!, it.str("title")!!, it.int("replies")!!) },
        receivedReplies = o.int("receivedReplies")!!,
        repeatedComment = o.obj("repeatedComment")?.jsonArray?.let { it[0].jsonPrimitive.content to it[1].jsonPrimitive.int },
        marks = RecapMarks(marks[0], marks[1], marks[2]),
        busiestDayGallery = o.obj("busiestDayGallery")?.jsonObject?.let(::gallery),
        daily = o.getValue("daily").jsonObject.entries.associate { LocalDate.parse(it.key) to it.value.jsonPrimitive.int },
        owner = o.str("owner")
    )
    // 남겨 둔 다른 계정과 합쳐 보고 있었는지(예전 파일엔 칸이 없다).
    SavedRecap(o.str("user")!!, recap, images, o.obj("merged")?.jsonPrimitive?.boolean == true)
}.onFailure { if (it.isOutOfMemory()) throw it }.getOrNull()

private fun str(value: Any?): JsonElement = value?.let { JsonPrimitive(it.toString()) } ?: JsonNull
private fun num(value: Number?): JsonElement = value?.let { JsonPrimitive(it) } ?: JsonNull
private fun ints(values: List<Int>) = JsonArray(values.map { JsonPrimitive(it) })
private fun counted(values: List<Pair<String, Int>>) = JsonArray(values.map { JsonArray(listOf(JsonPrimitive(it.first), JsonPrimitive(it.second))) })
private fun galleryJson(g: GalleryCount) = JsonObject(mapOf("name" to str(g.name), "count" to num(g.count), "key" to str(g.key), "kind" to str(g.kind?.name)))
private fun momentJson(m: RecapMoment?) = m?.let {
    JsonObject(mapOf("date" to str(it.date), "gallery" to str(it.gallery), "text" to str(it.text), "dccon" to str(it.dcconUrl)))
} ?: JsonNull

private fun JsonObject.obj(key: String): JsonElement? = get(key)?.takeIf { it !is JsonNull }
private fun JsonObject.str(key: String): String? = obj(key)?.jsonPrimitive?.content
private fun JsonObject.int(key: String): Int? = obj(key)?.jsonPrimitive?.int
private fun JsonObject.double(key: String): Double? = obj(key)?.jsonPrimitive?.double
private fun JsonObject.date(key: String): LocalDate? = str(key)?.let { LocalDate.parse(it) }
private fun JsonObject.ints(key: String): List<Int> = getValue(key).jsonArray.map { it.jsonPrimitive.int }
private fun JsonObject.counted(key: String): List<Pair<String, Int>> =
    getValue(key).jsonArray.map { it.jsonArray.let { p -> p[0].jsonPrimitive.content to p[1].jsonPrimitive.int } }
private fun JsonObject.moment(key: String): RecapMoment? = obj(key)?.jsonObject?.let { RecapMoment(it.date("date")!!, it.str("gallery")!!, it.str("text")!!, it.str("dccon")) }
private fun gallery(o: JsonObject) = GalleryCount(o.str("name")!!, o.int("count")!!, o.str("key")!!, o.str("kind")?.let(GalleryKind::valueOf))

/** 메모리가 모자라 실패했는지(그런 건 깨진 파일로 보지 않는다). */
internal expect fun Throwable.isOutOfMemory(): Boolean

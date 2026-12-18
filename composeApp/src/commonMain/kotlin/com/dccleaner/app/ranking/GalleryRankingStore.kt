package com.dccleaner.app.ranking

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.datetime.LocalDate
import kotlin.io.encoding.Base64

/**
 * 다 만든 갤창랭킹을 글자로 바꿔 파일에 두고 되읽는다(계정과 무관한 마지막 결과 하나, [com.dccleaner.app.runtime.ResultFiles]).
 * 결과를 다시 그리는 데 쓰는 것(순위·요약·인기글·키워드·아이콘·대문)만 두고, 수집 중 진행·원본 글은 두지 않는다.
 * 꼴: 첫 줄은 머리(JSON), 그 뒤 한 줄에 한 사람(JSON 배열). 연간 큰 갤은 사람이 수만 명이라 한 덩어리 JSON 트리로 읽으면
 * 숫자마다 객체가 생겨 휴대폰 메모리가 모자랄 수 있어 줄마다 따로 읽는다. 순위는 사람 줄 번호를 쉼표로 이은 글자다.
 */
internal object GalleryRankingStore {
    const val FILE = "ranking.json"
    /** 저장 꼴을 바꾸면 올린다. 다른 판이 쓴 파일은 읽지 않는다(부르는 쪽이 지운다). */
    private const val VERSION = 1

    fun encode(done: GalleryRankingState.Done): String {
        val r = done.result
        val index = LinkedHashMap<RankedUser, Int>()
        val sorts = r.rankings.mapValues { (_, users) -> users.joinToString(",") { index.getOrPut(it) { index.size }.toString() } }
        val b64 = Base64.Default
        val head = buildJsonObject {
            put("v", VERSION)
            put("input", done.request.input)
            put("period", done.request.period.name)
            put("from", done.request.dates.start.toString())
            put("to", done.request.dates.endInclusive.toString())
            put("result", buildJsonObject {
                put("gallery", buildJsonArray { add(r.gallery.id); add(r.gallery.kind.name); add(r.gallery.name); add(r.gallery.coverUrl) })
                put("period", r.period.name)
                put("from", r.dates.start.toString())
                put("to", r.dates.endInclusive.toString())
                put("posts", r.postCount)
                put("comments", r.commentCount)
                put("skipped", r.commentsSkipped)
                // 받지 못한 댓글이 있을 때만 쓴다(예전 판과 같은 글자를 유지).
                if (r.commentsMissing) put("missing", true)
                put("summary", with(r.summary) {
                    buildJsonArray { add(participants); add(posters); add(commenters); add(top10Share); add(concepts); add(deletedPosts); add(deletedShare) }
                })
                put("popular", buildJsonArray { add(popularArray(r.popular.all)); add(popularArray(r.popular.noConcept)) })
                put("keywords", JsonArray(r.keywords.map { (word, n) -> buildJsonArray { add(word); add(n) } }))
                put("sorts", buildJsonObject { sorts.forEach { (sort, line) -> put(sort.name, line) } })
                put("icons", buildJsonObject { r.icons.forEach { (url, bytes) -> put(url, b64.encode(bytes)) } })
                put("cover", r.cover?.let { JsonPrimitive(b64.encode(it)) } ?: JsonNull)
                put("users", index.size)
                // 오늘이 낀 기간만 날 수와 다르다. 같으면 적지 않아 예전 꼴 그대로 둔다.
                if (r.averageDays != r.dates.days.toDouble()) put("avgDays", r.averageDays)
            })
        }
        return buildString {
            append(head.toString())
            for (user in index.keys) append('\n').append(userArray(user).toString())
        }
    }

    /** 깨졌거나 다른 판이 쓴 꼴이면 null. */
    fun decode(text: String): GalleryRankingState.Done? = runCatching {
        val lines = text.lineSequence().iterator()
        val head = Json.parseToJsonElement(lines.next()).jsonObject
        if (head.int("v") != VERSION) return null
        val r = head.getValue("result").jsonObject
        val users = ArrayList<RankedUser>(r.int("users"))
        repeat(r.int("users")) { users += user(Json.parseToJsonElement(lines.next()).jsonArray) }
        if (lines.hasNext()) return null
        val b64 = Base64.Default
        val request = GalleryRankingRequest(head.string("input"), RankingPeriod.valueOf(head.string("period")),
            LocalDate.parse(head.string("from"))..LocalDate.parse(head.string("to")))
        val g = r.getValue("gallery").jsonArray
        val s = r.getValue("summary").jsonArray
        val popular = r.getValue("popular").jsonArray
        val result = GalleryRankingResult(
            gallery = RankingGallery(g.str(0), GalleryKind.valueOf(g.str(1)), g.str(2), g.str(3)),
            period = RankingPeriod.valueOf(r.string("period")),
            dates = LocalDate.parse(r.string("from"))..LocalDate.parse(r.string("to")),
            rankings = r.getValue("sorts").jsonObject.entries.associate { (sort, line) ->
                RankingSort.valueOf(sort) to line.jsonPrimitive.content.let { if (it.isEmpty()) emptyList() else it.split(',').map { i -> users[i.toInt()] } }
            },
            postCount = r.int("posts"),
            commentCount = r.int("comments"),
            icons = r.getValue("icons").jsonObject.mapValues { b64.decode(it.value.jsonPrimitive.content) },
            cover = (r.getValue("cover") as? JsonPrimitive)?.takeIf { it.isString }?.let { b64.decode(it.content) },
            commentsSkipped = r.getValue("skipped").jsonPrimitive.boolean,
            // 12-17 전에 저장한 결과엔 없다.
            commentsMissing = (r["missing"] as? JsonPrimitive)?.booleanOrNull ?: false,
            summary = GallerySummary(s.int(0), s.int(1), s.int(2), s[3].jsonPrimitive.double, s.int(4), s.int(5), s[6].jsonPrimitive.double),
            popular = PopularPosts(popularList(popular[0].jsonArray), popularList(popular[1].jsonArray)),
            keywords = r.getValue("keywords").jsonArray.map { it.jsonArray.let { k -> k.str(0) to k.int(1) } },
            // 예전 파일엔 없다: 그때처럼 기간 전체 날 수로 나눈다.
            averageDays = r["avgDays"]?.jsonPrimitive?.double ?: (LocalDate.parse(r.string("from"))..LocalDate.parse(r.string("to"))).days.toDouble()
        )
        GalleryRankingState.Done(request, result)
    }.onFailure { if (it is OutOfMemoryError) throw it }.getOrNull()

    private fun popularArray(posts: List<PopularPost>) = JsonArray(posts.map {
        buildJsonArray { add(it.no); add(it.title); add(it.writer); add(it.views); add(it.comments); add(it.concept); add(it.recommends) }
    })

    private fun popularList(rows: JsonArray) = rows.map {
        val p = it.jsonArray
        PopularPost(p[0].jsonPrimitive.long, p.str(1), p.str(2), p.int(3), p.int(4), p[5].jsonPrimitive.boolean, p.int(6))
    }

    private fun userArray(u: RankedUser) = buildJsonArray {
        add(u.nick); add(u.idLabel); add(u.activityMinutes); add(u.posts); add(u.comments); add(u.postRank); add(u.commentRank)
        add(JsonArray(u.dayBlocks.flatMap { listOf(JsonPrimitive(it.first), JsonPrimitive(it.last)) }))
        add(u.avgCommentsPerPost)
        add(u.topComment?.let { (text, pct) -> buildJsonArray { add(text); add(pct) } } ?: JsonNull)
        add(u.dcconPercent); add(u.iconUrl); add(u.hasUid); add(u.received); add(u.plainPosts); add(u.concepts); add(u.noReply)
        add(u.views); add(u.dccons); add(u.answered); add(u.commentsFromOthers)
    }

    private fun user(a: JsonArray): RankedUser {
        require(a.size == 21)
        val blocks = a[7].jsonArray
        return RankedUser(
            nick = a.str(0), idLabel = a.str(1), activityMinutes = a.int(2), posts = a.int(3), comments = a.int(4),
            postRank = a.int(5), commentRank = a.int(6),
            dayBlocks = (0 until blocks.size step 2).map { blocks.int(it)..blocks.int(it + 1) },
            avgCommentsPerPost = a[8].jsonPrimitive.intOrNull,
            topComment = (a[9] as? JsonArray)?.let { it.str(0) to it.int(1) },
            dcconPercent = a[10].jsonPrimitive.intOrNull, iconUrl = a.str(11), hasUid = a[12].jsonPrimitive.boolean,
            received = a.int(13), plainPosts = a.int(14), concepts = a.int(15), noReply = a.int(16), views = a[17].jsonPrimitive.long,
            dccons = a.int(18), answered = a.int(19), commentsFromOthers = a.int(20)
        )
    }

    private fun kotlinx.serialization.json.JsonArrayBuilder.add(value: String) = add(JsonPrimitive(value))
    private fun kotlinx.serialization.json.JsonArrayBuilder.add(value: Number?) = add(value?.let(::JsonPrimitive) ?: JsonNull)
    private fun kotlinx.serialization.json.JsonArrayBuilder.add(value: Boolean) = add(JsonPrimitive(value))
    private fun JsonArray.str(i: Int) = (this[i] as JsonPrimitive).also { require(it.isString) }.content
    private fun JsonArray.int(i: Int) = this[i].jsonPrimitive.int
    private fun Map<String, JsonElement>.string(key: String) = (getValue(key) as JsonPrimitive).also { require(it.isString) }.content
    private fun Map<String, JsonElement>.int(key: String) = getValue(key).jsonPrimitive.int
}

package com.dccleaner.app.userposts

import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.ranking.RankingGallery
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.datetime.LocalDateTime
import com.dccleaner.app.recap.isOutOfMemory

/**
 * 반고닉 글 찾기 결과 파일(`userposts.json`). 찾은 글·요약과 다음에 받을 자리를 함께 둬서, 앱을 다시 켜도 결과를 보여 주고 이어서 찾는다.
 * 찾는 사람은 로그인 계정과 상관없어(로그인 없이도 쓴다) 파일은 하나, 로그아웃하면 지운다.
 */
internal object UserPostSearchStore {
    const val FILE = "userposts.json"
    private const val VERSION = 1

    fun encode(state: UserPostSearchState.Active, cursor: SearchCursor): String = buildJsonObject {
        put("v", VERSION)
        putJsonObject("request") {
            put("gallery", state.request.galleryInput)
            put("kind", state.request.kind.name)
            put("value", state.request.value)
            put("nickname", state.request.nickname)
        }
        putJsonObject("target") {
            put("galleryId", state.target.gallery.id)
            put("galleryKind", state.target.gallery.kind.name)
            put("galleryName", state.target.gallery.name)
            put("coverUrl", state.target.gallery.coverUrl)
            put("kind", state.target.kind.name)
            put("value", state.target.value)
            put("nickname", state.target.nickname)
        }
        putJsonArray("posts") {
            state.posts.forEach { p ->
                addJsonObject {
                    put("no", p.no); put("title", p.title); put("subject", p.subject); put("kind", p.kind.name)
                    put("recommended", p.recommended); put("comments", p.commentCount); put("nick", p.nick)
                    put("uid", p.uid); put("ip", p.ip); put("time", p.time?.toString()); put("views", p.views)
                    put("recommends", p.recommends)
                }
            }
        }
        put("progress", state.progress)
        put("checkedPosts", state.checkedPosts)
        put("lastRoundEmpty", state.lastRoundEmpty)
        state.error?.let { put("error", it) }
        putJsonObject("cursor") {
            put("window", cursor.window)
            put("page", cursor.page)
            put("windowLastPage", cursor.windowLastPage)
            cursor.totalPositions?.let { put("totalPositions", it) }
            put("rowsSeen", cursor.rowsSeen)
            put("rowsWithWriter", cursor.rowsWithWriter)
            put("exhausted", cursor.exhausted)
        }
    }.toString()

    /**
     * 되살린 결과는 멈춘 상태(찾는 중 아님)로 돌려준다. 버전이 다르거나 칸이 하나라도 없거나 틀리면(깨진 파일) null.
     */
    fun decode(text: String): Pair<UserPostSearchState.Active, SearchCursor>? = runCatching {
        val o = Json.parseToJsonElement(text).jsonObject
        require(o.int("v") == VERSION)
        val r = o.obj("request")
        val request = UserPostSearchRequest(r.str("gallery"), UserPostTargetKind.valueOf(r.str("kind")), r.str("value"), r.str("nickname"))
        val t = o.obj("target")
        val target = UserPostTarget(
            RankingGallery(t.str("galleryId"), GalleryKind.valueOf(t.str("galleryKind")), t.str("galleryName"), t.str("coverUrl")),
            UserPostTargetKind.valueOf(t.str("kind")), t.str("value"), t.str("nickname"))
        val posts = o.getValue("posts").jsonArray.map { e ->
            val p = e.jsonObject
            FoundPost(p.long("no"), p.str("title"), p.str("subject"), PostKind.valueOf(p.str("kind")), p.bool("recommended"),
                p.int("comments"), p.str("nick"), p.str("uid"), p.str("ip"), p["time"]?.jsonPrimitive?.contentOrNull?.let(LocalDateTime::parse), p.int("views"),
                p.int("recommends"))
        }
        val c = o.obj("cursor")
        val cursor = SearchCursor(c.str("window"), c.int("page"), c.int("windowLastPage"),
            c["totalPositions"]?.jsonPrimitive?.long, c.int("rowsSeen"), c.int("rowsWithWriter"), c.bool("exhausted"))
        val state = UserPostSearchState.Active(request, target, posts, loading = false, exhausted = cursor.exhausted,
            progress = o.getValue("progress").jsonPrimitive.float, lastRoundEmpty = o.bool("lastRoundEmpty"),
            error = (o["error"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
            checkedPosts = o.long("checkedPosts"), untilEnd = false)
        state to cursor
    }.onFailure { if (it.isOutOfMemory()) throw it }.getOrNull()

    private fun JsonObject.obj(key: String) = getValue(key).jsonObject
    private fun JsonObject.str(key: String) = getValue(key).jsonPrimitive.also { require(it.isString) }.content
    private fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.int
    private fun JsonObject.long(key: String) = getValue(key).jsonPrimitive.long
    private fun JsonObject.bool(key: String) = getValue(key).jsonPrimitive.boolean
}

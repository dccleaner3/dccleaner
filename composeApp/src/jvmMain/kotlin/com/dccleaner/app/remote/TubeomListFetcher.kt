package com.dccleaner.app.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.net.HttpURLConnection
import java.net.URI

/** 투범(투표 거부 도배 매크로)만 쓰는 댓글 문구 목록. 사이트 `docs/tubeom.html`과 같은 파일을 읽는다. */
internal const val TUBEOM_LIST_URL = "https://raw.githubusercontent.com/dccleaner3/dccleaner/main/docs/tubeom.json"
private const val TUBEOM_LIST_MAX_LENGTH = 4L * 1024 * 1024

/**
 * 댓글 자동 정리는 문구가 댓글 안에 들어 있으면 지운다. 목록의 문구는 지금 8자 이상이지만 만드는 규칙이 바뀌어도 받게 5자까지 둔다. 그보다 짧은 문구는 남의 평범한 댓글 안에도 들어 있을 수 있어
 * 목록 파일이 잘못돼도 넓게 지우지 않게 앱에서도 한 번 더 거른다.
 */
internal const val TUBEOM_MIN_LENGTH = 5

/** 목록 파일이 아니거나 쓸 문장이 없으면 null. 줄바꿈이 든 문장은 앱 칸에서 두 줄로 쪼개지므로 뺀다. */
internal fun parseTubeomList(text: String): List<String>? = runCatching {
    val root = Json.parseToJsonElement(text) as? JsonObject ?: return null
    val sentences = root["sentences"] as? JsonArray ?: return null
    sentences.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
        .filter { it.length >= TUBEOM_MIN_LENGTH && '\n' !in it && '\r' !in it }
        .distinct()
        .takeIf { it.isNotEmpty() }
}.getOrNull()

/**
 * 디시 앱에 붙여 넣을 목록(`dcapp`): "투표" 한 단어 + 투표 글자 없는 투범 댓글을 막는 줄(사용자 2026-12-20: "투표"를 이미 막는
 * 사람이 많고, 디시 앱은 가리기만 해서 되돌릴 수 있다). 앱이 지우는 데에는 쓰지 않으므로 길이로 거르지 않는다.
 */
internal fun parseTubeomDcAppList(text: String): List<String>? = runCatching {
    val root = Json.parseToJsonElement(text) as? JsonObject ?: return null
    val lines = root["dcapp"] as? JsonArray ?: return null
    lines.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
        .filter { it.isNotEmpty() && '\n' !in it && '\r' !in it }
        .distinct()
        .takeIf { it.isNotEmpty() }
}.getOrNull()

object TubeomListFetcher {
    suspend fun fetch(): List<String>? = fetchText()?.let(::parseTubeomList)

    suspend fun fetchDcApp(): List<String>? = fetchText()?.let(::parseTubeomDcAppList)

    private suspend fun fetchText(): String? = withContext(Dispatchers.IO) {
        val connection = URI(TUBEOM_LIST_URL).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 5_000
        connection.readTimeout = 10_000
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Cache-Control", "no-cache")
        connection.setRequestProperty("User-Agent", "DCCleaner")
        try {
            if (connection.responseCode !in 200..299) return@withContext null
            if (connection.contentLengthLong > TUBEOM_LIST_MAX_LENGTH) return@withContext null
            val response = connection.inputStream.bufferedReader().use { it.readText() }
            if (response.length > TUBEOM_LIST_MAX_LENGTH) null else response
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }
}

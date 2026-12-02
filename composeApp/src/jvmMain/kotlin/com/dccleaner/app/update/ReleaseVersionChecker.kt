package com.dccleaner.app.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URI

object ReleaseVersionChecker {
    private const val LATEST_RELEASE_URL = "https://api.github.com/repos/dccleaner3/dccleaner/releases/latest"

    suspend fun fetchLatestVersion(): String? = fetchLatestRelease()?.version

    /** 최신 릴리스의 버전과 파일 목록(이름·주소·지문·크기). 읽지 못하면 null. */
    suspend fun fetchLatestRelease(): LatestRelease? = withContext(Dispatchers.IO) {
        val connection = URI(LATEST_RELEASE_URL).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("Accept", "application/vnd.github.v3+json")
        connection.setRequestProperty("User-Agent", "DCCleaner")

        try {
            if (connection.responseCode !in 200..299) return@withContext null
            parseLatestRelease(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }
}

/** GitHub `releases/latest` 응답. 버전이 없으면 null, 형식이 이상한 파일은 뺀다. */
internal fun parseLatestRelease(json: String): LatestRelease? = runCatching {
    val root = Json.parseToJsonElement(json).jsonObject
    val version = root["tag_name"]?.jsonPrimitive?.contentOrNull?.removePrefix("v")?.takeIf { it.isNotBlank() }
        ?: return@runCatching null
    val assets = (root["assets"] as? JsonArray).orEmpty().mapNotNull { element ->
        val asset = element as? JsonObject ?: return@mapNotNull null
        val name = asset["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        val url = asset["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
        ReleaseAsset(name, url, parseSha256Digest(asset["digest"]?.jsonPrimitive?.contentOrNull),
            asset["size"]?.jsonPrimitive?.longOrNull ?: 0L)
    }
    LatestRelease(version, assets)
}.getOrNull()

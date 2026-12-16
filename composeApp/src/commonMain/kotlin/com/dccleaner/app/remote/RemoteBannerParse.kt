package com.dccleaner.app.remote

import com.dccleaner.app.model.RemoteBannerConfig
import com.dccleaner.app.ui.card.isVersionNewer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 공지 띠 파일(공개 저장소 docs/ad.json). 앱·아이폰판이 같이 읽는다. */
const val REMOTE_BANNER_URL = "https://raw.githubusercontent.com/dccleaner3/dccleaner/main/docs/ad.json"
const val REMOTE_BANNER_MAX_LENGTH = 64 * 1024

/** 공지 띠 파일 풀기. 꺼졌거나 글이 없거나 틀리면 null. */
fun parseRemoteBanner(response: String): RemoteBannerConfig? = runCatching {
    val json = Json.parseToJsonElement(response).jsonObject
    if (json["enabled"]?.jsonPrimitive?.booleanOrNull != true) return null

    val text = json.stringOrNull("text")?.takeIf { it.isNotBlank() } ?: return null
    val id = json.stringOrNull("id")?.takeIf { it.isNotBlank() } ?: text

    RemoteBannerConfig(
        id = id,
        type = json.stringOrNull("type")?.lowercase() ?: "notice",
        text = text,
        actionText = json.stringOrNull("actionText")?.takeIf { it.isNotBlank() },
        actionUrl = json.stringOrNull("actionUrl")
            ?.takeIf { it.startsWith("https://") || it.startsWith("http://") },
        backgroundColor = json.stringOrNull("backgroundColor"),
        textColor = json.stringOrNull("textColor"),
        dismissible = json["dismissible"]?.jsonPrimitive?.booleanOrNull ?: true,
        maxVersion = json.stringOrNull("maxVersion")?.takeIf { it.isNotBlank() }
    )
}.getOrNull()

/** [RemoteBannerConfig.maxVersion]보다 새 앱에는 띠를 숨긴다. */
fun RemoteBannerConfig.showsOn(appVersion: String): Boolean =
    maxVersion == null || !isVersionNewer(appVersion, maxVersion)

private fun Map<String, JsonElement>.stringOrNull(key: String): String? =
    this[key]?.jsonPrimitive?.contentOrNull

package com.dccleaner.app.network

import com.dccleaner.app.dm.DmDcconPack
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** `dccon/lists`에 recent를 물은 답. 쓴 것이 없으면 list가 빈 글자로 온다. */
internal fun parseRecentDccons(text: String): List<String>? = runCatching {
    ((Json.parseToJsonElement(text).jsonObject.getValue("list") as? JsonObject)?.get("detail") as? JsonArray).orEmpty().mapNotNull { dcconPath((it as JsonObject).stringValue("list_img")) }
}.getOrNull()

/** `dccon/lists`의 답. 디시콘이 없으면 빈 목록, 알아볼 수 없으면 null. */
internal fun parseMyDccons(text: String): List<DmDcconPack>? = runCatching {
    (Json.parseToJsonElement(text).jsonObject["list"] as JsonArray).map { it.jsonObject }.map { pack ->
        DmDcconPack(pack.stringValue("title"), (pack["detail"] as? JsonArray).orEmpty().mapNotNull { dcconPath((it as JsonObject).stringValue("list_img")) })
    }.filter { it.paths.isNotEmpty() }
}.getOrNull()

private fun JsonObject.stringValue(key: String): String = this[key]?.jsonPrimitive?.contentOrNull.orEmpty()

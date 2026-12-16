package com.dccleaner.app.runtime

import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.model.RestrictedSnapshot
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

private val restrictedGson = Gson()
private val restrictedListType = object : TypeToken<List<RestrictedGallery>>() {}.type

/** [RestrictedPostDecisions.snapshot]을 저장할 글자로. */
fun encodeRestrictedSnapshot(snapshot: RestrictedSnapshot): String = restrictedGson.toJson(snapshot)

/** 저장한 글자를 되살린다. 예전 형식(답을 기다리는 갤러리 목록만, 작업 id 없음)도 읽는다. 못 읽으면 null. */
@Suppress("USELESS_ELVIS", "SENSELESS_COMPARISON")
fun decodeRestrictedSnapshot(json: String): RestrictedSnapshot? = runCatching {
    val read = if (json.trimStart().startsWith("[")) RestrictedSnapshot(galleries = restrictedGson.fromJson(json, restrictedListType))
        else restrictedGson.fromJson(json, RestrictedSnapshot::class.java)
    // Gson은 빠진 목록·맵을 null로 둔다.
    RestrictedSnapshot(
        owner = read.owner,
        galleries = (read.galleries ?: emptyList()).filter { it.key != null && it.key.isNotEmpty() && it.postNumbers != null && it.postNumbers.isNotEmpty() }
            .map { it.copy(name = it.name ?: it.key) },
        answers = read.answers ?: emptyMap(),
        loginId = read.loginId
    )
}.getOrNull()

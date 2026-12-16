package com.dccleaner.app.runtime

import com.dccleaner.app.model.RestrictedGallery
import com.dccleaner.app.model.RestrictedSnapshot
import kotlinx.coroutines.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.js.Promise

/*
 * 아이폰 사파리: 앱 KeptPosts와 같은 "조건으로 남긴 글" 기억(계정별, 최근 5만 개, 삭제 설정 "초기화" 때 그 종류를 지움).
 * 갤로그 사이트의 IndexedDB에 둔다: 적는 것은 내 글 번호와 그때 본 추천·댓글·조회 수, 내가 댓글 단 남의 글 주소뿐이라
 * 공개 갤로그에 이미 보이는 정보다(비밀 아님, 디시 페이지가 읽어도 새로 알게 되는 것이 없다). 엔진은 바로(동기로) 묻기 때문에
 * 열 때 한 번 읽어 메모리에 두고, 바뀔 때마다 저장소에도 적는다. 못 읽거나 못 쓰면(개인 정보 보호 모드 등) 이번 실행만 기억한다.
 */

private const val KEPT_DB_JS = """
  if (!window.__dccKeptDb) window.__dccKeptDb = new Promise((ok, no) => {
    try {
      const r = indexedDB.open('dcc-kept', 1);
      r.onupgradeneeded = () => r.result.createObjectStore('kept');
      r.onsuccess = () => ok(r.result);
      r.onerror = () => no(r.error);
    } catch (e) { no(e); }
  });
  const db = window.__dccKeptDb;
"""

// 오래된 것부터 "키\t값" 줄들. [limit]을 넘친 오래된 것은 지운다. 못 읽으면 빈 글자.
@JsFun("""(limit) => { """ + KEPT_DB_JS + """
  return db.then(d => new Promise(ok => {
    const tx = d.transaction('kept', 'readwrite'), st = tx.objectStore('kept'), all = [];
    tx.onerror = () => ok('');
    st.openCursor().onsuccess = e => {
      const c = e.target.result;
      if (c) { all.push([c.key, c.value]); c.continue(); return; }
      all.sort((a, b) => ((a[1] && a[1].t) || 0) - ((b[1] && b[1].t) || 0));
      const drop = Math.max(all.length - limit, 0);
      for (let i = 0; i < drop; i++) st.delete(all[i][0]);
      ok(all.slice(drop).map(x => x[0] + '\t' + ((x[1] && x[1].v) || '')).join('\n'));
    };
  })).catch(() => '') }""")
private external fun jsKeptLoad(limit: Int): Promise<JsString>

@JsFun("""(key, value) => { """ + KEPT_DB_JS + """
  window.__dccKeptSeq = ((window.__dccKeptSeq || 0) + 1) % 1000;
  const t = Date.now() * 1000 + window.__dccKeptSeq;
  return db.then(d => new Promise(ok => { const tx = d.transaction('kept', 'readwrite'); tx.objectStore('kept').put({ v: value, t: t }, key);
    tx.oncomplete = () => ok(true); tx.onerror = () => ok(false); })).catch(() => false) }""")
private external fun jsKeptPut(key: String, value: String): Promise<JsBoolean>

@JsFun("""(prefix) => { """ + KEPT_DB_JS + """
  return db.then(d => new Promise(ok => { const tx = d.transaction('kept', 'readwrite');
    tx.objectStore('kept').delete(IDBKeyRange.bound(prefix, prefix + '￿'));
    tx.oncomplete = () => ok(true); tx.onerror = () => ok(false); })).catch(() => false) }""")
private external fun jsKeptForget(prefix: String): Promise<JsBoolean>

internal object WebKeptPosts {
    const val LIMIT = 50_000
    private const val POST = "P"
    private const val OTHERS_POST = "C"
    /** "계정\t종류\t번호(또는 주소)" → 값. 오래된 것부터. */
    private val entries = LinkedHashMap<String, String>()

    private fun key(owner: String, kind: String, id: String) = "$owner\t$kind\t$id"

    /** 저장소에서 읽어 메모리에 둔다(웹 화면이 열 때 한 번). 그 사이 이번 실행에서 기억한 것은 남긴다. */
    suspend fun load() {
        val stored = LinkedHashMap<String, String>()
        jsKeptLoad(LIMIT).await<JsString>().toString().lineSequence().forEach { line ->
            val parts = line.split('\t', limit = 4)
            if (parts.size >= 3) stored[key(parts[0], parts[1], parts[2])] = parts.getOrNull(3).orEmpty()
        }
        stored.putAll(entries)
        entries.clear()
        entries.putAll(stored)
        trim()
    }

    fun counts(owner: String, postNo: String): KeptCounts? {
        val parts = entries[key(owner, POST, postNo)]?.split('\t') ?: return null
        return KeptCounts(parts.getOrNull(0)?.toIntOrNull() ?: -1, parts.getOrNull(1)?.toIntOrNull() ?: -1, parts.getOrNull(2)?.toIntOrNull() ?: -1)
    }

    fun rememberCounts(owner: String, postNo: String, counts: KeptCounts) =
        put(key(owner, POST, postNo), "${counts.recommend}\t${counts.comment}\t${counts.view}")

    fun isOthersPost(owner: String, postUrl: String): Boolean = key(owner, OTHERS_POST, postUrl) in entries

    fun rememberOthersPost(owner: String, postUrl: String) = put(key(owner, OTHERS_POST, postUrl), "")

    /** 삭제 설정 "초기화": 그 계정의 그 종류("posting"·"comment") 기억을 지운다(앱 KeptPosts.forget과 같음). */
    suspend fun forget(owner: String, type: String) {
        val prefix = key(owner, if (type == "posting") POST else OTHERS_POST, "")
        entries.keys.removeAll { it.startsWith(prefix) }
        jsKeptForget(prefix).await<JsBoolean>()
    }

    private fun put(key: String, value: String) {
        if (key.substringBefore('\t').isEmpty() || '\n' in key || '\n' in value) return
        entries.remove(key)
        entries[key] = value
        trim()
        jsKeptPut(key, value)
    }

    private fun trim() {
        val it = entries.entries.iterator()
        while (entries.size > LIMIT && it.hasNext()) { it.next(); it.remove() }
    }

    /** 시험용: 메모리만 비운다(저장소는 그대로). */
    internal fun dropMemory() = entries.clear()
}

/** 삭제 제한 말머리 질문 저장분(앱 restricted_pending.json과 같은 칸). */
internal fun encodeWebRestricted(snapshot: RestrictedSnapshot): String = buildJsonObject {
    snapshot.owner?.let { put("owner", it) }
    snapshot.loginId?.let { put("loginId", it) }
    put("galleries", JsonArray(snapshot.galleries.map { g ->
        buildJsonObject { put("key", g.key); put("name", g.name); put("postNumbers", JsonArray(g.postNumbers.map(::JsonPrimitive))) }
    }))
    put("answers", JsonObject(snapshot.answers.mapValues { JsonPrimitive(it.value) }))
}.toString()

/** 못 읽으면 null. 빈 갤러리·번호 없는 갤러리는 뺀다(앱 decodeRestrictedSnapshot과 같음). */
internal fun decodeWebRestricted(text: String?): RestrictedSnapshot? = runCatching {
    val o = Json.parseToJsonElement(text ?: return null).jsonObject
    RestrictedSnapshot(
        owner = o["owner"]?.jsonPrimitive?.contentOrNull,
        galleries = o["galleries"]?.jsonArray.orEmpty().map { it.jsonObject }.mapNotNull { g ->
            val key = g["key"]?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotEmpty) ?: return@mapNotNull null
            val numbers = g["postNumbers"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            RestrictedGallery(key, g["name"]?.jsonPrimitive?.contentOrNull ?: key, numbers)
        },
        answers = o["answers"]?.jsonObject.orEmpty().mapValues { it.value.jsonPrimitive.boolean },
        loginId = o["loginId"]?.jsonPrimitive?.contentOrNull
    )
}.getOrNull()

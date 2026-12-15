package com.dccleaner.app.runtime

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * 일반 삭제에서 조건 때문에 남긴 글을 계정별로 기기에만 적어 둔다. 다음 삭제에서 같은 글을 다시 열지 않으려고 쓴다 — 요청 간격은 그대로, 요청 수만 준다.
 * 글: 추천·댓글·조회 기준으로 남긴 갤로그 글 번호와 그때 본 값. 댓글: "내 글에 단 댓글만"에서 남의 글로 확인한 글 주소.
 * 최근 [LIMIT]개만 둔다. 남긴 것만 더하는 파일이라 읽을 때 넘친 만큼 정리한다.
 */
object KeptPosts {
    /** 플랫폼이 시작할 때 정한다. 없으면 기억하지 않는다(테스트끼리 섞이지 않게). */
    @Volatile var storeFile: File? = null

    internal const val LIMIT = 50_000
    private const val POST = "P"
    private const val OTHERS_POST = "C"

    /** "계정\t종류\t번호(또는 주소)" → 값("추천\t댓글\t조회", 댓글 쪽은 빈 값). 오래된 것부터. */
    private val entries = LinkedHashMap<String, String>()
    private var loadedFrom: File? = null
    private var loaded = false

    private fun key(owner: String, kind: String, id: String) = "$owner\t$kind\t$id"

    @Synchronized internal fun counts(owner: String, postNo: String): KeptCounts? {
        val parts = loaded()[key(owner, POST, postNo)]?.split('\t') ?: return null
        return KeptCounts(parts.getOrNull(0)?.toIntOrNull() ?: -1, parts.getOrNull(1)?.toIntOrNull() ?: -1, parts.getOrNull(2)?.toIntOrNull() ?: -1)
    }

    @Synchronized internal fun rememberCounts(owner: String, postNo: String, counts: KeptCounts) =
        put(key(owner, POST, postNo), "${counts.recommend}\t${counts.comment}\t${counts.view}")

    @Synchronized internal fun isOthersPost(owner: String, postUrl: String): Boolean = key(owner, OTHERS_POST, postUrl) in loaded()

    @Synchronized internal fun rememberOthersPost(owner: String, postUrl: String) = put(key(owner, OTHERS_POST, postUrl), "")

    /** 삭제 설정 "초기화": 그 계정의 그 종류("posting"·"comment") 기억을 지운다. */
    @Synchronized fun forget(owner: String, type: String) {
        val prefix = key(owner, if (type == "posting") POST else OTHERS_POST, "")
        if (loaded().keys.removeAll { it.startsWith(prefix) }) rewrite()
    }

    private fun put(key: String, value: String) {
        val file = storeFile ?: return
        if (owner(key).isEmpty() || '\n' in key || '\n' in value) return
        val map = loaded()
        map.remove(key)
        map[key] = value
        trim(map)
        runCatching { file.parentFile?.mkdirs(); file.appendText("$key\t$value\n") }
    }

    private fun owner(key: String) = key.substringBefore('\t')

    private fun trim(map: LinkedHashMap<String, String>): Boolean {
        var removed = false
        val it = map.entries.iterator()
        while (map.size > LIMIT && it.hasNext()) { it.next(); it.remove(); removed = true }
        return removed
    }

    private fun loaded(): LinkedHashMap<String, String> {
        val file = storeFile
        if (loaded && loadedFrom == file) return entries
        entries.clear()
        loaded = true
        loadedFrom = file
        var lines = 0
        runCatching { file?.takeIf(File::isFile)?.forEachLine { line ->
            val parts = line.split('\t', limit = 4)
            if (parts.size < 3) return@forEachLine
            lines++
            val key = key(parts[0], parts[1], parts[2])
            entries.remove(key)
            entries[key] = parts.getOrNull(3).orEmpty()
        } }
        // 같은 글을 거듭 적었거나 넘친 줄이 쌓였으면 남은 것만 다시 쓴다.
        if (trim(entries) || lines > entries.size + LIMIT / 5) rewrite()
        return entries
    }

    private fun rewrite() {
        val file = storeFile ?: return
        runCatching {
            file.parentFile?.mkdirs()
            val part = File(file.path + ".part")
            part.writeText(entries.entries.joinToString("") { (key, value) -> "$key\t$value\n" })
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

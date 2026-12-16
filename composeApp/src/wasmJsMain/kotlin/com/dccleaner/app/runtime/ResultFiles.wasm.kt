package com.dccleaner.app.runtime

import com.dccleaner.app.ranking.GalleryRankingStore
import kotlinx.browser.localStorage

// 아이폰 사파리: 결과는 이 사이트(gallog.dcinside.com)의 저장소에만. 디시가 쓰는 값과 섞이지 않게 앞에 이름표를 붙인다.
private const val KEY = "dcc-result:"

actual object ResultFiles {
    actual fun forAccount(kind: String, userId: String): String =
        kind + "_" + userId.lowercase().replace(Regex("[^a-z0-9_-]"), "_") + ".json"
    actual fun exists(name: String): Boolean = read(name) != null
    actual fun read(name: String): String? = runCatching { localStorage.getItem(KEY + name) }.getOrNull()
    // 저장소가 꽉 차면(약 5MB) false: 결과는 화면에 그대로 있다. 리캡·갤창랭킹은 옛 결과가 다시 열 때 되살아나지 않게 지운다.
    // 반고닉 글 찾기 중간 저장·방명록 초안은 앞 파일이 이어 찾을 지점이라 남긴다(앱과 같음).
    actual fun write(name: String, text: String): Boolean =
        runCatching { localStorage.setItem(KEY + name, text) }.isSuccess.also { if (!it && dropsOnFailedWrite(name)) delete(name) }

    private fun dropsOnFailedWrite(name: String) = name.startsWith("recap_") || name == GalleryRankingStore.FILE
    actual fun delete(name: String) { runCatching { localStorage.removeItem(KEY + name) } }
    actual fun list(prefix: String): List<String> = runCatching {
        (0 until localStorage.length).mapNotNull { localStorage.key(it) }.filter { it.startsWith(KEY + prefix) }.map { it.removePrefix(KEY) }.sorted()
    }.getOrNull().orEmpty()

    actual fun deleteAll(prefix: String) {
        runCatching {
            (0 until localStorage.length).mapNotNull { localStorage.key(it) }.filter { it.startsWith(KEY + prefix) }.forEach(localStorage::removeItem)
        }
    }
}

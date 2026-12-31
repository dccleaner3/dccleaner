package com.dccleaner.app.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** 명단 사이트가 요청이 많다고 잠시 막았다(429·503). 쉬었다 다시 하면 된다. */
class ListSiteBusyException(val status: Int) : IllegalStateException("사이트가 요청을 잠시 막았어요. ($status)")

fun isListSiteBusy(status: Int): Boolean = status == 429 || status == 503

/** 링크 사이 간격. 연달아 보내면 pastebin이 429로 막는다. 간격만으로는 안 없어져(2026-12-24 실측: 10초 간격도 일부 429) 아래 재시도가 본체다. */
internal const val LIST_LINK_GAP_MS = 2_000L
/** 막힌 링크만 모아 다시 하기 전 쉬는 시간(합쳐서 약 2분). pastebin은 Retry-After를 주지 않는다. */
internal val LIST_LINK_RETRY_MS = listOf(5_000L, 15_000L, 30_000L, 60_000L)
/** 받아 둔 글을 다시 쓰는 시간. 지나면 새로 읽는다(그사이 명단에서 뺀 사람에게 보내지 않게). */
internal const val LIST_LINK_KEEP_MS = 10 * 60_000L
/** 이만큼 잇달아 막히거나 실패하면 사이트 전체나 인터넷 문제로 보고 그 바퀴를 멈춘다(더 보내면 더 오래 막힐 수 있다). */
private const val BUSY_IN_A_ROW = 3

/**
 * 명단 링크를 하나씩 차례로 읽는다. 막힌 링크는 뒤로 미루고 나머지부터 읽은 뒤, 쉬었다 다시 읽는다
 * (같은 링크만 계속 막히기도 해서, 하나를 붙잡고 기다리면 나머지도 못 읽는다).
 * 읽은 것은 [loaded](주소 → 글)에 남겨, 끝내 실패해 다시 눌러도 남은 링크만 읽는다. [onProgress]는 읽은 링크 수(겹친 주소는 한 번).
 */
internal suspend fun loadListLinks(
    links: List<String>,
    loaded: MutableMap<String, String>,
    onProgress: (done: Int) -> Unit,
    onResting: (Boolean) -> Unit = {},
    wait: suspend (Long) -> Unit = ::delay,
    load: suspend (String) -> String
): List<String> {
    val all = links.distinct()
    var pending = all.filter { it !in loaded }
    val failed = mutableListOf<Pair<Int, String>>()
    onProgress(all.size - pending.size)
    for (round in 0..LIST_LINK_RETRY_MS.size) {
        if (pending.isEmpty()) break
        if (round > 0) {
            onResting(true)
            wait(LIST_LINK_RETRY_MS[round - 1])
            onResting(false)
        }
        val busy = mutableListOf<String>()
        var tried = 0
        var inARow = 0
        for (url in pending) {
            if (inARow == BUSY_IN_A_ROW) break
            if (tried++ > 0) wait(LIST_LINK_GAP_MS)
            try {
                loaded[url] = load(url)
                inARow = 0
                onProgress(all.count { it in loaded })
            } catch (e: CancellationException) {
                throw e
            } catch (_: ListSiteBusyException) {
                busy += url
                inARow++
            } catch (e: Exception) {
                // 나머지도 읽어 두고, 안 되는 링크를 한꺼번에 알린다.
                failed += links.indexOf(url) + 1 to (e.message?.takeIf { it.isNotBlank() } ?: "명단을 불러오지 못했어요")
                inARow++
            }
        }
        if (failed.isNotEmpty()) error("${lineNumbers(failed.map { it.first })} 링크를 불러오지 못했어요: ${failed.first().second}")
        // 아직 안 해 본 링크를 앞에 둔다.
        pending = pending.drop(tried) + busy
    }
    if (pending.isNotEmpty()) {
        // 어느 줄인지 알아야 그 링크만 빼고 보낼 수도 있다.
        val which = lineNumbers(pending.map { links.indexOf(it) + 1 }.sorted())
        error("사이트가 요청을 잠시 막아 $which 링크를 못 읽었어요. 조금 뒤 다시 누르면 남은 링크만 읽어요.")
    }
    return links.map(loaded::getValue)
}

private fun lineNumbers(lines: List<Int>): String =
    lines.take(5).joinToString(", ") + "번째" + if (lines.size > 5) " 등 ${lines.size}개" else ""

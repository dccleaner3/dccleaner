package com.dccleaner.app.network

import com.dccleaner.app.model.GalleryBadges
import com.dccleaner.app.model.GalleryKindProgress
import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.runtime.GallogWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** 갤로그 글 목록 한 장에서 읽은 갤러리 종류. */
sealed interface GalleryKindLookup {
    data class Found(val kind: GalleryKind, val galleryId: String) : GalleryKindLookup
    /** 남은 글이 없어 주소로 알 수 없다. */
    data object Empty : GalleryKindLookup
    /** 차단·네트워크 오류. 이번엔 그만두고 다음에 목록을 불러올 때 다시 한다. */
    data object Failed : GalleryKindLookup
}

/**
 * 갤로그 갤러리 [gno]의 글·댓글 목록 HTML에서 첫 글 주소(`/board/`·`/mgallery/board/`·`/mini/board/`)로 종류를 가린다.
 * 목록에서 빠진 번호를 요청하면 디시가 전체 목록을 주므로, 그 갤러리 목록이 맞는지 먼저 본다.
 */
internal fun parseGalleryKind(html: String, gno: String): GalleryKindLookup {
    val doc = Jsoup.parse(html)
    if (gallogRequestedGalleryUnavailable(doc, html, gno)) return GalleryKindLookup.Empty
    // 갤로그 목록이 아니거나(차단·로그인·점검 페이지) 다른 갤러리 목록이면 믿지 않는다.
    if (doc.selectFirst("div.option_sort.gallog") == null || !gallogResponseMatchesRequestedGallery(html, gno)) return GalleryKindLookup.Failed
    val href = doc.selectFirst(".cont_listbox > li .gall_linkbox .link")?.attr("href")
        ?.let { if (it.startsWith("http")) it else "https://gall.dcinside.com${if (it.startsWith('/')) it else "/$it"}" }
        ?: return GalleryKindLookup.Empty
    val url = href.toHttpUrlOrNull() ?: return GalleryKindLookup.Empty
    val id = url.queryParameter("id") ?: return GalleryKindLookup.Empty
    val kind = when (url.pathSegments.firstOrNull()) {
        "mgallery" -> GalleryKind.MINOR
        "mini" -> GalleryKind.MINI
        else -> GalleryKind.MAJOR
    }
    return GalleryKindLookup.Found(kind, id)
}

/**
 * 갤러리 고르기 목록에 붙일 종류(마이너·미니)를 갤로그에서 하나씩 알아내 기기에 둔다.
 * 갤로그 갤러리 목록은 갤로그 안 번호와 이름만 주고, 종류는 그 갤러리 글 목록의 글 주소에만 있다.
 * 그래서 모르는 갤러리만 1초에 하나씩 첫 페이지를 읽고, 삭제·방명록이 도는 동안은 쉰다(겹치면 요청 제한에 걸릴 수 있다).
 * 번호는 갤로그마다 따로라 계정과 번호를 함께 키로 쓴다.
 */
object GalleryKinds {
    /** 플랫폼이 시작할 때 정한다. 없으면 기억만 하고 파일로 남기지 않는다. */
    @Volatile var storeFile: File? = null

    /** 갤로그 페이지 요청 간격([Cleaner.PAGE_REQUEST_DELAY])보다 조금 길게. 테스트만 바꾼다. */
    @Volatile internal var intervalMillis = 1_000L
    /** 글이 없어 몰랐던 갤러리는 하루 뒤에 다시 본다. */
    internal const val RETRY_UNKNOWN_MILLIS = 24 * 60 * 60_000L

    private class Entry(val kind: GalleryKind?, val galleryId: String, val checkedAt: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var entries: MutableMap<String, Entry>? = null
    private var user = ""
    /** 갤로그 번호 → 목록 종류("posting"·"comment"). */
    private val queue = LinkedHashMap<String, String>()
    private var worker: Job? = null
    /** 지금 묻고 있는 갤러리(계정 \t 번호). 그사이 목록이 다시 와도 또 넣지 않는다. */
    private var asking: String? = null
    /** 진행 표시: 이번에 확인한 수, 쉬는 중, 막혀서 그만둠. */
    private var roundDone = 0
    private var paused = false
    private var stoppedEarly = false
    /** 막혀서 그만둘 때 못 본 갤러리 수. */
    private var stoppedLeft = 0
    /** 가장 최근에 받은 조회 방법. 돌던 채우기도 다음 갤러리부터 이걸 쓴다. */
    private var lookup: (suspend (String, String, String) -> GalleryKindLookup)? = null

    private fun key(userId: String, gno: String) = "$userId\t$gno"

    /** 계정 [userId]의 갤로그 [postType] 목록을 불러왔다. 아는 종류는 바로 보여 주고 모르는 것만 [lookup]으로 채운다. */
    @Synchronized
    fun onGalleryList(
        userId: String,
        postType: String,
        gnos: Collection<String>,
        now: Long = System.currentTimeMillis(),
        lookup: suspend (userId: String, postType: String, gno: String) -> GalleryKindLookup
    ) {
        if (userId.isBlank()) return
        this.lookup = lookup
        val saved = loaded()
        if (userId != user) {
            user = userId
            queue.clear()
            roundDone = 0
        }
        // 목록에서 빠진 갤러리(글을 다 지움)는 물어도 전체 목록이 올 뿐이다.
        queue.entries.removeIf { (gno, type) -> type == postType && gno !in gnos }
        gnos.filter { gno ->
            val entry = saved[key(userId, gno)]
            key(userId, gno) != asking && (entry == null || (entry.kind == null && now - entry.checkedAt >= RETRY_UNKNOWN_MILLIS))
        }.forEach { queue.putIfAbsent(it, postType) }
        // 새 목록이면 새로 시작한다. 막혔던 갤러리도 모르는 채라 다시 들어온다.
        stoppedEarly = false
        publish()
        publishProgress()
        if (queue.isNotEmpty() && worker?.isActive != true) worker = scope.launch { drain() }
    }

    private suspend fun drain() {
        // 처음엔 목록을 불러오는 요청(글·댓글 목록, 내 정보)이 끝날 때까지 조금 더 기다린다.
        var wait = intervalMillis * 3
        while (true) {
            waitIdle()
            delay(wait)
            wait = intervalMillis
            // 쉬는 사이에 삭제가 시작됐으면 끝날 때까지 다시 기다린다.
            waitIdle()
            val next = synchronized(this) {
                val (gno, postType) = queue.entries.firstOrNull()?.toPair() ?: run {
                    worker = null
                    roundDone = 0
                    publishProgress()
                    return
                }
                queue.remove(gno)
                asking = key(user, gno)
                Next(requireNotNull(lookup), user, gno, postType)
            }
            val userId = next.userId
            val gno = next.gno
            val result = try {
                next.lookup(userId, next.postType, gno)
            } finally {
                synchronized(this) { asking = null }
            }
            synchronized(this) {
                val entry = when (result) {
                    is GalleryKindLookup.Found -> Entry(result.kind, result.galleryId, System.currentTimeMillis())
                    GalleryKindLookup.Empty -> Entry(null, "", System.currentTimeMillis())
                    // 막혔으면 이번엔 그만둔다. 다음에 목록을 불러올 때 남은 것부터 다시 한다. 바뀐 계정의 채우기는 지우지 않는다.
                    GalleryKindLookup.Failed -> {
                        // 갤로그가 막혔으면 그만두지 않고 다시 줄에 넣어 쉰다([waitIdle]이 풀릴 때까지 기다린다).
                        if (GallogWork.isBlocked && userId == user) {
                            queue.putIfAbsent(gno, next.postType)
                            return@synchronized
                        }
                        if (userId == user) {
                            stoppedLeft = queue.size + 1
                            queue.clear()
                            worker = null
                            stoppedEarly = true
                            publishProgress()
                            return
                        }
                        return@synchronized
                    }
                }
                loaded()[key(userId, gno)] = entry
                save()
                if (userId == user) {
                    roundDone++
                    publish()
                    publishProgress()
                }
            }
        }
    }

    /**
     * 삭제·방명록·리캡이 도는 동안은 "이어서 확인" 상태로 보여 주며 기다린다(미뤄도 되는 일이라 그쪽 요청 사이에 끼지 않는다).
     * 갤로그가 막혔으면 풀릴 때까지 쉰다(막힌 동안 요청 0).
     */
    private suspend fun waitIdle() {
        if (!GallogWork.isBusy && !GallogWork.isReading && !GallogWork.isBlocked) return
        synchronized(this) { paused = true; publishProgress() }
        try {
            GallogWork.awaitOpen()
            GallogWork.awaitQuiet()
        } finally {
            synchronized(this) { paused = false; publishProgress() }
        }
    }

    private fun publishProgress() {
        val left = queue.size + if (asking != null) 1 else 0
        GalleryBadges.progress.value = when {
            stoppedEarly -> GalleryKindProgress(roundDone, roundDone + stoppedLeft, stopped = true)
            left == 0 -> null
            else -> GalleryKindProgress(roundDone, roundDone + left, paused = paused)
        }
    }

    private fun publish() {
        val prefix = "$user\t"
        GalleryBadges.labels.value = loaded().mapNotNull { (key, entry) ->
            if (!key.startsWith(prefix)) return@mapNotNull null
            val label = when (entry.kind) {
                GalleryKind.MINOR -> "마이너"
                GalleryKind.MINI -> "미니"
                else -> return@mapNotNull null
            }
            key.removePrefix(prefix) to label
        }.toMap()
    }

    /** 줄마다 `계정 \t 번호 \t 종류(모르면 빈칸) \t 갤러리 ID \t 확인 시각`. 깨진 줄은 버린다. */
    private fun loaded(): MutableMap<String, Entry> = entries ?: HashMap<String, Entry>().also { map ->
        runCatching { storeFile?.takeIf(File::isFile)?.readLines() }.getOrNull()?.forEach { line ->
            val parts = line.split('\t')
            if (parts.size != 5) return@forEach
            val kind = parts[2].takeIf(String::isNotEmpty)?.let { name -> GalleryKind.entries.firstOrNull { it.name == name } ?: return@forEach }
            map[key(parts[0], parts[1])] = Entry(kind, parts[3], parts[4].toLongOrNull() ?: return@forEach)
        }
        entries = map
    }

    private fun save() {
        val file = storeFile ?: return
        // 저장이 실패해도 표시는 계속한다. 다음 실행에서 다시 알아내면 된다.
        runCatching {
            file.parentFile?.mkdirs()
            val part = File(file.parentFile, "${file.name}.part")
            part.writeText(loaded().entries.joinToString("") { (key, e) -> "$key\t${e.kind?.name.orEmpty()}\t${e.galleryId}\t${e.checkedAt}\n" })
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private class Next(val lookup: suspend (String, String, String) -> GalleryKindLookup, val userId: String, val gno: String, val postType: String)

    /** 로그아웃: 채우던 것을 멈추고 표시를 지운다. 알아낸 종류는 기기에 남긴다. */
    @Synchronized
    fun stop() {
        worker?.cancel()
        worker = null
        asking = null
        queue.clear()
        user = ""
        roundDone = 0
        paused = false
        stoppedEarly = false
        GalleryBadges.labels.value = emptyMap()
        GalleryBadges.progress.value = null
    }

    /** 테스트용: 기억을 비운다. */
    @Synchronized
    internal fun resetForTest() {
        worker?.cancel()
        worker = null
        entries = null
        asking = null
        user = ""
        lookup = null
        queue.clear()
        roundDone = 0
        paused = false
        stoppedEarly = false
        GalleryBadges.labels.value = emptyMap()
        GalleryBadges.progress.value = null
    }
}

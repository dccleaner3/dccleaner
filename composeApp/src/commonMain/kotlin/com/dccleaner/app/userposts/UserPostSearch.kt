package com.dccleaner.app.userposts

import com.dccleaner.app.ranking.GalleryKind
import com.dccleaner.app.ranking.RankingGallery
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.datetime.LocalDateTime

/*
 * 반고닉 글 찾기: 디시 글쓴이 검색(공개 검색 결과)으로 닉네임이 같은 글을 받고, 그중 식별코드(또는 유동 IP)가 같은 글만 남긴다.
 * 2026-10 실제 페이지로 확인한 구조:
 * - PC 검색 결과 한 페이지는 20개, 글마다 data-uid·data-ip·data-nick과 작성 시각(title)이 있다. list_num은 무시된다.
 * - 닉네임은 부분 일치로 찾아진다("ㅇㅇ" → "ㅇㅇㅇ"). 그래서 식별코드·IP로 다시 거른다.
 * - 한 번에 글 약 1만 개 범위만 찾는다. 범위 안은 page로, 다음 범위는 "다음 검색" 링크의 search_pos로 간다(계산하지 않는다).
 *   결과가 0개인 범위에도 다음 검색 링크가 있고, 링크가 없으면 처음 글까지 다 본 것이다.
 * - 마지막 페이지 너머를 달라면 마지막 페이지로 돌려보낸다(같은 글이 다시 온다).
 * - 닉네임은 글마다 쓸 때 값으로 남아, 닉네임을 바꾸기 전에 쓴 글은 지금 닉네임으로 찾지 못한다.
 */

/** 찾을 사람: 고닉·반고닉 식별코드, 또는 유동 IP 앞 두 자리. */
enum class UserPostTargetKind { UID, IP }

/** [value]는 식별코드나 IP. IP로 찾을 때는 디시 검색이 닉네임으로만 되므로 [nickname]이 필요하다(유동 기본은 ㅇㅇ). */
data class UserPostSearchRequest(
    val galleryInput: String,
    val kind: UserPostTargetKind,
    val value: String,
    val nickname: String = ""
)

data class UserPostTarget(
    val gallery: RankingGallery,
    val kind: UserPostTargetKind,
    val value: String,
    /** 검색에 쓴 닉네임. 식별코드면 갤로그에서 가져온 지금 닉네임이다. */
    val nickname: String
) {
    fun matches(post: FoundPost) = when (kind) {
        UserPostTargetKind.UID -> post.uid == value
        UserPostTargetKind.IP -> post.uid.isEmpty() && post.ip == value
    }
}

enum class PostKind { TEXT, IMAGE, MOVIE }

/** 검색 결과에서 찾은 글 하나. 목록에 보이는 정보만 담는다(본문은 받지 않는다). */
data class FoundPost(
    val no: Long,
    val title: String,
    /** 말머리. 말머리를 쓰지 않는 갤러리는 빈칸. */
    val subject: String,
    val kind: PostKind,
    /** 개념글(추천 글) 표시. */
    val recommended: Boolean,
    val commentCount: Int,
    val nick: String,
    val uid: String,
    val ip: String,
    /** 목록 시각. 모르는 모양이면(아이폰판 모바일 목록) null이고 화면에 날짜를 비운다. */
    val time: LocalDateTime?,
    val views: Int,
    val recommends: Int
)

/** [blocked]: 디시가 막아 기다리다 포기했다('없는 갤러리'가 아니다). */
class UserPostSearchException(message: String, val blocked: Boolean = false) : Exception(message)

/** PC 글 주소. 브라우저로 열 때 쓴다. */
fun RankingGallery.pcPostUrl(no: Long) = "https://gall.dcinside.com/${kind.listPath}/view/?id=$id&no=$no"

/** 모바일 글 주소. */
fun RankingGallery.mobilePostUrl(no: Long) =
    if (kind == GalleryKind.MINI) "https://m.dcinside.com/mini/$id/$no" else "https://m.dcinside.com/board/$id/$no"

/**
 * 디시 앱으로 여는 주소. 디시 모바일 웹이 앱으로 보낼 때 쓰는 형식(dcapp://m.dcinside.com/view.php?id=&no=)이다.
 * 미니 갤러리는 view.php 대신 m.dcinside.com/mini/{id}/{no}로 열린다(2026-11-22 에뮬레이터·디시 앱 5.3.25 확인,
 * gall.dcinside.com/mini/board/view 형식은 로딩만 돈다).
 */
fun RankingGallery.dcAppUri(no: Long): String =
    if (kind == GalleryKind.MINI) "dcapp://m.dcinside.com/mini/$id/$no" else "dcapp://m.dcinside.com/view.php?id=$id&no=$no"

/** PC 글쓰기 주소. 갤창랭킹 "갤에 올리기"를 브라우저로 열 때 쓴다. */
fun RankingGallery.pcWriteUrl() = "https://gall.dcinside.com/${kind.listPath}/write/?id=$id"

/** 모바일 글쓰기 주소. 미니 갤러리는 글쓰기 주소를 확인하지 못해 갤 첫 화면을 연다. */
fun RankingGallery.mobileWriteUrl() =
    if (kind == GalleryKind.MINI) "https://m.dcinside.com/mini/$id" else "https://m.dcinside.com/write/$id"

/**
 * 디시 앱으로 갤러리를 여는 주소. 글 주소([dcAppUri])와 같은 옛 모바일 형식(list.php?id=)이다.
 * 2026-11-22 에뮬레이터·디시 앱 5.3.25에서 정식·마이너 갤 모두 열리는 것을 확인. 글쓰기로 바로 가는 앱 주소는
 * 없다(write.php·write/·board/{id}/write 모두 앱 첫 화면이나 갤 목록) — 갤을 열고 사용자가 글쓰기를 누른다.
 * 미니 갤러리는 list.php로 안 열려 PC 목록 형식(gall.dcinside.com/mini/board/lists/?id=)을 쓴다(같은 날 확인,
 * m.dcinside.com/mini/{id}는 로딩만 돈다).
 */
fun RankingGallery.dcAppGalleryUri(): String =
    if (kind == GalleryKind.MINI) "dcapp://gall.dcinside.com/mini/board/lists/?id=$id" else "dcapp://m.dcinside.com/list.php?id=$id"

/** 검색 결과 한 페이지. */
internal data class SearchPage(
    val posts: List<FoundPost>,
    /** 이 범위 안에 다음 페이지가 있는지. */
    val hasNextPage: Boolean,
    /** 페이지 칸에 보이는 이 범위의 가장 뒤 페이지 번호('끝' 포함). 모르면 지금 페이지. */
    val lastPage: Int,
    /** 다음 범위의 search_pos. 없으면 처음 글까지 다 봤다. */
    val nextWindow: String?
)

/**
 * 반고닉 글 찾기가 디시에서 읽는 것. 앱(JVM)은 PC 페이지([UserPostSearchCrawler]), 아이폰 사파리는 모바일 페이지로 읽는다.
 * 실패는 [UserPostSearchException](사람에게 보일 말)으로 던진다.
 */
internal interface UserPostSearchSource {
    suspend fun resolveGallery(input: String): RankingGallery
    /** 갤로그의 지금 닉네임. */
    suspend fun gallogNickname(uid: String): String
    /** [window]가 빈칸이면 가장 최근 범위. */
    suspend fun searchPage(gallery: RankingGallery, nickname: String, window: String, page: Int): SearchPage
    /** 일반 목록 첫 페이지의 글이 모두 식별코드·IP 없이 오면 작성자를 숨긴 갤러리다. */
    suspend fun hidesWriters(gallery: RankingGallery): Boolean
}

/** 이 플랫폼에서 디시를 읽는 것(앱 PC 페이지, 사파리 모바일 페이지). */
internal expect fun userPostSearchSource(): UserPostSearchSource

/** 찾는 동안 잠들지 않게 붙잡는다(닫으면 놓는다). */
internal expect fun holdAwakeWhileSearching(): AutoCloseable

/** 결과를 둘 곳이 정해졌는지(앱은 켤 때 폴더를 정한다). */
internal expect fun resultFilesReady(): Boolean

/** 인물 갤러리 주소인지. 랭킹·글 찾기가 아직 못 읽는다. */
internal fun isPersonGalleryAddress(input: String): Boolean = "gall.dcinside.com/person/" in input.lowercase()
internal const val PERSON_GALLERY_MESSAGE = "인물 갤러리는 아직 지원하지 않아요"

/** 갤러리 주소·ID로 읽을 수 있는 글자인지(앱 GalleryRankingCrawler.parseGalleryInput과 같은 판정). */
internal expect fun isGalleryInput(input: String): Boolean

/** 한국 시간 오늘(찾은 글 날짜 표시). */
internal expect fun todayInKorea(): kotlinx.datetime.LocalDate

/** 찾을 사람 입력 다듬기(앱·사파리 같이). */
internal object UserPostInput {
    /** 식별코드(영문·숫자·밑줄). */
    // 디시 식별코드는 소문자다(대문자로 넣으면 갤로그가 소문자 주소로 보내고 data-uid도 소문자). 휴대폰 키보드의 첫 글자 대문자를 맞춘다.
    // PC(gallog.dcinside.com/식별코드)·모바일(m.dcinside.com/gallog/식별코드) 갤로그 주소를 붙여 넣어도 식별코드만 꺼낸다.
    fun normalizeUid(input: String): String? = com.dccleaner.app.network.normalizeGallogUid(input)

    /** 디시가 보여 주는 유동 IP는 앞 두 자리다. "(118.235)"나 전체 IP를 넣어도 앞 두 자리로 맞춘다. */
    fun normalizeIp(input: String): String? {
        val parts = input.trim().trim('(', ')').split('.')
        if (parts.size != 2 && parts.size != 4) return null
        if (parts.any { p -> p.isEmpty() || p.length > 3 || !p.all(Char::isDigit) || p.toInt() > 255 }) return null
        return "${parts[0].toInt()}.${parts[1].toInt()}"
    }
}

/** [UserPostSearchSession]이 다음에 받을 자리. */
internal data class SearchCursor(
    val window: String,
    val page: Int,
    val windowLastPage: Int,
    val totalPositions: Long?,
    val rowsSeen: Int,
    val rowsWithWriter: Int,
    val exhausted: Boolean
)

/**
 * 한 사람의 글을 범위·페이지 순서로 이어서 찾는다. 성공한 페이지만큼만 앞으로 가서, 실패하면 같은 자리부터 다시 할 수 있다.
 * 빠르게 찾으려고 다음 자리 몇 개를 미리 정해 [CONCURRENCY]개씩 동시에 받는다. 결과는 늘 순서대로 붙이고,
 * 실제 다음 자리가 미리 정한 것과 다르면(여러 페이지짜리 범위였거나 범위 간격이 달랐으면) 그 뒤는 버리고 실제 자리를 따른다.
 */
internal class UserPostSearchSession(private val crawler: UserPostSearchSource, val target: UserPostTarget) {
    private var window = ""
    private var page = 1
    /** 지금 범위에서 페이지 칸으로 알게 된 가장 뒤 페이지. 같은 범위의 다음 페이지들을 한꺼번에 받을 때 쓴다. */
    private var windowLastPage = 1
    private var requested = false
    private val seen = HashSet<Long>()
    /** 첫 범위의 다음 검색 위치 + 한 범위. 남은 범위로 대략의 진행률을 낸다. */
    private var totalPositions: Long? = null
    private var rowsSeen = 0
    private var rowsWithWriter = 0

    var exhausted = false
        private set

    /** 다음에 받을 자리. 결과 파일에 같이 두어, 앱을 다시 켠 뒤에도 같은 자리부터 이어서 찾는다. */
    fun cursor() = SearchCursor(window, page, windowLastPage, totalPositions, rowsSeen, rowsWithWriter, exhausted)

    /** 저장해 둔 [cursor]와 이미 찾은 글 번호로 이어서 찾을 준비를 한다. */
    fun resume(cursor: SearchCursor, foundNos: Collection<Long>) {
        window = cursor.window
        page = cursor.page
        windowLastPage = cursor.windowLastPage
        totalPositions = cursor.totalPositions
        rowsSeen = cursor.rowsSeen
        rowsWithWriter = cursor.rowsWithWriter
        exhausted = cursor.exhausted
        requested = true
        seen.addAll(foundNos)
    }

    /** 최근 글부터 확인한 범위(대략의 글 수). 범위 하나는 글 약 1만 개다. 첫 범위를 다 보기 전에는 0. */
    val checkedPosts: Long
        get() = totalPositions?.let { total ->
            if (exhausted) total else total - (window.toLongOrNull()?.let { -it } ?: total)
        }?.coerceAtLeast(0) ?: 0L

    /** 처음 글까지 확인한 비율(대략). 갤러리가 작아 범위가 하나뿐이면 끝날 때 1. */
    val progress: Float
        get() = when {
            exhausted -> 1f
            else -> totalPositions?.let { total ->
                val remaining = window.toLongOrNull()?.let { -it } ?: total
                (1f - remaining.toFloat() / total).coerceIn(0f, 1f)
            } ?: 0f
        }

    /**
     * 새 글을 하나라도 찾을 때까지(받은 묶음은 끝까지 읽는다), 또는 [maxRequests]번 요청할 때까지, 또는 끝까지 찾는다.
     * 순서대로 붙인 페이지마다 [onPage]로 찾은 글을 알린다. 보낸 요청 수를 돌려준다.
     */
    suspend fun loadMore(maxRequests: Int, concurrency: Int = CONCURRENCY, onPage: (found: List<FoundPost>) -> Unit): Int {
        var requests = 0
        var foundThisRound = 0
        while (!exhausted && requests < maxRequests && foundThisRound == 0) {
            currentCoroutineContext().ensureActive()
            if (requested) delay(REQUEST_GAP_MILLIS)
            requested = true
            val batch = plan(minOf(concurrency, maxRequests - requests))
            val results = coroutineScope {
                batch.map { (w, p) -> async { crawler.searchPage(target.gallery, target.nickname, w, p) } }.awaitAll()
            }
            currentCoroutineContext().ensureActive()
            requests += batch.size
            for ((spot, result) in batch.zip(results)) {
                // 앞 결과로 자리가 예상과 달라졌다면 이 결과는 쓰지 않는다(다음 묶음에서 실제 자리부터 받는다).
                if (spot.first != window || spot.second != page) break
                foundThisRound += accept(result, onPage)
                if (exhausted) break
            }
        }
        return requests
    }

    /** 다음에 받을 자리들. 같은 범위의 뒤 페이지가 남았으면 그 페이지들을, 아니면 다음 범위들의 첫 페이지를. */
    private fun plan(count: Int): List<Pair<String, Int>> {
        val position = window.toLongOrNull()
        return when {
            page > 1 -> (page..minOf(windowLastPage, page + count - 1)).map { window to it }
            // 첫 범위는 위치를 모른다. 첫 페이지의 다음 검색 링크로 알게 된 뒤부터 미리 정한다.
            position == null -> listOf(window to page)
            else -> (0 until count).map { position + it * WINDOW_POSITIONS }.takeWhile { it < 0 }.map { it.toString() to 1 }
        }.ifEmpty { listOf(window to page) }
    }

    /** 받은 페이지 하나를 순서대로 붙이고 다음 자리로 옮긴다. 찾은 새 글 수를 돌려준다. */
    private fun accept(result: SearchPage, onPage: (List<FoundPost>) -> Unit): Int {
        rowsSeen += result.posts.size
        rowsWithWriter += result.posts.count { it.uid.isNotEmpty() || it.ip.isNotEmpty() }
        // 글은 있는데 아무도 식별코드·IP가 없으면 작성자 정보를 숨긴 갤러리다(예: 일부 미니 갤러리).
        if (rowsSeen >= HIDDEN_CHECK_ROWS && rowsWithWriter == 0) {
            exhausted = true
            throw UserPostSearchException(HIDDEN_WRITERS_MESSAGE)
        }
        val found = result.posts.filter { target.matches(it) && seen.add(it.no) }
        // 행 수가 아니라 다음 페이지 링크로 판단한다(행을 하나 못 읽어도 그 범위의 나머지를 건너뛰지 않게).
        if (result.hasNextPage) {
            page++
            windowLastPage = maxOf(result.lastPage, page)
        } else {
            val next = result.nextWindow
            if (next == null) {
                exhausted = true
            } else if (next == window) {
                // 다음 범위가 제자리면 끝없이 같은 범위를 받게 된다('처음 글까지' 모드). 멈추고 알린다.
                throw UserPostSearchException("디시 검색이 다음 범위로 넘어가지 않아요. 잠시 후 다시 시도해 주세요")
            } else {
                if (totalPositions == null && window.isEmpty()) totalPositions = (next.toLongOrNull()?.let { -it } ?: 0L) + WINDOW_POSITIONS
                window = next
                page = 1
                windowLastPage = 1
            }
        }
        onPage(found)
        return found.size
    }

    companion object {
        /** 다음 검색 위치는 매번 1만씩 줄었다(프로그래밍·stockus에서 확인). 다르면 실제 링크를 따른다. */
        private const val WINDOW_POSITIONS = 10_000L
        internal const val CONCURRENCY = 5
        private const val REQUEST_GAP_MILLIS = 300L
        private const val HIDDEN_CHECK_ROWS = 20
    }
}

/** 작성자 정보를 숨긴 갤러리. 다시 해도 같아서 "다시 시도"를 두지 않는다. */
const val HIDDEN_WRITERS_MESSAGE = "이 갤러리는 글쓴이의 식별코드·IP를 숨겨서 찾을 수 없어요"

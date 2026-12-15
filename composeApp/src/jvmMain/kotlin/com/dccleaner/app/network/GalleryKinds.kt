package com.dccleaner.app.network

import com.dccleaner.app.runtime.GallogWork
import kotlinx.coroutines.Dispatchers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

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
    return GalleryKindLookup.Found(galleryKindOfPath(url.pathSegments.firstOrNull()), id)
}

/** 앱의 [GalleryKindFiller]: 갤로그 문([GallogWork])이 쉴 때만 묻고 파일에 둔다. */
object GalleryKinds {
    /** 플랫폼이 시작할 때 정한다. 없으면 기억만 하고 파일로 남기지 않는다. */
    @Volatile var storeFile: File? = null

    private val filler = GalleryKindFiller(object : GalleryKindHost {
        override val mustWait get() = GallogWork.isBusy || GallogWork.isReading || GallogWork.isBlocked
        override val isBlocked get() = GallogWork.isBlocked
        override suspend fun awaitIdle() {
            GallogWork.awaitOpen()
            GallogWork.awaitQuiet()
        }
        override fun now() = System.currentTimeMillis()
        override fun readStore(): String? = storeFile?.takeIf(File::isFile)?.readText()
        override fun writeStore(text: String) {
            val file = storeFile ?: return
            file.parentFile?.mkdirs()
            val part = File(file.parentFile, "${file.name}.part")
            part.writeText(text)
            Files.move(part.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }, Dispatchers.IO)

    /** 갤로그 페이지 요청 간격([Cleaner.PAGE_REQUEST_DELAY])보다 조금 길게. 테스트만 바꾼다. */
    internal var intervalMillis by filler::intervalMillis
    internal const val RETRY_UNKNOWN_MILLIS = GalleryKindFiller.RETRY_UNKNOWN_MILLIS

    /** 계정 [userId]의 갤로그 [postType] 목록을 불러왔다. 아는 종류는 바로 보여 주고 모르는 것만 [lookup]으로 채운다. */
    fun onGalleryList(
        userId: String,
        postType: String,
        gnos: Collection<String>,
        now: Long = System.currentTimeMillis(),
        lookup: suspend (userId: String, postType: String, gno: String) -> GalleryKindLookup
    ) = filler.onGalleryList(userId, postType, gnos, now, lookup)

    /** 로그아웃: 채우던 것을 멈추고 표시를 지운다. 알아낸 종류는 기기에 남긴다. */
    fun stop() = filler.stop()

    /** 테스트용: 기억을 비운다. */
    internal fun resetForTest() = filler.reset()
}

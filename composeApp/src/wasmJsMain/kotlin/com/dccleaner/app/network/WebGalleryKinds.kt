package com.dccleaner.app.network

import com.dccleaner.app.proxy.GmSecureStore
import com.dccleaner.app.proxy.WebSecureStore
import com.dccleaner.app.recap.WebGallogGate
import com.dccleaner.app.runtime.webDeleteRunning
import com.dccleaner.app.runtime.webRecapReading
import com.dccleaner.app.web.webNow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 아이폰 사파리판 갤러리 종류 채우기(앱 GalleryKinds와 같은 [GalleryKindFiller]). 묻는 요청은 갤로그 문([WebGallogGate])을 지나고,
 * 삭제·방명록([webDeleteRunning])·리캡([webRecapReading])이 돌거나 갤로그가 막힌 동안은 쉰다.
 * 알아낸 종류는 Userscripts 저장소(디시 페이지가 못 읽음)에 앱 파일과 같은 줄 형식으로 둔다. 저장소가 없으면 이번 실행만 기억한다.
 */
internal class WebGalleryKinds(
    private val store: WebSecureStore = GmSecureStore,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = { webNow().toLong() },
    private val deleting: MutableStateFlow<Int> = webDeleteRunning,
    private val reading: MutableStateFlow<Int> = webRecapReading,
    private val blockedLeft: () -> Long? = WebGallogGate::blockedLeftMillis
) {
    private val writes = CoroutineScope(SupervisorJob() + dispatcher)
    private var text: String? = null
    private var storeRead = false

    val filler = GalleryKindFiller(object : GalleryKindHost {
        override val mustWait get() = deleting.value > 0 || reading.value > 0 || isBlocked
        override val isBlocked get() = blockedLeft() != null
        override suspend fun awaitIdle() {
            // 앱 GallogWork.awaitOpen·awaitQuiet와 같다: 막힘이 풀리고 삭제·방명록·리캡이 다 쉴 때까지.
            while (true) delay(minOf(blockedLeft() ?: break, 30_000L))
            combine(deleting, reading) { d, r -> d == 0 && r == 0 }.first { it }
        }
        override fun now() = clock()
        override fun readStore() = text
        override fun writeStore(text: String) {
            this@WebGalleryKinds.text = text
            writes.launch { runCatching { store.set(KEY, text) } }
        }
    }, dispatcher)

    /** 앱 Cleaner.getGallList 뒤 GalleryKinds.onGalleryList와 같다. 처음 한 번은 저장소를 읽고 시작한다. */
    suspend fun onGalleryList(userId: String, postType: String, gnos: Collection<String>, lookup: suspend (String, String, String) -> GalleryKindLookup) {
        if (!storeRead) {
            text = runCatching { store.get(KEY) }.getOrNull()
            storeRead = true
        }
        filler.onGalleryList(userId, postType, gnos, lookup = lookup)
    }

    companion object {
        const val KEY = "dcc-gallery-kinds"
        val shared by lazy { WebGalleryKinds() }
    }
}

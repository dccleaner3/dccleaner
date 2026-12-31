package com.dccleaner.app.dm

import com.dccleaner.app.model.ProxyCleanerException
import com.dccleaner.app.network.WebCleaner
import com.dccleaner.app.network.WebGallogGate
import com.dccleaner.app.proxy.webProxyFetch
import com.dccleaner.app.remote.PROXY_PRICING_MAX_LENGTH
import com.dccleaner.app.remote.PROXY_PRICING_URL
import com.dccleaner.app.runtime.webDeleteRunning
import com.dccleaner.app.ui.dm.DmNav
import com.dccleaner.app.web.webAwaitHidden
import com.dccleaner.app.web.webAwaitVisibleAgain
import com.dccleaner.app.web.webCrossBytes
import com.dccleaner.app.web.webCrossRequest
import com.dccleaner.app.web.webCrossUpload
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

@JsFun("() => { const h = document.getElementById('dcc-app'); return document.visibilityState === 'visible' && (!h || h.style.display !== 'none') }")
private external fun jsAppShown(): Boolean

/** 아이폰의 디엠. 이 페이지를 열어 둔 동안만 확인한다. */
internal object WebDm {
    /** 이 탭이 방명록을 보내는 중인지. */
    var sending: () -> Boolean = { false }
    /** 다른 탭이 삭제하거나 방명록을 보내는 중인지. 화면이 가끔 본다. */
    var otherTabWork = false
    /** 사진은 이 탭을 닫을 때까지만 둔다. */
    internal val webPhotos: DmPhotoHost = object : DmPhotoHost {
        private val kept = HashMap<String, ByteArray>()
        override suspend fun settings() = try { webProxyFetch(PROXY_PRICING_URL, emptyMap(), null).takeIf { it.code in 200..299 && it.text.length <= PROXY_PRICING_MAX_LENGTH }?.text } catch (_: ProxyCleanerException) { null }
        // 아이폰 이름으로 물으면 모바일 갤러리로 보내 버려 PC 이름으로 묻는다. Userscripts 요청에는 사파리의 디시 로그인이 늘 붙는다(사용자가 괜찮다고 함, 2026-12-27).
        override suspend fun upload(gallery: String, png: ByteArray): String? {
            val agent = mapOf("User-Agent" to PHOTO_AGENT)
            val page = webCrossRequest("GET", photoWritePage(gallery), agent).takeIf { it.status in 200..299 } ?: return null
            val form = photoForm(page.text, gallery) ?: return null
            return webCrossUpload("https://upimg.dcinside.com/upimg_file.php?id=$gallery&r_key=${form["r_key"]}", agent, form, "files[]", png).takeIf { it.status in 200..299 }?.text
        }
        override suspend fun download(url: String) = webCrossBytes(url, maxBytes = MAX_PHOTO_FILE)
        override fun load(account: String, file: String) = kept[file]
        override fun save(account: String, file: String, sealed: ByteArray) { kept[file] = sealed }
        override fun keep(account: String, files: Set<String>) { kept.keys.retainAll(files) }
    }
    private val host = object : DmHost {
        override val photos get() = webPhotos
        override val deleting get() = webDeleteRunning.value > 0 || sending() || otherTabWork
        override val gallogSlowed get() = WebGallogGate.slowed
        // 덮개를 X로 닫으면 앱이 뒤로 간 것과 같다.
        override val foreground get() = jsAppShown()
        override fun reloaded(before: DmState, after: DmState) = DmNav.followDrafts(before, after) { peer, text -> DmCenter.saveDraft(peer, text, DmNav.replies[peer]) }
    }
    private var started = false

    fun attach(cleaner: WebCleaner) {
        if (!started) {
            started = true
            val store = WebDmStore()
            // 그림은 페이지가 직접 띄운다(ScreenFeatures.pageDcconImage).
            DmCenter.configure(store, WebDmCurve, host, idleMillis = 60_000L) { null }
            MainScope().launch { while (true) { webAwaitHidden(); DmCenter.whenQuiet { store.rest() }; webAwaitVisibleAgain() } }
        }
        DmCenter.attach(cleaner)
    }
}

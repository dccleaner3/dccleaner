package com.dccleaner.app.dm

import androidx.compose.ui.graphics.ImageBitmap
import com.dccleaner.app.network.Cleaner
import com.dccleaner.app.runtime.GallogWork
import com.dccleaner.app.runtime.ScreenInView
import com.dccleaner.app.ui.screen.DcconSource

private class AppHost(override val photos: DmPhotoHost, decode: (ByteArray) -> ImageBitmap?) : DmHost {
    private val links by lazy { LinkReader() }
    private val thumbnails = DcconSource(decode) { links.youtubeImage(it) }
    override val deleting get() = GallogWork.isBusy
    override val gallogSlowed get() = GallogWork.slowed
    override val foreground get() = ScreenInView.foreground
    override val showsYoutube get() = true
    override suspend fun linkTitle(url: String) = links.title(url)
    override suspend fun youtubeImage(id: String) = thumbnails.image(id)
}

/** 앱(안드로이드·PC)의 디엠을 시작한다. [idleMillis]는 앱이 뒤에 있을 때 확인하는 간격. */
fun DmCenter.configure(store: DmStore, curve: DmCurve, idleMillis: Long?, decode: (ByteArray) -> ImageBitmap?) {
    val pictures = DcconSource(decode) { (cleaner as? Cleaner)?.dcconImage(it) }
    configure(store, curve, AppHost(PhotoHost(store.dir), decode), idleMillis, pictures::image)
}

fun backgroundGap(millis: Long, slowedMillis: Long): Long = backgroundGap(millis, slowedMillis, GallogWork.slowed)

package com.dccleaner.app.ui.userposts

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import com.dccleaner.app.ranking.RankingGallery
import com.dccleaner.app.userposts.dcAppGalleryUri
import com.dccleaner.app.userposts.dcAppUri
import com.dccleaner.app.userposts.mobileWriteUrl
import com.dccleaner.app.userposts.mobilePostUrl

private const val DC_APP_PACKAGE = "com.dcinside.app.android"

/** 디시 앱이 있으면 앱으로 열고, 없으면 모바일 글 주소를 연다(앱의 링크 처리기가 인앱 브라우저로 띄운다). */
@Composable
internal actual fun rememberPostOpener(): (RankingGallery, Long) -> Unit {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    return remember(context, uriHandler) {
        { gallery, no ->
            // 디시클리너 위에 겹쳐 띄우지 않고 디시 앱 자체 작업에서 연다(뒤로 가기·최근 앱도 디시 앱으로 따로 잡힌다).
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(gallery.dcAppUri(no))).setPackage(DC_APP_PACKAGE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            // 앱이 없으면 ActivityNotFoundException, 디시 앱이 이 화면을 열어 주지 않으면 SecurityException. 어느 쪽이든 웹으로 연다.
            val opened = runCatching { context.startActivity(intent) }.isSuccess
            if (!opened) runCatching { uriHandler.openUri(gallery.mobilePostUrl(no)) }
        }
    }
}

/** 디시 앱이 있으면 앱에서 그 갤을 열고(글쓰기는 앱이 바깥에서 못 열게 막아 둠), 없으면 모바일 글쓰기를 연다. */
@Composable
internal actual fun rememberGalleryWriteOpener(): (RankingGallery) -> Unit {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    return remember(context, uriHandler) {
        { gallery ->
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(gallery.dcAppGalleryUri())).setPackage(DC_APP_PACKAGE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val opened = runCatching { context.startActivity(intent) }.isSuccess
            if (!opened) runCatching { uriHandler.openUri(gallery.mobileWriteUrl()) }
        }
    }
}

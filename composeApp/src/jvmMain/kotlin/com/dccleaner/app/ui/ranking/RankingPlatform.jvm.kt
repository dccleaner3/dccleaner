package com.dccleaner.app.ui.ranking

import androidx.compose.runtime.Composable
import com.dccleaner.app.ranking.RankingGallery
import com.dccleaner.app.ranking.RankingImage
import com.dccleaner.app.ranking.writePng
import com.dccleaner.app.ui.userposts.rememberGalleryWriteOpener
import java.io.OutputStream

/** 앱(안드로이드·PC)의 플랫폼 기능. 갤창랭킹·반고닉 글 찾기가 같이 쓴다. */
internal interface JvmRankingPlatform : RankingPlatform {
    /** 반고닉 글 찾기가 돌기 시작할 때(안드로이드는 앱을 붙잡는 서비스를 띄운다). */
    fun onUserPostsStarted() {}
    /** 반고닉 글 찾기 화면을 열 때(안드로이드는 와 있던 결과 알림을 지운다). */
    fun onUserPostsShown() {}
    /** [write]가 쓰는 대로 [name] 파일에 저장하고, 어디에 저장했는지 사용자에게 보여 줄 문구를 돌려준다. 실패하면 반쯤 쓴 파일을 남기지 않는다. */
    suspend fun saveImage(name: String, write: (OutputStream) -> Unit): String

    // 긴 이미지는 띠로 나눠 PNG로 바로 쓴다(한 장으로 그리면 메모리가 모자란다).
    override suspend fun saveRankingImage(name: String, image: RankingImage, page: Int, onProgress: (Int) -> Unit): String =
        saveImage(name) { out -> image.writePng(out, page, onProgress = onProgress) }
}

@Composable
internal expect fun rememberRankingPlatform(): JvmRankingPlatform

@Composable
internal actual fun rememberRankingScreenPlatform(): RankingPlatform = rememberRankingPlatform()

@Composable
internal actual fun rememberRankingWriteOpener(): (RankingGallery) -> Unit = rememberGalleryWriteOpener()

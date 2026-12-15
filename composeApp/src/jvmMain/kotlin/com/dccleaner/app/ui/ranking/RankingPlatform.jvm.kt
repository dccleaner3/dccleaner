package com.dccleaner.app.ui.ranking

import androidx.compose.runtime.Composable
import com.dccleaner.app.ranking.RankingGallery
import com.dccleaner.app.ranking.RankingImage
import com.dccleaner.app.ranking.writePng
import com.dccleaner.app.ui.userposts.rememberGalleryWriteOpener
import java.io.OutputStream

/** 앱(안드로이드·PC)의 플랫폼 기능. 갤창랭킹·리캡·반고닉 글 찾기가 같이 쓴다. */
internal interface JvmRankingPlatform : RankingPlatform {
    /** 내 디시 리캡을 읽기 시작한 직후. 안드로이드는 앱을 내려도 끝까지 읽도록 포그라운드 서비스를 띄운다. */
    fun onRecapStarted() {}
    /** 반고닉 글 찾기가 돌기 시작할 때(안드로이드는 앱을 붙잡는 서비스를 띄운다). */
    fun onUserPostsStarted() {}
    /** 반고닉 글 찾기 화면을 열 때(안드로이드는 와 있던 결과 알림을 지운다). */
    fun onUserPostsShown() {}
    /** 리캡 채우기 진행 줄 끝에 붙는 짧은 말(PC는 창을 닫으면 멈춘다). */
    val recapKeepsRunning: String get() = "앱을 닫으면 멈춰요"
    /** [write]가 쓰는 대로 [name] 파일에 저장하고, 어디에 저장했는지 사용자에게 보여 줄 문구를 돌려준다. 실패하면 반쯤 쓴 파일을 남기지 않는다. */
    /** [folder]는 PC에서 내려받기 폴더 안의 저장 폴더 이름(안드로이드는 늘 사진 앱의 '디시클리너' 앨범). */
    suspend fun saveImage(name: String, folder: String = RANKING_SAVE_FOLDER, write: (OutputStream) -> Unit): String
    /** 사진 앱에 저장한 뒤 다른 앱으로 보내는 공유 창을 연다(안드로이드). 공유 창이 없는 플랫폼(PC)은 null. */
    suspend fun shareImage(name: String, write: (OutputStream) -> Unit): String? = null
    /** [shareImage]로 공유 창을 열 수 있는지. */
    val canShare: Boolean get() = false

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

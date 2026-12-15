package com.dccleaner.app.ui.recap

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily

/** 리캡 화면에서 플랫폼마다 다른 부분: 백그라운드 유지, 이미지 저장·공유, 글꼴, 그림 풀기. */
internal interface RecapScreenPlatform {
    /** 리캡 읽기를 시작한 직후(안드로이드는 앱을 내려도 끝까지 읽도록 서비스를 띄운다). */
    fun onRecapStarted()
    val keepsRunningInBackground: String
    /** 채우기 진행 줄 끝에 붙는 짧은 말. */
    val recapKeepsRunning: String
    /** [png]를 [name]으로 저장하고, 어디에 저장했는지 보여 줄 문구를 돌려준다. */
    suspend fun saveImage(name: String, folder: String, png: ByteArray): String
    /** 공유 창으로 보낸다. 공유 창이 없는 플랫폼은 null. */
    suspend fun shareImage(name: String, png: ByteArray): String?
    val canShare: Boolean
    /** 저장한 이미지가 있는 곳을 보여 준다. */
    fun showSavedImages(folder: String)
    /** 이미지에 쓰는 글꼴. */
    val rankingFont: FontFamily
    fun decodeImage(bytes: ByteArray): ImageBitmap?
}

@Composable
internal expect fun rememberRecapScreenPlatform(): RecapScreenPlatform

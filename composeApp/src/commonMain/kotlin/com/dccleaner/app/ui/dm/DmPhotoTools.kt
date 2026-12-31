package com.dccleaner.app.ui.dm

import androidx.compose.runtime.Composable

/** 사진을 고르고 저장하는 플랫폼 일. */
internal interface DmPhotoTools {
    /** 사진 고르는 창을 연다. */
    val pick: () -> Unit
    /** 저장하고, 어디에 두었는지 보일 말을 준다. */
    suspend fun save(name: String, jpeg: ByteArray): String
}

/** [onPicked]는 보내기 좋게 줄인 JPEG를 받는다. 열 수 없는 사진이면 null. 고르지 않고 닫으면 부르지 않는다. */
@Composable
internal expect fun rememberDmPhotoTools(onPicked: (ByteArray?) -> Unit): DmPhotoTools

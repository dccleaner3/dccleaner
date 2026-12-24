package com.dccleaner.app.ui.card

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.dccleaner.app.network.WebGallogGate
import kotlinx.coroutines.delay

/** 아이폰판 갤로그 문의 막힘 남은 분(앱 GallogWork와 같은 15초 갱신). 막힘은 다른 탭이 적었을 수도 있어 저장소를 다시 읽는다. */
@Composable
actual fun gallogBlockedMinutes(): Int? {
    var minutes by remember { mutableStateOf(webBlockedMinutes()) }
    LaunchedEffect(Unit) {
        while (true) {
            minutes = webBlockedMinutes()
            delay(15_000)
        }
    }
    return minutes
}

private fun webBlockedMinutes(): Int? = WebGallogGate.blockedLeftMillis()?.let { ((it + 59_999) / 60_000).toInt().coerceAtLeast(1) }

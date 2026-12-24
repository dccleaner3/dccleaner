package com.dccleaner.app.util

import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.text.AnnotatedString

/**
 * 클립보드에 글을 넣고 됐는지 돌려준다. 안드로이드는 복사한 글을 시스템에 넘길 때 약 1MB(한글·영문 약 50만 자)를 넘으면
 * 예외를 던져 앱이 꺼진다(수만 줄 명단·결과). 그럴 때 꺼지지 않고 false.
 */
fun ClipboardManager.trySetText(text: String): Boolean = runCatching { setText(AnnotatedString(text)) }.isSuccess

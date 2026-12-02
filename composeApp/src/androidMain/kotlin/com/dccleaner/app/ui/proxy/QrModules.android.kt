package com.dccleaner.app.ui.proxy

/** 휴대폰에서는 QR을 보여 주지 않는다(복사한 신청서를 바로 붙여넣는다). */
internal actual fun qrModules(text: String): List<BooleanArray>? = null

@androidx.compose.runtime.Composable
internal actual fun rememberSystemToast(): (String) -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    return androidx.compose.runtime.remember(context) {
        { message -> android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show() }
    }
}

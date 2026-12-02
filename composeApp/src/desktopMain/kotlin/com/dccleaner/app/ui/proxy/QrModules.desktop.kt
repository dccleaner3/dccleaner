package com.dccleaner.app.ui.proxy

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** 크기 0을 주면 한 칸이 1픽셀인 행렬이 나온다. 둘레 여백은 화면에서 따로 둔다. */
internal actual fun qrModules(text: String): List<BooleanArray>? = runCatching {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 0))
    List(matrix.height) { y -> BooleanArray(matrix.width) { x -> matrix[x, y] } }
}.getOrNull()

/** PC는 카카오톡을 저절로 열지 않아 알림도 없다. */
@androidx.compose.runtime.Composable
internal actual fun rememberSystemToast(): (String) -> Unit = {}

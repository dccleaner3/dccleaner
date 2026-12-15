package com.dccleaner.app.text

actual fun urlDecode(text: String): String {
    val bytes = ArrayList<Byte>(text.length)
    var i = 0
    while (i < text.length) {
        when (val c = text[i]) {
            '+' -> { bytes += ' '.code.toByte(); i++ }
            '%' -> {
                require(i + 2 <= text.lastIndex) { "틀린 주소 글자: $text" }
                bytes += text.substring(i + 1, i + 3).toInt(16).toByte()
                i += 3
            }
            else -> { bytes += c.toString().encodeToByteArray().toList(); i++ }
        }
    }
    return bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)
}

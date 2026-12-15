package com.dccleaner.app.text

import java.net.URLDecoder

actual fun urlDecode(text: String): String = URLDecoder.decode(text, Charsets.UTF_8.name())

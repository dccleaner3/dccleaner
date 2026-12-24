package com.dccleaner.app.ui.cleaner

import com.dccleaner.app.runtime.anchorsAtEnd

internal actual fun regexLooksAtEnd(regex: String): Boolean = anchorsAtEnd(regex)

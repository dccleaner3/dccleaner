package com.dccleaner.app.ui.cleaner

internal actual fun regexLooksAtEnd(regex: String): Boolean = com.dccleaner.re2kt.regexLooksAtEnd(regex)

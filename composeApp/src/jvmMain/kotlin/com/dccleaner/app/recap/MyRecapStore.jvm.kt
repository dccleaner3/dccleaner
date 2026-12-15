package com.dccleaner.app.recap

internal actual fun Throwable.isOutOfMemory(): Boolean = this is OutOfMemoryError

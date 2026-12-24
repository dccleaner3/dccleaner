package com.dccleaner.app.util

internal actual fun Throwable.isOutOfMemory(): Boolean = this is OutOfMemoryError

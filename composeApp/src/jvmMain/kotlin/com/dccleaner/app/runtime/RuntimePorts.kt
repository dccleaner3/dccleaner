package com.dccleaner.app.runtime

fun interface RuntimeLogSink {
    suspend fun addLog(tag: String, message: String)
}

object NoOpRuntimeLogSink : RuntimeLogSink {
    override suspend fun addLog(tag: String, message: String) = Unit
}

interface RuntimeNotifier {
    fun notify(title: String, message: String)
}

object NoOpRuntimeNotifier : RuntimeNotifier {
    override fun notify(title: String, message: String) = Unit
}

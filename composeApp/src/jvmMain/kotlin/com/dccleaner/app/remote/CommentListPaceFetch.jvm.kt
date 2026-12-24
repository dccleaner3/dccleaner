package com.dccleaner.app.remote

import com.dccleaner.app.proxy.SUPABASE_ANON_KEY
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI

internal actual suspend fun fetchCommentListPace(): Int? = withContext(Dispatchers.IO) {
    val connection = URI(COMMENT_LIST_PACE_URL).toURL().openConnection() as HttpURLConnection
    connection.connectTimeout = 5_000
    connection.readTimeout = 5_000
    connection.setRequestProperty("apikey", SUPABASE_ANON_KEY)
    try {
        if (connection.responseCode != 200) null
        else parseCommentListPace(connection.inputStream.bufferedReader().use { it.readText() })
    } catch (_: Exception) {
        null
    } finally {
        connection.disconnect()
    }
}

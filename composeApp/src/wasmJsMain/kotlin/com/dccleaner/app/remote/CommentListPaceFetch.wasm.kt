package com.dccleaner.app.remote

import com.dccleaner.app.model.ProxyCleanerException
import com.dccleaner.app.proxy.SUPABASE_ANON_KEY
import com.dccleaner.app.proxy.webProxyFetch
import kotlinx.coroutines.withTimeoutOrNull

internal actual suspend fun fetchCommentListPace(): Int? = try {
    withTimeoutOrNull(10_000) { webProxyFetch(COMMENT_LIST_PACE_URL, mapOf("apikey" to SUPABASE_ANON_KEY), null) }
        ?.takeIf { it.code == 200 }?.let { parseCommentListPace(it.text) }
} catch (_: ProxyCleanerException) {
    null
}

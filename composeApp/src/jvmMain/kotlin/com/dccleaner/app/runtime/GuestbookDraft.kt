package com.dccleaner.app.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 방명록 탭에 써 둔 받는 사람 명단과 메시지. 계정별로 [ResultFiles]에 두어 앱이 꺼졌다 켜져도 남는다(로그아웃하면 지운다). */
data class GuestbookDraft(val users: String = "", val message: String = "") {
    val isBlank get() = users.isBlank() && message.isBlank()
}

object GuestbookDrafts {
    private const val KIND = "guestbook"

    fun load(userId: String): GuestbookDraft? = ResultFiles.read(ResultFiles.forAccount(KIND, userId))?.let { text ->
        runCatching {
            val o = Json.parseToJsonElement(text).jsonObject
            GuestbookDraft(o["users"]?.jsonPrimitive?.content.orEmpty(), o["message"]?.jsonPrimitive?.content.orEmpty())
        }.getOrNull()
    }

    /** 둘 다 비면 파일을 지운다. */
    fun save(userId: String, draft: GuestbookDraft) {
        val name = ResultFiles.forAccount(KIND, userId)
        if (draft.isBlank) ResultFiles.delete(name)
        else ResultFiles.write(name, buildJsonObject {
            put("users", JsonPrimitive(draft.users))
            put("message", JsonPrimitive(draft.message))
        }.toString())
    }

    /** 끝까지 보냈으면 저장된 명단만 비운다([clearsUsersAfterSend]). 앱 화면이 없을 때(안드로이드 서비스만 살아 있을 때)도 맞게. */
    fun afterSend(userId: String, progress: GuestbookExecutionProgress) {
        if (userId.isBlank() || !clearsUsersAfterSend(progress)) return
        load(userId)?.let { save(userId, it.copy(users = "")) }
    }

    /** 로그아웃 때 모든 계정의 초안을 지운다. */
    fun clearAll() = ResultFiles.deleteAll(KIND + "_")
}

/**
 * 다 보낸 뒤 명단을 비울지. 끝까지 보냈을 때만(그만 보내기·연달아 실패로 멈췄으면 남겨 이어서 보내게).
 * 메시지는 남긴다: 다음에 다른 사람에게 같은 인사를 보내는 일이 많고, 명단은 보낸 기록이 이미 있어 다시 보내도 건너뛴다.
 */
fun clearsUsersAfterSend(progress: GuestbookExecutionProgress): Boolean =
    progress.total > 0 && progress.done >= progress.total && progress.autoStopReason == null

/**
 * 로그인했을 때 방명록 칸에 둘 것. 같은 계정으로 이미 불러왔거나 앱을 켠 뒤 처음인데 화면에 써 둔 게 있으면(화면만 다시 그려진 경우) 그대로,
 * 그 밖(앱을 새로 켰거나 다른 계정으로 바뀜)에는 그 계정에 저장된 것(없으면 빈 칸).
 */
fun guestbookDraftOnLogin(current: GuestbookDraft, loadedFor: String?, loginId: String, saved: GuestbookDraft?): GuestbookDraft =
    if (loadedFor.equals(loginId, ignoreCase = true) || (loadedFor == null && !current.isBlank)) current
    else saved ?: GuestbookDraft()

/**
 * 방명록 명단·메시지를 계정별로 되살리고, 손을 멈춘 뒤 1초 있다 저장한다(안드로이드·PC 같이).
 * 로그인한 계정의 것을 불러온 뒤에만 저장해, 켜자마자 빈 칸이 저장된 초안을 덮지 않게 한다.
 */
@Composable
fun KeepGuestbookDraft(loginId: String?, users: String, message: String, restore: (GuestbookDraft) -> Unit) {
    var loadedFor by remember { mutableStateOf<String?>(null) }
    val current by rememberUpdatedState(GuestbookDraft(users, message))
    LaunchedEffect(loginId) {
        if (loginId.isNullOrBlank()) return@LaunchedEffect
        val saved = withContext(Dispatchers.IO) { GuestbookDrafts.load(loginId) }
        val next = guestbookDraftOnLogin(current, loadedFor, loginId, saved)
        if (next != current) restore(next)
        loadedFor = loginId
    }
    LaunchedEffect(loadedFor, loginId, users, message) {
        val id = loadedFor ?: return@LaunchedEffect
        // 로그아웃·세션 만료로 로그인이 풀린 사이에는 저장하지 않는다(로그아웃이 지운 파일을 다시 만들지 않게).
        if (!id.equals(loginId, ignoreCase = true)) return@LaunchedEffect
        delay(1_000)
        withContext(Dispatchers.IO) { GuestbookDrafts.save(id, GuestbookDraft(users, message)) }
    }
}

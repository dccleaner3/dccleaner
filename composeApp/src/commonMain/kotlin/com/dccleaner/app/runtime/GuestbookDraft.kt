package com.dccleaner.app.runtime

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** 방명록 탭에 써 둔 받는 사람 명단·메시지와 비밀글 스위치. 계정별로 [ResultFiles]에 두어 앱이 꺼졌다 켜져도 남는다(로그아웃하면 지운다). */
data class GuestbookDraft(val users: String = "", val message: String = "", val secret: Boolean = false) {
    val isBlank get() = users.isBlank() && message.isBlank() && !secret
}

object GuestbookDrafts {
    private const val KIND = "guestbook"

    fun load(userId: String): GuestbookDraft? = ResultFiles.read(ResultFiles.forAccount(KIND, userId))?.let { text ->
        runCatching {
            val o = Json.parseToJsonElement(text).jsonObject
            GuestbookDraft(o["users"]?.jsonPrimitive?.content.orEmpty(), o["message"]?.jsonPrimitive?.content.orEmpty(),
                // 스위치가 없던 때 저장한 것은 꺼짐.
                o["secret"]?.jsonPrimitive?.booleanOrNull == true)
        }.getOrNull()
    }

    /** 명단·메시지가 비고 스위치가 꺼졌으면 파일을 지운다. */
    fun save(userId: String, draft: GuestbookDraft) {
        val name = ResultFiles.forAccount(KIND, userId)
        if (draft.isBlank) ResultFiles.delete(name)
        else ResultFiles.write(name, buildJsonObject {
            put("users", JsonPrimitive(draft.users))
            put("message", JsonPrimitive(draft.message))
            put("secret", JsonPrimitive(draft.secret))
        }.toString())
    }

    /** 끝까지 보냈으면 저장된 명단에 실패한 사람만 남긴다([usersAfterSend]). 앱 화면이 없을 때(안드로이드 서비스만 살아 있을 때)도 맞게. */
    fun afterSend(userId: String, progress: GuestbookExecutionProgress) {
        val users = usersAfterSend(progress) ?: return
        if (userId.isNotBlank()) load(userId)?.let { save(userId, it.copy(users = users)) }
    }

    /** 로그아웃 때 모든 계정의 초안을 지운다. */
    fun clearAll() = ResultFiles.deleteAll(KIND + "_")
}

/**
 * 다 보낸 뒤 받는 사람 칸에 둘 명단: 다시 보낼 만한 실패한 사람만(탈퇴·막아 둔 사람 뺌, 사용자 2026-12-24). 끝까지 못 갔으면 그대로 두라는 null(이어서 보내게).
 * 메시지는 남긴다: 다음에 다른 사람에게 같은 인사를 보내는 일이 많고, 명단은 보낸 기록이 이미 있어 다시 보내도 건너뛴다.
 */
fun usersAfterSend(progress: GuestbookExecutionProgress): String? =
    if (progress.total > 0 && progress.done >= progress.total && progress.autoStopReason == null) progress.failedIds.joinToString("\n") else null

/**
 * 로그인했을 때 방명록 칸에 둘 것. 같은 계정으로 이미 불러왔거나 앱을 켠 뒤 처음인데 화면에 써 둔 게 있으면(화면만 다시 그려진 경우) 그대로,
 * 그 밖(앱을 새로 켰거나 다른 계정으로 바뀜)에는 그 계정에 저장된 것(없으면 빈 칸).
 */
fun guestbookDraftOnLogin(current: GuestbookDraft, loadedFor: String?, loginId: String, saved: GuestbookDraft?): GuestbookDraft =
    if (loadedFor.equals(loginId, ignoreCase = true) || (loadedFor == null && (current.users.isNotBlank() || current.message.isNotBlank()))) current
    else saved ?: GuestbookDraft()

/**
 * 방명록 명단·메시지·비밀글 스위치를 계정별로 되살리고, 손을 멈춘 뒤 1초 있다 저장한다(안드로이드·PC 같이).
 * 로그인한 계정의 것을 불러온 뒤에만 저장해, 켜자마자 빈 칸이 저장된 초안을 덮지 않게 한다.
 * 돌려주는 함수는 아직 저장 안 된 고침을 바로 저장한다: 앱을 끄기 직전에 불러 1초 안에 고친 것을 잃지 않게(PC 창 닫기).
 */
@Composable
fun KeepGuestbookDraft(loginId: String?, users: String, message: String, secret: Boolean, restore: (GuestbookDraft) -> Unit): () -> Unit {
    var loadedFor by remember { mutableStateOf<String?>(null) }
    // 1초를 기다리는 중인 저장(계정, 초안). 화면에서 읽지 않으니 바뀌어도 다시 그리지 않는다.
    val pending = remember { arrayOfNulls<Pair<String, GuestbookDraft>>(1) }
    val current by rememberUpdatedState(GuestbookDraft(users, message, secret))
    LaunchedEffect(loginId) {
        if (loginId.isNullOrBlank()) return@LaunchedEffect
        val saved = withContext(deleteEngineDispatcher) { GuestbookDrafts.load(loginId) }
        val next = guestbookDraftOnLogin(current, loadedFor, loginId, saved)
        if (next != current) restore(next)
        loadedFor = loginId
    }
    LaunchedEffect(loadedFor, loginId, users, message, secret) {
        val id = loadedFor ?: return@LaunchedEffect
        // 로그아웃·세션 만료로 로그인이 풀린 사이에는 저장하지 않는다(로그아웃이 지운 파일을 다시 만들지 않게).
        if (!id.equals(loginId, ignoreCase = true)) { pending[0] = null; return@LaunchedEffect }
        val draft = GuestbookDraft(users, message, secret)
        pending[0] = id to draft
        delay(1_000)
        withContext(deleteEngineDispatcher) { GuestbookDrafts.save(id, draft) }
        if (pending[0]?.second == draft) pending[0] = null
    }
    return remember { { pending[0]?.let { (id, draft) -> pending[0] = null; GuestbookDrafts.save(id, draft) } } }
}

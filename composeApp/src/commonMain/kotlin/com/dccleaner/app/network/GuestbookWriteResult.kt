package com.dccleaner.app.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** 방명록 한 명에게 보낸 결과. 실패·확인 못 함의 [reason]은 결과 화면에 그대로 보인다. */
sealed interface GuestbookSendResult {
    data object Sent : GuestbookSendResult

    /** 디시가 실패라고 답함. [recipientRefused]는 받는 사람이 방명록을 막아 뒀거나 탈퇴한 경우(내 계정 문제가 아님). */
    data class Failed(val reason: String, val recipientRefused: Boolean = false) : GuestbookSendResult

    /** 연결 오류·HTTP 오류·모르는 답. 보내졌는지 알 수 없어 성공으로 세지 않는다. */
    data class Unknown(val reason: String = UNKNOWN_REASON) : GuestbookSendResult

    companion object {
        const val RECIPIENT_REFUSED_MESSAGE = "허용된 사용자만 방명록을 작성할 수 있습니다."
        const val RECIPIENT_REFUSED_REASON = "방명록을 막아 둔 사람"
        const val RECIPIENT_GONE_REASON = "탈퇴했거나 없는 사람"
        /** 없는 갤로그에 쓰면 HTTP 500과 함께 오는 오류 페이지의 문구(2026-12-24 없는 아이디로 확인). */
        const val RECIPIENT_GONE_MESSAGE = "invalid database connection group (gallog)"
        const val UNKNOWN_REASON = "보냈는지 확인하지 못함"
        const val FAILED_WITHOUT_MESSAGE = "디시가 이유 없이 거절함"
    }
}

/**
 * 디시 방명록 쓰기 응답 판정. 실제 응답(예전 봇 로그): 성공 `{"result":"success"}`,
 * 막힘 `{"result":"fail","msg":"허용된 사용자만 방명록을 작성할 수 있습니다."}` — 둘 다 HTTP 200.
 */
internal fun judgeGuestbookWriteResponse(httpCode: Int, body: String): GuestbookSendResult {
    if (httpCode == 500 && GuestbookSendResult.RECIPIENT_GONE_MESSAGE in body)
        return GuestbookSendResult.Failed(GuestbookSendResult.RECIPIENT_GONE_REASON, recipientRefused = true)
    if (httpCode !in 200..299) return GuestbookSendResult.Unknown()
    val json = runCatching { Json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        ?: return GuestbookSendResult.Unknown()
    val result = runCatching { json["result"]?.jsonPrimitive?.contentOrNull }.getOrNull()
    return when (result) {
        "success" -> GuestbookSendResult.Sent
        "fail" -> {
            val msg = runCatching { json["msg"]?.jsonPrimitive?.contentOrNull }.getOrNull()
                ?.trim().orEmpty()
            when {
                msg == GuestbookSendResult.RECIPIENT_REFUSED_MESSAGE -> GuestbookSendResult.Failed(
                    GuestbookSendResult.RECIPIENT_REFUSED_REASON,
                    recipientRefused = true
                )
                msg.isBlank() -> GuestbookSendResult.Failed(GuestbookSendResult.FAILED_WITHOUT_MESSAGE)
                // 디시가 보낸 말이라 앱이 시키는 말처럼 읽히지 않게 앞에 붙인다.
                else -> GuestbookSendResult.Failed("디시 답: ${msg.take(80)}")
            }
        }
        else -> GuestbookSendResult.Unknown()
    }
}

package com.dccleaner.app.storage

import android.content.Context
import java.io.File

/**
 * 예전 판이 남긴 기록을 지운다. 지금 판은 쓰지 않는다. 없으면 아무 일도 없다.
 * - 이어하기 기록(작업·2Captcha 키 사본·목록 파일)
 * - 없앤 디시콘 자동 답글의 OpenAI 키·설정·디시콘 이미지(015f3283에서 기능만 빠지고 기기에 남았다)
 */
fun deleteOldTaskRecords(context: Context) {
    val app = context.applicationContext
    listOf(
        "delete_task_progress", "delete_task_secrets_encrypted",
        "dccon_reply_key_encrypted", "dccon_reply_settings"
    ).forEach(app::deleteSharedPreferences)
    File(app.filesDir, "delete_task_queues").deleteRecursively()
    File(app.filesDir, "dccon").deleteRecursively()
}

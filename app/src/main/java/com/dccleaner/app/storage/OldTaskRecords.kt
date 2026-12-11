package com.dccleaner.app.storage

import android.content.Context
import java.io.File

/** 예전 판이 남긴 이어하기 기록(작업·2Captcha 키 사본·목록 파일)을 지운다. 지금 판은 쓰지 않는다. 없으면 아무 일도 없다. */
fun deleteOldTaskRecords(context: Context) {
    val app = context.applicationContext
    listOf("delete_task_progress", "delete_task_secrets_encrypted").forEach(app::deleteSharedPreferences)
    File(app.filesDir, "delete_task_queues").deleteRecursively()
}
